package com.chiraglabs.meru.ui.calendar

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.ui.components.AppPanel
import com.chiraglabs.meru.ui.components.BottomButtons
import com.chiraglabs.meru.ui.habits.CappedFont
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.habitAccent
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.launch

private val ChipShape = RoundedCornerShape(4.dp)
private val CELL = 90.dp

/** From a cell's top to its first line: the ring and its number. */
private val CELL_HEAD = 36.dp
private val CELL_LINE = 17.dp

/**
 * Month (board Month): Monday-first weeks. A ring around the number says how
 * the day's habits went; tasks and events have chips, long events bars, and
 * "+2" counts what doesn't fit. Tapping a day lists all of it underneath.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MonthView(
    ui: CalendarMonthUi,
    scroll: ScrollState,
    is24: Boolean,
    selected: Long,
    onSelect: (Long) -> Unit,
    onOpenDay: (Long) -> Unit,
    onOpenItem: (CalItem) -> Unit,
    top: @Composable () -> Unit,
    bar: @Composable () -> Unit,
    layers: @Composable () -> Unit,
) {
    val line = CalColors.hourLine
    val list = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    TuckingPage(scroll, top, bar) {
        layers()
        Spacer(Modifier.height(6.dp))
        // Seven columns leave no room to grow: the list below carries the large text.
        CappedFont {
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
                ui.cells.chunked(7).forEachIndexed { w, week ->
                    val bars = ui.bars.getOrNull(w).orEmpty()
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val column = maxWidth / 7
                        Row(Modifier.fillMaxWidth()) {
                            week.forEachIndexed { i, c ->
                                MonthCellView(c, bars.filter { i in it.from..it.to }, c.inMonth && c.day == selected, Modifier.weight(1f).height(CELL)) {
                                    onSelect(c.day)
                                    if (c.inMonth) scope.launch { list.bringIntoView() }
                                }
                            }
                        }
                        bars.filter { it.row < CELL_BARS }.forEach { b ->
                            LongBar(
                                b, 8.5f, 7.dp, 5.dp, 4.dp,
                                Modifier.offset(x = column * b.from + 2.dp, y = CELL_HEAD + CELL_LINE * b.row).width(column * (b.to - b.from + 1) - 4.dp).height(15.dp).clearAndSetSemantics {},
                                onClick = null,
                            )
                        }
                    }
                }
            }
        }
        ui.cells.firstOrNull { it.inMonth && it.day == selected }?.let { c ->
            DayList(c, is24, Modifier.bringIntoViewRequester(list).padding(top = 16.dp), onOpenDay, onOpenItem)
        }
        Spacer(Modifier.height(BottomButtons.Clear))
    }
}

@Composable
private fun MonthCellView(c: MonthCell, bars: List<EventBar>, selected: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val line = CalColors.hourLine
    val chips = c.items.chips
    val rows = if (c.inMonth) cellRows(bars.map { it.row }, chips.size) else CellRows(0, 0, 0)
    val habits = c.items.filter { it.habit != null }
    val label = CalendarModel.dayLabel(c.day) + (if (c.today) ", today" else "") + (if (selected) ", shown below" else "") + ". " +
        (listOfNotNull(if (habits.isEmpty()) null else "${habits.size} habits, " + habitWords(habits).lowercase()) + c.items.filter { it.habit == null }.map { it.title }).ifEmpty { listOf("Nothing planned") }.joinToString(", ")
    Box(
        modifier
            .drawBehind {
                val w = 1.dp.toPx()
                drawRect(line, Offset(size.width - w, 0f), Size(w, size.height))
                drawRect(line, Offset(0f, size.height - w), Size(size.width, w))
            }
            .then(if (selected) Modifier.clip(RoundedCornerShape(8.dp)).background(scheme.surface).border(1.5.dp, scheme.onSurface, RoundedCornerShape(8.dp)) else Modifier)
            .clickable(role = Role.Button, onClickLabel = if (c.inMonth) "List this day below" else "Go to that month", onClick = onSelect)
            .semantics(mergeDescendants = true) { contentDescription = label },
    ) {
        Box(Modifier.align(Alignment.TopCenter).padding(top = 3.dp).size(30.dp), contentAlignment = Alignment.Center) {
            if (c.inMonth && c.arcs.isNotEmpty()) DayRing(c.arcs, 30.dp, 2.6.dp, radius = 12.5f / 15f, gap = 2.64f)
            if (c.today) Box(Modifier.size(20.dp).clip(CircleShape).background(Roles.now))
            Text(
                c.number.toString(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.ExtraBold),
                color = if (!c.inMonth) Roles.ink3 else if (c.today) Color.White else scheme.onSurface,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        Column(Modifier.padding(start = 2.dp, end = 3.dp, top = CELL_HEAD + CELL_LINE * rows.barLines).clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            chips.take(rows.chips).forEach { MonthChip(it) }
            if (rows.more > 0) Text("+${rows.more}", style = MeruMono.kicker.copy(fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp), color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 3.dp))
        }
    }
}

@Composable
private fun MonthChip(item: CalItem) {
    val paint = itemPaint(item.look, item.habit)
    val border = paint.border
    Row(
        Modifier
            .fillMaxWidth()
            .height(15.dp)
            .clip(ChipShape)
            .background(paint.fill)
            .then(if (border != null) Modifier.border(1.dp, border, ChipShape) else Modifier)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ItemMark(item.look, null, paint, size = if (item.event != null) 7.dp else 6.dp, event = item.event)
        Text(
            item.title,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, lineHeight = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.sp),
            color = paint.ink,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

/** Everything on the day tapped in the month, and the way into it. */
@Composable
private fun DayList(c: MonthCell, is24: Boolean, modifier: Modifier, onOpenDay: (Long) -> Unit, onOpenItem: (CalItem) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val zone = ZoneId.systemDefault()
    val date = CalendarModel.localDate(c.day)
    val habits = c.items.filter { it.habit != null }
    // All-day things first, as in Day.
    val others = c.items.filter { it.habit == null }.sortedBy { if (it.event?.long == true) 0 else 1 }
    AppPanel(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(CalendarModel.longDate(c.day), style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), modifier = Modifier.weight(1f).semantics { heading() })
            Row(
                Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onOpenDay(c.day) }.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text("Open day", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold))
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(16.dp))
            }
        }
        others.forEach { item ->
            val paint = itemPaint(item.look, null)
            ListRow(item.timeWords(date, is24, zone), item.title, item.moreWords(date, zone), onClick = { onOpenItem(item) }) { ItemMark(item.look, null, paint, event = item.event) }
        }
        if (habits.isNotEmpty()) {
            val names = habits.take(3).joinToString(", ") { it.title } + if (habits.size > 3) "…" else ""
            ListRow(if (habits.size == 1) "1 habit" else "${habits.size} habits", names, habitWords(habits), onClick = { onOpenDay(c.day) }) {
                val first = habits.first()
                if (first.look == ItemLook.KEPT) SmallDot(first.habit?.let { habitAccent(it).main } ?: scheme.onSurface, 12.dp) else ItemMark(first.look, first.habit, itemPaint(first.look, first.habit))
            }
        }
        if (c.items.isEmpty()) {
            Text("Nothing planned.", style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 16.dp))
        }
    }
}

@Composable
private fun ListRow(time: String, title: String, more: String, onClick: () -> Unit, mark: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    HorizontalDivider(color = scheme.outlineVariant)
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(time, style = MeruMono.kicker.copy(fontSize = 11.sp, letterSpacing = 0.sp), color = scheme.onSurfaceVariant, modifier = Modifier.width(58.dp * maxOf(1f, LocalDensity.current.fontScale)))
        mark()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(more, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant)
        }
    }
}
