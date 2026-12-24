package com.chiraglabs.meru.plan

import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitScore
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.plannedFor
import com.chiraglabs.meru.data.timeOn
import com.chiraglabs.meru.ui.calendar.CalendarModel
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.ceil

/** The timer that's on, paused or not. [left] is null when it has no end. */
data class Running(val habitId: Long, val title: String, val left: Int?)

/** A stretch they said they're busy, or want to keep free. */
data class Busy(val day: LocalDate, val from: Int, val to: Int) {
    val key get() = "busy:$from:$to"
}

/** One day as it stands. [sure] is false when something that takes up time may be missing: then there is no free time to speak of. */
data class Facts(val day: DayRoom, val things: List<Thing>, val sure: Boolean) {
    /** Meru picks times only in [part] of the day, when there is one. */
    fun within(part: Pair<Int, Int>?): Facts = copy(day = day.copy(part = part))

    /** Only [keys] are to be planned: those count also when Meru wouldn't have picked them. */
    fun want(keys: Set<String>?): Facts = if (keys == null) this else copy(things = things.map { t ->
        if (t.key !in keys || t.rank != Rank.LATER) t else if (t.key.startsWith("t:")) t.copy(rank = Rank.DUE, due = null) else t.copy(rank = Rank.HABIT)
    })

    /** How many things Meru would plan have no time that day. */
    val waiting: Int get() = things.count { it.rank in Rank.DUE..Rank.HIGH }

    /** Something set for this day, and the meeting that landed on it. */
    val clash: Pair<Thing, Taken>?
        get() = things.firstNotNullOfOrNull { t -> t.takeIf { it.rank == Rank.SET }?.let { (listOfNotNull(day.away) + day.taken).firstOrNull { e -> e.what == What.EVENT && e.meets(t) } }?.let { t to it } }
}

private fun Taken.meets(t: Thing) = t.at != null && from < t.at + (t.minutes ?: 0) && to > t.at

/** What's on a day and what could go in it. Reads only what it's given. */
object PlanThings {

