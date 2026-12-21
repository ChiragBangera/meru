package com.chiraglabs.meru.ui.calendar

import androidx.core.graphics.ColorUtils
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarSource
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

/** "Today", "Tomorrow" or "Thu 24 Dec". */
private fun dayWords(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.plusDays(1) -> "Tomorrow"
    else -> date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
}

/** "Today, 2–2:45 pm" for an event's details. */
fun CalEvent.whenWords(today: LocalDate, is24: Boolean, zone: ZoneId): String {
    val first = firstDate(zone)
    val last = lastDate(zone)
    return when {
        allDay && first == last -> dayWords(first, today) + ", all day"
        allDay -> dayWords(first, today) + " to " + dayWords(last, today).replaceFirstChar { if (last == today || last == today.plusDays(1)) it.lowercaseChar() else it }
        first == last -> dayWords(first, today) + ", " + timeWords(is24, zone)
        else -> {
            fun clock(at: Long) = com.chiraglabs.meru.data.clockWords(CalendarModel.minuteOf(at, at, zone), is24)
            val until = dayWords(last, today).let { if (last <= today.plusDays(1) && last >= today) it.lowercase(Locale.getDefault()) else it }
            dayWords(first, today) + ", " + clock(begin) + " to " + until + ", " + clock(end)
        }
    }
}

/** What Meru shows from a calendar in the chooser. Off, it shows nothing, so it says only what's in the way. */
fun sourceWords(source: CalendarSource, on: Boolean, busyOnly: Boolean): String? = when {
    !source.syncOn -> "Sync is off on this phone"
    !on -> null
    busyOnly || source.sharedAsBusy -> "Only “Busy”"
    !source.canEdit -> "Can’t be changed here, only seen"
    else -> "Titles shown"
}

/** The chooser's button. */
fun showWords(count: Int, before: Int): String = when {
    count == 1 -> "Show 1 calendar"
    count > 1 -> "Show $count calendars"
    before > 0 -> "Stop showing calendars"
    else -> "Show calendars"
}

fun missingWords(names: List<String>): String = (if (names.size > 2) "${names.size} calendars" else names.joinToString(" and ")) + " couldn’t be read"

/** What else is on while [event] is: its name and start, and what it is. */
fun overlapWords(event: CalEvent, blocks: List<DayBlock>, is24: Boolean): List<Pair<String, String>> {
    val me = blocks.firstOrNull { it.event?.key == event.key } ?: return emptyList()
    return blocks.filter { it.key != me.key && it.from < me.to && it.to > me.from }.map { b ->
        "${b.title}, ${com.chiraglabs.meru.data.clockWords(b.from, is24)}" to when { b.event != null -> b.event.source.name; b.task != null || b.look in taskLooks -> "A task in Meru"; else -> "A habit in Meru" }
    }
}

private val taskLooks = setOf(BlockLook.TASK, BlockLook.TASK_DONE, BlockLook.OVERDUE)

fun contrast(color: Int, on: Int): Double = ColorUtils.calculateContrast(color or (0xFF shl 24), on or (0xFF shl 24))

/** A calendar's own colour, taken towards [ink] only as far as it needs to be seen on [on] (3 to 1). */
fun readable(color: Int, on: Int, ink: Int): Int =
    (0..10).map { if (it == 0) color else ColorUtils.blendARGB(color, ink, it / 10f) }.firstOrNull { contrast(it, on) >= 3.0 } ?: ink
