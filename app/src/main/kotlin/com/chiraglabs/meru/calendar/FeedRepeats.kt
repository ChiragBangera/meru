package com.chiraglabs.meru.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** A calendar file's repeat rule. Null from [of] when it says something Meru doesn't know: guessing would show wrong days. */
internal class FeedRepeats private constructor(
    private val unit: ChronoUnit, private val every: Long, private val count: Int?, private val until: LocalDateTime?, private val untilDay: Boolean,
    private val days: List<Pair<Int, DayOfWeek>>, private val monthDays: List<Int>, private val months: List<Int>, private val picks: List<Int>, private val weekStart: DayOfWeek,
) {
    val endless get() = count == null && until == null

    /**
     * Each start from [first] on, in order, until [stop] says so. [until] is in UTC when it has a time, so [utc] turns a
     * start into that. [step] is asked before each stretch, so that a file can't keep Meru busy.
     */
    fun starts(first: LocalDateTime, utc: (LocalDateTime) -> LocalDateTime, step: () -> Boolean): Sequence<LocalDateTime> = sequence {
        fun over(at: LocalDateTime) = until != null && (if (untilDay) at.toLocalDate() > until.toLocalDate() else utc(at) > until)
        if (over(first)) return@sequence
        yield(first)
        var given = 1
        var turn = 0L
        while (count == null || given < count) {
            if (!step()) return@sequence
            val stretch = stretch(first.toLocalDate(), turn++ * every)
            if (stretch.start.year > LAST_YEAR || over(stretch.start.atTime(first.toLocalTime()))) return@sequence
            for (day in stretch.days) {
                val at = day.atTime(first.toLocalTime())
                if (at <= first) continue
                if (over(at)) return@sequence
                yield(at)
                if (++given == count) return@sequence
            }
        }
    }

    private class Stretch(val start: LocalDate, val days: List<LocalDate>)

    private fun stretch(first: LocalDate, ahead: Long): Stretch = when (unit) {
        ChronoUnit.DAYS -> first.plusDays(ahead).let { d -> Stretch(d, listOf(d).filter { inMonths(it) && (monthDays.isEmpty() || it in monthDays(YearMonth.from(it))) && (days.isEmpty() || days.any { (_, w) -> w == it.dayOfWeek }) }) }
        ChronoUnit.WEEKS -> {
            val start = first.with(TemporalAdjusters.previousOrSame(weekStart)).plusWeeks(ahead)
            val wanted = days.map { it.second }.ifEmpty { listOf(first.dayOfWeek) }
            Stretch(start, picked((0L..6L).map(start::plusDays).filter { it.dayOfWeek in wanted && inMonths(it) }))
        }
        ChronoUnit.MONTHS -> YearMonth.from(first).plusMonths(ahead).let { m -> Stretch(m.atDay(1), if (months.isEmpty() || m.monthValue in months) picked(inMonth(m, first)) else emptyList()) }
        else -> {
            val year = first.year + ahead.toInt()
            val found = when {
                // "The first Monday of the year": counted over the whole year.
                months.isEmpty() && monthDays.isEmpty() && days.isNotEmpty() -> weekdays(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31))
                months.isEmpty() && monthDays.isNotEmpty() -> (1..12).flatMap { inMonth(YearMonth.of(year, it), first) }
                else -> months.ifEmpty { listOf(first.monthValue) }.sorted().flatMap { inMonth(YearMonth.of(year, it), first) }
            }
            Stretch(LocalDate.of(year, 1, 1), picked(found))
        }
    }

    private fun inMonths(day: LocalDate) = months.isEmpty() || day.monthValue in months
    private fun monthDays(m: YearMonth) = monthDays.map { if (it > 0) it else m.lengthOfMonth() + 1 + it }.filter { it in 1..m.lengthOfMonth() }.map(m::atDay)

    private fun inMonth(m: YearMonth, first: LocalDate): List<LocalDate> {
        val byDay = if (days.isEmpty()) null else weekdays(m.atDay(1), m.atEndOfMonth())
        val byDate = if (monthDays.isEmpty()) null else monthDays(m)
        val found = when {
            byDay != null && byDate != null -> byDay.filter { it in byDate }
            byDay != null -> byDay
            byDate != null -> byDate
            // The 31st, or 29 February: a month without it is left out.
            else -> if (first.dayOfMonth <= m.lengthOfMonth()) listOf(m.atDay(first.dayOfMonth)) else emptyList()
        }
        return found.distinct().sorted()
    }

    private fun weekdays(from: LocalDate, to: LocalDate): List<LocalDate> = days.flatMap { (n, day) ->
        val all = generateSequence(from.with(TemporalAdjusters.nextOrSame(day))) { it.plusWeeks(1) }.takeWhile { it <= to }.toList()
        if (n == 0) all else listOfNotNull(all.getOrNull(if (n > 0) n - 1 else all.size + n))
    }.distinct().sorted()

    private fun picked(all: List<LocalDate>) = if (picks.isEmpty()) all else picks.mapNotNull { all.getOrNull(if (it > 0) it - 1 else all.size + it) }.distinct().sorted()

    companion object {
        const val LAST_YEAR = 2200
        private val DAYS = mapOf("MO" to DayOfWeek.MONDAY, "TU" to DayOfWeek.TUESDAY, "WE" to DayOfWeek.WEDNESDAY, "TH" to DayOfWeek.THURSDAY, "FR" to DayOfWeek.FRIDAY, "SA" to DayOfWeek.SATURDAY, "SU" to DayOfWeek.SUNDAY)
        private val KNOWN = setOf("FREQ", "INTERVAL", "COUNT", "UNTIL", "BYDAY", "BYMONTHDAY", "BYMONTH", "BYSETPOS", "WKST")

        fun of(rule: String): FeedRepeats? = runCatching {
            val parts = rule.trim().split(';').filter { '=' in it }.associate { it.substringBefore('=').trim().uppercase() to it.substringAfter('=').trim().uppercase() }
            if (parts.keys.any { it !in KNOWN && !it.startsWith("X-") }) return null
            fun numbers(key: String) = parts[key]?.split(',')?.map { it.trim().toInt() }.orEmpty()
            val unit = when (parts["FREQ"]) { "DAILY" -> ChronoUnit.DAYS; "WEEKLY" -> ChronoUnit.WEEKS; "MONTHLY" -> ChronoUnit.MONTHS; "YEARLY" -> ChronoUnit.YEARS; else -> return null }
            val days = parts["BYDAY"]?.split(',')?.map { d -> (d.trim().dropLast(2).ifEmpty { "0" }.toInt()) to (DAYS[d.trim().takeLast(2)] ?: return null) }.orEmpty()
            val until = parts["UNTIL"]
            val every = parts["INTERVAL"]?.toLong() ?: 1L
            val count = parts["COUNT"]?.toInt()
            if (every !in 1..10_000 || count != null && count < 1 || numbers("BYMONTH").any { it !in 1..12 }) return null
            FeedRepeats(
                unit, every, count,
                until?.let { if (it.length == 8) FeedStamp.day(it).atStartOfDay() else FeedStamp.moment(it.removeSuffix("Z")) }, until?.length == 8,
                days, numbers("BYMONTHDAY"), numbers("BYMONTH"), numbers("BYSETPOS"), DAYS[parts["WKST"]] ?: DayOfWeek.MONDAY,
            )
        }.getOrNull()
    }
}
