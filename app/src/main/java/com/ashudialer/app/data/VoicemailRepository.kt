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
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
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
 * One greeting in "My greetings": a voice the person recorded or imported (any audio file). It is played to the caller
 * instead of a computer voice reading text.
 */
data class VoicemailGreeting(
    val id: String,
    val name: String,
    val fileName: String,
    val durationMs: Long,
    val createdAt: Long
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

    private val greetingsDir: File = File(dir, "greetings").also { it.mkdirs() }
    private val greetingsIndex = File(greetingsDir, "index.json")
    private val _greetings = MutableStateFlow<List<VoicemailGreeting>>(emptyList())

    /** "My greetings": recorded or imported voices the person can pick as the greeting. */
    val greetings: StateFlow<List<VoicemailGreeting>> = _greetings.asStateFlow()

    init {
        publish(load())
        _greetings.value = loadGreetings()
        migrateLegacyGreeting()
    }

    // ---- My greetings -------------------------------------------------------------------------------------------------

    fun greetingFileFor(greeting: VoicemailGreeting): File = File(greetingsDir, greeting.fileName)

    fun findGreeting(id: String): VoicemailGreeting? = if (id.isBlank()) null else _greetings.value.firstOrNull { it.id == id }

    /** Adds a recorded file as a new greeting (the file is moved/copied into the app's private folder). */
    @Synchronized
    fun addGreetingFromFile(name: String, source: File, extension: String = "wav"): VoicemailGreeting? {
        return try {
            if (!source.exists() || source.length() < 1_000L) return null
            val id = "g" + System.currentTimeMillis()
            val ext = extension.trim('.').lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "wav" }.take(5)
            val target = File(greetingsDir, "$id.$ext")
            source.copyTo(target, overwrite = true)
            runCatching { source.delete() }
            registerGreeting(id, name, target)
        } catch (e: Exception) {
            Log.w(TAG, "Could not add the greeting", e)
            null
        }
    }

    /** Imports an audio file the person picked (mp3, m4a, ogg, wav, opus, aac...). Null if it is not playable audio. */
    @Synchronized
    fun importGreeting(uri: Uri): VoicemailGreeting? {
        return try {
            var display = ""
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) display = c.getString(0).orEmpty()
            }
            val ext = display.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "audio" }.take(5)
            val id = "g" + System.currentTimeMillis()
            val target = File(greetingsDir, "$id.$ext")
            val copied = appContext.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { out -> input.copyTo(out) }
            }
            if (copied == null || copied < 1_000L || copied > MAX_GREETING_BYTES) {
                runCatching { target.delete() }
                return null
            }
            val name = display.substringBeforeLast('.').ifBlank { "Imported greeting" }
            registerGreeting(id, name, target)
        } catch (e: Exception) {
            Log.w(TAG, "Could not import the greeting", e)
            null
        }
    }

    private fun registerGreeting(id: String, name: String, file: File): VoicemailGreeting? {
        val duration = audioDurationMs(file)
        if (duration < 500L || duration > MAX_GREETING_MS) {
            runCatching { file.delete() }
            return null
        }
        val greeting = VoicemailGreeting(
            id = id,
            name = name.trim().ifBlank { "My greeting" }.take(60),
            fileName = file.name,
            durationMs = duration,
            createdAt = System.currentTimeMillis()
        )
        val next = _greetings.value + greeting
        saveGreetings(next)
        _greetings.value = next
        return greeting
    }

    @Synchronized
    fun renameGreeting(id: String, name: String) {
        val clean = name.trim().take(60)
        if (clean.isEmpty()) return
        val next = _greetings.value.map { if (it.id == id) it.copy(name = clean) else it }
        saveGreetings(next)
        _greetings.value = next
    }

    @Synchronized
    fun deleteGreeting(id: String) {
        val target = _greetings.value.firstOrNull { it.id == id } ?: return
        runCatching { greetingFileFor(target).delete() }
        val next = _greetings.value.filter { it.id != id }
        saveGreetings(next)
        _greetings.value = next
    }

    private fun audioDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun loadGreetings(): List<VoicemailGreeting> {
        return try {
            if (!greetingsIndex.exists()) return emptyList()
            val array = JSONArray(greetingsIndex.readText())
            val out = ArrayList<VoicemailGreeting>()
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val file = o.optString("file")
                if (file.isBlank() || !File(greetingsDir, file).exists()) continue
                out.add(
                    VoicemailGreeting(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        fileName = file,
                        durationMs = o.optLong("durationMs"),
                        createdAt = o.optLong("createdAt")
                    )
                )
            }
            out
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the greetings index", e)
            emptyList()
        }
    }

    private fun saveGreetings(list: List<VoicemailGreeting>) {
        try {
            val array = JSONArray()
            list.forEach { g ->
                array.put(
                    JSONObject()
                        .put("id", g.id)
                        .put("name", g.name)
                        .put("file", g.fileName)
                        .put("durationMs", g.durationMs)
                        .put("createdAt", g.createdAt)
                )
            }
            greetingsIndex.writeText(array.toString())
        } catch (e: Exception) {
            Log.w(TAG, "Could not save the greetings index", e)
        }
    }

    /** The first version kept ONE recorded greeting in a fixed file; it becomes the first entry of "My greetings". */
    private fun migrateLegacyGreeting() {
        try {
            val legacy = greetingFile()
            if (_greetings.value.isEmpty() && legacy.exists() && legacy.length() > 2_000L) {
                val target = File(greetingsDir, "glegacy.wav")
                legacy.copyTo(target, overwrite = true)
                registerGreeting("glegacy", "My greeting", target)
                runCatching { legacy.delete() }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Legacy greeting migration failed", e)
        }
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
        private const val MAX_GREETING_BYTES = 12L * 1024L * 1024L
        private const val MAX_GREETING_MS = 120_000L

        @Volatile
        private var instance: VoicemailRepository? = null

        fun get(context: Context): VoicemailRepository =
            instance ?: synchronized(this) {
                instance ?: VoicemailRepository(context).also { instance = it }
            }
    }
}
