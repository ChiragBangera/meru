package com.chiraglabs.meru.ui.settings

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.chiraglabs.meru.ui.components.AppRow

/**
 * Meru Live, the voice companion, is part of Meru (17 Dec 2026). It's off until the user opens
 * it and adds their own key; only then does anything go online. This row opens it.
 */
@Composable
internal fun MeruLiveRow() {
    val context = LocalContext.current
    AppRow(
        title = "Talk to Meru",
        subtitle = "Meru Live: tick, log, add and ask by voice · goes online only when you use it",
        value = "Open",
        divider = false,
        onClick = {
            context.startActivity(Intent(context, com.chiraglabs.meru.live.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        },
    )
}
