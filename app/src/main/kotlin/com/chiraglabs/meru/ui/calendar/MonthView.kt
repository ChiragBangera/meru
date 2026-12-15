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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.ui.theme.Roles
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

private val ChipShape = RoundedCornerShape(3.dp)

/**
 * Month (board Month A): Monday-first weeks. Every day lists everything on
 * it, earliest first, as small named labels in the same looks as Day and
 * Week; a day grows to fit, nothing hides behind "+2". Tap a day to open it.
 */
@Composable
fun MonthView(
    ui: CalendarMonthUi,
    scroll: ScrollState,
    onOpenDay: (Long) -> Unit,
) {
    val line = CalColors.hourLine
    Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
        CalendarKey(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp))
        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(horizontal = 8.dp).fillMaxWidth()) {
            DayOfWeek.entries.forEach { d ->
                Text(
                    d.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    color = Roles.ink3,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).padding(bottom = 4.dp),
                )
            }
        }
        Column(
            Modifier
                .padding(horizontal = 8.dp)
                .fillMaxWidth()
                .drawBehind {
                    drawRect(line, size = Size(size.width, 1.dp.toPx()))
                    drawRect(line, size = Size(1.dp.toPx(), size.height))
                },
        ) {
            ui.cells.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    week.forEach { c -> MonthCellView(c, Modifier.weight(1f).fillMaxHeight(), onOpenDay) }
                }
            }
        }
        Spacer(Modifier.height(120.dp))
    }
}

@Composable
private fun MonthCellView(c: MonthCell, modifier: Modifier, onOpenDay: (Long) -> Unit) {
    val line = CalColors.hourLine
    val ink = MaterialTheme.colorScheme.onSurface
    val cellLine = Modifier.drawBehind {
        val w = 1.dp.toPx()
        drawRect(line, Offset(size.width - w, 0f), Size(w, size.height))
        drawRect(line, Offset(0f, size.height - w), Size(size.width, w))
    }
    if (!c.inMonth) {
        Box(modifier.heightIn(min = 72.dp).then(cellLine).padding(3.dp)) {
            Text(c.number.toString(), style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold), color = CalColors.missed, modifier = Modifier.padding(start = 5.dp, top = 2.dp))
        }
        return
    }
    val label = CalendarModel.dayLabel(c.day) + (if (c.today) ", today" else "") + ". " +
        (if (c.items.isEmpty()) "Nothing planned" else c.items.joinToString(", ") { it.title }) + ". Open day"
    Column(
        modifier
            .heightIn(min = 72.dp)
            .background(if (c.today) MaterialTheme.colorScheme.surface else Color.Transparent)
            .then(cellLine)
            .clickable(role = Role.Button, onClick = { onOpenDay(c.day) })
            .semantics(mergeDescendants = true) { contentDescription = label }
            .padding(start = 2.dp, end = 3.dp, top = 3.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            Modifier.padding(bottom = 1.dp).size(20.dp).clip(CircleShape).background(if (c.today) Roles.now else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                c.number.toString(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold),
                color = when {
                    c.today -> Color.White
                    c.past -> ink
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        c.items.forEach { MonthChip(it) }
    }
}

@Composable
private fun MonthChip(item: CalItem) {
    val paint = itemPaint(item.look, item.habit)
    val border = paint.border
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 14.dp)
            .clip(ChipShape)
            .background(paint.fill)
            .then(if (border != null) Modifier.border(1.dp, border, ChipShape) else Modifier)
            .padding(horizontal = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (item.task != null) ItemMark(item.look, null, paint, size = 6.dp)
        Text(
            item.title,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, lineHeight = 10.sp, fontWeight = FontWeight.ExtraBold),
            color = paint.ink,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}
