package com.chiraglabs.meru.ui.components

import androidx.compose.ui.unit.dp

/** The mic above the New button, measured up from the dock. */
object BottomButtons {
    val Side = 20.dp
    val NewBottom = 16.dp
    val Size = 56.dp
    val Gap = 12.dp
    val MicBottom = NewBottom + Size + Gap
    /** Room under a list, so its last row scrolls clear of both. Undo bars sit here too. */
    val Clear = MicBottom + Size + Gap
}
