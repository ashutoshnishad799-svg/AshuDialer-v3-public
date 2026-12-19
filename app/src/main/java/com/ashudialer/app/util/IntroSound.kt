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
package com.ashudialer.app.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/**
 * The sound of the opening animation: a rising whoosh, a deep boom at the moment the logo lands (0.5 s), then three bright
 * bell notes. It is made from maths right here (no audio file in the APK) and played once.
 *
 * It follows the phone's own rules: nothing plays when the phone is on silent or vibrate, and it uses the system
 * (touch-sound) volume, so it is never louder than the person has chosen.
 */
object IntroSound {

    private const val TAG = "IntroSound"
    private const val RATE = 22_050
    private const val SECONDS = 2.1f

    /** The moment of the "hit", in seconds. The opening animation lands its logo at the same moment. */
    const val HIT_SECONDS = 0.50f

    fun play(context: Context) {
        val app = context.applicationContext
        try {
            val audio = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audio != null && audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        } catch (e: Exception) {
            return
        }
        Thread({ playBlocking() }, "AshuIntroSound").start()
    }

    private fun playBlocking() {
        var track: AudioTrack? = null
        try {
            val pcm = synthesize()
            val built = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track = built
            built.write(pcm, 0, pcm.size)
            built.setVolume(0.9f)
            built.play()
            Thread.sleep((SECONDS * 1000f).toLong() + 300L)
        } catch (e: Throwable) {
            Log.w(TAG, "The opening sound could not be played", e)
        } finally {
            try {
                track?.release()
            } catch (e: Throwable) {
                // nothing to do
            }
        }
    }

    private fun synthesize(): ShortArray {
        val n = (RATE * SECONDS).toInt()
        val out = FloatArray(n)
        val rnd = java.util.Random(5L)

        // 1) a whoosh that rises until the hit: noise through a low-pass that opens up, plus a rising sine
        val hit = (HIT_SECONDS * RATE).toInt()
        var low = 0f
        var phase = 0.0
        for (i in 0 until hit) {
            val x = i.toFloat() / hit
            val env = x * x * (1f - 0.15f * x)
            val cutoff = 0.02f + 0.55f * x * x
            low += cutoff * ((rnd.nextFloat() * 2f - 1f) - low)
            val freq = 140.0 + 900.0 * x * x
            phase += 2.0 * PI * freq / RATE
            out[i] += (0.55f * low + 0.22f * sin(phase).toFloat()) * env * 0.9f
        }

        // 2) the hit: a deep boom that falls from about 100 Hz to 36 Hz, with a short crack on top
        var boomPhase = 0.0
        val boomLength = (0.9f * RATE).toInt()
        for (i in 0 until boomLength) {
            val tt = i.toFloat() / RATE
            val freq = 36.0 + 70.0 * exp(-tt * 9.0)
            boomPhase += 2.0 * PI * freq / RATE
            val env = exp(-tt * 3.6f)
            val crack = if (tt < 0.09f) (rnd.nextFloat() * 2f - 1f) * exp(-tt * 55f) * 0.5f else 0f
            val index = hit + i
            if (index < n) out[index] += sin(boomPhase).toFloat() * env * 0.95f + crack
        }

        // 3) three bright bell notes right after it
        val notes = doubleArrayOf(1318.5, 1760.0, 2093.0)
        for (k in notes.indices) {
            val start = hit + ((0.06f + 0.11f * k) * RATE).toInt()
            val length = (0.9f * RATE).toInt()
            for (i in 0 until length) {
                val index = start + i
                if (index >= n) break
                val tt = i.toFloat() / RATE
                val fundamental = sin(2.0 * PI * notes[k] * tt).toFloat() * exp(-tt * 5.5f) * 0.16f
                val overtone = sin(2.0 * PI * notes[k] * 2.0 * tt).toFloat() * exp(-tt * 9f) * 0.05f
                out[index] += fundamental + overtone
            }
        }

        // Level it to about -3 dB, with a short fade at the very end so it never clicks.
        var peak = 0.0001f
        for (v in out) peak = max(peak, abs(v))
        val gain = 0.70f / peak
        val fade = (0.08f * RATE).toInt()
        val pcm = ShortArray(n)
        for (i in 0 until n) {
            val tail = if (i > n - fade) (n - i).toFloat() / fade else 1f
            pcm[i] = (out[i] * gain * tail * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }
        return pcm
    }
}
