package com.chiraglabs.meru.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

// ── On plan, part done, strength, streak (Build plan §6) ────────────────
// Everything here is derived from logs plus the plan active that day, so a
// fix to these rules corrects history instead of freezing it.

/** How a planned day went. */
enum class DayState {
    /** Goal met. */
    KEPT,

    /** At least the bad-day minimum. Holds the streak; credit is the share done. */
    PART,

    /** Planned, nothing (or too little) logged, and the day is over. */
    MISSED,

    /** Rest day or paused: neither helps nor hurts. */
    SKIPPED,

    /** Today, not yet kept: nothing is decided until the day ends. */
    OPEN,

    /** Not a day this habit is planned for (or before it existed). */
    UNPLANNED,
}

/** The window a day was planned for: starts in [startMinute, startMinute + minutes] are on plan. */
data class PlanWindow(val startMinute: Int, val minutes: Int) {
    val endMinute: Int get() = startMinute + minutes
}

data class DayScore(
    val day: Long,
    val state: DayState,
    /** Kept or part done and started inside the window (or met an all-day goal). */
    val onPlan: Boolean = false,
    /** First start that day, epoch millis; null when nothing was logged. */
    val startedAt: Long? = null,
    val window: PlanWindow? = null,
    val amount: Double = 0.0,
    /** Share of the day's goal done, 0..1. Short days earn this much strength (boards: "6 of 8 still added three quarters"). */
    val share: Double = 0.0,
)

data class HabitScore(
    /** 0..1. Rises with every kept day, fades slowly on misses, never resets. */
    val strength: Double,
    val streak: Int,
    val best: Int,
    /** On-plan days over decided planned days, last 30 days; null with none decided. */
    val onPlanRate: Double?,
    val keptLast30: Int,
    val plannedLast30: Int,
    /** Oldest first, from the habit's first day to today. */
    val days: List<DayScore>,
    /** Strength as it stood a week ago, for the trend beside it. */
    val strengthWeekAgo: Double = 0.0,
)

/** Strength decay per planned day: about 80% after a steady month, 96% after two. */
const val STRENGTH_KEEP = 0.948

/** After another habit, the reminder comes this many minutes into the window. */
const val AFTER_NUDGE_MINUTES = 10

/** When the day starts and ends, until someone's own plans or hours say otherwise. */
const val DAY_STARTS_MINUTE = 6 * 60 + 15
const val DAY_ENDS_MINUTE = 22 * 60 + 30

/** The day from [wake] to [bed], in minutes. A [bed] past midnight, as Your hours can say, is a small number. */
data class DayEnds(val wake: Int, val bed: Int) {
    /** [bed] as a minute of the same day: midnight when it ends after that. */
    val lastMinute: Int get() = if (bed <= wake) 24 * 60 else bed
}

/**
 * The day someone lives, read from when their habits open ([windows], as start to end) and when Your hours says
 * it ends ([until]). A habit before the usual start belongs to the morning when it is nearer to that than to the end of the evening.
 */
fun dayEnds(windows: List<PlanWindow>, until: Int? = null): DayEnds {
    val night = 24 * 60 - DAY_ENDS_MINUTE + DAY_STARTS_MINUTE
    val middle = Math.floorMod(DAY_ENDS_MINUTE + night / 2, 24 * 60)
    val wake = windows.map { it.startMinute }.filter { it in middle until DAY_STARTS_MINUTE }.minOrNull() ?: DAY_STARTS_MINUTE
    val bed = until ?: windows.filter { it.startMinute >= DAY_ENDS_MINUTE }.maxOfOrNull { it.endMinute }?.coerceAtMost(24 * 60) ?: DAY_ENDS_MINUTE
    return DayEnds(wake, bed)
}

/**
 * The plan data every score needs, loaded once. Plan versions and overrides
 * are looked up per habit and day; [habits] lets AFTER_HABIT plans follow the habit they come after.
 */
