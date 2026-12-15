package com.chiraglabs.meru.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * A task's repeat, read from its stored columns: [TaskEntity.recurrence] holds
 * an RRULE subset (FREQ, INTERVAL, BYDAY, BYMONTHDAY, BYMONTH, UNTIL, COUNT); a
 * set [TaskEntity.recurAfterDays] means "N days after I finish" instead.
 *
 * The next one appears when this one is done (your call, Oct 19): ticking a
 * repeating task files it in the Logbook and puts a fresh task on the list,
 * due on [nextDue]. COUNT counts the ones left, this one included, so each
 * fresh task carries one fewer.
 */
data class TaskRepeat(
    val freq: Freq,
    val interval: Int = 1,
    val days: List<DayOfWeek> = emptyList(),
    val monthDay: Int? = null,
    val month: Int? = null,
    /** "After I finish": days counted from the tick, not the calendar. */
    val afterDays: Int? = null,
    /** Ends › On a date: nothing is due after this day. */
    val until: LocalDate? = null,
    /** Ends › After N times: how many are left, this one included. */
    val count: Int? = null,
) {
    enum class Freq { DAILY, WEEKLY, MONTHLY, YEARLY, AFTER }

    fun toRule(): String? {
        if (freq == Freq.AFTER) return null
        return buildList {
            add("FREQ=" + freq.name)
            if (interval > 1) add("INTERVAL=$interval")
            if (days.isNotEmpty()) add("BYDAY=" + days.joinToString(",") { RRULE_DAYS.getValue(it) })
            monthDay?.let { add("BYMONTHDAY=$it") }
            month?.let { add("BYMONTH=$it") }
            until?.let { add("UNTIL=" + it.format(DateTimeFormatter.BASIC_ISO_DATE)) }
            count?.let { add("COUNT=$it") }
        }.joinToString(";")
    }

    /** Writes this repeat into a task's two columns. */
    fun applyTo(task: TaskEntity): TaskEntity =
        if (freq == Freq.AFTER) task.copy(recurrence = null, recurAfterDays = (afterDays ?: 1).coerceAtLeast(1))
        else task.copy(recurrence = toRule(), recurAfterDays = null)

    /** Whether [date] is one of this schedule's days, counted from [anchor] (the first one). */
    fun matches(date: LocalDate, anchor: LocalDate): Boolean {
        if (date.isBefore(anchor)) return false
        if (until != null && date.isAfter(until)) return false
        return when (freq) {
            Freq.AFTER -> date == anchor
            Freq.DAILY -> ChronoUnit.DAYS.between(anchor, date) % interval == 0L
            Freq.WEEKLY -> {
                val weekDays = days.ifEmpty { listOf(anchor.dayOfWeek) }
                val weeks = ChronoUnit.WEEKS.between(monday(anchor), monday(date))
                date.dayOfWeek in weekDays && weeks % interval == 0L
            }
            Freq.MONTHLY -> {
                val months = ChronoUnit.MONTHS.between(YearMonth.from(anchor), YearMonth.from(date))
                months % interval == 0L && date.dayOfMonth == clampDay(YearMonth.from(date), monthDay ?: anchor.dayOfMonth)
            }
            Freq.YEARLY -> {
                val years = date.year - anchor.year
                val m = month ?: anchor.monthValue
                years % interval == 0 && date.monthValue == m &&
                    date.dayOfMonth == clampDay(YearMonth.of(date.year, m), monthDay ?: anchor.dayOfMonth)
            }
        }
    }

    /**
     * The first [n] days of this schedule on or after [from], counted from
     * [anchor]: "Next three: Nov 6 · Dec 6 · Jan 6". Stops early at Ends.
     */
    fun upcoming(anchor: LocalDate, from: LocalDate, n: Int): List<LocalDate> {
        if (freq == Freq.AFTER) return emptyList()
        val out = mutableListOf<LocalDate>()
        var d = if (from.isBefore(anchor)) anchor else from
        // Yearly with a long interval is the slowest walk; ten years of days is plenty.
        val stop = d.plusYears(10L * interval)
        val left = count ?: Int.MAX_VALUE
        while (out.size < minOf(n, left) && !d.isAfter(stop)) {
            if (until != null && d.isAfter(until)) break
            if (matches(d, anchor)) out += d
            d = d.plusDays(1)
        }
        return out
    }

    /**
     * When the fresh task is due once the one due on [due] is ticked on
     * [doneOn]: the schedule's first day after [due] that isn't already past,
     * or [afterDays] from the tick. Null when the repeat has ended.
     */
    fun nextDue(due: LocalDate?, doneOn: LocalDate): LocalDate? {
        if (count != null && count <= 1) return null
        val next = if (freq == Freq.AFTER) {
            doneOn.plusDays((afterDays ?: 1).toLong().coerceAtLeast(1))
        } else {
            val anchor = due ?: doneOn
            upcomingAfter(anchor, maxOf(anchor.plusDays(1), doneOn))
        } ?: return null
        return if (until != null && next.isAfter(until)) null else next
    }

    /** The repeat the fresh task carries: one fewer left when counted. */
    fun forNext(): TaskRepeat = if (count != null) copy(count = count - 1) else this

    private fun upcomingAfter(anchor: LocalDate, from: LocalDate): LocalDate? =
        copy(count = null).upcoming(anchor, from, 1).firstOrNull()

    companion object {
        private val RRULE_DAYS = mapOf(
            DayOfWeek.MONDAY to "MO", DayOfWeek.TUESDAY to "TU", DayOfWeek.WEDNESDAY to "WE",
            DayOfWeek.THURSDAY to "TH", DayOfWeek.FRIDAY to "FR", DayOfWeek.SATURDAY to "SA", DayOfWeek.SUNDAY to "SU",
        )
        val WEEKDAYS = listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)

        fun of(task: TaskEntity): TaskRepeat? {
            task.recurAfterDays?.takeIf { it > 0 }?.let { return TaskRepeat(Freq.AFTER, afterDays = it) }
            return parse(task.recurrence)
        }

        fun parse(rule: String?): TaskRepeat? {
            if (rule.isNullOrBlank()) return null
            val parts = rule.removePrefix("RRULE:").split(';').mapNotNull { p ->
                val i = p.indexOf('=')
                if (i <= 0) null else p.substring(0, i).trim().uppercase() to p.substring(i + 1).trim().uppercase()
            }.toMap()
            val freq = when (parts["FREQ"]) {
                "DAILY" -> Freq.DAILY
                "WEEKLY" -> Freq.WEEKLY
                "MONTHLY" -> Freq.MONTHLY
                "YEARLY" -> Freq.YEARLY
                else -> return null
            }
            val byCode = RRULE_DAYS.entries.associate { (k, v) -> v to k }
            return TaskRepeat(
                freq = freq,
                interval = parts["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                days = parts["BYDAY"]?.split(',')?.mapNotNull { byCode[it.trim().takeLast(2)] }?.sortedBy { it.value }.orEmpty(),
                monthDay = parts["BYMONTHDAY"]?.toIntOrNull(),
                month = parts["BYMONTH"]?.toIntOrNull(),
                until = parts["UNTIL"]?.take(8)?.let { runCatching { LocalDate.parse(it, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() },
                count = parts["COUNT"]?.toIntOrNull()?.takeIf { it > 0 },
            )
        }

        /** The list's repeat words: "Monthly on the 6th", "Every Thursday", "3 days after I finish". */
        fun words(task: TaskEntity): String? = of(task)?.words()

        fun ordinal(n: Int): String {
            val suffix = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
            return "$n$suffix"
        }

        private fun monday(d: LocalDate) = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        private fun clampDay(ym: YearMonth, day: Int) = day.coerceIn(1, ym.lengthOfMonth())
        private fun dayName(d: DayOfWeek) = d.getDisplayName(TextStyle.FULL, Locale.US)
        private fun dayShort(d: DayOfWeek) = d.getDisplayName(TextStyle.SHORT, Locale.US)
        private fun monthShort(m: Int) = Month.of(m).getDisplayName(TextStyle.SHORT, Locale.US)
    }

    fun words(): String = when (freq) {
        Freq.AFTER -> {
            val n = afterDays ?: 1
            when {
                n == 1 -> "1 day after I finish"
                n % 7 == 0 && n > 7 -> "${n / 7} weeks after I finish"
                n == 7 -> "1 week after I finish"
                else -> "$n days after I finish"
            }
        }
        Freq.DAILY -> if (interval == 1) "Daily" else "Every $interval days"
        Freq.WEEKLY -> when {
            days == WEEKDAYS && interval == 1 -> "Weekdays"
            days.isEmpty() -> if (interval == 1) "Weekly" else "Every $interval weeks"
            interval == 1 && days.size == 1 -> "Every " + dayName(days.first())
            interval == 1 -> "Every " + days.joinToString(", ") { dayShort(it) }
            days.size == 1 -> "Every $interval weeks on " + dayName(days.first())
            else -> "Every $interval weeks on " + days.joinToString(", ") { dayShort(it) }
        }
        Freq.MONTHLY -> {
            val head = if (interval == 1) "Monthly" else "Every $interval months"
            monthDay?.let { "$head on the ${ordinal(it)}" } ?: head
        }
        Freq.YEARLY -> {
            val head = if (interval == 1) "Yearly" else "Every $interval years"
            if (month != null && monthDay != null) "$head on ${monthShort(month)} $monthDay" else head
        }
    }

    /** Edit task's Repeat row: "Weekly on Saturday" (the list says "Every Saturday"). */
    fun rowWords(): String =
        if (freq == Freq.WEEKLY && interval == 1 && days.size == 1) "Weekly on " + dayName(days.first()) else words()
}
