package com.chiraglabs.meru.ui.calendar

import com.chiraglabs.meru.ui.components.LiveButton
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.components.TimeOfDayDialog
import com.chiraglabs.meru.ui.components.showNote
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.habits.HabitsViewModel
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.habitAccent
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.today.devNow
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.launch

private val CardShape = RoundedCornerShape(20.dp)
private val ROW_DP = 52f

/** One habit on the day being shaped. */
private data class PlanRow(val habit: HabitEntity, val minute: Int, val length: Int, val sub: String, val suggestion: Suggestion?)

/** A line of the day: a habit to shape, or a task or event already there. */
private sealed interface PlanLine {
    val minute: Int
    data class Habit(val row: PlanRow) : PlanLine { override val minute get() = row.minute }
    data class Fixed(val title: String, val sub: String, val time: String, override val minute: Int, val event: CalEvent?) : PlanLine
}

/**
 * Plan tomorrow (PlanTomorrow board): an evening minute to shape the next
 * day. Tomorrow's practices in time order with why they're there, a nudge
 * where you keep starting later or run into a meeting, Set the plan or Repeat
 * today's. Tasks with a time and Google's events are there to plan around.
 * Everything set here is for that day only (one-day moves).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanTomorrowScreen(
    day: Long,
    habitsVm: HabitsViewModel,
    onClose: () -> Unit,
    onPlansChanged: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as MeruApp
    val repo = app.repository
    val google = app.googleCalendar
    val habits by remember { repo.allHabits }.collectAsStateWithLifecycle(emptyList())
    val book by remember { repo.planBook }.collectAsStateWithLifecycle(PlanBook.EMPTY)
    val plans by habitsVm.plans.collectAsStateWithLifecycle()
    val moments by habitsVm.moments.collectAsStateWithLifecycle()
    val is24 = rememberIs24Hour()
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val density = LocalDensity.current

    val nowMillis = remember { devNow() ?: System.currentTimeMillis() }
    val today = Schedule.startOfDayMillis(nowMillis)
    val nowMinute = CalendarModel.minuteOf(nowMillis, today)
    val isTomorrow = day == CalendarModel.nextDay(today)
    val weekday = CalendarModel.localDate(day).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())

    // Times set here, by habit; null = back to the plan. Nothing is written until Set.
    var moves by remember { mutableStateOf(emptyMap<Long, Int?>()) }
    var kept by remember { mutableStateOf(emptySet<Long>()) }
    var editing by remember { mutableStateOf<PlanRow?>(null) }

    val momentName = remember(moments) { moments.associate { it.id to it.name } }
    val titles = remember(habits) { habits.associate { it.id to it.title } }
    val base = remember(habits, book, plans, day) {
        val scores = plans.mapValues { it.value.score }
        CalendarModel.habitDays(habits.filter { !it.deleted }, day, today, nowMinute, book, scores)
            .filter { it.window != null && it.mark != Mark.REST }
            .map { hd ->
                val h = hd.habit
                PlanRow(
                    habit = h,
                    minute = hd.window!!.startMinute,
                    length = CalendarModel.displayMinutes(h),
                    sub = whyWords(h, book, day, momentName, titles),
                    suggestion = CalendarModel.suggestion(h, scores[h.id], book, day),
                )
            }
    }
    val rows = base.map { r -> moves[r.habit.id]?.let { r.copy(minute = it) } ?: r }.sortedBy { it.minute }

    // What's already on that day: tasks with a time, and events.
    val tasks by remember { repo.watched.tasks }.collectAsStateWithLifecycle(emptyList())
    val chosen by google.choices.state.collectAsStateWithLifecycle()
    var retry by remember { mutableStateOf(0) }
    val connect = rememberCalendarConnect(google)
    val events = rememberEvents(google, day, CalendarModel.nextDay(day), retry)
    val zone = ZoneId.systemDefault()
    val date = CalendarModel.localDate(day)
    val already = remember(tasks, events, book, moments, day, is24) {
        CalendarModel.day(emptyList(), emptyMap(), book, moments, tasks, day, today, nowMillis, is24, google = events)
    }
    val fixed = remember(already) {
        already.allDay.mapNotNull { r -> r.event?.let { PlanLine.Fixed(it.title, listOfNotNull(it.source.name, it.untilWords(date, zone)).joinToString(" · "), "all day", -1, it) } } +
            already.blocks.filter { it.event != null || (it.task != null && !it.task.done) }.map { b ->
                val length = b.event?.let { ((it.end - it.begin) / 60_000L).toInt() } ?: 0
                PlanLine.Fixed(b.title, b.event?.let { e -> listOfNotNull(e.source.name, lengthWords(length).takeIf { length > 0 }).joinToString(" · ") } ?: "Task", clockWords(b.from, is24), b.from, b.event)
            }
    }
    val lines = (rows.map { PlanLine.Habit(it) } + fixed).sortedWith(compareBy({ it.minute }, { it is PlanLine.Habit }))
    val busy = already.blocks.mapNotNull { b -> b.event?.takeIf { !it.free }?.let { Busy(if (it.busyOnly) "a busy time" else it.title, b.from, b.to) } }
    val taskTimes = already.blocks.filter { it.task != null && !it.task.done }.map { it.from to it.to }
    // Keeping a time through a clash is settled for that time only.
    var through by remember { mutableStateOf(emptySet<Pair<Long, Int>>()) }
    var event by remember { mutableStateOf<CalEvent?>(null) }
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    fun clashOf(r: PlanRow): Clash? {
        if (r.habit.id to r.minute in through) return null
        val others = rows.filter { it.habit.id != r.habit.id }.map { it.minute to it.minute + it.length } + taskTimes
        // With a calendar unread, a time that looks open may not be.
        return clash(r.minute, r.length, busy, others, CalendarModel.wake(moments), CalendarModel.bed(moments))?.let { if (events.complete) it else it.copy(start = null) }
    }

    var dragId by remember { mutableStateOf<Long?>(null) }
    var dragDy by remember { mutableFloatStateOf(0f) }

    fun swap(a: PlanRow, b: PlanRow) {
        moves = moves + (a.habit.id to b.minute) + (b.habit.id to a.minute)
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val hairline = CalColors.hairline

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = dragId == null)) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val kicker = if (isTomorrow) {
                    (if (nowMinute >= 17 * 60) "TONIGHT · " else "TODAY · ") + clockWords(nowMinute, is24).uppercase(Locale.getDefault())
                } else {
                    CalendarModel.dayLabel(day).uppercase(Locale.getDefault())
                }
                Text(kicker, style = MeruMono.kicker, color = ink2, modifier = Modifier.weight(1f))
                LiveButton()
                IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.Close, "Close", tint = ink2, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(
                    "Shape $weekday",
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 30.sp, lineHeight = 36.sp),
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    if (isTomorrow) "Two minutes ${if (nowMinute >= 17 * 60) "tonight" else "now"}, no guessing tomorrow. Practices follow your moments."
                    else "Two minutes now, no guessing that day. Practices follow your moments.",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
                    color = ink2,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            // Day bar: each practice as a band in its colour.
            val start = moments.minOfOrNull { it.minuteOfDay }?.let { (it / 60) * 60 } ?: (6 * 60)
            val end = moments.maxOfOrNull { it.minuteOfDay }?.let { ((it + 59) / 60) * 60 } ?: (23 * 60)
            val span = (end - start).coerceAtLeast(60)
            val bands = rows.map { r -> Triple(((r.minute - start).toFloat() / span).coerceIn(0f, 1f), (r.length.toFloat() / span).coerceAtLeast(0.008f), habitAccent(r.habit).main) }
            val taken = already.blocks.filter { it.event != null }.map { b -> ((b.from - start).toFloat() / span).coerceIn(0f, 1f) to ((minOf(b.to, end) - maxOf(b.from, start)).toFloat() / span).coerceAtLeast(0.009f) }
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(CalColors.sunken)
                        .drawBehind {
                            bands.forEach { (x, w, c) -> drawRect(c, Offset(x * size.width, 0f), Size(w * size.width, size.height)) }
                            taken.forEach { (x, w) -> drawRect(ink2, Offset(x * size.width, 0f), Size(w * size.width, size.height)) }
                        }
                        .semantics { contentDescription = "${rows.size} practices" + (if (taken.isEmpty()) "" else if (taken.size == 1) " and 1 event" else " and ${taken.size} events") + " planned between ${clockWords(start, is24)} and ${clockWords(end, is24)}" },
                )
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    val style = MeruMono.kicker.copy(fontSize = 10.5.sp, letterSpacing = 0.sp)
                    listOf(start, 12 * 60, 18 * 60, end).forEach { Text(clockWords(it, is24), style = style, color = ink2) }
                }
            }

            val used = rows.mapNotNull { r -> book.versionFor(r.habit, day).takeIf { it.planKind == PlanKind.MOMENT.ordinal }?.momentId }.toSet()
            val dayMoments = moments.filter { it.id in used }.sortedBy { it.minuteOfDay }
            if (dayMoments.isNotEmpty()) {
                Label("MOMENTS", Modifier.padding(start = 20.dp, top = 16.dp))
                Row(
                    Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    dayMoments.forEach { m ->
                        val shape = RoundedCornerShape(17.dp)
                        Row(
                            Modifier.height(34.dp).elevation(Elevation.E1, shape).clip(shape).background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MomentDiamond(size = 8.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(m.name, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold))
                            Spacer(Modifier.width(6.dp))
                            Text(clockWords(m.minuteOfDay, is24), style = MeruMono.kicker.copy(fontSize = 12.sp, letterSpacing = 0.sp), color = ink2)
                        }
                    }
                }
            }

            if (events.access != Access.NONE) CalendarNotice(events, chosen, weekday, onConnect = connect, onNotNow = {}, onStop = { google.choices.save(emptyList()) }, onRetry = { retry++ })

            Label(if (isTomorrow) "TOMORROW" else weekday.uppercase(Locale.getDefault()), Modifier.padding(start = 20.dp, top = 18.dp))
            Column(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                    .fillMaxWidth()
                    .elevation(Elevation.E1, CardShape)
                    .clip(CardShape)
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                if (lines.isEmpty()) {
                    Text("Nothing has a time on $weekday yet.", style = MaterialTheme.typography.bodySmall, color = ink2, modifier = Modifier.padding(16.dp))
                }
                fun suggestionOf(r: PlanRow) = r.suggestion?.takeIf { r.habit.id !in kept && r.habit.id !in moves && clashOf(r) == null }
                lines.forEachIndexed { at, line ->
                    if (line is PlanLine.Fixed) {
                        FixedRow(line, divider = at > 0, onClick = line.event?.let { e -> { event = e } })
                        return@forEachIndexed
                    }
                    val r = (line as PlanLine.Habit).row
                    val i = rows.indexOf(r)
                    val hit = clashOf(r)
                    val s = suggestionOf(r)
                    val dragging = dragId == r.habit.id
                    Column(
                        Modifier
                            .zIndex(if (dragging) 2f else 0f)
                            .graphicsLayer { if (dragging) translationY = dragDy * density.density }
                            .then(if (s != null) Modifier.padding(vertical = 2.dp) else Modifier),
                    ) {
                        if (at > 0 && s == null && (lines[at - 1] as? PlanLine.Habit)?.let { suggestionOf(it.row) } == null) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(hairline))
                        }
                        val rowMod = if (s != null) {
                            Modifier
                                .offset(x = (-4).dp)
                                .padding(end = 0.dp)
                                .fillMaxWidth()
                                .elevation(Elevation.E2, RoundedCornerShape(16.dp))
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(start = 10.dp, end = 16.dp, top = 10.dp, bottom = 12.dp)
                        } else {
                            Modifier.fillMaxWidth().heightIn(min = ROW_DP.dp).padding(start = 6.dp, end = 12.dp)
                        }
                        Column(rowMod) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = if (s != null) 0.dp else ROW_DP.dp)
                                    .clickable(onClickLabel = "Change the time for $weekday", onClick = { editing = r })
                                    .semantics(mergeDescendants = true) {
                                        contentDescription = "${titleWords(r.habit)}, ${hit?.words(is24) ?: if (r.habit.id in moves) "just for $weekday" else r.sub}, ${clockWords(r.minute, is24)}"
                                        customActions = listOfNotNull(
                                            rows.getOrNull(i - 1)?.let { prev -> CustomAccessibilityAction("Move earlier") { swap(r, prev); true } },
                                            rows.getOrNull(i + 1)?.let { next -> CustomAccessibilityAction("Move later") { swap(r, next); true } },
                                        )
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .size(width = 20.dp, height = 44.dp)
                                        .pointerInput(r.habit.id, lines) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    dragId = r.habit.id
                                                    dragDy = 0f
                                                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                                },
                                                onDrag = { change, amount ->
                                                    change.consume()
                                                    dragDy += amount.y / density.density
                                                    // Habits trade places with each other, past any meeting between them.
                                                    val below = rows.getOrNull(i + 1)
                                                    val above = rows.getOrNull(i - 1)
                                                    fun away(other: PlanRow) = kotlin.math.abs(lines.indexOfFirst { it is PlanLine.Habit && it.row == other } - at) * ROW_DP
                                                    if (below != null && dragDy > away(below) - ROW_DP / 2) {
                                                        dragDy -= away(below); swap(r, below)
                                                    } else if (above != null && dragDy < -(away(above) - ROW_DP / 2)) {
                                                        dragDy += away(above); swap(r, above)
                                                    }
                                                },
                                                onDragEnd = { dragId = null; dragDy = 0f },
                                                onDragCancel = { dragId = null; dragDy = 0f },
                                            )
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.DragIndicator, "Hold and drag to reorder", tint = Roles.ink3, modifier = Modifier.size(14.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Box(Modifier.size(8.dp).clip(CircleShape).background(habitAccent(r.habit).main))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(titleWords(r.habit), style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (hit != null) {
                                        Text(
                                            hit.words(is24),
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold),
                                            color = ink,
                                        )
                                    } else if (s != null) {
                                        Text(
                                            "You started after ${clockWords(s.usualStart, is24)} on ${s.late} of ${s.of} days",
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold),
                                            color = if (isDarkScheme) InkSaffron.SaffronLight else InkSaffron.SaffronText,
                                        )
                                    } else {
                                        Text(
                                            if (r.habit.id in moves) "Just for $weekday" else r.sub,
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                                            color = ink2,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    clockWords(r.minute, is24),
                                    style = MeruMono.kicker.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp, textDecoration = if (s != null) TextDecoration.LineThrough else null),
                                    color = if (s != null) ink2 else ink,
                                )
                            }
                            if (hit != null) {
                                FlowRow(Modifier.padding(start = 48.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    hit.start?.let { to -> SmallButton("Start at ${CalendarModel.shortClock(to, is24)}", filled = true, height = 36.dp, radius = 12.dp, side = 12.dp, size = 12.5f) { moves = moves + (r.habit.id to to) } }
                                    SmallButton("Keep ${CalendarModel.shortClock(r.minute, is24)}", filled = false, height = 36.dp, radius = 12.dp, side = 12.dp, size = 12.5f) { through = through + (r.habit.id to r.minute) }
                                }
                            }
                            if (s != null) {
                                Row(Modifier.padding(start = 38.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Pill("Move to ${clockWords(s.minute, is24)}", ink = true) { moves = moves + (r.habit.id to s.minute) }
                                    Pill("Keep " + (anchorOf(r.habit, book, day, momentName, titles) ?: "at " + clockWords(r.minute, is24)), ink = false) { kept = kept + r.habit.id }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(150.dp))
        }

        com.chiraglabs.meru.ui.components.MeruSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 150.dp).fillMaxWidth())

        // Pinned to the bottom: set the day, or copy today's.
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, InkSaffron.Ink.copy(alpha = 0.06f)), startY = -24.dp.toPx(), endY = 0f),
                        Offset(0f, -24.dp.toPx()),
                        Size(size.width, 24.dp.toPx()),
                    )
                }
                .background(MaterialTheme.colorScheme.background)
                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 30.dp),
        ) {
            val shape = RoundedCornerShape(16.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(shape)
                    .background(ink)
                    .clickable(role = Role.Button) {
                        scope.launch {
                            repo.setDayPlan(day, moves)
                            onPlansChanged()
                            onClose()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("Set $weekday's plan", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.background)
            }
            // Shaping today itself, there's no "today's plan" to repeat.
            if (day != today) Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .height(40.dp)
                        .clickable(role = Role.Button) {
                            scope.launch {
                                repo.repeatDayPlan(today, day)
                                onPlansChanged()
                                onClose()
                            }
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Repeat today's plan",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline),
                        color = ink,
                    )
                }
            }
        }
    }

    event?.let { e ->
        EventSheet(
            e, overlapWords(e, already.blocks, is24), CalendarModel.localDate(today), is24, google, app.calendarEditor,
            onEdit = null,
            onGone = {
                event = null
                scope.launch { snackbar.showNote("That event isn’t on your calendar any more.") }
            },
            onNoApp = {
                event = null
                scope.launch { snackbar.showNote("No app on this phone can open it.") }
            },
            onDismiss = { event = null },
        )
    }

    editing?.let { r ->
        TimeOfDayDialog(
            title = "${r.habit.title} on $weekday",
            initialMinutes = r.minute,
            onConfirm = { m ->
                moves = moves + (r.habit.id to m)
                editing = null
            },
            onDismiss = { editing = null },
            onClear = if (r.habit.id in moves) ({ moves = moves - r.habit.id; editing = null }) else null,
        )
    }
}

/** A task or event on the day: seen, not moved from here. */
@Composable
private fun FixedRow(line: PlanLine.Fixed, divider: Boolean, onClick: (() -> Unit)?) {
    val look = if (line.event != null) ItemLook.EVENT else ItemLook.TASK
    val paint = itemPaint(look, null)
    Column {
        if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(CalColors.hairline))
        Row(
            Modifier.fillMaxWidth().background(paint.fill)
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = "Open event", onClick = onClick) else Modifier)
                .semantics(mergeDescendants = true) {}
                .heightIn(min = ROW_DP.dp).padding(start = 34.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ItemMark(look, null, paint, event = line.event)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(line.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line.sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = paint.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Text(line.time, style = MeruMono.kicker.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp))
        }
    }
}

