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

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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

/**
 * What the call screen shows while the answering machine has the call: who is calling, what the machine is doing right
 * now (greeting / recording, with a live level bar and the time), and two buttons - "Pick up" (the machine stops and
 * the person talks to the caller) and "End".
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
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(28.dp))

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(palette.accentSoft)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Voicemail, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("Answering machine has this call", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.accent)
            }

            Spacer(Modifier.height(36.dp))
            Avatar(name = shownName, photoUri = callerPhotoUri, size = 112.dp)
            Spacer(Modifier.height(18.dp))
            Text(
                text = shownName,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (callerNumber.isNotBlank() && callerNumber != shownName && callerNumber != "Unknown") {
                Spacer(Modifier.height(4.dp))
                Text(callerNumber, fontSize = 15.sp, color = palette.textSecondary, maxLines = 1)
            }

            Spacer(Modifier.height(34.dp))
            Text(
                text = when (state.phase) {
                    VoicemailEngine.Phase.RECORDING -> "Recording the caller's message"
                    VoicemailEngine.Phase.GREETING -> "Playing your greeting"
                    else -> "Picking up the call"
                },
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(8.dp))
            val timeText = if (state.phase == VoicemailEngine.Phase.RECORDING) {
                VoicemailNotifications.formatLength(state.recordedMs) + " / " + VoicemailNotifications.formatLength(state.maxMs)
            } else {
                "Please wait"
            }
            Text(timeText, fontSize = 15.sp, color = palette.textSecondary)

            Spacer(Modifier.height(18.dp))
            LevelBar(
                level = if (state.phase == VoicemailEngine.Phase.RECORDING) state.level else 0,
                trackColor = palette.textSecondary.copy(alpha = 0.18f),
                fillColor = palette.accent
            )

            Spacer(Modifier.weight(1f))

            Text(
                text = if (state.mode == VoicemailEngine.AudioMode.REAL) {
                    "The caller hears your greeting. You hear nothing. Tap Pick up to talk to the caller yourself."
                } else {
                    "Basic loudspeaker mode. Tap Pick up to talk to the caller yourself."
                },
                fontSize = 13.sp,
                color = palette.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CallRoundButton(label = "End", color = palette.danger, icon = Icons.Filled.CallEnd, onClick = onEnd)
                CallRoundButton(label = "Pick up", color = palette.callGreen, icon = Icons.Filled.Call, onClick = onPickUp)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun LevelBar(level: Int, trackColor: Color, fillColor: Color) {
    val fraction = (level / 12_000f).coerceIn(0.02f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth(0.7f)
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(trackColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .clip(RoundedCornerShape(4.dp))
                .background(fillColor)
        )
    }
}

@Composable
private fun CallRoundButton(
    label: String,
    color: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(color)
                .bounceClick(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}
