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
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.ashudialer.app.appcalls.AppCallRecordingEngine
import com.ashudialer.app.appcalls.IShellService
import com.ashudialer.app.appcalls.ShizukuConnectionManager
import com.ashudialer.app.appcalls.recording.RecordingPrefs
import com.ashudialer.app.appcalls.scrcpy.ScrcpyAudioCodec
import com.ashudialer.app.appcalls.scrcpy.ScrcpyAudioSource
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File

/**
 * Taking a caller's message WITHOUT root: the same Shizuku-powered capture the call recorder uses, but used by the answering
 * machine to record the caller's voice straight from the call, so the phone does not have to play the caller on the
 * loudspeaker and the person hears nothing.
 *
 * How the answering machine uses it:
 *  1. [arm] right before the greeting: the capture starts but is PAUSED (the codec header is read, no sound is kept), so there
 *     is no start-up delay later;
 *  2. [record] right after the beep: the capture is un-paused and the message is kept until the caller hangs up, the person
 *     ends / picks up, or the longest length is reached.
 *
 * The message is an .m4a file. If a source delivers nothing but silence, the next source is tried on a fresh file.
 */
internal class ShizukuMessageRecorder(context: Context) {

    private val appContext = context.applicationContext
    private val manager = ShizukuConnectionManager(appContext)
    private var engine = AppCallRecordingEngine(appContext)
    private var shell: IShellService? = null
    private var target: File? = null
    private var sources: List<ScrcpyAudioSource> = emptyList()
    private var sourceIndex = 0
    private var released = false

    /** The sound source in use now (for the diagnostics log). */
    val sourceName: String
        get() = sources.getOrNull(sourceIndex)?.cliKey ?: "none"

    companion object {
        private const val TAG = "ShizukuMessageRec"
        const val EXTENSION = ".m4a"

        /** Shizuku is running and this app has been allowed to use it. */
        fun ready(context: Context): Boolean =
            ShizukuConnectionManager.isAvailable() && ShizukuConnectionManager.hasPermission(context)
    }

    /** The order in which sources are tried. Only the caller's side first: nothing of our own greeting leaks into the message. */
    private fun buildSources(): List<ScrcpyAudioSource> {
        val order = LinkedHashSet<ScrcpyAudioSource>()
        order.add(ScrcpyAudioSource.VOICE_CALL_DOWNLINK)
        order.add(ScrcpyAudioSource.VOICE_CALL)
        val configured = runCatching { RecordingPrefs(appContext).audioSource }.getOrNull()
        if (configured != null && configured != ScrcpyAudioSource.MIC && configured != ScrcpyAudioSource.VOICE_CALL_UPLINK) {
            order.add(configured)
        }
        order.add(ScrcpyAudioSource.VOICE_COMMUNICATION)
        return order.filter { it.minApi <= Build.VERSION.SDK_INT }
    }

    /**
     * Starts the capture into [file] (PAUSED). Returns false when Shizuku could not deliver a capture; nothing is left running
     * then. Blocks for a few seconds: call it from the session's own thread.
     */
    fun arm(file: File): Boolean {
        if (!ready(appContext)) return false
        val service = try {
            runBlocking { withTimeout(10_000L) { manager.getShellService() } }
        } catch (e: Exception) {
            Log.w(TAG, "The Shizuku helper could not be reached", e)
            return false
        }
        shell = service
        target = file
        sources = buildSources()
        sourceIndex = 0
        return startCurrent(paused = true)
    }

    private fun startCurrent(paused: Boolean): Boolean {
        val service = shell ?: return false
        val file = target ?: return false
        while (sourceIndex < sources.size) {
            val source = sources[sourceIndex]
            try {
                engine.isPaused = paused
                engine.start(service, file, source, ScrcpyAudioCodec.AAC)
                // A helper that cannot capture this source ends within a moment; one that works keeps reading.
                val deadline = SystemClock.elapsedRealtime() + 1_800L
                var alive = true
                while (SystemClock.elapsedRealtime() < deadline) {
                    if (!engine.isReading) {
                        alive = false
                        break
                    }
                    Thread.sleep(100L)
                }
                if (alive) {
                    Log.i(TAG, "Capturing the caller with source ${source.cliKey}")
                    return true
                }
                Log.w(TAG, "Source ${source.cliKey} did not start, trying the next one")
            } catch (e: Exception) {
                Log.w(TAG, "Source ${source.cliKey} failed to start: ${e.message}")
            }
            runCatching { engine.cancel(service) }
            engine = AppCallRecordingEngine(appContext)
            sourceIndex++
        }
        return false
    }

    /**
     * Keeps the message from now on. Blocks until it is over ([stopRequested], the longest length in [rules], or nothing but
     * silence for the whole "give up" time), then closes the capture. The result describes what was kept.
     */
    fun record(rules: VoiceRecorder.Rules, stopRequested: () -> Boolean, onLevel: (Int) -> Unit): VoiceRecorder.Result {
        val started = SystemClock.elapsedRealtime()
        engine.isPaused = false
        var peak = 0
        var heard = false
        var problem: String? = null
        var lastSwitchAt = started
        try {
            while (!stopRequested()) {
                val now = SystemClock.elapsedRealtime()
                val elapsed = now - started

                // Only the capture API that the build has always had is used here. The engine says whether it is
                // delivering digital silence; anything else counts as sound. The level meter is a simple "sound / no sound".
                val sound = engine.framesCaptured > 25L && !engine.isCapturingSilence
                val level = if (sound) 6_000 else 0
                if (level > peak) peak = level
                onLevel(level)
                if (sound) heard = true

                if (!engine.isReading && elapsed > 1_500L) {
                    problem = "The recording helper stopped"
                    break
                }
                if (elapsed >= rules.maxMs) break
                if (rules.giveUpIfNoVoiceMs > 0L && !heard && elapsed >= rules.giveUpIfNoVoiceMs) break

                // This source is delivering digital silence only: start the next one on a fresh file.
                if (now - lastSwitchAt >= 6_000L && engine.framesCaptured >= 150L && engine.isCapturingSilence &&
                    sourceIndex + 1 < sources.size
                ) {
                    val service = shell
                    if (service != null) {
                        Log.w(TAG, "Source ${sources[sourceIndex].cliKey} gave only silence, switching")
                        runCatching { engine.cancel(service) }
                        engine = AppCallRecordingEngine(appContext)
                        sourceIndex++
                        if (!startCurrent(paused = false)) {
                            problem = "Shizuku could not capture the call"
                            break
                        }
                        lastSwitchAt = SystemClock.elapsedRealtime()
                    }
                }
                Thread.sleep(100L)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Recording the message failed", e)
            problem = "The message could not be recorded"
        } finally {
            release()
        }
        val duration = SystemClock.elapsedRealtime() - started
        return VoiceRecorder.Result(problem == null, duration, peak, heard, problem)
    }

    /** Stops the capture and closes the file (safe to call more than once, and when [arm] failed). */
    fun release() {
        if (released) return
        released = true
        val service = shell
        runCatching { engine.stop(service) }
        runCatching { manager.unbind() }
        shell = null
    }
}
