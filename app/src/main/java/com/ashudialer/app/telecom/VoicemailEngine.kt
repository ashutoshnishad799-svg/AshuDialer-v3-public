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

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.CallLog
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import android.util.Log
import androidx.core.content.ContextCompat
import com.ashudialer.app.AshuDialerApp
import com.ashudialer.app.appcalls.PrivilegedAudio
import com.ashudialer.app.appcalls.recording.CallRecordingCoordinator
import com.ashudialer.app.data.VoicemailConfig
import com.ashudialer.app.data.VoicemailMessage
import com.ashudialer.app.data.VoicemailRepository
import com.ashudialer.app.data.VoicemailSettings
import com.ashudialer.app.data.db.CallDirection
import com.ashudialer.app.util.phoneNumbersMatch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val VM_TAG = "VoicemailEngine"

/**
 * The built-in answering machine.
 *
 * How a call goes:
 *  1. A call starts ringing -> [onIncomingCall] starts a timer (Voicemail settings > "Pick up after").
 *  2. The timer runs out and the call is STILL ringing (not answered, not declined) -> the "which numbers" rule is
 *     checked (all numbers / only selected / all except selected / only unsaved numbers) and, if it says yes, the app
 *     answers the call itself - but only when it is the only call.
 *  3. Once the call is active a [VoicemailSession] runs: loudspeaker on, microphone on, the greeting is played (an English
 *     voice, a woman or a man, or the person's own recording), a beep, then the caller's message is recorded.
 *  4. The message ends when the caller stops talking, hangs up, or the longest length is reached. The app then hangs up,
 *     saves the message, fixes the call log so the call shows as MISSED, and shows "Missed call" + "New voicemail".
 *
 * The person can also tap "Pick up" on the call screen while the machine is talking: the machine stops and it is an
 * ordinary call from then on ([takeOver]).
 *
 * Without the module there is no way to feed sound straight into a phone call, so the greeting goes out through the
 * LOUDSPEAKER and the phone's own microphone carries it to the caller. The caller's voice is then recorded SILENTLY when the
 * module or Shizuku (no root needed) is available - the phone drops back to the earpiece at the lowest volume and the person
 * hears nothing - and from the loudspeaker (the person hears it) only when neither is there.
 */
object VoicemailEngine {

    private const val SETTLE_MS = 1_300L
    private const val ANSWER_CONFIRM_MS = 12_000L

    enum class Phase { IDLE, CONNECTING, GREETING, RECORDING }

    /**
     * How the machine takes a call right now:
     *  - REAL: module mode. The greeting is played INTO the call (the caller hears it, nothing comes out of your phone) and the
     *    caller's voice is recorded straight from the call stream. You hear nothing.
     *  - BASIC: no module. Only possible on the loudspeaker (you hear the caller), and only if you allowed it in Setup.
     *  - NONE: the machine will not answer (no module and basic mode is off).
     */
    enum class AudioMode { REAL, BASIC, NONE }

    /**
     * How the caller's voice is recorded:
     *  - MODULE: straight from the call stream with the module's permission (silent).
     *  - SHIZUKU: straight from the call with Shizuku's help, no root needed (silent).
     *  - MIC: through the microphone from the loudspeaker (the person hears the caller).
     */
    enum class Capture { MIC, MODULE, SHIZUKU }

    /** The best way available right now to record the caller's voice. */
    fun pickCapture(context: Context): Capture = when {
        PrivilegedAudio.moduleActive(context) -> Capture.MODULE
        ShizukuMessageRecorder.ready(context) -> Capture.SHIZUKU
        else -> Capture.MIC
    }

    fun resolveMode(context: Context, config: VoicemailConfig = VoicemailSettings.get(context).current()): AudioMode = when {
        PrivilegedAudio.canAnswerForReal(context) -> AudioMode.REAL
        // A silent way to record the caller exists (module or Shizuku): the machine may answer without the loudspeaker switch.
        config.allowSpeakerMode || pickCapture(context) != Capture.MIC -> AudioMode.BASIC
        else -> AudioMode.NONE
    }

