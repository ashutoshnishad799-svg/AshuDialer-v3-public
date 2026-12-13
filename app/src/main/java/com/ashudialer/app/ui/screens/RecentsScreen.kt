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
@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.ashudialer.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ashudialer.app.data.RecentCall
import com.ashudialer.app.data.Contact
import com.ashudialer.app.data.db.CallDirection
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.platform.LocalContext
import com.ashudialer.app.data.VoicemailMessage
import com.ashudialer.app.data.VoicemailRepository
import com.ashudialer.app.telecom.VoicemailNotifications
import com.ashudialer.app.telecom.VoicemailPlayer
import com.ashudialer.app.util.phoneNumbersMatch
import com.ashudialer.app.ui.components.Avatar
import com.ashudialer.app.ui.components.BothWayIcon
import com.ashudialer.app.ui.components.DirectionIcon
import com.ashudialer.app.ui.components.ReconnectSuggestionCard
import com.ashudialer.app.ui.components.ThemePickerButton
import com.ashudialer.app.ui.theme.LocalDialerPalette
import java.text.SimpleDateFormat
import java.util.*
import com.ashudialer.app.ui.components.glassCircle
import com.ashudialer.app.ui.components.highlightMatch
import com.ashudialer.app.ui.components.liquidGlass
import com.ashudialer.app.ui.components.SearchNoResults
import com.ashudialer.app.ui.components.SearchOverlay
import com.ashudialer.app.ui.components.SearchPill
import com.ashudialer.app.ui.components.SearchResultRow
import com.ashudialer.app.ui.components.SearchSectionTitle
import com.ashudialer.app.ui.components.rememberSearchHistory
import com.ashudialer.app.ui.components.rememberVoiceSearch
import com.ashudialer.app.ui.components.searchBestNumber
import com.ashudialer.app.ui.components.searchDirectionLabel
import com.ashudialer.app.ui.components.searchMatchRank
import com.ashudialer.app.ui.components.searchTimeLabel

