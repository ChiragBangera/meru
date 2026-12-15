package com.chiraglabs.meru.ui.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.Pause
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.ui.components.DialogAction
import com.chiraglabs.meru.ui.components.DialogNote
import com.chiraglabs.meru.ui.components.DialogOption
import com.chiraglabs.meru.ui.components.HabitIconNames
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.components.MeruDialogDismissButton
import com.chiraglabs.meru.ui.components.MeruDialogPrimaryButton
import com.chiraglabs.meru.ui.components.AppPanel
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.SectionLabel
import com.chiraglabs.meru.ui.components.SheetDialog
import com.chiraglabs.meru.ui.components.appDatePickerColors
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What a habit has behind it, for the header and the archive/delete dialogs. */
internal data class HabitHistory(val days: Int, val sessions: Int, val minutes: Double) {
    companion object {
        fun of(sessions: List<EffortSessionEntity>) = HabitHistory(
            days = sessions.map { it.day }.distinct().size,
            sessions = sessions.size,
            minutes = sessions.sumOf { it.minutes },
        )
    }
}

private val shortDay = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())
private val monthDay = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())

private fun localDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

private fun plural(n: Int, one: String, many: String = one + "s") = "$n " + if (n == 1) one else many

private fun hoursWords(minutes: Double): String {
    val m = Math.round(minutes).toInt()
    return when {
        m < 60 -> "$m m"
        m % 60 == 0 -> "${m / 60} h"
        else -> "${m / 60} h ${m % 60} m"
    }
}

internal fun trackSub(t: TrackingMode): String = when (t) {
    TrackingMode.MINUTES -> "Focus timer, or log the minutes after"
    TrackingMode.COUNT -> "Add as you go, toward a daily number"
    TrackingMode.DONE -> "Done or not, one tap"
}

/**
 * Edit habit (EditHabit board): the habit at a glance, then rows that each
 * open what they name. THE HABIT · SCHEDULE · MORE · PAUSE, ARCHIVE OR DELETE.
 */
