package com.chiraglabs.meru.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Ink and Saffron, the redesign palette (Build plan §2). Depth instead of lines:
 * surfaces separate by lift and shade, hairlines only divide rows inside a panel.
 */
object InkSaffron {
    // Surfaces and ink, light
    val Paper = Color(0xFFF5F3EE)
    val Card = Color(0xFFFFFFFF)
    val Settled = Color(0xFFEFECE6)
    val Sunken = Color(0xFFECE9E2)
    val Track = Color(0xFFE6E1D8)
    val Hairline = Color(0xFFF1EEE8)
    val Ink = Color(0xFF1A1814)
    val Ink2 = Color(0xFF5F5B53)
    val Ink3 = Color(0xFF8E897F)
    val SwitchOff = Color(0xFFCFC9BD)

    // Surfaces and ink, dark: same roles, lifted by light
    val PaperDark = Color(0xFF121110)
    val CardDark = Color(0xFF1F1C19)
    val LiftedDark = Color(0xFF2B2722)
    val SettledDark = Color(0xFF171513)
    val TrackDark = Color(0xFF34302A)
    val HairlineDark = Color(0xFF2A2723)
    val InkDark = Color(0xFFEEEAE3)
    val Ink2Dark = Color(0xFFA8A298)
    val Ink3Dark = Color(0xFF6E685E)

    // Saffron and status
    val Saffron = Color(0xFFE8891A)
    val SaffronDeep = Color(0xFFC66B08)
    val SaffronText = Color(0xFF8A4B00)
    val SaffronLight = Color(0xFFF5B25F)
    val SaffronNowDark = Color(0xFFF0A040)
    val SaffronWash = Color(0xFFFCEBD3)
    val SaffronWashDark = Color(0xFF3A2A16)
    val Overdue = Color(0xFFD3291F)
    /** Hanging up, the one other use of this red. */
    val CallEnd = Overdue
    val Danger = Color(0xFFB42F22)
    val DangerDark = Color(0xFFF08A7C)
    val Kept = Color(0xFF15632F)
    val KeptDark = Color(0xFF82CB92)
}

val SystemScrim = Color(0x66000000)
