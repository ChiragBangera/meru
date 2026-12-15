package com.chiraglabs.meru.ui.habits

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.data.CountEventSource
import com.chiraglabs.meru.data.DayScore
import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.ui.components.offerUndo
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockRange
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.data.decodeDistributedReminders
import com.chiraglabs.meru.data.pacedDoses
import com.chiraglabs.meru.ui.components.DialogAction
import com.chiraglabs.meru.ui.components.HabitIcon
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.components.MeruAlertDialog
import com.chiraglabs.meru.ui.components.MeruDialogDismissButton
import com.chiraglabs.meru.ui.components.MeruDialogPrimaryButton
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.SheetDialog
import com.chiraglabs.meru.ui.components.SunkenField
import com.chiraglabs.meru.ui.components.formatDate
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.habitAccent
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.settled
import com.chiraglabs.meru.ui.theme.settledColor
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

private const val DAY = 86_400_000L

/**
 * A habit's page (boards HabitDetail, HabitDetailCheck, HabitDetailCount):
 * the plan with today's well, strength, three tiles, when you start (check
 * it off, log), the calendar, what gets missed (check-offs), milestones,
 * the log and the links card. One screen; the parts follow the page kind.
 */
@Composable
fun HabitHistoryScreen(
    habitId: Long,
    viewModel: HabitHistoryViewModel,
    onBack: () -> Unit,
    onEditHabit: (HabitEntity) -> Unit,
    onShareHabit: (HabitEntity, Int, Double) -> Unit,
    /** Start the focus timer for a time habit; seconds null = open timer. */
    onStartTimer: ((HabitEntity, Int?) -> Unit)? = null,
    /** Open the past-day sheet for a day (local midnight). */
    onLogDay: ((Long) -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val habit = state.habit ?: run {
        Box(Modifier.fillMaxSize())
        return
    }
    val plan = state.plan
    val accent = habitAccent(habit)
    val is24 = rememberIs24Hour()
    val snackbar = com.chiraglabs.meru.ui.components.LocalSnackbarHost.current
    val reduceMotion = com.chiraglabs.meru.ui.theme.rememberReduceMotion()
    val today = remember { Schedule.startOfDayMillis(System.currentTimeMillis()) }
    var showStrength by remember { mutableStateOf(false) }
    var fullLog by rememberSaveable { mutableStateOf(false) }
    var logTime by remember { mutableStateOf(false) }
    var logAmount by remember { mutableStateOf(false) }
    var correcting by remember { mutableStateOf(false) }
    var noteSession by remember { mutableStateOf<EffortSessionEntity?>(null) }

    val kind = when (habit.trackingMode) {
        TrackingMode.MINUTES.ordinal -> PageKind.TIME
        TrackingMode.COUNT.ordinal -> PageKind.COUNT
        else -> PageKind.CHECK
    }
    val unit = when {
        kind == PageKind.TIME -> "min"
        habit.isAccumulating -> habit.unitLabel ?: habit.unit.ifBlank { "" }
        kind == PageKind.COUNT -> habit.unit.ifBlank { "times" }
        else -> ""
    }
    val verbs = timeVerbs(habit.icon, habit.title)
    val doses = remember(habit) { pacedDoses(habit) }
    val pacing = remember(habit) { decodeDistributedReminders(habit.distributedReminderJson)?.takeIf { it.enabled } }

    Box(Modifier.fillMaxSize()) {
        val pageScroll = rememberScrollState()
        val ground = MaterialTheme.colorScheme.background
        val barInk = MaterialTheme.colorScheme.onSurface
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(pageScroll)
                .padding(bottom = 32.dp),
        ) {
            // Back, Share and Edit stay at the top while the page scrolls under them
            // (they used to scroll away): the row rides the scroll and draws over the page.
            Row(
                Modifier
                    .fillMaxWidth()
                    .zIndex(1f)
                    .graphicsLayer { translationY = pageScroll.value.toFloat() }
                    .drawBehind {
                        if (pageScroll.value > 0) {
                            drawRect(ground)
                            // The same soft shade the tab headers drop once content is under them.
                            drawRect(
                                Brush.verticalGradient(listOf(barInk.copy(alpha = 0.06f), barInk.copy(alpha = 0f)), startY = size.height, endY = size.height + 8.dp.toPx()),
                                topLeft = Offset(0f, size.height),
                                size = Size(size.width, 8.dp.toPx()),
                            )
                        }
                    }
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { onShareHabit(habit, plan?.score?.streak ?: 0, state.totalMinutes) }, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Outlined.IosShare, "Share", modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { onEditHabit(habit) }, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Outlined.Edit, "Edit", modifier = Modifier.size(20.dp))
                }
            }

            Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(64.dp).clip(CircleShape).background(accent.container), contentAlignment = Alignment.Center) {
                    HabitIcon(habit.icon, tint = accent.main, modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(
                        habit.title,
                        style = MaterialTheme.typography.headlineSmall.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        listOfNotNull(daysWords(habit), amountWords(habit, state.totalStepsCount), HabitGroups.typeTag(habit).lowercase().replaceFirstChar { it.uppercase() }).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // A paused habit says so on its own page (it used to look live, Start and all).
            habit.pausedAt?.let { since ->
                val day = java.time.format.DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
                val backDay = java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())
                val zone = ZoneId.systemDefault()
                val back = habit.resumeAt?.let { " · back " + Instant.ofEpochMilli(it).atZone(zone).toLocalDate().format(backDay) } ?: " · no end date"
                Row(
                    Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 18.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Paused " + Instant.ofEpochMilli(since).atZone(zone).toLocalDate().format(day) + back,
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold),
                        )
                        Text(
                            "Off Today, no nudges. Strength and streak hold still.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box(
                        Modifier
                            .padding(start = 8.dp)
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable(role = Role.Button) {
                                val before = habit
                                viewModel.resume()
                                snackbar.offerUndo("${habit.title} resumed", "Back on Today") { viewModel.undoResume(before) }
                            }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Resume", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold))
                    }
                }
            }

            // ── My plan + today ──
            Card(top = 18.dp) {
                Kicker("My plan")
                PlanPills(planWords(habit, plan, state.totalStepsCount, pacing?.intervalMinutes, doses.size, is24))
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        planDetail(habit, plan, state, pacing?.let { it.startMinutes to it.endMinutes }, is24, rememberMeruOn()),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "Edit",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold),
                        color = saffronText(),
                        modifier = Modifier.clickable(role = Role.Button) { onEditHabit(habit) }.padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
                    )
                }
                when {
                    habit.isAccumulating -> CountWell(habit, plan, state, unit, accent.main, emptyList(), null, is24, onAdd = {
                        viewModel.addCountEvent(1.0)
                        snackbar.offerUndo("+1 · ${habit.title}") { viewModel.logCorrection(-1.0) }
                    }, onAmount = { logAmount = true })
                    kind == PageKind.TIME -> TimeWell(habit, plan, state, verbs, accent.main, is24) {
                        val left = ((habit.target - state.todayAmount) * 60).toInt()
                        onStartTimer?.invoke(habit, left.takeIf { it > 0 })
                    }
                    kind == PageKind.COUNT -> CountWell(habit, plan, state, unit, accent.main, doses, pacing?.let { it.startMinutes to it.endMinutes }, is24, onAdd = {
                        viewModel.addToday(1.0)
                        val word = singularUnit(unit.ifBlank { "times" }) ?: unit.ifBlank { "times" }
                        snackbar.offerUndo("+1 $word · ${Schedule.formatAmount(state.todayAmount + 1)} of ${Schedule.formatAmount(maxOf(habit.target, 1.0))}") { viewModel.addToday(-1.0) }
                    }, onAmount = { logAmount = true })
                    else -> CheckWell(habit, plan, state, accent.main, is24, today, onRing = {
                        val wasDone = state.todayAmount >= maxOf(habit.target, 1.0)
                        viewModel.toggleCheckIn()
                        snackbar.offerUndo((if (wasDone) "Unmarked " else "Kept ") + habit.title) { viewModel.toggleCheckIn() }
                    }, onStep = { i ->
                        viewModel.toggleStep(i)
                        snackbar.offerUndo("Step changed · ${habit.title}") { viewModel.toggleStep(i) }
                    })
                }
            }

            com.chiraglabs.meru.ui.components.SavedLinksCard(
                habitId = habit.id,
                habitTitle = habit.title,
                colors = com.chiraglabs.meru.ui.components.SavedCardColors(
                    surface = MaterialTheme.colorScheme.surface,
                    ink = MaterialTheme.colorScheme.onSurface,
                    ink2 = MaterialTheme.colorScheme.onSurfaceVariant,
                    accent = accent.main,
                    well = accent.container,
                    pill = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).elevation(Elevation.E1, CardShape),
                corner = 24.dp,
            )

            if (plan != null && !habit.isAccumulating) {
                StrengthCard(plan, today, kind, maxOf(habit.target, 1.0).takeIf { kind == PageKind.COUNT } ?: state.totalStepsCount.toDouble(), accent.main, accent.container, onExplain = { showStrength = true })
                Tiles(kind, plan, state, unit, verbs, today)
                when (kind) {
                    PageKind.TIME -> StartsCard(habit, plan, today, accent.main, accent.container, is24)
                    PageKind.CHECK -> FinishCard(habit, plan, state, today, accent.main, accent.container, is24)
                    PageKind.COUNT -> LogTimesCard(state, today, unit, doses, pacing?.let { it.startMinutes to it.endMinutes }, accent.main, accent.container, is24)
                }
            }

            if (plan != null) {
                CalendarCard(habit, kind, plan, today, accent.main, onLogDay, stepShares(state), dayTotals(habit, state))
                if (kind == PageKind.CHECK && !habit.isAccumulating) {
                    state.routineAnalytics?.takeIf { it.subtaskMetrics.isNotEmpty() }?.let { analytics ->
                        MissedCard(analytics, state.steps, accent.main) { title ->
                            val i = state.steps.indexOfFirst { it.title == title }
                            if (i >= 0) viewModel.setStepWeekdaysOnly(i)
                        }
                    }
                }
                if (!habit.isAccumulating) MilestonesCard(habit, kind, plan, state, unit, verbs, today, accent.main, accent.container)
                if (kind == PageKind.COUNT || habit.isAccumulating) {
                    LogPreview("Log", eventEntries(state, is24), 6, "Every +1 and −1 ›", 92.dp, today, null) { fullLog = true }
                } else {
                    val entries = dayEntries(kind, plan, state, today, is24)
                    val footer = if (kind == PageKind.TIME) "All ${state.sessions.count { it.minutes > 0 }} sessions ›" else "All check-ins ›"
                    LogPreview(if (kind == PageKind.TIME) "Sessions" else "Check-ins", entries, 5, footer, 74.dp, today, { noteSession = it }) { fullLog = true }
                }
            }

            LinksCard {
                when {
                    kind == PageKind.TIME -> {
                        LinkRow(Icons.Outlined.Timer, "Log time without the timer") { logTime = true }
                        Hairline()
                        LinkRow(Icons.Rounded.Add, "Extend today's goal") { onStartTimer?.invoke(habit, null) }
                    }
                    kind == PageKind.COUNT || habit.isAccumulating -> {
                        LinkRow(Icons.Rounded.Add, "Log an amount") { logAmount = true }
                        Hairline()
                        LinkRow(null, "Log a correction") { correcting = true }
                    }
                    else -> {
                        if (state.steps.isNotEmpty()) {
                            LinkRow(Icons.Rounded.Checklist, "Edit or reorder steps") { onEditHabit(habit) }
                            Hairline()
                        }
                        if (onLogDay != null) {
                            LinkRow(Icons.Rounded.History, "Log or fix a past day") { onLogDay(today - DAY) }
                            Hairline()
                        }
                    }
                }
                if (kind != PageKind.CHECK) Hairline()
                LinkRow(Icons.Rounded.Pause, "Pause, archive or delete", muted = true) { onEditHabit(habit) }
            }
        }
        AnimatedVisibility(
            visible = fullLog && plan != null,
            enter = if (reduceMotion) fadeIn(MotionTokens.reduced()) else slideInHorizontally(MotionTokens.sheetIn()) { it },
            exit = if (reduceMotion) fadeOut(MotionTokens.reduced()) else slideOutHorizontally(MotionTokens.sheetOut()) { it },
        ) {
            if (plan != null) {
                val counts = kind == PageKind.COUNT || habit.isAccumulating
                FullLogPage(
                    title = when {
                        counts -> "Every +1 and −1"
                        kind == PageKind.TIME -> "Sessions"
                        else -> "Check-ins"
                    },
                    countLine = habit.title + " ·",
                    entries = if (counts) eventEntries(state, is24) else dayEntries(kind, plan, state, today, is24),
                    unitWord = if (counts) "entries" else "days",
                    tagWidth = if (counts) 92.dp else 74.dp,
                    today = today,
                    onNote = if (counts) null else ({ s: EffortSessionEntity -> noteSession = s }),
                    onBack = { fullLog = false },
                )
            }
        }
        AnimatedVisibility(
            visible = showStrength,
            enter = if (reduceMotion) fadeIn(MotionTokens.reduced()) else slideInHorizontally(MotionTokens.sheetIn()) { it },
            exit = if (reduceMotion) fadeOut(MotionTokens.reduced()) else slideOutHorizontally(MotionTokens.sheetOut()) { it },
        ) {
            StrengthPage(onBack = { showStrength = false })
        }
    }

    if (logTime) {
        LogTimeSheet(
            title = habit.title,
            goalMinutes = habit.target.toInt().coerceAtLeast(5),
            window = plan?.start?.let { it to it + habit.windowMinutes },
            meditation = verbs.sessions == "sits",
            onLog = { minutes, daysAgo, startMinute, note ->
                viewModel.logTime(minutes, daysAgo, startMinute, note)
                snackbar.offerUndo("+$minutes min · ${habit.title}", if (daysAgo > 0) "Logged for yesterday" else null) { viewModel.removeTime(minutes, daysAgo) }
            },
            onDismiss = { logTime = false },
        )
    }
    if (logAmount) {
        LogAmountSheet(
            habitId = habit.id,
            deduct = false,
            onDismiss = { logAmount = false },
        )
    }
    if (correcting) {
        CorrectionDialog(
            unit = unit,
            onSave = { delta ->
                viewModel.correctCount(delta)
                correcting = false
                snackbar.offerUndo((if (delta > 0) "+$delta" else "−${-delta}") + " correction · ${habit.title}") { viewModel.correctCount(-delta) }
            },
            onDismiss = { correcting = false },
        )
    }
    noteSession?.let { s ->
        NoteDialog(
            initial = s.note.substringAfter(" | ", if (s.note.startsWith("Count: ")) "" else s.note),
            onSave = { viewModel.updateSessionNote(s.id, it); noteSession = null },
            onDismiss = { noteSession = null },
        )
    }
}

