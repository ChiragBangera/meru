package com.chiraglabs.meru.ui.calendar

import com.chiraglabs.meru.ui.theme.habitAccent

import androidx.compose.ui.semantics.heading

import androidx.compose.ui.graphics.Color

import androidx.compose.foundation.shape.CircleShape

import androidx.compose.foundation.selection.selectableGroup

import androidx.compose.foundation.selection.selectable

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitScore
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.QuickAddParser
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockRange
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.components.Radio
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import java.time.LocalDateTime
import java.time.ZoneId

/** A habit the Add sheet can place, and how it relates to the day. */
private enum class Fit { PLANNED, MISSED, KEPT, WEEKLY, UNPLANNED }

private data class Pick(val habit: HabitEntity, val fit: Fit, val line: String, val planned: Int?)

/**
 * Add at a time (board Day · tapped 2:15 pm): the day and "Add at 2:15 pm"
 * with − + to step a quarter hour, then a habit put here just for the day or
 * from now on, or a task. The timeline behind shows the ghost block as it's
 * shaped ([onChange] keeps it in step). Past days take tasks only.
 */
@Composable
fun AddAtTimeSheet(
    at: AddAt,
    habits: List<HabitEntity>,
    scores: Map<Long, HabitScore>,
    book: PlanBook,
    today: Long,
    nowMillis: Long,
    is24: Boolean,
    allTags: List<TagEntity>,
    onChange: (AddAt) -> Unit,
    onAddTask: (TaskEntity, Set<Long>) -> Unit,
    onHabit: (HabitEntity, HabitScope, Int) -> Unit,
    onNewHabit: (Int) -> Unit,
    onCreateTag: (String, String?, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val nowMinute = CalendarModel.minuteOf(nowMillis, today)
    val start = at.minute
    val startWords = clockWords(start, is24)
    val dayWord = if (at.day == today) "today" else "on " + CalendarModel.dayLabel(at.day)
    val pastDay = at.day < today
    // A past day is history: habits are logged from their page, so only tasks go there.
    var task by rememberSaveable { mutableStateOf(at.task || pastDay) }
    var title by rememberSaveable { mutableStateOf(at.title) }
    var dur by rememberSaveable { mutableStateOf(30) }
    var remind by rememberSaveable { mutableStateOf(true) }
    var fullEditor by remember { mutableStateOf(false) }
    var repeatOpen by remember { mutableStateOf(false) }

    val picks = remember(habits, scores, book, at.day, nowMinute, is24) {
        if (pastDay) return@remember emptyList()
        val weekStart = CalendarModel.weekDays(at.day).first()
        val thatDay = if (at.day == today) "today" else "that day"
        habits.filter { !it.isAccumulating && !it.deleted && it.pausedAt == null }.mapNotNull { h ->
            val weekly = h.frequencyMode == FrequencyMode.WEEKLY.ordinal
            val hd = CalendarModel.habitDay(h, at.day, today, nowMinute, book, scores[h.id])
            when {
                weekly -> {
                    val kept = scores[h.id]?.days.orEmpty().count { it.day >= weekStart && it.day <= at.day && (it.state == com.chiraglabs.meru.data.DayState.KEPT || it.state == com.chiraglabs.meru.data.DayState.PART) }
                    val per = maxOf(h.timesPerWeek, 1)
                    val left = per - kept
                    if (left <= 0) null else Pick(h, Fit.WEEKLY, "$per time${if (per == 1) "" else "s"} a week · $left left this week", hd?.window?.startMinute)
                }
                // Not on this day (a weekday habit on a Saturday, a day off its interval): an extra session here.
                hd == null -> Pick(h, Fit.UNPLANNED, "Not planned $thatDay", null)
                hd.mark == Mark.REST -> Pick(h, Fit.UNPLANNED, "Rest day · an extra session", null)
                hd.mark == Mark.MISSED -> Pick(h, Fit.MISSED, "Missed " + (hd.window?.let { clockWords(it.startMinute, is24) } ?: "") + " · try again here", hd.window?.startMinute)
                hd.mark == Mark.KEPT -> Pick(h, Fit.KEPT, "Kept ${partWords(hd.startedMinute)} · a second session", hd.window?.startMinute)
                // Any-time habits need no time; the sheet lists what has one (CalendarCreate board).
                (hd.mark == Mark.PLANNED || hd.mark == Mark.NOW) && hd.window == null -> null
                hd.mark == Mark.PLANNED || hd.mark == Mark.NOW -> {
                    val w = hd.window
                    val what = when (h.trackingMode) {
                        TrackingMode.MINUTES.ordinal -> "${PlanScore.dayGoal(h).toInt()} min"
                        TrackingMode.COUNT.ordinal -> "${Schedule.formatAmount(PlanScore.dayGoal(h))} ${h.unit.ifBlank { "times" }}"
                        else -> null
                    }
                    val started = if (hd.amount > 0) "started" else "not started"
                    Pick(h, Fit.PLANNED, listOfNotNull(if (w != null) "Planned " + clockWords(w.startMinute, is24) else "Any time", started, what).joinToString(" · "), w?.startMinute)
                }
                else -> null
            }
        }.sortedWith(compareBy({ it.fit.ordinal }, { it.planned ?: Int.MAX_VALUE }, { it.habit.title.lowercase() }))
    }
    var pickId by rememberSaveable { mutableStateOf<Long?>(at.habitId) }
    // Until one is picked: the planned habit nearest the time, else the first.
    val nearest = picks.filter { it.fit == Fit.PLANNED && it.planned != null }.minByOrNull { kotlin.math.abs(it.planned!! - start) }
    val pick = picks.firstOrNull { it.habit.id == pickId } ?: nearest ?: picks.firstOrNull()
    var planScope by rememberSaveable { mutableStateOf(false) }

    val habitLen = pick?.let { book.lengthMinutes(it.habit) } ?: 20
    val length = if (task) dur else habitLen

    // Typed words can move the day: "tomorrow", "friday".
    val parsed = remember(title) {
        if (title.isBlank()) null else QuickAddParser.parse(title, LocalDateTime.now(zone).withHour(start / 60).withMinute(start % 60))
    }
    val taskDay = parsed?.let { Schedule.startOfDayMillis(it.dueAt) } ?: at.day
    val parsedHasTime = parsed?.phrase?.any { it.isDigit() } == true
    val taskMinute = if (parsed != null && parsedHasTime) CalendarModel.minuteOf(parsed.dueAt, taskDay) else start
    val taskTitle = parsed?.title ?: title.trim()

    LaunchedEffect(task, title, length, pick?.habit?.id) {
        // A past day only takes tasks, so its ghost is always a task.
        val asTask = task || pastDay
        onChange(at.copy(length = length, title = if (asTask) taskTitle else pick?.habit?.title.orEmpty(), habitId = if (asTask) null else pick?.habit?.id, task = asTask))
    }

    fun draftTask(): TaskEntity = TaskEntity(
        title = taskTitle,
        dueAt = taskDay + taskMinute * 60_000L,
        allDay = false,
        durationMinutes = dur,
        reminderEnabled = remind,
    )

    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant

    MeruSheet(onDismissRequest = onDismiss, dims = false) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .heightIn(max = 480.dp)
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 24.dp),
        ) {
            // The day, "Add at 2:15 pm", and − + a quarter hour (board Day · tapped 2:15 pm).
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        CalendarModel.localDate(at.day).format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.getDefault())).uppercase(),
                        style = MeruMono.kicker.copy(fontSize = 11.sp, letterSpacing = 0.6.sp),
                        color = ink2,
                    )
                    Text(
                        "Add at $startWords",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold),
                        color = ink,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                StepButton("−", "15 minutes earlier", enabled = start > 0) { onChange(at.copy(minute = (start - 15).coerceAtLeast(0))) }
                Spacer(Modifier.width(8.dp))
                StepButton("+", "15 minutes later", enabled = start < LAST_QUARTER) { onChange(at.copy(minute = (start + 15).coerceAtMost(LAST_QUARTER))) }
            }
            Spacer(Modifier.height(14.dp))
            MeruSegmented(
                options = listOf(false, true),
                selectedOption = task,
                onSelect = { task = it },
                labelProvider = { if (it) "Task" else "Habit" },
                modifier = Modifier.fillMaxWidth(),
            )
            if (task) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                val cardShape = RoundedCornerShape(18.dp)
                Column(
                    Modifier
                        .padding(top = 12.dp)
                        .fillMaxWidth()
                        .elevation(Elevation.E2, cardShape)
                        .clip(cardShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 10.dp),
                ) {
                    val style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = ink)
                    Box {
                        if (title.isEmpty()) Text("What happens at $startWords?", style = style.copy(color = Roles.ink3))
                        BasicTextField(
                            value = title,
                            onValueChange = { title = it.take(120) },
                            textStyle = style,
                            singleLine = true,
                            cursorBrush = SolidColor(ink),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Task" },
                        )
                    }
                    Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(1.dp).background(CalColors.hairline))
                    val whenWords = when {
                        taskDay == at.day -> "at "
                        taskDay == CalendarModel.nextDay(today) -> "tomorrow at "
                        else -> "on " + CalendarModel.dayLabel(taskDay) + " at "
                    }
                    Text(
                        (if (taskTitle.isNotBlank()) "Task " + whenWords + clockRange(taskMinute, taskMinute + dur, is24) else "A task") +
                            (if (remind) " · reminder at " + clockWords(taskMinute, is24) else " · no reminder") +
                            ". Type “tomorrow” or “friday” to change the day.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                        color = ink2,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Row(Modifier.padding(top = 10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 30, 45, 60).forEach { d ->
                        Chip(if (d < 60) "$d min" else "1 h", d == dur, Modifier.weight(1f), mono = true) { dur = d }
                    }
                }
                Row(Modifier.padding(top = 6.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip(if (remind) "At " + clockWords(taskMinute, is24) else "No reminder", remind, Modifier.weight(1f), bell = true) { remind = !remind }
                    Chip("Repeat", false, Modifier.weight(1f)) { repeatOpen = true }
                    Chip("# Tag", false, Modifier.weight(1f)) { fullEditor = true }
                }
                Primary("Add task at " + clockWords(taskMinute, is24), enabled = taskTitle.isNotBlank(), modifier = Modifier.padding(top = 12.dp)) {
                    onAddTask(draftTask(), emptySet())
                }
            } else {
                if (pastDay) {
                    Text(
                        "This day has passed. Log a habit from its page; a task can still go here.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                        color = ink2,
                        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                    )
                } else if (picks.isEmpty()) {
                    Text(
                        "No habits to place yet. Make one for this time below.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = ink2,
                        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                    )
                } else {
                    // The list scrolls; how far it reaches and the button stay in view below it.
                    Column(
                        Modifier.padding(top = 12.dp).fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        picks.forEach { p ->
                            val on = p.habit.id == pick?.habit?.id
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (on) MaterialTheme.colorScheme.background else Color.Transparent)
                                    .selectable(selected = on, role = Role.RadioButton, onClick = { pickId = p.habit.id; if (p.fit == Fit.UNPLANNED || p.fit == Fit.MISSED) planScope = false })
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Radio(on, Modifier.size(22.dp))
                                Spacer(Modifier.width(12.dp))
                                Box(Modifier.size(12.dp).clip(CircleShape).background(habitAccent(p.habit).main))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(p.habit.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(p.line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium), color = ink2)
                                }
                            }
                        }
                        NewHabitLink(startWords) { onNewHabit(start) }
                    }
                    pick?.let { p ->
                        val (justTitle, justSub, planSub) = scopeWords(p, start, at.day == today, is24)
                        // Only habits already on this day can change their plan from here.
                        val canPlan = p.fit != Fit.UNPLANNED && p.fit != Fit.MISSED
                        val plan = planScope && canPlan
                        Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ScopePill(if (at.day == today) justTitle else "Just that day", !plan) { planScope = false }
                            if (canPlan) ScopePill(planWords(p.habit, p.fit), plan) { planScope = true }
                        }
                        Text(
                            if (plan) planSub else justSub,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                            color = ink2,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        val cta = habitCta(p, startWords, plan, dayWord)
                        Primary(cta, enabled = true, modifier = Modifier.padding(top = 12.dp)) {
                            val scope = when {
                                plan -> HabitScope.PLAN
                                p.fit == Fit.KEPT || p.fit == Fit.UNPLANNED -> HabitScope.EXTRA
                                else -> HabitScope.JUST_DAY
                            }
                            onHabit(p.habit, scope, start)
                        }
                    }
                }
                if (pastDay || picks.isEmpty()) {
                    if (!pastDay) NewHabitLink(startWords) { onNewHabit(start) }
                }
            }
        }
    }

    if (fullEditor) {
        com.chiraglabs.meru.ui.tasks.TaskEditSheet(
            initial = null,
            seed = com.chiraglabs.meru.ui.tasks.TaskDraft.of(draftTask(), emptySet()),
            allTags = allTags,
            onSave = { t, tagIds ->
                fullEditor = false
                onAddTask(t.copy(durationMinutes = dur), tagIds)
            },
            onDelete = null,
            onDismiss = { fullEditor = false },
            onCreateTag = onCreateTag,
        )
    }
    if (repeatOpen) {
        com.chiraglabs.meru.ui.tasks.RepeatSheet(
            draft = com.chiraglabs.meru.ui.tasks.TaskDraft.of(draftTask(), emptySet()),
            typed = title,
            onDone = { d ->
                if (d.title.isNotBlank()) {
                    repeatOpen = false
                    onAddTask(d.toTask(null).copy(durationMinutes = dur), emptySet())
                }
            },
            onDismiss = { repeatOpen = false },
        )
    }
}

