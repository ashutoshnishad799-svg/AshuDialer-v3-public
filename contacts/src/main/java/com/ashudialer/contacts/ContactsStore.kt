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

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.util.Log

/** One row of the contact list. */
data class ContactSummary(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val photoUri: String?,
    val starred: Boolean,
    val firstNumber: String
)

/** A phone number or an e-mail address together with its label ("Mobile", "Home"...). */
data class LabeledValue(val value: String, val label: String)

/** Everything shown on the contact page. */
data class ContactDetail(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val photoUri: String?,
    val starred: Boolean,
    val phones: List<LabeledValue>,
    val emails: List<LabeledValue>,
    val company: String,
    val note: String
)

/** What the edit screen hands back to be saved. [accountType] / [accountName] = where a NEW contact is stored (null = this phone only). */
data class ContactDraft(
    val name: String,
    val phones: List<String>,
    val emails: List<String>,
    val company: String,
    val note: String,
    val accountType: String? = null,
    val accountName: String? = null
)

/** A place a contact can be saved: this phone only, or an account that syncs it (Google...). */
data class AccountOption(val type: String?, val name: String?) {
    val isLocal: Boolean get() = type.isNullOrBlank() || name.isNullOrBlank()

    val label: String
        get() = when {
            isLocal -> "Phone"
            type == "com.google" -> "Google"
            type.orEmpty().contains("sim", ignoreCase = true) -> "SIM"
            else -> type.orEmpty().substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
}

/**
 * Reads and writes the phone's contacts through the system contacts provider, so Ashu Contacts shows exactly the contacts
 * every other app (and Ashu Dialer) sees, and whatever it saves is visible to all of them.
 */
class ContactsStore(private val context: Context) {

    private val resolver = context.contentResolver

