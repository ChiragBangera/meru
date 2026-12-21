package com.chiraglabs.meru.ui.calendar

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.isDarkScheme

private val ChipShape = RoundedCornerShape(5.dp)

/**
 * Week (board Week A): seven columns, Monday first. Each lists everything
 * that day in time order (time and full name), today's now line between what
 * is done and what is left, and a dashed + to add on that day. A head opens
 * the day.
 */
@Composable
fun WeekView(
    ui: CalendarWeekUi,
    scroll: ScrollState,
    is24: Boolean,
    onOpenItem: (CalItem) -> Unit,
    onOpenDay: (Long) -> Unit,
    onAddToDay: (Long) -> Unit,
) {
    val line = CalColors.hourLine
    Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
        CalendarKey(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp))
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier
                .padding(horizontal = 8.dp)
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .drawBehind { drawRect(line, size = androidx.compose.ui.geometry.Size(1.dp.toPx(), size.height)) },
        ) {
            ui.columns.forEach { c ->
                WeekColumnView(c, is24, Modifier.weight(1f).fillMaxHeight(), onOpenItem, onOpenDay, onAddToDay)
            }
        }
        // Room above the dock and FAB.
        Spacer(Modifier.height(120.dp))
    }
}

@Composable
private fun WeekColumnView(
    c: WeekColumn,
    is24: Boolean,
    modifier: Modifier,
    onOpenItem: (CalItem) -> Unit,
    onOpenDay: (Long) -> Unit,
    onAddToDay: (Long) -> Unit,
) {
    val line = CalColors.hourLine
    val ink = MaterialTheme.colorScheme.onSurface
    Column(
        modifier
            .background(if (c.today) MaterialTheme.colorScheme.surface else Color.Transparent)
            .drawBehind { drawRect(line, topLeft = androidx.compose.ui.geometry.Offset(size.width - 1.dp.toPx(), 0f), size = androidx.compose.ui.geometry.Size(1.dp.toPx(), size.height)) },
    ) {
        // Head: tap opens the day.
        val label = CalendarModel.dayLabel(c.day) + (if (c.today) ", today" else "") + ", " + c.items.size + " things. Open day"
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = { onOpenDay(c.day) })
                .semantics(mergeDescendants = true) { contentDescription = label }
                .drawBehind { drawRect(line, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - 1.dp.toPx()), size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx())) }
                .padding(top = 4.dp, bottom = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                c.label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                color = if (c.today) (if (isDarkScheme) InkSaffron.SaffronNowDark else InkSaffron.SaffronText) else Roles.ink3,
                maxLines = 1,
            )
            Spacer(Modifier.height(2.dp))
            Box(
                Modifier.size(24.dp).clip(CircleShape).background(if (c.today) Roles.now else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    c.number.toString(),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold),
                    color = when {
                        c.today -> Color.White
                        c.past -> ink
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(c.items.size.toString(), style = MeruMono.kicker.copy(fontSize = 9.sp, letterSpacing = 0.sp), color = Roles.ink3)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            c.items.forEachIndexed { i, item ->
                if (c.nowAt == i) NowLine()
                WeekChip(item, is24) { onOpenItem(item) }
            }
            if (c.nowAt != null && c.nowAt >= c.items.size) NowLine()
            AddSlot(c.day, onAddToDay)
        }
    }
}

@Composable
private fun NowLine() {
    Box(Modifier.padding(vertical = 1.dp).fillMaxWidth().height(2.dp).background(Roles.now).semantics { contentDescription = "Now" })
}

@Composable
private fun WeekChip(item: CalItem, is24: Boolean, onClick: () -> Unit) {
    val paint = itemPaint(item.look, item.habit)
    val time = item.minute?.let { compactClock(it, is24) } ?: "any"
    val state = when (item.look) {
        ItemLook.KEPT -> "kept"
        ItemLook.NOW -> "now"
        ItemLook.PLANNED -> "planned"
        ItemLook.MISSED -> "missed"
        ItemLook.TASK -> "task"
        ItemLook.TASK_DONE -> "task, done"
        ItemLook.OVERDUE -> "task, overdue"
        ItemLook.EVENT -> "event"
    }
    val border = paint.border
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 28.dp)
            .clip(ChipShape)
            .background(paint.fill)
            .then(if (border != null) Modifier.border(1.dp, border, ChipShape) else Modifier)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${item.title}, ${if (item.minute == null) "any time" else time}, $state" }
            .padding(horizontal = 4.dp, vertical = 3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (item.task != null) ItemMark(item.look, null, paint, size = 6.dp)
            Text(time, style = MeruMono.kicker.copy(fontSize = 8.5.sp, lineHeight = 10.sp, letterSpacing = 0.sp), color = paint.ink2, maxLines = 1)
        }
        Text(
            item.title,
            // Long names hyphenate ("Medita-tion") rather than split anywhere.
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                hyphens = androidx.compose.ui.text.style.Hyphens.Auto,
                lineBreak = androidx.compose.ui.text.style.LineBreak.Paragraph,
            ),
            color = paint.ink,
        )
    }
}

/** The dashed + at the foot of a column: add on that day. */
@Composable
private fun AddSlot(day: Long, onAddToDay: (Long) -> Unit) {
    val dash = MaterialTheme.colorScheme.outline
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .clip(shape)
            .drawBehind {
                drawRoundRect(
                    dash,
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                    cornerRadius = CornerRadius(6.dp.toPx()),
                )
            }
            .clickable(role = Role.Button, onClickLabel = "Add on " + CalendarModel.dayLabel(day), onClick = { onAddToDay(day) }),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Add, "Add on " + CalendarModel.dayLabel(day), tint = Roles.ink3, modifier = Modifier.size(14.dp))
    }
}

/** "9a", "6:45a", "9p" on 12-hour phones; "09:00" on 24-hour ones. Week and Month columns are narrow. */
fun compactClock(minute: Int, is24: Boolean): String {
    val m = Math.floorMod(minute, 24 * 60)
    val h = m / 60
    val mm = m % 60
    if (is24) return h.toString().padStart(2, '0') + ":" + mm.toString().padStart(2, '0')
    val h12 = if (h % 12 == 0) 12 else h % 12
    return h12.toString() + (if (mm != 0) ":" + mm.toString().padStart(2, '0') else "") + if (h < 12) "a" else "p"
}
