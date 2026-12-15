package com.chiraglabs.meru.widget

import com.chiraglabs.meru.ui.tasks.TaskWords
import com.chiraglabs.meru.ui.calendar.CalItem
import com.chiraglabs.meru.ui.calendar.ItemLook
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * What the Calendar widget shows (widgets canvas, board 2): this week on top,
 * today circled; under it what's left of today, hour by hour, then all of
 * tomorrow. Built from the Calendar tab's own items. Pure, so it's JVM-tested
 * (CalendarCardTest).
 */
data class CalendarCard(
    val week: List<CalDay>,
    val sections: List<CalSection>,
    val dark: Boolean = false,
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
            nowMinute: Int,
            is24: Boolean,
            minutes: (CalItem) -> Int,
            dark: Boolean = false,
        ): CalendarCard {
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
            val left = todayItems.filter { it.look == ItemLook.NOW || it.look == ItemLook.PLANNED && (it.minute ?: 0) >= nowMinute || it.look == ItemLook.TASK }
            val ahead = tomorrowItems.filter { it.look == ItemLook.PLANNED || it.look == ItemLook.TASK }
            val sections = listOf(
                CalSection("TODAY · " + label(today), entries(left, is24, minutes), empty = "Nothing more today"),
                CalSection("TOMORROW · " + label(today.plusDays(1)), entries(ahead, is24, minutes), empty = "Nothing planned yet"),
            )
            return CalendarCard(week, sections, dark)
        }

        /** "TUE 17". */
        internal fun label(d: LocalDate): String =
            d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).uppercase() + " " + d.dayOfMonth

        private fun entries(items: List<CalItem>, is24: Boolean, minutes: (CalItem) -> Int): List<CalEntry> = items
            // A habit for any time of day has no hour to sit at; the Habits widget holds it.
            .filter { it.minute != null || it.task != null }
            .map { item ->
                val m = item.minute
                val len = minutes(item)
                val now = item.look == ItemLook.NOW
                CalEntry(
                    key = item.key,
                    time = when {
                        now -> "now"
                        m == null -> "all day"
                        else -> TaskWords.clockFull(m, is24)
                    },
                    name = item.title,
                    sub = when {
                        item.task != null -> "task"
                        now && m != null -> "until " + TaskWords.clockFull((m + len).coerceAtMost(24 * 60 - 1), is24)
                        else -> duration(len)
                    },
                    now = now,
                    habitId = item.habit?.id,
                    taskId = item.task?.id,
                )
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
    /** "30 min", "until 7:00 am", "task". */
    val sub: String,
    /** Under way: "now" and its bar in saffron. */
    val now: Boolean,
    val habitId: Long? = null,
    val taskId: Long? = null,
)