class PlanBook(
    versions: List<HabitPlanVersionEntity>,
    overrides: List<PlanOverrideEntity>,
    restDays: List<RestDayEntity>,
    habits: List<HabitEntity>,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val versionsByHabit = versions.groupBy { it.habitId }.mapValues { (_, v) -> v.sortedBy { it.fromDay } }
    private val overrideByKey = overrides.filter { !it.extra }.associateBy { it.habitId to it.day }
    private val extrasByDay = overrides.filter { it.extra }.groupBy { it.day }
    private val wholeRestDays = restDays.filter { it.habitId == null }.map { it.day }.toHashSet()
    private val habitRestDays = restDays.filter { it.habitId != null }.map { it.habitId!! to it.day }.toHashSet()
    private val habitsById = habits.associateBy { it.id }

    fun isRestDay(habitId: Long, day: Long): Boolean =
        day in wholeRestDays || (habitId to day) in habitRestDays

    /** The plan version active on [day], falling back to the habit's own columns. */
    fun versionFor(habit: HabitEntity, day: Long): HabitPlanVersionEntity {
        val list = versionsByHabit[habit.id]
        if (list.isNullOrEmpty()) return planVersionOf(habit, day)
        return list.lastOrNull { it.fromDay <= day } ?: list.first()
    }

    /** plan(day) = override(day) ?: version(where fromDay ≤ day). Null for any-time plans. */
    fun windowFor(habit: HabitEntity, day: Long): PlanWindow? {
        overrideByKey[habit.id to day]?.let { return PlanWindow(it.minute, habit.windowMinutes) }
        return windowOf(versionFor(habit, day), day, depth = 0)
    }

    /** The plan's own window on [day], ignoring a "just today" move. */
    fun plannedWindowFor(habit: HabitEntity, day: Long): PlanWindow? = windowOf(versionFor(habit, day), day, depth = 0)

    /** [day]'s "just today" move for a habit, if it has one. */
    fun overrideFor(habitId: Long, day: Long): PlanOverrideEntity? = overrideByKey[habitId to day]

    /** Second sessions added for [day] (never scored). */
    fun extrasOn(day: Long): List<PlanOverrideEntity> = extrasByDay[day].orEmpty()

    private fun windowOf(v: HabitPlanVersionEntity, day: Long, depth: Int): PlanWindow? {
        val start = when (v.planKind) {
            PlanKind.CLOCK.ordinal -> v.planMinute
            PlanKind.AFTER_HABIT.ordinal -> {
                // Follows the other habit's start plus its length; a loop or a
                // missing habit leaves it any-time rather than guessing.
                val before = v.afterHabitId?.let { habitsById[it] }
                if (before == null || depth > 4) {
                    null
                } else {
                    val w = overrideByKey[before.id to day]?.let { PlanWindow(it.minute, before.windowMinutes) }
                        ?: windowOf(versionFor(before, day), day, depth + 1)
                    w?.let { it.startMinute + lengthMinutes(before) }
                }
            }
            else -> null
        } ?: return null
        return PlanWindow(start.coerceIn(0, 24 * 60 - 1), v.windowMinutes.coerceAtLeast(1))
    }

    /** When [day] starts and ends, from the habits planned in it; [until] is what Your hours says. */
    fun dayEnds(day: Long, until: Int? = null): DayEnds =
        dayEnds(habitsById.values.filter { !it.deleted && it.pausedAt == null }.mapNotNull { windowFor(it, day) }, until)

    /** Whether [now] is after midnight with the day not started yet: people still call it the night before. */
    fun beforeTheDay(now: Long): Boolean {
        val today = millis(localDate(now))
        return minuteOf(now, today) < dayEnds(today).wake
    }

    /**
     * Whether [habit], done at [now] with no day named, is still yesterday's: the day hasn't started and yesterday's
     * planned time is nearer than today's. Dinner planned at 8 pm and eaten at 1 am; not a 6 am workout done at 3:30.
     */
    fun isLastNights(habit: HabitEntity, now: Long): Boolean {
        val today = millis(localDate(now))
        val yesterday = millis(localDate(now).minusDays(1))
        if (!beforeTheDay(now) || localDate(habit.createdAt) > localDate(yesterday) ||
            !Schedule.isScheduledOn(habit, yesterday) || isRestDay(habit.id, yesterday)) return false
        val then = windowFor(habit, yesterday)?.startMinute ?: return false
        if (!Schedule.isScheduledOn(habit, today) || isRestDay(habit.id, today)) return true
        val next = windowFor(habit, today)?.startMinute ?: return true
        val minute = minuteOf(now, today)
        return minute + 24 * 60 - then < kotlin.math.abs(next - minute)
    }

    /** What a habit occupies on the calendar: its goal for time habits, else 10 minutes. */
    fun lengthMinutes(habit: HabitEntity): Int =
        if (habit.trackingMode == TrackingMode.MINUTES.ordinal) habit.target.toInt().coerceAtLeast(5) else 10

    /** The minute of [day]; the night after it runs on past 24:00. */
    internal fun minuteOf(epochMillis: Long, day: Long): Int {
        val start = Instant.ofEpochMilli(day).atZone(zone)
        val at = Instant.ofEpochMilli(epochMillis).atZone(zone)
        if (at.toLocalDate() != start.toLocalDate()) return if (epochMillis < day) -1
            else if (at.toLocalDate() == start.toLocalDate().plusDays(1)) 24 * 60 + at.hour * 60 + at.minute else 48 * 60
        return at.hour * 60 + at.minute
    }

    internal fun localDate(epochMillis: Long): LocalDate = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
    internal fun millis(date: LocalDate): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()

    companion object {
        val EMPTY = PlanBook(emptyList(), emptyList(), emptyList(), emptyList())
    }
}

