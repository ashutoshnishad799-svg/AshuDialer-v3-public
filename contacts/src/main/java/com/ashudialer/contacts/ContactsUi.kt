/*
 * Ashu Contacts
 * Copyright (C) 2026 Ashutosh Nishad
 *
 * This file is part of Ashu Phone, licensed under the GNU General Public
 * License, version 3 or (at your option) any later version.
 * See the LICENSE file in the project root. This program comes with ABSOLUTELY NO WARRANTY.
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.ashudialer.contacts

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun hasContactsPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

private fun callNumber(context: Context, number: String) {
    val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
    val action = if (allowed) Intent.ACTION_CALL else Intent.ACTION_DIAL
    try {
        context.startActivity(Intent(action, Uri.parse("tel:" + Uri.encode(number))))
    } catch (e: Exception) {
        Toast.makeText(context, "No phone app found", Toast.LENGTH_SHORT).show()
    }
}

private fun textNumber(context: Context, number: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number))))
    } catch (e: Exception) {
        Toast.makeText(context, "No messaging app found", Toast.LENGTH_SHORT).show()
    }
}

private fun mailTo(context: Context, address: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(address))))
    } catch (e: Exception) {
        Toast.makeText(context, "No e-mail app found", Toast.LENGTH_SHORT).show()
    }
}

private fun copyText(context: Context, text: String, done: String) {
    try {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Contact", text))
        // Android 13+ shows its own "copied" confirmation.
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, done, Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Toast.makeText(context, "Could not copy", Toast.LENGTH_SHORT).show()
    }
}

/** A contact written out as plain text (name, company, numbers, e-mails, note) for "Copy contact". */
private fun contactAsText(d: ContactDetail): String = buildString {
    append(d.name)
    if (d.company.isNotBlank()) append('\n').append(d.company)
    d.phones.forEach { append('\n').append(it.label).append(": ").append(it.value) }
    d.emails.forEach { append('\n').append(it.label).append(": ").append(it.value) }
    if (d.note.isNotBlank()) append('\n').append(d.note)
}

