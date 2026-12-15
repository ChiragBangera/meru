package com.chiraglabs.meru.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Build plan roles that Material's scheme has no slot for, derived from the
 * active scheme so every preset (Ink, Nord, Gruvbox…) keeps the same shapes:
 *
 *   paper    page                    background
 *   card     raised surfaces         surface
 *   sunken   tracks, controls, wells surfaceContainerHigh
 *   track    progress tracks         surfaceContainerHighest
 *   ink      text, selection         onSurface
 *   ink2     secondary text          onSurfaceVariant
 *   ink3     tertiary, planned marks derived below
 *   now      saffron: live dial, now tertiary
 */
object Roles {
    val ink3: Color
        @Composable @ReadOnlyComposable
        get() = lerp(MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.background, 0.32f)

    /** Saffron, "now": the live dial and the now mark. */
    val now: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.tertiary

    /** The ink glass the dock floats on: ink in light, a lifted warm grey in dark. */
    val dockGlass: Color
        @Composable @ReadOnlyComposable
        get() = if (isDarkScheme) {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f)
        }

    /** Inactive dock icons on the ink glass. */
    val dockIdle: Color
        @Composable @ReadOnlyComposable
        get() = if (isDarkScheme) {
            lerp(MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.background, 0.12f)
        } else {
            lerp(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.onSurface, 0.30f)
        }

    /** Switch track when off: stone. */
    val switchOff: Color
        @Composable @ReadOnlyComposable
        get() = if (isDarkScheme) MaterialTheme.colorScheme.surfaceContainerHighest else InkSaffron.SwitchOff

    /** The sheet grabber. */
    val grabber: Color
        @Composable @ReadOnlyComposable
        get() = if (isDarkScheme) MaterialTheme.colorScheme.surfaceContainerHighest else InkSaffron.SwitchOff

    /** Missed is grey, not red (Foundations · Ledger and signals). */
    val missed: Color
        @Composable @ReadOnlyComposable
        get() = if (isDarkScheme) Color(0xFF4E4840) else Color(0xFFCFC9BD)

    /** Overdue: the Tasks badge only. */
    val overdueBadge: Color get() = InkSaffron.Overdue
}
