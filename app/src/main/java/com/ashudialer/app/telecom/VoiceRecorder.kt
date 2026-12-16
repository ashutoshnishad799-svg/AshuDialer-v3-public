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
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Records the microphone into a plain 16 kHz, 16-bit, mono WAV file (the answering machine's messages and the person's
 * own recorded greeting). WAV is used on purpose: no encoder that some phones lack, and the level of every 100 ms block
 * is known while recording, which is what the "caller stopped talking" detection needs.
 *
 * [record] BLOCKS until recording ends - call it from a background thread.
 */
class VoiceRecorder(context: Context) {

    private val appContext = context.applicationContext

    /** When to stop on its own. [stopRequested] passed to [record] can always end it earlier. */
    class Rules(
        /** Hard limit on the length of the recording. */
        val maxMs: Long,
        /** Stop if no voice at all was heard for this long (0 = never). */
        val giveUpIfNoVoiceMs: Long = 0L,
        /** Stop when a voice was heard and then it has been quiet for this long (0 = never). */
        val endAfterQuietMs: Long = 0L,
        /**
         * True during a phone call: if the phone hands us nothing but digital silence for the first moments, the
         * microphone is being blocked, and the next audio source is tried.
         */
        val detectBlockedMic: Boolean = false
    )

    class Result(
        val ok: Boolean,
        val durationMs: Long,
        /** Loudest sample seen (0..32767). */
        val peak: Int,
        /** True if something louder than the background noise was heard. */
        val voiceHeard: Boolean,
        /** Why it failed, in plain words (null when [ok]). */
        val problem: String? = null
    )

    private class Attempt(val result: Result, val blocked: Boolean)