    fun of(
        date: LocalDate,
        now: LocalDateTime,
        habits: List<HabitEntity>,
        scores: Map<Long, HabitScore>,
        book: PlanBook,
        moments: List<MomentEntity>,
        tasks: List<TaskEntity>,
        read: CalendarRead,
        planning: Planning,
        running: Running? = null,
        zone: ZoneId = ZoneId.systemDefault(),
        busy: List<Busy> = emptyList(),
    ): Facts {
        val today = now.toLocalDate()
        val minute = if (date == today) now.hour * 60 + now.minute else -1
        val taken = ArrayList<Taken>()
        val things = ArrayList<Thing>()
        val kept = planning.kept[date].orEmpty()

        var whole: CalEvent? = null
        for (e in read.events) {
            if (e.free || !e.on(date, zone)) continue
            if (e.allDay) { whole = whole ?: e; continue }
            val from = if (e.firstDate(zone) < date) 0 else clock(e.begin, zone)
            val to = if (e.lastDate(zone) > date || e.end >= millis(date.plusDays(1), zone)) DAY else clock(e.end, zone)
            if (to > from) taken += Taken(e.key, e.title, from, to, What.EVENT)
        }
        busy.filter { it.day == date && it.to > it.from }.forEach { taken += Taken(it.key, "Busy", it.from, minOf(it.to, DAY), What.EVENT) }
        if (running != null && date == today) {
            taken += Taken("h:${running.habitId}", running.title, minute, minOf(minute + maxOf(running.left ?: QUARTER, 1), DAY), What.TIMER)
        }

        /** Where it already is. Set by a plan and hit by a meeting, it needs another time. */
        fun there(t: Thing, from: Int, minutes: Int, set: Boolean) {
            val spot = Taken(t.key, t.title, from, minOf(from + minutes, DAY), t.what, set)
            val hit = set && t.key !in kept && (whole != null || taken.any { it.what == What.EVENT && it.from < spot.to && it.to > from })
            things += t.copy(rank = if (hit) Rank.SET else Rank.THERE, at = from, minutes = minutes)
            taken += spot
        }

        for (t in tasks) {
            if (t.done) continue
            val planned = t.plannedFor(today)
            if (planned != null && planned != date) continue
            val time = t.timeOn(date, today, zone)
            val length = time?.minutes ?: CalendarModel.DEFAULT_TASK_MINUTES
            val due = t.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            val thing = Thing("t:${t.id}", t.title, What.TASK, t.durationMinutes ?: t.plannedMinutes.takeIf { time?.planned == true }, Rank.LATER, due, high = t.priority >= 2)
            val at = time?.minute
            if (at != null && at + length > minute) {
                there(thing, at, length, set = time.planned)
                continue
            }
            // It's still to come today: nothing for a later day.
            if (due == today && date > today && !t.allDay && clock(t.dueAt!!, zone) + length > now.hour * 60 + now.minute) continue
            things += thing.copy(
                rank = when {
                    t.neverEnds -> Rank.LATER
                    time?.planned == true || due != null && due <= date.plusDays(1) -> Rank.DUE
                    due != null && due <= date.plusDays(7) -> Rank.SOON
                    due == null && t.priority >= 2 -> Rank.HIGH
                    else -> Rank.LATER
                },
            )
        }

        val day = millis(date, zone)
        for (h in habits) {
            if (h.deleted || h.isAccumulating || running?.habitId == h.id && date == today) continue
            if (h.pausedAt != null && (h.resumeAt == null || day < h.resumeAt) || book.isRestDay(h.id, day)) continue
            val period = h.frequencyMode == FrequencyMode.WEEKLY.ordinal || h.frequencyMode == FrequencyMode.MONTHLY.ordinal
            if (!period && !PlanScore.isPlannedOn(h, day, book)) continue
            // One added beside its own time stays where it is, and only its owner moves it.
            book.extrasOn(day).firstOrNull { it.habitId == h.id }?.let { x ->
                val to = x.minute + CalendarModel.blockMinutes(h, x)
                if (to > minute) taken += Taken("x:${h.id}", h.title, x.minute, minOf(to, DAY), What.HABIT, set = true)
            }
            val days = scores[h.id]?.days.orEmpty()
            val score = if (date == today) days.lastOrNull { it.day == day && it.state != DayState.MISSED } else null
            val put = book.overrideFor(h.id, day)
            val length = CalendarModel.blockMinutes(h, put)
            /** It has a time of its own that day, still to come: that stays, whatever is left to do. */
            fun stands(t: Thing) { if (put != null && put.minute + length > minute) there(t, put.minute, length, set = true) }
            if (score?.state == DayState.KEPT) continue
            if (score?.state == DayState.PART) { stands(Thing("h:${h.id}", h.title, What.HABIT, length, Rank.HABIT)); continue }
            val timed = h.trackingMode == TrackingMode.MINUTES.ordinal
            val did = score?.amount ?: 0.0
            var need = if (timed) PlanScore.dayGoal(h) - did else CalendarModel.DEFAULT_TASK_MINUTES.toDouble()
            var goalLeft: Goal? = null
            var amount = if (timed) Amount(did.toInt(), PlanScore.dayGoal(h).toInt(), Per.DAY) else null
            if (period) {
                val weekly = h.frequencyMode == FrequencyMode.WEEKLY.ordinal
                val first = if (weekly) date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) else date.withDayOfMonth(1)
                val last = if (weekly) first.plusDays(6) else first.plusMonths(1).minusDays(1)
                val within = millis(first, zone) until millis(last.plusDays(1), zone)
                // Set for the other days of the same week, and not done yet.
                val set = generateSequence(maxOf(first, today)) { it.plusDays(1) }.takeWhile { it <= last }.filter { it != date }.associateWith { d -> setFor(h, d, today, now, days, book, zone) }
                val ahead = set.filterKeys { it < date }.values.flatten()
                val later = set.filterKeys { it > date }.values.flatten()
                val times = maxOf(if (weekly) h.timesPerWeek else h.timesPerMonth, 1)
                if (timed) {
                    val goal = PlanScore.dayGoal(h) * times
                    val so = days.filter { it.day in within }.sumOf { it.amount } + ahead.sum()
                    if (so + later.sum() >= goal) { stands(Thing("h:${h.id}", h.title, What.HABIT, length, Rank.HABIT)); continue }
                    val rest = goal - so - later.sum()
                    goalLeft = Goal(last, if (weekly) Per.WEEK else Per.MONTH, sessions(rest, PlanScore.dayGoal(h)))
                    need = minOf(need, rest)
                    amount = Amount(so.toInt(), goal.toInt(), if (weekly) Per.WEEK else Per.MONTH, byThen = ahead.isNotEmpty())
                } else {
                    val rest = times - days.count { it.day in within && (it.state == DayState.KEPT || it.state == DayState.PART) } - ahead.size - later.size
                    if (rest <= 0) { stands(Thing("h:${h.id}", h.title, What.HABIT, length, Rank.LATER)); continue }
                    goalLeft = Goal(last, if (weekly) Per.WEEK else Per.MONTH, List(rest) { need.toInt() })
                }
            }
            val minutes = if (timed) maxOf(5, ceil(need / 5).toInt() * 5) else need.toInt()
            val thing = Thing("h:${h.id}", h.title, What.HABIT, minutes, if (timed) Rank.HABIT else Rank.LATER, usual = usual(days, today, zone), amount = amount)
            val at = put?.minute ?: if (period) null else book.windowFor(h, day)?.startMinute
            if (at != null && at + length > minute) there(thing, at, length, set = put != null) else things += thing.copy(goal = goalLeft)
        }