// ── Words ────────────────────────────────────────────────────────────────

private fun daysWords(h: HabitEntity): String = when (h.frequencyMode) {
    FrequencyMode.WEEKDAYS.ordinal -> when (h.weekdays) {
        "1,2,3,4,5" -> "Weekdays"
        "6,7" -> "Weekends"
        else -> "Some days"
    }
    FrequencyMode.WEEKLY.ordinal -> "${h.timesPerWeek} times a week"
    FrequencyMode.MONTHLY.ordinal -> "${h.timesPerMonth} days a month"
    FrequencyMode.INTERVAL.ordinal -> "Every ${h.intervalDays} days"
    else -> "Every day"
}

private fun amountWords(h: HabitEntity, steps: Int): String? = when {
    h.isAccumulating -> "Running total"
    h.trackingMode == TrackingMode.MINUTES.ordinal -> durationWords(h.target)
    h.trackingMode == TrackingMode.COUNT.ordinal -> "${Schedule.formatAmount(h.target)} ${h.unit.ifBlank { "times" }}"
    steps > 0 -> "$steps steps"
    else -> null
}

/** The plan as pills: "After coffee" "20 min" "every day"; counts say how they're paced. */
private fun planWords(h: HabitEntity, plan: HabitPlanInfo?, steps: Int, interval: Int?, doseCount: Int, is24: Boolean): List<String> {
    val isCount = h.trackingMode == TrackingMode.COUNT.ordinal
    val whenWords = when {
        plan?.anchor != null -> (if (plan.anchorBefore) "Before " else "After ") + plan.anchor
        h.planKind == PlanKind.CLOCK.ordinal && plan?.start != null -> "At " + clockWords(plan.start, is24)
        isCount -> null
        else -> "Any time"
    }
    val pace = when {
        doseCount <= 1 -> null
        interval != null && interval % 60 == 0 -> "paced every ${interval / 60} h"
        interval != null -> "paced every $interval min"
        else -> "paced $doseCount times"
    }
    return listOfNotNull(whenWords, amountWords(h, steps), pace, daysWords(h).replaceFirstChar { it.lowercase() })
}

/** "On plan 6:30–7:10 am · reminder 6:40 am", times in mono. With Meru on: "· Meru peeks 6:40 am". */
private fun planDetail(h: HabitEntity, plan: HabitPlanInfo?, state: HabitHistoryUiState, allDay: Pair<Int, Int>?, is24: Boolean, meruOn: Boolean = false): AnnotatedString = buildAnnotatedString {
    val mono = SpanStyle(fontFamily = MeruMono.kicker.fontFamily)
    // Digits in mono, " am" / " pm" in the sentence's own face: a mono space is a full
    // character wide and read as a double gap ("9  am").
    fun time(words: String) {
        val suffix = Regex(""" (am|pm)$""").find(words)?.value.orEmpty()
        withStyle(mono) { append(words.removeSuffix(suffix)) }
        append(suffix)
    }
    val start = plan?.start
    when {
        start != null -> { append("On plan "); time(clockRange(start, start + h.windowMinutes, is24)) }
        allDay != null -> { append("All day "); time(clockRange(allDay.first, allDay.second, is24)) }
        else -> append("Any time")
    }
    append(" · ")
    if (meruOn) {
        // Meru's words for the same habit: when it peeks, as Edit habit's How Meru nudges says.
        val paced = decodeDistributedReminders(h.distributedReminderJson)?.enabled == true
        val peek = when {
            start == null -> ANYTIME_NUDGE_MINUTE
            h.planKind == com.chiraglabs.meru.data.PlanKind.CLOCK.ordinal -> start
            else -> (start + com.chiraglabs.meru.data.MOMENT_NUDGE_MINUTES).coerceAtMost(24 * 60 - 1)
        }
        when {
            h.nudge == com.chiraglabs.meru.data.NUDGE_QUIET -> append("quiet on Meru’s card")
            paced -> append(if (h.nudge == com.chiraglabs.meru.data.NUDGE_FIRM) "firm · Meru peeks if behind" else "Meru peeks if behind")
            else -> {
                append(if (h.nudge == com.chiraglabs.meru.data.NUDGE_FIRM) "firm · Meru peeks " else "Meru peeks ")
                time(clockWords(peek, is24))
            }
        }
        return@buildAnnotatedString
    }
    val stepAlert = state.steps.firstNotNullOfOrNull { it.reminderMinutes }
    when {
        decodeDistributedReminders(h.distributedReminderJson)?.enabled == true -> append("nudges only if behind")
        h.reminderMinutes != null -> { append("reminder "); time(clockWords(h.reminderMinutes, is24)) }
        stepAlert != null -> { append("step alert "); time(clockWords(stepAlert, is24)) }
        else -> append("no reminder")
    }
}