private fun shareContact(context: Context, lookupKey: String) {
    try {
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, lookupKey)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = ContactsContract.Contacts.CONTENT_VCARD_TYPE
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share contact"))
    } catch (e: Exception) {
        Toast.makeText(context, "Could not share this contact", Toast.LENGTH_SHORT).show()
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// The app: owns the list, the permission and which page is open
// ---------------------------------------------------------------------------------------------------------------------

@Composable
fun ContactsApp(requested: State<Screen?>) {
    val context = LocalContext.current
    val store = remember { ContactsStore(context) }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var contacts by remember { mutableStateOf<List<ContactSummary>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var allowed by remember { mutableStateOf(hasContactsPermission(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = hasContactsPermission(context)
        if (allowed) refresh += 1
    }
    LaunchedEffect(Unit) {
        if (!allowed) {
            permissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS))
        }
    }

    // Follow the phone's contacts: anything saved by any app shows up here at once.
    DisposableEffect(allowed) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                refresh += 1
            }
        }
        if (allowed) {
            context.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer)
        }
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    LaunchedEffect(refresh, allowed) {
        if (allowed) {
            contacts = withContext(Dispatchers.IO) { store.load() }
            loaded = true
        }
    }

    // Another app asked for a particular page (open / edit / add a contact).
    val wanted = requested.value
    LaunchedEffect(wanted, allowed) {
        if (wanted != null && allowed) {
            when (wanted) {
                is Screen.OpenUri -> {
                    val id = withContext(Dispatchers.IO) { store.idFromUri(wanted.uri) }
                    screen = if (id == null) Screen.Home else if (wanted.edit) Screen.Edit(id) else Screen.Detail(id)
                }
                else -> screen = wanted
            }
        }
    }

    BackHandler(enabled = screen !is Screen.Home) { screen = Screen.Home }

    when (val s = screen) {
        is Screen.Detail -> DetailPage(
            store = store,
            id = s.id,
            refresh = refresh,
            onBack = { screen = Screen.Home },
            onEdit = { screen = Screen.Edit(s.id) },
            onDeleted = {
                refresh += 1
                screen = Screen.Home
            },
            onChanged = { refresh += 1 }
        )
        is Screen.Edit -> EditPage(
            store = store,
            id = s.id,
            presetName = s.name,
            presetPhone = s.phone,
            onClose = { screen = if (s.id != null) Screen.Detail(s.id) else Screen.Home },
            onSaved = {
                refresh += 1
                screen = if (s.id != null) Screen.Detail(s.id) else Screen.Home
            }
        )
        is Screen.OpenUri -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        Screen.Home -> HomePage(
            contacts = contacts,
            loaded = loaded,
            allowed = allowed,
            onAllow = {
                permissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS))
            },
            onOpen = { id -> screen = Screen.Detail(id) },
            onAdd = { screen = Screen.Edit(null) },
            store = store,
            onChanged = { refresh += 1 }
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Home: search, favourites, A-Z list
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun HomePage(
    contacts: List<ContactSummary>,
    loaded: Boolean,
    allowed: Boolean,
    onAllow: () -> Unit,
    onOpen: (Long) -> Unit,
    onAdd: () -> Unit,
    store: ContactsStore,
    onChanged: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    // Selection: long-press a contact to start, then tap to add / remove. Empty = normal mode.
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()
    BackHandler(enabled = selecting) { selected = emptySet() }
    val shown = remember(contacts, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) contacts else contacts.filter {
            it.name.lowercase().contains(q) || it.firstNumber.filter { c -> c.isDigit() }.contains(q.filter { c -> c.isDigit() }.ifEmpty { "\u0000" })
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (selecting) SelectionBar(
                count = selected.size,
                allSelected = shown.isNotEmpty() && selected.size >= shown.size && shown.all { it.id in selected },
                onClear = { selected = emptySet() },
                onToggleAll = {
                    selected = if (shown.isNotEmpty() && shown.all { it.id in selected }) emptySet() else shown.map { it.id }.toSet()
                },
                onShare = {
                    val keys = contacts.filter { it.id in selected }.map { it.lookupKey }
                    shareContacts(context, keys)
                },
                onDelete = { confirmDelete = true }
            ) else Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    "Contacts",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )
                if (loaded) {
                    Text(
                        if (contacts.size == 1) "1 contact" else "${contacts.size} contacts",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                androidx.compose.foundation.text.BasicTextField(
                    value = query,
                    onValueChange = { query = it.take(60) },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                    decorationBox = { inner ->
                        Box {
                            if (query.isEmpty()) Text("Search contacts", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 16.sp)
                            inner()
                        }
                    }
                )
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            when {
                !allowed -> Column(
                    Modifier.fillMaxWidth().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Allow access to your contacts", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Ashu Contacts shows and edits the contacts stored on this phone.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onAllow) { Text("Allow") }
                }
                loaded && shown.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.TopCenter) {
                    Text(
                        if (query.isEmpty()) "No contacts yet. Tap + to add one." else "No contact matches \"$query\".",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                else -> {
                    val favourites = if (query.isEmpty()) shown.filter { it.starred } else emptyList()
                    val grouped = shown.groupBy { c ->
                        val first = c.name.trim().firstOrNull()?.uppercaseChar()
                        if (first != null && first.isLetter()) first.toString() else "#"
                    }
                    LazyColumn(Modifier.fillMaxSize()) {
                        if (favourites.isNotEmpty()) {
                            item(key = "h-fav") { SectionLabel("Favourites") }
                            items(favourites, key = { "f" + it.id }) { c ->
                                ContactRow(
                                    c,
                                    selected = c.id in selected,
                                    selecting = selecting,
                                    onClick = { if (selecting) selected = if (c.id in selected) selected - c.id else selected + c.id else onOpen(c.id) },
                                    onLongClick = { selected = selected + c.id },
                                    onCall = { callNumber(context, c.firstNumber) }
                                )
                            }
                        }
                        grouped.forEach { (letter, group) ->
                            item(key = "h-$letter") { SectionLabel(letter) }
                            items(group, key = { "c" + it.id }) { c ->
                                ContactRow(
                                    c,
                                    selected = c.id in selected,
                                    selecting = selecting,
                                    onClick = { if (selecting) selected = if (c.id in selected) selected - c.id else selected + c.id else onOpen(c.id) },
                                    onLongClick = { selected = selected + c.id },
                                    onCall = { callNumber(context, c.firstNumber) }
                                )
                            }
                        }
                        item(key = "bottom") { Spacer(Modifier.height(100.dp)) }
                    }
                }
            }
        }
        if (allowed && !selecting) {
            FloatingActionButton(
                onClick = onAdd,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp)
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add contact")
            }
        }
    }

    if (confirmDelete && selecting) {
        val n = selected.size
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(if (n == 1) "Delete 1 contact?" else "Delete $n contacts?") },
            text = { Text("They will be removed from the phone. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    val keys = contacts.filter { it.id in selected }.map { it.lookupKey }
                    scope.launch {
                        val removed = withContext(Dispatchers.IO) { keys.count { store.delete(it) } }
                        Toast.makeText(context, if (removed == 1) "1 contact deleted" else "$removed contacts deleted", Toast.LENGTH_SHORT).show()
                        selected = emptySet()
                        onChanged()
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    allSelected: Boolean,
    onClear: () -> Unit,
    onToggleAll: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClear) {
            Icon(Icons.Filled.Close, contentDescription = "Cancel selection", tint = MaterialTheme.colorScheme.onBackground)
        }
        Text(
            "$count selected",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onToggleAll) { Text(if (allSelected) "None" else "All") }
        IconButton(onClick = onShare) {
            Icon(Icons.Filled.Share, contentDescription = "Share selected", tint = MaterialTheme.colorScheme.onBackground)
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "Delete selected", tint = MaterialTheme.colorScheme.error)
        }
    }
}