private val recentFilters = listOf("All", "Missed", "Incoming", "Outgoing", "Today", "Contacts", "Identified", "Spam")

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun RecentsScreen(
    recents: List<RecentCall>,
    currentThemeId: String,
    onOpenThemePicker: () -> Unit,
    onCall: (RecentCall) -> Unit,
    onMessage: (RecentCall) -> Unit = {},
    onWhatsApp: (RecentCall) -> Unit = {},
    onViewOrAddContact: (RecentCall) -> Unit = {},
    searchContacts: List<Contact> = emptyList(),
    onOpenSearchContact: (Contact) -> Unit = {},
    onCallSearchContact: (Contact) -> Unit = {},
    onBlock: (RecentCall) -> Unit = {},
    onUnblock: (RecentCall) -> Unit = {},
    onDeleteHistoryFor: (RecentCall) -> Unit = {},
    onClearAllHistory: () -> Unit = {},
    onDeleteRecents: (List<RecentCall>) -> Unit = {},
    // Restores the "remind me to call this number back" action that used to
    // live in this same per-call action sheet before an earlier edit
    // accidentally deleted it (see the comment on SheetActionRow below).
    // triggerAtMillis is an absolute epoch time chosen from the in-sheet
    // time picker, not a duration - the underlying repository/scheduler
    // already expect an absolute RTC_WAKEUP time (see
    // CallbackReminderScheduler), so resolving "in 2 hours" vs "at 6pm"
    // into a concrete instant happens here, once, rather than being
    // recomputed differently at each call site.
    onSetCallbackReminder: (RecentCall, Long) -> Unit = { _, _ -> },
    isCallbackReminderSet: (String) -> Boolean = { false },
    isBlocked: (String) -> Boolean = { false },
    isSavedContact: (String) -> Boolean = { false },
    isReportedSpam: (String) -> Boolean = { false },
    onShareContact: (RecentCall) -> Unit = {},
    onReportSpam: (RecentCall) -> Unit = {},
    onUnreportSpam: (RecentCall) -> Unit = {},
    showContactThumbnails: Boolean = true,
    showPhoneNumbers: Boolean = false,
    useRelativeDate: Boolean = true,
    // When true, every call to the same number on the same calendar day is folded into
    // one row (see groupByNumberPerDay). Default false = the original behaviour.
    groupByDay: Boolean = false,
    // Reconnect suggestion (see ReconnectRepository/ReconnectSuggestionCard):
    // nullable because most opens of this screen won't have a suggestion at
    // all (no qualifying contact, or the day's suggestion was already
    // dismissed/called) - null means "don't show the card", not "still
    // loading", since the caller computes this once up front rather than
    // this screen owning that async work itself.
    reconnectSuggestion: com.ashudialer.app.data.ReconnectSuggestion? = null,
    onCallReconnectSuggestion: (com.ashudialer.app.data.ReconnectSuggestion) -> Unit = {},
    onDismissReconnectSuggestion: (com.ashudialer.app.data.ReconnectSuggestion) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = LocalDialerPalette.current
    // Answering machine: a missed call the machine took a message for gets a small "Voicemail" play chip.
    val voicemailContext = LocalContext.current
    val voicemailRepo = remember { VoicemailRepository.get(voicemailContext) }
    val voicemailMessages by voicemailRepo.messages.collectAsState()
    val voicemailPlay by VoicemailPlayer.state.collectAsState()
    DisposableEffect(Unit) {
        onDispose { VoicemailPlayer.stop() }
    }
    var filter by remember { mutableStateOf("All") }
    var searchQuery by remember { mutableStateOf("") }
    // v2.3: tapping the search bar opens the full search screen (SearchOverlay). It keeps its own text, so the
    // list behind it is not re-filtered on every key. The mic on the bar opens voice search and then the screen.
    var searchOpen by remember { mutableStateOf(false) }
    var searchSeed by remember { mutableStateOf("") }
    val searchHistory = rememberSearchHistory("recents")
    val startVoiceSearch = rememberVoiceSearch("Say a name or number") { spoken ->
        searchSeed = spoken
        searchOpen = true
    }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var actionTarget by remember { mutableStateOf<RecentCall?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var confirmDeleteTarget by remember { mutableStateOf<RecentCall?>(null) }
    var reminderPickerTarget by remember { mutableStateOf<RecentCall?>(null) }
    var selectedCallIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var confirmDeleteSelected by remember { mutableStateOf(false) }
    val selectionMode = selectedCallIds.isNotEmpty()

    val filteredByTab = remember(recents, filter) {
        when (filter) {
            "Missed" -> recents.filter { it.direction == CallDirection.MISSED }
            "Incoming" -> recents.filter { it.direction == CallDirection.INCOMING }
            "Outgoing" -> recents.filter { it.direction == CallDirection.OUTGOING }
            "Today" -> {
                val start = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                recents.filter { it.timestampMillis >= start }
            }
            "Spam" -> recents.filter { it.isSpam }

            "Contacts" -> recents.filter { isSavedContact(it.phoneNumber) }


            "Identified" -> recents.filter {
                !it.isSpam && !isSavedContact(it.phoneNumber) &&
                    it.phoneNumber.isNotBlank() && it.displayName != it.phoneNumber
            }
            else -> recents
        }
    }

    val query = searchQuery.trim()
    // v4: distinctBy(id) guards the LazyColumn keys below against any repeated row.
    // Digits typed with spaces/dashes ("98765 43", "98765-43") also match now.
    val queryDigits = remember(query) { query.filter { it.isDigit() } }
    val filtered = remember(filteredByTab, query) {
        if (query.isEmpty()) filteredByTab
        else filteredByTab.filter {
            it.displayName.contains(query, ignoreCase = true) ||
                it.phoneNumber.contains(query, ignoreCase = true) ||
                (queryDigits.length >= 2 && it.phoneNumber.filter { ch -> ch.isDigit() }.contains(queryDigits))
        }.distinctBy { it.id }
    }
    // Search is useful even when there is no matching recent call: surface a
    // saved contact directly so a person can still call/open the contact
    // instead of getting a dead-end "No matches" state.
    // v4 CRASH FIX: searchContacts holds ONE ROW PER PHONE NUMBER, so a person with two numbers (or the
    // same number saved as "98765 43210" and "+91 98765 43210") appeared twice with the SAME contactId.
    // That id was used as the LazyColumn key below -> "Key was already used" -> the app crashed for
    // exactly those number combinations. Now: one row per person, and the key is unique by construction.
    val contactMatches = remember(searchContacts, query) {
        if (query.length < 2) emptyList()
        else searchContacts.filter {
            it.displayName.contains(query, ignoreCase = true) ||
                it.phoneNumber.contains(query, ignoreCase = true) ||
                (queryDigits.length >= 2 && it.phoneNumber.filter { ch -> ch.isDigit() }.contains(queryDigits))
        }.distinctBy { it.contactId }.take(5)
    }

    // Optional: one row per number per calendar day. Applied AFTER the tab/search filters so the
    // result is always consistent with what the person is looking at (e.g. the Missed tab only
    // folds missed calls together).
    val displayed = remember(filtered, groupByDay) {
        if (groupByDay) groupByNumberPerDay(filtered) else filtered
    }
    val grouped = remember(displayed) { displayed.groupBy { dateBucket(it.timestampMillis) } }

    Box(modifier = modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { selectedCallIds = emptySet() },
                        modifier = Modifier.size(28.dp).glassCircle(palette)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel selection", tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text("${selectedCallIds.size} selected", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                }
                IconButton(
                    onClick = { confirmDeleteSelected = true },
                    modifier = Modifier.size(28.dp).clip(CircleShape).background(palette.danger.copy(alpha = 0.15f))
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete selected", tint = palette.danger, modifier = Modifier.size(18.dp))
                }
            } else {
                Text(
                    text = "Recents",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = palette.textPrimary
                )
                ThemePickerButton(onClick = onOpenThemePicker, currentThemeId = currentThemeId)
            }
        }

        // Sits between the title and the search bar - visible without
        // scrolling, but not competing with either. Hidden during selection
        // mode (a focused delete workflow; a suggestion here would just be
        // noise) and, per ReconnectSuggestionCard's own doc comment, shows at
        // most one suggestion so this never reads as the app nagging.
        if (!selectionMode && reconnectSuggestion != null) {
            Spacer(Modifier.height(10.dp))
            ReconnectSuggestionCard(
                suggestion = reconnectSuggestion,
                palette = palette,
                onCall = { onCallReconnectSuggestion(reconnectSuggestion) },
                onDismiss = { onDismissReconnectSuggestion(reconnectSuggestion) },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        Spacer(Modifier.height(6.dp))

        // v2.3: the bar is now a button - typing happens on the search screen it opens (see SearchOverlay).
        SearchPill(
            hint = "Search Recents",
            onOpen = {
                searchSeed = ""
                searchOpen = true
            },
            onMic = startVoiceSearch,
            modifier = Modifier.padding(horizontal = 16.dp),
            trailing = {
                Box {
                    IconButton(onClick = { showOverflowMenu = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More options", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = showOverflowMenu, onDismissRequest = { showOverflowMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Clear call log") },
                            leadingIcon = { Icon(Icons.Filled.DeleteSweep, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                confirmClearAll = true
                            }
                        )
                    }
                }
            }
        )

        Spacer(Modifier.height(12.dp))

        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(recentFilters) { tab ->
                val isSelected = filter == tab
                Surface(
                    onClick = { filter = tab },
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) palette.cardBackground else Color.Transparent,
                    contentColor = if (isSelected) palette.accent else palette.textPrimary
                ) {
                    Text(
                        text = tab,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        if (filtered.isEmpty()) {
            if (query.isNotEmpty() && contactMatches.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp)
                ) {
                    item {
                        Text(
                            "Contacts",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                        )
                    }
                    items(contactMatches, key = { "contact_" + it.contactId }) { contact ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.cardBackground.copy(alpha = 0.72f))
                                .clickable { onOpenSearchContact(contact) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Avatar(name = contact.displayName, photoUri = contact.photoUri, size = 42.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(highlightMatch(contact.displayName, query, palette.accent), fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1)
                                Text(highlightMatch(contact.phoneNumber, query, palette.accent), fontSize = 12.sp, color = palette.textSecondary, maxLines = 1)
                                Text("No recent call found", fontSize = 10.sp, color = palette.textSecondary)
                            }
                            IconButton(onClick = { onCallSearchContact(contact) }) {
                                Icon(Icons.Filled.Phone, contentDescription = "Call ${contact.displayName}", tint = palette.callGreen)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (query.isNotEmpty()) "No recent call found for \"$query\"" else "No calls yet",
                        color = palette.textSecondary,
                        fontSize = 15.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp)
            ) {


                grouped.forEach { (bucket, callsInBucket) ->
                    item(key = "header_$bucket") {
                        Text(
                            text = bucket,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                        )
                    }

                    callsInBucket.forEachIndexed { index, call ->
                        val isFirst = index == 0
                        val isLast = index == callsInBucket.lastIndex
                        val corner = 20.dp
                        val shape = RoundedCornerShape(
                            topStart = if (isFirst) corner else 0.dp,
                            topEnd = if (isFirst) corner else 0.dp,
                            bottomStart = if (isLast) corner else 0.dp,
                            bottomEnd = if (isLast) corner else 0.dp
                        )

                        item(key = "call_${call.id}") {
                            // v4: swipe right = call, swipe left = message (Personalize > Motion & touch)
                            SwipeableCallRow(
                                enabled = !selectionMode,
                                shape = shape,
                                onCall = { onCall(call) },
                                onMessage = { onMessage(call) }
                            ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .liquidGlass(palette, shape)
                            ) {
                                val rowVoicemail: VoicemailMessage? = if (call.direction == CallDirection.MISSED) {
                                    voicemailMessages.firstOrNull {
                                        kotlin.math.abs(it.callTimeMillis - call.timestampMillis) <= 6 * 60 * 1000L &&
                                            phoneNumbersMatch(it.number, call.phoneNumber)
                                    }
                                } else null
                                RecentRow(
                                    call = call,
                                    voicemail = rowVoicemail,
                                    voicemailPlaying = rowVoicemail != null && voicemailPlay.playingKey == "msg-${rowVoicemail.id}",
                                    onToggleVoicemail = {
                                        val vm = rowVoicemail
                                        if (vm != null) {
                                            val key = "msg-${vm.id}"
                                            if (voicemailPlay.playingKey == key) {
                                                VoicemailPlayer.stop()
                                            } else if (VoicemailPlayer.play(key, voicemailRepo.fileFor(vm))) {
                                                voicemailRepo.markHeard(vm.id)
                                            }
                                        }
                                    },
                                    onCall = { onCall(call) },
                                    onOpenActions = { actionTarget = call },
                                    onAvatarClick = { onViewOrAddContact(call) },
                                    selectionMode = selectionMode,
                                    isSelected = call.id in selectedCallIds,
                                    onToggleSelect = {
                                        val groupIds = call.groupedIds.toSet()
                                        selectedCallIds = if (call.id in selectedCallIds) {
                                            selectedCallIds - groupIds
                                        } else {
                                            selectedCallIds + groupIds
                                        }
                                    },
                                    onLongPress = {
                                        selectedCallIds = selectedCallIds + call.groupedIds
                                    },
                                    showContactThumbnails = showContactThumbnails,
                                    showPhoneNumbers = showPhoneNumbers,
                                    useRelativeDate = useRelativeDate,
                                    highlightQuery = query
                                )
                                if (!isLast) {
                                    HorizontalDivider(
                                        color = palette.cardBorder,
                                        thickness = 1.dp,
                                        modifier = Modifier.padding(start = 70.dp)
                                    )
                                }
                            }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    // The search screen sits on top of the whole page and grows down from the search bar.
    SearchOverlay(
        visible = searchOpen,
        hint = "Search Recents",
        seedQuery = searchSeed,
        history = searchHistory,
        onClose = { searchOpen = false },
        modifier = Modifier.fillMaxSize()
    ) { q, picked ->
        RecentsSearchResults(
            query = q,
            recents = recents,
            contacts = searchContacts,
            onOpenContact = { contact ->
                picked(contact.displayName)
                onOpenSearchContact(contact)
            },
            onOpenUnsaved = { call ->
                picked(q)
                onViewOrAddContact(call)
            },
            onCallContact = { contact ->
                picked(contact.displayName)
                onCallSearchContact(contact)
            },
            onCallRecent = { call ->
                picked(q)
                onCall(call)
            }
        )
    }
    }

    val sheetTarget = actionTarget
    if (sheetTarget != null) {
        ModalBottomSheet(onDismissRequest = { actionTarget = null }) {
            RecentActionSheetContent(
                call = sheetTarget,
                isBlocked = isBlocked(sheetTarget.phoneNumber),
                isSavedContact = isSavedContact(sheetTarget.phoneNumber),
                isReminderSet = isCallbackReminderSet(sheetTarget.phoneNumber),
                isReportedSpam = isReportedSpam(sheetTarget.phoneNumber),
                onCall = { onCall(sheetTarget); actionTarget = null },
                onMessage = { onMessage(sheetTarget); actionTarget = null },
                onWhatsApp = { onWhatsApp(sheetTarget); actionTarget = null },
                onViewOrAddContact = { onViewOrAddContact(sheetTarget); actionTarget = null },
                onSetReminder = {
                    actionTarget = null
                    reminderPickerTarget = sheetTarget
                },
                onBlock = { onBlock(sheetTarget); actionTarget = null },
                onUnblock = { onUnblock(sheetTarget); actionTarget = null },
                onShareContact = { onShareContact(sheetTarget); actionTarget = null },
                onReportSpam = { onReportSpam(sheetTarget); actionTarget = null },
                onUnreportSpam = { onUnreportSpam(sheetTarget); actionTarget = null },
                onDelete = {
                    actionTarget = null
                    confirmDeleteTarget = sheetTarget
                }
            )
        }
    }

    val reminderTarget = reminderPickerTarget
    if (reminderTarget != null) {
        CallbackReminderPickerDialog(
            callerName = reminderTarget.displayName,
            onDismiss = { reminderPickerTarget = null },
            onConfirm = { triggerAtMillis ->
                onSetCallbackReminder(reminderTarget, triggerAtMillis)
                reminderPickerTarget = null
            }
        )
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text("Clear call log?") },
            text = { Text("This removes every call from your history. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearAll = false
                    onClearAllHistory()
                }) { Text("Clear", color = palette.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) { Text("Cancel") }
            }
        )
    }

    if (confirmDeleteSelected) {
        AlertDialog(
            onDismissRequest = { confirmDeleteSelected = false },
            title = { Text("Delete ${selectedCallIds.size} call${if (selectedCallIds.size > 1) "s" else ""}?") },
            text = { Text("This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    val selectedEntries = recents.filter { it.groupedIds.any { id -> id in selectedCallIds } }
                    onDeleteRecents(selectedEntries)
                    selectedCallIds = emptySet()
                    confirmDeleteSelected = false
                }) { Text("Delete", color = palette.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteSelected = false }) { Text("Cancel") }
            }
        )
    }

    val deleteTarget = confirmDeleteTarget
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { confirmDeleteTarget = null },
            title = { Text("Delete these calls?") },
            text = { Text("This removes all calls with ${deleteTarget.displayName} from your history. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteTarget = null
                    onDeleteHistoryFor(deleteTarget)
                }) { Text("Delete", color = palette.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun RecentActionSheetContent(
    call: RecentCall,
    isBlocked: Boolean,
    isSavedContact: Boolean,
    isReminderSet: Boolean,
    isReportedSpam: Boolean = false,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    onWhatsApp: () -> Unit,
    onViewOrAddContact: () -> Unit,
    onSetReminder: () -> Unit,
    onBlock: () -> Unit,
    onUnblock: () -> Unit,
    onShareContact: () -> Unit = {},
    onReportSpam: () -> Unit = {},
    onUnreportSpam: () -> Unit = {},
    onDelete: () -> Unit
) {
    val palette = LocalDialerPalette.current
    val clipboard = LocalClipboardManager.current
    val canReachNumber = call.phoneNumber.isNotBlank()

    Column(modifier = Modifier.padding(bottom = 24.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Avatar(name = call.displayName, photoUri = call.photoUri, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(call.displayName, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                if (canReachNumber && call.phoneNumber != call.displayName) {
                    Text(call.phoneNumber, fontSize = 13.5.sp, color = palette.textSecondary)
                }
            }
        }
        HorizontalDivider(color = palette.cardBorder, thickness = 1.dp, modifier = Modifier.padding(vertical = 4.dp))

        if (!canReachNumber) {
            Text(
                text = "This call didn't come with a number, so there's nothing to call back, message, or block. You can still clear your whole call log from the ⋯ menu.",
                fontSize = 13.5.sp,
                color = palette.textSecondary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
            )
            return@Column
        }

        SheetActionRow(Icons.Filled.Call, "Call", palette) { onCall() }
        SheetActionRow(Icons.Filled.Message, "Message", palette) { onMessage() }
        // WhatsApp is only offered for numbers already saved as a contact - showing
        // it for any raw, unsaved recent number (e.g. an OTP/service number) implies
        // an integration we can't actually verify, since there's no reliable way to
        // check whether an arbitrary number has WhatsApp. Saved contacts remain the
        // person's own explicit signal that the number is someone worth messaging.
        if (isSavedContact) {
            SheetActionRow(Icons.Filled.Chat, "WhatsApp", palette) { onWhatsApp() }
        }
        SheetActionRow(
            icon = if (isSavedContact) Icons.Filled.Person else Icons.Filled.PersonAdd,
            label = if (isSavedContact) "View contact" else "Add to contacts",
            palette = palette
        ) { onViewOrAddContact() }
        SheetActionRow(Icons.Filled.ContentCopy, "Copy number", palette) {
            clipboard.setText(AnnotatedString(call.phoneNumber))
        }
        SheetActionRow(Icons.Filled.Share, "Share contact", palette) { onShareContact() }
        SheetActionRow(
            icon = Icons.Filled.Alarm,
            label = if (isReminderSet) "Change callback reminder" else "Remind me to call back",
            palette = palette
        ) { onSetReminder() }
        if (isBlocked) {
            SheetActionRow(Icons.Filled.Block, "Unblock this number", palette) { onUnblock() }
        } else {
            SheetActionRow(Icons.Filled.Block, "Block this number", palette, tint = palette.danger) { onBlock() }
        }
        if (isReportedSpam) {
            SheetActionRow(Icons.Filled.WarningAmber, "Reported as spam · tap to undo", palette) { onUnreportSpam() }
        } else {
            SheetActionRow(Icons.Filled.WarningAmber, "Report spam", palette, tint = palette.danger) { onReportSpam() }
        }
        SheetActionRow(Icons.Filled.Delete, "Delete from history", palette, tint = palette.danger) { onDelete() }
    }
}

/**
 * Recreated after an earlier edit accidentally deleted this definition
 * along with a nearby dead-code block it happened to sit next to - the
 * function itself was never meant to be removed, only the reminder/swipe
 * code around it. Signature and behavior match every call site above
 * exactly (icon + label + optional danger tint + trailing-lambda onClick).
 */
@Composable
private fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    palette: com.ashudialer.app.ui.theme.DialerPalette,
    tint: Color = palette.textPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, fontSize = 15.sp, color = tint)
    }
}


/**
 * The dialog the reminder trigger above opens. Recreated after being lost
 * from the packaged build (it was called but never shipped in the same
 * file) - a short list of plain-language quick options rather than a raw
 * date/time picker, so setting a callback reminder stays a single tap
 * instead of navigating a calendar/clock UI for what's almost always a
 * same-day reminder. Tapping any option both schedules and closes the
 * dialog in one step, matching the tap-once feel of SheetActionRow above.
 */
@Composable
private fun CallbackReminderPickerDialog(
    callerName: String,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    val palette = LocalDialerPalette.current
    val options = remember {
        listOf<Pair<String, () -> Long>>(
            "In 30 minutes" to { addMinutesFromNow(30) },
            "In 1 hour" to { addHoursFromNow(1) },
            "In 3 hours" to { addHoursFromNow(3) },
            "This evening" to { thisEveningMillis() },
            "Tomorrow morning" to { tomorrowMorningMillis() }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remind me to call $callerName back") },
        text = {
            Column {
                options.forEach { (label, computeMillis) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onConfirm(computeMillis()) }
                            .padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Alarm,
                            contentDescription = null,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(16.dp))
                        Text(label, fontSize = 15.sp, color = palette.textPrimary)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun addMinutesFromNow(minutes: Int): Long =
    Calendar.getInstance().apply { add(Calendar.MINUTE, minutes) }.timeInMillis

private fun addHoursFromNow(hours: Int): Long =
    Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, hours) }.timeInMillis

/**
 * 6 PM today, or 6 PM tomorrow if it's already past 6 PM - "this evening"
 * should never resolve to a moment that's already passed.
 */
private fun thisEveningMillis(): Long {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, 18)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    if (cal.timeInMillis <= System.currentTimeMillis()) {
        cal.add(Calendar.DAY_OF_YEAR, 1)
    }
    return cal.timeInMillis
}

private fun tomorrowMorningMillis(): Long {
    val cal = Calendar.getInstance()
    cal.add(Calendar.DAY_OF_YEAR, 1)
    cal.set(Calendar.HOUR_OF_DAY, 9)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

@androidx.compose.foundation.ExperimentalFoundationApi
@Composable
private fun RecentRow(
    call: RecentCall,
    voicemail: VoicemailMessage? = null,
    voicemailPlaying: Boolean = false,
    onToggleVoicemail: () -> Unit = {},
    onCall: () -> Unit,
    onOpenActions: () -> Unit,
    onAvatarClick: () -> Unit,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onLongPress: () -> Unit = {},
    showContactThumbnails: Boolean = true,
    showPhoneNumbers: Boolean = false,
    useRelativeDate: Boolean = true,
    // v5: what is typed in the search bar. The matching part of the name and number is coloured, and while searching the
    // number is always shown (even with "show numbers" off) so it is clear WHY a call matched.
    highlightQuery: String = ""
) {
    val palette = LocalDialerPalette.current
    val isMissed = call.direction == CallDirection.MISSED
    val canReachNumber = call.phoneNumber.isNotBlank()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = if (selectionMode) onToggleSelect else onOpenActions,
                onLongClick = onLongPress
            )
            // v2.0.1 Personalize > List spacing
            .padding(horizontal = 14.dp, vertical = com.ashudialer.app.ui.theme.LocalAshuStyle.current.rowPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            RadioButton(
                selected = isSelected,
                onClick = onToggleSelect,
                colors = RadioButtonDefaults.colors(selectedColor = palette.accent, unselectedColor = palette.textSecondary)
            )
            Spacer(Modifier.width(4.dp))
        }
        if (showContactThumbnails) {
            // The avatar has its own tap target, separate from the rest of
            // the row (which opens the actions bottom sheet - Call/Message/
            // Add to contacts/etc). This is deliberately not a nested
            // clickable on top of the row's own combinedClickable - Compose
            // resolves that correctly (the innermost clickable consumes the
            // tap first), but during selectionMode the avatar defers to
            // onToggleSelect instead of onAvatarClick, so tapping a photo
            // mid-bulk-select toggles that row's selection like everything
            // else in the row rather than unexpectedly opening a profile.
            Box(
                modifier = Modifier.clip(CircleShape).clickable(
                    onClick = if (selectionMode) onToggleSelect else onAvatarClick
                )
            ) {
                Avatar(name = call.displayName, photoUri = call.photoUri, size = 44.dp)
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val titleText = if (showPhoneNumbers && canReachNumber && call.phoneNumber != call.displayName)
                    "${call.displayName} · ${call.phoneNumber}" else call.displayName
                Text(
                    text = remember(titleText, highlightQuery, palette.accent) {
                        highlightMatch(titleText, highlightQuery, palette.accent)
                    },
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isMissed) palette.danger else palette.textPrimary,
                    maxLines = 1
                )
                if (call.callCount > 1) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "(${call.callCount})",
                        fontSize = 14.5.sp,
                        color = if (isMissed) palette.danger else palette.textSecondary
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (call.callCount > 1 && call.direction != CallDirection.MISSED) {
                    BothWayIcon()
                } else {
                    DirectionIcon(direction = call.direction)
                }
                Spacer(Modifier.width(5.dp))
                val whenText = if (useRelativeDate) formatRelativeShort(call.timestampMillis) else formatTime(call.timestampMillis)
                val searching = highlightQuery.isNotBlank() && canReachNumber && call.phoneNumber != call.displayName
                Text(
                    text = remember(searching, canReachNumber, call.phoneNumber, highlightQuery, whenText, palette.accent) {
                        buildAnnotatedString {
                            if (searching) {
                                append(highlightMatch(call.phoneNumber, highlightQuery, palette.accent))
                                append("  •  ")
                            } else if (canReachNumber) {
                                append("Mobile • ")
                            }
                            append(whenText)
                        }
                    },
                    fontSize = 13.5.sp,
                    color = if (isMissed) palette.danger.copy(alpha = 0.85f) else palette.textSecondary
                )
            }
            if (voicemail != null && !selectionMode) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(palette.accentSoft)
                        .clickable(onClick = onToggleVoicemail)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (voicemailPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (voicemailPlaying) "Pause voicemail" else "Play voicemail",
                        tint = palette.accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = (if (voicemailPlaying) "Playing voicemail" else "Voicemail") + " \u00B7 " +
                            VoicemailNotifications.formatLength(voicemail.durationMs),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent
                    )
                    if (!voicemail.heard) {
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.size(7.dp).clip(CircleShape).background(palette.accent))
                    }
                }
            }
        }
        if (!selectionMode) {
            IconButton(
                onClick = onCall,
                enabled = canReachNumber,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (canReachNumber) palette.accentSoft else palette.accentSoft.copy(alpha = 0.4f))
            ) {
                Icon(
                    Icons.Filled.Phone,
                    contentDescription = "Call",
                    tint = if (canReachNumber) palette.accent else palette.textSecondary,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}


/**
 * Folds calls to the same number on the same calendar day into ONE row.
 *
 * Input is newest-first (that is how the list is built) and the output keeps that order: a
 * folded row takes the position of the NEWEST call in its group, so it sorts exactly where the
 * latest call of that number/day would have been.
 *
 * The folded row shows the newest call's direction/time/duration, callCount is the sum of the
 * counts of everything folded in, and groupedIds is the union of every underlying database row -
 * so deleting the row (long-press > delete) removes all of them, not just the first.
 *
 * "Same number" uses the digits-only form so "+91 98765 43210" and "9876543210" are one person.
 * A blank number (private/unknown caller) is never folded: hiding several different unknown
 * callers behind one row would lose information.
 */
private fun groupByNumberPerDay(calls: List<RecentCall>): List<RecentCall> {
    if (calls.size < 2) return calls
    fun dayKey(millis: Long): Int {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = millis }
        return c.get(java.util.Calendar.YEAR) * 1000 + c.get(java.util.Calendar.DAY_OF_YEAR)
    }
    // A number is described by its last 10 digits (`tail`) plus, ONLY when it is written in
    // international form ("+CC ..."), its country prefix (`cc`, otherwise empty = unknown).
    //   "+91 98765 43210", "098765 43210", "9876543210"  -> same tail, so the same person
    //   "+91 98765 43210" vs "+44 98765 43210"           -> same tail but BOTH have a prefix and
    //                                                       the prefixes differ -> different people
    // Two numbers are "the same" when the tails match and the prefixes do not contradict each
    // other (a missing prefix never contradicts anything).
    class Num(val tail: String, val cc: String)
    fun parse(n: String): Num {
        val digits = n.filter { it.isDigit() }
        val tail = if (digits.length > 10) digits.takeLast(10) else digits
        val cc = if (n.trim().startsWith("+") && digits.length > 10) digits.dropLast(10) else ""
        return Num(tail, cc)
    }
    fun same(a: Num, b: Num): Boolean =
        a.tail == b.tail && (a.cc.isEmpty() || b.cc.isEmpty() || a.cc == b.cc)

    class Slot(val num: Num, val day: Int, val index: Int)
    val out = ArrayList<RecentCall>(calls.size)
    // Slots are bucketed by "tail|day" so lookup stays fast on a long call log; the (rare)
    // entries inside one bucket are then checked for a prefix conflict.
    val buckets = HashMap<String, MutableList<Slot>>()
    for (call in calls) {
        // A blank / non-numeric number (private caller) is never folded.
        if (call.phoneNumber.none { it.isDigit() }) { out.add(call); continue }
        val num = parse(call.phoneNumber)
        val day = dayKey(call.timestampMillis)
        val bucket = buckets.getOrPut(num.tail + "|" + day) { mutableListOf() }
        // AMBIGUITY GUARD: a number with no country prefix ("98765 43210") could belong to any
        // country, so if it would match MORE THAN ONE existing row (e.g. both a +91 row and a +44
        // row with the same tail already exist today) it is left as its own row rather than being
        // guessed into the wrong person's group. Nothing is dropped - it just is not folded.
        val candidates = bucket.filter { same(it.num, num) }
        val hit = if (candidates.size == 1) candidates[0] else null
        if (hit == null) {
            bucket.add(Slot(num, day, out.size))
            out.add(call)
        } else {
            val first = out[hit.index]   // the NEWEST call of this number on this day (list is newest-first)
            out[hit.index] = first.copy(
                callCount = first.callCount + call.callCount,
                groupedIds = first.groupedIds + call.groupedIds
            )
        }
    }
    return out
}

private fun dateBucket(millis: Long): String {
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = millis }
    val sameYear = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR)
    val dayDiff = now.get(java.util.Calendar.DAY_OF_YEAR) - then.get(java.util.Calendar.DAY_OF_YEAR)
    return when {
        sameYear && dayDiff == 0 -> "Today"
        sameYear && dayDiff == 1 -> "Yesterday"
        sameYear && dayDiff in 2..6 -> "This week"
        else -> "Older"
    }
}


private fun formatRelativeShort(millis: Long): String {
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = millis }
    val sameYear = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR)
    val dayDiff = now.get(java.util.Calendar.DAY_OF_YEAR) - then.get(java.util.Calendar.DAY_OF_YEAR)
    return when {
        sameYear && dayDiff == 0 -> formatTime(millis)
        sameYear && dayDiff == 1 -> "Yesterday"
        sameYear && dayDiff in 2..6 -> SimpleDateFormat("EEE", Locale.getDefault()).format(Date(millis))
        else -> SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(millis))
    }
}