private fun minuteOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
    val t = Instant.ofEpochMilli(millis).atZone(zone)
    return t.hour * 60 + t.minute
}

@Composable
private fun saffronText(): Color = if (isDarkScheme) InkSaffron.SaffronLight else InkSaffron.SaffronText

@Composable
private fun mono(size: Float, weight: FontWeight = FontWeight.SemiBold) = MeruMono.kicker.copy(fontSize = size.sp, fontWeight = weight, letterSpacing = 0.sp, lineHeight = (size * 1.35f).sp)

// ── Pieces ───────────────────────────────────────────────────────────────

private val CardShape = RoundedCornerShape(24.dp)

@Composable
private fun Card(modifier: Modifier = Modifier, top: Dp = 12.dp, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .padding(start = 16.dp, end = 16.dp, top = top)
            .fillMaxWidth()
            .elevation(Elevation.E1, CardShape)
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.surface)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(18.dp),
        content = content,
    )
}

@Composable
private fun Kicker(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** Card heading, 16 bold, with a small ink2 note on the right ("last 14 days"). */
@Composable
private fun CardTitle(text: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(text, style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold), modifier = Modifier.weight(1f).semantics { heading() })
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanPills(words: List<String>) {
    val style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.2).sp)
    FlowRow(
        Modifier.padding(top = 13.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        words.forEach { w ->
            Text(
                w,
                style = style,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 6.dp),
            )
        }
    }
}

/** The inset "today" well, bleeding 6 dp past the card's padding (boards: margin 16 −6 −6). */
@Composable
private fun TodayWell(kept: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .padding(top = 16.dp)
            .layout { m, c ->
                val bleed = 6.dp.roundToPx()
                val p = m.measure(c.copy(minWidth = c.maxWidth + 2 * bleed, maxWidth = c.maxWidth + 2 * bleed))
                layout(c.maxWidth, p.height - bleed) { p.place(-bleed, 0) }
            }
            .clip(shape)
            .background(if (kept) settledColor else MaterialTheme.colorScheme.background)
            .settled(shape)
            .padding(start = 8.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        content = content,
    )
}

/** The well's 44 dp disc: a ring filling toward the goal, a filled tick when kept. */
@Composable
private fun WellRing(
    share: Float,
    kept: Boolean,
    main: Color,
    label: String,
    onClick: (() -> Unit)?,
    center: (DrawScope.() -> Unit)? = null,
    text: String? = null,
) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = label, onClick = onClick) else Modifier)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(44.dp)) {
            val u = size.width / 44f
            if (kept) {
                drawCircle(main, 20 * u)
                drawTick(Color.White, u, 3f)
            } else {
                val sw = 4 * u
                drawCircle(track, 18 * u, style = Stroke(sw))
                if (share > 0f) {
                    drawArc(main, -90f, 360f * share.coerceAtMost(1f), false, Offset(4 * u, 4 * u), Size(36 * u, 36 * u), style = Stroke(sw, cap = StrokeCap.Round))
                }
                center?.invoke(this)
            }
        }
        if (!kept && text != null) Text(text, style = mono(12f, FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
    }
}

/** The boards' tick: M15 22.5 l4.5 4.5 9-9.5 in a 44 box. */
private fun DrawScope.drawTick(color: Color, u: Float, width: Float) {
    val p = androidx.compose.ui.graphics.Path().apply {
        moveTo(15 * u, 22.5f * u)
        lineTo(19.5f * u, 27 * u)
        lineTo(28.5f * u, 17.5f * u)
    }
    drawPath(p, color, style = Stroke(width * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

@Composable
private fun WellText(title: String, line: String, modifier: Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurface)
        Text(line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A small white button in the well: "Sit again", "Start", "Amount". */
@Composable
private fun WellButton(text: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .height(34.dp)
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurface)
    }
}

private fun todayHead(d: DayScore?, is24: Boolean): String {
    val at = d?.startedAt?.let { " · " + clockWords(minuteOf(it), is24) } ?: ""
    return "Kept today$at" + if (d?.onPlan == true) " · on plan" else ""
}

/** Meditate's well: the ring, "Kept today · 6:42 · on plan", "20 of 20 minutes." and Sit again. */
@Composable
private fun TimeWell(habit: HabitEntity, plan: HabitPlanInfo?, state: HabitHistoryUiState, verbs: TimeVerbs, main: Color, is24: Boolean, onStart: () -> Unit) {
    val d = plan?.score?.days?.lastOrNull()
    val kept = d?.state == DayState.KEPT
    val amount = state.todayAmount
    val goal = maxOf(habit.target, 1.0)
    // Whole minutes, as the card and widget say it: "1 of 10 minutes.", never "1.4 of 10".
    val minutes = "${kotlin.math.round(amount).toLong()} of ${Schedule.formatAmount(habit.target)} minutes."
    val title = when {
        kept -> todayHead(d, is24)
        d?.state == DayState.PART -> "Part done today" + (d.startedAt?.let { " · " + clockWords(minuteOf(it), is24) } ?: "")
        d?.state == DayState.SKIPPED -> "Resting today"
        d?.state == DayState.UNPLANNED && amount <= 0 -> "Not planned today"
        amount > 0 -> "Started" + (d?.startedAt?.let { " · " + clockWords(minuteOf(it), is24) } ?: "")
        else -> "Not started yet"
    }
    val line = when {
        kept -> "$minutes ${verbs.again} to add more."
        else -> minutes
    }
    TodayWell(kept) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WellRing(
                share = (amount / goal).toFloat(),
                kept = kept,
                main = main,
                label = if (kept) "${habit.title} kept" else "Start ${habit.title}",
                onClick = if (kept) null else onStart,
                center = playMark(main).takeIf { !kept },
            )
            Spacer(Modifier.width(10.dp))
            WellText(title, line, Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            WellButton(if (kept) verbs.again else "Start", onStart)
        }
    }
}

/** A small play triangle in an unfinished time ring. */
private fun playMark(color: Color): DrawScope.() -> Unit = {
    val u = size.width / 44f
    val p = androidx.compose.ui.graphics.Path().apply {
        moveTo(18.5f * u, 15.5f * u); lineTo(29 * u, 22 * u); lineTo(18.5f * u, 28.5f * u); close()
    }
    drawPath(p, color)
}

/** Journal's well: a ring counting steps, the steps as round ticks with their times. */
@Composable
private fun CheckWell(habit: HabitEntity, plan: HabitPlanInfo?, state: HabitHistoryUiState, main: Color, is24: Boolean, today: Long, onRing: () -> Unit, onStep: (Int) -> Unit) {
    val d = plan?.score?.days?.lastOrNull()
    val steps = state.steps
    val total = state.totalStepsCount
    val done = state.doneStepsCount
    val kept = if (total > 0) done >= total else d?.state == DayState.KEPT
    val ticks = remember(state.sessions) {
        state.sessions.filter { it.day == today && it.note.startsWith("Step: ") }
            .groupBy { it.note.removePrefix("Step: ") }
            .mapValues { (_, v) -> v.maxOf { it.startedAt } }
    }
    val title = when {
        kept -> todayHead(d, is24)
        total > 0 -> "$done of $total steps today"
        d?.state == DayState.SKIPPED -> "Resting today"
        else -> "Not done yet"
    }
    val line = when {
        total > 0 && kept -> "Every step ticked. Tap one to untick it."
        total > 0 -> "Tick steps in any order. The last one keeps the habit."
        kept -> "Tap the ring to undo."
        else -> "Tap the ring when it's done."
    }
    TodayWell(kept) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WellRing(
                share = if (total > 0) done.toFloat() / total else 0f,
                kept = kept,
                main = main,
                label = when {
                    kept -> "${habit.title} kept"
                    total > 0 -> "Mark the remaining steps done"
                    else -> "Mark ${habit.title} done"
                },
                onClick = onRing,
                text = if (total > 0) "$done/$total" else null,
            )
            Spacer(Modifier.width(10.dp))
            WellText(title, line, Modifier.weight(1f))
        }
        if (total > 0) {
            Column(Modifier.padding(top = 8.dp)) {
                // Weekday-only steps sit out weekends; taps keep the step's place in the full list.
                steps.withIndex().filter { it.value.appliesOn(today) }.forEachIndexed { shown, (i, step) ->
                    if (shown > 0) Hairline(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                    val meta = when {
                        step.done -> ticks[step.title]?.let { clockWords(minuteOf(it), is24) } ?: ""
                        step.reminderMinutes != null -> "alert " + clockWords(step.reminderMinutes, is24)
                        else -> ""
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clickable(role = Role.Checkbox, onClickLabel = (if (step.done) "Untick " else "Tick ") + step.title) { onStep(i) }
                            .padding(start = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StepTick(step.done, main)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            step.title,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                textDecoration = if (step.done) TextDecoration.LineThrough else TextDecoration.None,
                            ),
                            color = if (step.done) Roles.ink3 else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (meta.isNotEmpty()) Text(meta, style = mono(11f), color = Roles.ink3)
                    }
                }
            }
        }
    }
}