    /** All contacts, sorted by name. Blocking: call off the main thread. */
    fun load(): List<ContactSummary> {
        val numbers = HashMap<Long, String>()
        try {
            resolver.query(
                Phone.CONTENT_URI,
                arrayOf(Phone.CONTACT_ID, Phone.NUMBER),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val number = c.getString(1).orEmpty()
                    if (number.isNotBlank() && !numbers.containsKey(id)) numbers[id] = number
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read phone numbers", e)
        }

        val out = ArrayList<ContactSummary>()
        try {
            resolver.query(
                Contacts.CONTENT_URI,
                arrayOf(
                    Contacts._ID,
                    Contacts.LOOKUP_KEY,
                    Contacts.DISPLAY_NAME_PRIMARY,
                    Contacts.PHOTO_THUMBNAIL_URI,
                    Contacts.STARRED
                ),
                null, null, Contacts.SORT_KEY_PRIMARY + " ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val number = numbers[id].orEmpty()
                    val name = c.getString(2).orEmpty().ifBlank { number.ifBlank { "(No name)" } }
                    out.add(
                        ContactSummary(
                            id = id,
                            lookupKey = c.getString(1).orEmpty(),
                            name = name,
                            photoUri = c.getString(3),
                            starred = c.getInt(4) == 1,
                            firstNumber = number
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read contacts", e)
        }
        return out
    }

    /** One contact with all its numbers and addresses. Blocking. */
    fun detail(id: Long): ContactDetail? {
        var lookup = ""
        var name = ""
        var photo: String? = null
        var starred = false
        var found = false
        try {
            resolver.query(
                ContentUris.withAppendedId(Contacts.CONTENT_URI, id),
                arrayOf(Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_URI, Contacts.STARRED),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) {
                    lookup = c.getString(0).orEmpty()
                    name = c.getString(1).orEmpty()
                    photo = c.getString(2)
                    starred = c.getInt(3) == 1
                    found = true
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read contact $id", e)
        }
        if (!found) return null

        val phones = ArrayList<LabeledValue>()
        val emails = ArrayList<LabeledValue>()
        var company = ""
        var note = ""
        try {
            resolver.query(
                Data.CONTENT_URI,
                arrayOf(Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3),
                Data.CONTACT_ID + "=?",
                arrayOf(id.toString()),
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    val mime = c.getString(0).orEmpty()
                    val value = c.getString(1).orEmpty()
                    val type = c.getInt(2)
                    val custom = c.getString(3)
                    when (mime) {
                        Phone.CONTENT_ITEM_TYPE -> if (value.isNotBlank()) {
                            phones.add(LabeledValue(value, Phone.getTypeLabel(context.resources, type, custom).toString()))
                        }
                        Email.CONTENT_ITEM_TYPE -> if (value.isNotBlank()) {
                            emails.add(LabeledValue(value, Email.getTypeLabel(context.resources, type, custom).toString()))
                        }
                        Organization.CONTENT_ITEM_TYPE -> if (company.isBlank()) company = value
                        Note.CONTENT_ITEM_TYPE -> if (note.isBlank()) note = value
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the details of contact $id", e)
        }
        return ContactDetail(
            id = id,
            lookupKey = lookup,
            name = name.ifBlank { phones.firstOrNull()?.value ?: "(No name)" },
            photoUri = photo,
            starred = starred,
            phones = phones.distinctBy { it.value.filter { ch -> ch.isDigit() } },
            emails = emails,
            company = company,
            note = note
        )
    }

    fun setStarred(id: Long, starred: Boolean): Boolean = try {
        val values = ContentValues().apply { put(Contacts.STARRED, if (starred) 1 else 0) }
        resolver.update(ContentUris.withAppendedId(Contacts.CONTENT_URI, id), values, null, null) > 0
    } catch (e: Exception) {
        Log.w(TAG, "Could not change the favourite flag", e)
        false
    }

    fun delete(lookupKey: String): Boolean = try {
        resolver.delete(Uri.withAppendedPath(Contacts.CONTENT_LOOKUP_URI, lookupKey), null, null) > 0
    } catch (e: Exception) {
        Log.w(TAG, "Could not delete the contact", e)
        false
    }

    /** The contact id behind a content://com.android.contacts/... address (used for "open this contact" intents). */
    fun idFromUri(uri: Uri): Long? = try {
        resolver.query(uri, arrayOf(Contacts._ID), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0) else null
        } ?: Contacts.lookupContact(resolver, uri)?.let { ContentUris.parseId(it) }
    } catch (e: Exception) {
        Log.w(TAG, "Could not resolve $uri", e)
        null
    }

    /**
     * Saves a new contact ([existingId] = null) or replaces the name, numbers, e-mails, company and note of an existing one.
     * Returns true on success.
     */
    fun save(draft: ContactDraft, existingId: Long?): Boolean {
        return try {
            val ops = ArrayList<ContentProviderOperation>()
            val rawId: Long? = if (existingId == null) null else firstRawContactId(existingId)
            if (existingId != null && rawId == null) return false

            if (existingId == null) {
                ops.add(
                    ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                        .withValue(RawContacts.ACCOUNT_TYPE, draft.accountType)
                        .withValue(RawContacts.ACCOUNT_NAME, draft.accountName)
                        .build()
                )
            } else {
                ops.add(
                    ContentProviderOperation.newDelete(Data.CONTENT_URI)
                        .withSelection(
                            Data.RAW_CONTACT_ID + "=? AND " + Data.MIMETYPE + " IN (?,?,?,?,?)",
                            arrayOf(
                                rawId.toString(),
                                StructuredName.CONTENT_ITEM_TYPE,
                                Phone.CONTENT_ITEM_TYPE,
                                Email.CONTENT_ITEM_TYPE,
                                Organization.CONTENT_ITEM_TYPE,
                                Note.CONTENT_ITEM_TYPE
                            )
                        )
                        .build()
                )
            }

            fun row(mime: String): ContentProviderOperation.Builder {
                val b = ContentProviderOperation.newInsert(Data.CONTENT_URI)
                if (rawId == null) b.withValueBackReference(Data.RAW_CONTACT_ID, 0) else b.withValue(Data.RAW_CONTACT_ID, rawId)
                return b.withValue(Data.MIMETYPE, mime)
            }

            if (draft.name.isNotBlank()) {
                ops.add(row(StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.DISPLAY_NAME, draft.name.trim()).build())
            }
            draft.phones.map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { number ->
                ops.add(
                    row(Phone.CONTENT_ITEM_TYPE)
                        .withValue(Phone.NUMBER, number)
                        .withValue(Phone.TYPE, Phone.TYPE_MOBILE)
                        .build()
                )
            }
            draft.emails.map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { address ->
                ops.add(
                    row(Email.CONTENT_ITEM_TYPE)
                        .withValue(Email.ADDRESS, address)
                        .withValue(Email.TYPE, Email.TYPE_HOME)
                        .build()
                )
            }
            if (draft.company.isNotBlank()) {
                ops.add(row(Organization.CONTENT_ITEM_TYPE).withValue(Organization.COMPANY, draft.company.trim()).build())
            }
            if (draft.note.isNotBlank()) {
                ops.add(row(Note.CONTENT_ITEM_TYPE).withValue(Note.NOTE, draft.note.trim()).build())
            }
            resolver.applyBatch(ContactsContract.AUTHORITY, ops)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not save the contact", e)
            false
        }
    }

    /** The places a new contact can be saved: this phone, plus every account (Google, ...) the phone already syncs contacts with. */
    fun accounts(): List<AccountOption> {
        val seen = LinkedHashSet<Pair<String, String>>()
        try {
            resolver.query(
                ContactsContract.Settings.CONTENT_URI,
                arrayOf(ContactsContract.Settings.ACCOUNT_TYPE, ContactsContract.Settings.ACCOUNT_NAME),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val type = c.getString(0).orEmpty()
                    val name = c.getString(1).orEmpty()
                    if (type.isNotBlank() && name.isNotBlank()) seen.add(type to name)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the contact accounts", e)
        }
        if (seen.isEmpty()) {
            try {
                resolver.query(
                    RawContacts.CONTENT_URI,
                    arrayOf(RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME),
                    RawContacts.DELETED + "=0", null, null
                )?.use { c ->
                    while (c.moveToNext()) {
                        val type = c.getString(0).orEmpty()
                        val name = c.getString(1).orEmpty()
                        if (type.isNotBlank() && name.isNotBlank()) seen.add(type to name)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not read the accounts that own contacts", e)
            }
        }
        val out = ArrayList<AccountOption>()
        out.add(AccountOption(null, null))
        seen.forEach { out.add(AccountOption(it.first, it.second)) }
        return out
    }

    /** Where an existing contact is stored (null when unknown). */
    fun accountOf(contactId: Long): AccountOption? = try {
        resolver.query(
            RawContacts.CONTENT_URI,
            arrayOf(RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME),
            RawContacts.CONTACT_ID + "=?",
            arrayOf(contactId.toString()),
            RawContacts._ID + " ASC"
        )?.use { c -> if (c.moveToFirst()) AccountOption(c.getString(0), c.getString(1)) else null }
    } catch (e: Exception) {
        Log.w(TAG, "Could not read the account of a contact", e)
        null
    }

    /** (contact id, name) of the contact that already owns [number], or null. Used for the "already saved as ..." hint. */
    fun contactForNumber(number: String): Pair<Long, String>? = try {
        if (number.count { it.isDigit() } < 5) {
            null
        } else {
            resolver.query(
                Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
                arrayOf(ContactsContract.PhoneLookup._ID, ContactsContract.PhoneLookup.DISPLAY_NAME),
                null, null, null
            )?.use { c -> if (c.moveToFirst()) Pair(c.getLong(0), c.getString(1).orEmpty()) else null }
        }
    } catch (e: Exception) {
        null
    }

    private fun firstRawContactId(contactId: Long): Long? =
        resolver.query(
            RawContacts.CONTENT_URI,
            arrayOf(RawContacts._ID),
            RawContacts.CONTACT_ID + "=?",
            arrayOf(contactId.toString()),
            RawContacts._ID + " ASC"
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }

    companion object {
        private const val TAG = "AshuContacts"
    }
}
