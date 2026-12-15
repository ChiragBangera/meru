package com.chiraglabs.meru.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitScore
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.components.RadioCard
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.habitAccent
import com.chiraglabs.meru.ui.theme.settled

/**
 * Let go at a new time (CalendarMove board): "Move Deep work to 10:30 am?",
 * when you actually started on the last five planned days, then Just today
 * or Change the plan.
 */
@Composable
fun MoveSheet(
    habit: HabitEntity,
    score: HabitScore?,
    book: PlanBook,
    day: Long,
    today: Long,
    from: Int,
    to: Int,
    is24: Boolean,
    onConfirm: (changePlan: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val drift = remember(habit, score, book, day, to) { CalendarModel.drift(habit, score, book, day, to) }
    var plan by remember { mutableStateOf(false) }
    val window = drift.window
    val planned = window?.startMinute ?: from
    val toWords = clockWords(to, is24)
    val days = daysPhrase(habit)
    val lenWords = if (habit.trackingMode == TrackingMode.MINUTES.ordinal) ", ${PlanScore.dayGoal(habit).toInt()} min" else ""
    val isToday = day == today
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant

    MeruSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp)) {
            Text(
                "Move ${habit.title} to $toWords?",
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold),
                modifier = Modifier.semantics { heading() },
            )
            Text(
                "Planned ${days.lowercase()} at ${clockWords(planned, is24)}$lenWords.",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
                color = ink2,
                modifier = Modifier.padding(top = 2.dp),
            )

            val shape = RoundedCornerShape(18.dp)
            Column(
                Modifier
                    .padding(top = 12.dp)
                    .fillMaxWidth()
                    .settled(shape)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row {
                    Text("WHEN YOU STARTED", style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp), color = ink2, modifier = Modifier.weight(1f))
                    Text(
                        if (drift.starts.isEmpty()) "NO DAYS YET" else "LAST ${drift.starts.size} " + if (habit.frequencyMode == FrequencyMode.WEEKDAYS.ordinal && days == "Weekdays") "WEEKDAYS" else "PLANNED DAYS",
                        style = MeruMono.kicker.copy(fontSize = 10.5.sp, letterSpacing = 0.sp),
                        color = ink2,
                    )
                }
                DriftAxis(drift, to, habit, is24)
                val hasLate = drift.starts.count { s -> window != null && s > window.endMinute }
                val text = buildAnnotatedString {
                    when {
                        drift.movedYesterday != null -> {
                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)) {
                                append("Moved yesterday too, to ${clockWords(drift.movedYesterday, is24)}.")
                            }
                            append(" If your days really start later now, change the plan once instead of moving it every day.")
                        }
                        hasLate >= 3 -> {
                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)) {
                                append("Started late on $hasLate of the last ${drift.starts.size}.")
                            }
                            append(" If that's how your days go now, change the plan once instead of moving it every day.")
                        }
                        drift.starts.isEmpty() -> append("No starts to compare yet. Moving it just for today keeps the plan as it is.")
                        else -> append("Most starts land inside the window, so a move just for today is usually enough.")
                    }
                }
                Text(text, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp), color = ink2, modifier = Modifier.padding(top = 8.dp))
            }

            val windowEnd = to + habit.windowMinutes
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RadioCard(
                    selected = !plan,
                    onClick = { plan = false },
                    title = if (isToday) "Just today" else "Just that day",
                    subtitle = (if (isToday) "Back at ${clockWords(planned, is24)} tomorrow. Today counts as on plan if you start by ${clockWords(windowEnd, is24)}."
                    else "Back at ${clockWords(planned, is24)} after. That day counts as on plan if you start by ${clockWords(windowEnd, is24)}."),
                )
                RadioCard(
                    selected = plan,
                    onClick = { plan = true },
                    title = "Change the plan",
                    subtitle = "$days at $toWords from now on. The reminder and the on-plan window move with it.",
                )
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .height(54.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .padding(horizontal = 18.dp),
                    contentAlignment = androidx.compose.ui.Alignment.Center,
                ) {
                    Text("Cancel", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold))
                }
                Primary(if (plan) "Change the plan" else if (isToday) "Move today only" else "Move that day only", enabled = true, modifier = Modifier.weight(1f)) {
                    onConfirm(plan)
                }
            }
        }
    }
}