@Composable
private fun StepTick(done: Boolean, main: Color) {
    val ring = Roles.ink3
    Canvas(Modifier.size(24.dp)) {
        val u = size.width / 24f
        if (done) {
            drawCircle(main)
            val p = androidx.compose.ui.graphics.Path().apply {
                moveTo(7.5f * u, 12 * u); lineTo(10.5f * u, 15 * u); lineTo(16.5f * u, 9 * u)
            }
            drawPath(p, Color.White, style = Stroke(2.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            drawCircle(ring, 11 * u, style = Stroke(2 * u))
        }
    }
}

/**
 * Water's well: a ring adding +1, "3 of 8 today · ahead by 1", the next
 * dose, Amount, and the paced doses along the day with a now mark.
 */
@Composable
private fun CountWell(
    habit: HabitEntity,
    plan: HabitPlanInfo?,
    state: HabitHistoryUiState,
    unit: String,
    main: Color,
    doses: List<Pair<Int, Int>>,
    window: Pair<Int, Int>?,
    is24: Boolean,
    onAdd: () -> Unit,
    onAmount: () -> Unit,
) {
    val n = if (habit.isAccumulating) plan?.todayAmount ?: 0.0 else state.todayAmount
    val goal = if (habit.isAccumulating) plan?.usualDay ?: 1.0 else maxOf(habit.target, 1.0)
    val met = !habit.isAccumulating && n >= goal
    val now = minuteOf(System.currentTimeMillis())
    val cumulative = doses.runningFold(0) { acc, d -> acc + d.second }.drop(1)
    val dueNow = doses.indices.filter { doses[it].first <= now }.maxOfOrNull { cumulative[it] } ?: 0
    val behindDoses = doses.indices.count { doses[it].first <= now && cumulative[it] > n }
    val nextDose = doses.indices.firstOrNull { cumulative[it] > n }
    val title = when {
        habit.isAccumulating -> "+${Schedule.formatAmount(n)} today · ${Schedule.formatAmount(state.lifetimeCount)} total"
        met -> "Goal met today"
        else -> "${Schedule.formatAmount(n)} of ${Schedule.formatAmount(habit.target)} today" + when {
            doses.isEmpty() -> ""
            n - dueNow >= 1 -> " · ahead by ${Schedule.formatAmount(n - dueNow)}"
            behindDoses == 0 -> " · on pace"
            behindDoses == 1 -> " · one dose behind"
            else -> " · ${countWord(behindDoses)} doses behind"
        }
    }
    val line = when {
        habit.isAccumulating -> "Every +1 adds up. No goal, no streak."
        met && doses.isNotEmpty() -> "Nudges stop until tomorrow. Extra $unit still count."
        met -> "Extra $unit still count."
        behindDoses > 0 -> "+${Schedule.formatAmount(dueNow - n)} to catch up. Tap the ring for +1."
        nextDose != null -> "Next dose +${doses[nextDose].second} by ${clockWords(doses[nextDose].first, is24)}. Tap the ring for +1."
        else -> "Tap the ring for +1."
    }
    TodayWell(met) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val ink = MaterialTheme.colorScheme.onSurface
            WellRing(
                share = (n / goal).toFloat(),
                kept = met,
                main = main,
                label = singularUnit(unit)?.let { "Add a $it" } ?: "Add one",
                onClick = onAdd,
                center = {
                    val u = size.width / 44f
                    drawLine(ink, Offset(22 * u, 15 * u), Offset(22 * u, 29 * u), 2.4f * u, StrokeCap.Round)
                    drawLine(ink, Offset(15 * u, 22 * u), Offset(29 * u, 22 * u), 2.4f * u, StrokeCap.Round)
                },
            )
            Spacer(Modifier.width(10.dp))
            WellText(title, line, Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            WellButton("Amount", onAmount)
        }
        if (doses.size > 1 && window != null && !habit.isAccumulating) {
            DoseTrack(doses, cumulative, n, window, now, main)
        }
    }
}

@Composable
private fun DoseTrack(doses: List<Pair<Int, Int>>, cumulative: List<Int>, n: Double, window: Pair<Int, Int>, now: Int, main: Color) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val nowColor = Roles.now
    val span = (window.second - window.first).coerceAtLeast(1).toFloat()
    fun frac(m: Int) = ((m - window.first) / span).coerceIn(0f, 1f)
    BoxWithConstraints(Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp).fillMaxWidth().height(30.dp)) {
        val w = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            drawRoundRect(track, Offset(0f, 14.dp.toPx()), Size(size.width, 3.dp.toPx()), CornerRadius(1.5.dp.toPx()))
        }
        doses.forEachIndexed { i, (minute, amount) ->
            val done = n >= cumulative[i]
            val next = !done && (i == 0 || n >= cumulative[i - 1])
            val x = w * frac(minute).coerceIn(0.06f, 0.94f)
            val shape = RoundedCornerShape(8.dp)
            Box(
                Modifier
                    .layout { m, c ->
                        val p = m.measure(c.copy(minWidth = 0))
                        layout(0, p.height) { p.place(x.roundToPx() - p.width / 2, 4.dp.roundToPx()) }
                    }
                    .height(22.dp)
                    .then(if (next) Modifier.elevation(Elevation.E1, shape) else Modifier)
                    .clip(shape)
                    .background(
                        when {
                            done -> main
                            next -> MaterialTheme.colorScheme.surface
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    )
                    .padding(horizontal = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("+$amount", style = mono(11f, FontWeight.Bold), color = if (done) Color.White else MaterialTheme.colorScheme.onSurface)
            }
        }
        if (now in window.first..window.second) {
            Box(
                Modifier
                    .offset(x = w * frac(now) - 1.dp, y = 2.dp)
                    .size(2.dp, 26.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(nowColor),
            )
        }
    }
}

@Composable
private fun StrengthCard(plan: HabitPlanInfo, today: Long, kind: PageKind, goal: Double, main: Color, tint: Color, onExplain: () -> Unit) {
    val score = plan.score
    val monthAgo = remember(score) { strengthUntil(score.days, today - 30L * DAY) }
    val sentence = remember(score, kind) { strengthSentence(score.days, today, kind = kind, goal = goal) }
    Card(onClick = onExplain) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(104.dp)) {
                    val u = size.width / 104f
                    val sw = 10 * u
                    drawCircle(tint, 44 * u, style = Stroke(sw))
                    drawArc(main, -90f, 360f * score.strength.toFloat(), false, Offset(8 * u, 8 * u), Size(88 * u, 88 * u), style = Stroke(sw, cap = StrokeCap.Round))
                }
                Text("${plan.strength}%", style = mono(22f, FontWeight.Bold))
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Kicker("Strength")
                Text(strengthHeadline(score.strength, monthAgo), style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.ExtraBold), modifier = Modifier.padding(top = 4.dp))
                Text(sentence, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                Text(
                    "STREAK ${score.streak} DAY${if (score.streak == 1) "" else "S"} · BEST ${score.best}",
                    style = mono(11f),
                    color = Roles.ink3,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text("How strength works ›", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold), color = saffronText(), modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** On plan, days kept and the page's own total, all over the last 28 days. */
@Composable
private fun Tiles(kind: PageKind, plan: HabitPlanInfo, state: HabitHistoryUiState, unit: String, verbs: TimeVerbs, today: Long) {
    val score = plan.score
    val from = today - 27L * DAY
    val last28 = remember(score) { score.days.filter { it.day >= from } }
    val decided = last28.filter { it.state == DayState.KEPT || it.state == DayState.PART || it.state == DayState.MISSED || (it.day == today && it.state == DayState.OPEN) }
    val kept = decided.count { it.state == DayState.KEPT || it.state == DayState.PART }
    val third = when {
        kind == PageKind.TIME -> durationWords(last28.sumOf { it.amount }) to "${verbs.past} · 28 days"
        kind == PageKind.COUNT -> Schedule.formatAmount(last28.sumOf { it.amount }) to "$unit · 28 days"
        state.totalStepsCount > 0 -> {
            val ticked = state.sessions.count { it.day >= from && it.note.startsWith("Step: ") }
            "$ticked/${state.totalStepsCount * decided.size}" to "steps · 28 days"
        }
        else -> "${score.best}" to "best streak"
    }
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tile(score.onPlanRate?.let { "${Math.round(it * 100)}%" } ?: "—", "on plan", Modifier.weight(1f))
        Tile("$kept/${decided.size}", "days kept", Modifier.weight(1f))
        Tile(third.first, third.second, Modifier.weight(1f))
    }
}

@Composable
private fun Tile(big: String, label: String, modifier: Modifier) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Text(big, style = mono(18f, FontWeight.Bold).copy(lineHeight = 24.sp), maxLines = 1)
        Text(label, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

/** A dot on the band: where on the axis (0..1), its row, and whether it's on plan. */
private data class BandDot(val x: Float, val row: Int, val inside: Boolean)

/**
 * Window band + start dots (Handoff component): a 44 dp strip with the axis
 * line, the on-plan band and white-edged dots, then the axis labels.
 */
@Composable
private fun WindowBand(dots: List<BandDot>, band: Pair<Float, Float>?, labels: List<Pair<Float, String>>, main: Color, tint: Color, dot: Dp = 14.dp, top: Float = 8f) {
    val line = MaterialTheme.colorScheme.surfaceContainerHighest
    val off = Roles.ink3
    val edge = MaterialTheme.colorScheme.surface
    Canvas(Modifier.padding(top = 14.dp).fillMaxWidth().height(44.dp)) {
        val w = size.width
        drawRoundRect(line, Offset(0f, 21.dp.toPx()), Size(w, 2.dp.toPx()), CornerRadius(1.dp.toPx()))
        if (band != null) {
            drawRoundRect(tint, Offset(band.first * w, 8.dp.toPx()), Size((band.second - band.first) * w, 28.dp.toPx()), CornerRadius(10.dp.toPx()))
        }
        val r = dot.toPx() / 2
        dots.forEach { d ->
            val c = Offset(d.x * w, (top + d.row * 7).dp.toPx() + r)
            drawCircle(edge, r + 2.dp.toPx(), c)
            drawCircle(if (d.inside) main else off, r, c)
        }
    }
    BoxWithConstraints(Modifier.padding(top = 8.dp).fillMaxWidth().height(16.dp)) {
        val w = maxWidth
        labels.forEachIndexed { i, (x, text) ->
            Text(
                text,
                style = mono(10.5f),
                color = Roles.ink3,
                modifier = Modifier.layout { m, c ->
                    val p = m.measure(c.copy(minWidth = 0))
                    val px = (w * x).roundToPx()
                    val left = when (i) {
                        0 -> 0
                        labels.lastIndex -> px - p.width
                        else -> px - p.width / 2
                    }
                    layout(0, p.height) { p.place(left, 0) }
                },
            )
        }
    }
}

private fun halfHourFloor(m: Int) = Math.floorDiv(m, 30) * 30
private fun halfHourCeil(m: Int) = -Math.floorDiv(-m, 30) * 30

/** Axis labels without am/pm: "6:00", "7:10" (mono, the band shows the hour). */
private fun axisWords(m: Int, is24: Boolean): String {
    val h = Math.floorMod(m, 1440) / 60
    val mm = Math.floorMod(m, 60)
    val hh = if (is24) h else (if (h % 12 == 0) 12 else h % 12)
    return (if (is24) "%02d:%02d" else "%d:%02d").format(hh, mm)
}

@Composable
private fun BandSentence(text: AnnotatedString) {
    Text(text, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp, lineHeight = 20.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
}

/** Clock words in the sentence set in mono, the first in ink (boards). */
@Composable
private fun monoTimes(s: String): AnnotatedString {
    val ink = MaterialTheme.colorScheme.onSurface
    val family = MeruMono.kicker.fontFamily
    val re = Regex("""\d{1,2}(:\d{2})?(–\d{1,2}(:\d{2})?)?( ?(am|pm))?""")
    return buildAnnotatedString {
        var last = 0
        var first = true
        re.findAll(s).forEach { m ->
            if (!m.value.any { it == ':' || it == '–' } && !m.value.endsWith("m")) return@forEach
            append(s.substring(last, m.range.first))
            // Only the digits go in mono: a mono space before "am" is a full character
            // wide and read as a double gap ("9  am").
            val suffix = m.groupValues[4]
            withStyle(SpanStyle(fontFamily = family, color = if (first) ink else Color.Unspecified)) { append(m.value.removeSuffix(suffix)) }
            if (suffix.isNotEmpty()) withStyle(SpanStyle(color = if (first) ink else Color.Unspecified)) { append(suffix) }
            first = false
            last = m.range.last + 1
        }
        append(s.substring(last))
    }
}

/** "When you start": last 14 days' first starts over the on-plan band. */
@Composable
private fun StartsCard(habit: HabitEntity, plan: HabitPlanInfo, today: Long, main: Color, tint: Color, is24: Boolean) {
    val zone = ZoneId.systemDefault()
    val recent = remember(plan.score) { plan.score.days.filter { it.day > today - 14L * DAY } }
    fun startOf(d: DayScore): Int? = d.startedAt?.let {
        val t = Instant.ofEpochMilli(it).atZone(zone)
        if (t.toLocalDate() != Instant.ofEpochMilli(d.day).atZone(zone).toLocalDate()) null else t.hour * 60 + t.minute
    }
    val starts = recent.mapNotNull { d -> startOf(d)?.let { d to it } }
    if (starts.isEmpty() && plan.start == null) return
    val window = plan.start?.let { it to it + habit.windowMinutes }
    val axis = if (window != null) halfHourFloor(window.first - 30) to halfHourCeil(window.first + 120) else (6 * 60) to (22 * 60)
    val span = (axis.second - axis.first).toFloat()
    fun x(m: Int) = ((m - axis.first) / span).coerceIn(0f, 1f)
    val labels = buildList {
        add(0f to axisWords(axis.first, is24))
        if (window != null) {
            add(x(window.first) to axisWords(window.first, is24))
            add(x(window.second) to axisWords(window.second, is24))
            val half = ((window.second + 29) / 30) * 30 + if ((window.second % 30) == 0) 30 else 0
            if (half - window.second >= 15 && axis.second - half >= 45) add(x(half) to axisWords(half, is24))
        }
        add(1f to axisWords(axis.second, is24))
    }.sortedBy { it.first }
    Card {
        CardTitle("When you start", "last 14 days")
        WindowBand(
            dots = starts.mapIndexed { i, (d, m) -> BandDot(x(m), i % 3, d.window?.let { m in it.startMinute..it.endMinute } ?: true) },
            band = window?.let { x(it.first) to x(it.second) },
            labels = labels,
            main = main,
            tint = tint,
        )
        val anchor = plan.anchor?.takeIf { !plan.anchorBefore }
        val sentence = remember(starts, is24, anchor) { startsSentence(recent, ::startOf, is24, anchor = anchor) }
        BandSentence(monoTimes(sentence ?: "Nothing logged in the last two weeks."))
    }
}

/** "When you check it off": each day's finish over the window. */
@Composable
private fun FinishCard(habit: HabitEntity, plan: HabitPlanInfo, state: HabitHistoryUiState, today: Long, main: Color, tint: Color, is24: Boolean) {
    val recent = remember(plan.score) { plan.score.days.filter { it.day > today - 14L * DAY && (it.state == DayState.KEPT || it.state == DayState.PART) } }
    val lastByDay = remember(state.sessions) { state.sessions.groupBy { it.day }.mapValues { (_, v) -> v.maxOf { it.startedAt } } }
    val finishes = recent.mapNotNull { d -> (lastByDay[d.day] ?: d.startedAt)?.let { d to minuteOf(it) } }
    if (finishes.isEmpty() && plan.start == null) return
    val window = plan.start?.let { it to it + habit.windowMinutes }
    val axis = if (window != null) halfHourFloor(window.first - 60) to halfHourCeil(window.first + 90) else (6 * 60) to (22 * 60)
    val span = (axis.second - axis.first).toFloat()
    fun x(m: Int) = ((m - axis.first) / span).coerceIn(0f, 1f)
    val labels = buildList {
        add(0f to axisWords(axis.first, is24))
        if (window != null) {
            add(x(window.first) to axisWords(window.first, is24))
            add(x(window.second) to axisWords(window.second, is24))
        }
        add(1f to axisWords(axis.second, is24))
    }
    Card {
        CardTitle("When you check it off", "last 14 days")
        WindowBand(
            dots = finishes.mapIndexed { i, (d, m) -> BandDot(x(m), i % 3, d.window?.let { m <= it.endMinute && m >= it.startMinute } ?: true) },
            band = window?.let { x(it.first) to x(it.second) },
            labels = labels,
            main = main,
            tint = tint,
        )
        val anchor = plan.anchor?.takeIf { !plan.anchorBefore }
        BandSentence(monoTimes(finishSentence(finishes, is24, anchor = anchor) ?: "Nothing checked off in the last two weeks."))
    }
}

/** "When you log": every +1 in the last 14 days over the paced day. */
@Composable
private fun LogTimesCard(state: HabitHistoryUiState, today: Long, unit: String, doses: List<Pair<Int, Int>>, window: Pair<Int, Int>?, main: Color, tint: Color, is24: Boolean) {
    val events = remember(state.countEvents) {
        state.countEvents.filter { it.amount > 0 && it.day > today - 14L * DAY && it.source != CountEventSource.CORRECTION.ordinal }
    }
    if (events.isEmpty() && window == null) return
    val axis = 6 * 60 to 22 * 60
    val span = (axis.second - axis.first).toFloat()
    fun x(m: Int) = ((m - axis.first) / span).coerceIn(0f, 1f)
    val minutes = events.flatMap { e -> List(e.amount.toInt().coerceIn(1, 20)) { minuteOf(e.createdAt) } }
    val mid = window?.let { (it.first + it.second) / 2 } ?: (14 * 60)
    val labels = buildList {
        add(0f to axisWords(axis.first, true))
        if (window != null) add(x(window.first) to axisWords(window.first, true))
        add(x(mid) to axisWords(mid, true))
        if (window != null) add(x(window.second) to axisWords(window.second, true))
        add(1f to axisWords(axis.second, true))
    }
    Card {
        CardTitle("When you log", "last 14 days")
        WindowBand(
            dots = events.mapIndexed { i, e -> val m = minuteOf(e.createdAt); BandDot(x(m), i % 3, window?.let { m in it.first..it.second } ?: true) },
            band = window?.let { x(it.first) to x(it.second) },
            labels = labels,
            main = main,
            tint = tint,
            dot = 10.dp,
            top = 9f,
        )
        val sentence = logSentence(minutes, unit, mid, doses.map { it.first }.filter { it >= mid }, is24)
        BandSentence(monoTimes(sentence ?: "Nothing logged in the last two weeks."))
    }
}

/** Month of day marks (whole weeks, neighbours greyed) or the year as a heat grid. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalendarCard(habit: HabitEntity, kind: PageKind, plan: HabitPlanInfo, today: Long, main: Color, onLogDay: ((Long) -> Unit)?, steps: Map<Long, Float>, totals: Map<Long, Double> = emptyMap()) {
    val zone = ZoneId.systemDefault()
    var year by rememberSaveable { mutableStateOf(false) }
    val todayDate = Instant.ofEpochMilli(today).atZone(zone).toLocalDate()
    val month = YearMonth.from(todayDate)
    // A running total logs to count events, which the plan score never reads: give each
    // logged day its sum here, or the month shows a day with +3 like a day with nothing.
    val running = habit.isAccumulating
    val byDay = remember(plan.score, totals) {
        val scored = plan.score.days.associateBy { it.day }
        if (!running) scored
        else (scored.keys + totals.keys).associateWith { day ->
            (scored[day] ?: DayScore(day, DayState.UNPLANNED)).copy(amount = totals[day] ?: 0.0)
        }
    }
    val goal = when {
        habit.isAccumulating -> plan.usualDay
        else -> maxOf(habit.target, 1.0)
    }
    val firstDay = Instant.ofEpochMilli(habit.createdAt).atZone(zone).toLocalDate()
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val missed = Roles.ink3
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (year) "Every day this year" else month.month.getDisplayName(TextStyle.FULL, Locale.getDefault()),
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold),
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            MeruSegmented(listOf(false, true), year, { year = it }, labelProvider = { if (it) "Year" else "Month" }, height = 32.dp, modifier = Modifier.width(124.dp))
        }
        if (!year) {
            Row(Modifier.padding(top = 14.dp)) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                    Text(it, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
            }
            val first = month.atDay(1)
            val gridStart = first.minusDays((first.dayOfWeek.value - 1).toLong())
            val last = month.atEndOfMonth()
            val gridEnd = last.plusDays((7 - last.dayOfWeek.value).toLong())
            val cells = generateSequence(gridStart) { it.plusDays(1) }.takeWhile { !it.isAfter(gridEnd) }.toList()
            cells.chunked(7).forEach { week ->
                Row(Modifier.padding(top = 8.dp)) {
                    week.forEach { date ->
                        val millis = date.atStartOfDay(zone).toInstant().toEpochMilli()
                        val tappable = onLogDay != null && !date.isAfter(todayDate) && !date.isBefore(firstDay)
                        DayCell(
                            date = date,
                            d = byDay[millis],
                            stepShare = steps[millis],
                            goal = goal,
                            main = main,
                            track = track,
                            missed = missed,
                            isToday = date == todayDate,
                            future = date.isAfter(todayDate),
                            otherMonth = date.month != month.month,
                            running = running,
                            onClick = if (tappable) ({ onLogDay(millis) }) else null,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        } else {
            YearGrid(byDay, todayDate, goal, main, zone, steps)
        }
        Hairline(Modifier.padding(top = 14.dp))
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            // At large text the marks wrap; the link keeps its one line.
            FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (running) {
                    // No goal, so no "met" and no "missed": a day is logged or it isn't.
                    Legend(main, "Logged · full at your usual day", LegendKind.PART)
                } else {
                    Legend(main, if (kind == PageKind.CHECK) "All steps" else "Goal met", LegendKind.FULL)
                    Legend(main, if (kind == PageKind.CHECK) "Some steps" else "Part way", LegendKind.PART)
                    Legend(missed, "Missed", LegendKind.RING)
                }
            }
            if (onLogDay != null) {
                Text(
                    "Log or fix a day",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold),
                    color = saffronText(),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(start = 8.dp).clickable(role = Role.Button) { onLogDay(today - DAY) }.padding(vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    d: DayScore?,
    stepShare: Float?,
    goal: Double,
    main: Color,
    track: Color,
    missed: Color,
    isToday: Boolean,
    future: Boolean,
    otherMonth: Boolean,
    /** A running total: no plan, so no ring for days to come and no "missed". */
    running: Boolean = false,
    onClick: (() -> Unit)?,
    modifier: Modifier,
) {
    val share = stepShare ?: ((d?.amount ?: 0.0) / goal).toFloat().coerceIn(0f, 1f)
    // A missed day with something done (some steps, some minutes, some glasses) draws part way.
    val someSteps = d?.state == DayState.MISSED && share in 0.001f..0.999f
    // Future days: the board's faint ring; in dark the settled tone is the card's own, so lift it.
    val faint = if (isDarkScheme) MaterialTheme.colorScheme.surfaceContainerHigh else settledColor
    // TalkBack hears the day and its mark: "Thu, Oct 8, goal met".
    val spoken = formatDate(date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()) + when {
        future || d == null -> ""
        d.state == DayState.KEPT -> ", goal met"
        someSteps || d.state == DayState.PART -> ", part way"
        d.state == DayState.MISSED -> ", missed"
        d.state == DayState.SKIPPED -> ", rest day"
        running && d.amount > 0 -> ", logged"
        d.amount > 0 -> ", started"
        else -> ""
    } + if (isToday) ", today" else ""
    Column(
        modifier
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .clip(RoundedCornerShape(10.dp))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = "Log ${formatDate(date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())}", onClick = onClick) else Modifier)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "${date.dayOfMonth}",
            style = mono(12.5f, if (isToday) FontWeight.ExtraBold else FontWeight.SemiBold),
            color = when {
                isToday -> saffronText()
                future || otherMonth -> Roles.ink3
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
        Canvas(Modifier.padding(top = 4.dp).size(14.dp)) {
            val u = size.width / 16f
            val r = 6 * u
            val sw = 2.5f * u
            when {
                running && (future || d == null || d.amount <= 0) -> drawCircle(track, 2 * u)
                future || d == null -> drawCircle(faint, r, style = Stroke(sw))
                d.state == DayState.KEPT -> { drawCircle(main, r); drawCircle(main, r, style = Stroke(sw)) }
                d.state == DayState.MISSED && !someSteps -> drawCircle(missed, r, style = Stroke(sw))
                d.state == DayState.SKIPPED -> drawCircle(missed, r, style = Stroke(1.5f * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * u, 2 * u))))
                d.state == DayState.UNPLANNED && d.amount <= 0 -> drawCircle(track, 2 * u)
                else -> {
                    drawCircle(track, r, style = Stroke(sw))
                    if (share > 0f) drawArc(main, -90f, 360f * share, false, Offset(2 * u, 2 * u), Size(12 * u, 12 * u), style = Stroke(sw, cap = StrokeCap.Round))
                }
            }
        }
    }
}

