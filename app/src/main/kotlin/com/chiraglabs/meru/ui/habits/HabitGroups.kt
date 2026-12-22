package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.CountEventEntity
import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitScore
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.TrackingMode
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Habits list groups, the same as the calendar week's (Build plan §1, "Habit groups"). */
enum class HabitGroup(val label: String) {
    MORNING("Morning"),
    WORKDAY("Workday"),
    AFTERNOON("Afternoon"),
    ALL_DAY("All day"),
    NIGHT("Night"),
    THIS_WEEK("This week"),
    RUNNING("Anytime"),
}

/** What the dial at the end of a row shows. */
enum class DialKind { DONE, NOW, RING, REST }

/** Everything the Habits list shows about one habit beyond the habit itself. */
data class HabitPlanInfo(
    val score: HabitScore,
    val group: HabitGroup,
    /** Today's window opening minute; null for any time. */
    val start: Int?,
    /** The moment's lowercase name or the habit's title it follows, for the row line. */
    val anchor: String? = null,
    val anchorBefore: Boolean = false,
    val momentId: Long? = null,
    val afterHabitId: Long? = null,
    val today: DayState? = null,
    val todayAmount: Double = 0.0,
    val dial: DialKind = DialKind.RING,
    /** This calendar week (Monday on): minutes or count logged, and what the plan asks. */
    val weekAmount: Double = 0.0,
    val weekGoal: Double = 0.0,
    val keptThisWeek: Int = 0,
    val plannedThisWeek: Int = 0,
    val lifetime: Double = 0.0,
    /**
     * Running totals only: the usual day, the mean of the last 28 days that
     * had entries (today left out), at least 1. The dial's ring fills toward
     * it, as other count rings fill toward their goal.
     */
    val usualDay: Double = 1.0,
    /** Logged since Monday, for the lines that say "this week". */
    val calendarWeekAmount: Double = 0.0,
    /** Minutes of today when the dial reads NOW (the window, nothing logged yet); null when it can't. */
    val nowWindow: IntRange? = null,
    /** [start] was chosen for today only: a weekly habit has a time today just then. */
    val put: Boolean = false,
) {
    /** Strength in whole points, 0–100. */
    val strength: Int get() = Math.round(score.strength * 100).toInt()
    val trend: Int get() = strength - Math.round(score.strengthWeekAgo * 100).toInt()

    /** Belongs on today's list: planned for today, or a weekly or monthly one given a time today. Without one, it rests once its week is met. */
    fun isOnToday(h: HabitEntity, done: Boolean): Boolean {
        val state = today
        val weekly = h.frequencyMode == FrequencyMode.WEEKLY.ordinal || h.frequencyMode == FrequencyMode.MONTHLY.ordinal
        return when {
            state == null || state == DayState.SKIPPED -> false
            weekly && put -> true
            state == DayState.UNPLANNED -> false
            else -> !(weekly && dial == DialKind.REST && !done)
        }
    }
}

object HabitGroups {

    /** Mean of the last 28 days with entries, today left out; at least 1. */
    fun usualDay(events: List<com.chiraglabs.meru.data.CountEventEntity>, today: Long): Double {
        val from = today - 28 * 86_400_000L
        val days = events.filter { it.day in from until today }.groupBy { it.day }.values
            .map { d -> d.sumOf { it.amount } }
            .filter { it > 0 }
        return if (days.isEmpty()) 1.0 else maxOf(1.0, Math.round(days.average()).toDouble())
    }


    fun groupOf(habit: HabitEntity, start: Int?): HabitGroup = when {
        habit.isAccumulating -> HabitGroup.RUNNING
        habit.frequencyMode == FrequencyMode.WEEKLY.ordinal || habit.frequencyMode == FrequencyMode.MONTHLY.ordinal -> HabitGroup.THIS_WEEK
        start == null -> HabitGroup.ALL_DAY
        start < 9 * 60 -> HabitGroup.MORNING
        start < 12 * 60 -> HabitGroup.WORKDAY
        start < 18 * 60 -> HabitGroup.AFTERNOON
        else -> HabitGroup.NIGHT
    }