private fun formatTime(millis: Long): String {
    val sdf = SimpleDateFormat("h:mm a", Locale.getDefault())
    return sdf.format(Date(millis))
}

/**
 * v4 swipe actions for one recent-call row: a long, deliberate drag RIGHT calls back, LEFT sends a message.
 *
 * Built by hand (not Material's SwipeToDismissBox) because that one also fires on a quick flick, which
 * made the action trigger by accident while scrolling the list. Here:
 *  - vertical scrolling is never touched (the drag only starts when the finger moves sideways first),
 *  - the row follows the finger at 60% speed, so the finger has to travel about 70% of the screen width,
 *  - speed does not matter, only distance: a fast flick that stops short does nothing,
 *  - there is a light haptic tick and the icon grows the moment the action is "armed",
 *  - the row always springs back; the action runs once when the finger is lifted past the line.
 * Turned off in Personalize, or while rows are being selected.
 */
@Composable
private fun SwipeableCallRow(
    enabled: Boolean,
    shape: androidx.compose.ui.graphics.Shape,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    content: @Composable () -> Unit
) {
    val style = com.ashudialer.app.ui.theme.LocalAshuStyle.current
    if (!enabled || !style.swipeActions) {
        content()
        return
    }
    val palette = LocalDialerPalette.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val offset = remember { androidx.compose.animation.core.Animatable(0f) }
    val currentOnCall by rememberUpdatedState(onCall)
    val currentOnMessage by rememberUpdatedState(onMessage)
    var widthPx by remember { mutableIntStateOf(0) }
    var armed by remember { mutableStateOf(false) }
    val level = style.hapticLevel

    // v2.1: the row only starts sliding after the finger has travelled twice the usual touch slop sideways. A
    // slightly diagonal scroll used to be enough to nudge rows left or right while scrolling the list.
    val baseConfig = androidx.compose.ui.platform.LocalViewConfiguration.current
    val roomyConfig = remember(baseConfig) {
        object : androidx.compose.ui.platform.ViewConfiguration by baseConfig {
            override val touchSlop: Float get() = baseConfig.touchSlop * 2f
        }
    }

    Box(Modifier.fillMaxWidth().onSizeChanged { widthPx = it.width }) {
        val x = offset.value
        if (x != 0f) {
            val toCall = x > 0f
            Row(
                modifier = Modifier
                    .matchParentSize()
                    .clip(shape)
                    .background((if (toCall) palette.callGreen else palette.accent).copy(alpha = if (armed) 0.95f else 0.55f))
                    .padding(horizontal = 26.dp),
                horizontalArrangement = if (toCall) Arrangement.Start else Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (toCall) Icons.Filled.Call else Icons.Filled.Message,
                    contentDescription = if (toCall) "Call" else "Message",
                    tint = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.size(if (armed) 32.dp else 24.dp)
                )
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalViewConfiguration provides roomyConfig) {
        Box(
            Modifier
                .graphicsLayer { translationX = offset.value }
                .pointerInput(widthPx) {
                    val line = widthPx * 0.42f
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val final = offset.value
                            if (final >= line) currentOnCall() else if (final <= -line) currentOnMessage()
                            armed = false
                            scope.launch { offset.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 420f)) }
                        },
                        onDragCancel = {
                            armed = false
                            scope.launch { offset.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 420f)) }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val next = (offset.value + dragAmount * 0.6f).coerceIn(-widthPx * 0.7f, widthPx * 0.7f)
                            scope.launch { offset.snapTo(next) }
                            val nowArmed = kotlin.math.abs(next) >= line
                            if (nowArmed != armed) {
                                armed = nowArmed
                                if (nowArmed && level > 0) {
                                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                                }
                            }
                        }
                    )
                }
        ) {
            // Everything inside the row (taps, long-press, buttons) keeps the normal slop.
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalViewConfiguration provides baseConfig) {
                content()
            }
        }
        }
    }
}


