package com.chiraglabs.meru.ui.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.components.MeruFab
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSnackbarHost
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.components.showNote
import com.chiraglabs.meru.ui.components.showUndo
import com.chiraglabs.meru.ui.habits.HabitsViewModel
import com.chiraglabs.meru.ui.tasks.TasksViewModel
import com.chiraglabs.meru.ui.today.devNow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

enum class CalView(val label: String) { DAY("Day"), WEEK("Week"), MONTH("Month") }

/**
 * What the Add at a time sheet is placing, and where: the timeline draws it
 * as a ghost block ([length] minutes, a square for a task) while the sheet is
 * open. [habitId] is the habit picked in Habit mode.
 */
data class AddAt(
    val day: Long,
    val minute: Int,
    val length: Int = 30,
    val title: String = "",
    val habitId: Long? = null,
    val task: Boolean = true,
)

/** A Google event being looked at, and the day it was tapped on. */
data class EventAt(val event: CalEvent, val day: Long)

/** A block let go at a new time: the Move sheet asks how far the move reaches. */
data class MoveAsk(val block: DayBlock, val day: Long, val minute: Int)

/**
 * Calendar (canvas "Meru one calendar"): one header with ‹ › and the Day ·
 * Week · Month switch, the Add at a time FAB, and the sheets for adding and
 * moving. Google's events show beside Meru's own things. Every write offers Undo.
 */