    /** What the call screen shows while the machine has the call. */
    data class UiState(
        val active: Boolean = false,
        val callHash: Int = 0,
        val phase: Phase = Phase.IDLE,
        val recordedMs: Long = 0L,
        val maxMs: Long = 0L,
        val level: Int = 0,
        val callerName: String = "",
        val callerNumber: String = "",
        val mode: AudioMode = AudioMode.BASIC,
        /** How the caller's voice is being recorded (the screen says whether the phone stays silent). */
        val capture: Capture = Capture.MIC,
        /** SystemClock.elapsedRealtime() when the caller's message began; 0 before that. The screen counts time from it. */
        val recordingStartedAt: Long = 0L
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        // The normal call recorder stays out of a call the machine has answered (a second capture of the same call can break the
        // first). It is free to record as soon as the person picks up.
        CallRecordingCoordinator.voicemailBusyCheck = { _state.value.active }
    }

    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()

    /** Calls waiting for the "pick up after" timer. */
    private val pending = HashMap<Call, Runnable>()

    /** Calls the machine answered and still owns. */
    private val owned = HashSet<Call>()

    /**
     * Calls the machine has already finished with (message saved, call log and notifications done or on their way) but
     * whose "disconnected" message from the phone has not arrived yet. The in-call service must not log those again.
     */
    private val finished = HashSet<Call>()
    private var session: VoicemailSession? = null

    fun hasMicPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** True while the machine owns this call (it answered it and has not given it back or finished with it). */
    fun isVoicemailCall(call: Call): Boolean = synchronized(lock) { call in owned }

    // ------------------------------------------------------------------------------------------------------------
    // Calls from the in-call service
    // ------------------------------------------------------------------------------------------------------------

    /** A call is ringing. [nameProvider] gives the best name for the caller at the moment it is needed. */
    fun onIncomingCall(service: PixelInCallService, call: Call, number: String, nameProvider: () -> String) {
        val ctx = service.applicationContext
        val config = VoicemailSettings.get(ctx).current()
        if (!config.enabled || !hasMicPermission(ctx)) return
        if (resolveMode(ctx, config) == AudioMode.NONE) return
        if (call.state != Call.STATE_RINGING) return
        val task = Runnable { onTimerFired(service, call, number, nameProvider) }
        synchronized(lock) {
            pending.remove(call)?.let { main.removeCallbacks(it) }
            pending[call] = task
        }
        main.postDelayed(task, config.answerAfterSeconds * 1000L)
    }

    /** Every state change of every call. */
    fun onCallStateChanged(service: PixelInCallService, call: Call, state: Int, nameProvider: () -> String) {
        if (state != Call.STATE_RINGING) cancelPending(call)
        if (state == Call.STATE_ACTIVE && isVoicemailCall(call)) {
            startSession(service, call, nameProvider)
        }
    }

    /**
     * The call is over. Returns true when the machine is taking care of the call's ending itself (saving the message,
     * the call log, the notifications) - the service must then NOT log it as answered or as missed on its own.
     */
    fun onCallDisconnected(call: Call): Boolean {
        cancelPending(call)
        val s = synchronized(lock) { session }
        if (s != null && s.call === call) {
            s.callEnded = true
            return true
        }
        // The machine hung up by itself and was already done by the time the phone reported the call as over.
        if (synchronized(lock) { finished.remove(call) }) return true
        val wasOurs = synchronized(lock) { owned.remove(call) }
        if (wasOurs) resetUi()
        return false
    }

    fun onCallRemoved(call: Call) {
        cancelPending(call)
        synchronized(lock) { finished.remove(call) }
    }

    /** The in-call service is going away: stop everything. */
    fun onServiceDestroyed() {
        val tasks = synchronized(lock) {
            val copy = pending.values.toList()
            pending.clear()
            copy
        }
        tasks.forEach { main.removeCallbacks(it) }
        val s = synchronized(lock) { session }
        s?.callEnded = true
    }

    /** "Pick up" on the call screen: the machine stops and the call carries on as a normal call. */
    fun takeOver(call: Call) {
        val s = synchronized(lock) { session }
        if (s == null || s.call !== call) {
            // The machine has answered but has not started talking yet: just give the call back. It is already being
            // answered, so it simply becomes an ordinary active call.
            val wasOurs = synchronized(lock) { owned.remove(call) }
            if (wasOurs) resetUi()
            return
        }
        s.takeOver = true
        // The call volume goes back right now (not when the machine's thread notices), so the person hears the caller at once.
        s.restoreAudio()
        main.post {
            val service = PixelInCallService.instance
            runCatching { service?.setAudioRoute(CallAudioState.ROUTE_WIRED_OR_EARPIECE) }
            runCatching { service?.requestMuted(false) }
            runCatching { service?.adoptAsNormalCall(call) }
        }
        resetUi()
    }

