package com.chiraglabs.meru.ui.calendar

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.ui.components.BottomButtons
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.habitAccent
import com.chiraglabs.meru.ui.theme.isDarkScheme

private val ChipShape = RoundedCornerShape(7.dp)
private const val DOTS_A_ROW = 4

/**
 * Week (board Week): seven columns, Monday first. Habits are dots under the
 * day; long events are bars across the days; tasks and events follow in time
 * order (time and full name), with today's now line between what is done and
 * what is left, and a dashed + to add on that day. A head opens the day.
 */
@Composable
fun WeekView(
    ui: CalendarWeekUi,
    scroll: ScrollState,
    is24: Boolean,
    onOpenItem: (CalItem, Long) -> Unit,
    onOpenEvent: (CalEvent, Long) -> Unit,
    onOpenDay: (Long) -> Unit,
    onAddToDay: (Long) -> Unit,
    top: @Composable () -> Unit,
    bar: @Composable () -> Unit,
    layers: @Composable () -> Unit,
) {
    val line = CalColors.hourLine
    val scale = maxOf(1f, LocalDensity.current.fontScale)
    // The same heights in every column, so a bar can cross them all.
    val head = 58.dp * scale
    val dots = ui.columns.maxOf { (it.habits.size + DOTS_A_ROW - 1) / DOTS_A_ROW }.let { if (it == 0) 0.dp else (it * 11 + 5).dp }
    val barStep = 22.dp * scale + 3.dp
    val bars = ui.bars.maxOfOrNull { it.row + 1 }?.let { barStep * it + 3.dp } ?: 0.dp
    TuckingPage(scroll, top, bar) {
        layers()
        BoxWithConstraints(Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp).fillMaxWidth()) {
            val column = maxWidth / 7
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 470.dp)
                    .height(IntrinsicSize.Min)
                    .drawBehind { drawRect(line, size = androidx.compose.ui.geometry.Size(1.dp.toPx(), size.height)) },
            ) {
                ui.columns.forEach { c ->
                    WeekColumnView(c, is24, head, dots, bars, Modifier.weight(1f).fillMaxHeight(), onOpenItem, onOpenDay, onAddToDay)
                }
            }
            ui.bars.forEach { b ->
                LongBar(
                    b, 10.5f, 9.dp, 7.dp, if (b.from == b.to) 4.dp else 6.dp,
                    Modifier.offset(x = column * b.from + 2.dp, y = head + dots + barStep * b.row).width(column * (b.to - b.from + 1) - 4.dp).height(22.dp * scale),
                ) { onOpenEvent(b.event, ui.columns[b.from].day) }
            }
        }
        // Room above the dock, the FAB and the mic.
        Spacer(Modifier.height(BottomButtons.Clear))
    }
}

/** An event across days: square where it goes on past the week, round where it begins or ends. */
@Composable
fun LongBar(b: EventBar, fontSize: Float, mark: Dp, radius: Dp, side: Dp, modifier: Modifier, onClick: (() -> Unit)?) {
    val left = if (b.startsBefore) 0.dp else radius
    val right = if (b.goesOn) 0.dp else radius
    val paint = itemPaint(ItemLook.EVENT, null)
    Row(
        modifier
            .clip(RoundedCornerShape(topStart = left, bottomStart = left, topEnd = right, bottomEnd = right))
            .background(paint.fill)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = "Open event", onClick = onClick) else Modifier)
            .padding(horizontal = side),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (side > 5.dp) 5.dp else 3.dp),
    ) {
        EventMark(b.event.source.color, mark)
        Text(
            // One column is too narrow for "…": the letters it would cost say more.
            b.event.title, maxLines = 1, softWrap = false, overflow = if (b.from == b.to) TextOverflow.Clip else TextOverflow.Ellipsis, color = paint.ink,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = fontSize.sp, lineHeight = (fontSize * 1.3f).sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.sp),
        )
    }
}

/** A day's habits as dots: filled is kept, hollow is planned, grey is missed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HabitDots(habits: List<CalItem>, height: Dp) {
    FlowRow(
        Modifier.height(height).padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        maxItemsInEachRow = DOTS_A_ROW,
    ) {
        habits.forEach { h ->
            // A kept block's mark is the colour that shows on its fill; a lone dot needs the habit's own.
            if (h.look == ItemLook.KEPT) SmallDot(h.habit?.let { habitAccent(it).main } ?: MaterialTheme.colorScheme.onSurface, 8.dp)
            else if (h.look == ItemLook.MISSED) SmallRing(CalColors.missed) else ItemMark(h.look, h.habit, itemPaint(h.look, h.habit), size = 8.dp)
        }
    }
}

@Composable
private fun SmallRing(color: Color) = Box(Modifier.size(8.dp).drawBehind { drawCircle(color, size.minDimension / 2f - 0.8.dp.toPx(), style = Stroke(1.6.dp.toPx())) })

@Composable
private fun WeekColumnView(
    c: WeekColumn,
    is24: Boolean,
    head: Dp,
    dots: Dp,
    bars: Dp,
    modifier: Modifier,
    onOpenItem: (CalItem, Long) -> Unit,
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
        val label = CalendarModel.dayLabel(c.day) + (if (c.today) ", today" else "") +
            (if (c.habits.isNotEmpty()) ", ${c.habits.size} habits, " + habitWords(c.habits).lowercase() else "") + ". Open day"
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = { onOpenDay(c.day) })
                .clearAndSetSemantics {
                    contentDescription = label
                    role = Role.Button
                    onClick { onOpenDay(c.day); true }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.height(head).padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    c.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold),
                    color = if (c.today) (if (isDarkScheme) InkSaffron.SaffronNowDark else InkSaffron.SaffronText) else Roles.ink3,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Box(
                    Modifier.size(26.dp * maxOf(1f, LocalDensity.current.fontScale)).clip(CircleShape).background(if (c.today) Roles.now else Color.Transparent),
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
            }
            if (dots > 0.dp) Box(Modifier.fillMaxWidth()) { HabitDots(c.habits, dots) }
        }
        Spacer(Modifier.height(bars))
        Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val chips = c.chips
            chips.forEachIndexed { i, item ->
                if (c.nowAt == i) NowLine()
                WeekChip(item, is24) { onOpenItem(item, c.day) }
            }
            if (c.nowAt != null && c.nowAt >= chips.size) NowLine()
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
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (item.event != null) ItemMark(item.look, null, paint, size = 8.dp, event = item.event) else if (item.task != null) ItemMark(item.look, null, paint, size = 7.dp)
            Text(time, style = MeruMono.kicker.copy(fontSize = 8.5.sp, lineHeight = 10.sp, letterSpacing = 0.sp), color = paint.ink2, maxLines = 1)
        }
        Text(
            item.title,
            // Long names hyphenate ("Medita-tion") rather than split anywhere.
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                lineHeight = 12.sp,
                letterSpacing = 0.sp,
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
