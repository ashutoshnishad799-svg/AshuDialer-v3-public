/*
 * Ashu Phone
 * Copyright (C) 2026 Ashutosh Nishad
 *
 * This file is part of Ashu Phone, licensed under the GNU General Public
 * License, version 3 or (at your option) any later version.
 * See the LICENSE file in the project root. This program comes with ABSOLUTELY NO WARRANTY.
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.ashudialer.app.telecom

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.telecom.Call
import android.telecom.InCallService
import android.util.Log
import com.ashudialer.app.AshuDialerApp
import com.ashudialer.app.data.db.CallDirection
import com.ashudialer.app.data.db.getPatternIdForIncomingNumber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch


class PixelInCallService : InCallService() {

    companion object {
        private const val TAG = "PixelInCallService"

        private val _allCalls = mutableListOf<Call>()
        val allCalls: List<Call> get() = _allCalls.toList()


        var instance: PixelInCallService? = null
            private set

        // Keypad digits typed during the current call, kept here (not in the screen) so they survive the keypad being
        // closed and reopened, the screen being rebuilt, and switching to another app and back. Cleared when the call ends.
        @Volatile
        private var typedDtmf: String = ""

        fun typedDtmfDigits(): String = typedDtmf

        fun rememberTypedDtmf(digit: Char) {
            typedDtmf = (typedDtmf + digit).takeLast(60)
        }

        /** Latest Telecom-confirmed audio state for notification/actions. */
        @Volatile
        var callAudioState: android.telecom.CallAudioState? = null

        /**
         * The real, Telecom-confirmed current audio route - not an optimistic
         * guess read immediately after requesting a route change. Telecom's
         * setAudioRoute() is a request, not an instant switch (it can take a
         * noticeable moment, more on some OEMs and with Bluetooth); reading
         * AudioRouteController.currentRoute() right after calling it was
         * capturing the stale pre-switch value, which is why the speaker
         * button used to sometimes show the wrong state even though the
         * actual audio route had genuinely changed. onCallAudioStateChanged
         * below is Telecom's own authoritative callback for exactly this -
         * it fires once the platform has actually completed the switch, so
         * this StateFlow always reflects reality rather than a guess.
         */
        private val _currentAudioRoute = kotlinx.coroutines.flow.MutableStateFlow(AudioRoute.EARPIECE)
        val currentAudioRouteFlow: kotlinx.coroutines.flow.StateFlow<AudioRoute> = _currentAudioRoute

        private val _availableAudioRoutes = kotlinx.coroutines.flow.MutableStateFlow<List<AudioRoute>>(listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER))
        val availableAudioRoutesFlow: kotlinx.coroutines.flow.StateFlow<List<AudioRoute>> = _availableAudioRoutes

        /**
         * Same fix as _currentAudioRoute, applied to mute. Mute used to be
         * driven by directly toggling AudioManager.isMicrophoneMute and
         * immediately reading it back - a completely separate, synchronous
         * path from the audio route's async Telecom-callback path. That
         * mismatch in timing is what made the two buttons visibly fall out
         * of sync with each other (mute would flip instantly while speaker
         * was still mid-transition, or vice versa on slower OEM Telecom
         * stacks). CallAudioState - the same object onCallAudioStateChanged
         * already receives for route - also carries isMuted, so both
         * buttons now update from the exact same callback, at the exact
         * same time, every time.
         */
        private val _isMuted = kotlinx.coroutines.flow.MutableStateFlow(false)
        val isMutedFlow: kotlinx.coroutines.flow.StateFlow<Boolean> = _isMuted

        // v5 conference: "Merge" used to do nothing at all when Telecom was not ready to offer it at the exact
        // moment of the tap. Now the request is remembered and retried every 100 ms until Telecom accepts it (or
        // 6 s pass), and the screen shows "Merging..." from the first tap instead of staying silent.
        private val _mergePending = kotlinx.coroutines.flow.MutableStateFlow(false)
        val mergePendingFlow: kotlinx.coroutines.flow.StateFlow<Boolean> = _mergePending

        private const val MERGE_TICK_MS = 100L
        private const val MERGE_OFFER_TIMEOUT_MS = 6000L
        private const val MERGE_FORM_TIMEOUT_MS = 3500L
        private const val AUTO_MERGE_WINDOW_MS = 120_000L

        @Volatile
        private var autoMergeArmedAt = 0L

        /** Call when the person taps "Add call": the next call they place and that answers is merged for them. */
        fun armAutoMerge() {
            autoMergeArmedAt = System.currentTimeMillis()
        }

        /**
         * True once this call has genuinely become a bidirectional native
         * (carrier ViLTE/VoLTE) video call - i.e. Telecom's own
         * VideoCall.Callback has told this app, one way or another, that
         * video is actually flowing, not merely that a request was sent.
         * Two separate call sites set this true, matching the two ways a
         * call can end up in bidirectional video (see onVideoCallChanged's
         * own doc comment below for the same split): onSessionModifyRequestReceived
         * when the OTHER party requested the upgrade and this app just
         * auto-accepted it, and onSessionModifyResponseReceived when THIS
         * device's own outgoing request (sent from InCallActivity's
         * onUpgradeToNativeVideo) comes back approved. InCallActivity
         * collects this the same way it already collects isMutedFlow/
         * currentAudioRouteFlow above, and uses it - together with the
         * Call.videoCall reference InCallActivity already holds directly -
         * to decide when to swap CallScreen's normal audio UI for
         * NativeVideoCallScreen's live TextureView surfaces. This flag
         * only ever reflects "is native video active right now"; it is not
         * a request/pending state, so a rejected or not-yet-answered
         * upgrade request correctly leaves it false rather than needing a
         * separate branch to unset a "pending" value.
         */
        private val _nativeVideoUpgradeActive = kotlinx.coroutines.flow.MutableStateFlow(false)
        val nativeVideoUpgradeActiveFlow: kotlinx.coroutines.flow.StateFlow<Boolean> = _nativeVideoUpgradeActive


        /**
         * Pick the call that should be represented by the foreground in-call UI.
         *
         * The old order was RINGING -> ACTIVE -> first call. That is wrong for
         * an outgoing second call: the original call remains ACTIVE while the
         * new call is DIALING/CONNECTING, so the UI kept showing the old caller
         * and never showed the new call's Calling/Dialing state.
         *
         * Keep an actually ringing incoming call highest priority, then an
         * outgoing DIALING/CONNECTING call, then ACTIVE, then HOLDING. This
         * mirrors what a normal dialer presents while keeping the other call
         * available as secondary/held context.
         */
        // v2.0.1: the members of a conference are separate Call objects with a parent. They must never be
        // picked as "the current call" - that is why a merged call used to show just one person's name.
        private val topCalls: List<Call>
            get() = _allCalls.filter { it.parent == null }

        val currentCall: Call?
            get() = topCalls.firstOrNull { it.state == Call.STATE_RINGING }
                ?: topCalls.firstOrNull { it.state == Call.STATE_DIALING }
                ?: topCalls.firstOrNull { it.state == Call.STATE_CONNECTING }
                ?: topCalls.firstOrNull { it.state == Call.STATE_ACTIVE }
                ?: topCalls.firstOrNull { it.state == Call.STATE_HOLDING }

        val secondaryCall: Call?
            get() = topCalls.firstOrNull { it != currentCall && it.state != Call.STATE_DISCONNECTED }

        val hasMultipleCalls: Boolean
            get() = topCalls.count { it.state != Call.STATE_DISCONNECTED } > 1

        /** True when Telecom offers to join the two calls (either call can be the one that offers it). */
        fun canMergeCalls(): Boolean {
            val primary = currentCall ?: return false
            val secondary = secondaryCall ?: return false
            return try {
                val settled = (primary.state == Call.STATE_ACTIVE || primary.state == Call.STATE_HOLDING) &&
                    (secondary.state == Call.STATE_ACTIVE || secondary.state == Call.STATE_HOLDING)
                settled && (
                    primary.conferenceableCalls.contains(secondary) ||
                        secondary.conferenceableCalls.contains(primary) ||
                        primary.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) ||
                        secondary.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE)
                    )
            } catch (_: Throwable) {
                false
            }
        }

        /**
         * v2.3: the numbers that were on the two calls at the moment the person tapped Merge. Some networks do not tell the
         * phone who is inside a conference afterwards (the conference call has no members to list); the call screen then
         * falls back to this list so the host still sees every number on the call.
         */
        @Volatile
        var mergedSnapshot: List<String> = emptyList()

        /** The people inside a conference call (empty for a normal call). */
        fun conferenceMembers(call: Call?): List<Call> = try {
            call?.children?.filter { it.state != Call.STATE_DISCONNECTED }.orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }

        /** True for the standard ACTIVE + HOLDING two-call swap situation. */
        fun canSwapCalls(): Boolean {
            val primary = currentCall ?: return false
            val secondary = secondaryCall ?: return false
            return (primary.state == Call.STATE_ACTIVE && secondary.state == Call.STATE_HOLDING) ||
                (primary.state == Call.STATE_HOLDING && secondary.state == Call.STATE_ACTIVE)
        }

        private val listeners = mutableListOf<() -> Unit>()

        fun addCallListener(listener: () -> Unit) {
            listeners.add(listener)
            listener()
        }

        fun removeCallListener(listener: () -> Unit) {
            listeners.remove(listener)
        }

        private fun notifyListeners() {
            listeners.forEach { it() }
        }


        private val loggedAsMissed = mutableSetOf<String>()
        private val loggedAsAnswered = mutableSetOf<String>()
    }

    private val serviceScope = CoroutineScope(Dispatchers.IO)


    private var latestSettings: com.ashudialer.app.data.AppSettings = com.ashudialer.app.data.AppSettings()

    override fun onCreate() {
        super.onCreate()
        PixelInCallService.callAudioState = null
        instance = this
        val app = applicationContext as? AshuDialerApp
        if (app != null) {
            serviceScope.launch {
                app.appSettingsRepository.settingsFlow.collect {
                    latestSettings = it
                    CallNotificationHelper.callStyleMode = it.callNotifStyle
                    CallNotificationHelper.callLook = it.callNotifLook
                    CallNotificationHelper.callChipEnabled = it.callStatusChip
                }
            }
        }
    }

    override fun onDestroy() {
        // Do not let Call instances from a previous InCallService lifetime
        // survive a Telecom/OEM service restart. A stale Call object can make
        // currentCall point at a disconnected call and the next UI launch can
        // immediately close or show the wrong caller.
        runCatching { VoicemailEngine.onServiceDestroyed() }
        IncomingRinger.stop()
        _allCalls.toList().forEach { call ->
            runCatching { call.unregisterCallback(callCallback) }
        }
        _allCalls.clear()
        _currentAudioRoute.value = AudioRoute.EARPIECE
        _availableAudioRoutes.value = listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER)
        _isMuted.value = false
        _nativeVideoUpgradeActive.value = false
        PixelInCallService.callAudioState = null
        resolvedContactNames.clear()
        lookupFinishedNumbers.clear()
        loggedAsMissed.clear()
        loggedAsAnswered.clear()
        notifyListeners()
        super.onDestroy()
        if (instance === this) instance = null
    }

    /**
     * Telecom's authoritative callback - fires once the platform has
     * genuinely finished switching the audio route (or updated which
     * routes are available, e.g. a Bluetooth headset connecting/
     * disconnecting mid-call). Publishing this into the StateFlows above
     * is what makes the in-call UI's speaker/audio icon always match
     * reality, instead of the previous optimistic-read-right-after-request
     * approach that could show a stale icon.
     */
    override fun onCallAudioStateChanged(audioState: android.telecom.CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        try {
            PixelInCallService.callAudioState = audioState
            _currentAudioRoute.value = when (audioState.route) {
                android.telecom.CallAudioState.ROUTE_SPEAKER -> AudioRoute.SPEAKER
                android.telecom.CallAudioState.ROUTE_BLUETOOTH -> AudioRoute.BLUETOOTH
                android.telecom.CallAudioState.ROUTE_WIRED_HEADSET -> AudioRoute.WIRED_HEADSET
                else -> AudioRoute.EARPIECE
            }
            val supported = mutableListOf<AudioRoute>()
            val mask = audioState.supportedRouteMask
            if (mask and android.telecom.CallAudioState.ROUTE_EARPIECE != 0) supported.add(AudioRoute.EARPIECE)
            if (mask and android.telecom.CallAudioState.ROUTE_SPEAKER != 0) supported.add(AudioRoute.SPEAKER)
            if (mask and android.telecom.CallAudioState.ROUTE_BLUETOOTH != 0) supported.add(AudioRoute.BLUETOOTH)
            if (mask and android.telecom.CallAudioState.ROUTE_WIRED_HEADSET != 0) supported.add(AudioRoute.WIRED_HEADSET)
            if (supported.isNotEmpty()) _availableAudioRoutes.value = supported
            _isMuted.value = audioState.isMuted
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (currentCall != null) {
                    runCatching { CallNotificationHelper.refreshOngoing(applicationContext) }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to process audio state change", e)
        }
    }

    /**
     * Requests mute through Telecom's own setMuted(), same as setAudioRoute()
     * requests a route - a request, not an instant local write. The real
     * state always comes back through onCallAudioStateChanged above, kept
     * in lockstep with the route so both buttons settle together.
     */
    fun requestMuted(muted: Boolean) {
        try {
            setMuted(muted)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to request mute state", e)
        }
    }

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            super.onStateChanged(call, state)
            Log.d(TAG, "Call state changed: $state")
            notifyListeners()
            syncBackupRinger()

            // The built-in answering machine: it sees every state change (it starts its session when a call it picked
            // up becomes active, and cancels its pick-up timer once the call is no longer ringing).
            try {
                VoicemailEngine.onCallStateChanged(this@PixelInCallService, call, state) { voicemailCallerName(call) }
                if (state == Call.STATE_RINGING && call.details?.callDirection == Call.Details.DIRECTION_INCOMING) {
                    val ringingNumber = call.details?.handle?.schemeSpecificPart ?: "Unknown"
                    VoicemailEngine.onIncomingCall(this@PixelInCallService, call, ringingNumber) { voicemailCallerName(call) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Answering machine state hook failed", e)
            }

            try {
                handleStateForNotification(call, state)
            } catch (e: Exception) {
                Log.e(TAG, "Notification handling failed on state change", e)
            }


            if (state == Call.STATE_ACTIVE && !VoicemailEngine.isVoicemailCall(call)) {
                // v2.3: one short buzz the FIRST time this call becomes active (coming back from hold does not buzz again).
                val firstTimeActive = callKey(call)?.let { loggedAsAnswered.add(it) } ?: false
                if (firstTimeActive && call.details?.hasProperty(Call.Details.PROPERTY_CONFERENCE) != true) {
                    buzzForCallEvent(connected = true)
                }
                maybeAutoMerge(call)
            }

            if (state == Call.STATE_DISCONNECTED) {
                // A call the answering machine took is finished (saved, logged as missed, notified) by the machine itself.
                val handledByVoicemail = try {
                    VoicemailEngine.onCallDisconnected(call)
                } catch (e: Exception) {
                    Log.e(TAG, "Answering machine disconnect hook failed", e)
                    false
                }
                if (!handledByVoicemail) {
                    // v2.3: two short buzzes when a call that really connected is over. Read BEFORE the missed-call logic runs.
                    val wasConnected = callKey(call)?.let { it in loggedAsAnswered } ?: false
                    if (wasConnected && call.details?.hasProperty(Call.Details.PROPERTY_CONFERENCE) != true) {
                        buzzForCallEvent(connected = false)
                    }
                    handleMissedCallLogging(call)
                }
                call.unregisterCallback(this)
            }
        }

        // v2.0.1: these four used to be ignored, so the screen only noticed that two calls could be merged (or
        // that a conference had formed) on the NEXT unrelated event - which felt like a long delay.
        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: List<Call>) {
            super.onConferenceableCallsChanged(call, conferenceableCalls)
            notifyListeners()
        }

        override fun onChildrenChanged(call: Call, children: List<Call>) {
            super.onChildrenChanged(call, children)
            if (children.isNotEmpty() && _mergePending.value) stopMerging()
            notifyListeners()
            refreshNotificationFromCalls()
        }

        override fun onParentChanged(call: Call, parent: Call?) {
            super.onParentChanged(call, parent)
            notifyListeners()
            refreshNotificationFromCalls()
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            super.onDetailsChanged(call, details)
            notifyListeners()
        }

        // DEEP FIX (native/VoLTE video calling - the incoming-upgrade
        // half of the feature; the outgoing half is the
        // sendSessionModifyRequest wiring in InCallActivity's
        // onUpgradeToNativeVideo): Call.videoCall only actually becomes
        // non-null once Telecom/the carrier attaches a VideoProvider to
        // this call - which can happen either because this device itself
        // requested video (answered as STATE_BIDIRECTIONAL, or sent its
        // own upgrade request) or because the OTHER party requested an
        // upgrade mid-call. Registering a VideoCall.Callback here, the
        // moment videoCall appears, is what lets this app actually
        // respond to that second case - a request arriving from the other
        // side - rather than silently ignoring it, which would leave the
        // other person's upgrade attempt hanging with no response at all
        // until it times out on their end.
        override fun onVideoCallChanged(call: Call, videoCall: android.telecom.InCallService.VideoCall?) {
            super.onVideoCallChanged(call, videoCall)
            videoCall?.registerCallback(object : android.telecom.InCallService.VideoCall.Callback() {
                override fun onSessionModifyRequestReceived(requestProfile: android.telecom.VideoProfile) {
                    // Auto-accepts a video upgrade the other party
                    // requested, the same way this app already answers a
                    // call that arrives already requesting video (see
                    // answerVideoStateFor's doc comment in InCallActivity)
                    // - both are "the network/other party is offering
                    // video, let it through" rather than a decision this
                    // app second-guesses. Responding at all (rather than
                    // never calling sendSessionModifyResponse) is required
                    // by the platform - the requester's side is left
                    // waiting until this is called, one way or another.
                    val accepted = runCatching {
                        videoCall.sendSessionModifyResponse(
                            android.telecom.VideoProfile(android.telecom.VideoProfile.STATE_BIDIRECTIONAL)
                        )
                    }.isSuccess
                    // Flips nativeVideoUpgradeActiveFlow the moment this
                    // app agrees to the upgrade, not on some later,
                    // separate confirmation - there is no further
                    // "did the other side see my response" callback to
                    // wait for on this incoming-request path (compare
                    // onSessionModifyResponseReceived below, which DOES
                    // wait for a real response, because there this device
                    // is the one that asked and genuinely doesn't know
                    // the answer yet).
                    if (accepted) {
                        _nativeVideoUpgradeActive.value = true
                    }
                }

                // DEEP FIX (native/VoLTE video calling, the missing half
                // called out in InCallActivity's onUpgradeToNativeVideo
                // doc comment: "rendering the two live video surfaces...
                // is a separate, larger UI surface of its own - not yet
                // built here"). This callback is Telecom's answer to
                // *this device's own* sendSessionModifyRequest call - it
                // fires once (accepted, rejected, or timed out/failed),
                // and is the only reliable signal that the upgrade this
                // app asked for actually went through, as opposed to the
                // request merely having been sent. Before this, the
                // callback body was empty, so tapping "Switch to video
                // call" would successfully ask the carrier to upgrade and
                // then never do anything with the answer - the call
                // would genuinely become bidirectional video at the
                // network level with no UI ever reflecting it.
                //
                // status is one of Connection.VideoProvider's SESSION_MODIFY_REQUEST_*
                // constants; only SESSION_MODIFY_REQUEST_SUCCESS means the
                // request was actually granted. Checking responseProfile's own videoState as
                // well (not just status) matches what the AOSP Dialer's
                // own VideoCallPresenter does - a carrier can in principle
                // report SUCCESS while still only granting a narrower
                // video state (e.g. one-way) than what was requested, and
                // isBidirectional on the actual granted profile is the
                // correct thing to gate a bidirectional-video UI on, not
                // the mere presence of a success status.
                override fun onSessionModifyResponseReceived(
                    status: Int,
                    requestedProfile: android.telecom.VideoProfile?,
                    responseProfile: android.telecom.VideoProfile?
                ) {
                    val granted = status == android.telecom.Connection.VideoProvider.SESSION_MODIFY_REQUEST_SUCCESS &&
                        responseProfile != null &&
                        android.telecom.VideoProfile.isBidirectional(responseProfile.videoState)
                    _nativeVideoUpgradeActive.value = granted
                }

                override fun onCallSessionEvent(event: Int) {}
                override fun onPeerDimensionsChanged(width: Int, height: Int) {}
                override fun onVideoQualityChanged(videoQuality: Int) {}
                override fun onCallDataUsageChanged(dataUsage: Long) {}
                override fun onCameraCapabilitiesChanged(cameraCapabilities: android.telecom.VideoProfile.CameraCapabilities?) {}
            })
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        Log.d(TAG, "Call added: ${call.details.handle}, state=${call.state}, totalCalls=${_allCalls.size + 1}")
        // A call that starts while no other call is live is a fresh call: forget the last one's typed digits.
        if (_allCalls.none { it !== call && it.state != Call.STATE_DISCONNECTED }) typedDtmf = ""
        _allCalls.removeAll { existing -> existing === call || existing.state == Call.STATE_DISCONNECTED }
        _allCalls.add(call)
        call.registerCallback(callCallback)
        notifyListeners()

        try {
            handleStateForNotification(call, call.state)
        } catch (e: Exception) {
            Log.e(TAG, "Notification handling failed for new call", e)
        }

        val isIncoming = call.details?.callDirection == Call.Details.DIRECTION_INCOMING
        val number = call.details?.handle?.schemeSpecificPart ?: "Unknown"

        if (isIncoming) {
            vibrateForIncomingCall(number)
            try {
                VoicemailEngine.onIncomingCall(this, call, number) { voicemailCallerName(call) }
            } catch (e: Exception) {
                Log.e(TAG, "Answering machine could not arm its timer", e)
            }
            try {
                startContactLookup(call, number)
                val carrierName = call.details?.callerDisplayName?.takeIf { it.isNotBlank() }
                val displayName = nameForCall(number, carrierName)
                CallNotificationHelper.showIncomingCallNotification(
                    applicationContext, displayName, number, latestSettings.ledFlashForAlerts
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to prepare incoming-call fullscreen notification", e)
            }
        }
        launchInCallUi(call)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        Log.d(TAG, "Call removed, remaining=${_allCalls.size - 1}")
        runCatching { VoicemailEngine.onCallRemoved(call) }
        call.unregisterCallback(callCallback)
        _allCalls.remove(call)
        notifyListeners()
        syncBackupRinger()
        if (_allCalls.none { it.state != Call.STATE_DISCONNECTED }) {
            typedDtmf = ""
            PixelInCallService.callAudioState = null
            _currentAudioRoute.value = AudioRoute.EARPIECE
            _availableAudioRoutes.value = listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER)
            _isMuted.value = false
            _nativeVideoUpgradeActive.value = false
            mergedSnapshot = emptyList()
            CallNotificationHelper.clear(applicationContext)
        } else {
            refreshNotificationFromCalls()
        }
        callKey(call)?.let {
            loggedAsMissed.remove(it)
            loggedAsAnswered.remove(it)
        }
    }

    /** The best name for a caller right now (saved contact, else the carrier's name, else the number): used by the answering machine. */
    private fun voicemailCallerName(call: Call): String {
        val number = call.details?.handle?.schemeSpecificPart ?: "Unknown"
        val carrierName = call.details?.callerDisplayName?.takeIf { it.isNotBlank() }
        return nameForCall(number, carrierName)
    }

    /**
     * The person picked up while the answering machine was taking the call (the "Pick up" button): from now on it is an
     * ordinary answered call, so it must never be logged as missed when it ends.
     */
    fun adoptAsNormalCall(call: Call) {
        callKey(call)?.let { loggedAsAnswered.add(it) }
        try {
            refreshNotificationFromCalls()
        } catch (e: Exception) {
            Log.w(TAG, "Notification refresh after pick-up failed", e)
        }
        notifyListeners()
    }

    private val resolvedContactNames = mutableMapOf<String, String?>()

    // Numbers whose saved-contact lookup has FINISHED (found or not). Until a number is in here the carrier's caller-ID
    // name must not be shown: "not looked up yet" and "looked up, not saved" both leave resolvedContactNames empty.
    private val lookupFinishedNumbers = mutableSetOf<String>()

    /**
     * The one rule for which name a call shows: a SAVED contact's name always wins. The carrier's caller-ID name
     * is used only for a number that is not saved, and only once we know that (the lookup finished). While the lookup
     * is still running the number itself is shown, so the carrier name can never flash up for a saved contact.
     */
    private fun nameForCall(number: String, carrierName: String?): String {
        resolvedContactNames[number]?.let { return it }
        return if (number in lookupFinishedNumbers) (carrierName ?: number) else number
    }

    private fun startContactLookup(call: Call, number: String) {
        if (number == "Unknown" || resolvedContactNames.containsKey(number)) return
        resolvedContactNames[number] = null // in flight
        val app = applicationContext as? AshuDialerApp ?: run { lookupFinishedNumbers.add(number); return }
        serviceScope.launch {
            val match = app.contactsRepository.lookupNameForNumber(number)?.displayName
            resolvedContactNames[number] = match
            lookupFinishedNumbers.add(number)
            // Re-post either way: a saved name replaces the number, and for an unsaved number the carrier name
            // (if there is one) replaces it.
            handleStateForNotification(call, call.state)
        }
    }

    /** Re-posts the notification for whichever call is in front right now. */
    private fun refreshNotificationFromCalls() {
        val top = currentCall ?: return
        try {
            handleStateForNotification(top, top.state)
        } catch (e: Exception) {
            Log.e(TAG, "Notification refresh failed", e)
        }
    }

    /** "Conference call (3)" for a merged call, null for a normal call. */
    private fun conferenceTitle(call: Call): String? {
        val members = conferenceMembers(call)
        val isConference = members.isNotEmpty() || call.details?.hasProperty(Call.Details.PROPERTY_CONFERENCE) == true
        if (!isConference) return null
        return "Conference call (${members.size.coerceAtLeast(2)})"
    }

    /** How many people are in a merged call (0 for a normal call). Shown in the notification. */
    private fun conferenceCount(call: Call): Int {
        val members = conferenceMembers(call)
        val isConference = members.isNotEmpty() || call.details?.hasProperty(Call.Details.PROPERTY_CONFERENCE) == true
        return if (isConference) members.size.coerceAtLeast(2) else 0
    }

    private fun handleStateForNotification(call: Call, state: Int) {
        // v2.0.1: a conference member is never shown on its own, and only the call that is in front owns the
        // notification - a held call changing state must not rename it (that was the "wrong name" bug).
        if (call.parent != null) return
        if (state != Call.STATE_DISCONNECTED) {
            val top = currentCall
            if (top != null && top !== call) return
        }
        val number = call.details?.handle?.schemeSpecificPart ?: "Unknown"
        val carrierName = call.details?.callerDisplayName?.takeIf { it.isNotBlank() }
        val name = conferenceTitle(call) ?: nameForCall(number, carrierName)
        val confCount = conferenceCount(call)
        val isIncoming = call.details?.callDirection == Call.Details.DIRECTION_INCOMING

        startContactLookup(call, number)

        when (state) {
            Call.STATE_RINGING -> {
                CallNotificationHelper.showIncomingCallNotification(applicationContext, name, number, latestSettings.ledFlashForAlerts)
            }
            Call.STATE_DIALING, Call.STATE_CONNECTING -> {
                // v4: still ringing at the other end -> "Calling..." with NO running timer.
                if (!isIncoming) {
                    CallNotificationHelper.showOngoingCallNotification(applicationContext, name, connected = false)
                }
            }
            Call.STATE_ACTIVE -> {
                CallNotificationHelper.showOngoingCallNotification(
                    applicationContext, name,
                    connected = true,
                    connectTimeMillis = call.details?.connectTimeMillis ?: 0L,
                    conferenceCount = confCount
                )
            }
            Call.STATE_HOLDING -> {
                CallNotificationHelper.showOngoingCallNotification(
                    applicationContext, name,
                    connected = true,
                    connectTimeMillis = call.details?.connectTimeMillis ?: 0L,
                    onHold = true,
                    conferenceCount = confCount
                )
            }
            Call.STATE_DISCONNECTED -> {
                val stillLive = _allCalls.any { it !== call && it.parent == null && it.state != Call.STATE_DISCONNECTED }
                if (!stillLive) {
                    if (latestSettings.keepCallsInNotifications) {
                        CallNotificationHelper.showCallEndedNotification(applicationContext, name)
                    } else {
                        CallNotificationHelper.clear(applicationContext)
                    }
                } else {
                    // Another call is still going (for example a call-waiting caller hung up): bring ITS
                    // notification back instead of leaving a stale "Incoming call" alert on screen.
                    val front = currentCall
                    if (front != null && front !== call) handleStateForNotification(front, front.state)
                }
            }
        }
    }


    private fun handleMissedCallLogging(call: Call) {
        val key = callKey(call) ?: return
        if (key in loggedAsAnswered) return
        if (key in loggedAsMissed) return

        val isIncoming = call.details?.callDirection == Call.Details.DIRECTION_INCOMING
        if (!isIncoming) return

        loggedAsMissed.add(key)

        val number = call.details?.handle?.schemeSpecificPart ?: "Unknown"
        val carrierName = call.details?.callerDisplayName?.takeIf { it.isNotBlank() }

        val app = applicationContext as? AshuDialerApp ?: return
        serviceScope.launch {
            try {
                // Use the exact same identity resolution as the live incoming
                // screen. This prevents a missed-call notification from
                // showing a stale/carrier label while the call screen showed
                // the saved contact name.
                val contact = if (number != "Unknown") {
                    app.contactsRepository.lookupNameForNumber(number)
                } else null
                val displayName = contact?.displayName ?: carrierName ?: number

                app.callLogRepository.logCall(
                    number = number,
                    name = displayName,
                    direction = CallDirection.MISSED
                )

                CallNotificationHelper.showMissedCallNotification(
                    applicationContext,
                    callerName = displayName,
                    callerNumber = number
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to log missed call", e)
                // Even if the local contact provider is unavailable, still
                // deliver a useful missed-call notification with the network
                // supplied caller label/number.
                CallNotificationHelper.showMissedCallNotification(
                    applicationContext,
                    callerName = carrierName ?: number,
                    callerNumber = number
                )
            }
        }
    }

    private fun callKey(call: Call): String? {
        val number = call.details?.handle?.schemeSpecificPart ?: return null


        return "$number:${call.details?.creationTimeMillis ?: 0}"
    }

    private fun vibrateForIncomingCall(number: String?) {
        serviceScope.launch {
            val patternId = number?.let {
                try {
                    (application as AshuDialerApp).database.vibrationRuleDao().getPatternIdForIncomingNumber(it)
                } catch (e: Exception) {
                    Log.w(TAG, "Vibration pattern lookup failed", e)
                    null
                }
            }
            val pattern = VibrationPattern.fromId(patternId)
            playVibrationPattern(pattern)
            // If this phone's own ringer stays quiet for the call (Xiaomi HyperOS / MIUI), the app rings by itself a moment
            // later. The call list belongs to the main thread, so the check is made there.
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (_allCalls.any { it.state == Call.STATE_RINGING }) {
                    IncomingRinger.onRingStart(applicationContext, pattern)
                }
            }
        }
    }

    /** The backup ringer stops as soon as no call is ringing any more (answered, declined, hung up, or removed). */
    private fun syncBackupRinger() {
        if (_allCalls.none { it.state == Call.STATE_RINGING }) IncomingRinger.stop()
    }

    /** The person pressed a volume / power button while the call rings: silence everything the app started. */
    override fun onSilenceRinger() {
        super.onSilenceRinger()
        IncomingRinger.stop()
    }

    /**
     * v2.3: a short buzz when a call connects (one pulse) and when a connected call ends (two pulses). Each one can be
     * switched off in Settings > Calls. It needs no root and no extra permission - only the normal VIBRATE permission the
     * app already holds - and, like every vibration, it follows the phone's own vibration / silent-mode settings.
     */
    private fun buzzForCallEvent(connected: Boolean) {
        val enabled = if (connected) latestSettings.vibrateOnCallConnect else latestSettings.vibrateOnCallEnd
        if (!enabled) return
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            val effect = if (connected) {
                VibrationEffect.createOneShot(60L, VibrationEffect.DEFAULT_AMPLITUDE)
            } else {
                VibrationEffect.createWaveform(longArrayOf(0L, 55L, 80L, 55L), -1)
            }
            // A notification-type usage: the system lets this through even when no screen of the app is in front.
            val attributes = android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            @Suppress("DEPRECATION")
            vibrator?.vibrate(effect, attributes)
        } catch (e: Exception) {
            Log.w(TAG, "Call connect/end vibration failed", e)
        }
    }

    private fun playVibrationPattern(pattern: VibrationPattern) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            // THE FIX for "vibration pattern doesn't work": this used to call
            // vibrator.vibrate(effect) with no usage attributes. Android's
            // docs say a plain vibrate() only plays while the app is in the
            // FOREGROUND, and that background apps must tag the vibration
            // with a ringtone / notification / alarm usage or it is dropped.
            // This service is a background component whenever a call rings
            // (the person is on the lock screen or another app), so the
            // pattern was silently discarded even though the rule lookup and
            // waveform were both correct. USAGE_NOTIFICATION_RINGTONE marks
            // it as an incoming-call vibration, which the system allows.
            // AudioAttributes works on every API this app supports (minSdk 29).
            val attributes = android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            @Suppress("DEPRECATION")
            vibrator?.vibrate(VibrationEffect.createWaveform(pattern.timings, -1), attributes)
        } catch (e: Exception) {
            Log.w(TAG, "Vibration failed", e)
        }
    }

    /**
     * Turns the display on for a ringing call. SCREEN_BRIGHT + ACQUIRE_CAUSES_WAKEUP is deprecated but is
     * still the one thing that reliably wakes the screen from a service on every ROM. The lock releases by
     * itself after a few seconds, and the call Activity keeps the screen on afterwards (FLAG_KEEP_SCREEN_ON).
     */
    @Suppress("DEPRECATION")
    private fun wakeScreenForIncomingCall() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager ?: return
            val lock = pm.newWakeLock(
                android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    android.os.PowerManager.ON_AFTER_RELEASE,
                "AshuDialer:IncomingCallWake"
            )
            lock.acquire(8_000L)
        } catch (e: Throwable) {
            Log.w(TAG, "wakeScreenForIncomingCall failed", e)
        }
    }

    private fun launchInCallUi(call: Call? = currentCall) {
        val number = call?.details?.handle?.schemeSpecificPart ?: "Unknown"
        val carrierName = call?.details?.callerDisplayName?.takeIf { it.isNotBlank() }
        val name = nameForCall(number, carrierName)
        val isIncoming = call?.details?.callDirection == Call.Details.DIRECTION_INCOMING

        if (isIncoming) {
            // InCallService does not expose a public bringToForeground()
            // method. The incoming-call notification/full-screen intent and
            // Activity fallback below are the supported ways to surface UI.
            val powerManager = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
            val screenInteractive = powerManager?.isInteractive != false
            val deviceLocked = keyguardManager?.isKeyguardLocked == true

            // The notification remains the required lock-screen fallback.
            // If Android 14+ full-screen access or notifications are disabled,
            // fall back to the actual call Activity; showWhenLocked/turnScreenOn
            // on that Activity makes it visible without trying to dismiss a
            // secure PIN/pattern/password lock.
            val notificationsEnabled = androidx.core.app.NotificationManagerCompat
                .from(applicationContext).areNotificationsEnabled()
            val fullScreenAllowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                runCatching {
                    getSystemService(android.app.NotificationManager::class.java)
                        ?.canUseFullScreenIntent() == true
                }.getOrDefault(false)
            } else {
                true
            }

            // A sleeping phone must actually light up. The full-screen notification does that on stock Android,
            // but Xiaomi and some other ROMs turn it into a silent notification, so the screen is also woken here
            // directly (a short wake lock that releases itself).
            if (!screenInteractive) wakeScreenForIncomingCall()

            if (!notificationsEnabled || !fullScreenAllowed || !screenInteractive || deviceLocked) {
                val intent = Intent(this, InCallActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_NO_USER_ACTION
                }
                try {
                    startActivity(intent)
                } catch (e: Exception) {
                    Log.w(TAG, "Incoming call Activity fallback failed", e)
                }
            }
            return
        }

        val intent = Intent(this, InCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Direct startActivity failed, falling back to call notification", e)
            try {
                val st = call?.state ?: Call.STATE_ACTIVE
                val answered = st == Call.STATE_ACTIVE || st == Call.STATE_HOLDING
                CallNotificationHelper.showOngoingCallNotification(
                    applicationContext, name,
                    connected = answered,
                    connectTimeMillis = call?.details?.connectTimeMillis ?: 0L,
                    onHold = st == Call.STATE_HOLDING
                )
            } catch (fallbackError: Exception) {
                Log.e(TAG, "Call notification fallback also failed", fallbackError)
            }
        }
    }


    // DEEP FIX for "native VoLTE video calling isn't supported" (part 1 of
    // 2 - the matching InCallActivity call sites cover the other two
    // paths): every answer() call in this app used to hardcode
    // VideoProfile.STATE_AUDIO_ONLY unconditionally, regardless of what
    // kind of call was actually incoming. Telecom/the carrier's own
    // ConnectionService reports whether an incoming call itself requested
    // video via Call.Details.getVideoState() - if a call genuinely arrives
    // already carrying STATE_BIDIRECTIONAL (a real VoLTE video call being
    // placed to this device), forcing STATE_AUDIO_ONLY on it here was
    // actively downgrading a call that was never audio-only to begin with,
    // not "supporting audio calls" - the carrier network handles that
    // downgrade decision on its own for calls that never requested video
    // in the first place, so this only ever changes behavior for a call
    // that already came in requesting video.
    //
    // VideoProfile.isAudioOnly(int) (not a plain == comparison -
    // STATE_AUDIO_ONLY is 0, so == misses any state with the paused bit
    // set) is the platform-documented correct way to check this.
    fun answer() {
        val videoState = currentCall?.details?.videoState ?: android.telecom.VideoProfile.STATE_AUDIO_ONLY
        val answerAsVideo = if (android.telecom.VideoProfile.isAudioOnly(videoState)) {
            android.telecom.VideoProfile.STATE_AUDIO_ONLY
        } else {
            android.telecom.VideoProfile.STATE_BIDIRECTIONAL
        }
        runCatching { currentCall?.answer(answerAsVideo) }
            .onFailure { Log.w(TAG, "Answer request failed", it) }
    }

    fun reject() {
        runCatching { currentCall?.reject(false, null) }
            .onFailure { Log.w(TAG, "Reject request failed", it) }
    }

    fun hangup() {
        runCatching { currentCall?.disconnect() }
            .onFailure { Log.w(TAG, "Hangup request failed", it) }
    }

    fun toggleHold() {
        currentCall?.let {
            try {
                val capabilities = it.details?.callCapabilities ?: 0
                val canHold = capabilities and Call.Details.CAPABILITY_HOLD != 0
                if (!canHold) return
                when (it.state) {
                    Call.STATE_HOLDING -> it.unhold()
                    Call.STATE_ACTIVE -> it.hold()
                    else -> Unit
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Unable to change hold state", e)
            }
        }
    }


    fun swapCalls() {
        val primary = currentCall ?: return
        val secondary = secondaryCall ?: return
        try {
            when {
                primary.state == Call.STATE_ACTIVE && secondary.state == Call.STATE_HOLDING -> {
                    primary.hold()
                    secondary.unhold()
                }
                primary.state == Call.STATE_HOLDING && secondary.state == Call.STATE_ACTIVE -> {
                    primary.unhold()
                    secondary.hold()
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Unable to swap calls", e)
        }
    }


    // ---- v5 conference: fast merge -------------------------------------------------------------------------

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var mergeIssued = false
    private var mergeWaitedMs = 0L

    private val mergeTick = object : Runnable {
        override fun run() {
            if (!_mergePending.value) return
            mergeWaitedMs += MERGE_TICK_MS
            if (!mergeIssued) {
                if (tryMergeNow()) {
                    mergeIssued = true
                    mergeWaitedMs = 0L
                } else if (mergeWaitedMs >= MERGE_OFFER_TIMEOUT_MS || !hasMultipleCalls) {
                    stopMerging()
                    return
                }
            } else {
                val formed = topCalls.any { conferenceMembers(it).isNotEmpty() }
                if (formed || mergeWaitedMs >= MERGE_FORM_TIMEOUT_MS) {
                    stopMerging()
                    return
                }
            }
            mainHandler.postDelayed(this, MERGE_TICK_MS)
        }
    }

    private fun stopMerging() {
        mainHandler.removeCallbacks(mergeTick)
        mergeIssued = false
        mergeWaitedMs = 0L
        _mergePending.value = false
        notifyListeners()
    }

    /** Asks Telecom to join the two calls right now. True when a request was actually sent. */
    private fun tryMergeNow(): Boolean {
        val primary = currentCall ?: return false
        val secondary = secondaryCall ?: return false
        return try {
            when {
                primary.conferenceableCalls.contains(secondary) -> { primary.conference(secondary); true }
                secondary.conferenceableCalls.contains(primary) -> { secondary.conference(primary); true }
                primary.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) -> { primary.mergeConference(); true }
                secondary.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) -> { secondary.mergeConference(); true }
                else -> false
            }
        } catch (e: Throwable) {
            // Some carrier/OEM phone accounts advertise two calls but reject conference() for a moment.
            // The retry loop above simply tries again on the next tick.
            Log.w(TAG, "Conference request rejected by Telecom", e)
            false
        }
    }

    /** "Add call" was tapped and the new call just answered: join it without making the person tap Merge. */
    private fun maybeAutoMerge(call: Call) {
        val armedAt = autoMergeArmedAt
        if (armedAt == 0L || !latestSettings.autoMergeCalls) return
        if (System.currentTimeMillis() - armedAt > AUTO_MERGE_WINDOW_MS) {
            autoMergeArmedAt = 0L
            return
        }
        if (call.parent != null || !hasMultipleCalls) return
        if (call.details?.callDirection == Call.Details.DIRECTION_INCOMING) return
        autoMergeArmedAt = 0L
        mergeCalls()
    }

    /** Joins the two calls. Taps while a merge is already running are ignored; the screen shows "Merging...". */
    fun mergeCalls() {
        if (_mergePending.value) return
        // v2.3: remember who is being merged (see mergedSnapshot).
        try {
            val numbers = LinkedHashSet<String>()
            fun collect(c: Call?) {
                if (c == null) return
                val kids = conferenceMembers(c)
                if (kids.isNotEmpty()) {
                    kids.forEach { collect(it) }
                } else {
                    val n = c.details?.handle?.schemeSpecificPart.orEmpty()
                    if (n.isNotBlank()) numbers.add(n)
                }
            }
            collect(currentCall)
            collect(secondaryCall)
            if (numbers.isNotEmpty()) mergedSnapshot = numbers.toList()
        } catch (e: Throwable) {
            Log.w(TAG, "Could not remember who is being merged", e)
        }
        _mergePending.value = true
        mergeIssued = false
        mergeWaitedMs = 0L
        mainHandler.removeCallbacks(mergeTick)
        // First attempt immediately (no waiting for the first tick); the ticks retry and then watch for the
        // conference to actually form.
        if (tryMergeNow()) mergeIssued = true
        mainHandler.postDelayed(mergeTick, MERGE_TICK_MS)
        notifyListeners()
    }

    /** Conference: hold or resume ONE person, where the network allows it (the screen only offers it then). */
    fun toggleHoldParticipant(member: Call) {
        try {
            when (member.state) {
                Call.STATE_HOLDING -> member.unhold()
                Call.STATE_ACTIVE -> member.hold()
                else -> Unit
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Could not change a participant's hold state", e)
        }
    }

    /** Conference owner: drop one person from the conference (the rest stay connected). */
    fun removeFromConference(member: Call) {
        try {
            member.disconnect()
        } catch (e: Throwable) {
            Log.w(TAG, "Could not remove a participant", e)
        }
    }

    /** Talk to one person privately; the rest of the conference is put on hold by the network. */
    fun splitFromConference(member: Call) {
        try {
            member.splitFromConference()
        } catch (e: Throwable) {
            Log.w(TAG, "Could not split a participant", e)
        }
    }
}