    // ------------------------------------------------------------------------------------------------------------
    // Timer, number rules, answering
    // ------------------------------------------------------------------------------------------------------------

    private fun cancelPending(call: Call) {
        val task = synchronized(lock) { pending.remove(call) }
        if (task != null) main.removeCallbacks(task)
    }

    private fun anotherCallIsLive(call: Call): Boolean =
        PixelInCallService.allCalls.any { it !== call && it.parent == null && it.state != Call.STATE_DISCONNECTED }

    private fun onTimerFired(service: PixelInCallService, call: Call, number: String, nameProvider: () -> String) {
        synchronized(lock) { pending.remove(call) }
        if (call.state != Call.STATE_RINGING) return
        val ctx = service.applicationContext
        val config = VoicemailSettings.get(ctx).current()
        if (!config.enabled || !hasMicPermission(ctx)) return
        // Never pick up over a call the person is already on.
        if (anotherCallIsLive(call)) return
        if (synchronized(lock) { session != null || owned.isNotEmpty() }) return

        // The "which numbers" rule can need a contacts lookup, so it is decided off the main thread.
        Thread({
            val saved = if (config.scope == VoicemailConfig.SCOPE_UNKNOWN) isSavedContact(ctx, number) else false
            val applies = config.appliesTo(number, saved)
            if (applies) main.post { answerNow(service, call, number, nameProvider) }
        }, "AshuVoicemailGate").start()
    }

    private fun isSavedContact(ctx: Context, number: String): Boolean {
        if (number.isBlank() || number == "Unknown") return false
        val app = ctx.applicationContext as? AshuDialerApp ?: return false
        return try {
            runBlocking { app.contactsRepository.lookupNameForNumber(number) } != null
        } catch (e: Exception) {
            false
        }
    }

    private fun answerNow(service: PixelInCallService, call: Call, number: String, nameProvider: () -> String) {
        if (call.state != Call.STATE_RINGING) return
        val ctx = service.applicationContext
        val config = VoicemailSettings.get(ctx).current()
        if (!config.enabled || !hasMicPermission(ctx)) return
        val mode = resolveMode(ctx, config)
        if (mode == AudioMode.NONE) return
        if (anotherCallIsLive(call)) return
        val taken = synchronized(lock) {
            if (session != null || owned.isNotEmpty()) false else owned.add(call)
        }
        if (!taken) return

        val name = runCatching { nameProvider() }.getOrDefault(number)
        _state.value = UiState(
            active = true,
            callHash = System.identityHashCode(call),
            phase = Phase.CONNECTING,
            maxMs = config.maxMessageSeconds * 1000L,
            callerName = name,
            callerNumber = number,
            mode = mode,
            capture = if (mode == AudioMode.REAL) Capture.MODULE else pickCapture(ctx)
        )
        try {
            call.answer(VideoProfile.STATE_AUDIO_ONLY)
        } catch (e: Exception) {
            Log.w(VM_TAG, "Could not pick up the call", e)
            synchronized(lock) { owned.remove(call) }
            resetUi()
            return
        }
        // Module mode: get the greeting ready as a sound file while the call connects.
        if (mode == AudioMode.REAL) startPrep(ctx, config)
        // If the phone never reports the call as active, let go of it.
        main.postDelayed({
            val stuck = synchronized(lock) { call in owned && session?.call !== call }
            if (stuck && call.state != Call.STATE_ACTIVE) {
                synchronized(lock) { owned.remove(call) }
                resetUi()
            }
        }, ANSWER_CONFIRM_MS)
    }

