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
package com.ashudialer.app.data

import android.content.Context
import com.ashudialer.app.util.phoneNumbersMatch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One number in the answering machine's "selected numbers" list. [label] is just a name to show (can be empty). */
data class VoicemailNumber(val number: String, val label: String = "")

/**
 * How the built-in answering machine behaves.
 *
 *  - [enabled]: when ON, a call that keeps ringing for [answerAfterSeconds] without being answered or declined is picked
 *    up by the app. A voice says (in English) that you are not available, a beep follows, and the caller's message is
 *    recorded. The call is then ended and the message waits in Voicemail (and next to the missed call in Recents).
 *  - [scope] + [numbers]: WHOSE calls the machine answers - everybody, only the numbers in [numbers], everybody except
 *    the numbers in [numbers], or only numbers that are not saved in your contacts.
 *  - [greetingMode]: [GREETING_VOICE] = a voice reads [greetingText] out loud; [GREETING_RECORDED] = your OWN recorded
 *    greeting is played instead.
 *  - [voiceGender] / [voiceName]: which voice reads the greeting. [voiceName] (an exact voice picked in the list) wins over
 *    [voiceGender] (a best-effort "woman" / "man").
 */
data class VoicemailConfig(
    val enabled: Boolean = false,
    val answerAfterSeconds: Int = 20,
    val scope: String = VoicemailConfig.SCOPE_ALL,
    val numbers: List<VoicemailNumber> = emptyList(),
    val greetingMode: String = VoicemailConfig.GREETING_VOICE,
    val voiceGender: String = VoicemailConfig.VOICE_FEMALE,
    val voiceName: String = "",
    /** A ready-made voice model (see VoicemailAudio.PRESETS), "" = none. Ignored when [voiceName] names an exact voice. */
    val voicePreset: String = "",
    val greetingText: String = VoicemailConfig.DEFAULT_GREETING,
    val maxMessageSeconds: Int = 120,
    /** The greeting picked from "My greetings" (an imported or recorded voice). Used when [greetingMode] is [GREETING_RECORDED]. */
    val greetingId: String = "",
    /**
     * Basic loudspeaker mode: without the Ashu Dialer module the app cannot talk INTO a call, so the only way is to answer on
     * the loudspeaker (the caller's voice is then audible). Off by default.
     */
    val allowSpeakerMode: Boolean = false
) {
    /**
     * True if the answering machine should take a call from [number]. [isSavedContact] says whether that number is
     * saved in the phone's contacts (only needed for [SCOPE_UNKNOWN]).
     */
    fun appliesTo(number: String, isSavedContact: Boolean): Boolean = when (scope) {
        SCOPE_SELECTED -> numbers.any { phoneNumbersMatch(it.number, number) }
        SCOPE_EXCEPT -> numbers.none { phoneNumbersMatch(it.number, number) }
        SCOPE_UNKNOWN -> !isSavedContact
        else -> true
    }

    companion object {
        const val SCOPE_ALL = "all"
        const val SCOPE_SELECTED = "selected"
        const val SCOPE_EXCEPT = "except"
        const val SCOPE_UNKNOWN = "unknown"

        const val GREETING_VOICE = "voice"
        const val GREETING_RECORDED = "recorded"
        const val VOICE_FEMALE = "female"
        const val VOICE_MALE = "male"
        const val DEFAULT_GREETING =
            "Hello. I am not available right now. Please leave your message after the beep, " +
                "and I will call you back as soon as I can. Thank you."

        const val MIN_ANSWER_AFTER_SECONDS = 8
        const val MAX_ANSWER_AFTER_SECONDS = 30
        const val MIN_MESSAGE_SECONDS = 15
        const val MAX_MESSAGE_SECONDS = 180
        const val MAX_NUMBERS = 200
    }
}