// ------------------------------------------------------------------------------------------------------------------
// v2.3 search results (shown by the search screen)
// ------------------------------------------------------------------------------------------------------------------

/**
 * One row of the search results: a saved person (with or without calls) or an unsaved number that has calls.
 *
 * THE FIX for "Ritik Rai has a recent call, Ritik Rai 2 does not, and typing Ritik Rai shows only the first": saved
 * contacts used to be listed ONLY when no recent call matched at all, so a single matching call hid every other
 * matching contact. Now every matching contact is a row; a contact with no call shows "No recent call found".
 */
private data class RecentsSearchHit(
    val key: String,
    val name: String,
    val number: String,
    val photoUri: String?,
    val contact: Contact?,
    val lastCall: RecentCall?,
    val callCount: Int,
    val rank: Int
)

/** Two spellings of the same number ("+91 98765 43210", "09876543210") get the same key: their last 10 digits. */
private fun recentsMatchKey(raw: String): String {
    val digits = raw.filter { it.isDigit() }
    return when {
        digits.isEmpty() -> raw.trim().lowercase()
        digits.length > 10 -> digits.takeLast(10)
        else -> digits
    }
}

private fun buildRecentsSearchHits(query: String, recents: List<RecentCall>, contacts: List<Contact>): List<RecentsSearchHit> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()

    val callsByKey = recents.groupBy { recentsMatchKey(it.phoneNumber) }
    val hits = ArrayList<RecentsSearchHit>()
    val coveredKeys = HashSet<String>()

    // 1) saved people - one row per person, even when they have several numbers
    for ((contactId, entries) in contacts.groupBy { it.contactId }) {
        val first = entries.first()
        val numbers = entries.map { it.phoneNumber }
        var best = searchMatchRank(first.displayName, "", q)
        for (n in numbers) {
            val r = searchMatchRank(first.displayName, n, q)
            if (r >= 0 && (best < 0 || r < best)) best = r
        }
        if (best < 0) continue

        val keys = numbers.map { recentsMatchKey(it) }.toSet()
        coveredKeys.addAll(keys)
        val theirCalls = keys.flatMap { callsByKey[it].orEmpty() }
        val last = theirCalls.maxByOrNull { it.timestampMillis }
        val shownNumber = searchBestNumber(numbers, q)
        hits.add(
            RecentsSearchHit(
                key = "c_$contactId",
                name = first.displayName,
                number = shownNumber,
                photoUri = entries.firstOrNull { it.photoUri != null }?.photoUri,
                contact = entries.firstOrNull { it.phoneNumber == shownNumber } ?: first,
                lastCall = last,
                callCount = theirCalls.sumOf { it.callCount },
                rank = best
            )
        )
    }

    // 2) calls from numbers that are not saved (or carry a caller-ID name) and match what was typed
    for ((key, calls) in callsByKey) {
        if (key in coveredKeys) continue
        val newest = calls.maxByOrNull { it.timestampMillis } ?: continue
        val rank = searchMatchRank(newest.displayName, newest.phoneNumber, q)
        if (rank < 0) continue
        hits.add(
            RecentsSearchHit(
                key = "r_$key",
                name = newest.displayName,
                number = newest.phoneNumber,
                photoUri = newest.photoUri,
                contact = null,
                lastCall = newest,
                callCount = calls.sumOf { it.callCount },
                rank = rank
            )
        )
    }

    return hits
        .sortedWith(
            compareBy<RecentsSearchHit> { it.rank }
                .thenByDescending { it.lastCall?.timestampMillis ?: 0L }
                .thenBy { it.name.lowercase() }
        )
        .take(80)
}

