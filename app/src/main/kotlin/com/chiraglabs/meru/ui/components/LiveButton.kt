package com.chiraglabs.meru.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.voice.CallFace
import com.chiraglabs.meru.ui.voice.LocalHeaderCall
import com.chiraglabs.meru.ui.voice.callLabel

/** The mic in the header of a page without the bottom one, and the red button during a call. */
@Composable
internal fun LiveButton() {
    val call = LocalHeaderCall.current
    val face = call.face()
    val ends = face == CallFace.END
    val colors = MaterialTheme.colorScheme
    IconButton(onClick = call.tap, modifier = Modifier.size(44.dp)) {
        Box(Modifier.size(34.dp).background(if (ends) InkSaffron.CallEnd else colors.primary, CircleShape), contentAlignment = Alignment.Center) {
            Icon(if (ends) Icons.Rounded.CallEnd else Icons.Rounded.Mic, callLabel(face), Modifier.size(20.dp), tint = if (ends) Color.White else colors.onPrimary)
        }
    }
}
