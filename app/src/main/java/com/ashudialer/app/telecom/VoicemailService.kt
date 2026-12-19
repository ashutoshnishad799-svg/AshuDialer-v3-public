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

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * A tiny foreground service that exists only while the answering machine is taking a call. Android lets an app use the
 * microphone from the background only while it has a foreground service of the "microphone" kind, so this is what keeps
 * the caller's message from being recorded as silence.
 *
 * Starting it is best-effort: if the phone refuses, the answering machine carries on without it.
 */
class VoicemailService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val notice = VoicemailNotifications.buildSessionNotice(this)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(VoicemailNotifications.SESSION_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(VoicemailNotifications.SESSION_ID, notice)
            }
        } catch (e: Exception) {
            Log.w(TAG, "The answering-machine service could not go to the foreground", e)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val TAG = "VoicemailService"

        fun start(context: Context): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, VoicemailService::class.java))
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not start the answering-machine service", e)
            false
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, VoicemailService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "Could not stop the answering-machine service", e)
            }
        }
    }
}
