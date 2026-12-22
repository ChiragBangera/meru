package com.chiraglabs.meru.plan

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

/** One day as it stands. [sure] is false when something that takes up time may be missing: then there is no free time to speak of. */
data class Facts(val day: DayRoom, val things: List<Thing>, val sure: Boolean) {
    /** How many things Meru would plan have no time that day. */
    val waiting: Int get() = things.count { it.rank in Rank.DUE..Rank.HIGH }

    /** Something set for this day, and the meeting that landed on it. */
    val clash: Pair<Thing, Taken>?
        get() = things.firstNotNullOfOrNull { t -> t.takeIf { it.rank == Rank.SET }?.let { day.taken.firstOrNull { e -> e.what == What.EVENT && e.meets(t) } }?.let { t to it } }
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
    ): Facts {
        val today = now.toLocalDate()
        val minute = if (date == today) now.hour * 60 + now.minute else -1
        val taken = ArrayList<Taken>()
        val things = ArrayList<Thing>()
        val kept = planning.kept[date].orEmpty()

        var whole: String? = null
        for (e in read.events) {
            if (e.free || !e.on(date, zone)) continue
            if (e.allDay) { whole = whole ?: e.title; continue }
            val from = if (e.firstDate(zone) < date) 0 else clock(e.begin, zone)
            val to = if (e.lastDate(zone) > date || e.end >= millis(date.plusDays(1), zone)) DAY else clock(e.end, zone)
            if (to > from) taken += Taken(e.key, e.title, from, to, What.EVENT)
        }
        if (running != null && date == today) {
            taken += Taken("h:${running.habitId}", running.title, minute, minOf(minute + maxOf(running.left ?: QUARTER, 1), DAY), What.TIMER)
        }

        /** Where it already is. Set by a plan and hit by a meeting, it needs another time. */
        fun there(t: Thing, from: Int, minutes: Int, set: Boolean) {
            val spot = Taken(t.key, t.title, from, minOf(from + minutes, DAY), t.what, set)
            val hit = set && t.key !in kept && taken.any { it.what == What.EVENT && it.from < spot.to && it.to > from }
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
                if (time.planned) there(thing, at, length, set = true) else taken += Taken(thing.key, t.title, at, minOf(at + length, DAY), What.TASK)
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
            val days = scores[h.id]?.days.orEmpty()
            val score = if (date == today) days.lastOrNull { it.day == day && it.state != DayState.MISSED } else null
            if (score?.state == DayState.KEPT || score?.state == DayState.PART) continue
            val timed = h.trackingMode == TrackingMode.MINUTES.ordinal
            val did = score?.amount ?: 0.0
            var need = if (timed) PlanScore.dayGoal(h) - did else CalendarModel.DEFAULT_TASK_MINUTES.toDouble()
            var amount = if (timed) Amount(did.toInt(), PlanScore.dayGoal(h).toInt(), Per.DAY) else null
            if (period) {
                val weekly = h.frequencyMode == FrequencyMode.WEEKLY.ordinal
                val first = if (weekly) date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) else date.withDayOfMonth(1)
                val last = if (weekly) first.plusDays(6) else first.plusMonths(1).minusDays(1)
                val within = millis(first, zone) until millis(last.plusDays(1), zone)
                // Planned earlier in the same week, and not done yet.
                val ahead = generateSequence(maxOf(first, today)) { it.plusDays(1) }.takeWhile { it < date }.mapNotNull { d ->
                    book.overrideFor(h.id, millis(d, zone))?.let { p -> CalendarModel.blockMinutes(h, p) - days.filter { it.day == p.day }.sumOf { it.amount } }?.takeIf { it > 0 }
                }.toList()
                val times = maxOf(if (weekly) h.timesPerWeek else h.timesPerMonth, 1)
                if (timed) {
                    val goal = PlanScore.dayGoal(h) * times
                    val so = days.filter { it.day in within }.sumOf { it.amount } + ahead.sum()
                    if (so >= goal) continue
                    need = minOf(need, goal - so)
                    amount = Amount(so.toInt(), goal.toInt(), if (weekly) Per.WEEK else Per.MONTH, byThen = ahead.isNotEmpty())
                } else if (days.count { it.day in within && (it.state == DayState.KEPT || it.state == DayState.PART) } + ahead.size >= times) {
                    continue
                }
            }
            val minutes = if (timed) maxOf(5, ceil(need / 5).toInt() * 5) else need.toInt()
            val thing = Thing("h:${h.id}", h.title, What.HABIT, minutes, if (timed) Rank.HABIT else Rank.LATER, usual = usual(days, today, zone), amount = amount)
            val put = book.overrideFor(h.id, day)
            val at = put?.minute ?: if (period) null else book.windowFor(h, day)?.startMinute
            val length = CalendarModel.blockMinutes(h, put)
            if (at != null && at + length > minute) there(thing, at, length, set = put != null) else things += thing
        }

        val wake = CalendarModel.wake(moments)
        val bed = CalendarModel.bed(moments)
        return Facts(DayRoom.of(date, now, wake, bed, planning, taken, whole, zone), things.sortedWith(ORDER), read.complete)
    }

    /** The middle of its starts in the last four weeks, once there are three. */
    private fun usual(days: List<com.chiraglabs.meru.data.DayScore>, today: LocalDate, zone: ZoneId): Int? {
        val from = millis(today.minusDays(28), zone)
        val starts = days.filter { it.day >= from }.mapNotNull { d -> d.startedAt?.let { clock(it, zone) } }.sorted()
        return if (starts.size < 3) null else (starts[(starts.size - 1) / 2] + starts[starts.size / 2]) / 2
    }

    private val ORDER = compareBy<Thing>({ it.rank }, { it.due ?: LocalDate.MAX }, { !it.high }, { it.key.substringBefore(':') }, { it.key.substringAfter(':').toLong() })

    private fun millis(date: LocalDate, zone: ZoneId) = date.atStartOfDay(zone).toInstant().toEpochMilli()
    private fun clock(at: Long, zone: ZoneId) = Instant.ofEpochMilli(at).atZone(zone).let { it.hour * 60 + it.minute }
}