    fun record(
        file: File,
        rules: Rules,
        stopRequested: () -> Boolean,
        sources: IntArray = SOURCES,
        onLevel: (Int) -> Unit = {}
    ): Result {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return Result(false, 0L, 0, false, "The microphone permission is off")
        }
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) return Result(false, 0L, 0, false, "This phone cannot record sound the way the app needs")
        val bufferBytes = maxOf(minBuffer * 2, 16_384)

        var blockedResult: Result? = null
        for (source in sources) {
            if (stopRequested()) break
            val outcome: Attempt? = try {
                attempt(source, bufferBytes, file, rules, stopRequested, onLevel)
            } catch (e: Exception) {
                Log.w(TAG, "Recording with source $source failed", e)
                null
            }
            if (outcome == null) continue
            if (outcome.blocked) {
                blockedResult = outcome.result
                continue
            }
            return outcome.result
        }
        return blockedResult
            ?: Result(false, 0L, 0, false, "The microphone could not be opened")
    }

    private fun attempt(
        source: Int,
        bufferBytes: Int,
        file: File,
        rules: Rules,
        stopRequested: () -> Boolean,
        onLevel: (Int) -> Unit
    ): Attempt? {
        val raf: RandomAccessFile = try {
            RandomAccessFile(file, "rw")
        } catch (e: Exception) {
            Log.w(TAG, "Could not open ${file.name}", e)
            return Attempt(Result(false, 0L, 0, false, "The message could not be saved on this phone"), false)
        }
        val recorder = try {
            AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferBytes)
        } catch (e: Exception) {
            runCatching { raf.close() }
            throw e
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            runCatching { raf.close() }
            return null
        }

        var totalSamples = 0L
        var peak = 0
        var voiceHeard = false
        var blocked = false
        var problem: String? = null
        var started = false
        try {
            raf.setLength(0L)
            raf.write(wavHeader(0L))
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                return null
            }
            started = true

            val samples = ShortArray(SAMPLE_RATE / 10) // 100 ms per block
            val bytes = ByteArray(samples.size * 2)
            var noise = 80.0
            var lastVoiceAtMs = 0L

            while (!stopRequested()) {
                val n = recorder.read(samples, 0, samples.size)
                if (n < 0) {
                    problem = "The microphone stopped working (error $n)"
                    break
                }
                if (n == 0) continue

                var sumSquares = 0.0
                var blockPeak = 0
                for (i in 0 until n) {
                    val v = samples[i].toInt()
                    val a = abs(v)
                    if (a > blockPeak) blockPeak = a
                    sumSquares += v.toDouble() * v.toDouble()
                    bytes[i * 2] = (v and 0xFF).toByte()
                    bytes[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
                }
                raf.write(bytes, 0, n * 2)
                totalSamples += n.toLong()
                if (blockPeak > peak) peak = blockPeak

                val rms = sqrt(sumSquares / n)
                val elapsedMs = totalSamples * 1000L / SAMPLE_RATE
                val threshold = maxOf(200.0, noise * 3.0)
                if (rms >= threshold) {
                    voiceHeard = true
                    lastVoiceAtMs = elapsedMs
                } else {
                    noise = noise * 0.9 + rms * 0.1
                }
                onLevel(blockPeak)

                if (rules.detectBlockedMic && elapsedMs >= BLOCKED_CHECK_MS && peak <= 2) {
                    blocked = true
                    break
                }
                if (elapsedMs >= rules.maxMs) break
                if (rules.giveUpIfNoVoiceMs > 0L && !voiceHeard && elapsedMs >= rules.giveUpIfNoVoiceMs) break
                if (rules.endAfterQuietMs > 0L && voiceHeard && elapsedMs - lastVoiceAtMs >= rules.endAfterQuietMs) break
            }
        } finally {
            if (started) runCatching { recorder.stop() }
            runCatching { recorder.release() }
            runCatching {
                raf.seek(0L)
                raf.write(wavHeader(totalSamples * 2L))
            }
            runCatching { raf.close() }
        }

        val durationMs = totalSamples * 1000L / SAMPLE_RATE
        val result = if (blocked) {
            Result(false, durationMs, peak, false, "The phone blocked the microphone during the call")
        } else {
            Result(problem == null, durationMs, peak, voiceHeard, problem)
        }
        return Attempt(result, blocked)
    }

    companion object {
        private const val TAG = "VoiceRecorder"
        const val SAMPLE_RATE = 16_000
        private const val BLOCKED_CHECK_MS = 1_500L
        private const val HEADER_BYTES = 44

        /**
         * Module mode: the caller's voice straight from the call stream (needs the system permission the Ashu Dialer module
         * grants), the whole call as the fallback.
         */
        val PRIVILEGED_SOURCES = intArrayOf(
            MediaRecorder.AudioSource.VOICE_DOWNLINK,
            MediaRecorder.AudioSource.VOICE_CALL
        )

        /** Sources tried in this order. During a call some phones only give audio on one of them. */
        private val SOURCES = intArrayOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        )

        /** The 44-byte header of a PCM WAV file holding [dataBytes] bytes of sound. */
        private fun wavHeader(dataBytes: Long): ByteArray {
            val byteRate = SAMPLE_RATE * 2
            val buffer = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
            buffer.putInt((36L + dataBytes).toInt())
            buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
            buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
            buffer.putInt(16)
            buffer.putShort(1)           // PCM
            buffer.putShort(1)           // mono
            buffer.putInt(SAMPLE_RATE)
            buffer.putInt(byteRate)
            buffer.putShort(2)           // block align
            buffer.putShort(16)          // bits per sample
            buffer.put("data".toByteArray(Charsets.US_ASCII))
            buffer.putInt(dataBytes.toInt())
            return buffer.array()
        }

        /** Length of a WAV file written by this class, in milliseconds. */
        fun durationMs(file: File): Long =
            if (file.exists() && file.length() > HEADER_BYTES) (file.length() - HEADER_BYTES) / 32L else 0L

        /**
         * Makes a quiet recording louder. A caller's voice that reaches the microphone through the loudspeaker is
         * usually faint, so the whole file is scaled up (never above a safe ceiling, never past clipping).
         * Returns the loudest sample after the change.
         */
        fun normalize(file: File): Int {
            if (!file.exists() || file.length() <= HEADER_BYTES) return 0
            return try {
                RandomAccessFile(file, "rw").use { raf ->
                    val total = (raf.length() - HEADER_BYTES).toInt() and 1.inv()
                    if (total <= 0) return 0
                    val data = ByteArray(total)
                    raf.seek(HEADER_BYTES.toLong())
                    raf.readFully(data)

                    var peak = 0
                    var i = 0
                    while (i < total) {
                        val v = ((data[i + 1].toInt() shl 8) or (data[i].toInt() and 0xFF)).toShort().toInt()
                        val a = abs(v)
                        if (a > peak) peak = a
                        i += 2
                    }
                    if (peak < 40 || peak >= 20_000) return peak

                    val gain = (24_000.0 / peak).coerceAtMost(12.0)
                    i = 0
                    while (i < total) {
                        val v = ((data[i + 1].toInt() shl 8) or (data[i].toInt() and 0xFF)).toShort().toInt()
                        val scaled = (v * gain).toInt().coerceIn(-32768, 32767)
                        data[i] = (scaled and 0xFF).toByte()
                        data[i + 1] = ((scaled shr 8) and 0xFF).toByte()
                        i += 2
                    }
                    raf.seek(HEADER_BYTES.toLong())
                    raf.write(data)
                    (peak * gain).toInt().coerceAtMost(32767)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not make the recording louder", e)
                0
            }
        }
    }
}
