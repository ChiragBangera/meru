package com.chiraglabs.meru.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

object Schedule {

    /**
     * Pre-grouped lookups over one habit's completions. Building this once
     * per dataset makes every query below cost O(period length) instead of
     * re-filtering the entire history on every walked day — streak math was
     * O(days × completions) before, which crawls once years of data exist.
     */
    class CompletionIndex private constructor(
        private val countByDay: Map<Long, Int>,
        private val valueSumByDay: Map<Long, Double>,
    ) {
        /** Number of completion rows recorded on [day]. */
        fun countOn(day: Long): Int = countByDay[day] ?: 0

        /** Sum of recorded values on [day] (effort logged that day). */
        fun valueOn(day: Long): Double = valueSumByDay[day] ?: 0.0

        /** Whether any completion exists on [day]. */
        fun hasAnyOn(day: Long): Boolean = countByDay.containsKey(day)

        /** Count of rows whose day falls in [range] — O(days in range). */
        fun countIn(range: LongRange): Int {
            var n = 0
            forEachDayMillis(range) { d -> n += countOn(d) }
            return n
        }

        /** Sum of values whose day falls in [range] — O(days in range). */
        fun valueIn(range: LongRange): Double {
            var sum = 0.0
            forEachDayMillis(range) { d -> sum += valueOn(d) }
            return sum
        }

        companion object {
            private val EMPTY = CompletionIndex(emptyMap(), emptyMap())

            fun of(completions: List<CompletionEntity>): CompletionIndex {
                if (completions.isEmpty()) {
                    return EMPTY
                }
                val counts = HashMap<Long, Int>(completions.size)
                val sums = HashMap<Long, Double>(completions.size)
                for (c in completions) {
                    counts[c.day] = (counts[c.day] ?: 0) + 1
                    sums[c.day] = (sums[c.day] ?: 0.0) + c.value
                }
                return CompletionIndex(counts, sums)
            }
        }
    }

    /** Visits each local-day start-millis inside [range], ascending. */
    private inline fun forEachDayMillis(range: LongRange, action: (Long) -> Unit) {
        if (range.isEmpty()) return
        var date = localDate(range.first)
        val end = localDate(range.last)
        while (!date.isAfter(end)) {
            action(dateToMillis(date))
            date = date.plusDays(1)
        }
    }

