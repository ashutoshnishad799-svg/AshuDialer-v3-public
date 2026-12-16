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
package com.ashudialer.app.appcalls.recording

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.ashudialer.app.appcalls.AppCallsLogger
import com.ashudialer.app.appcalls.PrivilegedAudio
import com.ashudialer.app.appcalls.scrcpy.ScrcpyAudioCodec
import com.ashudialer.app.appcalls.scrcpy.ScrcpyAudioSource
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Records a phone call straight from the call stream, inside this app - no Shizuku, no speakerphone.
 *
 * It only exists in "module mode" (see [PrivilegedAudio]): the Ashu Dialer module installs the app as a privileged system
 * app, Android then grants CAPTURE_AUDIO_OUTPUT, and this service can open the VOICE_CALL audio source. When the module is
 * not installed nothing starts this service and the normal Shizuku recorder ([RecordingForegroundService]) is used.
 *
 * The capture is written as a plain WAV in the cache, then squeezed into an AAC .m4a, and finally handed to
 * [RecordingStorage.finalize] - so the finished file lands in the very same place, with the very same naming, as every other
 * recording and shows up in the Recordings screen like any of them.
 */
class PrivilegedRecordingService : Service() {

    companion object {
        private const val TAG = "AppCalls:PrivRecording"
        const val ACTION_START = "com.ashudialer.app.appcalls.PRIV_START"
        const val ACTION_STOP = "com.ashudialer.app.appcalls.PRIV_STOP"

        @Volatile
        var isRecordingNow: Boolean = false
            private set

        @Volatile
        var startedAtElapsedMs: Long = 0L
            private set

        @Volatile
        var isRunning: Boolean = false
            private set

        /** Starts recording [session] if module mode is available. Returns false when it is not (use Shizuku then). */
        fun start(context: Context, session: RecordingSession): Boolean {
            if (!PrivilegedAudio.canRecordCalls(context)) return false
            return try {
                val intent = Intent(context, PrivilegedRecordingService::class.java).apply {
                    action = ACTION_START
                    putExtra(RecordingSession.EXTRA_SESSION, session)
                }
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Exception) {
                AppCallsLogger.e(TAG, "Could not start the privileged recorder: ${e.message}", e)
                false
            }
        }

        fun stop(context: Context) {
            if (!isRunning) return
            try {
                context.startService(Intent(context, PrivilegedRecordingService::class.java).setAction(ACTION_STOP))
            } catch (e: Exception) {
                AppCallsLogger.w(TAG, "Could not reach the privileged recorder to stop it: ${e.message}")
            }
        }

        private const val BLOCKED_CHECK_MS = 3_000L
        private val RATES = intArrayOf(16_000, 8_000, 44_100, 48_000)
    }

    private lateinit var prefs: RecordingPrefs
    private lateinit var notifications: RecordingNotificationHelper

    @Volatile
    private var stopRequested = false
    private var captureThread: Thread? = null
    private var session: RecordingSession? = null

    @Volatile
    private var wavFile: File? = null

