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
package com.ashudialer.app.ui.screens

import android.Manifest
import android.content.Intent
import android.telephony.TelephonyManager
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.ashudialer.app.appcalls.PrivilegedAudio
import com.ashudialer.app.data.Contact
import com.ashudialer.app.data.VoicemailConfig
import com.ashudialer.app.data.VoicemailGreeting
import com.ashudialer.app.data.VoicemailMessage
import com.ashudialer.app.data.VoicemailNumber
import com.ashudialer.app.data.VoicemailRepository
import com.ashudialer.app.data.VoicemailSettings
import com.ashudialer.app.telecom.VoiceChoice
import com.ashudialer.app.telecom.VoicePreset
import com.ashudialer.app.telecom.VoiceRecorder
import com.ashudialer.app.telecom.ShizukuMessageRecorder
import com.ashudialer.app.telecom.VoicemailAudio
import com.ashudialer.app.telecom.VoicemailEngine
import com.ashudialer.app.telecom.VoicemailHelper
import com.ashudialer.app.telecom.VoicemailNotifications
import com.ashudialer.app.telecom.VoicemailPlayer
import com.ashudialer.app.telecom.VoicemailSim
import com.ashudialer.app.ui.components.Avatar
import com.ashudialer.app.ui.components.bounceClick
import com.ashudialer.app.ui.components.liquidGlass
import com.ashudialer.app.ui.theme.DialerPalette
import com.ashudialer.app.ui.theme.LocalDialerPalette
import com.ashudialer.app.util.phoneNumbersMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Voicemail. Three pages:
 *
 *  - Messages: what callers left on the built-in answering machine (play, call back, delete);
 *  - Setup: the answering machine itself - on/off, WHOSE calls it answers (everybody / only selected numbers / everybody
 *    except selected numbers / only numbers that are not saved), how long it rings first, the greeting (a woman's or a
 *    man's English voice reading your own words, or your own recorded voice) and the longest message;
 *  - Carrier: the phone company's voicemail (pick the SIM, see/enter its number, call it). Long-press 1 on the keypad
 *    still goes straight to the carrier voicemail.
 */
@Composable
fun VoicemailScreen(
    contacts: List<Contact>,
    onBack: () -> Unit,
    onCallNumber: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalDialerPalette.current
    val context = LocalContext.current
    val repo = remember { VoicemailRepository.get(context) }
    val settings = remember { VoicemailSettings.get(context) }
    val messages by repo.messages.collectAsState()
    val unread by repo.unreadCount.collectAsState()
    val problem by repo.lastProblem.collectAsState()
    val config by settings.config.collectAsState()
    var tab by rememberSaveable { mutableStateOf(0) }

    // Microphone permission, asked only when it is really needed (turning the machine on, recording a greeting).
    var afterMic by remember { mutableStateOf<(() -> Unit)?>(null) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = afterMic
        afterMic = null
        if (granted) {
            action?.invoke()
        } else {
            Toast.makeText(context, "The microphone permission is needed to record messages", Toast.LENGTH_LONG).show()
        }
    }
    val withMic: (() -> Unit) -> Unit = { action ->
        if (VoicemailEngine.hasMicPermission(context)) {
            action()
        } else {
            afterMic = action
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val turnOn: () -> Unit = {
        withMic {
            settings.update { it.copy(enabled = true) }
            Toast.makeText(context, "Answering machine is ON", Toast.LENGTH_SHORT).show()
        }
    }

    DisposableEffect(Unit) {
        onDispose { VoicemailPlayer.stop() }
    }

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
            }
            Column(Modifier.weight(1f)) {
                Text("Voicemail", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = palette.textPrimary)
                Text(
                    text = when {
                        config.enabled -> "Answering machine is ON"
                        else -> "Answering machine is OFF"
                    },
                    fontSize = 12.5.sp,
                    color = if (config.enabled) palette.callGreen else palette.textSecondary
                )
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TabPill(if (unread > 0) "Messages ($unread)" else "Messages", tab == 0, palette) { tab = 0 }
            TabPill("Setup", tab == 1, palette) { tab = 1 }
            TabPill("Carrier", tab == 2, palette) { tab = 2 }
        }

        when (tab) {
            0 -> MessagesTab(
                messages = messages,
                contacts = contacts,
                problem = problem,
                machineOn = config.enabled,
                palette = palette,
                onTurnOn = turnOn,
                onDismissProblem = { repo.reportProblem(null) },
                onCallNumber = onCallNumber,
                modifier = Modifier.weight(1f)
            )
            1 -> SetupTab(
                config = config,
                contacts = contacts,
                repo = repo,
                settings = settings,
                palette = palette,
                onTurnOn = turnOn,
                withMic = withMic,
                modifier = Modifier.weight(1f)
            )
            else -> CarrierTab(palette = palette, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun TabPill(text: String, selected: Boolean, palette: DialerPalette, onClick: () -> Unit) {
    Text(
        text = text,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        color = if (selected) Color.White else palette.textPrimary,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) palette.accent else palette.searchBackground)
            .bounceClick(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp)
    )
}

// ---------------------------------------------------------------------------------------------------------------------
// Messages
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun MessagesTab(
    messages: List<VoicemailMessage>,
    contacts: List<Contact>,
    problem: String?,
    machineOn: Boolean,
    palette: DialerPalette,
    onTurnOn: () -> Unit,
    onDismissProblem: () -> Unit,
    onCallNumber: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repo = remember { VoicemailRepository.get(context) }
    val play by VoicemailPlayer.state.collectAsState()
    var confirmDeleteAll by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (problem != null) {
            item {
                Column(
                    Modifier.fillMaxWidth().liquidGlass(palette, RoundedCornerShape(20.dp)).padding(14.dp)
                ) {
                    Text("The last call could not be recorded", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.danger)
                    Spacer(Modifier.height(4.dp))
                    Text(problem, fontSize = 13.sp, color = palette.textSecondary)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "OK",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(palette.accentSoft)
                            .bounceClick(onClick = onDismissProblem)
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }

        if (messages.isEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().liquidGlass(palette, RoundedCornerShape(22.dp)).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(palette.accentSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Voicemail, contentDescription = null, tint = palette.accent, modifier = Modifier.size(32.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("No voicemail yet", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "When someone calls and you do not pick up, the answering machine takes their message. " +
                            "It shows up here, and next to the missed call in Recents.",
                        fontSize = 13.5.sp,
                        color = palette.textSecondary
                    )
                    if (!machineOn) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Turn on the answering machine",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(palette.accent)
                                .bounceClick(onClick = onTurnOn)
                                .padding(horizontal = 20.dp, vertical = 11.dp)
                        )
                    }
                }
            }
        } else {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (messages.size == 1) "1 message" else "${messages.size} messages",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "Delete all",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.danger,
                        modifier = Modifier
                            .bounceClick { confirmDeleteAll = true }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }
            items(messages) { message ->
                val key = "msg-${message.id}"
                val playing = play.playingKey == key
                val photo = contacts.firstOrNull { phoneNumbersMatch(it.phoneNumber, message.number) }?.photoUri
                MessageCard(
                    message = message,
                    photoUri = photo,
                    playing = playing,
                    positionMs = if (playing) play.positionMs else 0,
                    durationMs = if (playing && play.durationMs > 0) play.durationMs else message.durationMs.toInt(),
                    palette = palette,
                    onPlay = {
                        if (playing) {
                            VoicemailPlayer.stop()
                        } else if (VoicemailPlayer.play(key, repo.fileFor(message))) {
                            repo.markHeard(message.id)
                        } else {
                            Toast.makeText(context, "This message could not be played", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onCall = { onCallNumber(message.number) },
                    onDelete = {
                        if (playing) VoicemailPlayer.stop()
                        repo.delete(message.id)
                    }
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            containerColor = palette.solidBackground,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Delete all messages?") },
            text = { Text("All voicemail messages will be removed from this phone. This cannot be undone.") },
            confirmButton = {
                Text(
                    "Delete all",
                    fontWeight = FontWeight.Bold,
                    color = palette.danger,
                    modifier = Modifier
                        .bounceClick {
                            VoicemailPlayer.stop()
                            repo.deleteAll()
                            VoicemailNotifications.clearNewMessage(context)
                            confirmDeleteAll = false
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            },
            dismissButton = {
                Text(
                    "Cancel",
                    fontWeight = FontWeight.Bold,
                    color = palette.accent,
                    modifier = Modifier
                        .bounceClick { confirmDeleteAll = false }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        )
    }
}

@Composable
private fun MessageCard(
    message: VoicemailMessage,
    photoUri: String?,
    playing: Boolean,
    positionMs: Int,
    durationMs: Int,
    palette: DialerPalette,
    onPlay: () -> Unit,
    onCall: () -> Unit,
    onDelete: () -> Unit
) {
    val title = message.name.ifBlank { message.number }.ifBlank { "Unknown caller" }
    val whenText = DateUtils.getRelativeTimeSpanString(
        message.callTimeMillis,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE
    ).toString()
    val fraction = if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Column(Modifier.fillMaxWidth().liquidGlass(palette, RoundedCornerShape(22.dp)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(name = title, photoUri = photoUri, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!message.heard) {
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.size(9.dp).clip(CircleShape).background(palette.accent))
                    }
                }
                Text(
                    "$whenText  \u2022  ${VoicemailNotifications.formatLength(message.durationMs)}",
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(palette.accent).bounceClick(onClick = onPlay),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playing) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(palette.textSecondary.copy(alpha = 0.2f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(palette.accent)
                    )
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    VoicemailNotifications.formatLength(positionMs.toLong()) + " / " +
                        VoicemailNotifications.formatLength(durationMs.toLong()),
                    fontSize = 11.5.sp,
                    color = palette.textSecondary
                )
            }
            Spacer(Modifier.width(4.dp))
            val canCallBack = message.number.any { it.isDigit() }
            IconButton(onClick = onCall, enabled = canCallBack) {
                Icon(
                    Icons.Filled.Call,
                    contentDescription = "Call back",
                    tint = if (canCallBack) palette.callGreen else palette.textSecondary.copy(alpha = 0.4f)
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = palette.danger)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Setup (the answering machine)
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun SetupTab(
    config: VoicemailConfig,
    contacts: List<Contact>,
    repo: VoicemailRepository,
    settings: VoicemailSettings,
    palette: DialerPalette,
    onTurnOn: () -> Unit,
    withMic: (() -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // ---- on / off ----
        Row(
            Modifier.fillMaxWidth().liquidGlass(palette, RoundedCornerShape(22.dp)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Answering machine", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Spacer(Modifier.height(2.dp))
                val machineMode = remember(config) { VoicemailEngine.resolveMode(context, config) }
                Text(
                    when {
                        !config.enabled -> "Off. Calls you do not answer just ring out."
                        machineMode == VoicemailEngine.AudioMode.NONE ->
                            "On, but it will NOT answer yet: set up Shizuku (no root needed), install the Ashu Dialer module, or allow Basic loudspeaker mode below."
                        else ->
                            "Picks up a call you do not answer after ${config.answerAfterSeconds} seconds, plays your " +
                                "greeting and records the caller's message."
                    },
                    fontSize = 13.sp,
                    color = palette.textSecondary
                )
            }
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = config.enabled,
                onCheckedChange = { on ->
                    if (on) onTurnOn() else settings.update { it.copy(enabled = false) }
                },
                colors = SwitchDefaults.colors(checkedTrackColor = palette.accent)
            )
        }

        // ---- real (module) or basic (loudspeaker) ----
        ModeCard(config, settings, palette)

        // ---- whose calls ----
        SectionCard("Whose calls?", palette) {
            OptionRow(
                "All numbers", "Every call you do not answer",
                config.scope == VoicemailConfig.SCOPE_ALL, palette
            ) { settings.update { it.copy(scope = VoicemailConfig.SCOPE_ALL) } }
            OptionRow(
                "Only selected numbers", "Only the numbers you add below",
                config.scope == VoicemailConfig.SCOPE_SELECTED, palette
            ) { settings.update { it.copy(scope = VoicemailConfig.SCOPE_SELECTED) } }
            OptionRow(
                "All except selected numbers", "Everybody, but never the numbers you add below",
                config.scope == VoicemailConfig.SCOPE_EXCEPT, palette
            ) { settings.update { it.copy(scope = VoicemailConfig.SCOPE_EXCEPT) } }
            OptionRow(
                "Only unsaved numbers", "Callers who are not in your contacts",
                config.scope == VoicemailConfig.SCOPE_UNKNOWN, palette
            ) { settings.update { it.copy(scope = VoicemailConfig.SCOPE_UNKNOWN) } }

            if (config.scope == VoicemailConfig.SCOPE_SELECTED || config.scope == VoicemailConfig.SCOPE_EXCEPT) {
                NumbersEditor(config, contacts, settings, palette)
            }
        }

        // ---- how long it rings ----
        SectionCard("Pick up after", palette) {
            Text(
                "How long a call rings before the machine answers it. If your carrier's own voicemail answers " +
                    "first, choose a shorter time.",
                fontSize = 12.5.sp,
                color = palette.textSecondary
            )
            ChoiceChips(
                options = listOf("10 s" to 10, "15 s" to 15, "20 s" to 20, "25 s" to 25, "30 s" to 30),
                selected = config.answerAfterSeconds,
                palette = palette
            ) { value -> settings.update { it.copy(answerAfterSeconds = value) } }
        }

        // ---- greeting ----
        GreetingCard(config, repo, settings, palette, withMic)

        // ---- message length ----
        SectionCard("Longest message", palette) {
            ChoiceChips(
                options = listOf("30 s" to 30, "1 min" to 60, "2 min" to 120, "3 min" to 180),
                selected = config.maxMessageSeconds,
                palette = palette
            ) { value -> settings.update { it.copy(maxMessageSeconds = value) } }
            Text(
                "The message also ends by itself when the caller stops talking or hangs up.",
                fontSize = 12.5.sp,
                color = palette.textSecondary
            )
        }

        // ---- how it works ----
        Column(Modifier.fillMaxWidth().liquidGlass(palette, RoundedCornerShape(22.dp)).padding(16.dp)) {
            Text("Good to know", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Spacer(Modifier.height(6.dp))
            listOf(
                "The app answers the call, switches to the loudspeaker, plays the greeting and records the caller " +
                    "through the phone's microphone. Keep the phone where nothing covers the speaker or the mic.",
                "Android cannot send sound straight into a call, so the sound quality depends on your phone.",
                "The machine never answers while you are already on another call.",
                "While it is talking you can tap Pick up on the call screen to speak to the caller yourself."
            ).forEach { line ->
                Text("\u2022  $line", fontSize = 13.sp, color = palette.textSecondary, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionCard(title: String, palette: DialerPalette, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().liquidGlass(palette, RoundedCornerShape(22.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
        content()
    }
}

@Composable
private fun OptionRow(title: String, subtitle: String, selected: Boolean, palette: DialerPalette, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) palette.accentSoft else palette.searchBackground)
            .border(1.5.dp, if (selected) palette.accent else Color.Transparent, shape)
            .bounceClick(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (selected) palette.accent else palette.textSecondary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Text(subtitle, fontSize = 12.5.sp, color = palette.textSecondary)
        }
    }
}

@Composable
private fun <T> ChoiceChips(
    options: List<Pair<String, T>>,
    selected: T,
    palette: DialerPalette,
    onSelect: (T) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (label, value) ->
            val isSelected = value == selected
            Text(
                text = label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = if (isSelected) Color.White else palette.textPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isSelected) palette.accent else palette.searchBackground)
                    .bounceClick { onSelect(value) }
                    .padding(horizontal = 16.dp, vertical = 9.dp)
            )
        }
    }
}

/** One ready-made voice model: its name, a short feel, and whether it is a man's or a woman's voice. */
@Composable
private fun VoiceModelCard(preset: VoicePreset, selected: Boolean, palette: DialerPalette, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .size(width = 132.dp, height = 92.dp)
            .clip(shape)
            .background(if (selected) palette.accentSoft else palette.searchBackground)
            .border(if (selected) 1.5.dp else 0.dp, if (selected) palette.accent else Color.Transparent, shape)
            .bounceClick(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = if (preset.gender == VoicemailConfig.VOICE_MALE) "MAN" else "WOMAN",
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = palette.accent
        )
        Column {
            Text(preset.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary, maxLines = 1)
            Text(preset.subtitle, fontSize = 11.5.sp, color = palette.textSecondary, maxLines = 2, lineHeight = 14.sp)
        }
    }
}

@Composable
private fun PillButton(text: String, palette: DialerPalette, filled: Boolean = false, onClick: () -> Unit) {
    Text(
        text = text,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.Bold,
        color = if (filled) Color.White else palette.accent,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) palette.accent else palette.accentSoft)
            .bounceClick(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp)
    )
}

// ---- the list of numbers (for "only selected" / "all except selected") ----

@Composable
private fun NumbersEditor(
    config: VoicemailConfig,
    contacts: List<Contact>,
    settings: VoicemailSettings,
    palette: DialerPalette
) {
    val context = LocalContext.current
    var typed by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    val selectedMode = config.scope == VoicemailConfig.SCOPE_SELECTED

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (selectedMode) "Numbers the machine answers" else "Numbers the machine never answers",
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary
        )
        if (config.numbers.isEmpty()) {
            Text(
                if (selectedMode) {
                    "No numbers yet - until you add one, the machine will not answer anybody."
                } else {
                    "No numbers yet - the machine answers everybody."
                },
                fontSize = 12.5.sp,
                color = palette.textSecondary
            )
        } else {
            config.numbers.forEach { entry ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.searchBackground)
                        .padding(start = 14.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        if (entry.label.isNotBlank()) {
                            Text(entry.label, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(entry.number, fontSize = 12.5.sp, color = palette.textSecondary, maxLines = 1)
                        } else {
                            Text(entry.number, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1)
                        }
                    }
                    IconButton(onClick = { settings.removeNumber(entry.number) }) {
                        Icon(Icons.Filled.Close, contentDescription = "Remove", tint = palette.textSecondary)
                    }
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(palette.searchBackground)
                .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f)) {
                if (typed.isEmpty()) Text("Type a number", fontSize = 15.sp, color = palette.textSecondary)
                BasicTextField(
                    value = typed,
                    onValueChange = { typed = it.filter { c -> c.isDigit() || c == '+' }.take(20) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 15.sp),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(palette.accent)
                    .bounceClick {
                        if (typed.length < 3) {
                            Toast.makeText(context, "Type the full number first", Toast.LENGTH_SHORT).show()
                        } else {
                            settings.addNumber(typed)
                            typed = ""
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add number", tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Contacts, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
            PillButton("Pick from contacts", palette) { picking = true }
        }
    }

    if (picking) {
        ContactPickerDialog(
            contacts = contacts,
            added = config.numbers,
            palette = palette,
            onPick = { contact ->
                settings.addNumber(contact.phoneNumber, contact.displayName)
            },
            onDismiss = { picking = false }
        )
    }
}

@Composable
private fun ContactPickerDialog(
    contacts: List<Contact>,
    added: List<VoicemailNumber>,
    palette: DialerPalette,
    onPick: (Contact) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(query, contacts) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) contacts else contacts.filter {
            it.displayName.lowercase().contains(q) || it.phoneNumber.contains(q)
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(palette.solidBackground)
                .padding(16.dp)
        ) {
            Text("Choose contacts", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.searchBackground)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                if (query.isEmpty()) Text("Search name or number", fontSize = 15.sp, color = palette.textSecondary)
                BasicTextField(
                    value = query,
                    onValueChange = { query = it.take(40) },
                    singleLine = true,
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 15.sp),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(8.dp))
            if (shown.isEmpty()) {
                Text(
                    "No contacts found",
                    fontSize = 14.sp,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(shown) { contact ->
                        val already = added.any { phoneNumbersMatch(it.number, contact.phoneNumber) }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .bounceClick(enabled = !already) { onPick(contact) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Avatar(name = contact.displayName, photoUri = contact.photoUri, size = 38.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(contact.displayName, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(contact.phoneNumber, fontSize = 12.5.sp, color = palette.textSecondary, maxLines = 1)
                            }
                            if (already) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = "Added", tint = palette.callGreen, modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                PillButton("Done", palette, filled = true, onClick = onDismiss)
            }
        }
    }
}

// ---- real (module) or basic (loudspeaker) ----

@Composable
private fun ModeCard(config: VoicemailConfig, settings: VoicemailSettings, palette: DialerPalette) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val real = remember(tick) { PrivilegedAudio.canAnswerForReal(context) }
    val moduleThere = remember(tick) { PrivilegedAudio.hasCaptureAudioOutput(context) }
    val shizukuReady = remember(tick) { ShizukuMessageRecorder.ready(context) }
    var showDetails by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth().liquidGlass(palette, RoundedCornerShape(22.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(if (real) palette.callGreen.copy(alpha = 0.2f) else palette.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (real) Icons.Filled.CheckCircle else Icons.Filled.Voicemail,
                    contentDescription = null,
                    tint = if (real) palette.callGreen else palette.accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        real -> "Module mode: real voicemail"
                        moduleThere -> "Module found, voicemail audio not ready"
                        shizukuReady -> "Shizuku mode: silent voicemail, no root"
                        else -> "Module / Shizuku not set up"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Text(
                    when {
                        real -> "The caller hears your greeting straight in the call, and you hear nothing. The caller's voice is recorded cleanly."
                        moduleThere -> "The module is flashed, but the phone has no call-audio output or the switch is off in the module's Web UI. Open Details."
                        shizukuReady -> "Shizuku is running and allowed. The greeting plays on the loudspeaker, then the phone goes silent and the caller's message is recorded straight from the call. Nothing is played to you."
                        else -> "For a SILENT voicemail use Shizuku (no root: open Call recording setup and finish the Shizuku steps) or the Ashu Dialer module (root). Without them the caller is heard on the loudspeaker."
                    },
                    fontSize = 12.5.sp,
                    color = palette.textSecondary
                )
            }
        }
        if (!real) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Basic loudspeaker mode", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    Text(
                        "Without the module the greeting plays on the loudspeaker. With Shizuku the caller's message is then recorded " +
                            "silently; without it you also hear the caller. Off = the machine only answers when Shizuku can record silently.",
                        fontSize = 12.5.sp,
                        color = palette.textSecondary
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = config.allowSpeakerMode,
                    onCheckedChange = { on -> settings.update { it.copy(allowSpeakerMode = on) } },
                    colors = SwitchDefaults.colors(checkedTrackColor = palette.accent)
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Check again", palette) { tick += 1 }
            PillButton(if (showDetails) "Hide details" else "Details", palette) { showDetails = !showDetails }
        }
        if (showDetails) {
            Text(
                PrivilegedAudio.describe(context),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textSecondary
            )
        }
    }
}

// ---- the greeting ----

@Composable
private fun GreetingCard(
    config: VoicemailConfig,
    repo: VoicemailRepository,
    settings: VoicemailSettings,
    palette: DialerPalette,
    withMic: (() -> Unit) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val play by VoicemailPlayer.state.collectAsState()
    val greetings by repo.greetings.collectAsState()

    var previewing by remember { mutableStateOf(false) }
    var showTtsHelp by remember { mutableStateOf(false) }
    if (showTtsHelp) {
        com.ashudialer.app.ui.components.HelpGuidesDialog(
            topic = com.ashudialer.app.ui.components.GuideTopic.VOICE,
            onDismiss = { showTtsHelp = false }
        )
    }
    val previewStop = remember { AtomicBoolean(false) }
    var recording by remember { mutableStateOf(false) }
    var recSeconds by remember { mutableIntStateOf(0) }
    val recordStop = remember { AtomicBoolean(false) }
    var showVoices by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<VoicemailGreeting?>(null) }
    // What is typed lives here and is saved a moment after the last key. (It is NOT re-read from the settings on every
    // key: the settings trim the text, which would eat a space the person has just typed.)
    var draft by remember { mutableStateOf(config.greetingText) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val added = withContext(Dispatchers.IO) { repo.importGreeting(uri) }
                if (added != null) {
                    settings.update { it.copy(greetingMode = VoicemailConfig.GREETING_RECORDED, greetingId = added.id) }
                    Toast.makeText(context, "Added \"${added.name}\"", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(
                        context,
                        "That file could not be used. Pick a short audio file (mp3, m4a, wav, ogg) of up to 2 minutes.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            previewStop.set(true)
            recordStop.set(true)
        }
    }
    LaunchedEffect(draft) {
        delay(450L)
        if (draft != config.greetingText) settings.update { it.copy(greetingText = draft) }
    }
    LaunchedEffect(recording) {
        if (recording) {
            recSeconds = 0
            while (true) {
                delay(1_000L)
                recSeconds += 1
            }
        }
    }

    fun togglePreview(previewConfig: VoicemailConfig) {
        if (previewing) {
            previewStop.set(true)
            return
        }
        VoicemailPlayer.stop()
        previewStop.set(false)
        previewing = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                VoicemailAudio.speak(context, previewConfig, VoicemailAudio.USAGE_PREVIEW) { previewStop.get() }
            }
            previewing = false
            if (!ok && !previewStop.get()) showTtsHelp = true
        }
    }

    fun startRecording() {
        VoicemailPlayer.stop()
        previewStop.set(true)
        recordStop.set(false)
        recording = true
        scope.launch {
            val tmp = File(context.cacheDir, "my_greeting_tmp.wav")
            val result = withContext(Dispatchers.IO) {
                VoiceRecorder(context).record(tmp, VoiceRecorder.Rules(maxMs = 30_000L), { recordStop.get() })
            }
            recording = false
            if (result.ok && result.durationMs >= 1_000L && result.peak >= 300) {
                val added = withContext(Dispatchers.IO) {
                    VoiceRecorder.normalize(tmp)
                    repo.addGreetingFromFile("My greeting ${repo.greetings.value.size + 1}", tmp)
                }
                if (added != null) {
                    settings.update { it.copy(greetingMode = VoicemailConfig.GREETING_RECORDED, greetingId = added.id) }
                    Toast.makeText(context, "Your greeting is saved", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "The greeting could not be saved", Toast.LENGTH_SHORT).show()
                }
            } else {
                withContext(Dispatchers.IO) { runCatching { tmp.delete() } }
                Toast.makeText(
                    context,
                    result.problem ?: "Nothing was recorded. Try again, closer to the microphone.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    SectionCard("Greeting", palette) {
        OptionRow(
            "A voice reads my message", "An English voice - a woman or a man - says what you type",
            config.greetingMode == VoicemailConfig.GREETING_VOICE, palette
        ) { settings.update { it.copy(greetingMode = VoicemailConfig.GREETING_VOICE) } }
        OptionRow(
            "My own voice", "Your recordings and any audio file you add (a custom voice)",
            config.greetingMode == VoicemailConfig.GREETING_RECORDED, palette
        ) { settings.update { it.copy(greetingMode = VoicemailConfig.GREETING_RECORDED) } }

        if (config.greetingMode == VoicemailConfig.GREETING_VOICE) {
            Text("Voice", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            ChoiceChips(
                options = listOf("Woman" to VoicemailConfig.VOICE_FEMALE, "Man" to VoicemailConfig.VOICE_MALE),
                selected = if (config.voiceName.isBlank() && config.voicePreset.isBlank()) config.voiceGender else "",
                palette = palette
            ) { gender -> settings.update { it.copy(voiceGender = gender, voiceName = "", voicePreset = "") } }
            if (config.voiceName.isNotBlank()) {
                Text(
                    "A voice you picked from the list is in use. Tap Woman or Man (or a voice model) to go back to automatic.",
                    fontSize = 12.5.sp,
                    color = palette.textSecondary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("More voices", palette) { showVoices = true }
            }

            Text("Voice models", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Text(
                "Tap a model to use it and hear it. Every model has its own pitch and speed; the men's models start from a man's voice.",
                fontSize = 12.5.sp,
                color = palette.textSecondary
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                VoicemailAudio.PRESETS.forEach { preset ->
                    VoiceModelCard(
                        preset = preset,
                        selected = config.voiceName.isBlank() && config.voicePreset == preset.id,
                        palette = palette
                    ) {
                        settings.update { it.copy(voicePreset = preset.id, voiceGender = preset.gender, voiceName = "") }
                        if (!previewing) {
                            togglePreview(
                                config.copy(
                                    voicePreset = preset.id,
                                    voiceGender = preset.gender,
                                    voiceName = "",
                                    greetingText = draft.ifBlank { VoicemailConfig.DEFAULT_GREETING }
                                )
                            )
                        }
                    }
                }
            }

            Text("What the voice says", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.searchBackground)
                    .padding(14.dp)
            ) {
                BasicTextField(
                    value = draft,
                    onValueChange = { value -> draft = value.take(600) },
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 15.sp),
                    cursorBrush = SolidColor(palette.accent),
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp)
                )
            }
            Text(
                "Write it in English so the voice sounds natural. Text written in Hindi (Devanagari) is read by a Hindi voice.",
                fontSize = 12.5.sp,
                color = palette.textSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(if (previewing) "Stop" else "Hear it", palette, filled = true) {
                    togglePreview(config.copy(greetingText = draft.ifBlank { VoicemailConfig.DEFAULT_GREETING }))
                }
                PillButton("Reset text", palette) {
                    draft = VoicemailConfig.DEFAULT_GREETING
                }
            }
        } else {
            Text("My greetings", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            if (greetings.isEmpty()) {
                Text(
                    "Nothing here yet. Record your own voice, or add an audio file (for example a custom voice). " +
                        "Until you pick one, a voice reads your message instead.",
                    fontSize = 12.5.sp,
                    color = palette.textSecondary
                )
            }
            greetings.forEach { g ->
                val key = "greeting-${g.id}"
                val playingThis = play.playingKey == key
                val selected = config.greetingId == g.id
                val shape = RoundedCornerShape(16.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(if (selected) palette.accentSoft else palette.searchBackground)
                        .border(1.5.dp, if (selected) palette.accent else Color.Transparent, shape)
                        .padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                        contentDescription = if (selected) "Selected" else "Select",
                        tint = if (selected) palette.accent else palette.textSecondary,
                        modifier = Modifier
                            .size(22.dp)
                            .bounceClick { settings.update { it.copy(greetingId = g.id, greetingMode = VoicemailConfig.GREETING_RECORDED) } }
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(
                        Modifier
                            .weight(1f)
                            .bounceClick { settings.update { it.copy(greetingId = g.id, greetingMode = VoicemailConfig.GREETING_RECORDED) } }
                            .padding(vertical = 6.dp)
                    ) {
                        Text(g.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(VoicemailNotifications.formatLength(g.durationMs), fontSize = 12.sp, color = palette.textSecondary)
                    }
                    IconButton(onClick = {
                        if (playingThis) {
                            VoicemailPlayer.stop()
                        } else if (!VoicemailPlayer.play(key, repo.greetingFileFor(g))) {
                            Toast.makeText(context, "This greeting could not be played", Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Icon(
                            if (playingThis) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playingThis) "Pause" else "Play",
                            tint = palette.accent
                        )
                    }
                    IconButton(onClick = { renaming = g }) {
                        Icon(Icons.Filled.Edit, contentDescription = "Rename", tint = palette.textSecondary)
                    }
                    IconButton(onClick = {
                        if (playingThis) VoicemailPlayer.stop()
                        repo.deleteGreeting(g.id)
                        if (config.greetingId == g.id) settings.update { it.copy(greetingId = "") }
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = palette.danger)
                    }
                }
            }

            if (recording) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(palette.danger)
                            .bounceClick { recordStop.set(true) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = "Stop recording", tint = Color.White, modifier = Modifier.size(26.dp))
                    }
                    Text(
                        "Recording...  " + VoicemailNotifications.formatLength(recSeconds * 1000L) + " / 0:30",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.danger
                    )
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Mic, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    PillButton("Record my voice", palette, filled = true) { withMic { startRecording() } }
                    PillButton("Add audio file", palette) { importLauncher.launch(arrayOf("audio/*")) }
                }
                Text(
                    "Record up to 30 seconds, or add any short audio file (mp3, m4a, wav, ogg) - for example a custom voice. " +
                        "You can keep as many as you like and switch between them.",
                    fontSize = 12.5.sp,
                    color = palette.textSecondary
                )
            }
        }
    }

    val toRename = renaming
    if (toRename != null) {
        RenameGreetingDialog(
            palette = palette,
            initial = toRename.name,
            onSave = { name ->
                repo.renameGreeting(toRename.id, name)
                renaming = null
            },
            onDismiss = { renaming = null }
        )
    }

    if (showVoices) {
        VoicePickerDialog(
            palette = palette,
            currentVoiceName = config.voiceName,
            onPreview = { choice ->
                togglePreview(
                    config.copy(
                        voiceName = choice.name,
                        greetingText = "Hello. I am not available right now. Please leave your message after the beep."
                    )
                )
            },
            onPick = { choice ->
                settings.update { it.copy(voiceName = choice?.name.orEmpty(), voicePreset = "", voiceGender = choice?.gender ?: it.voiceGender) }
            },
            onDismiss = {
                previewStop.set(true)
                showVoices = false
            }
        )
    }
}

@Composable
private fun RenameGreetingDialog(palette: DialerPalette, initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.solidBackground,
        titleContentColor = palette.textPrimary,
        textContentColor = palette.textSecondary,
        title = { Text("Rename greeting") },
        text = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.searchBackground)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it.take(60) },
                    singleLine = true,
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 15.sp),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Text(
                "Save",
                fontWeight = FontWeight.Bold,
                color = palette.accent,
                modifier = Modifier.bounceClick { onSave(text) }.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        },
        dismissButton = {
            Text(
                "Cancel",
                fontWeight = FontWeight.Bold,
                color = palette.textSecondary,
                modifier = Modifier.bounceClick(onClick = onDismiss).padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    )
}

@Composable
private fun VoicePickerDialog(
    palette: DialerPalette,
    currentVoiceName: String,
    onPreview: (VoiceChoice) -> Unit,
    onPick: (VoiceChoice?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var voices by remember { mutableStateOf<List<VoiceChoice>?>(null) }
    LaunchedEffect(Unit) {
        voices = withContext(Dispatchers.IO) { VoicemailAudio.listEnglishVoices(context) }
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(palette.solidBackground)
                .padding(16.dp)
        ) {
            Text("English voices on this phone", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                "Tap a voice to use it. Tap the play button to hear it first.",
                fontSize = 12.5.sp,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(10.dp))
            val list = voices
            when {
                list == null -> Text("Loading voices...", fontSize = 14.sp, color = palette.textSecondary, modifier = Modifier.padding(vertical = 16.dp))
                list.isEmpty() -> Text(
                    "No English voice was found. Install Google Speech Services (text-to-speech) from the Play Store, or record your own greeting.",
                    fontSize = 14.sp,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    item {
                        OptionRow(
                            "Automatic", "Use the Woman / Man buttons",
                            currentVoiceName.isBlank(), palette
                        ) { onPick(null) }
                        Spacer(Modifier.height(6.dp))
                    }
                    items(list) { choice ->
                        val selected = choice.name == currentVoiceName
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) palette.accentSoft else palette.searchBackground)
                                .padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                choice.label,
                                fontSize = 14.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = palette.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .bounceClick { onPick(choice) }
                                    .padding(vertical = 10.dp)
                            )
                            IconButton(onClick = { onPreview(choice) }) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Hear this voice", tint = palette.accent)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                PillButton("Done", palette, filled = true, onClick = onDismiss)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Carrier voicemail (the phone company's own)
// ---------------------------------------------------------------------------------------------------------------------

/**
 * The phone company's voicemail: pick the SIM, see the number it will call, type your own if your carrier has not set
 * one (or set a wrong one), and call.
 */
@Composable
private fun CarrierTab(palette: DialerPalette, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val sims = remember(tick) { VoicemailHelper.sims(context) }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        sims.forEach { sim ->
            SimVoicemailCard(sim, palette) { tick++ }
        }

        Column(
            Modifier.fillMaxWidth().liquidGlass(palette, RoundedCornerShape(22.dp)).padding(16.dp)
        ) {
            Text("Not working?", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Spacer(Modifier.height(6.dp))
            listOf(
                "Voicemail has to be switched on with your carrier first. Ask them, or look in their app.",
                "If the number above is empty or wrong, type the voicemail number your carrier gave you and tap Save.",
                "Some carriers only play voicemail when your phone cannot be reached or you decline a call."
            ).forEach { line ->
                Text("\u2022  $line", fontSize = 13.sp, color = palette.textSecondary, modifier = Modifier.padding(vertical = 2.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Open phone voicemail settings",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = palette.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(palette.accentSoft)
                    .bounceClick {
                        try {
                            context.startActivity(Intent(TelephonyManager.ACTION_CONFIGURE_VOICEMAIL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Exception) {
                            Toast.makeText(context, "This phone has no voicemail settings screen", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SimVoicemailCard(sim: VoicemailSim, palette: DialerPalette, onChanged: () -> Unit) {
    val context = LocalContext.current
    var typed by remember(sim.key, sim.custom) { mutableStateOf(sim.custom.orEmpty()) }
    Column(Modifier.fillMaxWidth().liquidGlass(palette, RoundedCornerShape(22.dp)).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(palette.accentSoft),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.SimCard, contentDescription = null, tint = palette.accent, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(sim.label, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text(
                    when {
                        sim.custom != null -> "Using the number you entered"
                        sim.detected != null -> "Number from your carrier"
                        else -> "Your carrier has not set a voicemail number"
                    },
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(sim.effective ?: "\u2014", fontSize = 24.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary, letterSpacing = 1.sp)
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(palette.searchBackground)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f)) {
                if (typed.isEmpty()) Text("Use a different number", fontSize = 15.sp, color = palette.textSecondary)
                BasicTextField(
                    value = typed,
                    onValueChange = { typed = it.filter { c -> c.isDigit() || c == '+' || c == '*' || c == '#' }.take(20) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 15.sp),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (typed != sim.custom.orEmpty()) {
                Text(
                    "Save",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.accent,
                    modifier = Modifier
                        .bounceClick {
                            VoicemailHelper.saveCustom(context, sim, typed)
                            onChanged()
                        }
                        .padding(start = 12.dp)
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(50))
                .background(palette.callGreen)
                .bounceClick {
                    if (!VoicemailHelper.call(context, sim)) {
                        Toast.makeText(
                            context,
                            "No voicemail number yet. Type the number your carrier gave you, then tap Save.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Voicemail, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text("Call voicemail", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}
