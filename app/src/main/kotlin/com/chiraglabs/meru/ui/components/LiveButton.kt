package com.chiraglabs.meru.ui.components

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.live.LiveWidget

/** Same explicit user gesture and setup path as the private home-screen widget entry. */
internal fun Context.openMeruLive() {
    startActivity(Intent(LiveWidget.TALK)
        .setComponent(ComponentName(this, "com.chiraglabs.meru.live.WidgetEntry"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
}

@Composable
internal fun LiveButton() {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    IconButton(onClick = { context.openMeruLive() }, modifier = Modifier.size(44.dp)) {
        androidx.compose.foundation.layout.Box(
            Modifier.size(34.dp).background(colors.primary, CircleShape),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) {
            Icon(Icons.Rounded.Mic, "Talk to Meru Live", Modifier.size(20.dp), tint = colors.onPrimary)
        }
    }
}
