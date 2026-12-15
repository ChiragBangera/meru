package com.chiraglabs.meru.ui.habits

import androidx.compose.ui.graphics.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.timer.formatClock
import com.chiraglabs.meru.timer.TimerStateHolder
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.rememberReduceMotion
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.components.HabitIcon
import com.chiraglabs.meru.ui.components.formatDuration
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
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The type chips above the list. */
enum class TypeChip(val label: String) { ALL("All"), TIME("Time"), COUNT("Count"), CHECK("Check") }

fun TypeChip.matches(h: HabitEntity): Boolean = when (this) {
    TypeChip.ALL -> true
    TypeChip.TIME -> h.trackingMode == TrackingMode.MINUTES.ordinal
    TypeChip.COUNT -> h.trackingMode == TrackingMode.COUNT.ordinal
    TypeChip.CHECK -> h.trackingMode == TrackingMode.DONE.ordinal
}

@Composable
fun TypeChips(selected: TypeChip, counts: Map<TypeChip, Int>, onSelect: (TypeChip) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TypeChip.entries.forEach { chip ->
            CountChip(chip.label, counts[chip] ?: 0, chip == selected) { onSelect(chip) }
        }
    }
}

private val CountChipShape = RoundedCornerShape(18.dp)

/** "Time 3": ink when on, white at e1 when off; the count in mono at 70%. */
@Composable
fun CountChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .then(if (selected) Modifier else Modifier.elevation(Elevation.E1, CountChipShape))
            .clip(CountChipShape)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
            .selectable(selected = selected, role = Role.RadioButton) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .height(36.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold), color = fg)
        Text(
            "$count",
            style = MeruMono.kicker.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            color = fg.copy(alpha = 0.7f),
        )
    }
}

/** A group label's mark: diamond on a moment, circle otherwise, square for Paused. */
enum class GroupMark { DIAMOND, CIRCLE, SQUARE }