object PlanScore {

    /**
     * Scores [habit] from its first day to [today]. [completions] and
     * [sessions] may hold other habits' rows; only this habit's are read.
     * The day's start is its earliest session (timer start, first log or
     * the tick), which is what "on plan" is measured against.
     */
    fun score(
        habit: HabitEntity,
        book: PlanBook,
        completions: List<CompletionEntity>,
        sessions: List<EffortSessionEntity>,
        today: Long,
    ): HabitScore {
        val amountByDay = HashMap<Long, Double>()
        completions.forEach { if (it.habitId == habit.id) amountByDay[it.day] = (amountByDay[it.day] ?: 0.0) + it.value }
        val firstStart = HashMap<Long, Long>()
        sessions.forEach { s ->
            if (s.habitId == habit.id) {
                val prev = firstStart[s.day]
                if (prev == null || s.startedAt < prev) firstStart[s.day] = s.startedAt
            }
        }
        // A completion without any session (old data, restores) still has a time: when it was written.
        completions.forEach { c ->
            if (c.habitId == habit.id && c.day !in firstStart) firstStart[c.day] = c.createdAt
        }

        val days = when (habit.frequencyMode) {
            FrequencyMode.WEEKLY.ordinal, FrequencyMode.MONTHLY.ordinal ->
                periodDays(habit, book, amountByDay, firstStart, today)
            else -> dailyDays(habit, book, amountByDay, firstStart, today)
        }
        return summarize(habit, days, today, book)
    }

    private fun dailyDays(
        habit: HabitEntity,
        book: PlanBook,
        amountByDay: Map<Long, Double>,
        firstStart: Map<Long, Long>,
        today: Long,
    ): List<DayScore> {
        val first = book.localDate(habit.createdAt)
        val last = book.localDate(today)
        if (first.isAfter(last)) return emptyList()
        val pausedFrom = habit.pausedAt?.let { book.localDate(it) }
        val out = ArrayList<DayScore>()
        var date = first
        while (!date.isAfter(last)) {
            val day = book.millis(date)
            val amount = amountByDay[day] ?: 0.0
            val planned = isPlannedOn(habit, date, first)
            val state = when {
                habit.isAccumulating -> if (amount > 0) DayState.KEPT else DayState.UNPLANNED
                // Extra days are shown (amount > 0) but never scored.
                !planned -> DayState.UNPLANNED
                pausedFrom != null && !date.isBefore(pausedFrom) -> DayState.SKIPPED
                isKept(habit, amount) -> DayState.KEPT
                isPart(habit, amount) -> DayState.PART
                book.isRestDay(habit.id, day) -> DayState.SKIPPED
                day >= today -> DayState.OPEN
                else -> DayState.MISSED
            }
            out += dayScore(habit, book, day, state, amount, firstStart[day])
            date = date.plusDays(1)
        }
        return out
    }

