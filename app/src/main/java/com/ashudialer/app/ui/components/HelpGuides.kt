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
package com.ashudialer.app.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ashudialer.app.telecom.OemPermissionHelper

/** Where the apps and settings that the guides talk about can be opened. */
object HelpLinks {
    const val GOOGLE_TTS_PACKAGE = "com.google.android.tts"
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    const val SHIZUKU_GITHUB = "https://github.com/RikkaApps/Shizuku/releases/latest"
    const val SHIZUKU_GUIDE = "https://shizuku.rikka.app/guide/setup/"

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        false
    }

    fun openUrl(context: Context, url: String) {
        if (!start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))) {
            Toast.makeText(context, "No app can open this link", Toast.LENGTH_SHORT).show()
        }
    }

    /** The Play Store page of an app (the Play Store app if there is one, the web page otherwise). */
    fun openStore(context: Context, packageName: String) {
        if (!start(context, Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")))) {
            openUrl(context, "https://play.google.com/store/apps/details?id=$packageName")
        }
    }

    fun openDefaultApps(context: Context) {
        if (!OemPermissionHelper.openDefaultAppsSettings(context) &&
            !start(context, Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        ) {
            start(context, Intent(Settings.ACTION_SETTINGS))
        }
    }

    fun openTtsSettings(context: Context) {
        if (!start(context, Intent("com.android.settings.TTS_SETTINGS"))) start(context, Intent(Settings.ACTION_SETTINGS))
    }

    fun openNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        if (!start(context, intent)) openAppInfo(context)
    }

    fun openAppInfo(context: Context) {
        start(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
    }
}

enum class GuideTopic { DEFAULT_APP, VOICE, RECORDING, POPUP, VOICEMAIL }

private class GuideAction(val label: String, val run: (Context) -> Unit)

private class Guide(
    val topic: GuideTopic,
    val title: String,
    val problem: String,
    val steps: List<String>,
    val actions: List<GuideAction>
)

private val GUIDES: List<Guide> = listOf(
    Guide(
        GuideTopic.DEFAULT_APP,
        "Make Ashu Dialer your phone app",
        "Calls, call recording and voicemail only work when Ashu Dialer is the default phone app.",
        listOf(
            "Tap the button below to open the default apps settings.",
            "Choose \"Phone app\" (or \"Dialer app\").",
            "Select Ashu Dialer, then confirm."
        ),
        listOf(GuideAction("Open default apps") { HelpLinks.openDefaultApps(it) })
    ),
    Guide(
        GuideTopic.VOICE,
        "The voicemail voice does not speak",
        "\"No voice could speak\" means this phone has no working text-to-speech engine for the greeting.",
        listOf(
            "Install \"Speech Recognition & Synthesis\" (Speech Services by Google) from the Play Store.",
            "Open Settings > Text-to-speech output and choose it as the preferred engine.",
            "Come back and tap a voice model again.",
            "No engine at all? Record your own greeting under \"My own voice\": it needs none."
        ),
        listOf(
            GuideAction("Install Speech Services (Play Store)") { HelpLinks.openStore(it, HelpLinks.GOOGLE_TTS_PACKAGE) },
            GuideAction("Open TTS settings") { HelpLinks.openTtsSettings(it) }
        )
    ),
    Guide(
        GuideTopic.RECORDING,
        "Call recording does not start",
        "Recording needs one of two helpers: the Ashu module (root) or Shizuku (no root).",
        listOf(
            "Rooted: flash AshuDialer-Module.zip in KernelSU / APatch / Magisk and reboot. Nothing else is needed.",
            "Not rooted: install Shizuku, start it (Wireless debugging) and allow Ashu Dialer inside Shizuku.",
            "Then open Call recording setup: every step turns green when it is done.",
            "Shizuku stops after a reboot unless you start it again."
        ),
        listOf(
            GuideAction("Get Shizuku (Play Store)") { HelpLinks.openStore(it, HelpLinks.SHIZUKU_PACKAGE) },
            GuideAction("Shizuku on GitHub") { HelpLinks.openUrl(it, HelpLinks.SHIZUKU_GITHUB) },
            GuideAction("Shizuku setup guide") { HelpLinks.openUrl(it, HelpLinks.SHIZUKU_GUIDE) }
        )
    ),
    Guide(
        GuideTopic.POPUP,
        "Incoming call does not pop up or is silent",
        "Xiaomi HyperOS / MIUI hide call banners and ringtones of other apps until you allow them.",
        listOf(
            "Open the notification settings, choose \"Incoming calls\" and turn ON floating (pop-up) notifications and the lock screen.",
            "Open the permissions page and allow \"Display pop-up windows while running in the background\" and \"Show on lock screen\".",
            "Open app info > Battery saver and choose \"No restrictions\"; also allow Autostart."
        ),
        listOf(
            GuideAction("Open notification settings") { HelpLinks.openNotificationSettings(it) },
            GuideAction("Open Xiaomi permissions") {
                if (!OemPermissionHelper.openMiuiPermissionEditor(it)) HelpLinks.openAppInfo(it)
            },
            GuideAction("Open app info") { HelpLinks.openAppInfo(it) }
        )
    ),
    Guide(
        GuideTopic.VOICEMAIL,
        "Voicemail does not answer",
        "The answering machine answers only when it is switched on and the phone can record the caller.",
        listOf(
            "Open Voicemail > Setup and turn the answering machine ON.",
            "Choose how long to wait before it answers.",
            "For a SILENT voicemail use the module (root) or Shizuku (no root). Without them the caller is heard on the loudspeaker.",
            "Allow the microphone and phone permissions for Ashu Dialer."
        ),
        listOf(GuideAction("Open app permissions") { HelpLinks.openAppInfo(it) })
    )
)

/** The colours a guide list is drawn in (a screen and a dialog use different surfaces). */
class GuideColors(val text: Color, val muted: Color, val card: Color, val accent: Color)

@Composable
fun GuideCards(colors: GuideColors, modifier: Modifier = Modifier, initiallyOpen: GuideTopic? = null) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(initiallyOpen) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GUIDES.forEach { guide ->
            val expanded = open == guide.topic
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.card)
                    .clickable { open = if (expanded) null else guide.topic }
                    .padding(14.dp)
            ) {
                Text(guide.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = colors.text)
                if (expanded) {
                    Spacer(Modifier.height(6.dp))
                    Text(guide.problem, fontSize = 13.sp, lineHeight = 18.sp, color = colors.muted)
                    Spacer(Modifier.height(8.dp))
                    guide.steps.forEachIndexed { index, step ->
                        Text(
                            "${index + 1}.  $step",
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            color = colors.text,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    guide.actions.forEach { action ->
                        TextButton(onClick = { action.run(context) }) {
                            Text(action.label, color = colors.accent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/** The guides in a dialog, with [topic] already open. Shown when something the phone must be set up for fails. */
@Composable
fun HelpGuidesDialog(topic: GuideTopic?, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Help & guides") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GuideCards(
                    colors = GuideColors(scheme.onSurface, scheme.onSurfaceVariant, scheme.surfaceVariant, scheme.primary),
                    initiallyOpen = topic
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