@Composable
private fun Label(text: String, modifier: Modifier) {
    Text(text, style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp), modifier = modifier)
}

@Composable
private fun Pill(label: String, ink: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier
            .height(36.dp)
            .then(if (ink) Modifier else Modifier.elevation(Elevation.E1, shape))
            .clip(shape)
            .background(if (ink) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold),
            color = if (ink) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

/** "Meditate · 20 min" · "Read · 20 pages" · "Digital sunset". */
private fun titleWords(h: HabitEntity): String = when (h.trackingMode) {
    TrackingMode.MINUTES.ordinal -> "${h.title} · ${PlanScore.dayGoal(h).toInt()} min"
    TrackingMode.COUNT.ordinal -> "${h.title} · ${Schedule.formatAmount(PlanScore.dayGoal(h))} ${h.unit.ifBlank { "times" }}"
    else -> h.title
}

private fun anchorOf(h: HabitEntity, book: PlanBook, day: Long, momentName: Map<Long, String>, titles: Map<Long, String>): String? =
    CalendarModel.anchorWords(h, book, day, momentName, titles)

/** "After coffee" · "After Meditate" · "Before bedtime" · "Weekdays". */
private fun whyWords(h: HabitEntity, book: PlanBook, day: Long, momentName: Map<Long, String>, titles: Map<Long, String>): String =
    CalendarModel.anchorWords(h, book, day, momentName, titles)?.replaceFirstChar { it.uppercase() } ?: daysPhrase(h)