    /**
     * N-times-a-week and N-days-a-month habits have no fixed days. Each
     * logged day is a planned day; when a period ends short, its shortfall is
     * counted as missed days on the period's last day.
     */
    private fun periodDays(
        habit: HabitEntity,
        book: PlanBook,
        amountByDay: Map<Long, Double>,
        firstStart: Map<Long, Long>,
        today: Long,
    ): List<DayScore> {
        val first = book.localDate(habit.createdAt)
        val last = book.localDate(today)
        if (first.isAfter(last)) return emptyList()
        val weekly = habit.frequencyMode == FrequencyMode.WEEKLY.ordinal
        val perPeriod = maxOf(if (weekly) habit.timesPerWeek else habit.timesPerMonth, 1)
        val pausedFrom = habit.pausedAt?.let { book.localDate(it) }
        val out = ArrayList<DayScore>()
        var date = first
        var doneInPeriod = 0
        while (!date.isAfter(last)) {
            val day = book.millis(date)
            val amount = amountByDay[day] ?: 0.0
            val paused = pausedFrom != null && !date.isBefore(pausedFrom)
            val state = when {
                paused -> DayState.SKIPPED
                isKept(habit, amount) -> DayState.KEPT
                isPart(habit, amount) -> DayState.PART
                else -> DayState.UNPLANNED
            }
            if (state == DayState.KEPT || state == DayState.PART) doneInPeriod++
            out += dayScore(habit, book, day, state, amount, firstStart[day])
            val periodEnds = if (weekly) date.dayOfWeek == DayOfWeek.SUNDAY else date == date.with(TemporalAdjusters.lastDayOfMonth())
            if (periodEnds) {
                if (date.isBefore(last) && !paused) {
                    // Only whole periods owe the full count; the first may be partial.
                    val periodStart = if (weekly) date.with(DayOfWeek.MONDAY) else date.withDayOfMonth(1)
                    val owed = if (periodStart.isBefore(first)) {
                        val span = if (weekly) 7 else date.lengthOfMonth()
                        val live = java.time.temporal.ChronoUnit.DAYS.between(first, date).toInt() + 1
                        (perPeriod * live + span - 1) / span
                    } else {
                        perPeriod
                    }
                    repeat((owed - doneInPeriod).coerceAtLeast(0)) {
                        out += DayScore(day = day, state = DayState.MISSED, window = book.windowFor(habit, day))
                    }
                }
                doneInPeriod = 0
            }
            date = date.plusDays(1)
        }
        return out
    }

    private fun dayScore(
        habit: HabitEntity,
        book: PlanBook,
        day: Long,
        state: DayState,
        amount: Double,
        startedAt: Long?,
    ): DayScore {
        val window = book.windowFor(habit, day)
        val done = state == DayState.KEPT || state == DayState.PART
        val onPlan = done && when {
            window == null -> state == DayState.KEPT
            startedAt == null -> false
            else -> book.minuteOf(startedAt, day) in window.startMinute..window.endMinute
        }
        val share = if (state == DayState.KEPT) 1.0 else (amount / dayGoal(habit)).coerceIn(0.0, 1.0)
        return DayScore(day, state, onPlan, startedAt.takeIf { amount > 0 }, window, amount, share)
    }