@Composable
internal fun EditMainPage(
    initial: HabitEntity,
    draft: HabitDraft,
    onDraft: (HabitDraft) -> Unit,
    history: HabitHistory,
    accentMain: Color,
    accentTint: Color,
    accentName: String,
    moments: List<MomentEntity>,
    others: List<HabitEntity>,
    allTags: List<TagEntity>,
    is24: Boolean,
    onName: () -> Unit,
    onSwitch: () -> Unit,
    onSchedule: () -> Unit,
    onMore: () -> Unit,
    onPause: (() -> Unit)?,
    onResume: (() -> Unit)?,
    onArchive: (() -> Unit)?,
    onDeleteForever: (() -> Unit)?,
) {
    if (onResume != null && initial.pausedAt != null) {
        PausedLine(initial, onResume)
    }
    EditHero(initial, draft, history, accentMain, accentTint, moments, others)

    SectionLabel("The habit")
    AppPanel {
        EditRow("Name", draft.title, "$accentName · ${(HabitIconNames[draft.icon] ?: draft.icon).lowercase()}", divider = false, onClick = onName)
        EditRow("Track as", trackingWord(draft.tracking, draft.runningTotal), trackSub(draft.tracking), onClick = onSwitch, chevron = false) {
            Text("Change", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurface)
        }
        if (draft.isTime || (draft.isCount && !draft.runningTotal)) {
            GoalRow(draft, onDraft)
        }
        if (draft.hasFloor) {
            val unitWord = if (draft.isTime) "min" else draft.unit.ifBlank { "times" }
            val floor = if (draft.minimum > 0) draft.minimum else draft.suggestedMinimum
            EditRow(
                "Bad-day minimum",
                if (draft.floorOn) "$floor $unitWord still keeps the chain" else "Off",
                "Counts as part done, never as missed",
                valueSize = 13.5f,
                chevron = false,
                onClick = { onDraft(draft.copy(floorOn = !draft.floorOn, minimum = floor)) },
            ) {
                MeruSwitch(checked = draft.floorOn, onCheckedChange = { on -> onDraft(draft.copy(floorOn = on, minimum = floor)) })
            }
        }
    }

    SectionLabel("Schedule")
    val start = remember(draft, moments, others) { windowStart(draft.toHabit(initial, moments, others), moments, others) }
    AppPanel {
        EditRow("Days", draft.daysText(), null, divider = false, onClick = onSchedule)
        EditRow("Time", draft.whenText(moments, others, is24), if (start != null) draft.planText(start, is24) else null, onClick = onSchedule)
        if (rememberMeruOn()) {
            // Meru on: How Meru nudges stands in for Reminder (plan canvas HabitNudge).
            var nudgeOpen by remember { mutableStateOf(false) }
            val peek = remember(draft, moments, others) { peekMinute(draft, initial, moments, others) }
            EditRow("How Meru nudges", NudgeWords.title(draft.nudge), NudgeWords.row(draft, peek, is24), onClick = { nudgeOpen = true })
            if (nudgeOpen) {
                NudgeSheet(
                    kicker = nudgeKicker(draft, start, moments, others, is24),
                    d = draft,
                    onDraft = onDraft,
                    peek = peek,
                    is24 = is24,
                    onDone = { nudgeOpen = false },
                )
            }
        } else {
            EditRow("Reminder", editReminderValue(draft, initial, moments, others, is24), editReminderSub(draft), onClick = onSchedule)
        }
    }

    SectionLabel("More")
    AppPanel {
        val steps = draft.steps
        if (draft.isCheck) {
            EditRow(
                "Steps",
                if (steps.isEmpty()) "None" else plural(steps.size, "step"),
                steps.takeIf { it.isNotEmpty() }?.joinToString(" · ") { it.title.lowercase().replaceFirstChar { c -> if (steps.first() === it) c.uppercaseChar() else c } },
                divider = false,
                onClick = onMore,
            )
        }
        val tagWords = allTags.filter { it.id in draft.tagIds }.joinToString(" · ") { "#" + it.name }
        EditRow("Tags", tagWords.ifEmpty { "None" }, null, divider = draft.isCheck, onClick = onMore)
        EditRow(
            "Why",
            draft.why.ifBlank { "Add a line for yourself" },
            if (draft.isTime) "Shown quietly when the timer starts" else "Shown on the habit’s page",
            valueSize = 13.5f,
            onClick = onMore,
        )
    }

    SectionLabel("Pause, archive or delete")
    AppPanel {
        var first = true
        if (onPause != null) {
            EditActionRow(Icons.Rounded.Pause, "Pause", "Vacation, illness, a busy week. Strength and streak hold still.", divider = !first, onClick = onPause)
            first = false
        }
        if (onArchive != null) {
            EditActionRow(Icons.Rounded.Archive, "Archive", "Off Today and Habits. History stays in Effort; restore any time.", divider = !first, onClick = onArchive)
            first = false
        }
        if (onDeleteForever != null) {
            EditActionRow(Icons.Rounded.DeleteOutline, "Delete forever", "Removes the habit and every log of it.", danger = true, divider = !first, onClick = onDeleteForever)
        }
    }
}

private fun trackingWord(t: TrackingMode, runningTotal: Boolean) = when (t) {
    TrackingMode.MINUTES -> "Time"
    TrackingMode.COUNT -> if (runningTotal) "Count · running total" else "Count"
    TrackingMode.DONE -> "Check off"
}

private fun editReminderValue(d: HabitDraft, initial: HabitEntity, moments: List<MomentEntity>, others: List<HabitEntity>, is24: Boolean): String = when (d.reminder) {
    ReminderStyle.NONE -> "None"
    ReminderStyle.PACED -> if (d.isCount && !d.runningTotal) "Paced through the day" else "None"
    ReminderStyle.AT -> "At " + com.chiraglabs.meru.data.clockWords(d.nudgeMinute(d.toHabit(initial, moments, others), moments, others), is24)
}

private fun editReminderSub(d: HabitDraft): String? = when (d.reminder) {
    ReminderStyle.AT -> if (d.planKind == com.chiraglabs.meru.data.PlanKind.ANYTIME) "Only if it isn’t done yet" else "Only if it isn’t started yet"
    ReminderStyle.PACED -> "Until all ${d.target} are in"
    ReminderStyle.NONE -> "It still shows on Today and the calendar"
}

@Composable
private fun EditHero(
    initial: HabitEntity,
    draft: HabitDraft,
    history: HabitHistory,
    main: Color,
    tint: Color,
    moments: List<MomentEntity>,
    others: List<HabitEntity>,
) {
    val shape = RoundedCornerShape(20.dp)
    val amount = when {
        draft.isTime -> "${draft.target} min a day"
        draft.isCount && draft.runningTotal -> "a running total"
        draft.isCount -> "${draft.target} ${draft.unit.ifBlank { "times" }} a day"
        else -> draft.daysText().lowercase()
    }
    val whenWords = draft.whenText(moments, others, false).replaceFirstChar { it.lowercaseChar() }
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .elevation(Elevation.E2, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HueDisc(main, tint)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                draft.title.ifBlank { initial.title },
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.ExtraBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${trackingWord(draft.tracking, false)} · $amount · $whenWords",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            Text(
                "Started ${localDate(initial.createdAt).format(monthDay)} · ${plural(history.days, "day")} of history",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = Roles.ink3,
            )
        }
    }
}

