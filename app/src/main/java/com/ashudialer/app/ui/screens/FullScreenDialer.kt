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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ashudialer.app.data.Contact
import com.ashudialer.app.data.VoicemailRepository
import com.ashudialer.app.ui.theme.LocalDialerPalette

/**
 * The dialer as a FULL page. It opens when the green round Dialer button (above the bottom bar) is pressed and replaces
 * the old small floating dialer card. The arrow at the top-left (or Back) closes it; the tape icon at the top-right opens
 * the Voicemail screen (a dot shows when there are messages you have not listened to yet).
 *
 * The keypad itself is the same [DialerScreen] used by the Dialer tab, so typing, suggestions, paste, long-press 0 for
 * "+" and long-press 1 for carrier voicemail all behave exactly the same.
 */
@Composable
fun FullScreenDialer(
    contacts: List<Contact>,
    onClose: () -> Unit,
    onCall: (String) -> Unit,
    onMessage: (String) -> Unit,
    onAddContact: (String) -> Unit,
    onAvatarClick: (Contact) -> Unit,
    onOpenVoicemailInbox: () -> Unit,
    vibrateOnButtonPress: Boolean,
    lastCalledNumber: String?,
    onVoicemail: () -> Unit,
    layoutStyle: String,
    wideSuggestions: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LocalDialerPalette.current
    val context = LocalContext.current
    val unread by VoicemailRepository.get(context).unreadCount.collectAsState()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.opaqueBackground)
            // this page covers everything: no touch may reach the screen underneath
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 6.dp, top = 0.dp, bottom = 0.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Close dialer",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Text(
                    text = "Dialer",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    IconButton(onClick = onOpenVoicemailInbox, modifier = Modifier.size(44.dp)) {
                        Icon(
                            Icons.Filled.Voicemail,
                            contentDescription = "Voicemail",
                            tint = palette.textPrimary
                        )
                    }
                    if (unread > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 10.dp, end = 10.dp)
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(palette.danger)
                        )
                    }
                }
            }

            DialerScreen(
                contacts = contacts,
                onCall = onCall,
                onMessage = onMessage,
                onAddContact = onAddContact,
                onAvatarClick = onAvatarClick,
                vibrateOnButtonPress = vibrateOnButtonPress,
                lastCalledNumber = lastCalledNumber,
                onVoicemail = onVoicemail,
                layoutStyle = layoutStyle,
                wideSuggestions = wideSuggestions,
                numberOnTop = true,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    }
}
