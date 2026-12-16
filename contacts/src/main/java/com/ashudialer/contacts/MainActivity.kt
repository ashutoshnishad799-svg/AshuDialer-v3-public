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

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf

/** Where the app should open, decided from the intent that started it. */
sealed class Screen {
    object Home : Screen()
    data class Detail(val id: Long) : Screen()
    data class Edit(val id: Long?, val name: String = "", val phone: String = "") : Screen()

    /** A "content://com.android.contacts/..." address from another app: the contact id is looked up first. */
    data class OpenUri(val uri: Uri, val edit: Boolean) : Screen()
}

class MainActivity : ComponentActivity() {

    /** What the latest intent asked for (null = just open the list). */
    private val requested = mutableStateOf<Screen?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requested.value = screenFor(intent)
        setContent {
            AshuContactsTheme {
                ContactsApp(requested = requested)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requested.value = screenFor(intent)
    }

    private fun screenFor(intent: Intent?): Screen? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_INSERT, Intent.ACTION_INSERT_OR_EDIT -> Screen.Edit(
                id = null,
                name = intent.getStringExtra(ContactsContract.Intents.Insert.NAME).orEmpty(),
                phone = intent.getStringExtra(ContactsContract.Intents.Insert.PHONE).orEmpty()
            )
            Intent.ACTION_VIEW -> intent.data?.let { Screen.OpenUri(it, edit = false) }
            Intent.ACTION_EDIT -> intent.data?.let { Screen.OpenUri(it, edit = true) }
            else -> null
        }
    }
}