/** "Weekdays" · "Every day" · "Mon, Wed, Fri". */
fun daysPhrase(h: HabitEntity): String {
    val days = h.weekdays.split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()
    return when (h.frequencyMode) {
        FrequencyMode.WEEKDAYS.ordinal -> when (days) {
            setOf(1, 2, 3, 4, 5) -> "Weekdays"
            setOf(6, 7) -> "Weekends"
            else -> days.sorted().joinToString(", ") { java.time.DayOfWeek.of(it).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()) }
        }
        FrequencyMode.WEEKLY.ordinal -> "${h.timesPerWeek} times a week"
        FrequencyMode.INTERVAL.ordinal -> if (h.intervalDays <= 1) "Every day" else "Every ${h.intervalDays} days"
        else -> "Every day"
    }
}

/** The axis: the window as a soft band, past starts in the habit's colour, the new start hollow. */
@Composable
private fun DriftAxis(d: Drift, proposed: Int, habit: HabitEntity, is24: Boolean) {
    val hue = habitAccent(habit).main
    val track = CalColors.planned
    val settled = com.chiraglabs.meru.ui.theme.settledColor
    val ink = MaterialTheme.colorScheme.onSurface
    val card = MaterialTheme.colorScheme.surface
    val span = (d.axisTo - d.axisFrom).coerceAtLeast(1)
    fun f(m: Int) = ((m - d.axisFrom).toFloat() / span).coerceIn(0f, 1f)
    val label = "Window " + (d.window?.let { clockWords(it.startMinute, is24) + " to " + clockWords(it.endMinute, is24) } ?: "any time") +
        // With no starts yet TalkBack read "Starts: ." (an empty list).
        (if (d.starts.isEmpty()) ". No starts yet" else ". Starts: " + d.starts.joinToString(", ") { clockWords(it, is24) }) +
        ". New start " + clockWords(proposed, is24) + "."
    BoxWithConstraints(Modifier.padding(top = 8.dp).fillMaxWidth().height(26.dp).semantics { contentDescription = label }) {
        val w = maxWidth
        Box(Modifier.offset(y = 11.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(track))
        d.window?.let { win ->
            Box(
                Modifier
                    .offset(x = w * f(win.startMinute), y = 4.dp)
                    .width(w * (f(win.endMinute) - f(win.startMinute)))
                    .height(18.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(hue.copy(alpha = 0.18f)),
            )
        }
        d.starts.forEachIndexed { i, s ->
            val late = i == d.starts.lastIndex && d.lastLate != null
            Box(
                Modifier
                    .offset(x = w * f(s) - 5.dp, y = 8.dp)
                    .size(10.dp)
                    .drawBehind {
                        drawCircle(settled, size.minDimension / 2f + 2.dp.toPx())
                        if (late) drawCircle(hue, size.minDimension / 2f + 3.5.dp.toPx(), style = Stroke(1.5.dp.toPx()))
                    }
                    .clip(CircleShape)
                    .background(hue),
            )
        }
        Box(
            Modifier
                .offset(x = w * f(proposed) - 5.dp, y = 8.dp)
                .size(10.dp)
                .clip(CircleShape)
                .background(card)
                .drawBehind { drawCircle(ink, size.minDimension / 2f - 1.dp.toPx(), style = Stroke(2.dp.toPx())) },
        )
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
        val w = maxWidth
        val style = MeruMono.kicker.copy(fontSize = 10.sp, letterSpacing = 0.sp)
        val ink3 = Roles.ink3
        Text(clockWords(d.axisFrom, is24), style = style, color = ink3)
        d.window?.let { win ->
            // A window label too close to an end label (or to the other) stays out.
            val a = f(win.startMinute)
            val b = f(win.endMinute)
            if (a > 0.14f && a < 0.86f) {
                Text(CalendarModel.shortClock(win.startMinute, is24), style = style, color = ink3, modifier = Modifier.offset(x = w * a - 14.dp))
            }
            if (b > 0.14f && b < 0.86f && (b - a > 0.12f || a <= 0.14f)) {
                Text(CalendarModel.shortClock(win.endMinute, is24), style = style, color = ink3, modifier = Modifier.offset(x = w * b - 14.dp))
            }
        }
        Text(clockWords(d.axisTo, is24), style = style, color = ink3, modifier = Modifier.align(androidx.compose.ui.Alignment.TopEnd))
    }
}
