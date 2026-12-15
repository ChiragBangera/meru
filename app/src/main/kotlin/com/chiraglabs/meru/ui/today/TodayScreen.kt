package com.chiraglabs.meru.ui.today

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate as rotateDraw
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.timer.SessionTimerService
import com.chiraglabs.meru.timer.TimerStateHolder
import com.chiraglabs.meru.timer.formatClock
import com.chiraglabs.meru.ui.components.HabitIcon
import com.chiraglabs.meru.ui.components.HeaderTool
import com.chiraglabs.meru.ui.components.MeruFab
import com.chiraglabs.meru.ui.components.MeruScreenHeader
import com.chiraglabs.meru.ui.components.MeruSnackbarHost
import com.chiraglabs.meru.ui.components.rememberTodayLabel
import com.chiraglabs.meru.ui.components.showUndo
import com.chiraglabs.meru.ui.habits.HabitRowUi
import com.chiraglabs.meru.ui.habits.HabitsViewModel
import com.chiraglabs.meru.ui.habits.singularUnit
import com.chiraglabs.meru.ui.navigation.MeruNavIcons
import com.chiraglabs.meru.ui.tasks.TasksViewModel
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.habitAccent
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.settled
import kotlinx.coroutines.launch

/**
 * Today (boards Main and TodayDark): the day bar, All day, the Earlier fold,
 * Still open, the NOW line with the featured card, then the rail by time of
 * day with moments as diamonds. Every log offers Undo.
 */
