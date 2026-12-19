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
package com.ashudialer.app.appcalls

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.provider.Settings

/**
 * "Module mode". When the Ashu Dialer module (Magisk / KernelSU / APatch zip) is flashed, this app is installed as a
 * privileged system app and Android grants it permissions an ordinary app can never get:
 *
 *  - CAPTURE_AUDIO_OUTPUT: record the real phone call (both voices, or only the caller) straight from the call stream,
 *    with no Shizuku, no speakerphone and nothing the other side can hear;
 *  - MODIFY_AUDIO_ROUTING / CALL_AUDIO_INTERCEPTION: play sound INTO the call, so the answering machine's greeting
 *    reaches the caller directly and the person never has to hear the caller on the loudspeaker.
 *
 * Nothing here ever fails when the module is not installed: every check simply says "no" and the app keeps working the
 * way it always did (Shizuku recording, basic loudspeaker answering machine).
 *
 * The module's Web UI can also switch each part off. It does so through global settings (written by root with
 * `settings put global ...`), which this object reads: a missing value means "on".
 */
object PrivilegedAudio {

    const val PERM_CAPTURE_AUDIO_OUTPUT = "android.permission.CAPTURE_AUDIO_OUTPUT"
    const val PERM_MODIFY_AUDIO_ROUTING = "android.permission.MODIFY_AUDIO_ROUTING"
    const val PERM_CALL_AUDIO_INTERCEPTION = "android.permission.CALL_AUDIO_INTERCEPTION"
    const val PERM_CAPTURE_VOICE_COMMUNICATION_OUTPUT = "android.permission.CAPTURE_VOICE_COMMUNICATION_OUTPUT"

    /** Global settings written by the module's Web UI. 1 = on (default), 0 = off. */
    const val SWITCH_ALL = "ashu_module_enabled"
    const val SWITCH_RECORDING = "ashu_module_recording"
    const val SWITCH_VOICEMAIL = "ashu_module_voicemail"

    /** 1 = mute the microphone while the greeting plays into the call (default 0). */
    const val SWITCH_MUTE_MIC = "ashu_module_vm_mute_mic"

    private fun granted(context: Context, permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun hasCaptureAudioOutput(context: Context): Boolean = granted(context, PERM_CAPTURE_AUDIO_OUTPUT)

    fun hasAudioRouting(context: Context): Boolean =
        granted(context, PERM_MODIFY_AUDIO_ROUTING) || granted(context, PERM_CALL_AUDIO_INTERCEPTION)

    /** True when this copy of the app lives in the system partition (the module put it there). */
    fun isSystemApp(context: Context): Boolean =
        (context.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
            (context.applicationInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

    /** A module switch from the Web UI. A missing or unreadable value counts as ON. */
    fun switchOn(context: Context, key: String, default: Boolean = true): Boolean = try {
        Settings.Global.getInt(context.contentResolver, key, if (default) 1 else 0) != 0
    } catch (e: Exception) {
        default
    }

    /** The module is installed (the system permission is granted) and has not been switched off. */
    fun moduleActive(context: Context): Boolean =
        hasCaptureAudioOutput(context) && switchOn(context, SWITCH_ALL)

    /** Call recording straight from the call stream (no Shizuku). */
    fun canRecordCalls(context: Context): Boolean =
        moduleActive(context) && switchOn(context, SWITCH_RECORDING)

    /** The telephony "transmit" output: sound played to it is sent to the other person on the call. */
    fun findTelephonyTxDevice(context: Context): AudioDeviceInfo? = try {
        val audio = context.getSystemService(AudioManager::class.java)
        audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull { it.type == AudioDeviceInfo.TYPE_TELEPHONY }
    } catch (e: Exception) {
        null
    }

    /**
     * A real answering machine: the module is active, voicemail is not switched off in the Web UI, the app may route
     * audio, and the phone exposes a telephony transmit output.
     */
    fun canAnswerForReal(context: Context): Boolean =
        moduleActive(context) &&
            switchOn(context, SWITCH_VOICEMAIL) &&
            hasAudioRouting(context) &&
            findTelephonyTxDevice(context) != null

    /** One short human-readable line for each part, for the app's status cards and the diagnostics log. */
    fun describe(context: Context): String = buildString {
        append("module: ").append(if (hasCaptureAudioOutput(context)) "installed" else "not installed").append('\n')
        append("system app: ").append(isSystemApp(context)).append('\n')
        append("CAPTURE_AUDIO_OUTPUT: ").append(hasCaptureAudioOutput(context)).append('\n')
        append("MODIFY_AUDIO_ROUTING / CALL_AUDIO_INTERCEPTION: ").append(hasAudioRouting(context)).append('\n')
        append("telephony TX output: ").append(findTelephonyTxDevice(context) != null).append('\n')
        append("switches: all=").append(switchOn(context, SWITCH_ALL))
            .append(" recording=").append(switchOn(context, SWITCH_RECORDING))
            .append(" voicemail=").append(switchOn(context, SWITCH_VOICEMAIL))
    }
}