/** 52 weeks × 7 days, 5 dp tall, four steps from sunken to the habit's hue; today in ink. */
@Composable
private fun YearGrid(byDay: Map<Long, DayScore>, today: LocalDate, goal: Double, main: Color, zone: ZoneId, steps: Map<Long, Float>) {
    val ink = MaterialTheme.colorScheme.onSurface
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val ramp = listOf(base, lerp(base, main, 0.3f), lerp(base, main, 0.6f), main)
    val start = today.minusDays(363)
    Canvas(Modifier.padding(top = 16.dp).fillMaxWidth().height(42.8.dp)) {
        val gap = 1.3.dp.toPx()
        val cw = (size.width - gap * 51) / 52f
        val ch = 5.dp.toPx()
        for (i in 0 until 364) {
            val date = start.plusDays(i.toLong())
            val key = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val d = byDay[key]
            val share = steps[key]?.toDouble() ?: ((d?.amount ?: 0.0) / goal).coerceIn(0.0, 1.0)
            val color = when {
                date == today -> ink
                d == null || share <= 0.0 -> ramp[0]
                share < 0.5 -> ramp[1]
                share < 1.0 -> ramp[2]
                else -> ramp[3]
            }
            drawRoundRect(color, Offset((i / 7) * (cw + gap), (i % 7) * (ch + gap)), Size(cw, ch), CornerRadius(1.5.dp.toPx()))
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(start.month.getDisplayName(TextStyle.SHORT, Locale.getDefault()).uppercase() + " ${start.year}", style = mono(10.5f), color = Roles.ink3, modifier = Modifier.weight(1f))
        Text("TODAY", style = mono(10.5f), color = Roles.ink3)
    }
}

private enum class LegendKind { FULL, PART, RING }

@Composable
private fun Legend(color: Color, label: String, kind: LegendKind) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(if (kind == LegendKind.PART) 10.dp else 9.dp)) {
            when (kind) {
                LegendKind.FULL -> drawCircle(color)
                LegendKind.RING -> drawCircle(color, size.minDimension / 2 - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
                LegendKind.PART -> {
                    val u = size.width / 16f
                    drawCircle(track, 6 * u, style = Stroke(3 * u))
                    drawArc(color, -90f, 250f, false, Offset(2 * u, 2 * u), Size(12 * u, 12 * u), style = Stroke(3 * u))
                }
            }
        }
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "What gets missed": each step's share of the last 30 days, and the step that slips on weekends. */
@Composable
private fun MissedCard(analytics: com.chiraglabs.meru.data.RoutineAnalytics, steps: List<com.chiraglabs.meru.data.HabitStep>, main: Color, onWeekdaysOnly: (String) -> Unit) {
    val metrics = analytics.subtaskMetrics
    val light = lerp(main, MaterialTheme.colorScheme.surface, 0.45f)
    val weekdayOnly = steps.filter { it.weekdaysOnly }.map { it.title }.toSet()
    val weekendSlip = metrics.filter { it.stepTitle !in weekdayOnly && it.completionRate < 0.8f && (it.mostMissedDayOfWeek == "Saturday" || it.mostMissedDayOfWeek == "Sunday") }
        .minByOrNull { it.completionRate }
    Card {
        CardTitle("What gets missed", "last 30 days")
        metrics.forEach { m ->
            val pct = Math.round(m.completionRate * 100)
            Column(Modifier.padding(top = 12.dp).semantics(mergeDescendants = true) {}) {
                Row {
                    Text(m.stepTitle, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("$pct%", style = mono(12f, FontWeight.ExtraBold))
                }
                val track = MaterialTheme.colorScheme.surfaceContainerHighest
                Canvas(Modifier.padding(top = 6.dp).fillMaxWidth().height(8.dp)) {
                    val r = CornerRadius(4.dp.toPx())
                    drawRoundRect(track, cornerRadius = r)
                    if (pct > 0) drawRoundRect(if (pct >= 75) main else light, size = Size(size.width * pct / 100f, size.height), cornerRadius = r)
                }
            }
        }
        if (weekendSlip != null) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)) { append("${weekendSlip.stepTitle} slips on weekends.") }
                    append(" Make it a weekday-only step?")
                },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
            Box(
                Modifier
                    .padding(top = 10.dp)
                    .height(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(role = Role.Button, onClickLabel = "Ask for ${weekendSlip.stepTitle} on weekdays only") { onWeekdaysOnly(weekendSlip.stepTitle) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("Weekdays only", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold))
            }
        }
    }
}