@Composable
fun TodayScreen(
    habitsVm: HabitsViewModel,
    tasksVm: TasksViewModel,
    onOpenSettings: () -> Unit,
    onOpenTimer: (habitId: Long, title: String, icon: String, limitSeconds: Int?, colorKey: String) -> Unit,
    onOpenHistory: (Long) -> Unit,
    onPlanDay: (Long) -> Unit = {},
    /** 0.4: the Meru-off card's Turn on: Meru's setup. */
    onTurnOnMeru: () -> Unit = {},
) {
    val context = LocalContext.current
    var meruOffCard by remember { mutableStateOf(com.chiraglabs.meru.meru.MeruPrefs.meruOffCardDue(context)) }
    val state by habitsVm.state.collectAsStateWithLifecycle()
    // Fully drawn once the day's data is on screen (startup metrics, Play vitals).
    androidx.activity.compose.ReportDrawnWhen { !state.isLoading }
    val plans by habitsVm.plans.collectAsStateWithLifecycle()
    val moments by habitsVm.moments.collectAsStateWithLifecycle()
    val tasks by tasksVm.allTasks.collectAsStateWithLifecycle()
    val allTags by tasksVm.tags.collectAsStateWithLifecycle()
    val timer by TimerStateHolder.state.collectAsStateWithLifecycle()
    val is24 = DateFormat.is24HourFormat(context)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Rows kept here stay in place until the next visit, so nothing jumps under a finger.
    var pinned by remember { mutableStateOf(emptySet<String>()) }
    var earlierOpen by rememberSaveable { mutableStateOf(false) }
    var newTask by rememberSaveable { mutableStateOf(false) }
    var newHabit by rememberSaveable { mutableStateOf(false) }
    var optionsFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var logAmountFor by rememberSaveable { mutableStateOf<Long?>(null) }
    // Rows just paused or archived hold their place as "… was here" while Undo is offered.
    var ghosts by remember { mutableStateOf(emptyMap<Long, Pair<HabitRowUi, com.chiraglabs.meru.ui.habits.HabitPlanInfo?>>()) }

    val ui = remember(state, plans, moments, tasks, timer?.habitId, pinned, ghosts) {
        val now = devNow() ?: System.currentTimeMillis()
        val live = state.rows.map { it.habit.id }.toSet()
        val held = ghosts.values.filter { it.first.habit.id !in live }
        TodayModel.build(
            rows = state.rows + held.map { it.first },
            plans = plans + held.mapNotNull { (r, p) -> p?.let { r.habit.id to it } },
            moments = moments,
            tasks = tasks,
            today = Schedule.startOfDayMillis(now),
            nowMillis = now,
            is24 = is24,
            runningHabitId = timer?.habitId,
            pinned = pinned,
        )
    }
    val rowsById = remember(state.rows) { state.rows.associateBy { it.habit.id } }
    // The focusing bar stays off Today only while the running habit's own row shows the run.
    val showsRun = ui.showsRun(earlierOpen)
    LaunchedEffect(showsRun) { TodayRun.shown.value = showsRun }
    DisposableEffect(Unit) { onDispose { TodayRun.shown.value = false } }

    fun undoable(key: String, message: String, undo: () -> Unit) {
        pinned = pinned + key
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showUndo(message)) undo()
        }
    }

    /** Undo board: Pause holds the habit until next Monday; Archive takes it off Today. Both offer Undo. */
    fun swipeFor(item: TodayItem): Swipe? {
        val h = item.habit ?: return null
        val row = rowsById[h.id]
        if (h.id in ghosts) return Swipe(ghost = true, onPause = {}, onArchive = {})
        if (row == null || item.running) return null
        fun hold(message: String, detail: String, undo: () -> Unit) {
            ghosts = ghosts + (h.id to (row to plans[h.id]))
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                val undone = snackbar.showUndo(message, detail)
                if (undone) undo()
                ghosts = ghosts - h.id
            }
        }
        return Swipe(
            ghost = false,
            onPause = {
                val monday = java.time.LocalDate.now().with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY))
                    .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                habitsVm.pauseHabit(h, monday)
                hold(com.chiraglabs.meru.ui.habits.pausedWords(h.title, monday), com.chiraglabs.meru.ui.habits.PAUSED_DETAIL) { habitsVm.undoPause(h) }
            },
            onArchive = {
                habitsVm.delete(h) {}
                hold("${h.title} archived", com.chiraglabs.meru.ui.habits.ARCHIVED_DETAIL) { habitsVm.restoreHabit(h) }
            },
        )
    }

    fun startTimer(row: HabitRowUi) {
        val h = row.habit
        val running = timer
        if (running != null && running.habitId == h.id) {
            onOpenTimer(h.id, h.title, h.icon, running.limitSeconds, h.colorKey)
            return
        }
        val left = ((row.effectiveTarget - row.todayEffort) * 60).toInt().coerceAtLeast(60)
        SessionTimerService.start(context, habitId = h.id, title = h.title, icon = h.icon, limitSeconds = left)
        onOpenTimer(h.id, h.title, h.icon, left, h.colorKey)
    }

    fun act(item: TodayItem) {
        val h = item.habit
        val row = h?.let { rowsById[it.id] }
        when (item.kind) {
            ItemKind.TIME -> row?.let(::startTimer)
            ItemKind.COUNT -> {
                if (row == null) return
                if (item.done) {
                    logAmountFor = h.id
                    return
                }
                val step = row.paceStep.coerceAtLeast(1).toDouble()
                habitsVm.checkIn(h, step)
                val next = row.todayEffort + step
                val unit = h.unit.ifBlank { "times" }
                val word = if (step == 1.0) singularUnit(unit) ?: unit else unit
                undoable(item.key, "+${Schedule.formatAmount(step)} $word · ${Schedule.formatAmount(next)} of ${Schedule.formatAmount(row.effectiveTarget)}") {
                    habitsVm.decrementCheckIn(h, step)
                }
            }
            ItemKind.TOTAL -> {
                if (row == null) return
                val step = row.paceStep.coerceAtLeast(1).toDouble()
                habitsVm.addCountEvent(h, step)
                undoable(item.key, "+${Schedule.formatAmount(step)} · ${h.title}") { habitsVm.logCountCorrection(h, -step) }
            }
            ItemKind.CHECK -> {
                if (row == null) return
                if (row.steps.isNotEmpty()) habitsVm.toggleAllSteps(h) else habitsVm.toggleCheckIn(h)
                val was = item.done
                undoable(item.key, (if (was) "Unmarked " else "Kept ") + h.title) {
                    if (row.steps.isNotEmpty()) habitsVm.toggleAllSteps(h) else habitsVm.toggleCheckIn(h)
                }
            }
            ItemKind.TASK -> {
                val t = item.task ?: return
                tasksVm.toggle(t.id)
                undoable(item.key, (if (t.done) "Reopened " else "Done: ") + t.title) { tasksVm.toggle(t.id) }
            }
        }
    }

    /** Hold the dial, as on Habits: start options for time, Log amount for counts, the page otherwise. */
    fun hold(item: TodayItem) {
        val h = item.habit ?: return
        when (item.kind) {
            ItemKind.TIME -> optionsFor = h.id
            ItemKind.COUNT -> logAmountFor = h.id
            else -> onOpenHistory(h.id)
        }
    }

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        val listState = rememberLazyListState()
        val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } }
        Column(Modifier.fillMaxSize()) {
            MeruScreenHeader(
                kicker = rememberTodayLabel(),
                title = "Today",
                scrolled = scrolled,
                tools = { HeaderTool(MeruNavIcons.SettingsOutlined, "Settings", onOpenSettings) },
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                // Screens04 board 5: shown once, above the day.
                if (meruOffCard) item(key = "meruOff") {
                    MeruOffCard(
                        onTurnOn = {
                            com.chiraglabs.meru.meru.MeruPrefs.meruOffCardDone(context)
                            meruOffCard = false
                            onTurnOnMeru()
                        },
                        onNotNow = {
                            com.chiraglabs.meru.meru.MeruPrefs.meruOffCardDone(context)
                            meruOffCard = false
                        },
                    )
                }
                item(key = "bar") { DayBarCard(ui.dayBar) }
                if (ui.allDay.isNotEmpty()) {
                    item(key = "allDayLabel") { TodayLabel("ALL DAY", null, partColor(null)) }
                    ui.allDay.forEach { it ->
                        item(key = it.key) {
                            StandaloneCard(it, timer, onTap = { open(it, onOpenHistory) }, onDial = { act(it) }, onHold = { hold(it) }, onStep = { i -> it.habit?.let { h -> habitsVm.toggleStep(h, i) } }, swipe = swipeFor(it))
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
                if (ui.earlier.isNotEmpty()) {
                    item(key = "earlier") {
                        EarlierFold(ui, earlierOpen) { earlierOpen = !earlierOpen }
                    }
                    if (earlierOpen) {
                        item(key = "earlierSpace") { Spacer(Modifier.height(4.dp)) }
                        ui.earlier.forEach { it ->
                            item(key = "e" + it.key) { RailRow(it, featured = null, timer = timer, onTap = { open(it, onOpenHistory) }, onDial = null) }
                        }
                    }
                }
                if (ui.stillOpen.isNotEmpty()) {
                    item(key = "stillLabel") { TodayLabel("STILL OPEN", "· past its window, still counts today", lateColor()) }
                    ui.stillOpen.forEach { it ->
                        item(key = it.key) {
                            StandaloneCard(it, timer, onTap = { open(it, onOpenHistory) }, onDial = { act(it) }, onHold = { hold(it) }, onStep = { i -> it.habit?.let { h -> habitsVm.toggleStep(h, i) } }, swipe = swipeFor(it))
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
                item(key = "now") { NowLine(ui.dayBar.nowMinute) }
                ui.sections.forEach { sec ->
                    if (sec.showLabel) {
                        item(key = "label" + sec.part.name) { TodayLabel(sec.part.label.uppercase(), sec.note, partColor(sec.part)) }
                    }
                    sec.entries.forEach { entry ->
                        when (entry) {
                            is RailEntry.Moment -> item(key = "m${entry.minute}${entry.name}") { MomentRow(entry) }
                            is RailEntry.Item -> item(key = entry.item.key) {
                                RailRow(
                                    entry.item,
                                    featured = if (entry.featured) ui.featured else null,
                                    timer = timer,
                                    onTap = { open(entry.item, onOpenHistory) },
                                    onDial = { act(entry.item) },
                                    onHold = { hold(entry.item) },
                                    onStep = { i -> entry.item.habit?.let { h -> habitsVm.toggleStep(h, i) } },
                                    onStart = { entry.item.habit?.let { rowsById[it.id] }?.let(::startTimer) },
                                    onOptions = { optionsFor = entry.item.habit?.id },
                                    swipe = swipeFor(entry.item),
                                )
                            }
                        }
                    }
                }
                if (ui.sections.isEmpty() && ui.allDay.isEmpty() && ui.stillOpen.isEmpty()) {
                    item(key = "empty") { RestOfDay(ui.earlier.isNotEmpty()) }
                }
                item(key = "planTomorrow") { PlanTomorrowCard(habitsVm, onPlanDay) }
            }
        }
        MeruFab(
            onClick = { newTask = true },
            contentDescription = "Add a task or habit",
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 16.dp),
        )
        MeruSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp + 56.dp + 12.dp))
    }

    optionsFor?.let { id -> rowsById[id] }?.let { row ->
        com.chiraglabs.meru.ui.focus.StartOptions(
            habit = row.habit,
            info = plans[row.habit.id],
            goalMinutes = row.effectiveTarget,
            doneMinutes = row.todayEffort,
            onStarted = { limit -> onOpenTimer(row.habit.id, row.habit.title, row.habit.icon, limit, row.habit.colorKey) },
            onDismiss = { optionsFor = null },
        )
    }

    logAmountFor?.let { id ->
        com.chiraglabs.meru.ui.habits.LogAmountSheet(habitId = id, onDismiss = { logAmountFor = null })
    }

    if (newTask) {
        com.chiraglabs.meru.ui.tasks.NewTaskFlow(
            allTags = allTags,
            onAdd = { task, tagIds -> tasksVm.saveTaskWithTags(task, tagIds) },
            onCreateTag = { name, colorKey, icon -> tasksVm.createTag(name, colorKey, icon) },
            onHabit = { newTask = false; newHabit = true },
            onDismiss = { newTask = false },
            landsToday = true,
        )
    }

    if (newHabit) {
        com.chiraglabs.meru.ui.habits.HabitEditorSheet(
            initial = null,
            allTags = allTags,
            onSave = { habit, tagIds ->
                habitsVm.saveHabitWithTags(habit, tagIds) {}
                newHabit = false
            },
            onCreateTag = { habitsVm.createTag(it) },
            onDelete = null,
            onDismiss = { newHabit = false },
        )
    }
}

/** Whether Today shows the running timer in a row of its own (else the app shows the focusing bar). */
object TodayRun {
    val shown = kotlinx.coroutines.flow.MutableStateFlow(false)
}

/**
 * Dev app only: `adb shell setprop debug.meru.now 07:42` lays Today out as
 * if it were that time, so every part of the day can be checked against the
 * boards. Unset (or the Play build) uses the real clock.
 */
internal fun devNow(): Long? {
    if (!com.chiraglabs.meru.BuildConfig.DEBUG) return null
    val v = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, "debug.meru.now") as String
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
    val (h, m) = v.split(":").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 } ?: return null
    return Schedule.startOfDayMillis(System.currentTimeMillis()) + (h * 60 + m) * 60_000L
}