/** "MORNING · after coffee, 6:30 am". */
@Composable
fun GroupLabel(label: String, note: String?, mark: GroupMark, top: androidx.compose.ui.unit.Dp = 20.dp) {
    Row(
        Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = top, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .size(9.dp)
                .rotate(if (mark == GroupMark.DIAMOND) 45f else 0f)
                .clip(if (mark == GroupMark.CIRCLE) CircleShape else RoundedCornerShape(2.dp))
                .background(Roles.ink3),
        )
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp))
        if (note != null) {
            Text(
                "· $note",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The note beside a group's label. */
fun groupNote(group: HabitGroup, rows: List<Pair<HabitEntity, HabitPlanInfo>>, is24: Boolean, momentMinute: (Long) -> Int?): String? {
    val infos = rows.map { it.second }
    return when (group) {
        HabitGroup.RUNNING -> "running total, no daily target"
        HabitGroup.ALL_DAY -> "no set time"
        HabitGroup.THIS_WEEK -> rows.singleOrNull()?.first?.let { h ->
            if (h.frequencyMode == FrequencyMode.WEEKLY.ordinal) "any ${maxOf(h.timesPerWeek, 1)} days" else "any ${maxOf(h.timesPerMonth, 1)} days a month"
        } ?: "a few times a week"
        else -> {
            // The first habit's moment names the group: "after coffee, 06:30", "before bedtime, 22:30".
            val first = infos.firstOrNull() ?: return null
            val minute = first.momentId?.let(momentMinute)
            if (first.momentId != null && first.anchor != null && minute != null) {
                (if (first.anchorBefore) "before " else "after ") + first.anchor + ", " + clockWords(minute, is24)
            } else {
                infos.mapNotNull { it.start }.minOrNull()?.let { "from ${clockWords(it, is24)}" }
            }
        }
    }
}

/** "Daily · 20 min · after coffee". */
fun rowLine(h: HabitEntity, info: HabitPlanInfo?, linkedTag: String?, is24: Boolean): String {
    val days = when (h.frequencyMode) {
        FrequencyMode.WEEKDAYS.ordinal -> when (h.weekdays) {
            "1,2,3,4,5" -> "Weekdays"
            "6,7" -> "Weekends"
            else -> h.weekdays.split(",").mapNotNull { it.trim().toIntOrNull() }.sorted()
                .joinToString(", ") { listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")[(it - 1).coerceIn(0, 6)] }
        }
        FrequencyMode.WEEKLY.ordinal -> {
            val left = (maxOf(h.timesPerWeek, 1) - (info?.keptThisWeek ?: 0)).coerceAtLeast(0)
            "${h.timesPerWeek} times a week" + if (left > 0) " · $left left" else " · done"
        }
        FrequencyMode.MONTHLY.ordinal -> "${h.timesPerMonth} days a month"
        FrequencyMode.INTERVAL.ordinal -> "Every ${h.intervalDays} days"
        else -> "Daily"
    }
    if (h.isAccumulating) {
        return if (linkedTag != null) "Linked to #$linkedTag · tasks add +1" else "Running total" + (h.unitLabel?.let { " of $it" } ?: "")
    }
    // Today's asked steps, as the steps pill counts them (weekday-only steps sit out weekends).
    val steps = com.chiraglabs.meru.data.stepsFor(h.stepsJson, Schedule.startOfDayMillis(System.currentTimeMillis()))
    val amount = when (h.trackingMode) {
        TrackingMode.MINUTES.ordinal -> "${Schedule.formatAmount(h.target)} min"
        TrackingMode.COUNT.ordinal -> "${Schedule.formatAmount(h.target)} ${h.unit.ifBlank { "times" }}"
        else -> if (steps.isNotEmpty()) "${steps.size} steps" else null
    }
    val whenWords = when {
        info?.anchor != null && info.afterHabitId != null -> "after ${info.anchor}"
        info?.anchor != null -> (if (info.anchorBefore) "before " else "after ") + info.anchor
        info?.start != null -> clockWords(info.start, is24)
        else -> null
    }
    return listOfNotNull(days, amount, whenWords).joinToString(" · ")
}

/** Durations in words (Build plan §2): 20 min · 1 h 20 m · 6 h 40 m. */
fun durationWords(minutes: Double): String {
    val total = Math.round(minutes).toInt()
    return if (total < 60) "$total min" else formatDuration(total.toDouble())
}

/** "2 h 20 m this week", "118 of 140 pages", "6 of 7 days", "412 total · +23 this week". */
fun rowMetric(h: HabitEntity, info: HabitPlanInfo): String = when {
    h.isAccumulating -> "${Schedule.formatAmount(info.lifetime)} total · +${Schedule.formatAmount(info.calendarWeekAmount)} this week"
    h.frequencyMode == FrequencyMode.WEEKLY.ordinal -> "${info.keptThisWeek} of ${info.plannedThisWeek} done"
    h.trackingMode == TrackingMode.MINUTES.ordinal -> "${durationWords(info.calendarWeekAmount)} this week"
    h.trackingMode == TrackingMode.COUNT.ordinal ->
        "${Schedule.formatAmount(info.weekAmount)} of ${Schedule.formatAmount(info.weekGoal)} ${h.unit.ifBlank { "times" }}"
    else -> "${info.keptThisWeek} of ${info.plannedThisWeek} days"
}

/**
 * A Habits list row: icon, name with its type, the plan line, a strength bar
 * with this week's number, and a dial that logs. Tap for history, hold to edit.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryRow(
    row: HabitRowUi,
    info: HabitPlanInfo?,
    is24: Boolean,
    divider: Boolean,
    chainAbove: Boolean,
    chainBelow: Boolean,
    timerRunning: Boolean,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDial: () -> Unit,
    onDialLong: () -> Unit,
    onStep: (index: Int) -> Unit = {},
) {
    val h = row.habit
    val accent = habitAccent(h)
    val haptic = LocalHapticFeedback.current
    val chain = Roles.ink3.copy(alpha = 0.55f)
    val runningTint = lerp(MaterialTheme.colorScheme.surface, accent.container, 0.3f)
    Column {
        if (divider) Hairline()
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (timerRunning) Modifier.background(runningTint) else Modifier)
                .drawBehind {
                    // Dotted chain from this habit's icon to the one that follows it.
                    val x = 34.dp.toPx()
                    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                    if (chainAbove) drawLine(chain, Offset(x, 0f), Offset(x, 12.dp.toPx()), 2.dp.toPx(), pathEffect = dash)
                    if (chainBelow) drawLine(chain, Offset(x, 56.dp.toPx()), Offset(x, size.height), 2.dp.toPx(), pathEffect = dash)
                }
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = "Open ${h.title}",
                    onLongClickLabel = "Edit ${h.title}",
                    onClick = onOpen,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onEdit()
                    },
                )
                .heightIn(min = 72.dp)
                .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(accent.container), contentAlignment = Alignment.Center) {
                HabitIcon(h.icon, tint = accent.main, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        h.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(6.dp))
                    TypeTag(HabitGroups.typeTag(h))
                }
                // TimerMinimized board: the running habit's line is the timer itself.
                val running = if (timerRunning) runningLine() else null
                Text(
                    running ?: rowLine(h, info, row.linkedTag?.name, is24),
                    style = if (running != null) {
                        MeruMono.kicker.copy(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
                    } else {
                        MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp)
                    },
                    color = if (running != null) accent.onContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
                if (info != null) StrengthLine(h, info, accent.main)
            }
            Spacer(Modifier.width(12.dp))
            if (row.steps.isNotEmpty() && h.trackingMode == TrackingMode.DONE.ordinal) {
                StepsPill(h, onToggleStep = onStep, onToggleAll = onDial)
            } else {
                Dial(row, info, accent.main, timerRunning, onDial, onDialLong)
            }
        }
    }
}

/** TIME · COUNT · CHECK · TOTAL in a small sunken pill. */
@Composable
private fun TypeTag(text: String) {
    Box(
        Modifier
            .height(16.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MeruMono.kicker.copy(fontSize = 9.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StrengthLine(h: HabitEntity, info: HabitPlanInfo, main: Color) = CappedFont {
    androidx.compose.foundation.layout.BoxWithConstraints {
    // Narrow rows (small phones, large text) keep the label and say "▼11" without "this wk".
    val compact = maxWidth < 250.dp
    val style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
    val mono = MeruMono.kicker.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (h.isAccumulating) {
            Text(rowMetric(h, info), style = mono, color = MaterialTheme.colorScheme.onSurface)
            return@Row
        }
        val track = MaterialTheme.colorScheme.surfaceContainerHighest
        val tickInk = MaterialTheme.colorScheme.onSurface
        val lost = Roles.missed
        val now = info.strength / 100f
        val weekAgo = ((info.strength - info.trend) / 100f).coerceIn(0f, 1f)
        val trendWords = when {
            info.trend > 0 -> "up ${info.trend} since last week"
            info.trend < 0 -> "down ${-info.trend} since last week"
            else -> "same as last week"
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            modifier = Modifier.clearAndSetSemantics { contentDescription = "Strength ${info.strength} of 100, $trendWords" },
        ) {
            Text("STRENGTH", style = mono.copy(fontSize = 9.5.sp, letterSpacing = 0.5.sp), color = ink2)
            // The fill is strength now; the tick is where it stood a week ago, so a
            // drop shows as a grey gap and a rise as fill past the tick.
            Canvas(Modifier.width(if (compact) 44.dp else 64.dp).height(12.dp)) {
                val h6 = 6.dp.toPx()
                val top = (size.height - h6) / 2
                val r = CornerRadius(3.dp.toPx())
                drawRoundRect(track, Offset(0f, top), Size(size.width, h6), cornerRadius = r)
                if (weekAgo > now) drawRect(lost, Offset(size.width * now, top), Size(size.width * (weekAgo - now), h6))
                if (now > 0f) drawRoundRect(main, Offset(0f, top), Size(size.width * now, h6), cornerRadius = r)
                if (info.trend != 0) {
                    val w = 2.dp.toPx()
                    val x = (size.width * weekAgo - w / 2).coerceIn(0f, size.width - w)
                    drawRoundRect(tickInk, Offset(x, 0f), Size(w, size.height), cornerRadius = CornerRadius(1.dp.toPx()))
                }
            }
            Text("${info.strength}", style = mono, color = MaterialTheme.colorScheme.onSurface)
            if (info.trend != 0) {
                Text(
                    (if (info.trend > 0) "▲" else "▼") + kotlin.math.abs(info.trend) + if (compact) "" else " this wk",
                    style = style,
                    // The arrow says which way; red is for overdue only, and green isn't in the system.
                    color = ink2,
                    maxLines = 1,
                )
            }
        }
        // Too tight to say it whole: the week's figure stays on the habit page.
        if (!compact) Text("· " + rowMetric(h, info), style = style, color = ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    }
}

/**
 * Text inside fixed-size marks (the dial's ring, the strength line) stops
 * growing past the normal size, as the dock label does: larger would spill
 * out of the ring. The habit's name and plan line still scale.
 */
@Composable
internal fun CappedFont(content: @Composable () -> Unit) {
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, minOf(d.fontScale, 1f)),
        content = content,
    )
}

/** The row's dial: done, now (saffron), progress ring, or rest. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Dial(row: HabitRowUi, info: HabitPlanInfo?, main: Color, timerRunning: Boolean, onTap: () -> Unit, onLong: () -> Unit) {
    val h = row.habit
    // The row's own done flag wins: it knows today's stretched goal and steps.
    val kind = when {
        timerRunning -> DialKind.NOW
        row.doneToday -> DialKind.DONE
        info?.dial == DialKind.DONE || info == null -> DialKind.RING
        else -> info.dial
    }
    val isTime = h.trackingMode == TrackingMode.MINUTES.ordinal
    val isCount = h.trackingMode == TrackingMode.COUNT.ordinal
    // A running total fills toward its usual day, as other counts fill toward their goal.
    val progress = if (h.isAccumulating) {
        info?.let { (it.todayAmount / it.usualDay).toFloat().coerceIn(0f, 1f) } ?: 0f
    } else {
        row.progress
    }
    // The number always carries its unit underneath: "3 / MIN LEFT"... in two short lines.
    val minutesLeft = kotlin.math.ceil((row.effectiveTarget - row.todayEffort).coerceAtLeast(0.0) - 1e-9).coerceAtLeast(0.0)
    val ringText = when {
        h.isAccumulating -> Schedule.formatAmount(info?.todayAmount ?: row.todayCount)
        // Whole minutes left, rounded up (6 m 15 s sat of 20 leaves 14), as Today says it.
        isTime -> if (minutesLeft >= 60) durationWords(minutesLeft).substringBefore(" ") + "h" else Schedule.formatAmount(minutesLeft)
        isCount -> Schedule.formatAmount(row.todayEffort)
        row.steps.isNotEmpty() -> "${row.steps.count { it.done }}/${row.steps.size}"
        else -> ""
    }
    val ringCaption = when {
        h.isAccumulating -> "TODAY"
        isTime -> if (minutesLeft >= 60) "LEFT" else "MIN"
        isCount -> "OF " + Schedule.formatAmount(row.effectiveTarget)
        row.steps.isNotEmpty() -> "STEPS"
        else -> ""
    }
    val label = when {
        timerRunning -> "Open the running timer"
        kind == DialKind.DONE -> "${h.title} done. Tap to undo"
        isTime -> "Start ${h.title}, ${durationWords(minutesLeft)} left"
        isCount -> "Add ${row.paceStep} to ${h.title}, ${Schedule.formatAmount(row.todayEffort)} of ${Schedule.formatAmount(row.effectiveTarget)}"
        h.isAccumulating -> "Add ${row.paceStep} to ${h.title}, $ringText today"
        else -> "Mark ${h.title} done"
    }
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = MaterialTheme.colorScheme.onSurface
    val saffron = Roles.now
    val onSaffron = InkSaffron.Ink
    val stone = Roles.ink3
    val textStyle = MeruMono.kicker.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
    val captionStyle = MeruMono.kicker.copy(fontSize = 6.5.sp, lineHeight = 7.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp)
    // Motion board, "A count ticks": each tap on a count dial is felt and seen
    // without looking: a press, one CLOCK_TICK, a "+N" that rises and fades,
    // the ring stepping and the number rolling up. Ten fast taps, ten ticks.
    val ticks = !timerRunning && (h.isAccumulating || (isCount && kind != DialKind.DONE))
    val view = LocalView.current
    val reduceMotion = rememberReduceMotion()
    val floats = remember { mutableStateListOf<Long>() }
    var nextFloat by remember { mutableLongStateOf(0L) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed) MotionTokens.PressScaleDial else 1f, MotionTokens.press(), label = "dial.press")
    val shownProgress by animateFloatAsState(progress, if (reduceMotion) snap() else tween(200, easing = MotionTokens.StandardEasing), label = "dial.ring")
    val floatColor = if (isDarkScheme) main else habitAccent(h).onContainer
    val runProgress = if (timerRunning) runProgress() else 0f
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
    Box(
        Modifier
            .size(44.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(CircleShape)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    if (ticks) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        if (!reduceMotion) floats.add(nextFloat++)
                    }
                    onTap()
                },
                onLongClick = onLong,
                onLongClickLabel = "More ways to log",
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(36.dp)) {
            val r = size.minDimension / 2
            val c = center
            when (kind) {
                DialKind.DONE -> {
                    drawCircle(main, r)
                    val p = Path().apply {
                        moveTo(c.x - r * 0.35f, c.y + r * 0.02f)
                        lineTo(c.x - r * 0.12f, c.y + r * 0.25f)
                        lineTo(c.x + r * 0.33f, c.y - r * 0.22f)
                    }
                    drawPath(p, Color.White, style = Stroke(2.8.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                }
                DialKind.NOW -> if (timerRunning) {
                    // The run's progress in the habit's colour, with pause bars.
                    val sw = 4.dp.toPx()
                    drawCircle(track, r - sw / 2, style = Stroke(sw))
                    if (runProgress > 0f) {
                        drawArc(main, -90f, 360f * runProgress, false, Offset(sw / 2, sw / 2), Size(size.width - sw, size.height - sw), style = Stroke(sw, cap = StrokeCap.Round))
                    }
                    val s = size.width / 40f
                    drawRoundRect(ink, Offset(15f * s, 13.5f * s), Size(3.4f * s, 13f * s), androidx.compose.ui.geometry.CornerRadius(1.2f * s))
                    drawRoundRect(ink, Offset(21.6f * s, 13.5f * s), Size(3.4f * s, 13f * s), androidx.compose.ui.geometry.CornerRadius(1.2f * s))
                } else {
                    drawCircle(saffron, r)
                    if (isTime) {
                        val p = Path().apply {
                            moveTo(c.x - r * 0.18f, c.y - r * 0.33f)
                            lineTo(c.x - r * 0.18f, c.y + r * 0.33f)
                            lineTo(c.x + r * 0.35f, c.y)
                            close()
                        }
                        drawPath(p, onSaffron)
                    } else {
                        val s = 2.6.dp.toPx()
                        drawLine(onSaffron, Offset(c.x - r * 0.32f, c.y), Offset(c.x + r * 0.32f, c.y), s, StrokeCap.Round)
                        if (isCount || h.isAccumulating) drawLine(onSaffron, Offset(c.x, c.y - r * 0.32f), Offset(c.x, c.y + r * 0.32f), s, StrokeCap.Round)
                    }
                }
                DialKind.RING -> {
                    val sw = 4.dp.toPx()
                    drawCircle(track, r - sw / 2, style = Stroke(sw))
                    if (shownProgress > 0f) {
                        drawArc(main, -90f, 360f * shownProgress.coerceIn(0f, 1f), false, Offset(sw / 2, sw / 2), Size(size.width - sw, size.height - sw), style = Stroke(sw, cap = StrokeCap.Round))
                    }
                }
                DialKind.REST -> {
                    drawCircle(stone, r - 1.dp.toPx(), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))))
                    drawLine(stone, Offset(c.x - r * 0.3f, c.y), Offset(c.x + r * 0.3f, c.y), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        if (kind == DialKind.RING && ringText.isNotEmpty()) {
            // The number rolls up (never fades); reduced motion swaps in place.
            AnimatedContent(
                targetState = ringText,
                transitionSpec = {
                    if (reduceMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (slideInVertically(tween(200, easing = MotionTokens.StandardEasing)) { it } togetherWith
                            slideOutVertically(tween(200, easing = MotionTokens.StandardEasing)) { -it })
                    }
                },
                modifier = Modifier.clip(RoundedCornerShape(2.dp)),
                label = "dial.number",
            ) { t ->
                CappedFont {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(t, style = textStyle.copy(lineHeight = 12.sp), color = ink, maxLines = 1)
                    if (ringCaption.isNotEmpty()) {
                        Text(ringCaption, style = captionStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
                }
            }
        }
    }
    floats.forEach { id ->
        key(id) { TickFloat("+${row.paceStep}", floatColor) { floats.remove(id) } }
    }
    }
}

/** The "+N" beside a count dial: rises 16 dp over 360 ms and fades out. */
@Composable
private fun TickFloat(text: String, color: Color, onDone: () -> Unit) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        t.animateTo(1f, tween(360, easing = MotionTokens.StandardEasing))
        onDone()
    }
    Text(
        text,
        style = MeruMono.kicker.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
        color = color,
        modifier = Modifier
            // Beside the dial, not over it as on the board: the row's card
            // clips anything above a top row's dial.
            .offset(x = (-40).dp, y = (-4).dp)
            .graphicsLayer {
                translationY = -16.dp.toPx() * t.value
                alpha = 1f - t.value
            }
            .clearAndSetSemantics {},
    )
}

// Locale.ENGLISH: the board's "Sep", where some English locales write "Sept".
private val monthDay = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
private val weekdayMonthDay = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH)

/** "Paused Sep 28 · back Mon, Oct 12" or "Paused Aug 30 · no end date". */
fun pausedLine(h: HabitEntity, zone: ZoneId = ZoneId.systemDefault()): String {
    fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val since = h.pausedAt?.let { "Paused " + day(it).format(monthDay) } ?: "Paused"
    val back = h.resumeAt?.let { "back " + day(it).format(weekdayMonthDay) } ?: "no end date"
    return "$since · $back"
}

/** Paused habits sink into one settled panel with Resume on each. Tap for history, hold to edit. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PausedPanel(habits: List<HabitEntity>, onOpen: (HabitEntity) -> Unit, onEdit: (HabitEntity) -> Unit, onResume: (HabitEntity) -> Unit) {
    SettledPanel {
        habits.forEachIndexed { i, h ->
            if (i > 0) Hairline()
            Row(
                Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        role = Role.Button,
                        onClickLabel = "Open ${h.title}",
                        onLongClickLabel = "Edit ${h.title}",
                        onClick = { onOpen(h) },
                        onLongClick = { onEdit(h) },
                    )
                    .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettledIcon { Icon(Icons.Rounded.Pause, null, tint = settledInk, modifier = Modifier.size(18.dp)) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(h.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        pausedLine(h),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                SmallPill("Resume") { onResume(h) }
            }
        }
    }
}

/** Shown when the filter includes archived habits: settled, with Restore. */
@Composable
fun ArchivedPanel(habits: List<HabitEntity>, onOpen: (HabitEntity) -> Unit, onRestore: (HabitEntity) -> Unit) {
    SettledPanel {
        habits.forEachIndexed { i, h ->
            if (i > 0) Hairline()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClickLabel = "Open ${h.title}") { onOpen(h) }
                    .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettledIcon { HabitIcon(h.icon, tint = settledInk, modifier = Modifier.size(20.dp)) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(h.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "Archived · history kept",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SmallPill("Restore") { onRestore(h) }
            }
        }
    }
}

/** "Archived · 4 habits, history kept ›", to Effort, where each can be restored. */
@Composable
fun ArchivedLink(count: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .padding(top = 10.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClickLabel = "Open Effort", onClick = onClick)
            .height(48.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Archived · $count habit${if (count == 1) "" else "s"}, history kept",
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

/** Ink 2, not the Stone hue: Stone belongs to a practice (hue is identity). */
private val settledInk: Color
    @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

@Composable
private fun SettledIcon(content: @Composable () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(if (isDarkScheme) MaterialTheme.colorScheme.surfaceContainerHighest else Color(0xFFE3DFD7)),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun SettledPanel(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(settledColor)
            .settled(shape),
    ) { content() }
}

@Composable
private fun SmallPill(text: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier
            .height(36.dp)
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold))
    }
}

/** A white e1 panel holding a group's rows. */
@Composable
fun GroupPanel(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface),
    ) { content() }
}

/** "Focusing · 17:52 left" (or "Paused · …"), ticking each second, for the running timer. */
@Composable
private fun runningLine(): String? {
    val timer by TimerStateHolder.state.collectAsStateWithLifecycle()
    val tick by TimerStateHolder.tick.collectAsStateWithLifecycle()
    @Suppress("UNUSED_EXPRESSION") tick
    val t = timer ?: return null
    val word = if (t.paused) "Paused · " else "Focusing · "
    val limit = t.limitSeconds
    return if (limit != null) word + formatClock((limit * 1000L - t.elapsed()).coerceAtLeast(0)) + " left" else word + formatClock(t.elapsed())
}

/** How far the running timer is through its length (an open session reads full). */
@Composable
private fun runProgress(): Float {
    val timer by TimerStateHolder.state.collectAsStateWithLifecycle()
    val tick by TimerStateHolder.tick.collectAsStateWithLifecycle()
    @Suppress("UNUSED_EXPRESSION") tick
    val t = timer ?: return 0f
    val lim = t.limitSeconds ?: return 1f
    return (t.elapsed() / (lim * 1000f)).coerceIn(0f, 1f)
}