/** "this morning" · "this afternoon" · "this evening" from the first start. */
private fun partWords(minute: Int?): String = when {
    minute == null -> "today"
    minute < 12 * 60 -> "this morning"
    minute < 17 * 60 -> "this afternoon"
    else -> "this evening"
}

/** The days a habit runs on, for "Every day at 3 pm" · "Weekdays at 3 pm". */
private fun daysWords(h: HabitEntity): String {
    val days = h.weekdays.split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()
    return when (h.frequencyMode) {
        FrequencyMode.WEEKDAYS.ordinal -> when (days) {
            setOf(1, 2, 3, 4, 5) -> "Weekdays"
            setOf(6, 7) -> "Weekends"
            else -> days.sorted().joinToString(", ") { java.time.DayOfWeek.of(it).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()) }
        }
        FrequencyMode.INTERVAL.ordinal -> if (h.intervalDays <= 1) "Every day" else "Every ${h.intervalDays} days"
        else -> "Every day"
    }
}

private fun scopeWords(p: Pick, start: Int, today: Boolean, is24: Boolean): Triple<String, String, String> {
    val at = clockWords(start, is24)
    return when (p.fit) {
        Fit.MISSED -> Triple("Just today", "Moves today's window to $at, so it can still be kept", "")
        Fit.UNPLANNED -> Triple("Just today", (if (today) "An extra session today" else "An extra session that day") + ". It doesn't change the plan or the streak.", "")
        Fit.PLANNED -> Triple(
            "Just today",
            p.planned?.let { (if (today) "Back at " else "Back to ") + clockWords(it, is24) + if (today) " tomorrow" else " after" } ?: "Any time again tomorrow",
            daysWords(p.habit) + " at " + at,
        )
        Fit.KEPT -> Triple("Just today", if (today) "A second session today" else "A second session that day", daysWords(p.habit) + " at " + at + " from tomorrow")
        Fit.WEEKLY -> Triple("Just today", "Counts toward this week", "Planned for $at from now on")
    }
}

