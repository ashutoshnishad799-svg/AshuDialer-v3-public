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

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Plays ONE voicemail message (or the person's recorded greeting) at a time, through the loudspeaker, for the Voicemail
 * screen. All calls come from the main thread. [state] tells the screen which item is playing and how far it is.
 */
object VoicemailPlayer {

    private const val TAG = "VoicemailPlayer"

    data class PlayState(
        /** The key of the item that is playing ("msg-123" or "greeting"), or null when nothing plays. */
        val playingKey: String? = null,
        val positionMs: Int = 0,
        val durationMs: Int = 0
    )

    private val _state = MutableStateFlow(PlayState())
    val state: StateFlow<PlayState> = _state.asStateFlow()

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null

    private val ticker = object : Runnable {
        override fun run() {
            val p = player ?: return
            try {
                _state.value = _state.value.copy(positionMs = p.currentPosition)
            } catch (e: Exception) {
                return
            }
            handler.postDelayed(this, 200L)
        }
    }

    /** Starts playing [file] under [key]; if that same key is already playing, it stops instead. */
    fun toggle(key: String, file: File) {
        if (_state.value.playingKey == key) {
            stop()
        } else {
            play(key, file)
        }
    }

    fun play(key: String, file: File): Boolean {
        stop()
        if (!file.exists() || file.length() < 1_000L) return false
        val p = MediaPlayer()
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            p.setDataSource(file.absolutePath)
            p.setOnCompletionListener { stop() }
            p.setOnErrorListener { _, _, _ ->
                stop()
                true
            }
            p.prepare()
            p.start()
            player = p
            _state.value = PlayState(playingKey = key, positionMs = 0, durationMs = p.duration)
            handler.postDelayed(ticker, 200L)
            return true
        } catch (e: Exception) {
            Log.w(TAG, "Could not play ${file.name}", e)
            runCatching { p.release() }
            player = null
            _state.value = PlayState()
            return false
        }
    }

    fun stop() {
        handler.removeCallbacks(ticker)
        val p = player
        player = null
        if (p != null) {
            runCatching { p.stop() }
            runCatching { p.release() }
        }
        _state.value = PlayState()
    }
}