@Composable
private fun RecentsSearchResults(
    query: String,
    recents: List<RecentCall>,
    contacts: List<Contact>,
    onOpenContact: (Contact) -> Unit,
    onOpenUnsaved: (RecentCall) -> Unit,
    onCallContact: (Contact) -> Unit,
    onCallRecent: (RecentCall) -> Unit
) {
    val hits = remember(query, recents, contacts) { buildRecentsSearchHits(query, recents, contacts) }
    if (hits.isEmpty()) {
        SearchNoResults("No contact or recent call found for \"$query\"")
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item(key = "results-title") {
            SearchSectionTitle(if (hits.size == 1) "1 result" else "${hits.size} results")
        }
        items(hits, key = { it.key }) { hit ->
            val last = hit.lastCall
            val subtitle = if (last != null) {
                val times = if (hit.callCount > 1) " (${hit.callCount})" else ""
                "${searchDirectionLabel(last.direction)}$times \u00b7 ${searchTimeLabel(last.timestampMillis)}"
            } else {
                "No recent call found"
            }
            SearchResultRow(
                name = hit.name,
                number = hit.number,
                photoUri = hit.photoUri,
                query = query,
                subtitle = subtitle,
                subtitleIsWarning = last != null && last.direction == CallDirection.MISSED,
                onClick = {
                    val c = hit.contact
                    if (c != null) onOpenContact(c) else if (last != null) onOpenUnsaved(last)
                },
                onCall = {
                    val c = hit.contact
                    if (c != null) onCallContact(c) else if (last != null) onCallRecent(last)
                }
            )
        }
    }
}
