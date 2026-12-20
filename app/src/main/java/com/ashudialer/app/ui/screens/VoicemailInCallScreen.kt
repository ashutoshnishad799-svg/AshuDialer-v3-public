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

import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ashudialer.app.telecom.VoicemailEngine
import com.ashudialer.app.telecom.VoicemailNotifications
import com.ashudialer.app.ui.components.Avatar
import com.ashudialer.app.ui.components.bounceClick
import com.ashudialer.app.ui.theme.LocalDialerPalette
import kotlinx.coroutines.delay

/**
 * What the call screen shows while the answering machine has the call:
 *  - a "Voicemail recording..." chip at the very top (with a blinking red dot while the caller's message is being taken),
 *  - who is calling, with a soft pulse around the photo,
 *  - a steady count-up timer, a live sound wave and a thin progress line that only ever moves forward,
 *  - one line that says whether the phone stays silent,
 *  - two different buttons: a green "Accept call" (the machine stops and the person talks to the caller) and a red outlined
 *    "Decline" (hang up; whatever was recorded is kept).
 *
 * It is drawn over the normal call screen and swallows all touches, so nothing underneath can be pressed by accident.
 */
@Composable
fun VoicemailInCallScreen(
    callerName: String,
    callerNumber: String,
    callerPhotoUri: String?,
    state: VoicemailEngine.UiState,
    onPickUp: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalDialerPalette.current
    val shownName = callerName.ifBlank { callerNumber.ifBlank { "Unknown caller" } }
    val recording = state.phase == VoicemailEngine.Phase.RECORDING

    // The time comes from our own clock (not from the sound-level updates), so it moves smoothly and never goes back.
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(100L)
        }
    }
    val elapsedMs = if (recording && state.recordingStartedAt > 0L) (now - state.recordingStartedAt).coerceAtLeast(0L) else 0L
    val progress by animateFloatAsState(
        targetValue = if (state.maxMs > 0L) (elapsedMs.toFloat() / state.maxMs).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(durationMillis = 180, easing = LinearEasing),
        label = "vm-progress"
    )

    // A short history of the sound level, drawn as a moving wave.
    val latest by rememberUpdatedState(if (recording) state.level else 0)
    val wave = remember { mutableStateListOf<Float>() }
    LaunchedEffect(Unit) {
        while (true) {
            wave.add((latest / 12_000f).coerceIn(0f, 1f))
            while (wave.size > WAVE_BARS) wave.removeAt(0)
            delay(90L)
        }
    }

    val pulse = rememberInfiniteTransition(label = "vm-pulse")
    val ring by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing), RepeatMode.Restart),
        label = "vm-ring"
    )
    val blink by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650, easing = LinearEasing), RepeatMode.Reverse),
        label = "vm-blink"
    )
    val breathe by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.035f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "vm-breathe"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.opaqueBackground)
            // nothing below this screen may receive a touch
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // --- the chip at the top: what is happening right now ---
            val chipColor = if (recording) palette.danger else palette.accent
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(chipColor.copy(alpha = 0.14f))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(chipColor.copy(alpha = if (recording) blink else 1f))
                )
                Spacer(Modifier.size(9.dp))
                Text(
                    text = when (state.phase) {
                        VoicemailEngine.Phase.RECORDING -> "Voicemail recording..."
                        VoicemailEngine.Phase.GREETING -> "Playing your greeting"
                        else -> "Picking up the call"
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = chipColor
                )
            }

            Spacer(Modifier.weight(0.6f))

            // --- who is calling, with a soft pulse ---
            val ringColor = chipColor
            Box(modifier = Modifier.size(176.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    for (k in 0..1) {
                        val p = (ring + k * 0.5f) % 1f
                        drawCircle(
                            color = ringColor.copy(alpha = (1f - p) * 0.32f),
                            radius = 52.dp.toPx() + p * 34.dp.toPx(),
                            center = center,
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                }
                Avatar(name = shownName, photoUri = callerPhotoUri, size = 104.dp)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = shownName,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (callerNumber.isNotBlank() && callerNumber != shownName && callerNumber != "Unknown") {
                Spacer(Modifier.height(3.dp))
                Text(callerNumber, fontSize = 15.sp, color = palette.textSecondary, maxLines = 1)
            }

            Spacer(Modifier.weight(0.5f))

            // --- the timer, the wave and the progress line ---
            Text(
                text = if (recording) VoicemailNotifications.formatLength(elapsedMs) else "--:--",
                fontSize = 46.sp,
                fontWeight = FontWeight.Light,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (recording) "Caller is leaving a message" else "Please wait",
                fontSize = 13.sp,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(14.dp))
            Canvas(Modifier.fillMaxWidth().height(54.dp)) {
                val barSlot = size.width / WAVE_BARS
                val minBar = 5.dp.toPx()
                val bars = wave.toList()
                val firstIndex = WAVE_BARS - bars.size
                bars.forEachIndexed { i, v ->
                    val h = (minBar + v * (size.height - minBar)).coerceAtMost(size.height)
                    drawRoundRect(
                        color = chipColor.copy(alpha = 0.35f + 0.65f * v),
                        topLeft = Offset((firstIndex + i) * barSlot + barSlot * 0.2f, (size.height - h) / 2f),
                        size = Size(barSlot * 0.6f, h),
                        cornerRadius = CornerRadius(barSlot * 0.3f)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.textSecondary.copy(alpha = 0.16f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(chipColor)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Saves up to " + VoicemailNotifications.formatLength(state.maxMs),
                fontSize = 12.sp,
                color = palette.textSecondary.copy(alpha = 0.8f)
            )

            Spacer(Modifier.weight(0.5f))

            // --- is the phone silent? ---
            Text(
                text = when {
                    state.mode == VoicemailEngine.AudioMode.REAL ->
                        "Silent: the caller hears your greeting and your phone plays nothing."
                    state.capture == VoicemailEngine.Capture.MODULE ->
                        "Silent: the caller's voice is recorded straight from the call. Your phone plays nothing."
                    state.capture == VoicemailEngine.Capture.SHIZUKU ->
                        "Silent through Shizuku: the caller's voice is recorded straight from the call. Your phone plays nothing."
                    else ->
                        "Loudspeaker mode: you can hear the caller. Set up Shizuku (no root needed) in Call recording setup to keep it silent."
                },
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = palette.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))

            // --- two clearly different buttons ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Decline: an outlined red pill (calm: it only ends the call)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(60.dp)
                        .clip(RoundedCornerShape(30.dp))
                        .background(palette.danger.copy(alpha = 0.10f))
                        .border(1.5.dp, palette.danger, RoundedCornerShape(30.dp))
                        .bounceClick(onClick = onEnd),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.CallEnd, contentDescription = null, tint = palette.danger, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Decline", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.danger)
                }
                // Accept: a bigger, solid green pill that gently breathes (it is the one that matters)
                Row(
                    modifier = Modifier
                        .weight(1.3f)
                        .height(60.dp)
                        .graphicsLayer {
                            scaleX = breathe
                            scaleY = breathe
                        }
                        .clip(RoundedCornerShape(30.dp))
                        .background(palette.callGreen)
                        .bounceClick(onClick = onPickUp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Call, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Accept call", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

private const val WAVE_BARS = 28
