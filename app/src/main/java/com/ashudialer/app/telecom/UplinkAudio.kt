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
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.MediaPlayer
import android.os.SystemClock
import android.util.Log
import com.ashudialer.app.appcalls.PrivilegedAudio
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin

/**
 * Module mode only. Sends a sound file INTO the running phone call - the other person hears it, the phone's own speaker
 * stays silent - by pointing a player at the phone's "telephony transmit" output.
 *
 * Phones differ in which kind of player the audio system lets use that output, so [open] first tries a few
 * ([Spec]s) with a short SILENT probe and keeps the first one Android reports as really routed to the call. Nothing
 * audible is played while looking, so a wrong guess never leaks sound into the room.
 */
internal object UplinkAudio {

    private const val TAG = "UplinkAudio"
    private const val SYSTEM_USAGE_CALL_ASSISTANT = 17

    /** One way of describing the sound to the audio system. */
    private class Spec(val name: String, val build: () -> AudioAttributes?)

    private val SPECS: List<Spec> = listOf(
        Spec("voice communication") {
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        },
        Spec("call assistant") {
            // A system usage: only allowed for a privileged app, and only reachable through reflection.
            try {
                val builder = AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                val method = AudioAttributes.Builder::class.java.getMethod("setSystemUsage", Int::class.javaPrimitiveType)
                method.invoke(builder, SYSTEM_USAGE_CALL_ASSISTANT)
                builder.build()
            } catch (t: Throwable) {
                null
            }
        },
        Spec("media") {
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        },
        Spec("unknown") {
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_UNKNOWN)
                .setContentType(AudioAttributes.CONTENT_TYPE_UNKNOWN)
                .build()
        }
    )

    /** An opened way into the call. */
    class Route(
        val device: AudioDeviceInfo,
        internal val attributes: AudioAttributes,
        /** Which description worked, and whether Android confirmed the routing. For the diagnostics text. */
        val note: String,
        val confirmed: Boolean
    )

    private enum class Probe { CONFIRMED, MISROUTED, UNKNOWN, FAILED }

    /**
     * Finds a way to send sound into the call, using a silent probe. Needs the call to be active. Returns null when the
     * phone offers no transmit output or none of the descriptions reach it.
     */
    fun open(context: Context, cancelled: () -> Boolean): Route? {
        val tx = PrivilegedAudio.findTelephonyTxDevice(context) ?: return null
        val silence = File(context.cacheDir, "vm_silence.wav")
        if (!silence.exists() || silence.length() < 1_000L) writeSilence(silence, 600)

        var unknown: Route? = null
        for (spec in SPECS) {
            if (cancelled()) return null
            val attributes: AudioAttributes? = try {
                spec.build()
            } catch (t: Throwable) {
                null
            }
            if (attributes == null) continue
            when (probe(silence, tx, attributes, cancelled)) {
                Probe.CONFIRMED -> return Route(tx, attributes, "${spec.name} (confirmed)", true)
                Probe.UNKNOWN -> if (unknown == null) unknown = Route(tx, attributes, "${spec.name} (not confirmed)", false)
                Probe.MISROUTED, Probe.FAILED -> Unit
            }
        }
        return unknown
    }

    /** Plays [file] into the call. Blocks until it has finished (or [cancelled]). False if it could not be played. */
    fun play(route: Route, file: File, cancelled: () -> Boolean): Boolean {
        if (!file.exists() || file.length() < 1_000L) return false
        val finished = CountDownLatch(1)
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(route.attributes)
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener { finished.countDown() }
            player.setOnErrorListener { _, _, _ ->
                finished.countDown()
                true
            }
            player.setPreferredDevice(route.device)
            player.prepare()
            val limitMs = player.duration.toLong().coerceIn(500L, 120_000L) + 3_000L
            player.start()
            val deadline = SystemClock.elapsedRealtime() + limitMs
            while (!finished.await(100, TimeUnit.MILLISECONDS)) {
                if (cancelled() || SystemClock.elapsedRealtime() > deadline) break
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Playing into the call failed", e)
            false
        } finally {
            runCatching { player.stop() }
            runCatching { player.release() }
        }
    }

    private fun probe(silence: File, tx: AudioDeviceInfo, attributes: AudioAttributes, cancelled: () -> Boolean): Probe {
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(attributes)
            player.setDataSource(silence.absolutePath)
            val accepted = player.setPreferredDevice(tx)
            player.prepare()
            player.start()
            var result = if (accepted) Probe.UNKNOWN else Probe.FAILED
            val until = SystemClock.elapsedRealtime() + 700L
            while (SystemClock.elapsedRealtime() < until && !cancelled()) {
                val routed = player.routedDevice
                if (routed != null) {
                    result = if (routed.type == AudioDeviceInfo.TYPE_TELEPHONY) Probe.CONFIRMED else Probe.MISROUTED
                    if (result == Probe.CONFIRMED) break
                }
                Thread.sleep(60L)
            }
            result
        } catch (e: Exception) {
            Log.w(TAG, "Probe failed: ${e.message}")
            Probe.FAILED
        } finally {
            runCatching { player.stop() }
            runCatching { player.release() }
        }
    }

    // ---- small generated sounds ------------------------------------------------------------------------------------------

    /** The beep that tells the caller to start talking, as a file that can be played into the call. */
    fun beepFile(context: Context): File {
        val f = File(context.cacheDir, "vm_beep.wav")
        if (!f.exists() || f.length() < 1_000L) writeTone(f, 1_000.0, 450)
        return f
    }

    private fun writeSilence(file: File, ms: Int) = writeWav(file, ShortArray(16 * ms))

    private fun writeTone(file: File, frequency: Double, ms: Int) {
        val count = 16 * ms
        val samples = ShortArray(count)
        for (i in 0 until count) {
            // a short fade in and out so the beep does not click
            val edge = minOf(i, count - 1 - i).toDouble() / 160.0
            val gain = if (edge < 1.0) edge else 1.0
            samples[i] = (sin(2.0 * PI * frequency * i / 16_000.0) * 0.6 * gain * Short.MAX_VALUE).toInt().toShort()
        }
        writeWav(file, samples)
    }

    private fun writeWav(file: File, samples: ShortArray) {
        try {
            val dataBytes = samples.size * 2
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + dataBytes)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1)
            header.putShort(1)
            header.putInt(16_000)
            header.putInt(32_000)
            header.putShort(2)
            header.putShort(16)
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataBytes)

            val body = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
            samples.forEach { body.putShort(it) }
            RandomAccessFile(file, "rw").use { raf ->
                raf.setLength(0L)
                raf.write(header.array())
                raf.write(body.array())
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not write ${file.name}", e)
        }
    }
}
