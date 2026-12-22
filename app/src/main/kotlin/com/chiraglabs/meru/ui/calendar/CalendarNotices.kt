package com.chiraglabs.meru.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.calendar.Chosen
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.elevation

/** The small calendar before a Google event, in that calendar's own colour. */
@Composable
fun EventMark(color: Int, size: Dp = 12.dp) {
    val scheme = MaterialTheme.colorScheme
    val hue = Color(readable(color, scheme.surfaceContainerHighest.toArgb(), scheme.onSurface.toArgb()))
    Box(Modifier.size(size).drawBehind {
        val u = this.size.width / 12f
        val corner = CornerRadius(2.5f * u)
        drawRoundRect(hue, Offset(u, u), Size(10 * u, 10 * u), corner, Stroke(1.8f * u))
        drawRoundRect(hue, Offset(u, u), Size(10 * u, 4 * u), corner)
        drawRect(hue, Offset(u, 3 * u), Size(10 * u, 2 * u))
    })
}

/** The offer, or what's wrong with the calendars, under the buttons in Day, Week and Month. */
@Composable
fun CalendarNotice(read: CalendarRead, chosen: Chosen, stretch: String, freeTime: Boolean = false, onConnect: () -> Unit, onNotNow: () -> Unit, onStop: () -> Unit, onRetry: () -> Unit) {
    when {
        read.access == Access.OFF -> Notice(
            "Meru can’t read your calendars", "Access was turned off, so meetings aren’t shown.",
            primary = "Turn on" to onConnect, secondary = "Stop showing" to onStop,
        )
        read.missing.isNotEmpty() -> Notice(
            missingWords(read.missing), "$stretch may be missing meetings" + if (freeTime) ", so free time is hidden." else ".",
            primary = "Try again" to if (read.gone) onConnect else onRetry,
        )
        chosen.calendars.isEmpty() && !chosen.offerClosed -> Notice(
            "See Google Calendar here", "Your meetings beside your habits and tasks. Meru only reads them and keeps no copy.",
            primary = "Choose calendars" to onConnect, onNotNow = onNotNow,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Notice(title: String, words: String, primary: Pair<String, () -> Unit>, secondary: Pair<String, () -> Unit>? = null, onNotNow: (() -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).fillMaxWidth().elevation(Elevation.E1, shape).clip(shape).background(scheme.surface)
            .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
    ) {
        Box(Modifier.padding(top = 2.dp)) { EventMark(scheme.onSurfaceVariant.toArgb(), 18.dp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), modifier = Modifier.semantics { heading() })
            Text(words, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp), color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton(primary.first, filled = true, onClick = primary.second)
                secondary?.let { SmallButton(it.first, filled = false, onClick = it.second) }
            }
        }
        if (onNotNow != null) {
            IconButton(onNotNow, Modifier.offset(y = (-10).dp).size(44.dp)) { Icon(Icons.Rounded.Close, "Not now", Modifier.size(18.dp), tint = scheme.onSurfaceVariant) }
        }
    }
}

/** A button inside a card: ink, or outlined for the other choice. */
@Composable
fun SmallButton(label: String, filled: Boolean, height: Dp = 44.dp, radius: Dp = 15.dp, side: Dp = if (filled) 18.dp else 16.dp, size: Float = 13.5f, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(radius)
    Box(
        Modifier.heightIn(min = height).clip(shape)
            .then(if (filled) Modifier.background(scheme.primary) else Modifier.border(1.dp, scheme.outline, shape))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = side, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = size.sp, fontWeight = FontWeight.ExtraBold), color = if (filled) scheme.onPrimary else scheme.onSurface)
    }
}
