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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.calendar.CalendarChoices
import com.chiraglabs.meru.calendar.CalendarEditor
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.calendar.Chosen
import com.chiraglabs.meru.calendar.Sleep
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

/** The offer, or what's wrong with the calendars, under the buttons in Day, Week and Month. [onWithout]: a plan can be made anyway. */
@Composable
fun CalendarNotice(read: CalendarRead, chosen: Chosen, stretch: String, editor: CalendarEditor, choices: CalendarChoices, freeTime: Boolean = false, news: List<CalendarSource> = emptyList(), onNew: () -> Unit = {}, onConnect: () -> Unit, onRetry: () -> Unit, onWithout: (() -> Unit)? = null) {
    val context = LocalContext.current
    // Calendars the phone wouldn't turn sync on for, until that's closed or they're on after all.
    var refused by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val startSync = rememberStartSync(editor) { refused = it; onRetry() }
    val notice = (if (onWithout != null) blindNotice(read, chosen, refused) else noticeOf(read, chosen, stretch, freeTime, refused, news)) ?: return
    val these = read.asleep.filter { it.state == Sleep.OFF }.map { it.key }
    fun act(act: NoticeAct) {
        when (act) {
            NoticeAct.CONNECT -> onConnect()
            NoticeAct.RETRY -> onRetry()
            NoticeAct.STOP_ALL -> choices.save(emptyList())
            NoticeAct.STOP_THESE -> choices.save(chosen.calendars.filter { it.key !in these })
            NoticeAct.SYNC -> startSync(these)
            NoticeAct.ANDROID -> context.openSyncSettings()
            NoticeAct.GOOGLE -> context.openCalendarAt(System.currentTimeMillis())
            NoticeAct.CLOSE_OFFER -> choices.closeOffer()
            NoticeAct.SHOW_NEW -> onNew()
            NoticeAct.CLOSE_NEW -> choices.stopExpecting()
            NoticeAct.CLOSE_REFUSED -> refused = emptyList()
            NoticeAct.WITHOUT -> onWithout?.invoke()
            NoticeAct.CLOSE_WAIT -> { read.asleep.filter { it.state == Sleep.NOTHING }.forEach { choices.arrived(it.key) }; onRetry() }
        }
    }
    Notice(notice, ::act)
}

@Composable
private fun Notice(notice: NoticeWords, act: (NoticeAct) -> Unit) = NoticeCard(
    notice.title, notice.words, notice.color,
    primary = notice.primary?.let { (what, label) -> label to { act(what) } },
    secondary = notice.secondary?.let { (what, label) -> label to { act(what) } },
    close = notice.close?.let { what -> (if (what == NoticeAct.CLOSE_OFFER || what == NoticeAct.CLOSE_NEW) "Not now" else "Close") to { act(what) } },
)

/** A card about the calendar: what is going on, and what can be done about it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoticeCard(title: String, words: String, color: Int?, primary: Pair<String, () -> Unit>?, secondary: Pair<String, () -> Unit>?, modifier: Modifier = Modifier, close: Pair<String, () -> Unit>? = null) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).fillMaxWidth().elevation(Elevation.E1, shape).clip(shape).background(scheme.surface)
            .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
    ) {
        Box(Modifier.padding(top = 2.dp)) { EventMark(color ?: scheme.onSurfaceVariant.toArgb(), 18.dp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), modifier = Modifier.semantics { heading() })
            Text(words, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp), color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            if (primary != null || secondary != null) FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                primary?.let { (label, go) -> SmallButton(label, filled = true, onClick = go) }
                secondary?.let { (label, go) -> SmallButton(label, filled = false, onClick = go) }
            }
        }
        close?.let { (label, go) ->
            IconButton(go, Modifier.offset(y = (-10).dp).size(44.dp)) { Icon(Icons.Rounded.Close, label, Modifier.size(18.dp), tint = scheme.onSurfaceVariant) }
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