    private fun startSession(service: PixelInCallService, call: Call, nameProvider: () -> String) {
        val ctx = service.applicationContext
        val config = VoicemailSettings.get(ctx).current()
        val number = call.details?.handle?.schemeSpecificPart ?: "Unknown"
        val name = runCatching { nameProvider() }.getOrDefault(number)
        val callTime = call.details?.creationTimeMillis?.takeIf { it > 0L } ?: System.currentTimeMillis()
        val mode = resolveMode(ctx, config)
        if (mode == AudioMode.NONE) {
            // Switched off while the call was being picked up: do not leave the caller on an open line.
            synchronized(lock) { owned.remove(call) }
            resetUi()
            main.post { runCatching { call.disconnect() } }
            return
        }
        val created: VoicemailSession? = synchronized(lock) {
            if (session != null) null else VoicemailSession(ctx, call, number, name, callTime, config, mode).also { session = it }
        }
        val s = created ?: return
        _state.value = UiState(
            active = true,
            callHash = System.identityHashCode(call),
            phase = Phase.CONNECTING,
            maxMs = config.maxMessageSeconds * 1000L,
            callerName = name,
            callerNumber = number,
            mode = mode,
            capture = if (mode == AudioMode.REAL) Capture.MODULE else pickCapture(ctx)
        )
        VoicemailService.start(ctx)
        s.start()
    }

    // ------------------------------------------------------------------------------------------------------------
    // The greeting as a sound file (REAL mode): prepared while the call is being connected
    // ------------------------------------------------------------------------------------------------------------

    private var prep: GreetingPrep? = null

    private fun startPrep(ctx: Context, config: VoicemailConfig) {
        val p = GreetingPrep()
        synchronized(lock) { prep = p }
        Thread({
            try {
                val repo = VoicemailRepository.get(ctx)
                val library = if (config.greetingMode == VoicemailConfig.GREETING_RECORDED) repo.findGreeting(config.greetingId) else null
                if (library != null) {
                    p.file = repo.greetingFileFor(library)
                } else {
                    val out = File(ctx.cacheDir, "vm_greeting_tts.wav")
                    if (VoicemailAudio.synthesizeToFile(ctx, config, out) { false }) {
                        p.file = out
                    } else {
                        p.problem = "No voice could read the greeting. Install Google Speech Services (text-to-speech) or pick one of My greetings."
                    }
                }
            } catch (t: Throwable) {
                Log.w(VM_TAG, "Preparing the greeting failed", t)
                p.problem = "The greeting could not be prepared"
            } finally {
                p.done.countDown()
            }
        }, "AshuVoicemailPrep").start()
    }

