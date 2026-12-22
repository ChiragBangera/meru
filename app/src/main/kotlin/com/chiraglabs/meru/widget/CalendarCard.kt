package com.chiraglabs.meru.widget

import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.calendar.CalItem
import com.chiraglabs.meru.ui.calendar.CalendarModel
import com.chiraglabs.meru.ui.calendar.ItemLook
import com.chiraglabs.meru.ui.calendar.long
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * What the Calendar widget shows (widgets canvas, board 2): this week on top,
 * today circled; under it what's left of today, hour by hour, then all of
 * tomorrow, Google's events between habits and tasks. Built from the Calendar tab's own items. Pure, so it's JVM-tested
 * (CalendarCardTest).
 */
data class CalendarCard(
    val week: List<CalDay>,
    val sections: List<CalSection>,
    val dark: Boolean = false,
    /** Why some or all meetings aren't here. Empty when nothing is missing. */
    val foot: String = "",
) {
    companion object {
        /**
         * [weekDays]: this week, Monday first. [todayItems] and [tomorrowItems]:
         * the Calendar tab's items for each, in time order. [minutes]: how long
         * a habit's block is, by key.
         */
        fun of(
            weekDays: List<LocalDate>,
            today: LocalDate,
            todayItems: List<CalItem>,
            tomorrowItems: List<CalItem>,
            now: Long,
            is24: Boolean,
            minutes: (CalItem) -> Int,
            dark: Boolean = false,
            foot: String = "",
            zone: ZoneId = ZoneId.systemDefault(),
        ): CalendarCard {
            val nowMinute = CalendarModel.minuteOf(now, now, zone)
            val week = weekDays.map { d ->
                CalDay(
                    date = d,
                    letter = d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                    number = d.dayOfMonth,
                    today = d == today,
                    say = "Show " + d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + d.dayOfMonth + " " +
                        d.month.getDisplayName(TextStyle.FULL, Locale.getDefault()),
                )
            }
            // Today: what's under way and what's still to come. Kept, missed and done ones are behind you.
            val left = todayItems.filter { it.look == ItemLook.NOW || it.look == ItemLook.PLANNED && (it.minute ?: 0) >= nowMinute || it.look == ItemLook.TASK || it.event?.let { e -> e.long || e.end > now } == true }
            val ahead = tomorrowItems.filter { it.look == ItemLook.PLANNED || it.look == ItemLook.TASK ||
                // One that began the evening before is already under today.
                it.event?.let { e -> e.long || e.firstDate(zone) > today } == true }
            val sections = listOf(
                CalSection("TODAY · " + label(today), entries(left, now, is24, zone, minutes), empty = "Nothing more today"),
                CalSection("TOMORROW · " + label(today.plusDays(1)), entries(ahead, now, is24, zone, minutes), empty = "Nothing planned yet"),
            )
            return CalendarCard(week, sections, dark, foot)
        }

        /** "TUE 17". */
        internal fun label(d: LocalDate): String =
            d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).uppercase() + " " + d.dayOfMonth

        private fun entries(items: List<CalItem>, at: Long, is24: Boolean, zone: ZoneId, minutes: (CalItem) -> Int): List<CalEntry> = items
            // A habit for any time of day has no hour to sit at; the Habits widget holds it.
            .filter { it.minute != null || it.task != null || it.event != null }
            .map { item ->
                val m = item.minute
                val e = item.event
                val timed = e != null && !e.long
                val len = if (timed) ((e.end - e.begin) / 60_000).toInt() else minutes(item)
                val now = item.look == ItemLook.NOW || timed && at in e.begin until e.end
                CalEntry(
                    key = item.key,
                    time = when {
                        now -> "now"
                        m == null -> "all day"
                        else -> clockWords(m, is24)
                    },
                    name = item.title,
                    sub = when {
                        item.task != null -> "task"
                        e != null -> listOfNotNull(
                            e.source.name,
                            when { !timed -> null; now -> "until " + clockWords(CalendarModel.minuteOf(e.end, e.end, zone), is24); len > 0 -> duration(len); else -> null },
                        ).joinToString(" · ")
                        now && m != null -> "until " + clockWords((m + len).coerceAtMost(24 * 60 - 1), is24)
                        else -> duration(len)
                    },
                    now = now,
                    habitId = item.habit?.id,
                    taskId = item.task?.id,
                    calendar = e?.source?.color,
                )
            }

        /** The next moment one of these events starts or ends. */
        internal fun nextChange(items: List<CalItem>, now: Long): Long? =
            items.mapNotNull { it.event?.takeIf { e -> !e.long } }.flatMap(::edges).filter { it > now }.minOrNull()

        private fun edges(e: CalEvent) = listOf(e.begin, e.end)

        /** Under the list when meetings are missing, so an empty stretch is never taken for free time. */
        internal fun foot(read: CalendarRead): String = when {
            read.access == Access.OFF -> "Meetings aren’t shown. Tap to turn on access."
            read.missing.isNotEmpty() -> "Some meetings aren’t shown. Tap to see why."
            read.blind -> "Some meetings may be missing. Tap to see why."
            else -> ""
        }

        /** "20 min", "1 hr", "1 hr 30 min". */
        internal fun duration(minutes: Int): String {
            val h = minutes / 60
            val m = minutes % 60
            return when {
                h == 0 -> "$m min"
                m == 0 -> "$h hr"
                else -> "$h hr $m min"
            }
        }
    }
}

/** One day of the week on top; tapping it opens Meru's Calendar on it. */
data class CalDay(val date: LocalDate, val letter: String, val number: Int, val today: Boolean, val say: String)

/** "TODAY · TUE 17" and what's on it; [empty] stands in when there's nothing. */
data class CalSection(val label: String, val entries: List<CalEntry>, val empty: String)

data class CalEntry(
    val key: String,
    /** "6:40 am", "now", "all day". */
    val time: String,
    val name: String,
    /** "30 min", "until 7 am", "task", "Work · 45 min". */
    val sub: String,
    /** Under way: "now" and its bar in saffron. */
    val now: Boolean,
    val habitId: Long? = null,
    val taskId: Long? = null,
    /** An event's calendar colour. */
    val calendar: Int? = null,
)