    /**
     * Whether [habit]'s schedule asks for it on [day] (local midnight): any
     * day for daily habits, its weekdays, or every Nth day from its first.
     * Weekly and monthly habits have no fixed days, so they are never planned
     * on a particular day; rest days and pauses are not looked at here.
     */
    fun isPlannedOn(habit: HabitEntity, day: Long, book: PlanBook): Boolean {
        if (habit.frequencyMode == FrequencyMode.WEEKLY.ordinal || habit.frequencyMode == FrequencyMode.MONTHLY.ordinal) return false
        val first = book.localDate(habit.createdAt)
        val date = book.localDate(day)
        return !date.isBefore(first) && isPlannedOn(habit, date, first)
    }

    private fun isPlannedOn(habit: HabitEntity, date: LocalDate, first: LocalDate): Boolean =
        when (habit.frequencyMode) {
            FrequencyMode.WEEKDAYS.ordinal ->
                habit.weekdays.split(",").mapNotNull { it.trim().toIntOrNull() }.contains(date.dayOfWeek.value)
            FrequencyMode.INTERVAL.ordinal -> {
                val since = java.time.temporal.ChronoUnit.DAYS.between(first, date)
                since >= 0 && since % maxOf(habit.intervalDays, 1) == 0L
            }
            else -> true
        }

    /** The goal for one day: minutes, a count, or a tick (all steps for a stepped habit). */
    fun dayGoal(habit: HabitEntity): Double = maxOf(habit.target, 1.0)

    fun isKept(habit: HabitEntity, amount: Double): Boolean =
        amount > 0.0 && amount >= dayGoal(habit) - 1e-9 ||
            // A plain check-off counts any completion row; steps need them all.
            habit.trackingMode == TrackingMode.DONE.ordinal && amount > 0.0 && !hasChecklistFeature(habit.stepsJson)

    fun isPart(habit: HabitEntity, amount: Double): Boolean =
        habit.minimumAmount > 0.0 && amount >= habit.minimumAmount - 1e-9 && !isKept(habit, amount)

    private fun summarize(habit: HabitEntity, days: List<DayScore>, today: Long, book: PlanBook): HabitScore {
        if (habit.isAccumulating) {
            return HabitScore(0.0, 0, 0, null, days.count { it.state == DayState.KEPT && it.day > today - 31L * DAY }, 0, days)
        }
        var strength = 0.0
        var streak = 0
        var best = 0
        var weekAgo = 0.0
        val weekAgoDay = book.millis(book.localDate(today).minusDays(7))
        for (d in days) {
            val credit = dayCredit(d) ?: continue
            strength = strength * STRENGTH_KEEP + credit * (1 - STRENGTH_KEEP)
            streak = if (d.state == DayState.MISSED) 0 else streak + 1
            best = maxOf(best, streak)
            if (d.day <= weekAgoDay) weekAgo = strength
        }
        // Today counts as you go: a part-done open day lifts strength by its
        // share, but never pulls it down before the day is over.
        days.lastOrNull { it.day == today && it.state == DayState.OPEN && it.share > 0.0 }?.let { d ->
            strength = maxOf(strength, strength * STRENGTH_KEEP + d.share * (1 - STRENGTH_KEEP))
        }
        val from = book.millis(book.localDate(today).minusDays(29))
        val recent = days.filter { it.day >= from && it.state in DECIDED }
        val onPlan = recent.count { it.onPlan }
        return HabitScore(
            strength = strength,
            streak = streak,
            best = best,
            onPlanRate = if (recent.isEmpty()) null else onPlan.toDouble() / recent.size,
            keptLast30 = recent.count { it.state == DayState.KEPT || it.state == DayState.PART },
            plannedLast30 = recent.size,
            days = days,
            strengthWeekAgo = weekAgo,
        )
    }

    /**
     * What a decided day adds to strength: 1 when kept, otherwise the share
     * of the goal done (a short day counts in part, nothing counts 0); null
     * for days that don't count (open, rest, unplanned).
     */
    fun dayCredit(d: DayScore): Double? = when (d.state) {
        DayState.KEPT -> 1.0
        DayState.PART, DayState.MISSED -> d.share
        else -> null
    }

    private val DECIDED = setOf(DayState.KEPT, DayState.PART, DayState.MISSED)
    private const val DAY = 86_400_000L
}