private fun habitCta(p: Pick, at: String, plan: Boolean, dayWord: String): String {
    val t = p.habit.title
    val daily = daysWords(p.habit).let { if (it == "Every day") "daily" else "on " + it.lowercase() }
    return when {
        plan && p.fit == Fit.WEEKLY -> "Plan $t at $at"
        plan -> "Plan $t at $at $daily"
        p.fit == Fit.PLANNED || p.fit == Fit.MISSED -> "Move $t to $at $dayWord"
        p.fit == Fit.KEPT -> "Add $t at $at"
        p.fit == Fit.UNPLANNED -> "Plan $t at $at $dayWord"
        else -> "$t at $at $dayWord"
    }
}

@Composable
private fun NewHabitLink(at: String, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(top = 4.dp)
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text("+ New habit at $at", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The last quarter hour a thing can start: 11:45 pm. */
private const val LAST_QUARTER = 23 * 60 + 45

/** "Every day from now" · "Weekdays from now" · "From now on" (weekly). */
private fun planWords(h: HabitEntity, fit: Fit): String =
    if (fit == Fit.WEEKLY) "From now on" else daysWords(h) + " from now"

/** The ink-or-outlined pill for how far a habit's move reaches (board: Just today · Every day from now). */
@Composable
private fun ScopePill(label: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier
            .heightIn(min = 44.dp)
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = if (on) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = Modifier
                .clip(shape)
                .background(if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surface)
                .then(if (on) Modifier else Modifier.border(1.dp, MaterialTheme.colorScheme.outline, shape))
                .padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}

/** − or + beside "Add at …": 44 dp outlined squares. */
@Composable
private fun StepButton(sign: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .size(44.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            sign,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.3f),
        )
    }
}

/** Equal-grid chip: ink when on, raised white when off. */
@Composable
private fun Chip(label: String, on: Boolean, modifier: Modifier, mono: Boolean = false, bell: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val fg = if (on) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface
    Row(
        modifier
            .height(36.dp)
            .then(if (on) Modifier else Modifier.elevation(Elevation.E1, shape))
            .clip(shape)
            .background(if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { if (bell || mono) selected = on },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (bell) {
            Icon(Icons.Outlined.Notifications, null, tint = fg, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            style = if (mono) MeruMono.kicker.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.sp) else MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold),
            color = fg,
            maxLines = 1,
        )
    }
}

/** The ink 54 dp button that ends a sheet. */
@Composable
fun Primary(label: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(54.dp)
            .elevation(Elevation.E2, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.4f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.background, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp))
    }
}