    @Volatile
    private var sampleRate = 16_000

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        prefs = RecordingPrefs(this)
        notifications = RecordingNotificationHelper(this)
        notifications.createChannels()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        when (intent?.action) {
            ACTION_START -> {
                val s = readSession(intent) ?: RecordingSession(phoneNumber = null, direction = CallDirection.OUTGOING)
                if (!prefs.callRecordingEnabled) {
                    AppCallsLogger.d(TAG, "Call recording is switched off - stopping.")
                    finish(save = false)
                } else {
                    begin(s)
                }
            }
            ACTION_STOP -> finish(save = true)
            else -> if (!isRecordingNow) finish(save = false)
        }
        return START_NOT_STICKY
    }

    private fun readSession(intent: Intent): RecordingSession? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(RecordingSession.EXTRA_SESSION, RecordingSession::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(RecordingSession.EXTRA_SESSION)
        }

    private fun goForeground() {
        try {
            val n = notifications.hiddenNotification()
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(RecordingNotificationHelper.SERVICE_NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(RecordingNotificationHelper.SERVICE_NOTIFICATION_ID, n)
            }
        } catch (e: Exception) {
            AppCallsLogger.e(TAG, "startForeground failed: ${e.message}", e)
        }
    }

    // ---- capture ---------------------------------------------------------------------------------------------------

    private fun sourceChain(): List<Int> {
        val preferred = when (prefs.audioSource) {
            ScrcpyAudioSource.VOICE_CALL_UPLINK -> MediaRecorder.AudioSource.VOICE_UPLINK
            ScrcpyAudioSource.VOICE_CALL_DOWNLINK -> MediaRecorder.AudioSource.VOICE_DOWNLINK
            ScrcpyAudioSource.VOICE_COMMUNICATION -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
            ScrcpyAudioSource.MIC -> MediaRecorder.AudioSource.MIC
            else -> MediaRecorder.AudioSource.VOICE_CALL
        }
        return listOf(
            preferred,
            MediaRecorder.AudioSource.VOICE_CALL,
            MediaRecorder.AudioSource.VOICE_DOWNLINK,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.MIC
        ).distinct()
    }

    private fun begin(s: RecordingSession) {
        if (captureThread != null) {
            AppCallsLogger.w(TAG, "Start ignored: already recording.")
            return
        }
        session = s
        stopRequested = false
        val wav = File(File(cacheDir, "recordings_tmp").apply { mkdirs() }, "priv_${System.currentTimeMillis()}.wav")
        wavFile = wav
        captureThread = Thread({ captureLoop(wav) }, "AshuPrivRecording").also { it.start() }
    }

    private fun captureLoop(wav: File) {
        var totalSamples = 0L
        var opened = false
        var failure: String? = null
        for (source in sourceChain()) {
            if (stopRequested) break
            for (rate in RATES) {
                if (stopRequested) break
                val minBuffer = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                if (minBuffer <= 0) continue
                val recorder = try {
                    AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer * 2, 16_384))
                } catch (e: Exception) {
                    failure = e.message
                    continue
                }
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    runCatching { recorder.release() }
                    continue
                }
                val result = recordWith(recorder, rate, wav)
                runCatching { recorder.release() }
                if (result >= 0L) {
                    totalSamples = result
                    opened = true
                    break
                }
                // -1 = the phone blocked this source (only silence) or it could not start: try the next one.
            }
            if (opened) break
        }
        if (!opened && !stopRequested) {
            AppCallsLogger.w(TAG, "No audio source could record the call (last error: $failure)")
            notifications.showError("The phone did not allow call audio to be recorded. Check Recording settings or the module status.")
        }
        isRecordingNow = false
        // Wake finish() if the capture ended by itself.
        if (!stopRequested) finish(save = opened)
        else lastTotalSamples = totalSamples
    }

    @Volatile
    private var lastTotalSamples = 0L

    /** Records until stopped. Returns the number of samples written, or -1 if this source only gave silence / failed. */
    private fun recordWith(recorder: AudioRecord, rate: Int, wav: File): Long {
        val raf = try {
            RandomAccessFile(wav, "rw")
        } catch (e: Exception) {
            return -1L
        }
        var total = 0L
        var peak = 0
        var blocked = false
        try {
            raf.setLength(0L)
            raf.write(wavHeader(0L, rate))
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) return -1L
            sampleRate = rate
            startedAtElapsedMs = SystemClock.elapsedRealtime()
            isRecordingNow = true

            val samples = ShortArray(rate / 10)
            val bytes = ByteArray(samples.size * 2)
            while (!stopRequested) {
                val n = recorder.read(samples, 0, samples.size)
                if (n < 0) break
                if (n == 0) continue
                for (i in 0 until n) {
                    val v = samples[i].toInt()
                    val a = abs(v)
                    if (a > peak) peak = a
                    bytes[i * 2] = (v and 0xFF).toByte()
                    bytes[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
                }
                raf.write(bytes, 0, n * 2)
                total += n
                // A source that is "open" but delivers nothing but digital silence is a blocked source.
                if (peak <= 2 && total * 1000L / rate >= BLOCKED_CHECK_MS) {
                    blocked = true
                    break
                }
            }
        } catch (e: Exception) {
            AppCallsLogger.w(TAG, "Capture error: ${e.message}")
            blocked = total == 0L
        } finally {
            runCatching { recorder.stop() }
            runCatching {
                raf.seek(0L)
                raf.write(wavHeader(total * 2L, rate))
            }
            runCatching { raf.close() }
            if (blocked) isRecordingNow = false
        }
        return if (blocked) -1L else total
    }

    // ---- finishing -------------------------------------------------------------------------------------------------

    @Volatile
    private var finishing = false

    /** Stops the capture, makes the .m4a, saves it where all recordings live and ends the service. */
    private fun finish(save: Boolean) {
        if (finishing) return
        finishing = true
        stopRequested = true
        val thread = captureThread
        Thread({
            runCatching { if (thread != null && thread !== Thread.currentThread()) thread.join(3_000L) }
            var saved: RecordingStorage.SavedRecording? = null
            var discardedShort = false
            val wav = wavFile
            val s = session ?: RecordingSession(phoneNumber = null, direction = CallDirection.OUTGOING)
            if (save && wav != null && wav.exists() && wav.length() > 44L + sampleRate) {
                val lengthMs = (wav.length() - 44L) * 1000L / (sampleRate * 2L)
                val minSeconds = prefs.discardShorterThanSec
                if (minSeconds > 0 && lengthMs < minSeconds * 1000L) {
                    discardedShort = true
                } else {
                    val m4a = RecordingStorage.newTempFile(this, s, ScrcpyAudioCodec.AAC, prefs)
                    val encoded = encodeToAac(wav, m4a, sampleRate, prefs.audioBitRate.takeIf { it > 0 } ?: 32_000)
                    saved = if (encoded) {
                        RecordingStorage.finalize(this, m4a, ScrcpyAudioCodec.AAC, prefs, s)
                    } else {
                        runCatching { m4a.delete() }
                        null
                    }
                }
            }
            wav?.let { runCatching { it.delete() } }
            wavFile = null
            captureThread = null
            session = null
            isRecordingNow = false
            startedAtElapsedMs = 0L

            if (save) {
                notifications.vibrate(long = true)
                if (saved != null) {
                    notifications.toast("Recording saved")
                    notifications.showPostCall(saved, s)
                    val rec = saved
                    runCatching {
                        val marks = RecordingMarks.drain()
                        if (marks.isNotEmpty()) {
                            RecordingMetaStore(applicationContext).update(rec.file.name) { it.copy(marks = marks) }
                        }
                        com.ashudialer.app.appcalls.cloud.CloudSync.onRecordingSaved(applicationContext, rec.file, rec.uri)
                    }
                } else {
                    RecordingMarks.clear()
                    notifications.toast(if (discardedShort) "Too short to keep \u2014 discarded" else "Nothing was recorded")
                }
                runCatching {
                    RecordingStorage.runAutoDelete(
                        applicationContext, prefs,
                        listRecordings = { RecordingLibrary.listAll(applicationContext) },
                        delete = { RecordingLibrary.delete(applicationContext, it) }
                    )
                }
            }
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
        }, "AshuPrivFinish").start()
    }

    override fun onDestroy() {
        stopRequested = true
        isRecordingNow = false
        isRunning = false
        super.onDestroy()
    }

    // ---- WAV + AAC helpers -----------------------------------------------------------------------------------------

    private fun wavHeader(dataBytes: Long, rate: Int): ByteArray {
        val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray(Charsets.US_ASCII))
        b.putInt((36L + dataBytes).toInt())
        b.put("WAVE".toByteArray(Charsets.US_ASCII))
        b.put("fmt ".toByteArray(Charsets.US_ASCII))
        b.putInt(16)
        b.putShort(1)
        b.putShort(1)
        b.putInt(rate)
        b.putInt(rate * 2)
        b.putShort(2)
        b.putShort(16)
        b.put("data".toByteArray(Charsets.US_ASCII))
        b.putInt(dataBytes.toInt())
        return b.array()
    }

    /** Encodes the 16-bit mono WAV into an AAC-LC .m4a. Returns false if the phone's encoder refuses. */
    private fun encodeToAac(wav: File, out: File, rate: Int, bitRate: Int): Boolean {
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var input: FileInputStream? = null
        var wroteSomething = false
        try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec = enc
            enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            val mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            val stream = FileInputStream(wav)
            input = stream
            stream.skip(44L)

            val chunk = ByteArray(8_192)
            val info = MediaCodec.BufferInfo()
            var track = -1
            var muxerStarted = false
            var inputDone = false
            var outputDone = false
            var presentationUs = 0L
            var idleRounds = 0
            while (!outputDone) {
                if (!inputDone) {
                    val inIndex = enc.dequeueInputBuffer(10_000L)
                    if (inIndex >= 0) {
                        val buffer = enc.getInputBuffer(inIndex)
                        if (buffer == null) {
                            enc.queueInputBuffer(inIndex, 0, 0, presentationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buffer.clear()
                            val n = stream.read(chunk, 0, minOf(chunk.size, buffer.capacity()))
                            if (n <= 0) {
                                enc.queueInputBuffer(inIndex, 0, 0, presentationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                buffer.put(chunk, 0, n)
                                enc.queueInputBuffer(inIndex, 0, n, presentationUs, 0)
                                presentationUs += (n / 2) * 1_000_000L / rate
                            }
                        }
                    }
                }
                val outIndex = enc.dequeueOutputBuffer(info, 10_000L)
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = mux.addTrack(enc.outputFormat)
                    mux.start()
                    muxerStarted = true
                } else if (outIndex >= 0) {
                    val ob = enc.getOutputBuffer(outIndex)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0
                    if (ob != null && info.size > 0 && muxerStarted) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        mux.writeSampleData(track, ob, info)
                        wroteSomething = true
                    }
                    enc.releaseOutputBuffer(outIndex, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                } else {
                    idleRounds += 1
                    if (idleRounds > 2_000 && inputDone) outputDone = true
                }
            }
        } catch (e: Exception) {
            AppCallsLogger.w(TAG, "AAC encoding failed: ${e.message}")
            wroteSomething = false
        } finally {
            runCatching { input?.close() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
        return wroteSomething && out.exists() && out.length() > 0L
    }
}
