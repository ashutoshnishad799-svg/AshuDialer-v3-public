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

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.ashudialer.app.MainActivity
import com.ashudialer.app.R
import com.ashudialer.app.data.VoicemailMessage

/** Notifications for the answering machine. */
object VoicemailNotifications {

    private const val TAG = "VoicemailNotifications"

    /** "New voicemail" alerts. */
    const val CHANNEL_NEW_MESSAGE = "voicemail_new_message_channel"

    /** The quiet notice shown while the answering machine is taking a call. */
    const val CHANNEL_SESSION = "voicemail_session_channel"

    private const val NEW_MESSAGE_ID = 7010
    const val SESSION_ID = 7011

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_NEW_MESSAGE, "Voicemail", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Tells you when a caller left a message on the answering machine"
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                }
            )
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_SESSION, "Answering machine", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shown while the answering machine is taking a call"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                }
            )
        } catch (e: Exception) {
            Log.w(TAG, "Could not create the voicemail notification channels", e)
        }
    }

    /** The notice that must stay up while the answering machine is recording (a foreground-service requirement). */
    fun buildSessionNotice(context: Context): Notification {
        ensureChannels(context)
        val open = PendingIntent.getActivity(
            context, SESSION_ID,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_SESSION)
            .setSmallIcon(R.drawable.ic_voicemail_notification)
            .setContentTitle("Answering machine")
            .setContentText("Taking a message from a caller")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(open)
            .build()
    }

    /** "New voicemail from Rahul - 0:23". Tapping it opens the Voicemail screen. */
    fun showNewMessage(context: Context, message: VoicemailMessage, unreadCount: Int) {
        try {
            ensureChannels(context)
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return

            val open = PendingIntent.getActivity(
                context, NEW_MESSAGE_ID,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MainActivity.EXTRA_OPEN_VOICEMAIL, true)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val who = message.name.ifBlank { message.number }.ifBlank { "an unknown caller" }
            val title = if (unreadCount > 1) "$unreadCount new voicemails" else "New voicemail from $who"
            val text = if (unreadCount > 1) "Latest from $who - tap to listen" else "${formatLength(message.durationMs)} - tap to listen"

            val builder = NotificationCompat.Builder(context, CHANNEL_NEW_MESSAGE)
                .setSmallIcon(R.drawable.ic_voicemail_notification)
                .setColor(0xFF2F80ED.toInt())
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis())
                .setContentIntent(open)
                .setNumber(unreadCount)

            val number = message.number
            if (number.isNotBlank() && number != "Unknown") {
                val callBack = PendingIntent.getBroadcast(
                    context, NEW_MESSAGE_ID,
                    Intent(context, CallActionReceiver::class.java).apply {
                        action = CallActionReceiver.ACTION_CALL_BACK
                        putExtra(CallActionReceiver.EXTRA_CALL_BACK_NUMBER, number)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(0, "Call back", callBack)
            }

            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.notify(NEW_MESSAGE_ID, builder.build())
        } catch (e: Exception) {
            Log.w(TAG, "Could not show the voicemail notification", e)
        }
    }

    fun clearNewMessage(context: Context) {
        try {
            context.getSystemService(NotificationManager::class.java)?.cancel(NEW_MESSAGE_ID)
        } catch (_: Exception) {
        }
    }

    /** 83 seconds -> "1:23". */
    fun formatLength(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
    }
}