@Composable
private fun MilestonesCard(
    habit: HabitEntity,
    kind: PageKind,
    plan: HabitPlanInfo,
    state: HabitHistoryUiState,
    unit: String,
    verbs: TimeVerbs,
    today: Long,
    main: Color,
    tint: Color,
) {
    val score = plan.score
    val kept = score.days.count { it.state == DayState.KEPT || it.state == DayState.PART }
    val total = when (kind) {
        PageKind.TIME -> state.totalMinutes
        PageKind.COUNT -> score.days.sumOf { it.amount }
        PageKind.CHECK -> kept.toDouble()
    }
    val list = milestonesFor(kind, score.best, kept, total, unit, habit.target)
    val nextIndex = list.indexOfFirst { !it.reached }
    val next = list.getOrNull(nextIndex)
    val from = today - 27L * DAY
    val last28 = score.days.filter { it.day >= from }
    val progress = next?.let {
        val prev = when (it.kind) {
            MilestoneKind.STREAK -> 0.0
            else -> list.take(nextIndex).filter { m -> m.kind == it.kind }.maxOfOrNull { m -> m.goal } ?: 0.0
        }
        val now = when (it.kind) {
            MilestoneKind.STREAK -> score.streak.toDouble()
            MilestoneKind.KEPT -> kept.toDouble()
            MilestoneKind.TOTAL -> total
        }
        ((now - prev) / (it.goal - prev)).coerceIn(0.0, 1.0).toFloat()
    } ?: 0f
    Card {
        CardTitle("Milestones", "${list.count { it.reached }} of ${list.size}")
        Box(Modifier.padding(top = 16.dp).fillMaxWidth()) {
            val line = MaterialTheme.colorScheme.surfaceContainerHigh
            Canvas(Modifier.fillMaxWidth().height(44.dp)) {
                val w = size.width
                val y = 21.dp.toPx()
                val h = 3.dp.toPx()
                val c0 = w / 12f
                drawRoundRect(line, Offset(c0, y), Size(w - 2 * c0, h), CornerRadius(h / 2))
                // Filled up to the last dot before the next one, then part way toward it.
                val end = when {
                    nextIndex < 0 -> w - c0
                    nextIndex == 0 -> c0
                    else -> c0 + (w - 2 * c0) * ((nextIndex - 1 + progress) / 5f)
                }
                if (end > c0) drawRoundRect(main, Offset(c0, y), Size(end - c0, h), CornerRadius(h / 2))
            }
            Row(Modifier.fillMaxWidth()) {
                list.forEachIndexed { i, m ->
                    MilestoneDot(m, isNext = i == nextIndex, progress = progress, main = main, tint = tint, modifier = Modifier.weight(1f))
                }
            }
        }
        if (next != null) {
            val keptPerWeek = last28.count { it.state == DayState.KEPT || it.state == DayState.PART } / 4.0
            val perWeek = last28.sumOf { it.amount } / 4.0
            val (bold, rest) = nextMilestoneWords(
                next = next,
                kind = kind,
                total = total,
                kept = kept,
                streak = score.streak,
                best = score.best,
                perWeek = perWeek,
                keptPerWeek = keptPerWeek,
                sessionMinutes = maxOf(habit.target, 1.0),
                sitsWord = verbs.sessions,
            )
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)) { append(bold) }
                    append(" ")
                    // The amount so far in mono, as drawn: "16 h 40 m so far".
                    val cut = rest.indexOf(" so far")
                    if (cut > 0) {
                        withStyle(SpanStyle(fontFamily = MeruMono.kicker.fontFamily)) { append(rest.substring(0, cut)) }
                        append(rest.substring(cut))
                    } else {
                        append(rest)
                    }
                },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 14.dp),
            )
        }
    }
}