    /**
     * Builds the list info for every habit in [habits]. [nowMillis] decides
     * whether a window is open right now (the saffron "now" dial).
     */
    fun build(
        habits: List<HabitEntity>,
        book: PlanBook,
        moments: List<MomentEntity>,
        completions: List<CompletionEntity>,
        sessions: List<EffortSessionEntity>,
        countEvents: List<CountEventEntity>,
        today: Long,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        /** Titles for "after X" plans, when X may not be in [habits]. */
        titles: Map<Long, String> = habits.associate { it.id to it.title },
    ): Map<Long, HabitPlanInfo> {
        val byHabitCompletions = completions.groupBy { it.habitId }
        val byHabitSessions = sessions.groupBy { it.habitId }
        val byHabitEvents = countEvents.groupBy { it.habitId }
        val momentName = moments.associate { it.id to it.name }
        val todayDate = Instant.ofEpochMilli(today).atZone(zone).toLocalDate()
        // "This week" on a row is the last 7 days (Read: "118 of 140 pages");
        // only "3 times a week · 1 left" counts the calendar week, Monday on.
        val calendarWeekStart = todayDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(zone).toInstant().toEpochMilli()
        val last7Start = todayDate.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
        val nowAt = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val nowMinute = nowAt.hour * 60 + nowAt.minute

        return habits.associate { habit ->
            val cs = byHabitCompletions[habit.id].orEmpty()
            val weekStart = if (habit.frequencyMode == FrequencyMode.WEEKLY.ordinal) calendarWeekStart else last7Start
            val score = PlanScore.score(habit, book, cs, byHabitSessions[habit.id].orEmpty(), today)
            val version = book.versionFor(habit, today)
            val window = book.windowFor(habit, today)
            val todayScore = score.days.lastOrNull { it.day == today }
            val todayAmount = cs.filter { it.day == today }.sumOf { it.value }
            val week = score.days.filter { it.day >= weekStart }
            val weekAmount = cs.filter { it.day >= weekStart }.sumOf { it.value }
            val planned = week.count { it.state != DayState.UNPLANNED && it.state != DayState.SKIPPED }
            val kept = week.count { it.state == DayState.KEPT || it.state == DayState.PART }
            val goalPerDay = maxOf(habit.target, 1.0)
            val weekGoal = when (habit.frequencyMode) {
                FrequencyMode.WEEKLY.ordinal -> maxOf(habit.timesPerWeek, 1).toDouble()
                FrequencyMode.MONTHLY.ordinal -> maxOf(habit.timesPerMonth, 1).toDouble()
                else -> goalPerDay * week.count { it.state != DayState.UNPLANNED }
            }
            val restingDial = when {
                todayScore?.state == DayState.KEPT -> DialKind.DONE
                todayScore?.state == DayState.SKIPPED -> DialKind.REST
                habit.frequencyMode == FrequencyMode.WEEKLY.ordinal && kept >= maxOf(habit.timesPerWeek, 1) -> DialKind.REST
                else -> null
            }
            val nowWindow = if (restingDial == null && window != null && todayAmount <= 0.0) window.startMinute..window.endMinute else null
            val dial = restingDial ?: dialAt(nowWindow, nowMinute)
            val anchor = when (version.planKind) {
                PlanKind.MOMENT.ordinal -> version.momentId?.let { momentName[it] }?.lowercase()
                PlanKind.AFTER_HABIT.ordinal -> version.afterHabitId?.let { titles[it] }
                else -> null
            }
            habit.id to HabitPlanInfo(
                score = score,
                group = groupOf(habit, window?.startMinute),
                start = window?.startMinute,
                anchor = anchor,
                anchorBefore = version.planKind == PlanKind.MOMENT.ordinal && (version.planMinute ?: 0) < 0,
                momentId = version.momentId.takeIf { version.planKind == PlanKind.MOMENT.ordinal },
                afterHabitId = version.afterHabitId.takeIf { version.planKind == PlanKind.AFTER_HABIT.ordinal },
                today = todayScore?.state,
                todayAmount = if (habit.isAccumulating) byHabitEvents[habit.id].orEmpty().filter { it.day == today }.sumOf { it.amount } else todayAmount,
                dial = dial,
                weekAmount = if (habit.isAccumulating) byHabitEvents[habit.id].orEmpty().filter { it.day >= weekStart }.sumOf { it.amount } else weekAmount,
                weekGoal = weekGoal,
                keptThisWeek = kept,
                plannedThisWeek = if (habit.frequencyMode == FrequencyMode.WEEKLY.ordinal) maxOf(habit.timesPerWeek, 1) else planned,
                lifetime = if (habit.isAccumulating) byHabitEvents[habit.id].orEmpty().sumOf { it.amount } else 0.0,
                usualDay = if (habit.isAccumulating) usualDay(byHabitEvents[habit.id].orEmpty(), today) else 1.0,
                calendarWeekAmount = if (habit.isAccumulating) {
                    byHabitEvents[habit.id].orEmpty().filter { it.day >= calendarWeekStart }.sumOf { it.amount }
                } else {
                    cs.filter { it.day >= calendarWeekStart }.sumOf { it.value }
                },
                nowWindow = nowWindow,
                put = book.overrideFor(habit.id, today) != null,
            )
        }
    }