private fun open(item: TodayItem, onOpenHistory: (Long) -> Unit) {
    item.habit?.let { onOpenHistory(it.id) }
}

// ── Colours the boards draw that have no theme role ────────────────────

@Composable
private fun partColor(part: DayPart?): Color {
    val dark = isDarkScheme
    return when (part) {
        // All day is a section, not a practice: no hue of its own.
        null -> MaterialTheme.colorScheme.onSurfaceVariant
        DayPart.MORNING -> if (dark) Color(0xFFF0A040) else Color(0xFFC26A0A)
        DayPart.AFTERNOON -> if (dark) Color(0xFF71A9E0) else Color(0xFF2F6FB0)
        DayPart.EVENING -> if (dark) Color(0xFF9C87E0) else Color(0xFF7556B8)
    }
}

@Composable
private fun lateColor(): Color = if (isDarkScheme) Color(0xFFDCAF61) else Color(0xFF9C6E00)

@Composable
private fun railColor(): Color = if (isDarkScheme) Color(0xFF2A2723) else Color(0xFFE2DDD3)

@Composable
private fun settledBg(): Color = if (isDarkScheme) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainer

@Composable
private fun saffronText(): Color = if (isDarkScheme) InkSaffron.SaffronLight else InkSaffron.SaffronText

private val CardShape = RoundedCornerShape(20.dp)

// ── Day bar ─────────────────────────────────────────────────────────────

/** The phone's own 12/24-hour choice, for Today's clocks. */
@Composable
private fun phoneIs24(): Boolean = DateFormat.is24HourFormat(LocalContext.current)