    fun startOfDayMillis(epochMillis: Long): Long =
        Instant.ofEpochMilli(epochMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    /** The day before [day]. */
    fun dayBefore(day: Long): Long = dateToMillis(localDate(day).minusDays(1))

    fun dayAfter(day: Long): Long = dateToMillis(localDate(day).plusDays(1))

    /** Whether [at] can be the real time of something kept on [day]: that day, or the night after it. */
    fun timeKnown(at: Long, day: Long): Boolean {
        val time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
        return time.toLocalDate() == localDate(day) ||
            time.toLocalDate() == localDate(day).plusDays(1) && time.hour * 60 + time.minute < DAY_STARTS_MINUTE
    }

    private fun localDate(epochMillis: Long): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun dateToMillis(date: LocalDate): Long =
        date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun isScheduledOn(habit: HabitEntity, day: Long): Boolean {
        if (habit.pausedAt != null) return false
        val date = localDate(day)
        return when (habit.frequencyMode) {
            FrequencyMode.DAILY.ordinal -> true
            FrequencyMode.WEEKDAYS.ordinal ->
                habit.weekdays.split(",").mapNotNull { it.trim().toIntOrNull() }
                    .contains(date.dayOfWeek.value)
            FrequencyMode.WEEKLY.ordinal -> true
            FrequencyMode.MONTHLY.ordinal -> true
            FrequencyMode.INTERVAL.ordinal -> {
                val days = maxOf(habit.intervalDays, 1)
                val sinceStart = java.time.temporal.ChronoUnit.DAYS.between(
                    localDate(habit.createdAt),
                    date,
                )
                sinceStart >= 0 && sinceStart % days == 0L
            }
            else -> true
        }
    }

    private fun weekStart(day: Long): Long {
        val date = localDate(day)
        val monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return monday.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    private fun monthStart(day: Long): Long {
        val date = localDate(day).withDayOfMonth(1)
        return date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    fun isComplete(habit: HabitEntity, completions: List<CompletionEntity>, day: Long): Boolean =
        isComplete(habit, CompletionIndex.of(completions.filter { it.habitId == habit.id }), day)

    fun isComplete(habit: HabitEntity, index: CompletionIndex, day: Long): Boolean {
        if (habit.isAccumulating) return false
        if (habit.trackingMode == TrackingMode.COUNT.ordinal ||
            habit.trackingMode == TrackingMode.MINUTES.ordinal
        ) {
            // Effort-based: accumulated effort must meet the period target.
            return periodEffort(habit, index, day) >= periodTarget(habit)
        }
        val hasSteps = hasChecklistFeature(habit.stepsJson)
        val dayMillis = startOfDayMillis(day)
        val count = index.countIn(periodRange(habit, day))
        return when (habit.frequencyMode) {
            FrequencyMode.WEEKLY.ordinal -> if (hasSteps) {
                index.valueIn(periodRange(habit, day)) >= maxOf(habit.timesPerWeek, 1) * maxOf(habit.target, 1.0)
            } else count >= maxOf(habit.timesPerWeek, 1)
            FrequencyMode.MONTHLY.ordinal -> if (hasSteps) {
                index.valueIn(periodRange(habit, day)) >= maxOf(habit.timesPerMonth, 1) * maxOf(habit.target, 1.0)
            } else count >= maxOf(habit.timesPerMonth, 1)
            else -> if (hasSteps) {
                index.valueIn(dayMillis..dayMillis) >= maxOf(habit.target, 1.0)
            } else {
                index.hasAnyOn(dayMillis)
            }
        }
    }

    /** Whether the habit still needs attention for the period containing [day]. */
    fun isDue(habit: HabitEntity, completions: List<CompletionEntity>, day: Long): Boolean =
        !isComplete(habit, completions, day) && isScheduledOn(habit, day)

    /** Total expected effort for the period containing [day]. */
    fun periodTarget(habit: HabitEntity): Double {
        val target = maxOf(habit.target, 1.0)
        return when (habit.frequencyMode) {
            FrequencyMode.WEEKLY.ordinal -> target * maxOf(habit.timesPerWeek, 1)
            FrequencyMode.MONTHLY.ordinal -> target * maxOf(habit.timesPerMonth, 1)
            else -> target
        }
    }

    fun periodEffort(habit: HabitEntity, index: CompletionIndex, day: Long): Double =
        index.valueIn(periodRange(habit, day))

    internal fun periodRange(habit: HabitEntity, day: Long): LongRange {
        val start = when (habit.frequencyMode) {
            FrequencyMode.WEEKLY.ordinal -> weekStart(day)
            FrequencyMode.MONTHLY.ordinal -> monthStart(day)
            else -> startOfDayMillis(day)
        }
        val end = when (habit.frequencyMode) {
            FrequencyMode.WEEKLY.ordinal -> dateToMillis(localDate(start).plusDays(7)) - 1
            FrequencyMode.MONTHLY.ordinal -> dateToMillis(localDate(start).plusMonths(1)) - 1
            else -> dateToMillis(localDate(day).plusDays(1)) - 1
        }
        return start..end
    }

    fun periodProgress(habit: HabitEntity, index: CompletionIndex, day: Long): Float {
        if (habit.isAccumulating) return 0f
        if (habit.trackingMode == TrackingMode.COUNT.ordinal ||
            habit.trackingMode == TrackingMode.MINUTES.ordinal
        ) {
            val target = periodTarget(habit)
            return (periodEffort(habit, index, day) / target).toFloat().coerceIn(0f, 1f)
        }
        val target = when (habit.frequencyMode) {
            FrequencyMode.WEEKLY.ordinal -> maxOf(habit.timesPerWeek, 1).toFloat()
            FrequencyMode.MONTHLY.ordinal -> maxOf(habit.timesPerMonth, 1).toFloat()
            else -> 1f
        }
        val count = index.countIn(periodRange(habit, day))
        return (count / target).coerceIn(0f, 1f)
    }

    /** Whole numbers print without decimals ("25 of 30 min"), fractions keep one ("25.5"). */
    fun formatAmount(value: Double): String {
        val rounded = kotlin.math.round(value * 10) / 10
        return if (rounded % 1.0 == 0.0) {
            rounded.toLong().toString()
        } else {
            rounded.toString()
        }
    }

}