    /** The greeting file being prepared for this call (started now if nothing started it yet). */
    internal fun takePrep(ctx: Context, config: VoicemailConfig): GreetingPrep {
        val existing = synchronized(lock) {
            val current = prep
            prep = null
            current
        }
        if (existing != null) return existing
        startPrep(ctx, config)
        val started = synchronized(lock) {
            val current = prep
            prep = null
            current
        }
        return started ?: GreetingPrep().also { it.done.countDown() }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Used by the session
    // ------------------------------------------------------------------------------------------------------------

    internal fun setPhase(phase: Phase) {
        val now = _state.value
        _state.value = now.copy(
            phase = phase,
            recordingStartedAt = if (phase == Phase.RECORDING) SystemClock.elapsedRealtime() else now.recordingStartedAt
        )
    }

    internal fun setCapture(capture: Capture) {
        _state.value = _state.value.copy(capture = capture)
    }

    internal fun onLevel(level: Int, elapsedMs: Long) {
        _state.value = _state.value.copy(level = level, recordedMs = elapsedMs)
    }

    private fun resetUi() {
        _state.value = UiState()
    }

    private fun finishSession(s: VoicemailSession) {
        synchronized(lock) {
            owned.remove(s.call)
            if (session === s) session = null
            // Not for a call the person took over (it carries on as a normal call) and not for one that is already over.
            if (!s.takeOver && !s.callEnded) finished.add(s.call)
        }
        resetUi()
    }

    /** Everything that happens after the machine is done with the call. Runs on the session's own thread. */
    internal fun conclude(s: VoicemailSession) {
        val ctx = s.ctx
        val repo = VoicemailRepository.get(ctx)
        s.restoreAudio()

        if (s.takeOver) {
            // The person took the call themselves: nothing is kept, nothing is logged here.
            s.recordedFile?.let { runCatching { it.delete() } }
            finishSession(s)
            VoicemailService.stop(ctx)
            return
        }

        // The machine is done (or the caller already left): hang up if the caller is still on the line.
        if (!s.callEnded) {
            main.post { runCatching { s.call.disconnect() } }
        }

        var saved: VoicemailMessage? = null
        val file = s.recordedFile
        val result = s.recordResult
        if (file != null && result != null) {
            val worthKeeping = result.ok && result.durationMs >= 1_500L && (result.voiceHeard || result.peak >= 3_000)
            if (worthKeeping) {
                // Only a .wav can be levelled / measured by its size; a message captured through Shizuku is an .m4a.
                val isWav = file.name.endsWith(".wav", ignoreCase = true)
                if (isWav) VoiceRecorder.normalize(file)
                val length = (if (isWav) VoiceRecorder.durationMs(file) else 0L).takeIf { it > 0L } ?: result.durationMs
                val message = VoicemailMessage(
                    id = System.currentTimeMillis(),
                    number = s.number,
                    name = s.name,
                    callTimeMillis = s.callTimeMillis,
                    durationMs = length,
                    fileName = file.name
                )
                repo.add(message)
                repo.reportProblem(null)
                saved = message
            } else {
                runCatching { file.delete() }
                if (!result.ok) repo.reportProblem(result.problem)
            }
        } else {
            file?.let { runCatching { it.delete() } }
        }
        s.problem?.let { repo.reportProblem(it) }

        finishSession(s)
        VoicemailService.stop(ctx)

        if (saved != null) {
            VoicemailNotifications.showNewMessage(ctx, saved, repo.unreadCount.value)
        }
        runCatching {
            CallNotificationHelper.showMissedCallNotification(ctx, callerName = s.name, callerNumber = s.number)
        }
        settleCallLog(ctx, s)
    }

    /**
     * The phone logs a call the machine picked up as "incoming, answered". The person never answered it, so it is turned
     * into a MISSED call in the system call log and pulled into Recents. If that is not possible (no call-log access, or
     * the phone wrote no entry) the call is simply added to Recents as missed.
     */
    private fun settleCallLog(ctx: Context, s: VoicemailSession) {
        val app = ctx.applicationContext as? AshuDialerApp ?: return
        val fixed = try {
            markLogAsMissed(ctx, s.number, s.callTimeMillis)
        } catch (e: Exception) {
            Log.w(VM_TAG, "Could not fix the system call log", e)
            false
        }
        try {
            runBlocking {
                if (fixed) {
                    app.callLogRepository.syncFromSystem(app.systemCallLogRepository)
                } else {
                    app.callLogRepository.logCall(number = s.number, name = s.name, direction = CallDirection.MISSED)
                }
            }
        } catch (e: Exception) {
            Log.w(VM_TAG, "Could not update Recents", e)
        }
    }

    private fun markLogAsMissed(ctx: Context, number: String, callTimeMillis: Long): Boolean {
        val read = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALL_LOG)
        val write = ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_CALL_LOG)
        if (read != PackageManager.PERMISSION_GRANTED || write != PackageManager.PERMISSION_GRANTED) return false

        val resolver = ctx.contentResolver
        val since = callTimeMillis - 20_000L
        val wantBlank = number.isBlank() || number == "Unknown"
        // Telecom writes its own row a moment after the call ends, so look for it a few times.
        for (attempt in 0 until 7) {
            Thread.sleep(if (attempt == 0) 1_200L else 1_400L)
            var foundId = -1L
            resolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER),
                "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DATE} >= ?",
                arrayOf(CallLog.Calls.INCOMING_TYPE.toString(), since.toString()),
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val rowNumber = cursor.getString(1).orEmpty()
                    val same = if (wantBlank) {
                        rowNumber.isBlank()
                    } else {
                        rowNumber == number || phoneNumbersMatch(rowNumber, number)
                    }
                    if (same) {
                        foundId = cursor.getLong(0)
                        break
                    }
                }
            }
            if (foundId >= 0L) {
                val values = ContentValues().apply {
                    put(CallLog.Calls.TYPE, CallLog.Calls.MISSED_TYPE)
                    put(CallLog.Calls.DURATION, 0)
                    put(CallLog.Calls.NEW, 1)
                    put(CallLog.Calls.IS_READ, 0)
                }
                val updated = resolver.update(
                    ContentUris.withAppendedId(CallLog.Calls.CONTENT_URI, foundId), values, null, null
                )
                return updated > 0
            }
        }
        return false
    }
}

/** The greeting for one call as a sound file (REAL mode). [done] opens when it is ready or when preparing failed. */
internal class GreetingPrep {
    val done = CountDownLatch(1)

    @Volatile
    var file: File? = null

    @Volatile
    var problem: String? = null
}

