package com.chiraglabs.meru.ui.calendar

import androidx.core.graphics.ColorUtils
import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.calendar.Choice
import com.chiraglabs.meru.calendar.Chosen
import com.chiraglabs.meru.calendar.Coverage
import com.chiraglabs.meru.calendar.Sleep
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
fun CalEvent.timeWords(is24: Boolean, zone: ZoneId): String = rangeWords(begin, end, is24, zone)

/** "2–2:45 pm" between two moments. */
fun rangeWords(begin: Long, end: Long, is24: Boolean, zone: ZoneId): String {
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
internal fun dayWords(date: LocalDate, today: LocalDate): String = when (date) {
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

/**
 * What Meru shows from a calendar in the chooser. [choice] is null for one that's off: it shows
 * nothing, so it says only what's in the way, or that its [reminders] go with it.
 */
fun sourceWords(source: CalendarSource, choice: Choice?, reminders: Int = 0): String? {
    if (choice == null) return when {
        reminders > 0 -> if (reminders == 1) "Its reminder will stop" else "Its $reminders reminders will stop"
        !source.syncOn -> "Sync is off"
        source.followed -> "Follows a link"
        else -> null
    }
    if (!source.syncOn) return "Sync is off, so nothing new arrives"
    val shows = when {
        choice.busyOnly || source.sharedAsBusy -> "Only “Busy”"
        source.followed -> "Follows a link"
        !source.canEdit -> "Can’t be changed here, only seen"
        else -> "Titles shown"
    }
    return shows + when { !choice.takesUp -> " · leaves your time free"; source.followed -> " · takes up your time"; else -> "" }
}

/** Under a calendar that follows a link: how far its events go, and what nobody here can speed up. */
fun coverageWords(coverage: Coverage?, today: LocalDate): String {
    val google = "Google decides when to check the link for changes, and Meru can’t hurry it."
    return when (coverage) {
        null -> google
        Coverage.Nothing -> "Nothing coming up. That’s normal between seasons, but a new season may use a new link."
        // Meru looks a year ahead: events right up to there probably go on after it.
        is Coverage.Until -> if (coverage.last >= today.plusDays(350)) "Events here go on for a year or more. $google"
        else "Events here run until ${coverage.last.format(DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault()))}. $google"
    }
}

/** Under an account, when a calendar is missing. */
fun hereWords(count: Int, phoneSyncs: Boolean): String =
    (if (count == 1) "1 calendar here" else "$count calendars here") + if (phoneSyncs) "" else " · sync is off on this phone"

/** The chooser's button. */
fun showWords(count: Int, before: Int): String = when {
    count == 1 -> "Show 1 calendar"
    count > 1 -> "Show $count calendars"
    before > 0 -> "Stop showing calendars"
    else -> "Show calendars"
}

fun missingWords(names: List<String>): String = (if (names.size > 2) "${names.size} calendars" else names.joinToString(" and ")) + " couldn’t be read"

private fun someWords(names: List<String>) = when {
    names.size == 1 -> names.single()
    names.size > 3 -> "${names.size} calendars"
    else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
}

enum class NoticeAct { CONNECT, RETRY, STOP_ALL, STOP_THESE, SYNC, ANDROID, GOOGLE, CLOSE_OFFER, CLOSE_REFUSED, CLOSE_WAIT, SHOW_NEW, CLOSE_NEW, WITHOUT }

/** The one notice under the buttons: its words, its buttons, and what its cross does. */
data class NoticeWords(
    val title: String,
    val words: String,
    val primary: Pair<NoticeAct, String>? = null,
    val secondary: Pair<NoticeAct, String>? = null,
    val close: NoticeAct? = null,
    /** Its calendar's own colour, when it's about one. */
    val color: Int? = null,
)

/**
 * What's wrong with the calendars, the worst first, or the offer to show them. [freeTime]: this
 * view says when the person is free. [refused]: the ones the phone wouldn't turn sync on for. [news]: what
 * arrived since the person went to add one in Google.
 */
fun noticeOf(read: CalendarRead, chosen: Chosen, stretch: String, freeTime: Boolean, refused: List<String>, news: List<CalendarSource> = emptyList()): NoticeWords? {
    fun these(state: Sleep) = read.asleep.filter { it.state == state }
    val hidden = if (freeTime && read.blind) ", so free time is hidden." else "."
    val phone = these(Sleep.PHONE)
    val off = these(Sleep.OFF)
    val failed = off.filter { it.key in refused }
    val nothing = these(Sleep.NOTHING)
    val coming = these(Sleep.COMING)
    return when {
        read.access == Access.OFF -> NoticeWords(
            "Meru can’t read your calendars", "Access was turned off, so meetings aren’t shown.",
            NoticeAct.CONNECT to "Turn on", NoticeAct.STOP_ALL to "Stop showing",
        )
        read.missing.isNotEmpty() -> NoticeWords(
            missingWords(read.missing), "$stretch may be missing " + (if (read.blind) "meetings" else "events") + hidden,
            (if (read.gone) NoticeAct.CONNECT else NoticeAct.RETRY) to "Try again",
        )
        phone.isNotEmpty() -> NoticeWords("Sync is off on this phone", someWords(phone.map { it.name }) + " may be out of date" + hidden, NoticeAct.ANDROID to "Open Android settings")
        failed.isNotEmpty() -> NoticeWords(
            "Sync for ${someWords(failed.map { it.name })} didn’t turn on", "You can turn it on in Google Calendar’s own settings.",
            NoticeAct.GOOGLE to "Open Google Calendar", close = NoticeAct.CLOSE_REFUSED,
        )
        off.isNotEmpty() -> NoticeWords(
            if (off.size == 1) "${off.single().name} isn’t syncing" else "${off.size} calendars aren’t syncing",
            if (off.any { it.takesUp }) "$stretch may be missing meetings$hidden" else "New events and changes won’t arrive.",
            NoticeAct.SYNC to "Turn on sync", NoticeAct.STOP_THESE to "Stop showing",
        )
        news.isNotEmpty() -> NoticeWords(
            if (news.size == 1) "${news.single().name} is here" else "${news.size} new calendars are here",
            if (news.size == 1) "The calendar you added in Google." else "One of them may be the one you added in Google.",
            NoticeAct.SHOW_NEW to if (news.size == 1) "Show it" else "Show them", close = NoticeAct.CLOSE_NEW, color = news.singleOrNull()?.color,
        )
        nothing.isNotEmpty() -> NoticeWords(
            "Nothing from ${someWords(nothing.map { it.name })} yet", "Google may still be sending it, or it’s empty.",
            secondary = NoticeAct.GOOGLE to "Open Google Calendar", close = NoticeAct.CLOSE_WAIT,
        )
        coming.isNotEmpty() -> NoticeWords(
            "Getting ${someWords(coming.map { it.name })} from Google",
            if (freeTime && coming.any { it.takesUp }) "Free time is hidden until ${if (coming.size == 1) "it’s" else "they’re"} here."
            else (if (coming.size == 1) "Its" else "Their") + " events will show here once they arrive.",
        )
        chosen.calendars.isEmpty() && !chosen.offerClosed -> NoticeWords(
            "See Google Calendar here", "Your meetings beside your habits and tasks. Meru keeps no copy, and changes one only when you ask.",
            NoticeAct.CONNECT to "Choose calendars", close = NoticeAct.CLOSE_OFFER,
        )
        else -> null
    }
}

/** The same trouble on the planning page, where a plan can still be made without that calendar. */
fun blindNotice(read: CalendarRead, chosen: Chosen, refused: List<String>): NoticeWords? {
    if (read.complete || read.loading) return null
    val was = noticeOf(read, chosen, "", freeTime = true, refused = refused) ?: NoticeWords("Meru can’t read your calendars right now", "", NoticeAct.RETRY to "Try again")
    val title = if (read.missing.isEmpty() || read.access == Access.OFF) was.title else "Meru can’t read ${someWords(read.missing)} right now"
    return was.copy(title = title, words = "There may be events ${if (title.startsWith("Meru")) "it" else "Meru"} doesn’t know about, so it can’t say what’s free.", secondary = NoticeAct.WITHOUT to "Plan without it", close = null)
}

/** What else is on while [event] is. */
fun overlapping(event: CalEvent, blocks: List<DayBlock>): List<DayBlock> {
    val me = blocks.firstOrNull { it.event?.key == event.key } ?: return emptyList()
    return blocks.filter { it.key != me.key && it.from < me.to && it.to > me.from }
}

private fun DayBlock.kindWords() = when { event != null -> event.source.name; task != null || look in taskLooks -> "A task in Meru"; else -> "A habit in Meru" }

/** Each thing that's on at the same time: its name and start, and what it is. */
fun overlapWords(event: CalEvent, blocks: List<DayBlock>, is24: Boolean): List<Pair<String, String>> =
    overlapping(event, blocks).map { "${it.title}, ${com.chiraglabs.meru.data.clockWords(it.from, is24)}" to it.kindWords() }

/** "Overlaps Busy, 4–5 pm" and whose it is, before saving. Null when nothing that takes up time is in the way. */
fun overlapNote(others: List<DayBlock>, is24: Boolean): Pair<String, String>? {
    val inTheWay = others.filter { it.event?.free != true }
    val first = inTheWay.firstOrNull() ?: return null
    return "Overlaps ${first.title}, ${clockRange(first.from, first.to, is24)}" + (if (inTheWay.size > 1) ", and ${inTheWay.size - 1} more" else "") to first.kindWords()
}

private val taskLooks = setOf(BlockLook.TASK, BlockLook.TASK_DONE, BlockLook.OVERDUE)

fun contrast(color: Int, on: Int): Double = ColorUtils.calculateContrast(color or (0xFF shl 24), on or (0xFF shl 24))

/** A calendar's own colour, taken towards [ink] only as far as it needs to be seen on [on] (3 to 1). */
fun readable(color: Int, on: Int, ink: Int): Int =
    (0..10).map { if (it == 0) color else ColorUtils.blendARGB(color, ink, it / 10f) }.firstOrNull { contrast(it, on) >= 3.0 } ?: ink

/** The week with some layers hidden; the now line stays between the same moments. */
fun WeekColumn.without(hidden: Set<Layer>): WeekColumn = if (hidden.isEmpty()) this else copy(
    items = items.without(hidden),
    nowAt = nowAt?.let { chips.take(it).without(hidden).size },
)

fun CalendarWeekUi.without(hidden: Set<Layer>): CalendarWeekUi = copy(columns = columns.map { it.without(hidden) }, bars = if (Layer.EVENTS in hidden) emptyList() else bars)

fun CalendarMonthUi.without(hidden: Set<Layer>): CalendarMonthUi = copy(
    cells = cells.map { it.copy(items = it.items.without(hidden), arcs = if (Layer.HABITS in hidden) emptyList() else it.arcs) },
    bars = if (Layer.EVENTS in hidden) bars.map { emptyList() } else bars,
)

/** The all-day rows before "2 more" is tapped: a habit and an event, so neither kind goes unseen. */
fun folded(rows: List<AllDayRow>): List<AllDayRow> {
    if (rows.size <= 3) return rows
    val first = rows.first()
    return listOf(first, rows.firstOrNull { it.event != null && it != first } ?: rows[1])
}

/** "Free 11:30–1 · 1 h 30 m". */
fun Gap.words(is24: Boolean): String = "Free ${CalendarModel.shortClock(from, is24)}–${CalendarModel.shortClock(to, is24)} · ${lengthWords(to - from)}"

/** The longest part of it that none of [over] covers, for its label. Null when there's no room to read one. */
fun Gap.label(over: List<DayBlock>): Gap? {
    val clear = ArrayList<Gap>()
    var free = from
    for (b in over.filter { it.to > from && it.from < to }.sortedBy { it.from }) {
        if (b.from > free) clear += Gap(free, b.from)
        free = maxOf(free, b.to)
    }
    if (to > free) clear += Gap(free, to)
    return clear.maxByOrNull { it.to - it.from }?.takeIf { it.to - it.from >= LABEL_MINUTES }
}

private const val LABEL_MINUTES = 30

/** Where adding in it begins: the first quarter hour inside. */
val Gap.start get() = (from + 14) / 15 * 15

/** Month's day list, the time on the left. */
fun CalItem.timeWords(date: LocalDate, is24: Boolean, zone: ZoneId): String {
    fun clock(minute: Int) = com.chiraglabs.meru.data.clockWords(minute, is24)
    return when {
        event?.long == true -> "all day"
        event != null && event.firstDate(zone) < date -> "to " + clock(CalendarModel.minuteOf(event.end, event.end, zone))
        else -> minute?.let(::clock) ?: "any time"
    }
}

/** And under the name. */
fun CalItem.moreWords(date: LocalDate, zone: ZoneId): String = when {
    event != null -> listOfNotNull(event.source.name, if (event.long) event.untilWords(date, zone) else lengthWords(((event.end - event.begin) / 60_000L).toInt()).takeIf { event.end > event.begin }).joinToString(" · ")
    look == ItemLook.TASK_DONE -> "Task, done"
    look == ItemLook.OVERDUE -> "Task, overdue"
    else -> "Task"
}

/** "Planned" for a day to come, "5 of 8 kept" once it has begun to count. */
fun habitWords(habits: List<CalItem>): String =
    if (habits.none { it.look == ItemLook.KEPT || it.look == ItemLook.MISSED }) "Planned" else "${habits.count { it.look == ItemLook.KEPT }} of ${habits.size} kept"

/** "Runs into Dentist at 11". */
fun Clash.words(is24: Boolean): String = "Runs into $with at ${CalendarModel.shortClock(at, is24)}"