@Composable
fun CalendarScreen(
    habitsVm: HabitsViewModel,
    tasksVm: TasksViewModel,
    onOpenHistory: (Long) -> Unit,
    onOpenTimer: (habitId: Long, title: String, icon: String, limitSeconds: Int?, colorKey: String) -> Unit,
    onPlanDay: (Long) -> Unit,
    onEditDay: (Long) -> Unit,
    onPlansChanged: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    /** The Calendar widget's day: Calendar shows it, in Day. */
    openDay: Long? = null,
    onOpenDayShown: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as MeruApp
    val repo = app.repository
    val google = app.googleCalendar
    val habits by remember { repo.allHabits }.collectAsStateWithLifecycle(emptyList())
    val book by remember { repo.planBook }.collectAsStateWithLifecycle(PlanBook.EMPTY)
    val plans by habitsVm.plans.collectAsStateWithLifecycle()
    val moments by habitsVm.moments.collectAsStateWithLifecycle()
    val rows by habitsVm.state.collectAsStateWithLifecycle()
    // Fully drawn once the day is on screen (startup metrics, Play vitals).
    androidx.activity.compose.ReportDrawnWhen { !rows.isLoading }
    val tasks by tasksVm.allTasks.collectAsStateWithLifecycle()
    val allTags by tasksVm.tags.collectAsStateWithLifecycle()
    val taskTagIds by tasksVm.taskTagIds.collectAsStateWithLifecycle()
    val is24 = rememberIs24Hour()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val nowMillis by produceState(devNow() ?: System.currentTimeMillis()) {
        while (true) {
            val now = devNow() ?: System.currentTimeMillis()
            value = now
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    val today = Schedule.startOfDayMillis(nowMillis)
    var view by rememberSaveable { mutableStateOf(CalView.DAY) }
    var selected by rememberSaveable { mutableStateOf(today) }
    var monthOf by rememberSaveable { mutableStateOf(today) }
    androidx.compose.runtime.LaunchedEffect(openDay) {
        if (openDay != null) {
            view = CalView.DAY
            selected = openDay
            monthOf = openDay
            onOpenDayShown()
        }
    }
    var adding by remember { mutableStateOf<AddAt?>(null) }
    var asking by remember { mutableStateOf<MoveAsk?>(null) }
    var editingTask by remember { mutableStateOf<TaskEntity?>(null) }
    var startFor by remember { mutableStateOf<Long?>(null) }
    var newHabitAt by remember { mutableStateOf<Int?>(null) }
    var event by remember { mutableStateOf<EventAt?>(null) }
    // Hidden only until Calendar is opened afresh, so nothing stays out of sight for good.
    var hidden by rememberSaveable { mutableStateOf(emptySet<Layer>()) }
    val chosen by google.choices.state.collectAsStateWithLifecycle()
    var retry by remember { mutableStateOf(0) }
    val connect = rememberCalendarConnect(google)
    // The whole month around the days shown, with the weeks that stick out of it.
    val shownMonth = CalendarModel.localDate(if (view == CalView.MONTH) monthOf else selected).withDayOfMonth(1)
    val events = shownMonth.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli().let { first ->
        rememberEvents(google, CalendarModel.plusDays(first, -7), CalendarModel.plusDays(first, 45), retry)
    }
    // While a block is dragged the FAB steps aside for "Let go at …".
    var dragging by remember { mutableStateOf(false) }

    val scores = remember(plans) { plans.mapValues { it.value.score } }
    val todayAmounts = remember(rows) { rows.rows.associate { it.habit.id to it.todayEffort } }
    val live = remember(habits) { habits.filter { !it.deleted } }

    fun undoable(message: String, detail: String? = null, undo: suspend () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showUndo(message, detail)) {
                undo()
                onPlansChanged()
            }
        }
    }

    /** Next quarter hour from now today; 9 am on other days. */
    fun defaultMinute(day: Long): Int {
        if (day != today) return 9 * 60
        val now = CalendarModel.minuteOf(nowMillis, today)
        return (((now + 14) / 15) * 15).coerceAtMost(23 * 60 + 45)
    }

    Box(Modifier.fillMaxSize()) {
        // Each view keeps its own place.
        val dayScroll = rememberScrollState()
        val weekScroll = rememberScrollState()
        val monthScroll = rememberScrollState()
        val scroll = when (view) {
            CalView.DAY -> dayScroll
            CalView.WEEK -> weekScroll
            CalView.MONTH -> monthScroll
        }
        Column(Modifier.fillMaxSize()) {
            val dayUi = remember(selected, live, book, scores, tasks, nowMillis, moments, todayAmounts, is24, events) {
                CalendarModel.day(live, scores, book, moments, tasks, selected, today, nowMillis, is24, todayAmounts, google = events)
            }
            // Week and Month read every day they show: worked out off the main thread,
            // the last one staying on screen until the next is ready.
            val weekUi by produceState<CalendarWeekUi?>(null, view, selected, live, book, scores, tasks, nowMillis, events) {
                if (view == CalView.WEEK) value = withContext(Dispatchers.Default) { CalendarModel.week(live, scores, book, tasks, selected, today, nowMillis, google = events) }
            }
            val monthUi by produceState<CalendarMonthUi?>(null, view, monthOf, live, book, scores, tasks, nowMillis, events) {
                if (view == CalView.MONTH) value = withContext(Dispatchers.Default) { CalendarModel.month(live, scores, book, tasks, monthOf, today, nowMillis, google = events) }
            }
            val headerKicker = when (view) {
                CalView.DAY -> adding?.let { "ADD AT " + clockWords(it.minute, is24).uppercase() }
                    ?: asking?.let { "MOVING " + it.block.title.uppercase() }
                    ?: dayUi.kicker
                CalView.WEEK -> weekUi?.kicker.orEmpty()
                CalView.MONTH -> monthUi?.kicker.orEmpty()
            }
            val headerTitle = when (view) {
                CalView.DAY -> dayUi.title
                CalView.WEEK -> weekUi?.title ?: CalendarModel.weekRange(CalendarModel.localDate(CalendarModel.weekDays(selected).first()), CalendarModel.localDate(CalendarModel.weekDays(selected).last()))
                CalView.MONTH -> monthUi?.title ?: CalendarModel.localDate(monthOf).let {
                    it.month.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, java.util.Locale.getDefault()) + " " + it.year
                }
            }
            val onPrevious = {
                when (view) {
                    CalView.DAY -> selected = CalendarModel.previousDay(selected)
                    CalView.WEEK -> selected = CalendarModel.plusDays(selected, -7)
                    CalView.MONTH -> { monthOf = CalendarModel.plusMonths(monthOf, -1); selected = monthOf }
                }
            }
            val onNext = {
                when (view) {
                    CalView.DAY -> selected = CalendarModel.nextDay(selected)
                    CalView.WEEK -> selected = CalendarModel.plusDays(selected, 7)
                    CalView.MONTH -> { monthOf = CalendarModel.plusMonths(monthOf, 1); selected = monthOf }
                }
            }
            val previous = when (view) { CalView.DAY -> "Previous day"; CalView.WEEK -> "Previous week"; CalView.MONTH -> "Previous month" }
            val next = when (view) { CalView.DAY -> "Next day"; CalView.WEEK -> "Next week"; CalView.MONTH -> "Next month" }
            val top = @Composable { CalendarHeader(
                onOpenSettings = onOpenSettings,
                pill = if (view == CalView.WEEK) "This week" else "Today",
                onPill = {
                    selected = today
                    monthOf = today
                    if (view == CalView.DAY) scope.launch { dayScroll.scrollTo(0) }
                },
                switch = {
                    MeruSegmented(
                        options = CalView.entries,
                        selectedOption = view,
                        onSelect = {
                            if (it == CalView.MONTH) monthOf = selected
                            // A sheet belongs to the view it was opened from.
                            asking = null
                            view = it
                        },
                        labelProvider = { it.label },
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                title = headerTitle,
                kicker = headerKicker,
                previous = previous,
                next = next,
                onPrevious = onPrevious,
                onNext = onNext,
            ) }
            val bar = @Composable {
                SmallTop(
                    title = if (view == CalView.DAY) CalendarModel.localDate(selected).format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMMM", java.util.Locale.getDefault())) else headerTitle,
                    words = if (view == CalView.DAY && adding == null && asking == null) nextWords(dayUi, is24) else headerKicker,
                    previous = previous, next = next, onPrevious = onPrevious, onNext = onNext,
                    onTop = { scope.launch { scroll.animateScrollTo(0) } },
                )
            }
            val layers = @Composable {
                Column {
                    LayerRow(hidden, events = events.access == Access.ON, onChange = { hidden = it })
                    CalendarNotice(
                        events, chosen,
                        stretch = when (view) {
                            CalView.DAY -> if (selected == today) "Today" else "This day"
                            CalView.WEEK -> "This week"
                            CalView.MONTH -> "This month"
                        },
                        onConnect = connect,
                        onNotNow = google.choices::closeOffer,
                        onStop = { google.choices.save(emptyList()) },
                        onRetry = { retry++ },
                    )
                }
            }
            when (view) {
                CalView.DAY -> DayView(
                    ui = remember(dayUi, hidden) { dayUi.without(hidden) },
                    top = top,
                    bar = bar,
                    layers = layers,
                    scroll = scroll,
                    is24 = is24,
                    adding = adding,
                    asking = asking,
                    onPickDay = { selected = it },
                    onAddAt = { minute -> adding = AddAt(selected, minute) },
                    onOpenBlock = { b ->
                        when {
                            b.event != null -> event = EventAt(b.event, selected)
                            b.task != null -> editingTask = b.task
                            b.habit != null -> onOpenHistory(b.habit.id)
                        }
                    },
                    onOpenAllDay = { r ->
                        when {
                            r.event != null -> event = EventAt(r.event, selected)
                            r.task != null -> editingTask = r.task
                            r.habit != null -> onOpenHistory(r.habit.id)
                        }
                    },
                    onStart = { b -> b.habit?.let { startFor = it.id } },
                    onLetGo = { b, minute ->
                        if (b.habit != null && minute != b.from) asking = MoveAsk(b, selected, minute)
                    },
                    onDragging = { dragging = it },
                )
                CalView.WEEK -> weekUi.let { ui ->
                    if (ui == null) TuckingPage(scroll, top, bar) { layers() } else WeekView(
                        ui = remember(ui, hidden) { ui.without(hidden) },
                        top = top,
                        bar = bar,
                        layers = layers,
                        scroll = scroll,
                        is24 = is24,
                        onOpenEvent = { e, day -> event = EventAt(e, day) },
                        onOpenItem = { item, day ->
                            when {
                                item.event != null -> event = EventAt(item.event, day)
                                item.task != null -> editingTask = item.task
                                item.habit != null -> onOpenHistory(item.habit.id)
                            }
                        },
                        onOpenDay = { selected = it; view = CalView.DAY },
                        onAddToDay = { selected = it; adding = AddAt(it, defaultMinute(it)) },
                    )
                }
                CalView.MONTH -> monthUi.let { ui ->
                    if (ui == null) TuckingPage(scroll, top, bar) { layers() } else MonthView(
                        ui = remember(ui, hidden) { ui.without(hidden) },
                        top = top,
                        bar = bar,
                        layers = layers,
                        scroll = scroll,
                        is24 = is24,
                        selected = selected,
                        onSelect = { day ->
                            selected = day
                            // A day of the month before or after turns the page to it.
                            monthOf = day
                        },
                        onOpenDay = { selected = it; view = CalView.DAY },
                        onOpenItem = { item ->
                            when {
                                item.event != null -> event = EventAt(item.event, selected)
                                item.task != null -> editingTask = item.task
                            }
                        },
                    )
                }
            }
        }
        if (!dragging) {
            MeruFab(
                onClick = { adding = AddAt(selected, defaultMinute(selected)) },
                contentDescription = "Add at a time",
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 16.dp),
            )
        }
        MeruSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp + 56.dp + 12.dp).fillMaxWidth())
    }

    adding?.let { at ->
        AddAtTimeSheet(
            at = at,
            habits = live,
            scores = scores,
            book = book,
            today = today,
            nowMillis = nowMillis,
            is24 = is24,
            allTags = allTags,
            onChange = { adding = it },
            onAddTask = { task, tagIds ->
                adding = null
                scope.launch {
                    val id = repo.saveTaskWithTags(task, tagIds)
                    val due = task.dueAt
                    val where = due?.let { d ->
                        val day = Schedule.startOfDayMillis(d)
                        clockWords(CalendarModel.minuteOf(d, day), is24) + if (day == today) " today" else " on " + CalendarModel.dayLabel(day)
                    }.orEmpty()
                    undoable("${task.title} added", where) { repo.deleteTask(id) }
                }
            },
            onHabit = { h, scope2, minute ->
                adding = null
                scope.launch {
                    val wasDay = at.day
                    when (scope2) {
                        HabitScope.JUST_DAY -> {
                            val before = repo.moveForDay(h, wasDay, minute)
                            onPlansChanged()
                            undoable("${h.title} at ${clockWords(minute, is24)}" + if (wasDay == today) " today" else " on ${CalendarModel.dayLabel(wasDay)}") {
                                repo.restoreDayPlan(h.id, wasDay, before)
                            }
                        }
                        HabitScope.EXTRA -> {
                            val keptThatDay = CalendarModel.habitDay(h, wasDay, today, CalendarModel.minuteOf(nowMillis, today), book, scores[h.id])?.mark == Mark.KEPT
                            val before = repo.addExtraSession(h, wasDay, minute, book.lengthMinutes(h))
                            onPlansChanged()
                            undoable(
                                "${h.title} ${if (keptThatDay) "again " else ""}at ${clockWords(minute, is24)}" + if (wasDay == today) " today" else " on ${CalendarModel.dayLabel(wasDay)}",
                                "Extra session",
                            ) { repo.removeExtraSession(h.id, wasDay, before) }
                        }
                        HabitScope.PLAN -> {
                            val keptToday = CalendarModel.habitDay(h, today, today, CalendarModel.minuteOf(nowMillis, today), book, scores[h.id])?.mark == Mark.KEPT
                            val (old, before) = repo.changePlanTime(h, minute, today, includeToday = !keptToday)
                            onPlansChanged()
                            undoable("${h.title} planned at ${clockWords(minute, is24)}", "From now on") { repo.undoPlanChange(old, today, before) }
                        }
                    }
                }
            },
            onNewHabit = { minute -> adding = null; newHabitAt = minute },
            onCreateTag = { name, colorKey, icon -> tasksVm.createTag(name, colorKey, icon) },
            onDismiss = { adding = null },
        )
    }

    event?.let { at ->
        val overlaps = remember(at, tasks, live, book, events) {
            overlapWords(at.event, CalendarModel.day(live, scores, book, moments, tasks, at.day, today, nowMillis, is24, google = events).blocks, is24)
        }
        EventSheet(
            at.event, overlaps, CalendarModel.localDate(today), is24, google,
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

    asking?.let { ask ->
        val h = ask.block.habit
        if (h != null) {
            MoveSheet(
                habit = h,
                score = scores[h.id],
                book = book,
                day = ask.day,
                today = today,
                from = ask.block.from,
                to = ask.minute,
                is24 = is24,
                onConfirm = { changePlan ->
                    asking = null
                    scope.launch {
                        if (changePlan) {
                            val (old, before) = repo.changePlanTime(h, ask.minute, today)
                            onPlansChanged()
                            undoable("${h.title} planned at ${clockWords(ask.minute, is24)}", "From now on") { repo.undoPlanChange(old, today, before) }
                        } else {
                            val before = repo.moveForDay(h, ask.day, ask.minute)
                            onPlansChanged()
                            undoable("${h.title} moved to ${clockWords(ask.minute, is24)}", if (ask.day == today) "Today only" else "That day only") {
                                repo.restoreDayPlan(h.id, ask.day, before)
                            }
                        }
                    }
                },
                onDismiss = { asking = null },
            )
        } else {
            LaunchedEffect(ask) { asking = null }
        }
    }

    editingTask?.let { t ->
        val tagIds = taskTagIds[t.id].orEmpty()
        com.chiraglabs.meru.ui.tasks.TaskEditSheet(
            initial = t,
            initialTagIds = tagIds,
            allTags = allTags,
            onSave = { task, ids ->
                tasksVm.saveTaskWithTags(task, ids)
                editingTask = null
            },
            onDelete = {
                tasksVm.delete(t.id)
                editingTask = null
            },
            onDismiss = { editingTask = null },
            onCreateTag = { name, colorKey, icon -> tasksVm.createTag(name, colorKey, icon) },
        )
    }

    startFor?.let { id -> rows.rows.firstOrNull { it.habit.id == id } }?.let { row ->
        com.chiraglabs.meru.ui.focus.StartOptions(
            habit = row.habit,
            info = plans[row.habit.id],
            goalMinutes = row.effectiveTarget,
            doneMinutes = row.todayEffort,
            onStarted = { limit -> onOpenTimer(row.habit.id, row.habit.title, row.habit.icon, limit, row.habit.colorKey) },
            onDismiss = { startFor = null },
        )
    }

    newHabitAt?.let { minute ->
        com.chiraglabs.meru.ui.habits.HabitEditorSheet(
            initial = null,
            allTags = rows.tags,
            newAtMinute = minute,
            onSave = { habit, tagIds ->
                habitsVm.saveHabitWithTags(habit, tagIds) { onPlansChanged() }
                newHabitAt = null
            },
            onCreateTag = { habitsVm.createTag(it) },
            onDelete = null,
            onDismiss = { newHabitAt = null },
        )
    }
}

/** How far a habit placed from the Add sheet reaches. */
enum class HabitScope { JUST_DAY, EXTRA, PLAN }

/** "3:00", "10:30", "7:42": the ink tag beside a time on the timeline (24-hour phones: 15:00). */
fun tagClock(minute: Int, is24: Boolean): String {
    val m = Math.floorMod(minute, 24 * 60)
    val h = m / 60
    val mm = (m % 60).toString().padStart(2, '0')
    return if (is24) "${h.toString().padStart(2, '0')}:$mm" else "${if (h % 12 == 0) 12 else h % 12}:$mm"
}
