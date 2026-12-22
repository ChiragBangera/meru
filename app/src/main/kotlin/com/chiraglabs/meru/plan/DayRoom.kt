package com.chiraglabs.meru.plan

import com.chiraglabs.meru.ui.calendar.Gap
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Why a stretch isn't free. [GONE] is the hour a clock change skips. */
enum class What { WORK, KEPT, EVENT, TASK, HABIT, TIMER, GONE }

/** Something already there, in minutes of the day. */
data class Taken(val key: String, val title: String, val from: Int, val to: Int, val what: What)

const val DAY = 24 * 60
const val QUARTER = 15

/** The next quarter hour from [minute] on, itself included. */
fun nextQuarter(minute: Int) = (minute + QUARTER - 1) / QUARTER * QUARTER

/** What [busy] leaves between [from] and [until], each minute taken away once, in stretches of [atLeast] or more. */
fun between(busy: List<Pair<Int, Int>>, from: Int, until: Int, atLeast: Int = QUARTER): List<Gap> {
    val out = ArrayList<Gap>()
    var free = from
    for ((start, end) in busy.sortedBy { it.first }) {
        if (minOf(start, until) - free >= atLeast) out += Gap(free, minOf(start, until))
        free = maxOf(free, end)
    }
    if (until - free >= atLeast) out += Gap(free, until)
    return out
}

/**
 * One day, as far as Meru may fill it: [from] and [until] are where it may put something, [free] what's
 * open in there. [whole] names an event that takes up all of it. [minutes] is real time, so a day the
 * clocks change is as long as it really is.
 */
data class DayRoom(val date: LocalDate, val from: Int, val until: Int, val taken: List<Taken>, val free: List<Gap>, val whole: String?, val minutes: Int) {
    val longest: Int get() = free.maxOfOrNull { it.to - it.from } ?: 0

    companion object {
        /**
         * [taken] are the events, tasks, habits and the running timer; work and what's kept free come from [planning].
         * [bed] ends the day until someone has said when theirs does. Nothing is ever placed after midnight.
         */
        fun of(date: LocalDate, now: LocalDateTime, wake: Int, bed: Int, planning: Planning, taken: List<Taken>, whole: String?, zone: ZoneId = ZoneId.systemDefault()): DayRoom {
            val hours = planning.hours
            val end = (hours?.until ?: bed).let { if (it <= wake) DAY else it }
            val own = ArrayList<Taken>()
            var from = wake
            var until = end
            if (hours != null) {
                val night = hours.end <= hours.start
                fun work(a: Int, b: Int) { if (b > a) own += Taken("work:$a", "Work", a, b, What.WORK) }
                /** Work ends at [at] on this day: the day opens up after it, and after what's kept free. */
                fun over(at: Int) {
                    if (hours.after > 0) own += Taken("after", "Kept free after work", at, minOf(at + hours.after, DAY), What.KEPT)
                    from = maxOf(wake, at + hours.after)
                }
                if (night && planning.works(date.minusDays(1))) { work(0, hours.end); over(hours.end) }
                if (planning.works(date)) {
                    if (night) { work(hours.start, DAY); until = minOf(end, hours.start) } else { work(hours.start, hours.end); over(hours.end) }
                }
                if (hours.before > 0) own += Taken("before", "Kept free before bed", maxOf(end - hours.before, 0), end, What.KEPT)
            }
            skipped(date, zone)?.let { (a, b) -> own += Taken("gone", "", a, b, What.GONE) }
            if (date == now.toLocalDate()) from = maxOf(from, nextQuarter(now.hour * 60 + now.minute))
            val all = (own + taken).sortedWith(compareBy({ it.from }, { it.to }, { it.key }))
            val free = if (whole != null) emptyList() else between(all.map { it.from to it.to }, from, until)
            return DayRoom(date, from, until, all, free, whole, free.sumOf { real(date, it, zone) })
        }

        private fun moment(date: LocalDate, minute: Int, zone: ZoneId) = date.atStartOfDay().plusMinutes(minute.toLong()).atZone(zone).toInstant()

        private fun real(date: LocalDate, gap: Gap, zone: ZoneId) = Duration.between(moment(date, gap.from, zone), moment(date, gap.to, zone)).toMinutes().toInt()

        /** The minutes of [date] that don't exist, when the clock goes forward. */
        private fun skipped(date: LocalDate, zone: ZoneId): Pair<Int, Int>? =
            zone.rules.nextTransition(moment(date.minusDays(1), DAY / 2, zone))?.takeIf { it.isGap && it.dateTimeBefore.toLocalDate() == date }
                ?.let { t -> t.dateTimeBefore.let { it.hour * 60 + it.minute }.let { a -> a to minOf(a + t.duration.toMinutes().toInt(), DAY) } }
    }
}