@Composable
private fun DayBarCard(bar: DayBar) {
    val is24 = phoneIs24()
    val dark = isDarkScheme
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val ink3 = Roles.ink3
    val mono = MeruMono.kicker.copy(letterSpacing = 0.sp)
    val now = Roles.now
    val label = "${bar.part.label} ${railClock(bar.nowMinute, is24)}, ${bar.kept} of ${bar.planned} kept, ${leftWords(bar.leftMinutes)} of day left"
    Column(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 4.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, CardShape)
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = label },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(partColor(bar.part)))
            Spacer(Modifier.width(8.dp))
            Text(bar.part.label, style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold))
            Spacer(Modifier.width(8.dp))
            Text(railClock(bar.nowMinute, is24, short = true), style = mono.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold), color = ink2)
            // A gap the count can't eat: at a large font it ellipsizes instead of touching the time.
            Spacer(Modifier.width(12.dp))
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontFamily = mono.fontFamily, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)) {
                        append("${bar.kept}/${bar.planned}")
                    }
                    append(" kept · ${leftWords(bar.leftMinutes)} of day left")
                },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                color = ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
        val bands = if (dark) {
            listOf(Color(0xFF3A2E20), Color(0xFF1F2A33), Color(0xFF2A2436), Color(0xFF22252F))
        } else {
            listOf(Color(0xFFF5E2C9), Color(0xFFE0EAF3), Color(0xFFE7E0F1), Color(0xFFDFE2ED))
        }
        val shade = if (dark) Color.Black.copy(alpha = 0.38f) else InkSaffron.Ink.copy(alpha = 0.13f)
        val paper = MaterialTheme.colorScheme.surface
        val marks = bar.marks.map { m ->
            val main = m.habit?.let { habitAccent(it).main } ?: MaterialTheme.colorScheme.onSurface
            Triple(m, main, bar.fraction(m.minute))
        }
        val nowF = bar.fraction(bar.nowMinute)
        Canvas(Modifier.padding(top = 10.dp).fillMaxWidth().height(30.dp)) {
            val h = 8.dp.toPx()
            val top = 11.dp.toPx()
            val w = size.width
            val cuts = listOf(bar.startMinute, NOON, EVENING_STARTS, NIGHT_STARTS, bar.endMinute)
                .map { bar.fraction(it) * w }
            val r = CornerRadius(4.dp.toPx())
            // Band in four tints, rounded at the ends only.
            clipRoundRect(top, h, w, r) {
                for (i in 0 until 4) {
                    val x0 = cuts[i]
                    val x1 = cuts[i + 1]
                    if (x1 > x0) drawRect(bands[i], Offset(x0, top), Size(x1 - x0, h))
                }
                drawRect(shade, Offset(0f, top), Size(nowF * w, h))
            }
            val mr = 5.dp.toPx()
            val sw = 2.dp.toPx()
            marks.forEach { (m, main, f) ->
                val cx = f * w
                val fill = if (m.state == MarkState.KEPT) main else paper
                val border = when (m.state) {
                    MarkState.KEPT -> main
                    MarkState.NOW -> now
                    MarkState.LATE -> if (dark) Color(0xFFDCAF61) else Color(0xFF9C6E00)
                    MarkState.OPEN -> ink3
                }
                val c = Offset(cx, top + h / 2)
                if (m.square) {
                    val o = Offset(cx - mr, c.y - mr)
                    drawRoundRect(fill, o, Size(mr * 2, mr * 2), CornerRadius(2.dp.toPx()))
                    drawRoundRect(border, Offset(o.x + sw / 2, o.y + sw / 2), Size(mr * 2 - sw, mr * 2 - sw), CornerRadius(1.5.dp.toPx()), style = Stroke(sw))
                } else {
                    drawCircle(fill, mr, c)
                    drawCircle(border, mr - sw / 2, c, style = Stroke(sw))
                }
            }
            val nx = nowF * w
            if (!dark) drawLine(now.copy(alpha = 0.18f), Offset(nx, 1.dp.toPx()), Offset(nx, 29.dp.toPx()), 8.dp.toPx(), StrokeCap.Round)
            else drawLine(now.copy(alpha = 0.35f), Offset(nx, 1.dp.toPx()), Offset(nx, 29.dp.toPx()), 6.dp.toPx(), StrokeCap.Round)
            drawLine(now, Offset(nx, 1.dp.toPx()), Offset(nx, 29.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
            drawCircle(now, 4.dp.toPx(), Offset(nx, 1.dp.toPx()))
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
            val style = mono.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            val full = maxWidth
            @Composable
            fun at(minute: Int, text: String) {
                val x = full * bar.fraction(minute)
                Text(text, style = style, color = ink3, modifier = Modifier.offset(x = x - 14.dp))
            }
            Text(clockWords(bar.startMinute), style = style, color = ink3, modifier = Modifier.align(Alignment.CenterStart))
            if (NOON in (bar.startMinute + 90)..(bar.endMinute - 90)) at(NOON, clockWords(NOON))
            if (EVENING_STARTS in (bar.startMinute + 90)..(bar.endMinute - 90)) at(EVENING_STARTS, clockWords(EVENING_STARTS))
            Text(clockWords(bar.endMinute), style = style, color = ink3, modifier = Modifier.align(Alignment.CenterEnd))
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.clipRoundRect(
    top: Float,
    h: Float,
    w: Float,
    r: CornerRadius,
    block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit,
) {
    val path = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, top, w, top + h, r)) }
    drawContext.canvas.save()
    drawContext.canvas.clipPath(path)
    block()
    drawContext.canvas.restore()
}

// ── Labels, fold, now line, moments ─────────────────────────────────────

