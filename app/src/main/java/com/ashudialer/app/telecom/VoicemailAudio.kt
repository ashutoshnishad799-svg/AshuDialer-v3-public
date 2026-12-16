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
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.ashudialer.app.data.VoicemailConfig
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** One voice the person can pick for the greeting. */
data class VoiceChoice(val name: String, val label: String, val gender: String?)

/**
 * The sound side of the answering machine: the spoken greeting (an English text-to-speech voice, a woman or a man), the
 * person's own recorded greeting, and the beep before the message.
 *
 * Everything here BLOCKS until the sound has finished (or [cancelled] says stop), so call it from a background thread -
 * never from the main thread.
 */
object VoicemailAudio {

    private const val TAG = "VoicemailAudio"

    /** Greeting inside a live call: it goes out of the call volume / loudspeaker. */
    const val USAGE_IN_CALL = AudioAttributes.USAGE_VOICE_COMMUNICATION

    /** Test play in the settings screen: normal media volume. */
    const val USAGE_PREVIEW = AudioAttributes.USAGE_MEDIA

    private class TtsHandle(val tts: TextToSpeech) {
        fun close() {
            Handler(Looper.getMainLooper()).post { runCatching { tts.shutdown() } }
        }
    }

    /** Starts the phone's text-to-speech engine and waits (up to 7 s) until it is ready. Null if there is none. */
    private fun openTts(context: Context): TtsHandle? {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Log.w(TAG, "openTts must not run on the main thread")
            return null
        }
        val initDone = CountDownLatch(1)
        val ready = AtomicBoolean(false)
        val holder = AtomicReference<TextToSpeech?>(null)
        Handler(Looper.getMainLooper()).post {
            try {
                holder.set(
                    TextToSpeech(context.applicationContext) { status ->
                        ready.set(status == TextToSpeech.SUCCESS)
                        initDone.countDown()
                    }
                )
            } catch (e: Exception) {
                Log.w(TAG, "Could not start text-to-speech", e)
                initDone.countDown()
            }
        }
        val inTime = initDone.await(7, TimeUnit.SECONDS)
        val tts = holder.get()
        if (!inTime || !ready.get() || tts == null) {
            if (tts != null) Handler(Looper.getMainLooper()).post { runCatching { tts.shutdown() } }
            return null
        }
        return TtsHandle(tts)
    }

    private fun englishVoices(tts: TextToSpeech): List<Voice> {
        val all: Set<Voice>? = try {
            tts.voices
        } catch (e: Exception) {
            null
        }
        if (all == null) return emptyList()
        return all
            .filter { v ->
                v.locale?.language == "en" &&
                    v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
            }
            .sortedWith(
                compareBy<Voice>(
                    { it.isNetworkConnectionRequired },
                    { it.locale?.toString() ?: "" },
                    { it.name }
                )
            )
    }

    /** "female" / "male" when the voice's own name says so (many phones name voices like "en-us-x-abc#female_1-local"). */
    private fun genderOf(voice: Voice): String? {
        val n = voice.name.lowercase(Locale.ROOT)
        return when {
            n.contains("female") -> VoicemailConfig.VOICE_FEMALE
            n.contains("male") -> VoicemailConfig.VOICE_MALE
            else -> null
        }
    }

    private fun pickVoice(voices: List<Voice>, config: VoicemailConfig): Voice? {
        if (config.voiceName.isNotBlank()) {
            voices.firstOrNull { it.name == config.voiceName }?.let { return it }
        }
        val matching = voices.filter { genderOf(it) == config.voiceGender }
        if (matching.isEmpty()) return null
        return matching.firstOrNull { it.locale?.country == "US" && !it.isNetworkConnectionRequired }
            ?: matching.firstOrNull { !it.isNetworkConnectionRequired }
            ?: matching.first()
    }

    /** The English voices installed on this phone, for the "more voices" list. Blocking (a few seconds at most). */
    fun listEnglishVoices(context: Context): List<VoiceChoice> {
        val handle = openTts(context) ?: return emptyList()
        try {
            return englishVoices(handle.tts).mapIndexed { index, voice ->
                val gender = genderOf(voice)
                val kind = when (gender) {
                    VoicemailConfig.VOICE_FEMALE -> "Woman"
                    VoicemailConfig.VOICE_MALE -> "Man"
                    else -> "Voice"
                }
                val region = voice.locale?.getDisplayCountry(Locale.ENGLISH).orEmpty().ifBlank { "English" }
                val online = if (voice.isNetworkConnectionRequired) " (needs internet)" else ""
                VoiceChoice(voice.name, "$kind ${index + 1} - $region$online", gender)
            }
        } finally {
            handle.close()
        }
    }

    /**
     * Reads the greeting text out loud with the chosen voice. Returns false when no voice could speak (for example
     * when the phone has no text-to-speech engine installed).
     */
    fun speak(context: Context, config: VoicemailConfig, usage: Int, cancelled: () -> Boolean): Boolean {
        val handle = openTts(context) ?: return false
        val tts = handle.tts
        try {
            if (!applyVoice(tts, config)) return false
            tts.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )

            val finished = CountDownLatch(1)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    finished.countDown()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    finished.countDown()
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    finished.countDown()
                }
            })
            val queued = tts.speak(config.greetingText, TextToSpeech.QUEUE_FLUSH, null, "ashu_voicemail_greeting")
            if (queued != TextToSpeech.SUCCESS) return false

            val deadline = SystemClock.elapsedRealtime() + 60_000L
            while (!finished.await(120, TimeUnit.MILLISECONDS)) {
                if (cancelled() || SystemClock.elapsedRealtime() > deadline) {
                    runCatching { tts.stop() }
                    break
                }
            }
            return true
        } catch (e: Exception) {
            Log.w(TAG, "Speaking the greeting failed", e)
            return false
        } finally {
            handle.close()
        }
    }

    /** Picks the English language + the chosen voice and sets pitch / speed. False if nothing can speak English. */
    private fun applyVoice(tts: TextToSpeech, config: VoicemailConfig): Boolean {
        var languageOk = false
        for (locale in listOf(Locale.US, Locale.UK, Locale("en", "IN"), Locale.ENGLISH)) {
            val r = tts.setLanguage(locale)
            if (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED) {
                languageOk = true
                break
            }
        }

        val voices = englishVoices(tts)
        val picked = pickVoice(voices, config)
        if (picked != null) runCatching { tts.setVoice(picked) }
        if (!languageOk && picked == null) return false

        // When no voice is known to be a woman / a man, the pitch is what tells the two apart.
        val pitch = when {
            picked != null -> 1.0f
            config.voiceGender == VoicemailConfig.VOICE_MALE -> 0.80f
            else -> 1.18f
        }
        tts.setPitch(pitch)
        tts.setSpeechRate(0.92f)
        return true
    }

    /**
     * Turns the greeting text into a sound file with the chosen voice. This is what lets the answering machine send the
     * greeting INTO a call in module mode (a file can be played to the call; a TTS engine cannot be pointed at it).
     * Blocking (a few seconds): call from a background thread.
     */
    fun synthesizeToFile(context: Context, config: VoicemailConfig, out: File, cancelled: () -> Boolean): Boolean {
        val handle = openTts(context) ?: return false
        val tts = handle.tts
        try {
            if (!applyVoice(tts, config)) return false
            val finished = CountDownLatch(1)
            val done = AtomicBoolean(false)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    done.set(true)
                    finished.countDown()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    finished.countDown()
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    finished.countDown()
                }
            })
            runCatching { if (out.exists()) out.delete() }
            val queued = tts.synthesizeToFile(config.greetingText, null, out, "ashu_voicemail_synth")
            if (queued != TextToSpeech.SUCCESS) return false
            val deadline = SystemClock.elapsedRealtime() + 40_000L
            while (!finished.await(100, TimeUnit.MILLISECONDS)) {
                if (cancelled() || SystemClock.elapsedRealtime() > deadline) {
                    runCatching { tts.stop() }
                    break
                }
            }
            return done.get() && out.exists() && out.length() > 1_000L
        } catch (e: Exception) {
            Log.w(TAG, "Synthesizing the greeting failed", e)
            return false
        } finally {
            handle.close()
        }
    }

    /** Plays the person's own recorded greeting. Returns false if the file could not be played. */
    fun playFile(context: Context, file: File, usage: Int, cancelled: () -> Boolean): Boolean {
        if (!file.exists() || file.length() < 1_000L) return false
        val finished = CountDownLatch(1)
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener { finished.countDown() }
            player.setOnErrorListener { _, _, _ ->
                finished.countDown()
                true
            }
            player.prepare()
            val limitMs = player.duration.toLong().coerceIn(1_000L, 90_000L) + 3_000L
            player.start()
            val deadline = SystemClock.elapsedRealtime() + limitMs
            while (!finished.await(120, TimeUnit.MILLISECONDS)) {
                if (cancelled() || SystemClock.elapsedRealtime() > deadline) break
            }
            return true
        } catch (e: Exception) {
            Log.w(TAG, "Playing the recorded greeting failed", e)
            return false
        } finally {
            runCatching { player.stop() }
            runCatching { player.release() }
        }
    }

    /** The short beep that tells the caller to start talking. [stream] is an AudioManager.STREAM_* constant. */
    fun beep(stream: Int, cancelled: () -> Boolean) {
        val tone = try {
            ToneGenerator(stream, 100)
        } catch (e: Exception) {
            Log.w(TAG, "Could not create the beep", e)
            return
        }
        try {
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 500)
            val end = SystemClock.elapsedRealtime() + 650L
            while (SystemClock.elapsedRealtime() < end && !cancelled()) {
                Thread.sleep(40L)
            }
        } catch (e: Exception) {
            Log.w(TAG, "The beep failed", e)
        } finally {
            runCatching { tone.release() }
        }
    }
}
