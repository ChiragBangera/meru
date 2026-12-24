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
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.calendar.EventDraft
import com.chiraglabs.meru.calendar.EventEdit
import com.chiraglabs.meru.calendar.EventNow
import com.chiraglabs.meru.calendar.Hold
import com.chiraglabs.meru.calendar.Saved
import com.chiraglabs.meru.calendar.Undone
import com.chiraglabs.meru.calendar.Why
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.data.plannedFor
import com.chiraglabs.meru.live.MeruPlace
import com.chiraglabs.meru.plan.PlanClash
import com.chiraglabs.meru.plan.What
import com.chiraglabs.meru.ui.components.BottomButtons
import com.chiraglabs.meru.ui.components.MeruFab
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSnackbarHost
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.components.showNote
import com.chiraglabs.meru.ui.components.showUndo
import com.chiraglabs.meru.ui.habits.HabitsViewModel
import com.chiraglabs.meru.ui.tasks.TasksViewModel
import com.chiraglabs.meru.ui.today.devNow
import com.chiraglabs.meru.widget.CalendarWidget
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
    val kind: AddKind = AddKind.TASK,
    /** An all-day event has no place on the timeline. */
    val allDay: Boolean = false,
)

enum class AddKind(val label: String) { HABIT("Habit"), TASK("Task"), EVENT("Event") }

/** A Google event being looked at, and the day it was tapped on. */
data class EventAt(val event: CalEvent, val day: Long)

/** A block let go at a new time: the Move sheet asks how far the move reaches. */
data class MoveAsk(val block: DayBlock, val day: Long, val minute: Int)

/** An event being changed: what it [was] when opened, and what it became [meanwhile] if someone else changed it. */
private data class EditAt(val event: CalEvent, val was: EventNow, val meanwhile: EventNow? = null)

/** An event let go at a new time, waiting for a yes. */
private data class MoveAt(val event: CalEvent, val now: EventNow, val day: Long, val minute: Int)