/** The answering-machine settings, kept in a small private preferences file and readable as a [StateFlow]. */
class VoicemailSettings private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _config = MutableStateFlow(read())
    val config: StateFlow<VoicemailConfig> = _config.asStateFlow()

    fun current(): VoicemailConfig = _config.value

    /** Applies [change] to the current settings, cleans the result up and saves it. */
    fun update(change: (VoicemailConfig) -> VoicemailConfig) {
        synchronized(this) {
            val next = clean(change(_config.value))
            prefs.edit()
                .putBoolean(K_ENABLED, next.enabled)
                .putInt(K_ANSWER_AFTER, next.answerAfterSeconds)
                .putString(K_SCOPE, next.scope)
                .putString(K_NUMBERS, numbersToJson(next.numbers))
                .putString(K_MODE, next.greetingMode)
                .putString(K_GENDER, next.voiceGender)
                .putString(K_VOICE_NAME, next.voiceName)
                .putString(K_VOICE_PRESET, next.voicePreset)
                .putString(K_TEXT, next.greetingText)
                .putInt(K_MAX_SECONDS, next.maxMessageSeconds)
                .putString(K_GREETING_ID, next.greetingId)
                .putBoolean(K_SPEAKER_MODE, next.allowSpeakerMode)
                .apply()
            _config.value = next
        }
    }

    /** Adds [number] to the selected-numbers list (nothing happens if it is already there). */
    fun addNumber(number: String, label: String = "") {
        val cleaned = number.filter { it.isDigit() || it == '+' }
        if (cleaned.isEmpty()) return
        update { c ->
            if (c.numbers.any { phoneNumbersMatch(it.number, cleaned) || it.number == cleaned }) {
                c
            } else {
                c.copy(numbers = c.numbers + VoicemailNumber(cleaned, label.trim()))
            }
        }
    }

    fun removeNumber(number: String) {
        update { c -> c.copy(numbers = c.numbers.filter { it.number != number }) }
    }

    private fun read(): VoicemailConfig {
        val d = VoicemailConfig()
        // The longest message used to be 1 minute. It is 2 minutes now; a phone that still has the old default saved gets the
        // new one once (anything the person chose themselves is left alone).
        if (!prefs.getBoolean(K_MAX_DEFAULT_V2, false)) {
            val edit = prefs.edit().putBoolean(K_MAX_DEFAULT_V2, true)
            if (prefs.getInt(K_MAX_SECONDS, d.maxMessageSeconds) == 60) edit.putInt(K_MAX_SECONDS, d.maxMessageSeconds)
            edit.apply()
        }
        return clean(
            VoicemailConfig(
                enabled = prefs.getBoolean(K_ENABLED, d.enabled),
                answerAfterSeconds = prefs.getInt(K_ANSWER_AFTER, d.answerAfterSeconds),
                scope = prefs.getString(K_SCOPE, d.scope) ?: d.scope,
                numbers = numbersFromJson(prefs.getString(K_NUMBERS, null)),
                greetingMode = prefs.getString(K_MODE, d.greetingMode) ?: d.greetingMode,
                voiceGender = prefs.getString(K_GENDER, d.voiceGender) ?: d.voiceGender,
                voiceName = prefs.getString(K_VOICE_NAME, d.voiceName) ?: d.voiceName,
                voicePreset = prefs.getString(K_VOICE_PRESET, d.voicePreset) ?: d.voicePreset,
                greetingText = prefs.getString(K_TEXT, d.greetingText) ?: d.greetingText,
                maxMessageSeconds = prefs.getInt(K_MAX_SECONDS, d.maxMessageSeconds),
                greetingId = prefs.getString(K_GREETING_ID, d.greetingId) ?: d.greetingId,
                allowSpeakerMode = prefs.getBoolean(K_SPEAKER_MODE, d.allowSpeakerMode)
            )
        )
    }

    private fun clean(c: VoicemailConfig): VoicemailConfig = c.copy(
        answerAfterSeconds = c.answerAfterSeconds.coerceIn(
            VoicemailConfig.MIN_ANSWER_AFTER_SECONDS, VoicemailConfig.MAX_ANSWER_AFTER_SECONDS
        ),
        maxMessageSeconds = c.maxMessageSeconds.coerceIn(
            VoicemailConfig.MIN_MESSAGE_SECONDS, VoicemailConfig.MAX_MESSAGE_SECONDS
        ),
        scope = when (c.scope) {
            VoicemailConfig.SCOPE_SELECTED -> VoicemailConfig.SCOPE_SELECTED
            VoicemailConfig.SCOPE_EXCEPT -> VoicemailConfig.SCOPE_EXCEPT
            VoicemailConfig.SCOPE_UNKNOWN -> VoicemailConfig.SCOPE_UNKNOWN
            else -> VoicemailConfig.SCOPE_ALL
        },
        numbers = c.numbers
            .filter { it.number.isNotBlank() }
            .distinctBy { it.number }
            .take(VoicemailConfig.MAX_NUMBERS),
        greetingMode = if (c.greetingMode == VoicemailConfig.GREETING_RECORDED) {
            VoicemailConfig.GREETING_RECORDED
        } else {
            VoicemailConfig.GREETING_VOICE
        },
        voiceGender = if (c.voiceGender == VoicemailConfig.VOICE_MALE) {
            VoicemailConfig.VOICE_MALE
        } else {
            VoicemailConfig.VOICE_FEMALE
        },
        voicePreset = c.voicePreset.take(40),
        greetingText = c.greetingText.trim().ifEmpty { VoicemailConfig.DEFAULT_GREETING }.take(600)
    )

    private fun numbersToJson(list: List<VoicemailNumber>): String {
        val array = JSONArray()
        list.forEach { array.put(JSONObject().put("n", it.number).put("l", it.label)) }
        return array.toString()
    }

    private fun numbersFromJson(raw: String?): List<VoicemailNumber> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<VoicemailNumber>()
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val n = o.optString("n")
                if (n.isNotBlank()) out.add(VoicemailNumber(n, o.optString("l")))
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    companion object {
        private const val PREFS = "ashu_voicemail_machine"
        private const val K_ENABLED = "enabled"
        private const val K_ANSWER_AFTER = "answer_after_seconds"
        private const val K_SCOPE = "scope"
        private const val K_NUMBERS = "numbers_json"
        private const val K_MODE = "greeting_mode"
        private const val K_GENDER = "voice_gender"
        private const val K_VOICE_NAME = "voice_name"
        private const val K_VOICE_PRESET = "voice_preset"
        private const val K_MAX_DEFAULT_V2 = "max_default_v2"
        private const val K_TEXT = "greeting_text"
        private const val K_MAX_SECONDS = "max_message_seconds"
        private const val K_GREETING_ID = "greeting_id"
        private const val K_SPEAKER_MODE = "allow_speaker_mode"

        @Volatile
        private var instance: VoicemailSettings? = null

        fun get(context: Context): VoicemailSettings =
            instance ?: synchronized(this) {
                instance ?: VoicemailSettings(context).also { instance = it }
            }
    }
}