/** One call being handled by the answering machine. Runs on its own thread. */
internal class VoicemailSession(
    val ctx: Context,
    val call: Call,
    val number: String,
    val name: String,
    val callTimeMillis: Long,
    val config: VoicemailConfig,
    val mode: VoicemailEngine.AudioMode
) {
    @Volatile
    var callEnded = false

    @Volatile
    var takeOver = false

    @Volatile
    var recordedFile: File? = null

    @Volatile
    var recordResult: VoiceRecorder.Result? = null

    /** A problem worth telling the person about (for example: no voice could read the greeting). */
    @Volatile
    var problem: String? = null

    private var savedVolume: Int = -1

    private fun stopped(): Boolean = callEnded || takeOver

    fun start() {
        Thread({ runAll() }, "AshuVoicemail").start()
    }

    private fun runAll() {
        try {
            body()
        } catch (e: Throwable) {
            Log.e(VM_TAG, "The answering machine hit an error", e)
            problem = "Something went wrong while taking the message"
        } finally {
            try {
                VoicemailEngine.conclude(this)
            } catch (e: Throwable) {
                Log.e(VM_TAG, "The answering machine could not finish up", e)
            }
        }
    }

    private fun pause(ms: Long): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < end) {
            if (stopped()) return false
            Thread.sleep(40L)
        }
        return !stopped()
    }

    private fun body() {
        if (mode == VoicemailEngine.AudioMode.REAL) bodyReal() else bodyBasic()
    }

    /**
     * MODULE MODE. The call stays on the earpiece at the lowest volume (the person hears nothing). The greeting and the beep
     * are played INTO the call, and the caller's voice is recorded straight from the call stream.
     */
    private fun bodyReal() {
        VoicemailEngine.setCapture(VoicemailEngine.Capture.MODULE)
        val audio = ctx.getSystemService(AudioManager::class.java)
        if (audio != null) {
            savedVolume = runCatching { audio.getStreamVolume(AudioManager.STREAM_VOICE_CALL) }.getOrDefault(-1)
            val lowest = runCatching { audio.getStreamMinVolume(AudioManager.STREAM_VOICE_CALL) }.getOrDefault(1)
            runCatching { audio.setStreamVolume(AudioManager.STREAM_VOICE_CALL, lowest, 0) }
        }
        val muteMic = PrivilegedAudio.switchOn(ctx, PrivilegedAudio.SWITCH_MUTE_MIC, false)
        Handler(Looper.getMainLooper()).post {
            val service = PixelInCallService.instance
            runCatching { service?.setAudioRoute(CallAudioState.ROUTE_WIRED_OR_EARPIECE) }
            runCatching { service?.requestMuted(muteMic) }
        }

        VoicemailEngine.setPhase(VoicemailEngine.Phase.GREETING)
        val prep = VoicemailEngine.takePrep(ctx, config)
        // Let the audio path of the new call settle, then find a way into the call with a silent probe.
        if (!pause(900L)) return
        val route = UplinkAudio.open(ctx) { stopped() }
        if (stopped()) return
        if (route == null) {
            problem = "The module is installed, but this phone did not let the app send sound into the call. " +
                "Open the module's Diagnostics, or turn on Basic loudspeaker mode in Voicemail > Setup."
            return
        }
        Log.i(VM_TAG, "Sending the greeting into the call: ${route.note}")

        val waitUntil = SystemClock.elapsedRealtime() + 25_000L
        while (!prep.done.await(100, TimeUnit.MILLISECONDS)) {
            if (stopped() || SystemClock.elapsedRealtime() > waitUntil) break
        }
        if (stopped()) return
        val greeting = prep.file
        if (greeting == null) {
            problem = prep.problem ?: "The greeting could not be prepared"
        } else {
            UplinkAudio.play(route, greeting) { stopped() }
        }
        if (stopped()) return
        UplinkAudio.play(route, UplinkAudio.beepFile(ctx)) { stopped() }
        if (stopped()) return

        VoicemailEngine.setPhase(VoicemailEngine.Phase.RECORDING)
        val repo = VoicemailRepository.get(ctx)
        val out = repo.newMessageFile()
        recordedFile = out
        val rules = VoiceRecorder.Rules(
            maxMs = config.maxMessageSeconds * 1000L,
            giveUpIfNoVoiceMs = 12_000L,
            endAfterQuietMs = 6_000L,
            detectBlockedMic = true
        )
        val startedAt = SystemClock.elapsedRealtime()
        recordResult = VoiceRecorder(ctx).record(out, rules, { stopped() }, VoiceRecorder.PRIVILEGED_SOURCES) { level ->
            VoicemailEngine.onLevel(level, SystemClock.elapsedRealtime() - startedAt)
        }
    }

    /** The Shizuku capture being started on a helper thread, so the greeting does not have to wait for it. */
    private class Arming(val recorder: ShizukuMessageRecorder, val file: File) {
        val done = CountDownLatch(1)

        @Volatile
        var ok = false
    }

    /** Loudspeaker on, microphone on, call volume at the top: the caller hears the greeting through the phone's own microphone. */
    private fun goLoud(audio: AudioManager?) {
        if (audio != null) {
            runCatching {
                audio.setStreamVolume(
                    AudioManager.STREAM_VOICE_CALL,
                    audio.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL),
                    0
                )
            }
        }
        Handler(Looper.getMainLooper()).post {
            val service = PixelInCallService.instance
            runCatching { service?.requestMuted(false) }
            runCatching { service?.setAudioRoute(CallAudioState.ROUTE_SPEAKER) }
        }
    }

    /** Back to the earpiece at the lowest volume with the microphone off: the person hears nothing from the call. */
    private fun goQuiet(audio: AudioManager?) {
        if (audio != null) {
            val lowest = runCatching { audio.getStreamMinVolume(AudioManager.STREAM_VOICE_CALL) }.getOrDefault(1)
            runCatching { audio.setStreamVolume(AudioManager.STREAM_VOICE_CALL, lowest, 0) }
        }
        Handler(Looper.getMainLooper()).post {
            val service = PixelInCallService.instance
            runCatching { service?.setAudioRoute(CallAudioState.ROUTE_WIRED_OR_EARPIECE) }
            runCatching { service?.requestMuted(true) }
        }
    }

    /**
     * BASIC MODE (no module). The greeting goes out on the LOUDSPEAKER (call volume up, microphone on) and the phone's own
     * microphone carries it to the caller. The caller's message is then recorded:
     *  - SILENTLY when the module or Shizuku (no root needed) can capture the call: the phone drops back to the earpiece at the
     *    lowest volume with the microphone off, so the person hears nothing;
     *  - through the microphone from the loudspeaker otherwise (the person hears the caller), or when a silent capture did not
     *    work, so a message is never lost.
     */
    private fun bodyBasic() {
        val repo = VoicemailRepository.get(ctx)
        val capture = VoicemailEngine.pickCapture(ctx)
        VoicemailEngine.setCapture(capture)

        val audio = ctx.getSystemService(AudioManager::class.java)
        if (audio != null) {
            savedVolume = runCatching { audio.getStreamVolume(AudioManager.STREAM_VOICE_CALL) }.getOrDefault(-1)
        }
        goLoud(audio)

        // Shizuku: the capture is started now (paused) on its own thread, so it is ready the moment the beep ends.
        var arming: Arming? = null
        if (capture == VoicemailEngine.Capture.SHIZUKU) {
            val base = repo.newMessageFile()
            val m4a = File(base.parentFile, base.nameWithoutExtension + ShizukuMessageRecorder.EXTENSION)
            val armed = Arming(ShizukuMessageRecorder(ctx), m4a)
            arming = armed
            Thread({
                try {
                    armed.ok = armed.recorder.arm(m4a)
                } catch (e: Throwable) {
                    Log.w(VM_TAG, "Shizuku could not be started for the message", e)
                } finally {
                    armed.done.countDown()
                }
            }, "AshuVoicemailArm").start()
        }

        try {
            val speakerDeadline = SystemClock.elapsedRealtime() + 2_000L
            while (SystemClock.elapsedRealtime() < speakerDeadline && !stopped()) {
                if (PixelInCallService.callAudioState?.route == CallAudioState.ROUTE_SPEAKER) break
                Thread.sleep(80L)
            }
            // A moment for the audio path to settle, so the caller hears the greeting from its very first word.
            if (!pause(1_300L)) return

            // 1. the greeting
            VoicemailEngine.setPhase(VoicemailEngine.Phase.GREETING)
            var played = false
            val library = if (config.greetingMode == VoicemailConfig.GREETING_RECORDED) repo.findGreeting(config.greetingId) else null
            if (library != null) {
                played = VoicemailAudio.playFile(ctx, repo.greetingFileFor(library), VoicemailAudio.USAGE_IN_CALL) { stopped() }
            }
            if (!played && !stopped()) {
                played = VoicemailAudio.speak(ctx, config, VoicemailAudio.USAGE_IN_CALL) { stopped() }
                if (!played && !stopped()) {
                    problem = "No voice could read the greeting. Install Google Speech Services (text-to-speech) or record your own greeting."
                }
            }
            if (stopped()) return

            // 2. the beep
            VoicemailAudio.beep(AudioManager.STREAM_VOICE_CALL) { stopped() }
            if (stopped()) return

            // 3. the caller's message
            val rules = VoiceRecorder.Rules(
                maxMs = config.maxMessageSeconds * 1000L,
                giveUpIfNoVoiceMs = 12_000L,
                endAfterQuietMs = 6_000L,
                detectBlockedMic = true
            )

            // The loudspeaker + microphone way. Used when nothing silent is available, and as the safety net when it failed.
            fun byMicrophone() {
                goLoud(audio)
                VoicemailEngine.setCapture(VoicemailEngine.Capture.MIC)
                VoicemailEngine.setPhase(VoicemailEngine.Phase.RECORDING)
                val out = repo.newMessageFile()
                recordedFile = out
                val startedAt = SystemClock.elapsedRealtime()
                recordResult = VoiceRecorder(ctx).record(out, rules, { stopped() }) { level ->
                    VoicemailEngine.onLevel(level, SystemClock.elapsedRealtime() - startedAt)
                }
            }

            when (capture) {
                VoicemailEngine.Capture.MODULE -> {
                    goQuiet(audio)
                    VoicemailEngine.setPhase(VoicemailEngine.Phase.RECORDING)
                    val out = repo.newMessageFile()
                    recordedFile = out
                    val startedAt = SystemClock.elapsedRealtime()
                    val result = VoiceRecorder(ctx).record(out, rules, { stopped() }, VoiceRecorder.PRIVILEGED_SOURCES) { level ->
                        VoicemailEngine.onLevel(level, SystemClock.elapsedRealtime() - startedAt)
                    }
                    if (result.ok || stopped()) {
                        recordResult = result
                    } else {
                        Log.w(VM_TAG, "The silent capture did not work (${result.problem}); using the loudspeaker instead")
                        runCatching { out.delete() }
                        byMicrophone()
                    }
                }
                VoicemailEngine.Capture.SHIZUKU -> {
                    val armed = arming
                    val ready = armed != null && armed.done.await(8, TimeUnit.SECONDS) && armed.ok
                    if (armed != null && ready) {
                        goQuiet(audio)
                        VoicemailEngine.setPhase(VoicemailEngine.Phase.RECORDING)
                        recordedFile = armed.file
                        val startedAt = SystemClock.elapsedRealtime()
                        val result = armed.recorder.record(rules, { stopped() }) { level ->
                            VoicemailEngine.onLevel(level, SystemClock.elapsedRealtime() - startedAt)
                        }
                        if (result.ok || stopped()) {
                            recordResult = result
                        } else {
                            Log.w(VM_TAG, "Shizuku could not capture the call (${result.problem}); using the loudspeaker instead")
                            runCatching { armed.file.delete() }
                            byMicrophone()
                        }
                    } else {
                        Log.w(VM_TAG, "Shizuku was not ready in time; using the loudspeaker instead")
                        byMicrophone()
                    }
                }
                else -> byMicrophone()
            }
        } finally {
            val armed = arming
            if (armed != null) {
                // The machine can stop (caller hung up, person picked up) while Shizuku is still starting: let that finish, then close.
                armed.done.await(13, TimeUnit.SECONDS)
                armed.recorder.release()
                if (recordedFile?.absolutePath != armed.file.absolutePath) runCatching { armed.file.delete() }
            }
        }
    }

    /** Puts the call volume back the way the person had it. */
    @Synchronized
    fun restoreAudio() {
        if (savedVolume < 0) return
        val audio = ctx.getSystemService(AudioManager::class.java)
        runCatching { audio?.setStreamVolume(AudioManager.STREAM_VOICE_CALL, savedVolume, 0) }
        savedVolume = -1
    }
}