/** An event that's saved without the reminder asked for. */
private data class Unreminded(val source: CalendarSource, val title: String, val lead: Int, val begin: Long, val added: Boolean, val retry: () -> Boolean, val done: () -> Unit)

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
    onEditDay: (Long) -> Unit,
    onPlansChanged: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    /** The Calendar widget's day: Calendar shows it, in Day. */
    openDay: Long? = null,
    /** What was tapped on the widget: a row's key, or CalendarWidget.ADD or ACCESS. */
    openItem: String? = null,
    onOpenDayShown: () -> Unit = {},
    /** A block is being moved: the hint takes the place of the bottom buttons. */
    onDragging: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as MeruApp
    val repo = app.repository
    val google = app.googleCalendar
    val habits by remember { repo.allHabits }.collectAsStateWithLifecycle(emptyList())
    val book by remember { repo.planBook }.collectAsStateWithLifecycle(PlanBook.EMPTY)
    val plans by habitsVm.plans.collectAsStateWithLifecycle()
    val planning by app.planHours.state.collectAsStateWithLifecycle()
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
    // The widget's row, + or line, until what it names has been read.
    var wanted by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(openDay, openItem) {
        if (openDay != null || openItem != null) {
            view = CalView.DAY
            selected = openDay ?: today
            monthOf = selected
            wanted = openItem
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
    val news = rememberNews(google, chosen)
    val connect = rememberCalendarConnect(google)
    // The whole month around the days shown, with the weeks that stick out of it.
    val shownMonth = CalendarModel.localDate(if (view == CalView.MONTH) monthOf else selected).withDayOfMonth(1)
    val events = shownMonth.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli().let { first ->
        rememberEvents(google, CalendarModel.plusDays(first, -7), CalendarModel.plusDays(first, 45), retry)
    }
    // What a meeting may have landed on, on the day shown.
    val planSeen = rememberDaySeen(CalendarModel.localDate(selected).takeIf { view == CalView.DAY && selected >= today }, habitsVm)
    // While a block is dragged the FAB steps aside for "Let go at …".
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(dragging) { onDragging(dragging) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onDragging(false) } }

    val scores = remember(plans) { plans.mapValues { it.value.score } }
    val todayAmounts = remember(rows) { rows.rows.associate { it.habit.id to it.todayEffort } }
    val live = remember(habits) { habits.filter { !it.deleted } }

    val editor = app.calendarEditor
    var editing by remember { mutableStateOf<EditAt?>(null) }
    var moving by remember { mutableStateOf<MoveAt?>(null) }
    var saving by remember { mutableStateOf(false) }
    var addProblem by remember { mutableStateOf<Pair<String, String>?>(null) }
    var saveProblem by remember { mutableStateOf<SaveProblem?>(null) }
    var unsure by remember { mutableStateOf<Saved.Unsure?>(null) }
    var unreminded by remember { mutableStateOf<Unreminded?>(null) }
    var afterAccess by remember { mutableStateOf<(() -> Unit)?>(null) }
    val write = rememberWriteAccess { yes -> if (yes) afterAccess?.invoke() else saveProblem = SaveProblem.NoAccess; afterAccess = null }
    fun note(words: String) { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showNote(words) } }

    fun undoable(message: String, detail: String? = null, undo: suspend () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showUndo(message, detail)) {
                undo()
                onPlansChanged()
            }
        }
    }

    /** Undo for an event. When the phone doesn't answer it's offered again; what someone else changed since is [kept]. */
    fun undoableEvent(message: String, detail: String?, kept: String, undo: () -> Undone) {
        undoable(message, detail) {
            when (withContext(Dispatchers.IO) { undo() }) {
                Undone.CHANGED -> note(kept)
                Undone.NO_ANSWER -> undoableEvent("Your phone’s calendar didn’t answer", "Try Undo again.", kept, undo)
                Undone.DONE, Undone.GONE -> Unit
            }
        }
    }

    /** Says an event was added, with Undo that removes it unless it has changed since. */
    fun added(id: Long, source: CalendarSource, draft: EventDraft) {
        adding = null; unsure = null; unreminded = null; addProblem = null
        undoableEvent("${draft.title} added to ${source.name}", addedWords(draft, CalendarModel.localDate(today), is24, context.online()), "It has changed since, so it’s still in ${source.name}.") { editor.remove(id, draft) }
    }

    fun showAdded(result: Saved, source: CalendarSource, draft: EventDraft) {
        when (result) {
            is Saved.Done -> added(result.id, source, draft)
            is Saved.NoReminder -> {
                adding = null; unsure = null
                unreminded = Unreminded(source, draft.title, draft.lead, draft.begin, added = true, { editor.remind(result.id, draft.lead) }) { added(result.id, source, draft) }
            }
            is Saved.Unsure -> unsure = result
            is Saved.Refused -> { unsure = null; addProblem = "It wasn’t added" to "Your phone’s calendar didn’t take it, so there’s nothing to undo. You can try again." }
            else -> Unit
        }
    }

    fun addEvent(source: CalendarSource, draft: EventDraft) {
        if (saving) return
        saving = true; addProblem = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { editor.add(source, draft) }
            saving = false
            showAdded(result, source, draft)
        }
    }

    fun looking(e: CalEvent) { event = EventAt(e, selected) }

    /** Saves a change to an event, from Edit or a drag. Nothing is written over what someone else did meanwhile. */
    fun saveChange(event: CalEvent, was: EventNow, edit: EventEdit, moved: Boolean) {
        if (saving) return
        saveProblem = null
        if (!editor.allowed()) { afterAccess = { saveChange(event, was, edit, moved) }; write(); return }
        saving = true
        scope.launch {
            val (result, after) = withContext(Dispatchers.IO) { editor.change(event, was, edit).let { it to if (it is Saved.Done || it is Saved.NoReminder) editor.open(event) else null } }
            saving = false
            fun close() { editing = null; moving = null; asking = null; unreminded = null }
            fun saved(now: EventNow?) {
                close()
                val name = edit.title.ifBlank { "Event" }
                val draft = EventDraft(name, edit.begin, edit.end, was.allDay, lead = (now ?: was).lead)
                val clock = clockWords(CalendarModel.minuteOf(edit.begin, edit.begin), is24)
                undoableEvent(if (moved) "$name moved to $clock" else "$name saved to ${event.source.name}", addedWords(draft, CalendarModel.localDate(today), is24, context.online()), "It was changed again, so it stays as it is.") {
                    if (now == null) Undone.CHANGED else editor.putBack(event, was, now)
                }
            }
            when (result) {
                is Saved.Done -> saved(after)
                is Saved.NoReminder -> {
                    close()
                    val lead = edit.leads.values.firstOrNull() ?: edit.extra
                    unreminded = Unreminded(event.source, edit.title, lead, edit.begin, added = false, retry = {
                        editor.open(event)?.let { now -> editor.change(event, now, EventEdit(now.title, now.place, now.begin, now.end, edit.leads.filterKeys { id -> now.alerts.any { it.id == id } }, edit.extra)) } is Saved.Done
                    }) { unreminded = null; scope.launch { saved(withContext(Dispatchers.IO) { editor.open(event) }) } }
                }
                is Saved.Changed -> { moving = null; asking = null; editing = EditAt(event, was, result.now).takeIf { !moved }; if (moved) note("It changed meanwhile, so it wasn’t moved.") }
                is Saved.Held -> { close(); looking(event) }
                Saved.Gone -> { close(); note("That event was deleted, so nothing was saved.") }
                is Saved.Refused -> saveProblem = when (result.why) {
                    Why.ACCESS -> SaveProblem.NoAccess
                    Why.UNCLEAR -> SaveProblem.Said("Meru can’t tell if it was saved", "Look in Google Calendar before you change it again.")
                    else -> SaveProblem.Said("It wasn’t saved", "Your phone’s calendar didn’t take the change, so nothing is different. You can try again.")
                }
                is Saved.Unsure -> Unit
            }
        }
    }

    /** What else is on if [event] were at another time, on whichever day that is. */
    suspend fun around(event: CalEvent, begin: Long, end: Long): List<DayBlock> = withContext(Dispatchers.IO) {
        val day = Schedule.startOfDayMillis(begin)
        val there = google.read(day, CalendarModel.nextDay(day), without = event)
        val moved = event.copy(begin = begin, end = end)
        val read = there.copy(events = there.events + moved)
        overlapping(moved, CalendarModel.day(live, scores, book, tasks, day, today, nowMillis, is24, google = read).blocks)
    }

    /** Dropped on a meeting on purpose: no card about that. */
    fun keepOver(day: Long, key: String, from: Int, to: Int) {
        val seen = planSeen?.takeIf { it.facts.day.date == CalendarModel.localDate(day) } ?: return
        if (seen.facts.day.taken.any { it.what == What.EVENT && it.from < to && it.to > from }) app.planHours.keep(seen.facts.day.date, key)
    }

    fun letGo(b: DayBlock, minute: Int) {
        val e = b.event
        val t = b.task
        if (minute == b.from) return
        when {
            b.habit != null -> asking = MoveAsk(b, selected, minute)
            // Tasks move at once: they're only the person's own.
            t != null -> scope.launch {
                val planned = t.plannedFor(CalendarModel.localDate(today)) == CalendarModel.localDate(selected)
                val old = (if (planned) repo.movePlannedTask(t.id, minute) else repo.moveTask(t.id, clockMoment(selected, minute), System.currentTimeMillis())) ?: return@launch
                if (planned) keepOver(selected, "t:${t.id}", minute, minute + b.to - b.from)
                undoable("${t.title} moved to ${clockWords(minute, is24)}") { repo.restoreTaskPlacement(old) }
            }
            e != null -> {
                asking = MoveAsk(b, selected, minute)
                scope.launch {
                    val now = withContext(Dispatchers.IO) { editor.open(e) }
                    when {
                        now == null -> { asking = null; note("That event isn’t on your calendar any more.") }
                        now.hold != Hold.NONE -> { asking = null; event = EventAt(e, selected) }
                        else -> moving = MoveAt(e, now, selected, minute)
                    }
                }
            }
        }
    }

    /** Next quarter hour from now today; 9 am on other days. */
    fun defaultMinute(day: Long): Int {
        if (day != today) return 9 * 60
        val now = CalendarModel.minuteOf(nowMillis, today)
        return (((now + 14) / 15) * 15).coerceAtMost(23 * 60 + 45)
    }

    // Opens what the widget was tapped on. Only its key came along: the thing may have changed or gone since.
    LaunchedEffect(wanted, events, tasks) {
        val key = wanted ?: return@LaunchedEffect
        val id = key.split(":").getOrNull(1)?.toLongOrNull()
        when {
            key == CalendarWidget.ADD -> adding = AddAt(selected, defaultMinute(selected))
            key == CalendarWidget.ACCESS -> if (events.access == Access.OFF) connect()
            // From the separate voice app. It only opens the list: access is asked for with a tap here.
            key == MeruPlace.CHOOSE -> if (google.allowed()) connect()
            key.startsWith("g:") -> {
                val found = events.events.firstOrNull { it.key == key }
                if (found == null && events.loading) return@LaunchedEffect
                if (found != null) event = EventAt(found, selected) else {
                    // The days may only just have changed, with the read for them about to start.
                    delay(400)
                    if (events.access == Access.ON) note("That event isn’t on your calendar any more.")
                }
            }
            key.startsWith("t:") || key.startsWith("r:") -> editingTask = tasks.firstOrNull { it.id == id } ?: return@LaunchedEffect
            id != null -> onOpenHistory(id)
        }
        wanted = null
    }
    // Turning access on or off here shows on the widget too.
    LaunchedEffect(events.access) { CalendarWidget.refreshAsync(app) }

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
            val dayUi = remember(selected, live, book, scores, tasks, nowMillis, planning.hours, todayAmounts, is24, events) {
                CalendarModel.day(live, scores, book, tasks, selected, today, nowMillis, is24, todayAmounts, google = events, until = planning.hours?.until)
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
                CalView.DAY -> adding?.let { if (it.allDay) "ADD AN ALL-DAY EVENT" else "ADD AT " + clockWords(it.minute, is24).uppercase() }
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
                    title = if (view == CalView.DAY) CalendarModel.barDate(selected) else headerTitle,
                    words = if (view == CalView.DAY && adding == null && asking == null) nextWords(dayUi, is24) else headerKicker,
                    previous = previous, next = next, onPrevious = onPrevious, onNext = onNext,
                    onTop = { scope.launch { scroll.animateScrollTo(0) } },
                )
            }
            val layers = @Composable {
                Column {
                    LayerRow(hidden, events = events.access == Access.ON, onChange = { hidden = it })
                    planSeen?.let { PlanClash.of(it, is24) }?.let { c -> ClashCard(c, CalendarModel.localDate(selected), snackbar, scope) }
                    CalendarNotice(
                        events, chosen,
                        stretch = when (view) {
                            CalView.DAY -> if (selected == today) "Today" else "This day"
                            CalView.WEEK -> "This week"
                            CalView.MONTH -> "This month"
                        },
                        editor = editor, choices = google.choices,
                        freeTime = view == CalView.DAY,
                        news = news, onNew = { app.follow.meet() },
                        onConnect = connect,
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
                    // Only whether there is one: which words it has is CalendarNotice's.
                    notice = if (events.loading) null else noticeOf(events, chosen, "", freeTime = true, refused = emptyList(), news = news) != null,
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
                    onLetGo = ::letGo,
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
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = BottomButtons.Side, bottom = BottomButtons.NewBottom),
            )
        }
        MeruSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = BottomButtons.Clear).fillMaxWidth())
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
            onAddEvent = ::addEvent,
            saving = saving,
            problem = addProblem,
            onDismiss = { adding = null; addProblem = null },
        )
    }

    unsure?.let { u ->
        NotSureSheet(
            u, is24, saving,
            onCheck = {
                saving = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) { editor.look(u.trace) }
                    saving = false
                    showAdded(result, u.trace.source, u.trace.draft)
                }
            },
            onOpen = { if (!context.openCalendarAt(u.trace.draft.begin)) note("No app on this phone can open it.") },
            onDismiss = { unsure = null; adding = null },
        )
    }

    unreminded?.let { u ->
        NoReminderSheet(u.source, u.title, u.lead, u.begin, is24, saving, u.added, onRetry = {
            saving = true
            scope.launch {
                val stored = withContext(Dispatchers.IO) { u.retry() }
                saving = false
                if (stored) u.done()
            }
        }, onLeave = { unreminded = null })
    }

    editing?.let { at ->
        EventEditSheet(
            at.event.source, at.was, today, is24, saving, saveProblem, at.meanwhile,
            overlaps = { begin, end -> around(at.event, begin, end) },
            onSave = { edit -> if (at.meanwhile == null) saveChange(at.event, at.was, edit, moved = false) else saveChange(at.event, at.meanwhile, edit.onto(at.was, at.meanwhile), moved = false) },
            onUsual = { lead -> scope.launch { app.settings.setRemindBefore(lead) } },
            onDismiss = { editing = null; saveProblem = null },
        )
    }

    moving?.let { at ->
        MoveEventSheet(
            at.event.source, at.now, at.day, at.minute, is24, saving, saveProblem,
            overlaps = { begin, end -> around(at.event, begin, end) },
            onMove = { saveChange(at.event, at.now, it, moved = true) },
            onDismiss = { moving = null; asking = null; saveProblem = null },
        )
    }

    event?.let { at ->
        val overlaps = remember(at, tasks, live, book, events) {
            overlapWords(at.event, CalendarModel.day(live, scores, book, tasks, at.day, today, nowMillis, is24, google = events).blocks, is24)
        }
        EventSheet(
            at.event, overlaps, CalendarModel.localDate(today), is24, google, editor,
            onEdit = { now -> event = null; saveProblem = null; editing = EditAt(at.event, now) },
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
                            keepOver(ask.day, "h:${h.id}", ask.minute, ask.minute + ask.block.to - ask.block.from)
                            onPlansChanged()
                            undoable("${h.title} moved to ${clockWords(ask.minute, is24)}", if (ask.day == today) "Today only" else "That day only") {
                                repo.restoreDayPlan(h.id, ask.day, before)
                            }
                        }
                    }
                },
                onDismiss = { asking = null },
            )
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