        val wake = CalendarModel.wake(moments)
        val bed = CalendarModel.bed(moments)
        return Facts(DayRoom.of(date, now, wake, bed, planning, taken, whole?.title, zone, whole?.key), things.sortedWith(ORDER), read.complete)
    }

    /** [left] minutes as sessions of a day's goal each, in steps of five. */
    private fun sessions(left: Double, day: Double): List<Int> =
        generateSequence(left) { it - day }.takeWhile { it > 0 }.map { maxOf(5, ceil(minOf(it, day) / 5).toInt() * 5) }.toList()

    /** What is set for [h] on [d] and still to do: its own time and a second one, in minutes. */
    private fun setFor(h: HabitEntity, d: LocalDate, today: LocalDate, now: LocalDateTime, days: List<com.chiraglabs.meru.data.DayScore>, book: PlanBook, zone: ZoneId): List<Double> {
        val at = millis(d, zone)
        val own = book.overrideFor(h.id, at)?.let { p -> CalendarModel.blockMinutes(h, p) - days.filter { it.day == at }.sumOf { it.amount } }?.takeIf { it > 0 }
        val second = book.extrasOn(at).firstOrNull { it.habitId == h.id }?.let { x -> CalendarModel.blockMinutes(h, x).takeIf { d != today || x.minute + it > now.hour * 60 + now.minute }?.toDouble() }
        return listOfNotNull(own, second)
    }

    /** The middle of its starts in the last four weeks, once there are three. */
    private fun usual(days: List<com.chiraglabs.meru.data.DayScore>, today: LocalDate, zone: ZoneId): Int? {
        val from = millis(today.minusDays(28), zone)
        val starts = days.filter { it.day >= from }.mapNotNull { d -> d.startedAt?.let { clock(it, zone) } }.sorted()
        return if (starts.size < 3) null else (starts[(starts.size - 1) / 2] + starts[starts.size / 2]) / 2
    }

    internal val ORDER = compareBy<Thing>({ it.rank }, { it.due ?: LocalDate.MAX }, { !it.high }, { it.key.substringBefore(':') }, { it.key.substringAfter(':').toLong() })

    private fun millis(date: LocalDate, zone: ZoneId) = date.atStartOfDay(zone).toInstant().toEpochMilli()
    private fun clock(at: Long, zone: ZoneId) = Instant.ofEpochMilli(at).atZone(zone).let { it.hour * 60 + it.minute }
}
