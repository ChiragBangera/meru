package com.chiraglabs.meru.ui.calendar

import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.data.clockRange
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** All day, or a day or more: a row and a bar, not a block at a time. */
val CalEvent.long get() = allDay || end - begin >= 24 * 60 * 60_000L

/** "15 min" · "3 h" · "1 h 30 m". */
fun lengthWords(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m min"
        m == 0 -> "$h h"
        else -> "$h h $m m"
    }
}

/** "2–2:45 pm", with its real start and end even on the second day of a night. */
fun CalEvent.timeWords(is24: Boolean, zone: ZoneId): String {
    val from = CalendarModel.minuteOf(begin, begin, zone)
    val to = CalendarModel.minuteOf(end, end, zone)
    return if (end <= begin) com.chiraglabs.meru.data.clockWords(from, is24) else clockRange(from, to, is24)
}

/** "to 3 Jan" while it goes on, null on its last day. */
fun CalEvent.untilWords(date: LocalDate, zone: ZoneId): String? =
    lastDate(zone).takeIf { it > date }?.let { "to " + it.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())) }

/** "Every Tuesday" from a calendar's repeat rule. The rarer rules say only that it repeats. */
fun repeatWords(rule: String?, first: LocalDate): String? {
    if (rule.isNullOrBlank()) return null
    val parts = rule.removePrefix("RRULE:").split(';').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].uppercase() to it[1].uppercase() } }.toMap()
    val every = parts["INTERVAL"]?.toIntOrNull() ?: 1
    val unit = when (parts["FREQ"]) { "DAILY" -> "day"; "WEEKLY" -> "week"; "MONTHLY" -> "month"; "YEARLY" -> "year"; else -> return "Repeats" }
    if (every > 1) return "Every $every ${unit}s"
    if (unit != "week") return "Every $unit"
    val days = parts["BYDAY"]?.split(',')?.mapNotNull { d -> DayOfWeek.entries.firstOrNull { it.name.startsWith(d.takeLast(2)) } }?.sorted().orEmpty().ifEmpty { listOf(first.dayOfWeek) }
    return when {
        days.size == 1 -> "Every " + days.single().getDisplayName(TextStyle.FULL, Locale.getDefault())
        days == DayOfWeek.entries.take(5) -> "Every weekday"
        days.size == 7 -> "Every day"
        else -> "Every " + days.joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
    }
}

/** What can be hidden in Calendar. */
enum class Layer(val label: String) { HABITS("Habits"), TASKS("Tasks"), EVENTS("Events") }

private fun layer(habit: Any?, event: Any?) = when { event != null -> Layer.EVENTS; habit != null -> Layer.HABITS; else -> Layer.TASKS }

/** The day with some layers hidden. Free time stays what it is: hiding a meeting doesn't free it. */
fun CalendarDayUi.without(hidden: Set<Layer>): CalendarDayUi = if (hidden.isEmpty()) this else copy(
    blocks = blocks.filter { layer(it.habit, it.event) !in hidden },
    allDay = allDay.filter { layer(it.habit, it.event) !in hidden },
    starts = if (Layer.HABITS in hidden) emptyList() else starts,
    live = live.takeIf { Layer.HABITS !in hidden },
)

fun List<CalItem>.without(hidden: Set<Layer>): List<CalItem> = if (hidden.isEmpty()) this else filter { layer(it.habit, it.event) !in hidden }

/** "NEXT · CLIENT CALL AT 2" for the small top bar, or the day's counts when nothing is left. */
fun nextWords(ui: CalendarDayUi, is24: Boolean): String {
    val now = ui.nowMinute ?: return ui.kicker
    val open = setOf(BlockLook.EVENT, BlockLook.TASK, BlockLook.PLANNED, BlockLook.EXTRA)
    val next = ui.blocks.firstOrNull { it.from >= now && it.look in open } ?: return ui.kicker
    return "NEXT · ${next.title.uppercase(Locale.getDefault())} AT ${CalendarModel.shortClock(next.from, is24).uppercase(Locale.getDefault())}"
}
