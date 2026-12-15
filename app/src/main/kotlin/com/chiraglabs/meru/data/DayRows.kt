package com.chiraglabs.meru.data

import com.chiraglabs.meru.ui.habits.HabitRowUi

/**
 * One row per active habit for a day: done, progress, today's effort and
 * steps. Today and Meru both count from this, so the card and the screen
 * never disagree (Meru 0.2 plan, slice 1). Pure: no Android, no database.
 */
object DayRows {

    fun build(
        today: Long,
        habits: List<HabitEntity>,
        completions: List<CompletionEntity>,
        countEvents: List<CountEventEntity>,
        /** Today's goal per timed habit when it was changed for the day (DailyGoalStore). */
        dailyTargets: Map<Long, Double> = emptyMap(),
        tags: List<TagEntity> = emptyList(),
        habitTagRefs: List<HabitTagCrossRef> = emptyList(),
    ): List<HabitRowUi> {
        val groupedCompletions = completions.groupBy { it.habitId }
        val groupedEvents = countEvents.groupBy { it.habitId }
        val habitToTagIds = habitTagRefs.groupBy({ it.habitId }, { it.tagId })
        val tagMap = tags.associateBy { it.id }

        return habits.map { habit ->
            val habitCompletions = groupedCompletions[habit.id].orEmpty()
            val habitEvents = groupedEvents[habit.id].orEmpty()
            val index = Schedule.CompletionIndex.of(habitCompletions)
            val isCheckOff = habit.trackingMode == TrackingMode.DONE.ordinal
            val steps = if (isCheckOff) stepsFor(habit.stepsJson, today) else emptyList()
            val hasSteps = steps.isNotEmpty()
            val allStepsDone = hasSteps && steps.all { it.done }
            val doneCount = steps.count { it.done }
            val isEffort = habit.trackingMode != TrackingMode.DONE.ordinal
            val todayEffort = if (isEffort && !habit.isAccumulating) {
                habitCompletions.filter { it.day == today }.sumOf { it.value }
            } else 0.0

            val timed = habit.trackingMode == TrackingMode.MINUTES.ordinal
            val storedTarget = if (timed) dailyTargets[habit.id] ?: 0.0 else 0.0
            val effectiveTarget = if (timed && storedTarget > 0.0) storedTarget else habit.target

            val scheduleDone = if (timed && storedTarget > 0.0) {
                todayEffort >= effectiveTarget
            } else {
                Schedule.isComplete(habit, index, today)
            }
            val doneToday = if (habit.isAccumulating) false else if (hasSteps) allStepsDone else scheduleDone

            val progress = when {
                habit.isAccumulating -> 0f
                hasSteps -> doneCount.toFloat() / steps.size
                timed && storedTarget > 0.0 -> (todayEffort / effectiveTarget).toFloat().coerceIn(0f, 1f)
                else -> Schedule.periodProgress(habit, index, today)
            }

            HabitRowUi(
                habit = habit,
                doneToday = doneToday,
                progress = progress,
                todayEffort = todayEffort,
                effectiveTarget = effectiveTarget,
                hasHistory = habitCompletions.isNotEmpty() || habitEvents.isNotEmpty(),
                steps = steps,
                tags = habitToTagIds[habit.id].orEmpty().mapNotNull { tagMap[it] },
                lifetimeCount = if (habit.isAccumulating) habitEvents.sumOf { it.amount } else 0.0,
                todayCount = if (habit.isAccumulating) habitEvents.filter { it.day == today }.sumOf { it.amount } else 0.0,
                linkedTag = habit.linkedTagId?.let { tagMap[it] },
                isAccumulating = habit.isAccumulating,
                paceStep = getHabitPaceStep(habit).toInt(),
            )
        }.sortedBy { it.habit.title.lowercase() }
    }
}
