package com.chiraglabs.meru.ui.calendar

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.chiraglabs.meru.data.clockRange
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.components.BottomButtons
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.habitAccent
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/** 56 dp an hour, the same all day (Day board). */
private const val PX_PER_MIN = 56f / 60f
/** A short block is one line, 26 dp, so it stays at its time instead of pushing the next one down. */
private const val COMPACT_MIN = 26f
private val BLOCK_LEFT = 76.dp
private val GUTTER = 16.dp

/**
 * Day (board Day): the week, the three buttons, All day and the timeline. The whole
 * day is drawn to scale, every hour the same height, so any empty time can be
 * tapped to add there; hold a planned habit, an open task or an event of your own to drag it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DayView(
    ui: CalendarDayUi,
    scroll: ScrollState,
    is24: Boolean,
    adding: AddAt?,
    asking: MoveAsk?,
    onPickDay: (Long) -> Unit,
    onAddAt: (Int) -> Unit,
    onOpenBlock: (DayBlock) -> Unit,
    onOpenAllDay: (AllDayRow) -> Unit,
    onStart: (DayBlock) -> Unit,
    onLetGo: (DayBlock, Int) -> Unit,
    onDragging: (Boolean) -> Unit = {},
    top: @Composable () -> Unit,
    bar: @Composable () -> Unit,
    /** The three buttons and any notice about calendars. */
    layers: @Composable () -> Unit,
    /** Whether [layers] has a notice. Null while the calendars are still being read. */
    notice: Boolean? = false,
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val fontScale = density.fontScale
    val timeline = remember(ui.segments, fontScale) {
        Timeline(ui.segments, PX_PER_MIN, 0f, minBlock = COMPACT_MIN * maxOf(1f, fontScale))
    }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragMinute by remember { mutableStateOf(0) }
    var timelineTop by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(dragKey != null) { onDragging(dragKey != null) }

    // Opening today scrolls the now line into view, once per day shown (after the plan has loaded).
    // Another day opens a little above its first planned thing (8 am on an empty one).
    // With a notice it opens at the top, where that can be seen.
    val opened = remember(ui.day) { Opened() }
    LaunchedEffect(opened) { scroll.interactionSource.interactions.first { it is DragInteraction.Start }; opened.moved = true }
    LaunchedEffect(ui.day, timelineTop > 0f, ui.blocks.any { it.habit != null }, notice) {
        if (timelineTop <= 0f) return@LaunchedEffect
        // A phone's calendar that doesn't answer isn't waited for.
        if (notice == null) kotlinx.coroutines.delay(1_000)
        val now = ui.nowMinute ?: ui.blocks.minOfOrNull { it.from } ?: (8 * 60)
        val y = with(density) { timeline.y(now).dp.toPx() } + timelineTop
        val moved = opened.moved || adding != null || asking != null || dragKey != null
        val target = dayOpensAt(notice ?: false, opened.notice, moved, (y - with(density) { 220.dp.toPx() }).roundToInt().coerceAtLeast(0))
        if (notice != null) opened.notice = notice
        if (target == null) return@LaunchedEffect
        // The column's height arrives a frame or two after the plan: wait for room to scroll.
        kotlinx.coroutines.withTimeoutOrNull(1_000) {
            // maxValue reads Int.MAX_VALUE until the column is first measured.
            androidx.compose.runtime.snapshotFlow { scroll.maxValue }.first { it != Int.MAX_VALUE && it >= target }
        }
        if (scroll.maxValue != Int.MAX_VALUE) scroll.scrollTo(target.coerceAtMost(scroll.maxValue))
    }
    // Adding scrolls the ghost above the sheet.
    LaunchedEffect(adding?.minute, adding?.day) {
        val a = adding ?: return@LaunchedEffect
        if (a.day != ui.day || timelineTop <= 0f) return@LaunchedEffect
        // Just under the small top, so the ghost shows above the sheet (at most 480 dp tall).
        val y = with(density) { timeline.y(a.minute).dp.toPx() } + timelineTop
        scroll.animateScrollTo((y - with(density) { (SMALL_TOP + 28).dp.toPx() }).roundToInt().coerceAtLeast(0))
    }

    // So does the move being asked about.
    LaunchedEffect(asking?.minute, asking?.day) {
        val a = asking ?: return@LaunchedEffect
        if (a.day != ui.day || timelineTop <= 0f) return@LaunchedEffect
        val y = with(density) { timeline.y(a.minute).dp.toPx() } + timelineTop
        scroll.animateScrollTo((y - with(density) { 140.dp.toPx() }).roundToInt().coerceAtLeast(0))
    }

    Box(Modifier.fillMaxSize()) {
    TuckingPage(scroll, top, bar, scrollable = dragKey == null) {
        WeekStrip(ui.strip, onPickDay)
        Spacer(Modifier.height(6.dp))
        layers()
        if (ui.allDay.isNotEmpty()) androidx.compose.runtime.key(ui.day) { AllDayCard(ui.allDay, onOpenAllDay) }
        Spacer(Modifier.height(12.dp))

        val hourLine = CalColors.hourLine
        val rail = CalColors.rail
        val tick = if (isDarkScheme) Color(0xFF4E4840) else Color(0xFFCFC9BD)
        val ink3 = Roles.ink3
        val dragging = ui.blocks.firstOrNull { it.key == dragKey }
        val askingHere = asking?.takeIf { it.day == ui.day }
        val moved = dragging?.let { it to dragMinute } ?: askingHere?.let { it.block to it.minute }
        val addingHere = adding?.takeIf { it.day == ui.day && !it.allDay }
        Box(
            Modifier
                .fillMaxWidth()
                .height(timeline.height.dp)
                .onGloballyPositioned { timelineTop = it.positionInParent().y }
                .pointerInput(timeline) {
                    detectTapGestures { p ->
                        if (p.x < BLOCK_LEFT.toPx()) return@detectTapGestures
                        val minute = timeline.minuteAt(p.y / density.density) ?: return@detectTapGestures
                        onAddAt(((minute / 15) * 15).coerceIn(0, 23 * 60 + 45))
                    }
                }
                .semantics { contentDescription = "Timeline. Tap empty time to add something." },
        ) {
            // Hour lines and labels, every hour.
            val hours = remember(timeline) {
                timeline.segments.flatMap { s -> ((s.from + 59) / 60 * 60..s.to step 60).toList() }.distinct()
            }
            Canvas(Modifier.fillMaxSize()) {
                val left = 56.dp.toPx()
                val right = size.width - GUTTER.toPx()
                hours.forEach { m ->
                    val y = timeline.y(m).dp.toPx()
                    drawRect(hourLine, Offset(left, y), androidx.compose.ui.geometry.Size(right - left, 1.dp.toPx()))
                }
                drawRect(rail, Offset(61.dp.toPx(), 0f), androidx.compose.ui.geometry.Size(2.dp.toPx(), size.height))
                if (moved != null || addingHere != null) {
                    // Quarter-hour ticks while a block is moving or being placed.
                    timeline.segments.forEach { s ->
                        var t = (s.from + 14) / 15 * 15
                        while (t <= s.to) {
                            if (t % 60 != 0) {
                                val y = timeline.y(t).dp.toPx()
                                drawRoundRect(
                                    tick,
                                    Offset(58.dp.toPx(), y),
                                    androidx.compose.ui.geometry.Size(8.dp.toPx(), 1.5.dp.toPx()),
                                    androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()),
                                )
                            }
                            t += 15
                        }
                    }
                }
            }
            // An hour label gives way to a time tag beside it (now, a block being placed or moved).
            val tagged = listOfNotNull(ui.nowMinute, addingHere?.minute, moved?.second)
            hours.filter { m -> tagged.none { kotlin.math.abs(it - m) < 12 } }.forEach { m ->
                Text(
                    // The column is 48 dp: midnight reads "12 am" there.
                    if (!is24 && m % (24 * 60) == 0) "12 am" else clockWords(m, is24),
                    style = MonoMeta,
                    color = ink3,
                    textAlign = TextAlign.End,
                    modifier = Modifier.offset(y = (timeline.y(m) - 7).dp).width(48.dp),
                )
            }
            // The live habit's window: how long you still have to start it on plan.
            ui.live?.let { w ->
                if (moved?.first?.habit?.id != w.habit.id) WindowBar(timeline, w.from, w.to, CalColors.window(w.habit))
            }
            ui.starts.forEach { s ->
                StartDotMark(habitAccent(s.habit).main, Modifier.offset(x = 57.dp, y = (timeline.y(s.minute) - 5).dp).zIndex(4f))
            }
            // Blocks keep their own times; a moment's label finds room around them.
            val strips = remember(ui.blocks) { lanes(ui.blocks) }
            val tops = remember(timeline, ui.blocks) { blockTops(timeline, ui.blocks, strips) }
            fun clear(y: Float): Boolean = ui.blocks.none { bl ->
                val t = tops[bl.key] ?: return@none false
                y + 16f > t && y < t + blockHeight(timeline, bl.from, bl.to)
            }
            ui.moments.forEach { m ->
                val y = timeline.y(m.minute)
                MomentDiamond(Modifier.offset(x = 57.dp, y = (y - 5).dp).zIndex(4f))
                // On its line when that's free, else just above the block there, else just below it.
                val cover = ui.blocks.firstOrNull { b ->
                    val t = tops[b.key] ?: return@firstOrNull false
                    y + 8f > t && y - 8f < t + blockHeight(timeline, b.from, b.to)
                }
                val labelY = when {
                    cover == null -> y - 8f
                    clear((tops[cover.key] ?: y) - 17f) -> (tops[cover.key] ?: y) - 17f
                    else -> (tops[cover.key] ?: 0f) + blockHeight(timeline, cover.from, cover.to) + 2f
                }
                Row(Modifier.offset(x = 78.dp, y = labelY.dp).zIndex(2f), verticalAlignment = Alignment.CenterVertically) {
                    Text(m.name, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text(clockWords(m.minute, is24), style = MonoMeta, color = ink3)
                }
            }
            if (moved == null && addingHere == null) ui.free.forEach { gap ->
                val label = gap.label(ui.blocks) ?: return@forEach
                FreeTime(timeline, gap, label, is24, clear = { y -> ui.moments.none { kotlin.math.abs(timeline.y(it.minute) - y) < 16f } }) { onAddAt(gap.start) }
            }
            ui.blocks.forEach { b ->
                val lane = strips[b.key] ?: Lane(0, 1)
                val isMoving = moved?.first?.key == b.key
                val top = tops[b.key] ?: (timeline.y(b.from) + 1)
                if (isMoving && dragging == null) {
                    GhostBlock(timeline, b, "was " + clockRange(b.from, b.to, is24), lane, top)
                } else if (addingHere != null && isSameHabitPicked(addingHere, b)) {
                    GhostBlock(timeline, b, "was " + clockWords(b.from, is24) + " · moving to " + clockWords(addingHere.minute, is24), lane, top)
                } else {
                    Block(
                        timeline = timeline,
                        b = b,
                        top = top,
                        lane = lane,
                        ghost = if (isMoving) "was " + clockRange(b.from, b.to, is24) else null,
                        onTap = { onOpenBlock(b) },
                        onStart = { onStart(b) },
                        dragModifier = if (b.movable && addingHere == null && asking == null) {
                            Modifier.pointerInput(b.key) {
                                var dy = 0f
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        dy = 0f
                                        dragKey = b.key
                                        dragMinute = b.from
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dy += amount.y / density.density
                                        val y = timeline.y(b.from) + dy
                                        val m = timeline.minuteAt(y) ?: return@detectDragGesturesAfterLongPress
                                        val snapped = (((m + 7) / 15) * 15).coerceIn(0, 23 * 60 + 45)
                                        if (snapped != dragMinute) {
                                            dragMinute = snapped
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        }
                                    },
                                    onDragEnd = {
                                        val m = dragMinute
                                        dragKey = null
                                        onLetGo(b, m)
                                    },
                                    onDragCancel = { dragKey = null },
                                )
                            }
                        } else {
                            Modifier
                        },
                    )
                }
            }
            moved?.let { (b, minute) ->
                val habit = b.habit
                if (habit != null) {
                    WindowBar(timeline, minute, minute + habit.windowMinutes, CalColors.window(habit))
                }
                MovingBlock(timeline, b, minute, lifted = dragging != null, is24 = is24)
                TimeTag(timeline, minute, is24, ink = true)
            }
            addingHere?.let { a -> AddGhost(timeline, a, is24) }
            ui.nowMinute?.let { now ->
                val nowLine = CalColors.nowLine
                val y = timeline.y(now)
                Box(
                    Modifier
                        .offset(x = 56.dp, y = (y - 1).dp)
                        .padding(end = GUTTER + 56.dp)
                        .fillMaxWidth()
                        .height(2.dp)
                        .zIndex(1f)
                        .drawBehind { drawRect(nowLine.copy(alpha = 0.12f), Offset(0f, -3.dp.toPx()), androidx.compose.ui.geometry.Size(size.width, size.height + 6.dp.toPx())) }
                        .background(nowLine),
                )
                // The ink tag of a block being placed or moved wins over a now tag beside it.
                val placing = addingHere?.minute ?: moved?.second
                if (placing == null || kotlin.math.abs(placing - now) >= 12) TimeTag(timeline, now, is24, ink = false)
            }
        }
        // Room to scroll a late ghost block above the Add sheet.
        Spacer(Modifier.height(if (adding != null) 460.dp else BottomButtons.Clear))
    }
    if (dragKey != null && ui.blocks.any { it.key == dragKey }) {
        DragHint(dragMinute, is24, Modifier.align(Alignment.BottomCenter), habit = ui.blocks.any { it.key == dragKey && it.habit != null })
    }
    }
}

/** While a habit planned this day is being placed from the Add sheet, its block shows where it was. */
private fun isSameHabitPicked(a: AddAt, b: DayBlock): Boolean =
    a.habitId != null && b.habit?.id == a.habitId && (b.look == BlockLook.PLANNED || b.look == BlockLook.NOW)

/** What happened since a day was opened: whether it had a [notice], and whether the person [moved] the page. */
private class Opened { var notice: Boolean? = null; var moved = false }

/**
 * Where an opened day goes: the top when there is a [notice], or else [now]. Null: it stays where it is, since
 * they moved the page, or the notice it [was] opened for has gone.
 */
internal fun dayOpensAt(notice: Boolean, was: Boolean?, moved: Boolean, now: Int): Int? = if (moved) null else if (notice) 0 else now.takeIf { was != true }