    private fun dialAt(nowWindow: IntRange?, nowMinute: Int): DialKind =
        if (nowWindow != null && nowMinute in nowWindow) DialKind.NOW else DialKind.RING

    /**
     * [plans] as they read at [nowMinute]: only the NOW dial follows the
     * clock, so a minute's tick re-checks windows instead of re-scoring every
     * habit's history. Returns [plans] itself when no dial changes.
     */
    fun atMinute(plans: Map<Long, HabitPlanInfo>, nowMinute: Int): Map<Long, HabitPlanInfo> {
        var out: MutableMap<Long, HabitPlanInfo>? = null
        for ((id, info) in plans) {
            val window = info.nowWindow ?: continue
            val dial = dialAt(window, nowMinute)
            if (dial != info.dial) {
                if (out == null) out = LinkedHashMap(plans)
                out[id] = info.copy(dial = dial)
            }
        }
        return out ?: plans
    }

    /**
     * Orders a group's habits by start, then puts each "after X" habit right
     * after X when both sit in the same group, so chains read top to bottom.
     */
    fun order(rows: List<Pair<HabitEntity, HabitPlanInfo>>): List<Pair<HabitEntity, HabitPlanInfo>> {
        val sorted = rows.sortedWith(compareBy({ it.second.start ?: Int.MAX_VALUE }, { it.first.sortOrder }, { it.first.title.lowercase() }))
        val ids = sorted.map { it.first.id }.toSet()
        val followers = sorted.filter { it.second.afterHabitId in ids }.groupBy { it.second.afterHabitId!! }
        val out = ArrayList<Pair<HabitEntity, HabitPlanInfo>>()
        val placed = HashSet<Long>()
        fun place(r: Pair<HabitEntity, HabitPlanInfo>) {
            if (!placed.add(r.first.id)) return
            out += r
            followers[r.first.id].orEmpty().forEach(::place)
        }
        sorted.filter { it.second.afterHabitId !in ids }.forEach(::place)
        sorted.forEach(::place) // anything left in a loop
        return out
    }

    /** The day's tracking kind as the row's small tag. */
    fun typeTag(habit: HabitEntity): String = when {
        habit.isAccumulating -> "TOTAL"
        habit.trackingMode == TrackingMode.MINUTES.ordinal -> "TIME"
        habit.trackingMode == TrackingMode.COUNT.ordinal -> "COUNT"
        else -> "CHECK"
    }
}
