package com.chiraglabs.meru.ui.calendar

import androidx.compose.ui.platform.LocalDensity

import androidx.compose.foundation.layout.heightIn

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.chiraglabs.meru.data.clockRange
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.habitAccent
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.settled

private val BlockShape = RoundedCornerShape(10.dp)
private val CardShape = RoundedCornerShape(20.dp)
private val BLOCK_LEFT = 76.dp
private val GUTTER = 16.dp

private val titleStyle
    @Composable get() = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.ExtraBold)

/** The week above the timeline: one ring per day, the shown day inked. */
@Composable
fun WeekStrip(days: List<StripDay>, onPick: (Long) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        days.forEach { d ->
            val shape = RoundedCornerShape(12.dp)
            val label = CalendarModel.dayLabel(d.day) + (if (d.today) ", today" else "") + ", " +
                d.arcs.count { it == Arc.ON_PLAN || it == Arc.OFF_PLAN } + " of " + d.arcs.size + " kept"
            Column(
                Modifier
                    .weight(1f)
                    .height(60.dp)
                    .then(if (d.selected) Modifier.elevation(Elevation.E1, shape) else Modifier)
                    .clip(shape)
                    .background(if (d.selected) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .clickable(role = Role.Tab, onClick = { onPick(d.day) })
                    .semantics(mergeDescendants = true) {
                        contentDescription = label
                        if (d.selected) stateDescription = "Shown"
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    d.letter,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    color = if (d.today) (if (isDarkScheme) InkSaffron.SaffronNowDark else InkSaffron.SaffronText) else Roles.ink3,
                )
                Spacer(Modifier.height(4.dp))
                // Today: the filled saffron circle Week and Month use.
                Box(
                    Modifier.size(28.dp).clip(CircleShape).background(if (d.today) Roles.now else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        d.number.toString(),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold),
                        color = if (d.today) Color.White else ink,
                    )
                }
            }
        }
    }
}

/** ALL DAY: practices without a time (Water), all-day events and tasks. A long list waits behind "2 more". */
@Composable
fun AllDayCard(rows: List<AllDayRow>, onOpen: (AllDayRow) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val shown = if (open) rows else folded(rows)
    Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp).fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            "ALL DAY",
            style = MeruMono.kicker.copy(fontSize = 10.sp, letterSpacing = 0.4.sp),
            color = Roles.ink3,
            maxLines = 1,
            modifier = Modifier.width(48.dp).padding(top = 13.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEach { r ->
                val paint = itemPaint(r.look, r.habit)
                val shape = RoundedCornerShape(10.dp)
                val border = paint.border
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .clip(shape)
                        .background(paint.fill)
                        .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
                        .clickable(onClick = { onOpen(r) }, onClickLabel = if (r.event != null) "Open event" else if (r.task != null) "Edit task" else "Open habit")
                        .semantics(mergeDescendants = true) {}
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ItemMark(r.look, r.habit, paint, event = r.event)
                    Spacer(Modifier.width(10.dp))
                    Text(r.title, style = titleStyle.copy(fontSize = 14.sp), color = paint.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(r.meta, style = MonoMeta, color = paint.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                    r.progress?.let { p ->
                        val hue = paint.ink
                        val track = paint.ink.copy(alpha = 0.18f)
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .size(width = 40.dp, height = 6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(track)
                                .drawBehind { drawRoundRect(hue, size = Size(size.width * p, size.height), cornerRadius = CornerRadius(3.dp.toPx())) },
                        )
                    }
                }
            }
            if (folded(rows).size < rows.size) {
                Row(
                    Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { open = !open }.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
                    Text(if (open) "Show less" else "${rows.size - shown.size} more", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold), color = ink2)
                    Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, Modifier.size(16.dp), tint = ink2)
                }
            }
        }
    }
}

/** "When you started": a dot in the habit's colour with a ring of card around it. */
@Composable
fun StartDotMark(color: Color, modifier: Modifier = Modifier) {
    val ring = MaterialTheme.colorScheme.surface
    Box(
        modifier
            .size(10.dp)
            .drawBehind { drawCircle(ring, size.minDimension / 2f + 2.dp.toPx()) }
            .clip(CircleShape)
            .background(color),
    )
}

