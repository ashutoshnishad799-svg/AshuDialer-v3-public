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
 * A ready-made voice "model": a man or a woman with its own pitch and speaking speed. Each model of the same gender starts
 * from a DIFFERENT voice installed on the phone when there is more than one, so the models really sound different.
 */
data class VoicePreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val gender: String,
    val pitch: Float,
    val rate: Float
)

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

    /** Google's speech engine ("Speech Recognition & Synthesis"): the one that has the good English / Hindi voices. */
    const val GOOGLE_TTS = "com.google.android.tts"

    /** Every text-to-speech engine installed on the phone, Google's first. */
    private fun installedEngines(context: Context): List<String> {
        val found = try {
            context.packageManager
                .queryIntentServices(android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
                .mapNotNull { it.serviceInfo?.packageName }
                .distinct()
        } catch (e: Exception) {
            emptyList()
        }
        return (found + GOOGLE_TTS).distinct().sortedBy { if (it == GOOGLE_TTS) 0 else 1 }
    }

    /** Starts one engine ([enginePackage] = null: the phone's own choice) and waits up to 7 s until it is ready. */
    private fun openEngine(context: Context, enginePackage: String?): TtsHandle? {
        val initDone = CountDownLatch(1)
        val ready = AtomicBoolean(false)
        val holder = AtomicReference<TextToSpeech?>(null)
        Handler(Looper.getMainLooper()).post {
            try {
                val listener = TextToSpeech.OnInitListener { status ->
                    ready.set(status == TextToSpeech.SUCCESS)
                    initDone.countDown()
                }
                holder.set(
                    if (enginePackage == null) {
                        TextToSpeech(context.applicationContext, listener)
                    } else {
                        TextToSpeech(context.applicationContext, listener, enginePackage)
                    }
                )
            } catch (e: Exception) {
                Log.w(TAG, "Could not start text-to-speech (${enginePackage ?: "default"})", e)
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

    /**
     * Starts the phone's text-to-speech. If the phone's own engine will not start, or cannot speak the greeting (a phone whose
     * default engine only knows Chinese, say), the other installed engines are tried, Google's first. Null if none works.
     */
    private fun openTts(context: Context, config: VoicemailConfig? = null): TtsHandle? {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Log.w(TAG, "openTts must not run on the main thread")
            return null
        }
        val candidates = ArrayList<String?>()
        candidates.add(null)
        candidates.addAll(installedEngines(context))
        for (engine in candidates) {
            val handle = openEngine(context, engine) ?: continue
            if (config == null || applyVoice(handle.tts, config)) return handle
            Log.w(TAG, "Engine ${engine ?: "default"} cannot speak this greeting, trying the next one")
            handle.close()
        }
        return null
    }

    private fun englishVoices(tts: TextToSpeech): List<Voice> = voicesFor(tts, "en")

    private fun voicesFor(tts: TextToSpeech, language: String): List<Voice> {
        val all: Set<Voice>? = try {
            tts.voices
        } catch (e: Exception) {
            null
        }
        if (all == null) return emptyList()
        return all
            .filter { v ->
                v.locale?.language == language &&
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

    /**
     * Voice names that Google's own speech engine uses, with the gender of each (the names do not say "male" / "female", which
     * is why a man's voice was never found). Not every phone has every voice; the ones it has are used.
     */
    private val MALE_CODES = setOf(
        "en-us-x-tpd", "en-us-x-iom", "en-us-x-iol", "en-us-x-iok",
        "en-gb-x-rjs", "en-gb-x-gbb", "en-gb-x-gbd",
        "en-au-x-aub", "en-au-x-aud",
        "en-in-x-end", "en-in-x-cxx",
        "hi-in-x-hic", "hi-in-x-hid"
    )
    private val FEMALE_CODES = setOf(
        "en-us-x-sfg", "en-us-x-tpc", "en-us-x-tpf", "en-us-x-iob", "en-us-x-iog",
        "en-gb-x-gba", "en-gb-x-gbc", "en-gb-x-gbg", "en-gb-x-fis",
        "en-au-x-aua", "en-au-x-auc",
        "en-in-x-ena", "en-in-x-ene",
        "hi-in-x-hia", "hi-in-x-hie"
    )
    private val CODE_REGEX = Regex("^([a-z]{2,3}-[a-z]{2,4}-x-[a-z0-9]{3})")
    private val SAMSUNG_REGEX = Regex("smt([fm])\\d")

    /** "female" / "male" when the voice's name says so (directly, or through the known voice codes above). */
    private fun genderOf(voice: Voice): String? {
        val n = voice.name.lowercase(Locale.ROOT)
        if (n.contains("female")) return VoicemailConfig.VOICE_FEMALE
        if (n.contains("male")) return VoicemailConfig.VOICE_MALE
        SAMSUNG_REGEX.find(n)?.let { m ->
            return if (m.groupValues[1] == "f") VoicemailConfig.VOICE_FEMALE else VoicemailConfig.VOICE_MALE
        }
        val code = CODE_REGEX.find(n)?.groupValues?.get(1)
        if (code != null) {
            if (code in MALE_CODES) return VoicemailConfig.VOICE_MALE
            if (code in FEMALE_CODES) return VoicemailConfig.VOICE_FEMALE
        }
        return null
    }

    /** The ready-made voice models offered in Voicemail > Setup > Greeting. */
    val PRESETS: List<VoicePreset> = listOf(
        VoicePreset("man_deep", "Deep man", "Low, calm and strong", VoicemailConfig.VOICE_MALE, 0.78f, 0.90f),
        VoicePreset("man_calm", "Calm man", "Relaxed and friendly", VoicemailConfig.VOICE_MALE, 0.88f, 0.92f),
        VoicePreset("man_clear", "Clear man", "Natural and easy to follow", VoicemailConfig.VOICE_MALE, 0.97f, 0.96f),
        VoicePreset("man_young", "Young man", "Bright and quick", VoicemailConfig.VOICE_MALE, 1.06f, 1.02f),
        VoicePreset("man_news", "Newsreader", "Formal and steady", VoicemailConfig.VOICE_MALE, 0.92f, 0.86f),
        VoicePreset("woman_warm", "Warm woman", "Soft and kind", VoicemailConfig.VOICE_FEMALE, 1.00f, 0.92f),
        VoicePreset("woman_clear", "Clear woman", "Natural and easy to follow", VoicemailConfig.VOICE_FEMALE, 1.08f, 0.96f),
        VoicePreset("woman_bright", "Bright woman", "Cheerful and quick", VoicemailConfig.VOICE_FEMALE, 1.20f, 1.02f),
        VoicePreset("woman_calm", "Calm woman", "Slow and gentle", VoicemailConfig.VOICE_FEMALE, 0.94f, 0.86f),
        VoicePreset("woman_news", "Newsreader (woman)", "Formal and steady", VoicemailConfig.VOICE_FEMALE, 1.04f, 0.88f),
        VoicePreset("robot", "Robot", "Flat, slow and mechanical", VoicemailConfig.VOICE_FEMALE, 0.55f, 0.80f)
    )

    fun presetById(id: String): VoicePreset? = if (id.isBlank()) null else PRESETS.firstOrNull { it.id == id }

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
            return (englishVoices(handle.tts) + voicesFor(handle.tts, "hi")).mapIndexed { index, voice ->
                val gender = genderOf(voice)
                val kind = when (gender) {
                    VoicemailConfig.VOICE_FEMALE -> "Woman"
                    VoicemailConfig.VOICE_MALE -> "Man"
                    else -> "Voice"
                }
                val lang = voice.locale?.getDisplayLanguage(Locale.ENGLISH).orEmpty()
                val region = voice.locale?.getDisplayCountry(Locale.ENGLISH).orEmpty().ifBlank { lang.ifBlank { "English" } }
                val langPrefix = if (lang.isNotBlank() && lang != "English") "$lang, " else ""
                val online = if (voice.isNetworkConnectionRequired) " (needs internet)" else ""
                VoiceChoice(voice.name, "$kind ${index + 1} - $langPrefix$region$online", gender)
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
        val handle = openTts(context, config) ?: return false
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

    private class Applied(val voice: Voice?, val pitch: Float, val rate: Float)

    private fun hasDevanagari(text: String): Boolean = text.any { it.code in 0x0900..0x097F }

    /** Works out which installed voice, pitch and speed the settings ask for. */
    private fun resolve(voices: List<Voice>, config: VoicemailConfig): Applied {
        // 1. an exact voice picked from "More voices"
        if (config.voiceName.isNotBlank()) {
            voices.firstOrNull { it.name == config.voiceName }?.let { return Applied(it, 1.0f, 0.92f) }
        }
        // 2. a ready-made voice model
        val preset = presetById(config.voicePreset)
        if (preset != null) {
            val sameGender = voices
                .filter { genderOf(it) == preset.gender }
                .sortedWith(
                    compareBy<Voice>(
                        { it.isNetworkConnectionRequired },
                        { if (it.locale?.country == "US") 0 else 1 },
                        { it.name }
                    )
                )
            val order = PRESETS.filter { it.gender == preset.gender }.indexOfFirst { it.id == preset.id }.coerceAtLeast(0)
            if (sameGender.isNotEmpty()) {
                return Applied(sameGender[order % sameGender.size], preset.pitch, preset.rate)
            }
            // No voice on this phone is known to be a man's (or a woman's): take the usual voice and bend its pitch.
            val base = pickVoice(voices, config.copy(voiceGender = preset.gender))
                ?: voices.firstOrNull { !it.isNetworkConnectionRequired }
                ?: voices.firstOrNull()
            val pitch = if (preset.gender == VoicemailConfig.VOICE_MALE) (preset.pitch * 0.82f).coerceAtLeast(0.5f) else preset.pitch
            return Applied(base, pitch, preset.rate)
        }
        // 3. plain Woman / Man
        val picked = pickVoice(voices, config)
        // When no voice is known to be a woman / a man, the pitch is what tells the two apart.
        val pitch = when {
            picked != null -> 1.0f
            config.voiceGender == VoicemailConfig.VOICE_MALE -> 0.80f
            else -> 1.18f
        }
        return Applied(picked, pitch, 0.92f)
    }

    /** Picks the language + the chosen voice and sets pitch / speed. False if nothing can speak. */
    private fun applyVoice(tts: TextToSpeech, config: VoicemailConfig): Boolean {
        // A greeting written in Devanagari is read by a Hindi voice; anything else by an English one.
        val hindi = hasDevanagari(config.greetingText)
        val locales = if (hindi) {
            listOf(Locale("hi", "IN"), Locale.US, Locale.UK, Locale.ENGLISH)
        } else {
            listOf(Locale.US, Locale.UK, Locale("en", "IN"), Locale.ENGLISH)
        }
        var languageOk = false
        for (locale in locales) {
            val r = tts.setLanguage(locale)
            if (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED) {
                languageOk = true
                break
            }
        }

        val voices = if (hindi) voicesFor(tts, "hi").ifEmpty { englishVoices(tts) } else englishVoices(tts)
        val applied = resolve(voices, config)
        val voice = applied.voice
        if (voice != null) runCatching { tts.setVoice(voice) }
        if (!languageOk && voice == null) return false

        tts.setPitch(applied.pitch)
        tts.setSpeechRate(applied.rate)
        return true
    }

    /**
     * Turns the greeting text into a sound file with the chosen voice. This is what lets the answering machine send the
     * greeting INTO a call in module mode (a file can be played to the call; a TTS engine cannot be pointed at it).
     * Blocking (a few seconds): call from a background thread.
     */
    fun synthesizeToFile(context: Context, config: VoicemailConfig, out: File, cancelled: () -> Boolean): Boolean {
        val handle = openTts(context, config) ?: return false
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