@Composable
private fun MilestoneDot(m: Milestone, isNext: Boolean, progress: Float, main: Color, tint: Color, modifier: Modifier) {
    val card = MaterialTheme.colorScheme.surface
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(50.dp).offset(y = (-3).dp).clip(CircleShape).background(card), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(44.dp)
                    .then(if (isNext) Modifier.elevation(Elevation.E2, CircleShape) else Modifier)
                    .clip(CircleShape)
                    .background(
                        when {
                            m.reached -> main
                            isNext -> card
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    )
                    .then(if (!m.reached && !isNext) Modifier.settled(CircleShape) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                if (isNext) {
                    Canvas(Modifier.size(44.dp)) {
                        val u = size.width / 44f
                        drawCircle(tint, 19 * u, style = Stroke(3 * u))
                        drawArc(main, -90f, 360f * progress, false, Offset(3 * u, 3 * u), Size(38 * u, 38 * u), style = Stroke(3 * u, cap = StrokeCap.Round))
                    }
                }
                Text(
                    m.big,
                    style = mono(13f, FontWeight.Bold),
                    color = when {
                        m.reached -> Color.White
                        isNext -> MaterialTheme.colorScheme.onSurface
                        else -> Roles.ink3
                    },
                )
            }
        }
        Text(
            m.label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold),
            color = if (m.reached || isNext) MaterialTheme.colorScheme.onSurfaceVariant else Roles.ink3,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun LogHeading(text: String) {
    Kicker(text, Modifier.padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 8.dp))
}

@Composable
private fun LogCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, CardShape)
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.surface),
        content = content,
    )
}

