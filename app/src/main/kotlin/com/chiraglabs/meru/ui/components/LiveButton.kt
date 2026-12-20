package com.chiraglabs.meru.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.ui.voice.LocalVoiceTap

/** The mic in a page's header: it opens into the voice card right there. */
@Composable
internal fun LiveButton() {
    val tap = LocalVoiceTap.current
    val colors = MaterialTheme.colorScheme
    var middle by remember { mutableStateOf<Offset?>(null) }
    IconButton(
        onClick = { tap(middle) },
        modifier = Modifier.size(44.dp).onGloballyPositioned { middle = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f) },
    ) {
        Box(Modifier.size(34.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Mic, "Talk to Meru", Modifier.size(20.dp), tint = colors.onPrimary)
        }
    }
}