@Composable
private fun PausedLine(initial: HabitEntity, onResume: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val back = initial.resumeAt?.let { " · back " + localDate(it).format(shortDay) } ?: ""
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .padding(bottom = 12.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Paused ${localDate(initial.pausedAt!!).format(monthDay)}$back",
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp),
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier
                .height(36.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primary)
                .clickable(role = Role.Button, onClick = onResume)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Resume", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

/**
 * A row in the Edit habit panels: a 96 dp key column in ink2, the value in
 * 14.5 bold with an optional 12 sp line under it, then a chevron or a
 * trailing control.
 */
@Composable
private fun EditRow(
    key: String,
    value: String,
    sub: String?,
    divider: Boolean = true,
    valueSize: Float = 14.5f,
    chevron: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Column {
        if (divider) Hairline()
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                key,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(96.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    value,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = valueSize.sp, lineHeight = 19.sp, fontWeight = FontWeight.ExtraBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (sub != null) {
                    Text(
                        sub,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                trailing()
            }
            if (chevron) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Roles.ink3, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** Daily goal as chips: 10m 20m 30m 45m for time; four amounts around the goal for a count. */
@Composable
private fun GoalRow(draft: HabitDraft, onDraft: (HabitDraft) -> Unit) {
    val options = if (draft.isTime) {
        (listOf(10, 20, 30, 45) + draft.target).distinct().sorted().let { if (it.size > 4) it.filter { m -> m != listOf(10, 20, 30, 45).minBy { o -> Math.abs(o - draft.target) } } else it }
    } else {
        val t = draft.target
        (listOf(maxOf(1, t / 2), maxOf(1, t - 2), t, t + 2).distinct().sorted() + listOf(t + 4, t + 6)).distinct().take(4).sorted()
    }
    val suffix = if (draft.isTime) "m" else ""
    Column {
        Hairline()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Daily goal",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(96.dp),
            )
            Spacer(Modifier.width(12.dp))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEach { v ->
                    val on = v == draft.target
                    Box(
                        Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable(role = Role.RadioButton, onClickLabel = "$v") {
                                val floor = if (draft.minimum >= v) maxOf(1, Math.round(v / 4f)) else draft.minimum
                                onDraft(draft.copy(target = v, minimum = floor))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "$v$suffix",
                            style = MeruMono.kicker.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
                            color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
        if (draft.isCount) {
            Text(
                draft.unit.ifBlank { "times" } + " a day",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 122.dp, bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun EditActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    sub: String,
    divider: Boolean,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val tone = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Column {
        if (divider) Hairline()
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = tone, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold), color = tone)
                Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ── Dialogs ──────────────────────────────────────────────────────────────

private enum class PauseFor { WEEK, DATE, OPEN }

/** Pause: for a week, until a date, or until I resume it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PauseDialog(title: String, onPause: (Long?) -> Unit, onDismiss: () -> Unit) {
    var choice by remember { mutableStateOf(PauseFor.WEEK) }
    var date by remember { mutableStateOf<Long?>(null) }
    var picking by remember { mutableStateOf(false) }
    val week = remember { Pause.dayAfter(7) }
    val until = when (choice) {
        PauseFor.WEEK -> localDate(week).format(shortDay)
        PauseFor.DATE -> date?.let { localDate(it).format(shortDay) } ?: "a date"
        PauseFor.OPEN -> "you resume"
    }
    SheetDialog(
        title = "Pause $title",
        message = "It leaves Today and stops nudging. Paused days don't count against strength or the streak.",
        onDismiss = onDismiss,
        primary = DialogAction("Pause until $until", {
            when (choice) {
                PauseFor.WEEK -> onPause(week)
                PauseFor.DATE -> if (date != null) onPause(date) else picking = true
                PauseFor.OPEN -> onPause(null)
            }
        }),
    ) {
        DialogOption("For a week", "Back on " + localDate(week).format(shortDay), choice == PauseFor.WEEK) { choice = PauseFor.WEEK }
        DialogOption(
            "Until a date…",
            date?.let { "Back on " + localDate(it).format(shortDay) } ?: "Pick the day it comes back",
            choice == PauseFor.DATE,
        ) { choice = PauseFor.DATE; picking = true }
        DialogOption("Until I resume it", "Find it under Paused on Habits", choice == PauseFor.OPEN) { choice = PauseFor.OPEN }
    }
    if (picking) {
        val tomorrowUtc = LocalDate.now().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date?.let { localDate(it).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() } ?: tomorrowUtc,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= tomorrowUtc
            },
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            colors = appDatePickerColors(),
            confirmButton = {
                MeruDialogPrimaryButton("Set date", onClick = {
                    state.selectedDateMillis?.let { utc ->
                        val day = Instant.ofEpochMilli(utc).atZone(ZoneOffset.UTC).toLocalDate()
                        date = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        choice = PauseFor.DATE
                    }
                    picking = false
                })
            },
            dismissButton = { MeruDialogDismissButton("Cancel", onClick = { picking = false }) },
        ) {
            DatePicker(state = state, colors = appDatePickerColors())
        }
    }
}

@Composable
internal fun ArchiveDialog(title: String, history: HabitHistory, onArchive: () -> Unit, onDismiss: () -> Unit) {
    val kept = if (history.days > 0) "Its ${plural(history.days, "day")} of history stay" else "Its history stays"
    SheetDialog(
        title = "Archive $title?",
        message = "It comes off Today and Habits. $kept in Effort, and you can restore it from there.",
        onDismiss = onDismiss,
        primary = DialogAction("Archive", onArchive),
        dismissLabel = "Keep it",
    )
}

@Composable
internal fun DeleteDialog(title: String, tracking: TrackingMode, history: HabitHistory, onDelete: () -> Unit, onArchiveInstead: () -> Unit, onDismiss: () -> Unit) {
    val what = when {
        history.sessions == 0 -> "the habit"
        tracking == TrackingMode.MINUTES ->
            "the habit and all ${plural(history.sessions, "session")} (${hoursWords(history.minutes)})"
        tracking == TrackingMode.COUNT -> "the habit and all ${plural(history.sessions, "log")}"
        else -> "the habit and all ${plural(history.sessions, "check-in")}"
    }
    SheetDialog(
        title = "Delete $title forever?",
        message = "This removes $what. It can't be undone, not even from a backup made after today.",
        onDismiss = onDismiss,
        primary = DialogAction("Delete forever", onDelete, destructive = true),
        dismissLabel = "Archive instead",
        onDismissButton = onArchiveInstead,
        content = { DialogNote("Archive keeps the history and still takes it off your day.", Icons.Rounded.Archive) },
    )
}

/** Track it differently: the other two ways, with what happens to the history. */
@Composable
internal fun SwitchDialog(current: TrackingMode, history: HabitHistory, onSwitch: (TrackingMode) -> Unit, onDismiss: () -> Unit) {
    val choices = listOf(TrackingMode.DONE, TrackingMode.COUNT, TrackingMode.MINUTES).filter { it != current }
    var pick by remember { mutableStateOf(choices.first()) }
    val noun = when (current) {
        TrackingMode.MINUTES -> "session"
        TrackingMode.COUNT -> "log"
        TrackingMode.DONE -> "check-in"
    }
    val stays = if (history.sessions > 0) "Your ${plural(history.sessions, noun)} stay." else "Nothing is lost."
    val reading = when (pick) {
        TrackingMode.DONE -> "a day with any $noun counts as done."
        TrackingMode.COUNT -> if (current == TrackingMode.MINUTES) "each session counts as 1." else "each check-in counts as 1."
        TrackingMode.MINUTES -> "each day's log counts toward your minutes."
    }
    SheetDialog(
        title = "Track it differently?",
        message = "$stays From today they're read in the new way: $reading",
        onDismiss = onDismiss,
        primary = DialogAction("Switch", { onSwitch(pick) }),
        dismissLabel = "Keep " + trackingWord(current, false).lowercase(),
    ) {
        choices.forEach { t ->
            DialogOption(trackingWord(t, false), switchSub(t, current), pick == t) { pick = t }
        }
    }
}

private fun switchSub(t: TrackingMode, from: TrackingMode): String = when (t) {
    TrackingMode.DONE -> "Done or not, one tap"
    TrackingMode.COUNT -> if (from == TrackingMode.MINUTES) "Sessions become a count of 1 each" else "Check-ins become a count of 1 each"
    TrackingMode.MINUTES -> "Focus timer, or log the minutes after"
}