fun minutesWords(m: Int): String {
    val h = m / 60
    val mm = m % 60
    return listOfNotNull(if (h > 0) "$h h" else null, if (mm > 0) "$mm m" else null).joinToString(" ").ifEmpty { "0 m" }
}

/** The on-plan window on the rail: a soft bar in the habit's colour. */
@Composable
fun WindowBar(timeline: Timeline, from: Int, to: Int, color: Color) {
    val top = timeline.y(from)
    val h = (timeline.y(to) - top).coerceAtLeast(8f)
    Box(
        Modifier
            .offset(x = 58.dp, y = top.dp)
            .size(width = 8.dp, height = h.dp)
            .zIndex(3f)
            .clip(RoundedCornerShape(4.dp))
            .background(color),
    )
}

/** Side by side, 6 dp apart, between the rail and the edge. */
private fun Modifier.inLane(lane: Lane, top: Float, height: Float) = layout { measurable, constraints ->
    val gap = 6.dp.roundToPx()
    val left = BLOCK_LEFT.roundToPx()
    val width = ((constraints.maxWidth - left - GUTTER.roundToPx() - gap * (lane.of - 1)) / lane.of).coerceAtLeast(0)
    val block = measurable.measure(Constraints.fixed(width, height.dp.roundToPx()))
    layout(block.width, block.height) { block.placeRelative(left + (width + gap) * lane.index, top.dp.roundToPx()) }
}

/** An hour or more with nothing in it: tap to add there. [label] is the part of it the words stand in. */
@Composable
fun FreeTime(timeline: Timeline, gap: Gap, label: Gap, is24: Boolean, clear: (Float) -> Boolean, onAdd: () -> Unit) {
    val ink3 = Roles.ink3
    val middle = (timeline.y(label.from) + timeline.y(label.to)) / 2
    // A moment named at the very middle keeps its place; this steps below it.
    val y = if (clear(middle)) middle else middle + 20f
    Box(
        Modifier.offset(x = BLOCK_LEFT, y = (y - 22).dp).padding(end = GUTTER + BLOCK_LEFT).fillMaxWidth().height(44.dp).zIndex(1.5f)
            .clickable(role = Role.Button, onClickLabel = "Add something here", onClick = onAdd),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.background(MaterialTheme.colorScheme.background).padding(horizontal = 10.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Rounded.Add, null, Modifier.size(12.dp), tint = ink3)
            Text(gap.words(is24), style = MonoMeta, color = ink3, maxLines = 1)
        }
    }
}

private fun blockTop(timeline: Timeline, from: Int): Float = timeline.y(from) + 1

fun blockHeight(timeline: Timeline, from: Int, to: Int): Float = maxOf(timeline.minBlock, timeline.y(to) - timeline.y(from) - 2)

/**
 * Where each block is drawn: at its time, or just below the one before when two
 * short ones sit back to back (a block is never shorter than two lines of text).
 * Blocks side by side don't push each other: only what shares their strip does.
 */
fun blockTops(timeline: Timeline, blocks: List<DayBlock>, lanes: Map<String, Lane> = lanes(blocks)): Map<String, Float> {
    val placed = ArrayList<Pair<Lane, Float>>()
    return blocks.sortedBy { it.from }.associate { b ->
        val lane = lanes[b.key] ?: Lane(0, 1)
        val above = placed.filter { (l, _) -> l.index * lane.of < (lane.index + 1) * l.of && lane.index * l.of < (l.index + 1) * lane.of }.maxOfOrNull { it.second }
        val top = maxOf(blockTop(timeline, b.from), (above ?: Float.NEGATIVE_INFINITY) + 2f)
        placed += lane to top + blockHeight(timeline, b.from, b.to)
        b.key to top
    }
}

