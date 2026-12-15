package com.chiraglabs.meru.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.chiraglabs.meru.ui.components.AppRow

/**
 * Meru Live, the voice companion, so people know it exists (16 Dec 2026). It is a separate app
 * because it goes online and Meru doesn't. Opens it when installed, else its page on GitHub,
 * where the APK is published (it isn't on Play).
 */
@Composable
internal fun MeruLiveRow() {
    val context = LocalContext.current
    // The dev Meru pairs with the dev Meru Live; both are signed alike only within a build type.
    val pkg = if (context.packageName.endsWith(".dev")) "com.chiraglabs.meru.live.dev" else "com.chiraglabs.meru.live"
    fun installed() = context.packageManager.getLaunchIntentForPackage(pkg) != null
    var has by remember { mutableStateOf(installed()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { has = installed() }
    AppRow(
        title = "Talk to Meru",
        subtitle = "Meru Live: tick, log and add by voice · a separate free app that goes online",
        value = if (has) "Open" else "Get",
        divider = false,
        onClick = {
            val open = context.packageManager.getLaunchIntentForPackage(pkg)
            if (open != null) context.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) else openPage(context)
        },
    )
}

/** Meru has no internet: the page opens in the browser. */
private fun openPage(context: Context) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ChiragBangera/meru/blob/main/live/README.md#get-it"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) { }
}