/** Several contacts in one vCard file, handed to the share sheet. */
private fun shareContacts(context: Context, lookupKeys: List<String>) {
    if (lookupKeys.isEmpty()) return
    try {
        val uri = if (lookupKeys.size == 1) {
            Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, lookupKeys[0])
        } else {
            Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_MULTI_VCARD_URI, Uri.encode(lookupKeys.joinToString(":")))
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = ContactsContract.Contacts.CONTENT_VCARD_TYPE
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share contacts"))
    } catch (e: Exception) {
        Toast.makeText(context, "Could not share these contacts", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, top = 14.dp, bottom = 4.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContactRow(
    contact: ContactSummary,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCall: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else androidx.compose.ui.graphics.Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(contact.name, contact.photoUri, 46.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                contact.name,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (contact.firstNumber.isNotBlank()) {
                Text(contact.firstNumber, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        if (selecting) {
            Checkbox(checked = selected, onCheckedChange = null)
        } else if (contact.firstNumber.isNotBlank()) {
            IconButton(onClick = onCall) {
                Icon(Icons.Filled.Call, contentDescription = "Call", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// One contact
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun DetailPage(
    store: ContactsStore,
    id: Long,
    refresh: Int,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDeleted: () -> Unit,
    onChanged: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<ContactDetail?>(null) }
    var missing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(id, refresh) {
        val d = withContext(Dispatchers.IO) { store.detail(id) }
        detail = d
        missing = d == null
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onBackground)
            }
            Spacer(Modifier.weight(1f))
            val d = detail
            if (d != null) {
                IconButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { store.setStarred(d.id, !d.starred) }
                        onChanged()
                    }
                }) {
                    Icon(
                        if (d.starred) Icons.Filled.Star else ContactIcons.StarBorder,
                        contentDescription = "Favourite",
                        tint = if (d.starred) Color(0xFFF4B400) else MaterialTheme.colorScheme.onBackground
                    )
                }
                IconButton(onClick = { copyText(context, contactAsText(d), "Contact copied") }) {
                    Icon(ContactIcons.ContentCopy, contentDescription = "Copy contact", tint = MaterialTheme.colorScheme.onBackground)
                }
                IconButton(onClick = { shareContact(context, d.lookupKey) }) {
                    Icon(Icons.Filled.Share, contentDescription = "Share", tint = MaterialTheme.colorScheme.onBackground)
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Filled.Edit, contentDescription = "Edit", tint = MaterialTheme.colorScheme.onBackground)
                }
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                }
            }
        }

        val d = detail
        if (d == null) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.TopCenter) {
                Text(
                    if (missing) "This contact no longer exists." else "Loading...",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(8.dp))
                Avatar(d.name, d.photoUri, 112.dp)
                Spacer(Modifier.height(14.dp))
                Text(
                    d.name,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (d.company.isNotBlank()) {
                    Text(d.company, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val account by produceState<AccountOption?>(initialValue = null, d.id) {
                    value = withContext(Dispatchers.IO) { store.accountOf(d.id) }
                }
                account?.let { acc ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (acc.isLocal) "Saved on this phone only" else "Saved in " + acc.label + " - " + acc.name.orEmpty(),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(20.dp))

                val first = d.phones.firstOrNull()
                if (first != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { callNumber(context, first.value) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Call")
                        }
                        Button(onClick = { textNumber(context, first.value) }, modifier = Modifier.weight(1f)) {
                            Icon(ContactIcons.Message, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Message")
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }

                if (d.phones.isNotEmpty()) {
                    InfoCard {
                        d.phones.forEach { p ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.value, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                    Text(p.label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { copyText(context, p.value, "Number copied") }) {
                                    Icon(ContactIcons.ContentCopy, contentDescription = "Copy number", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { textNumber(context, p.value) }) {
                                    Icon(ContactIcons.Message, contentDescription = "Message", tint = MaterialTheme.colorScheme.primary)
                                }
                                IconButton(onClick = { callNumber(context, p.value) }) {
                                    Icon(Icons.Filled.Call, contentDescription = "Call", tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (d.emails.isNotEmpty()) {
                    InfoCard {
                        d.emails.forEach { e ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(e.value, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                                    Text(e.label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { mailTo(context, e.value) }) {
                                    Icon(Icons.Filled.Email, contentDescription = "E-mail", tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (d.note.isNotBlank()) {
                    InfoCard {
                        Text("Note", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(d.note, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    val toDelete = detail
    if (confirmDelete && toDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${toDelete.name}?") },
            text = { Text("This contact will be removed from the phone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { store.delete(toDelete.lookupKey) }
                        if (ok) {
                            onDeleted()
                        } else {
                            Toast.makeText(context, "Could not delete this contact", Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun InfoCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        content()
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Add / edit
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun EditPage(
    store: ContactsStore,
    id: Long?,
    presetName: String,
    presetPhone: String,
    onClose: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(presetName) }
    var company by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val phones = remember { mutableStateListOf<String>() }
    val emails = remember { mutableStateListOf<String>() }
    var saving by remember { mutableStateOf(false) }
    var accounts by remember { mutableStateOf<List<AccountOption>>(emptyList()) }
    var chosen by remember { mutableStateOf<AccountOption?>(null) }
    var existingAccount by remember { mutableStateOf<AccountOption?>(null) }
    var duplicateOf by remember { mutableStateOf<String?>(null) }

    // The page opens like a box growing out of the + button (bottom right): it scales up, rises and fades in.
    val open = remember { Animatable(0f) }
    LaunchedEffect(Unit) { open.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing)) }

    LaunchedEffect(id) {
        val list = withContext(Dispatchers.IO) { store.accounts() }
        accounts = list
        if (id == null) {
            // A Google account first, so a new contact is backed up and syncs by default.
            chosen = list.firstOrNull { it.type == "com.google" } ?: list.first()
        } else {
            existingAccount = withContext(Dispatchers.IO) { store.accountOf(id) }
        }
        if (id != null) {
            val d = withContext(Dispatchers.IO) { store.detail(id) }
            if (d != null) {
                name = d.name
                company = d.company
                note = d.note
                phones.clear()
                phones.addAll(d.phones.map { it.value })
                emails.clear()
                emails.addAll(d.emails.map { it.value })
            }
        } else if (presetPhone.isNotBlank()) {
            phones.clear()
            phones.add(presetPhone)
        }
        if (phones.isEmpty()) phones.add("")
        if (emails.isEmpty()) emails.add("")
    }

    // "Already saved as ..." while the first number is typed.
    val firstPhone = phones.firstOrNull().orEmpty()
    LaunchedEffect(firstPhone) {
        duplicateOf = null
        if (firstPhone.count { it.isDigit() } >= 6) {
            delay(450)
            val hit = withContext(Dispatchers.IO) { store.contactForNumber(firstPhone) }
            duplicateOf = if (hit != null && hit.first != id) hit.second else null
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val k = open.value
                alpha = (k * 1.6f).coerceIn(0f, 1f)
                scaleX = 0.86f + 0.14f * k
                scaleY = 0.86f + 0.14f * k
                translationY = (1f - k) * 40.dp.toPx()
                transformOrigin = TransformOrigin(0.9f, 0.95f)
                shape = RoundedCornerShape((36f * (1f - k)).dp)
                clip = true
            }
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = MaterialTheme.colorScheme.onBackground)
            }
            Text(
                if (id == null) "New contact" else "Edit contact",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            Button(
                enabled = !saving,
                onClick = {
                    val cleanPhones = phones.map { it.trim() }.filter { it.isNotEmpty() }
                    if (name.isBlank() && cleanPhones.isEmpty()) {
                        Toast.makeText(context, "Add a name or a number", Toast.LENGTH_SHORT).show()
                    } else {
                        saving = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                store.save(
                                    ContactDraft(
                                        name = name.ifBlank { cleanPhones.first() },
                                        phones = cleanPhones,
                                        emails = emails.toList(),
                                        company = company,
                                        note = note,
                                        accountType = if (id == null) chosen?.type else null,
                                        accountName = if (id == null) chosen?.name else null
                                    ),
                                    id
                                )
                            }
                            saving = false
                            if (ok) {
                                Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show()
                                onSaved()
                            } else {
                                Toast.makeText(context, "Could not save this contact", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            ) { Text("Save") }
            Spacer(Modifier.width(8.dp))
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(100) },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text("Phone", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            phones.forEachIndexed { index, value ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { phones[index] = it.filter { c -> c.isDigit() || c in "+*#- ()" }.take(30) },
                        label = { Text("Number") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.weight(1f)
                    )
                    if (phones.size > 1) {
                        IconButton(onClick = { phones.removeAt(index) }) {
                            Icon(Icons.Filled.Close, contentDescription = "Remove number")
                        }
                    }
                }
            }
            val dup = duplicateOf
            if (dup != null) {
                Text("Already saved as $dup", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.error)
            }
            TextButton(onClick = { phones.add("") }) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add number")
            }

            // Where this contact will live: Google (synced + backed up) or this phone only.
            if (id == null && accounts.size > 1) {
                Text("Save to", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    accounts.forEach { option ->
                        AccountChip(option, selected = option == chosen) { chosen = option }
                    }
                }
            }
            val target = if (id == null) chosen else existingAccount
            if (target != null) {
                Text(
                    accountMessage(target),
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text("E-mail", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            emails.forEachIndexed { index, value ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { emails[index] = it.take(120) },
                        label = { Text("E-mail address") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.weight(1f)
                    )
                    if (emails.size > 1) {
                        IconButton(onClick = { emails.removeAt(index) }) {
                            Icon(Icons.Filled.Close, contentDescription = "Remove address")
                        }
                    }
                }
            }
            TextButton(onClick = { emails.add("") }) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add e-mail")
            }
            OutlinedTextField(
                value = company,
                onValueChange = { company = it.take(100) },
                label = { Text("Company") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(500) },
                label = { Text("Note") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(30.dp))
        }
    }
}

/** The one-line explanation shown under the number: where the contact is (or will be) saved. */
private fun accountMessage(option: AccountOption): String = when {
    option.isLocal -> "Saved only on this phone. It will not sync or be backed up, so a reset or a lost phone loses it."
    option.type == "com.google" -> "Saved to your Google account ${option.name}. It syncs to all your devices and is backed up."
    else -> "Saved to your ${option.label} account ${option.name}. It syncs with that account."
}

@Composable
private fun AccountChip(option: AccountOption, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (option.isLocal) option.label else option.label + " (" + option.name.orEmpty() + ")",
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = fg,
            maxLines = 1
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Avatar: the contact's photo, or a coloured circle with the first letter
// ---------------------------------------------------------------------------------------------------------------------

private val AvatarColors = listOf(
    Color(0xFF3D6BF2), Color(0xFF1F9D55), Color(0xFFD97706), Color(0xFF8E44AD),
    Color(0xFFD92D3A), Color(0xFF0E8A9B), Color(0xFF6C5CE7), Color(0xFF5D6B82)
)

@Composable
private fun Avatar(name: String, photoUri: String?, size: Dp) {
    val context = LocalContext.current
    val photo by produceState<ImageBitmap?>(initialValue = null, photoUri) {
        value = if (photoUri == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(Uri.parse(photoUri))?.use { stream ->
                        BitmapFactory.decodeStream(stream)?.asImageBitmap()
                    }
                } catch (e: Exception) {
                    null
                }
            }
        }
    }
    val image = photo
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(CircleShape)
        )
    } else {
        val letter = name.trim().firstOrNull()?.uppercaseChar()?.takeIf { it.isLetterOrDigit() }?.toString() ?: "#"
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(AvatarColors[(name.hashCode() and 0x7fffffff) % AvatarColors.size]),
            contentAlignment = Alignment.Center
        ) {
            Text(letter, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp)
        }
    }
}
