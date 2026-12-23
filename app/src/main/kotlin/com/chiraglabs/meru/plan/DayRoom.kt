package com.chiraglabs.meru.plan

import com.chiraglabs.meru.ui.calendar.Gap
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Why a stretch isn't free. [GONE] is the hour a clock change skips. */
enum class What { WORK, KEPT, EVENT, TASK, HABIT, TIMER, GONE }

/** Something already there, in minutes of the day. [set]: put there by a plan for this day, so it counts as planned. */
data class Taken(val key: String, val title: String, val from: Int, val to: Int, val what: What, val set: Boolean = false)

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
 * One day, as far as Meru may fill it: [from] and [until] are where it may put something. [whole] names an
 * event that takes up all of it, and [wholeKey] is that event's. [now] is the minute it is on that day: before 0 for a later day, [DAY] once it's over.
 * [opens]: from when the person has time at all, also before work, where Meru places nothing.
 * [part]: the only stretch Meru picks times in, when they asked for that. The person can still use all of the day.
 */
data class DayRoom(val date: LocalDate, val now: Int, val from: Int, val until: Int, val taken: List<Taken>, val whole: String?, val zone: ZoneId, val wholeKey: String? = null, val opens: Int = from, val part: Pair<Int, Int>? = null) {
    /** The event for the whole day, as something in the way of everything on it. */
    val away: Taken? get() = whole?.let { Taken(wholeKey ?: "whole", it, 0, DAY, What.EVENT) }

    /** Where something can still start. */
    val earliest: Int get() = nextQuarter(maxOf(now, 0))
    val today: Boolean get() = now in 0 until DAY

    /** What's open. A thing already set counts as planned, so its time is in here. */
    val free: List<Gap> = gaps { !it.set }
    val minutes: Int = real(free)
    /** When the person is free, for when they ask that. */
    val open: List<Gap> get() = if (whole != null) emptyList() else between(taken.map { it.from to it.to }, opens, until)
    /** What's still open, with what a plan already put there taken out. */
    val left: Int get() = real(gaps { true })
    val longest: Int get() = free.maxOfOrNull { it.to - it.from } ?: 0

    /** What's open when only [counts] of what's there is in the way, and [more] as well. */
    fun gaps(more: List<Pair<Int, Int>> = emptyList(), counts: (Taken) -> Boolean): List<Gap> =
        if (whole != null) emptyList() else between(taken.filter(counts).map { it.from to it.to } + more, from, until)

    /** What of [gaps] lies in [part]. */
    fun inPart(gaps: List<Gap>): List<Gap> = if (part == null) gaps else gaps.map { Gap(maxOf(it.from, part.first), minOf(it.to, part.second)) }.filter { it.to - it.from >= QUARTER }

    /** The minutes from [a] to [b] that lie in [part]. */
    fun inPart(a: Int, b: Int): Int = if (part == null) b - a else maxOf(0, minOf(b, part.second) - maxOf(a, part.first))

    /** In real time, so a day the clocks change is as long as it really is. */
    fun real(gaps: List<Gap>): Int = gaps.sumOf { Duration.between(moment(date, it.from, zone), moment(date, it.to, zone)).toMinutes().toInt() }

    companion object {
        /**
         * [taken] are the events, tasks, habits and the running timer; work and what's kept free come from [planning].
         * [bed] ends the day until someone has said when theirs does. Nothing is ever placed after midnight.
         */
        fun of(date: LocalDate, now: LocalDateTime, wake: Int, bed: Int, planning: Planning, taken: List<Taken>, whole: String?, zone: ZoneId = ZoneId.systemDefault(), wholeKey: String? = null): DayRoom {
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
            val minute = date.compareTo(now.toLocalDate()).let { if (it == 0) now.hour * 60 + now.minute else if (it > 0) -1 else DAY }
            val all = (own + taken).sortedWith(compareBy({ it.from }, { it.to }, { it.key }))
            val next = nextQuarter(maxOf(minute, 0))
            return DayRoom(date, minute, maxOf(from, next), until, all, whole, zone, wholeKey, opens = maxOf(wake, next))
        }

        private fun moment(date: LocalDate, minute: Int, zone: ZoneId) = date.atStartOfDay().plusMinutes(minute.toLong()).atZone(zone).toInstant()

        /** The minutes of [date] that don't exist, when the clock goes forward. */
        private fun skipped(date: LocalDate, zone: ZoneId): Pair<Int, Int>? =
            zone.rules.nextTransition(moment(date.minusDays(1), DAY / 2, zone))?.takeIf { it.isGap && it.dateTimeBefore.toLocalDate() == date }
                ?.let { t -> t.dateTimeBefore.let { it.hour * 60 + it.minute }.let { a -> a to minOf(a + t.duration.toMinutes().toInt(), DAY) } }
    }
}
