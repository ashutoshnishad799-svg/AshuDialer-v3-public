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

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

/**
 * A safety net for phones whose own ringer stays quiet for this app (seen on Xiaomi HyperOS / MIUI: the call vibrates ONCE and
 * the notification arrives without any sound).
 *
 * Android's Telecom normally plays the ringtone and the ring vibration itself. This object waits a moment after a call starts
 * ringing and asks the audio system whether a ringtone is really playing. If one is, it does nothing at all (so a normal phone
 * never rings twice). If none is, the app rings by itself - the phone's ringtone on a loop, and the vibration pattern of the
 * call (the one chosen for that contact, or the default) repeating - until the call is answered, ends, or the person presses
 * a volume / power button.
 *
 * It follows the phone's own rules: nothing in silent mode, vibration only in vibrate mode, and nothing during Do Not Disturb.
 */
object IncomingRinger {

    private const val TAG = "IncomingRinger"

    /** How long Telecom gets to start its own ringtone before the app steps in. */
    private const val CHECK_DELAY_MS = 1_500L

    private val handler = Handler(Looper.getMainLooper())
    private var pendingCheck: Runnable? = null
    private var generation = 0
    private var tone: Ringtone? = null
    private var vibrator: Vibrator? = null

    @Volatile
    var isRinging: Boolean = false
        private set

    /** A call just started ringing. [pattern] is the vibration pattern for this caller. */
    @Synchronized
    fun onRingStart(context: Context, pattern: VibrationPattern) {
        val app = context.applicationContext
        stop()
        val mine = ++generation
        val task = Runnable {
            synchronized(this) {
                if (mine != generation) return@Runnable
                pendingCheck = null
            }
            try {
                ringIfThePhoneDoesNot(app, pattern, mine)
            } catch (e: Exception) {
                Log.w(TAG, "The backup ringer could not start", e)
            }
        }
        pendingCheck = task
        handler.postDelayed(task, CHECK_DELAY_MS)
    }

    /** The call was answered, ended, or the ringer was silenced: everything the app started stops. */
    @Synchronized
    fun stop() {
        generation++
        pendingCheck?.let { handler.removeCallbacks(it) }
        pendingCheck = null
        if (!isRinging && tone == null && vibrator == null) return
        isRinging = false
        try {
            tone?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Could not stop the ringtone", e)
        }
        tone = null
        try {
            vibrator?.cancel()
        } catch (e: Exception) {
            Log.w(TAG, "Could not stop the vibration", e)
        }
        vibrator = null
    }

    /** True when some app (Telecom, in practice) is playing a ringtone right now. */
    private fun systemIsRinging(audio: AudioManager): Boolean = try {
        audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE }
    } catch (e: Exception) {
        false
    }

    @Synchronized
    private fun ringIfThePhoneDoesNot(context: Context, pattern: VibrationPattern, mine: Int) {
        if (mine != generation) return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        if (systemIsRinging(audio)) {
            Log.i(TAG, "The phone is ringing by itself; nothing to add")
            return
        }
        val ringerMode = audio.ringerMode
        if (ringerMode == AudioManager.RINGER_MODE_SILENT) return

        // Do Not Disturb: stay out of the way (the phone's own rules decide which callers may ring).
        val notifications = context.getSystemService(NotificationManager::class.java)
        val filter = notifications?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
        if (filter != NotificationManager.INTERRUPTION_FILTER_ALL && filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN) return

        Log.i(TAG, "The phone is not ringing: the app rings (ringer mode $ringerMode)")
        isRinging = true
        if (ringerMode == AudioManager.RINGER_MODE_NORMAL && audio.getStreamVolume(AudioManager.STREAM_RING) > 0) {
            startTone(context)
        }
        startVibration(context, pattern)
    }

    private fun startTone(context: Context) {
        try {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: return
            val ringtone = RingtoneManager.getRingtone(context, uri) ?: return
            ringtone.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            ringtone.isLooping = true
            ringtone.play()
            tone = ringtone
        } catch (e: Exception) {
            Log.w(TAG, "The ringtone could not be played", e)
        }
    }

    private fun startVibration(context: Context, pattern: VibrationPattern) {
        try {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (v == null || !v.hasVibrator()) return
            // The caller's pattern, then a pause, over and over (index 0 = start again from the top).
            val timings = pattern.timings + longArrayOf(900L)
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            @Suppress("DEPRECATION")
            v.vibrate(VibrationEffect.createWaveform(timings, 0), attributes)
            vibrator = v
        } catch (e: Exception) {
            Log.w(TAG, "The ring vibration could not start", e)
        }
    }
}