/** A block on the timeline, painted like Week and Month: kept solid, planned pale + outline, missed grey outline, task white. */
@Composable
fun Block(timeline: Timeline, b: DayBlock, top: Float, lane: Lane, onTap: () -> Unit, onStart: () -> Unit, dragModifier: Modifier, ghost: String? = null) {
    val look = b.look.item()
    val paint = itemPaint(look, b.habit)
    val height = blockHeight(timeline, b.from, b.to)
    // Under two lines' room (36 dp, more at large text): one line.
    val scale = maxOf(1f, LocalDensity.current.fontScale)
    val compact = height < 36f * scale
    // A tall block says its name at the top, where it starts.
    val tall = height >= 64f * scale
    val alone = lane.of == 1
    val base = Modifier.zIndex(2f).inLane(lane, top, height)
    val stateWords = when (b.look) {
        BlockLook.KEPT -> "kept"
        BlockLook.NOW -> "now"
        BlockLook.MISSED -> "missed"
        BlockLook.TASK -> "task"
        BlockLook.TASK_DONE -> "task, done"
        BlockLook.OVERDUE -> "task, overdue"
        BlockLook.EXTRA -> "second session"
        BlockLook.PLANNED -> "planned"
        BlockLook.EVENT -> "event"
    }
    val border = paint.border
    Row(
        base
            .clip(BlockShape)
            .background(if (ghost != null) Color.Transparent else paint.fill)
            .then(
                if (ghost != null) Modifier.border(1.dp, CalColors.missed, BlockShape)
                else if (border != null) Modifier.border(if (look == ItemLook.NOW) 1.5.dp else 1.dp, border, BlockShape)
                else Modifier,
            )
            .clickable(onClick = onTap, onClickLabel = if (b.event != null) "Open event" else if (b.task != null) "Edit task" else "Open habit")
            // Inside clickable, so the hold-to-drag sees the press before the tap does.
            .then(dragModifier)
            .semantics(mergeDescendants = true) {
                contentDescription = "${b.title}, $stateWords, ${b.meta.removeSuffix(" · hold to move")}" + if (b.movable) ". Hold and drag to move." else ""
            }
            .padding(start = if (alone) 12.dp else 10.dp, end = 8.dp, top = if (tall) 9.dp else 0.dp),
        verticalAlignment = if (tall) Alignment.Top else Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (alone) 10.dp else 8.dp),
    ) {
        if (ghost != null) {
            val ring = CalColors.missed
            Box(Modifier.size(12.dp).drawBehind { drawCircle(ring, size.minDimension / 2f - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())) })
        } else {
            Box(if (tall) Modifier.padding(top = 3.dp) else Modifier) { ItemMark(look, b.habit, paint, event = b.event) }
        }
        val titleInk = if (ghost != null) Roles.ink3 else paint.ink
        val metaInk = if (ghost != null) Roles.ink3 else paint.ink2
        if (compact) {
            // One line: the name, then its time in the room that's left.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(b.title, style = titleStyle, color = titleInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Beside another there's room for the name only; where it sits says when.
                if (alone) {
                    Spacer(Modifier.width(8.dp))
                    Text(ghost ?: b.meta, style = MonoMeta, color = metaInk, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
        } else {
            Column(Modifier.weight(1f)) {
                Text(b.title, style = titleStyle, color = titleInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(ghost ?: b.meta, style = MonoMeta, color = metaInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (b.startable && ghost == null) {
            val saffron = InkSaffron.Saffron
            Box(
                Modifier
                    .size(30.dp)
                    .elevation(Elevation.E1, CircleShape)
                    .clip(CircleShape)
                    .background(saffron)
                    .clickable(role = Role.Button, onClickLabel = "Start ${b.title}", onClick = onStart)
                    .semantics { contentDescription = "Start ${b.title}" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = InkSaffron.Ink, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** Where a block was before it moved: settled, hollow mark, "was 9:30–10:20 am". */
@Composable
fun GhostBlock(timeline: Timeline, b: DayBlock, meta: String, lane: Lane, top: Float = blockTop(timeline, b.from)) {
    val ink3 = Roles.ink3
    Row(
        Modifier
            .zIndex(2f)
            .inLane(lane, top, blockHeight(timeline, b.from, b.to))
            .settled(BlockShape)
            .padding(start = 12.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val ring = if (isDarkScheme) Color(0xFF4E4840) else Color(0xFFCFC9BD)
        Box(
            Modifier.size(14.dp).drawBehind {
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())
                // Round for a habit, square for a task or an event, as in the block itself.
                if (b.habit != null) drawCircle(ring, size.minDimension / 2f - 1.dp.toPx(), style = stroke)
                else drawRoundRect(ring, androidx.compose.ui.geometry.Offset(stroke.width / 2, stroke.width / 2), androidx.compose.ui.geometry.Size(size.width - stroke.width, size.height - stroke.width), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()), stroke)
            },
        )
        if (blockHeight(timeline, b.from, b.to) < 34f * maxOf(1f, LocalDensity.current.fontScale)) {
            Text(b.title, style = titleStyle, color = ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(meta, style = MonoMeta, color = ink3, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        } else {
            Column(Modifier.weight(1f)) {
                Text(b.title, style = titleStyle, color = ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meta, style = MonoMeta, color = ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The block being dragged: lifted (scale 1.03, a little turn, E3) until let go. */
@Composable
fun MovingBlock(timeline: Timeline, b: DayBlock, minute: Int, lifted: Boolean, is24: Boolean) {
    val len = b.to - b.from
    val window = b.habit?.windowMinutes
    val shape = BlockShape
    Row(
        Modifier
            .offset(x = BLOCK_LEFT, y = blockTop(timeline, minute).dp)
            .padding(end = GUTTER + BLOCK_LEFT)
            .fillMaxWidth()
            .height(maxOf(blockHeight(timeline, b.from, b.to), if (window != null) 50f else 36f).dp)
            .zIndex(6f)
            .graphicsLayer {
                if (lifted) {
                    scaleX = 1.03f
                    scaleY = 1.03f
                    rotationZ = -0.6f
                }
            }
            .elevation(if (lifted) Elevation.E3 else Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(start = 12.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (b.event != null) EventMark(b.event.source.color, 14.dp) else CalMark(Mark.PLANNED, b.habit, square = b.task != null)
        Column(Modifier.weight(1f)) {
            Text(b.title, style = titleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(clockRange(minute, minute + len, is24), style = MonoMeta, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            if (window != null) {
                Text("on plan if started by " + CalendarModel.shortClock(minute + window, is24), style = MonoMeta, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The small tag in the hour column: saffron for now, ink for a time being placed. */
@Composable
fun TimeTag(timeline: Timeline, minute: Int, is24: Boolean, ink: Boolean) {
    val bg = if (ink) MaterialTheme.colorScheme.onSurface else CalColors.nowLine
    val fg = if (ink) MaterialTheme.colorScheme.background else Color.White
    Text(
        tagClock(minute, is24),
        style = MeruMono.kicker.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
        color = fg,
        modifier = Modifier
            .offset(x = if (ink) 4.dp else 6.dp, y = (timeline.y(minute) - 9).dp)
            .zIndex(7f)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

/** What the Add sheet is placing (board Day · tapped 2:15 pm): a dashed ink outline with +, the name and its time. */
@Composable
fun AddGhost(timeline: Timeline, a: AddAt, is24: Boolean) {
    val ink = MaterialTheme.colorScheme.onSurface
    val top = timeline.y(a.minute)
    val h = maxOf(42f, timeline.y(minOf(a.minute + a.length, 24 * 60)) - top - 2)
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .offset(x = BLOCK_LEFT, y = (top + 1).dp)
            .padding(end = GUTTER + BLOCK_LEFT)
            .fillMaxWidth()
            .height(h.dp)
            .zIndex(6f)
            .clip(shape)
            .background(ink.copy(alpha = 0.04f))
            .drawBehind {
                drawRoundRect(
                    ink,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                    cornerRadius = CornerRadius(10.dp.toPx()),
                )
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.Add, null, tint = ink, modifier = Modifier.size(16.dp))
        Text(a.title.ifBlank { when (a.kind) { AddKind.TASK -> "New task"; AddKind.EVENT -> "New event"; AddKind.HABIT -> "Habit" } }, style = titleStyle, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Text(clockRange(a.minute, minOf(a.minute + a.length, 24 * 60), is24), style = MonoMeta, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
    TimeTag(timeline, a.minute, is24, ink = true)
}

/** While dragging (CalendarMove board): how moving works, and where it lands. */
@Composable
fun DragHint(minute: Int, is24: Boolean, modifier: Modifier = Modifier, habit: Boolean = true) {
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.92f))
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Hold a block, then drag. It snaps to quarter hours" + if (habit) ", and its on-plan window moves with it." else ".",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        val shape = RoundedCornerShape(18.dp)
        Box(
            Modifier.fillMaxWidth().height(54.dp).elevation(Elevation.E2, shape).clip(shape).background(MaterialTheme.colorScheme.onSurface),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Let go at " + clockWords(minute, is24),
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.background,
            )
        }
    }
}