@Composable
private fun LogRow(day: String, meta: String, tag: String, tagColor: Color, tagWidth: Dp, note: String?, onClick: (() -> Unit)? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = "Add a note", onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(day, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold), maxLines = 1, modifier = Modifier.weight(1f))
            Text(meta, style = mono(12.5f), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(
                tag,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold),
                color = tagColor,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.padding(start = 10.dp).widthIn(min = tagWidth),
            )
        }
        if (!note.isNullOrBlank()) {
            Text(
                "“$note”",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, fontStyle = FontStyle.Italic),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun LogFooter(text: String, onClick: () -> Unit) {
    Hairline()
    Text(
        text,
        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold),
        color = saffronText(),
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

/** Check-offs with steps: each day's share of steps ticked (from the step sessions). */
/** A running total's sum for each day it was logged (corrections included, never below zero). */
private fun dayTotals(habit: HabitEntity, state: HabitHistoryUiState): Map<Long, Double> {
    if (!habit.isAccumulating) return emptyMap()
    return state.countEvents.groupBy { it.day }.mapValues { (_, es) -> es.sumOf { it.amount }.coerceAtLeast(0.0) }
}

private fun stepShares(state: HabitHistoryUiState): Map<Long, Float> {
    if (state.steps.isEmpty()) return emptyMap()
    return state.sessions.filter { it.note.startsWith("Step: ") }.groupBy { it.day }
        .mapValues { (day, v) ->
            val total = state.steps.count { it.appliesOn(day) }.coerceAtLeast(1)
            (v.map { it.note }.distinct().size.toFloat() / total).coerceAtMost(1f)
        }
}

private fun dayWords(day: Long, today: Long): String = if (day == today) "Today" else formatDate(day)

/** One line of a habit's log: a day (sessions, check-ins) or a single +1/−1 (counts). */
private data class LogEntry(
    val day: Long,
    val meta: String,
    val tag: String,
    val note: String?,
    /** The session a note attaches to; null for count events. */
    val session: EffortSessionEntity? = null,
)

/** Sessions (time) or check-ins (check-offs), newest first: one entry a day. */
private fun dayEntries(kind: PageKind, plan: HabitPlanInfo, state: HabitHistoryUiState, today: Long, is24: Boolean): List<LogEntry> {
    val sessionsByDay = state.sessions.groupBy { it.day }
    return plan.score.days.asReversed()
        .filter { it.amount > 0 || it.state == DayState.MISSED || it.state == DayState.SKIPPED || it.state == DayState.KEPT }
        .map { d ->
            val daySessions = sessionsByDay[d.day].orEmpty()
            val total = state.steps.count { it.appliesOn(d.day) }
            val note = daySessions.map { it.note.substringAfter(" | ", if (it.note.startsWith("Count: ") || it.note.startsWith("Step: ")) "" else it.note).trim() }.firstOrNull { it.isNotEmpty() }
            val at = when (kind) {
                PageKind.CHECK -> (daySessions.maxOfOrNull { it.startedAt } ?: d.startedAt)
                else -> d.startedAt
            }?.let { clockWords(minuteOf(it), is24) }
            val ticked = daySessions.filter { it.note.startsWith("Step: ") }.map { it.note }.distinct().size.coerceAtMost(total)
            val inProgress = d.day == today && total > 0 && ticked in 1 until total
            // Short of the day's steps; a day logged before a step went weekday-only stays missed.
            val someSteps = d.state == DayState.MISSED && ticked in 1 until total
            // Short of the goal but not nothing: it counted in part (the "Part way" mark).
            val partWay = d.state == DayState.MISSED && total == 0 && d.amount > 0
            val meta = when {
                someSteps -> listOfNotNull(at, "$ticked of $total").joinToString(" · ")
                partWay -> listOfNotNull(at, if (kind == PageKind.TIME) durationWords(d.amount) else null).joinToString(" · ")
                d.state == DayState.MISSED -> "missed"
                d.state == DayState.SKIPPED -> "rest day"
                else -> listOfNotNull(
                    at,
                    when {
                        kind == PageKind.TIME -> durationWords(d.amount)
                        total > 0 -> "${if (d.state == DayState.KEPT) total else ticked} of $total"
                        else -> null
                    },
                ).joinToString(" · ")
            }
            val tag = when {
                someSteps -> "Some steps"
                partWay -> "Part way"
                d.state == DayState.MISSED -> "Missed"
                d.state == DayState.SKIPPED -> "Rest"
                inProgress -> "In progress"
                d.day in state.loggedLaterDays -> "Logged later"
                d.state == DayState.OPEN || d.state == DayState.UNPLANNED -> if (d.amount > 0) "So far" else ""
                d.onPlan -> "On plan"
                else -> "Off plan"
            }
            LogEntry(d.day, meta, tag, note, daySessions.lastOrNull())
        }
}

/** Counts: every +1 and −1, newest first, with where it came from. */
private fun eventEntries(state: HabitHistoryUiState, is24: Boolean): List<LogEntry> =
    state.countEvents.filter { it.amount != 0.0 }.map { e ->
        val later = e.day < Schedule.startOfDayMillis(e.createdAt)
        val tag = when {
            e.source == CountEventSource.CORRECTION.ordinal -> "Correction"
            e.source == CountEventSource.LINKED_TASK.ordinal -> "Linked task"
            e.source == CountEventSource.NOTIFICATION.ordinal -> "Notification"
            later -> "Logged later"
            else -> "Manual"
        }
        val sign = if (e.amount > 0) "+" else "−"
        LogEntry(
            day = e.day,
            meta = (if (later) "—" else clockWords(minuteOf(e.createdAt), is24)) + " · " + sign + Schedule.formatAmount(kotlin.math.abs(e.amount)),
            tag = tag,
            note = e.note.takeIf { it.isNotBlank() },
        )
    }

@Composable
private fun tagColor(tag: String): Color = when (tag) {
    "On plan", "Linked task" -> saffronText()
    "Missed", "Rest" -> Roles.ink3
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun EntryRow(e: LogEntry, today: Long, tagWidth: Dp, onNote: ((EffortSessionEntity) -> Unit)?) {
    LogRow(
        day = dayWords(e.day, today),
        meta = e.meta,
        tag = e.tag,
        tagColor = tagColor(e.tag),
        tagWidth = tagWidth,
        note = e.note,
        onClick = if (onNote != null) e.session?.let { s -> { onNote(s) } } else null,
    )
}

/**
 * The page's log card (SESSIONS, CHECK-INS or LOG): the newest [preview]
 * entries, then the footer that opens the whole history.
 */
@Composable
private fun LogPreview(title: String, entries: List<LogEntry>, preview: Int, footer: String, tagWidth: Dp, today: Long, onNote: ((EffortSessionEntity) -> Unit)?, onOpenAll: () -> Unit) {
    if (entries.isEmpty()) return
    LogHeading(title)
    LogCard {
        entries.take(preview).forEachIndexed { i, e ->
            if (i > 0) Hairline()
            EntryRow(e, today, tagWidth, onNote)
        }
        if (entries.size > preview) LogFooter(footer, onOpenAll)
    }
}

/**
 * The whole history behind "All N sessions ›", "All check-ins ›" and
 * "Every +1 and −1 ›": a full page laid out like the Logbook board, one
 * settled card per month under a kicker with its count.
 */
@Composable
private fun FullLogPage(title: String, countLine: String, entries: List<LogEntry>, unitWord: String, tagWidth: Dp, today: Long, onNote: ((EffortSessionEntity) -> Unit)?, onBack: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val months = remember(entries) {
        entries.groupBy { YearMonth.from(Instant.ofEpochMilli(it.day).atZone(zone).toLocalDate()) }.entries.toList()
    }
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp),
    ) {
        Row(Modifier.padding(horizontal = 8.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", modifier = Modifier.size(22.dp))
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
            modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() },
        )
        Text(
            buildAnnotatedString {
                append(countLine)
                append(" ")
                withStyle(SpanStyle(fontFamily = MeruMono.kicker.fontFamily, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) { append("${entries.size}") }
                append(" $unitWord.")
            },
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp),
        )
        months.forEach { (month, rows) ->
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
                Kicker(month.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + month.year, Modifier.weight(1f))
                Text("${rows.size}", style = mono(11f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val shape = RoundedCornerShape(20.dp)
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(shape)
                    .background(settledColor)
                    .settled(shape),
            ) {
                rows.forEachIndexed { i, e ->
                    if (i > 0) Hairline()
                    EntryRow(e, today, tagWidth, onNote)
                }
            }
        }
    }
}

@Composable
private fun LinksCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, CardShape)
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.surface),
        content = content,
    )
}

/** A 52 dp link row; a null [icon] draws the board's mono "±". */
@Composable
private fun LinkRow(icon: ImageVector?, text: String, muted: Boolean = false, onClick: () -> Unit) {
    val color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        } else {
            Text("±", style = mono(15f, FontWeight.Bold), color = color, textAlign = TextAlign.Center, modifier = Modifier.width(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold), color = color)
    }
}

// ── Dialogs ─────────────────────────────────────────────────────────────

/** "Log a correction" (HabitDetailCount): − and + around the amount, kept as a correction. */
@Composable
private fun CorrectionDialog(unit: String, onSave: (Int) -> Unit, onDismiss: () -> Unit) {
    var fix by remember { mutableIntStateOf(-1) }
    val what = singularUnit(unit)?.let { "a $it" } ?: "one"
    SheetDialog(
        title = "Log a correction",
        message = "For a double tap or $what you forgot. It's logged as a correction, so the history stays honest.",
        onDismiss = onDismiss,
        primary = DialogAction("Save correction", { onSave(fix) }, enabled = fix != 0),
        dismissLabel = null,
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            RoundStep("−", "Less") { fix-- }
            Text(
                (if (fix > 0) "+" else if (fix < 0) "−" else "") + kotlin.math.abs(fix),
                style = MeruMono.numeral(34),
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 80.dp).padding(horizontal = 10.dp).semantics { contentDescription = "Correction $fix" },
            )
            RoundStep("+", "More") { fix++ }
        }
    }
}

@Composable
private fun RoundStep(glyph: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(52.dp)
            .elevation(Elevation.E1, CircleShape)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.ExtraBold))
    }
}

@Composable
private fun NoteDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    MeruAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("A note for that day", style = MaterialTheme.typography.titleMedium) },
        text = { SunkenField(text, { text = it }, placeholder = "How did it go?", maxLength = 140, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { MeruDialogPrimaryButton(text = "Save", onClick = { onSave(text.trim()) }) },
        dismissButton = { MeruDialogDismissButton(text = "Cancel", onClick = onDismiss) },
    )
}
