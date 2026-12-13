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
import android.util.Log
import com.ashudialer.app.util.phoneNumbersMatch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/** One message a caller left on the answering machine. The audio is a WAV file in the app's private storage. */
data class VoicemailMessage(
    val id: Long,
    val number: String,
    val name: String,
    /** When the call started ringing (it matches the missed call in Recents). */
    val callTimeMillis: Long,
    val durationMs: Long,
    val fileName: String,
    val heard: Boolean = false
)

/**
 * The answering-machine inbox. Messages live in `files/voicemail/` (private to this app, never in the gallery or Music
 * folder) with a small `index.json` next to them. Everything is also published as [StateFlow]s so the Voicemail screen,
 * the Recents list and the Dialer badge update by themselves.
 */
class VoicemailRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val dir: File = File(appContext.filesDir, "voicemail").also { it.mkdirs() }
    private val indexFile = File(dir, "index.json")

    private val _messages = MutableStateFlow<List<VoicemailMessage>>(emptyList())
    val messages: StateFlow<List<VoicemailMessage>> = _messages.asStateFlow()

    private val _unreadCount = MutableStateFlow(0)
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    /** A short sentence about the last answering-machine call that could not be recorded (null = nothing to report). */
    private val _lastProblem = MutableStateFlow<String?>(null)
    val lastProblem: StateFlow<String?> = _lastProblem.asStateFlow()

    init {
        publish(load())
    }

    fun fileFor(message: VoicemailMessage): File = File(dir, message.fileName)

    /** Where the next incoming message is written. */
    fun newMessageFile(): File = File(dir, "vm_${System.currentTimeMillis()}.wav")

    /** The person's own recorded greeting (used when Greeting = "My own recording"). */
    fun greetingFile(): File = File(dir, "my_greeting.wav")

    fun hasRecordedGreeting(): Boolean = greetingFile().let { it.exists() && it.length() > 2_000L }

    fun deleteRecordedGreeting() {
        runCatching { greetingFile().delete() }
    }

    fun reportProblem(text: String?) {
        _lastProblem.value = text
    }

    @Synchronized
    fun add(message: VoicemailMessage) {
        val next = (listOf(message) + _messages.value.filter { it.id != message.id })
            .sortedByDescending { it.callTimeMillis }
        save(next)
        publish(next)
    }

    @Synchronized
    fun markHeard(id: Long) {
        val list = _messages.value
        if (list.none { it.id == id && !it.heard }) return
        val next = list.map { if (it.id == id) it.copy(heard = true) else it }
        save(next)
        publish(next)
    }

    @Synchronized
    fun markAllHeard() {
        val list = _messages.value
        if (list.all { it.heard }) return
        val next = list.map { it.copy(heard = true) }
        save(next)
        publish(next)
    }

    @Synchronized
    fun delete(id: Long) {
        val list = _messages.value
        val target = list.firstOrNull { it.id == id } ?: return
        runCatching { fileFor(target).delete() }
        val next = list.filter { it.id != id }
        save(next)
        publish(next)
    }

    @Synchronized
    fun deleteAll() {
        _messages.value.forEach { runCatching { fileFor(it).delete() } }
        save(emptyList())
        publish(emptyList())
    }

    /**
     * The message that belongs to a missed call, if the answering machine took one. A call is matched by number and by
     * time: the message must have been left within a few minutes of that call ringing.
     */
    fun findFor(number: String, callTimeMillis: Long, toleranceMs: Long = 6 * 60 * 1000L): VoicemailMessage? {
        if (number.isBlank()) return null
        return _messages.value.firstOrNull {
            abs(it.callTimeMillis - callTimeMillis) <= toleranceMs && phoneNumbersMatch(it.number, number)
        }
    }

    private fun publish(list: List<VoicemailMessage>) {
        _messages.value = list
        _unreadCount.value = list.count { !it.heard }
    }

    private fun load(): List<VoicemailMessage> {
        return try {
            if (!indexFile.exists()) return emptyList()
            val array = JSONArray(indexFile.readText())
            val out = ArrayList<VoicemailMessage>()
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val file = o.optString("file")
                if (file.isBlank() || !File(dir, file).exists()) continue
                out.add(
                    VoicemailMessage(
                        id = o.optLong("id"),
                        number = o.optString("number"),
                        name = o.optString("name"),
                        callTimeMillis = o.optLong("callTime"),
                        durationMs = o.optLong("durationMs"),
                        fileName = file,
                        heard = o.optBoolean("heard", false)
                    )
                )
            }
            out.sortedByDescending { it.callTimeMillis }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the voicemail index", e)
            emptyList()
        }
    }

    private fun save(list: List<VoicemailMessage>) {
        try {
            val array = JSONArray()
            list.forEach { m ->
                array.put(
                    JSONObject()
                        .put("id", m.id)
                        .put("number", m.number)
                        .put("name", m.name)
                        .put("callTime", m.callTimeMillis)
                        .put("durationMs", m.durationMs)
                        .put("file", m.fileName)
                        .put("heard", m.heard)
                )
            }
            // write to a temp file first, so a crash half-way never leaves a broken index behind
            val tmp = File(dir, "index.json.tmp")
            tmp.writeText(array.toString())
            if (!tmp.renameTo(indexFile)) {
                indexFile.writeText(array.toString())
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not save the voicemail index", e)
        }
    }

    companion object {
        private const val TAG = "VoicemailRepository"

        @Volatile
        private var instance: VoicemailRepository? = null

        fun get(context: Context): VoicemailRepository =
            instance ?: synchronized(this) {
                instance ?: VoicemailRepository(context).also { instance = it }
            }
    }
}