@Composable
private fun TodayLabel(text: String, note: String?, dot: Color) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp))
        if (note != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                note,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EarlierFold(ui: TodayUi, open: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val bg = settledBg()
    val chev by animateFloatAsState(if (open) 180f else 0f, MotionTokens.standard(), label = "earlier.chev")
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 14.dp)
            .fillMaxWidth()
            .height(52.dp)
            .clip(shape)
            .background(bg)
            .settled(shape)
            .clickable(role = Role.Button, onClickLabel = if (open) "Hide earlier" else "Show earlier", onClick = onToggle)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row {
            ui.earlier.take(5).forEachIndexed { i, it ->
                val c = it.habit?.let { h -> habitAccent(h).main } ?: MaterialTheme.colorScheme.onSurface
                Box(
                    Modifier
                        .offset(x = (-6 * i).dp)
                        .size(22.dp)
                        .border(2.dp, bg, CircleShape)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(c),
                )
            }
        }
        Spacer(Modifier.width(10.dp - (6 * (ui.earlier.take(5).size - 1)).coerceAtLeast(0).dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.ExtraBold)) { append("Earlier") }
                append(" · " + ui.earlierWords)
            },
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Canvas(Modifier.size(16.dp).rotate(chev)) {
            val p = Path().apply {
                moveTo(size.width * 0.25f, size.height * 0.375f)
                lineTo(size.width * 0.5f, size.height * 0.625f)
                lineTo(size.width * 0.75f, size.height * 0.375f)
            }
            drawPath(p, ink2, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun NowLine(minute: Int) {
    val is24 = phoneIs24()
    val dark = isDarkScheme
    val now = Roles.now
    Row(
        Modifier.padding(start = 12.dp, end = 16.dp, top = 16.dp, bottom = 2.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val chip = RoundedCornerShape(12.dp)
        Box(
            Modifier
                .height(24.dp)
                .clip(chip)
                .background(now)
                .padding(horizontal = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "NOW ${railClock(minute, is24, short = true)}",
                style = MeruMono.kicker.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
                color = if (dark) InkSaffron.Ink else Color.White,
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .weight(1f)
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(Brush.horizontalGradient(listOf(now, now.copy(alpha = if (dark) 0.1f else 0.15f)))),
        )
    }
}

@Composable
private fun MomentRow(m: RailEntry.Moment) {
    val is24 = phoneIs24()
    val ink3 = Roles.ink3
    val rail = railColor()
    Row(
        Modifier
            .fillMaxWidth()
            .height(32.dp)
            .padding(start = 12.dp, end = 16.dp)
            .semantics(mergeDescendants = true) { contentDescription = "${m.name} at ${railClock(m.minute, is24)}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The rail's time column is a fixed 40 dp: its clock never grows past normal size.
        com.chiraglabs.meru.ui.habits.CappedFont {
        Text(
            railClock(m.minute, is24, short = true),
            style = MeruMono.kicker.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
            maxLines = 1,
            softWrap = false,
            color = ink3,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.width(40.dp),
        )
        }
        Spacer(Modifier.width(8.dp))
        Canvas(Modifier.width(18.dp).height(32.dp)) {
            drawLine(rail, Offset(9.dp.toPx(), 0f), Offset(9.dp.toPx(), size.height), 2.dp.toPx())
            val s = 10.dp.toPx()
            rotateDraw(45f, Offset(9.dp.toPx(), 16.dp.toPx())) {
                drawRoundRect(ink3, Offset(9.dp.toPx() - s / 2, 16.dp.toPx() - s / 2), Size(s, s), CornerRadius(2.dp.toPx()))
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(m.name, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The last card on Today (boards Main, TodayDark): Plan tomorrow. Before the
 * evening plan time it says when; after, how much tomorrow holds.
 */
/**
 * 0.4, Screens04 board 5: shown once to someone updating with Meru off. Not now
 * keeps their reminders exactly as they are, and the card never returns.
 */
@Composable
private fun MeruOffCard(onTurnOn: () -> Unit, onNotNow: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 14.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, CardShape)
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // The bead, small: sunrise in a glass sphere.
            androidx.compose.foundation.Canvas(Modifier.size(34.dp)) {
                drawCircle(
                    androidx.compose.ui.graphics.Brush.radialGradient(
                        0f to Color(0xFFFFF7E2), .17f to Color(0xFFFFD88E), .36f to Color(0xFFF8A63C), .58f to Color(0xFFE0703A), .82f to Color(0xFF7A3E30), 1f to Color(0xFF2E2428),
                        center = androidx.compose.ui.geometry.Offset(size.width * .5f, size.height * .74f), radius = size.width * .8f,
                    ),
                )
                drawCircle(Color.White.copy(alpha = .9f), radius = size.width * .07f, center = androidx.compose.ui.geometry.Offset(size.width * .34f, size.height * .22f))
            }
            Column(Modifier.weight(1f)) {
                Text("Meru reminds you with a bead now", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), color = ink)
                Text(
                    "One quiet bead at the edge of your screen, and one card for the day, instead of a reminder for each habit. Never a sound.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                    color = ink2,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Row(Modifier.padding(start = 46.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(ink).clickable(role = Role.Button, onClick = onTurnOn).padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Turn on", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.surface) }
            Box(
                Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(role = Role.Button, onClick = onNotNow).padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Not now", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold), color = ink) }
        }
    }
}

@Composable
private fun PlanTomorrowCard(habitsVm: HabitsViewModel, onPlanDay: (Long) -> Unit) {
    val context = LocalContext.current
    val repo = (context.applicationContext as com.chiraglabs.meru.MeruApp).repository
    val habits by remember { repo.allHabits }.collectAsStateWithLifecycle(emptyList())
    val book by remember { repo.planBook }.collectAsStateWithLifecycle(com.chiraglabs.meru.data.PlanBook.EMPTY)
    val plans by habitsVm.plans.collectAsStateWithLifecycle()
    val evening by remember { com.chiraglabs.meru.notifications.NotifPrefs(context).eveningMinute }
        .collectAsStateWithLifecycle(com.chiraglabs.meru.notifications.EVENING_PLAN_MINUTE)
    val is24 = DateFormat.is24HourFormat(context)
    val now = devNow() ?: System.currentTimeMillis()
    val today = Schedule.startOfDayMillis(now)
    val tomorrow = com.chiraglabs.meru.ui.calendar.CalendarModel.nextDay(today)
    val nowMinute = com.chiraglabs.meru.ui.calendar.CalendarModel.minuteOf(now, today)
    val weekday = com.chiraglabs.meru.ui.calendar.CalendarModel.localDate(tomorrow).dayOfWeek
        .getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())
    val planned = remember(habits, book, plans, tomorrow) {
        com.chiraglabs.meru.ui.calendar.CalendarModel.habitDays(habits.filter { !it.deleted }, tomorrow, today, nowMinute, book, plans.mapValues { it.value.score })
            .count { it.mark != com.chiraglabs.meru.ui.calendar.Mark.REST }
    }
    val line = if (nowMinute < evening) {
        clockWords(evening, is24) + " · one minute to shape $weekday"
    } else {
        "$weekday has $planned planned · one minute"
    }
    val dark = isDarkScheme
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 18.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, CardShape)
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClick = { onPlanDay(tomorrow) })
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(if (dark) Color(0xFF2A2436) else Color(0xFFECE7F7)),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.material3.Icon(
                androidx.compose.material.icons.Icons.Rounded.EventAvailable,
                null,
                tint = if (dark) Color(0xFFB9A6F0) else Color(0xFF7556B8),
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Plan tomorrow", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), maxLines = 1)
            Text(line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        androidx.compose.material3.Icon(
            androidx.compose.material.icons.Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            null,
            tint = Roles.ink3,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun RestOfDay(anyKept: Boolean) {
    Text(
        if (anyKept) "Nothing else planned today." else "Nothing planned for today.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 70.dp, end = 20.dp, top = 18.dp),
    )
}

// ── Cards ───────────────────────────────────────────────────────────────

@Composable
private fun itemColors(item: TodayItem): Pair<Color, Color> {
    val h = item.habit
    return if (h != null) {
        val a = habitAccent(h)
        a.main to a.container
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant to MaterialTheme.colorScheme.surfaceContainerHigh
    }
}

@Composable
private fun ItemIcon(item: TodayItem, faded: Boolean = false) {
    val (main, tint) = itemColors(item)
    Box(
        Modifier.size(40.dp).graphicsLayer { alpha = if (faded) 0.8f else 1f }.clip(CircleShape).background(tint),
        contentAlignment = Alignment.Center,
    ) {
        val h = item.habit
        if (h != null) HabitIcon(h.icon, tint = main, modifier = Modifier.size(20.dp))
        else androidx.compose.material3.Icon(MeruNavIcons.TasksOutlined, contentDescription = null, tint = main, modifier = Modifier.size(20.dp))
    }
}

/** "Focusing · 12:18 left", ticking each second, for the habit whose timer runs. */
@Composable
private fun runningLine(item: TodayItem, timer: TimerStateHolder.TimerState?): String? {
    if (!item.running || timer == null) return null
    val tick by TimerStateHolder.tick.collectAsStateWithLifecycle()
    @Suppress("UNUSED_EXPRESSION") tick
    val elapsed = timer.elapsed()
    val limit = timer.limitSeconds
    return if (limit != null) {
        (if (timer.paused) "Paused · " else "Focusing · ") + formatClock((limit * 1000L - elapsed).coerceAtLeast(0)) + " left"
    } else {
        (if (timer.paused) "Paused · " else "Focusing · ") + formatClock(elapsed)
    }
}

/** All day and Still open: a card of its own, off the rail. */
@Composable
private fun StandaloneCard(item: TodayItem, timer: TimerStateHolder.TimerState?, onTap: () -> Unit, onDial: () -> Unit, onHold: () -> Unit, onStep: (Int) -> Unit, swipe: Swipe? = null) {
    val bg by animateColorAsState(if (item.done) settledBg() else MaterialTheme.colorScheme.surface, MotionTokens.standard(), label = "card.bg")
    if (swipe?.ghost == true) {
        Box(Modifier.padding(horizontal = 16.dp)) { WasHere(item.title) }
        return
    }
    var m: Modifier = Modifier.fillMaxWidth()
    if (!item.done) m = m.elevation(Elevation.E1, CardShape)
    m = m.clip(CardShape).background(bg)
    if (item.done) m = m.settled(CardShape)
    SwipeActions(enabled = swipe != null, onPause = { swipe?.onPause?.invoke() }, onArchive = { swipe?.onArchive?.invoke() }, modifier = Modifier.padding(horizontal = 16.dp)) {
    Row(
        m.clickable(enabled = item.habit != null, onClickLabel = "Open ${item.title}", onClick = onTap)
            .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ItemIcon(item)
        Spacer(Modifier.width(12.dp))
        CardText(item, runningLine(item, timer), Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        DialOrSteps(item, timer, onDial, onHold, onStep)
    }
    }
}

@Composable
private fun CardText(item: TodayItem, running: String?, modifier: Modifier, eyebrow: String? = null, eyebrowColor: Color = Color.Unspecified, big: Boolean = false) {
    Column(modifier) {
        if (eyebrow != null) {
            Text(eyebrow, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp), color = eyebrowColor)
        }
        Text(
            item.title,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = if (big) 16.5.sp else 15.sp,
                lineHeight = if (big) 22.sp else 20.sp,
                fontWeight = FontWeight.ExtraBold,
            ),
            color = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val line = running ?: item.line
        if (line.isNotBlank()) {
            Text(
                line,
                style = (if (running != null) MeruMono.kicker.copy(letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold) else MaterialTheme.typography.bodySmall)
                    .copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
    }
}

/** A row on the rail: time, node and card. [featured] makes it the big now / up-next card. */
@Composable
private fun RailRow(
    item: TodayItem,
    featured: Featured?,
    timer: TimerStateHolder.TimerState?,
    onTap: () -> Unit,
    onDial: (() -> Unit)?,
    onHold: () -> Unit = {},
    onStep: (Int) -> Unit = {},
    onStart: () -> Unit = {},
    onOptions: () -> Unit = {},
    swipe: Swipe? = null,
) {
    val dark = isDarkScheme
    val is24 = phoneIs24()
    val rail = railColor()
    val now = Roles.now
    val (main, _) = itemColors(item)
    val ink3 = Roles.ink3
    val paper = MaterialTheme.colorScheme.background
    // The habit due now is a normal row like the rest (same card, same dial);
    // only its saffron time and ringed node on the rail say "now".
    val big = false
    val isNow = featured != null
    val nodeTop: Dp = 28.dp
    val timeColor = when {
        isNow -> saffronText()
        onDial == null -> ink3
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val isTask = item.kind == ItemKind.TASK
    Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(start = 12.dp, end = 16.dp)) {
        // The rail's time column is a fixed 40 dp: its clock never grows past normal size.
        com.chiraglabs.meru.ui.habits.CappedFont {
        Text(
            item.minute?.let { railClock(it, is24, short = true) } ?: "",
            style = MeruMono.kicker.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
            maxLines = 1,
            softWrap = false,
            color = timeColor,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.width(40.dp).padding(top = if (big) 34.dp else 26.dp),
        )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .width(18.dp)
                .fillMaxHeight()
                .drawBehind {
                    val x = 9.dp.toPx()
                    drawLine(rail, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                    if (isNow) {
                        val r = 7.dp.toPx()
                        // Same centre as the other nodes, so the rail stays even.
                        val c = Offset(x, nodeTop.toPx() + 6.dp.toPx())
                        val done = item.done
                        drawCircle(if (done) main else paper, r, c)
                        drawCircle(if (done) main else now, r - 1.5.dp.toPx(), c, style = Stroke(3.dp.toPx()))
                    } else {
                        val r = 6.dp.toPx()
                        val c = Offset(x, nodeTop.toPx() + r)
                        val fill = when {
                            onDial == null || item.done -> if (isTask) inkOf(dark) else main
                            else -> paper
                        }
                        val border = when {
                            onDial == null || item.done -> fill
                            else -> ink3
                        }
                        if (isTask) {
                            drawRoundRect(fill, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), CornerRadius(3.dp.toPx()))
                            drawRoundRect(border, Offset(c.x - r + 1.dp.toPx(), c.y - r + 1.dp.toPx()), Size(r * 2 - 2.dp.toPx(), r * 2 - 2.dp.toPx()), CornerRadius(2.dp.toPx()), style = Stroke(2.dp.toPx()))
                        } else {
                            drawCircle(fill, r, c)
                            if (border != fill) drawCircle(border, r - 1.dp.toPx(), c, style = Stroke(2.dp.toPx()))
                        }
                    }
                },
        )
        Spacer(Modifier.width(8.dp))
        val settledNow = item.done || onDial == null
        val raisedBg = if (big && dark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface
        val bg by animateColorAsState(if (settledNow) settledBg() else raisedBg, MotionTokens.standard(), label = "rail.bg")
        var m: Modifier = Modifier.fillMaxWidth()
        if (!settledNow) m = m.elevation(if (big) Elevation.E2 else Elevation.E1, CardShape)
        m = m.clip(CardShape).background(bg)
        if (settledNow) m = m.settled(CardShape)
        Box(Modifier.weight(1f).padding(vertical = if (big) 8.dp else 5.dp)) {
        if (swipe?.ghost == true) {
            WasHere(item.title)
        } else SwipeActions(enabled = swipe != null, onPause = { swipe?.onPause?.invoke() }, onArchive = { swipe?.onArchive?.invoke() }) {
        Row(
            m.clickable(enabled = item.habit != null, onClickLabel = "Open ${item.title}", onClick = onTap)
                .padding(start = if (big) 14.dp else 12.dp, end = if (big) 10.dp else 8.dp, top = if (big) 14.dp else 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ItemIcon(item, faded = onDial == null)
            Spacer(Modifier.width(12.dp))
            val eyebrow: String? = null
            CardText(
                if (big && item.kind == ItemKind.TIME && !item.done && item.planLine.isNotBlank()) item.copy(line = item.planLine) else item,
                runningLine(item, timer),
                Modifier.weight(1f),
                eyebrow = eyebrow,
                eyebrowColor = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant else saffronText(),
                big = big,
            )
            Spacer(Modifier.width(12.dp))
            when {
                onDial == null -> DoneDial(main, label = "${item.title} kept")
                big && item.kind == ItemKind.TIME && !item.done && !item.running -> StartButton(item, onStart, onOptions)
                else -> DialOrSteps(item, timer, onDial, onHold, onStep)
            }
        }
        }
        }
    }
}

/** A habit row's swipe to Pause / Archive; [ghost] while its Undo is offered after one. */
internal class Swipe(val ghost: Boolean, val onPause: () -> Unit, val onArchive: () -> Unit)

private fun inkOf(dark: Boolean) = if (dark) InkSaffron.InkDark else InkSaffron.Ink

private fun paperOf(dark: Boolean) = if (dark) InkSaffron.PaperDark else InkSaffron.Paper

/** The saffron Start for the featured time habit, with its length below (opens start options). */
@Composable
private fun StartButton(item: TodayItem, onStart: () -> Unit, onOptions: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) MotionTokens.PressScaleDial else 1f, MotionTokens.press(), label = "start.press")
    val minutes = (item.target - item.amount).coerceAtLeast(1.0)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(
            Modifier
                .size(56.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .elevation(Elevation.E2, CircleShape)
                .clip(CircleShape)
                .background(InkSaffron.Saffron)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onStart)
                .semantics { contentDescription = "Start ${item.title}, ${com.chiraglabs.meru.ui.habits.durationWords(minutes)}" },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(20.dp)) {
                val p = Path().apply {
                    moveTo(size.width * 0.33f, size.height * 0.23f)
                    lineTo(size.width * 0.33f, size.height * 0.77f)
                    lineTo(size.width * 0.77f, size.height * 0.5f)
                    close()
                }
                drawPath(p, InkSaffron.Ink)
            }
        }
        Row(
            Modifier
                .height(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClickLabel = "Start options", onClick = onOptions)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val c = saffronText()
            Text(com.chiraglabs.meru.ui.habits.durationWords(minutes), style = MeruMono.kicker.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp), color = c)
            Spacer(Modifier.width(2.dp))
            Canvas(Modifier.size(10.dp)) {
                val p = Path().apply {
                    moveTo(size.width * 0.25f, size.height * 0.375f)
                    lineTo(size.width * 0.5f, size.height * 0.625f)
                    lineTo(size.width * 0.75f, size.height * 0.375f)
                }
                drawPath(p, c, style = Stroke(3.dp.toPx() * 10 / 24, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

// ── Dials ───────────────────────────────────────────────────────────────

@Composable
private fun DoneDial(main: Color, label: String) {
    val check = if (isDarkScheme) MaterialTheme.colorScheme.background else Color.White
    Box(Modifier.size(48.dp).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(40.dp)) { drawFilledCheck(main, check) }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFilledCheck(main: Color, check: Color) {
    drawCircle(main, size.minDimension / 2)
    val s = size.width / 40f
    val p = Path().apply {
        moveTo(13f * s, 20.5f * s)
        lineTo(17.5f * s, 25f * s)
        lineTo(26.5f * s, 15.5f * s)
    }
    drawPath(p, check, style = Stroke(2.8f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/**
 * Today's dial (Main board): time = ring with a play mark, count = ring that
 * fills with a plus, check = thin circle, done = filled check, task = rounded
 * square. A running timer shows its progress with pause bars.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TodayDial(item: TodayItem, timer: TimerStateHolder.TimerState?, onTap: () -> Unit, onHold: () -> Unit) {
    val dark = isDarkScheme
    val (main, _) = itemColors(item)
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = MaterialTheme.colorScheme.onSurface
    val ink3 = Roles.ink3
    val check = if (dark) MaterialTheme.colorScheme.background else Color.White
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) MotionTokens.PressScaleDial else 1f, MotionTokens.press(), label = "today.dial")
    val running = item.running && timer != null
    val tick by TimerStateHolder.tick.collectAsStateWithLifecycle()
    val progress = if (running) {
        @Suppress("UNUSED_EXPRESSION") tick
        val lim = timer.limitSeconds
        if (lim != null) (timer.elapsed() / (lim * 1000f)).coerceIn(0f, 1f) else 1f
    } else {
        item.progress
    }
    val shown by animateFloatAsState(progress, tween(320, easing = MotionTokens.StandardEasing), label = "today.ring")
    val label = when {
        running -> "Open the running timer for ${item.title}"
        item.kind == ItemKind.TASK -> if (item.done) "Reopen ${item.title}" else "Complete ${item.title}"
        item.done && item.kind == ItemKind.COUNT -> "${item.title} goal met"
        item.done -> "Unmark ${item.title}"
        item.kind == ItemKind.TIME -> "Start ${item.title}"
        item.kind == ItemKind.COUNT || item.kind == ItemKind.TOTAL -> {
            val step = item.habit?.let { com.chiraglabs.meru.data.getHabitPaceStep(it).toInt() }?.coerceAtLeast(1) ?: 1
            if (step == 1) "Add one to ${item.title}" else "Add $step to ${item.title}"
        }
        else -> "Mark ${item.title} kept"
    }
    Box(
        Modifier
            .size(48.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    if (item.kind == ItemKind.COUNT || item.kind == ItemKind.TOTAL) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onTap()
                },
                onLongClickLabel = if (item.kind == ItemKind.TASK) null else "More ways to log",
                onLongClick = if (item.kind == ItemKind.TASK || item.habit == null) {
                    null
                } else {
                    {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onHold()
                    }
                },
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (item.kind == ItemKind.TASK) {
            val shape = RoundedCornerShape(7.dp)
            if (item.done) {
                Box(Modifier.size(24.dp).clip(shape).background(ink), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(14.dp)) {
                        val s = size.width / 24f
                        val p = Path().apply { moveTo(20f * s, 6f * s); lineTo(9f * s, 17f * s); lineTo(4f * s, 12f * s) }
                        drawPath(p, paperOf(dark), style = Stroke(3.2f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            } else {
                Box(Modifier.size(24.dp).border(2.dp, ink3, shape))
            }
            return@Box
        }
        Canvas(Modifier.size(40.dp)) {
            val s = size.width / 40f
            val c = center
            val sw = 4f * s
            val r = 17f * s
            fun ring() {
                drawCircle(track, r, c, style = Stroke(sw))
                if (shown > 0f) drawArc(main, -90f, 360f * shown, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(sw, cap = StrokeCap.Round))
            }
            when {
                running -> {
                    ring()
                    drawRoundRect(ink, Offset(15f * s, 14f * s), Size(3.5f * s, 12f * s), CornerRadius(1.2f * s))
                    drawRoundRect(ink, Offset(21.5f * s, 14f * s), Size(3.5f * s, 12f * s), CornerRadius(1.2f * s))
                }
                item.done -> drawFilledCheck(main, check)
                item.kind == ItemKind.TIME -> {
                    ring()
                    val p = Path().apply { moveTo(17f * s, 14.5f * s); lineTo(17f * s, 25.5f * s); lineTo(26f * s, 20f * s); close() }
                    drawPath(p, ink)
                }
                item.kind == ItemKind.COUNT || item.kind == ItemKind.TOTAL -> {
                    ring()
                    drawLine(ink, Offset(20f * s, 14f * s), Offset(20f * s, 26f * s), 2.4f * s, StrokeCap.Round)
                    drawLine(ink, Offset(14f * s, 20f * s), Offset(26f * s, 20f * s), 2.4f * s, StrokeCap.Round)
                }
                else -> drawCircle(ink3, r, c, style = Stroke(2f * s))
            }
        }
    }
}

/** A check-off habit with steps gets the steps dropdown pill; everything else the dial. */
@Composable
private fun DialOrSteps(item: TodayItem, timer: TimerStateHolder.TimerState?, onDial: () -> Unit, onHold: () -> Unit, onStep: (Int) -> Unit) {
    val h = item.habit
    if (item.kind == ItemKind.CHECK && h != null && com.chiraglabs.meru.data.stepsFor(h.stepsJson, com.chiraglabs.meru.data.Schedule.startOfDayMillis(System.currentTimeMillis())).isNotEmpty()) {
        com.chiraglabs.meru.ui.habits.StepsPill(h, onToggleStep = onStep, onToggleAll = onDial)
    } else {
        TodayDial(item, timer, onDial, onHold)
    }
}
