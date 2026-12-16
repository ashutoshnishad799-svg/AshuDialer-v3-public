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

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Same blue and the same light / dark look as Ashu Dialer. */
@Composable
fun AshuContactsTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) {
        darkColorScheme(
            primary = Color(0xFF8AA8FF),
            onPrimary = Color(0xFF0D1017),
            primaryContainer = Color(0xFF26325E),
            onPrimaryContainer = Color(0xFFDFE7FF),
            background = Color(0xFF0D1017),
            onBackground = Color(0xFFEEF1F8),
            surface = Color(0xFF171B25),
            onSurface = Color(0xFFEEF1F8),
            surfaceVariant = Color(0xFF202635),
            onSurfaceVariant = Color(0xFF9AA4B8),
            error = Color(0xFFFF7A85)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF3D6BF2),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFDFE7FF),
            onPrimaryContainer = Color(0xFF11141C),
            background = Color(0xFFF4F6FB),
            onBackground = Color(0xFF11141C),
            surface = Color.White,
            onSurface = Color(0xFF11141C),
            surfaceVariant = Color(0xFFEEF1F8),
            onSurfaceVariant = Color(0xFF5B6475),
            error = Color(0xFFD92D3A)
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
