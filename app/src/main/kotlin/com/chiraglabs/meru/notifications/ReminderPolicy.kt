package com.chiraglabs.meru.notifications

import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Schedule

data class HabitAlarmSpec(
    val habitId: Long,
    val stepIndex: Int? = null,
    val distributedIndex: Int? = null,
    val fireAt: Long,
)

/** [planned]: for the time it's planned at, not for when it's due. */
data class TaskAlarmSpec(
    val taskId: Long,
    val fireAt: Long,
    val planned: Boolean = false,
)

/** What a one-day time does to today's reminders: [shift] takes a habit's own one along, [at] rings when the habit starts instead. */
data class DayTimes(val shift: Map<Long, Int> = emptyMap(), val at: Map<Long, Int> = emptyMap())

/**
 * A reminder whose time already passed today without the app posting it.
 * [key] is the stable identity callers remember to guarantee one catch-up.
 */
data class HabitCatchUpSpec(
    val habit: HabitEntity,
    val stepIndex: Int? = null,
) {
    val key: String get() = if (stepIndex != null) "${habit.id}:$stepIndex" else habit.id.toString()
}

/**
 * Pure reminder decisions, extracted so they can be unit-tested without
 * Android. Alarms are armed ahead of time, so every decision is made against
 * *current* state: what was due at schedule time may be done by fire time.
 */
object ReminderPolicy {

    /**
     * Quiet at night: from [bedMinute] until [wakeMinute], across midnight
     * when bedtime is the later of the two.
     */
    fun inQuiet(minute: Int, wakeMinute: Int, bedMinute: Int): Boolean =
        if (bedMinute > wakeMinute) minute >= bedMinute || minute < wakeMinute
        else minute in bedMinute until wakeMinute

    /**
     * Whether a habit reminder that just fired should still post. Re-checks
     * due-ness so a habit completed, paused, archived, or descheduled after
     * the alarm was armed never nags.
     */
    fun shouldPostAtFireTime(
        habit: HabitEntity?,
        completions: List<CompletionEntity>,
        today: Long,
        stepIndex: Int? = null,
    ): Boolean {
        if (habit == null) return false
        if (habit.deleted || habit.pausedAt != null) return false
        if (!Schedule.isScheduledOn(habit, today)) return false
        if (stepIndex != null) {
            if (habit.trackingMode != com.chiraglabs.meru.data.TrackingMode.DONE.ordinal) return false
            val steps = com.chiraglabs.meru.data.decodeSteps(habit.stepsJson, forDay = today)
            if (stepIndex !in steps.indices) return false
            return !steps[stepIndex].done && steps[stepIndex].appliesOn(today)
        }
        if (habit.isAccumulating) return true
        if (habit.trackingMode == com.chiraglabs.meru.data.TrackingMode.COUNT.ordinal &&
            habit.countBehavior == com.chiraglabs.meru.data.CountBehavior.TARGETED.ordinal
        ) {
            val currentVal = completions.filter { it.habitId == habit.id && it.day == today }.sumOf { it.value }
            return currentVal < habit.target
        }
        if (habit.trackingMode == com.chiraglabs.meru.data.TrackingMode.MINUTES.ordinal) {
            val currentVal = completions.filter { it.habitId == habit.id && it.day == today }.sumOf { it.value }
            return currentVal < habit.target
        }
        return Schedule.isDue(habit, completions, today)
    }

    /** From today's one-day times. One set with "Remind me at these times" rings when it starts, in place of the habit's own reminder. */
    fun dayTimes(habits: List<HabitEntity>, book: com.chiraglabs.meru.data.PlanBook, today: Long): DayTimes {
        val moved = habits.mapNotNull { h -> book.overrideFor(h.id, today)?.let { h to it } }
        return DayTimes(
            shift = moved.filter { !it.second.remind }.mapNotNull { (h, put) -> book.plannedWindowFor(h, today)?.let { h.id to put.minute - it.startMinute } }.toMap(),
            at = moved.filter { it.second.remind }.associate { (h, put) -> h.id to put.minute },
        )
    }

    /**
     * The alarms to arm for today: list of [HabitAlarmSpec] for every habit
     * and sub-task that has a reminder time, is still due, and whose fire time
     * is in the future relative to [now]. [times] is what a one-day time does
     * to them: a "just today" move on the calendar takes the nudge with it.
     */
    fun alarmsForToday(
        habits: List<HabitEntity>,
        completions: List<CompletionEntity>,
        today: Long,
        now: Long,
        times: DayTimes = DayTimes(),
    ): List<HabitAlarmSpec> = buildList {
        for (habit in habits) {
            if (habit.deleted || habit.pausedAt != null || !Schedule.isScheduledOn(habit, today)) continue

            // 1. Smart distributed reminders for targeted counter & focus time habits
            val distConfig = com.chiraglabs.meru.data.decodeDistributedReminders(habit.distributedReminderJson)
            val isTargetedCount = habit.trackingMode == com.chiraglabs.meru.data.TrackingMode.COUNT.ordinal &&
                habit.countBehavior == com.chiraglabs.meru.data.CountBehavior.TARGETED.ordinal
            val isMinutesPacing = habit.trackingMode == com.chiraglabs.meru.data.TrackingMode.MINUTES.ordinal

            if ((isTargetedCount || isMinutesPacing) && distConfig != null && distConfig.enabled) {
                val currentVal = completions.filter { it.habitId == habit.id && it.day == today }.sumOf { it.value }
                if (currentVal < habit.target) {
                    val doses = if (distConfig.customTimes.isNotEmpty()) {
                        distConfig.customTimes
                    } else {
                        com.chiraglabs.meru.data.calculateDistributedTimes(
                            startMinutes = distConfig.startMinutes,
                            endMinutes = distConfig.endMinutes,
                            targetCount = habit.target.toInt(),
                            customIntervalMinutes = distConfig.intervalMinutes,
                        )
                    }
                    for ((idx, minOfDay) in doses.withIndex()) {
                        val fireAt = today + minOfDay * 60_000L
                        if (fireAt > now) {
                            add(HabitAlarmSpec(habitId = habit.id, stepIndex = null, distributedIndex = idx, fireAt = fireAt))
                        }
                    }
                    times.at[habit.id]?.takeIf { it !in doses && today + it * 60_000L > now }
                        ?.let { add(HabitAlarmSpec(habitId = habit.id, fireAt = today + it * 60_000L)) }
                }
            } else {
                // 2. Standard single habit-level reminder
                val minute = times.at[habit.id]
                    ?: habit.reminderMinutes?.takeIf { it >= 0 }?.let { (it + (times.shift[habit.id] ?: 0)).coerceIn(0, 24 * 60 - 1) }
                if (minute != null) {
                    val isDue = if (habit.isAccumulating) true else Schedule.isDue(habit, completions, today)
                    if (isDue) {
                        val fireAt = today + minute * 60_000L
                        if (fireAt > now) {
                            add(HabitAlarmSpec(habitId = habit.id, stepIndex = null, distributedIndex = null, fireAt = fireAt))
                        }
                    }
                }
            }

            // 3. Sub-task individual reminders (Check-off habits only)
            if (habit.trackingMode == com.chiraglabs.meru.data.TrackingMode.DONE.ordinal) {
                val steps = com.chiraglabs.meru.data.decodeSteps(habit.stepsJson, forDay = today)
                for ((idx, step) in steps.withIndex()) {
                    if (!step.appliesOn(today)) continue
                    val stepMinutes = step.reminderMinutes ?: continue
                    if (!step.done && stepMinutes in 0..1439) {
                        val fireAt = today + stepMinutes * 60_000L
                        if (fireAt > now) {
                            add(HabitAlarmSpec(habitId = habit.id, stepIndex = idx, distributedIndex = null, fireAt = fireAt))
                        }
                    }
                }
            }
        }
    }

    /**
     * Reminder times that already passed today while the app was not alive to
     * post them (created overdue, restored backup, device asleep past the
     * alarm). Each spec is posted once; keys are pruned by the caller when the
     * habit/step stops being overdue.
     */
    fun overdueHabitCatchUps(
        habits: List<HabitEntity>,
        completions: List<CompletionEntity>,
        today: Long,
        now: Long,
        times: DayTimes = DayTimes(),
    ): List<HabitCatchUpSpec> = buildList {
        for (habit in habits) {
            if (habit.deleted || habit.pausedAt != null || !Schedule.isScheduledOn(habit, today)) continue

            val distConfig = com.chiraglabs.meru.data.decodeDistributedReminders(habit.distributedReminderJson)
            val isTargetedCount = habit.trackingMode == com.chiraglabs.meru.data.TrackingMode.COUNT.ordinal &&
                habit.countBehavior == com.chiraglabs.meru.data.CountBehavior.TARGETED.ordinal
            val isMinutes = habit.trackingMode == com.chiraglabs.meru.data.TrackingMode.MINUTES.ordinal
            val isPaced = (isTargetedCount || isMinutes) && distConfig?.enabled == true

            // A planned time that passed is not rung late: the plan has moved on.
            val mainMinutes = habit.reminderMinutes.takeIf { habit.id !in times.at }
            if (!isPaced && mainMinutes != null && mainMinutes >= 0) {
                val fireAt = today + (mainMinutes + (times.shift[habit.id] ?: 0)).coerceIn(0, 24 * 60 - 1) * 60_000L
                if (fireAt <= now && shouldPostAtFireTime(habit, completions, today)) {
                    add(HabitCatchUpSpec(habit))
                }
            }

            if (habit.trackingMode == com.chiraglabs.meru.data.TrackingMode.DONE.ordinal) {
                val steps = com.chiraglabs.meru.data.decodeSteps(habit.stepsJson, forDay = today)
                for ((idx, step) in steps.withIndex()) {
                    val minutes = step.reminderMinutes ?: continue
                    if (minutes !in 0..1439 || step.done || !step.appliesOn(today)) continue
                    if (today + minutes * 60_000L > now) continue
                    add(HabitCatchUpSpec(habit, idx))
                }
            }
        }
    }

    /**
     * Whether a task deadline reminder that just fired should still post.
     * Skips completed, deleted, or unscheduled tasks.
     */
    fun shouldPostTaskAtFireTime(task: com.chiraglabs.meru.data.TaskEntity?): Boolean {
        if (task == null) return false
        if (task.done) return false
        if (!task.reminderEnabled) return false
        if (task.dueAt == null) return false
        return true
    }

    /**
     * The fire instant for a task deadline, or null when the task has no
     * armed reminder (done, reminder off, no due date).
     */
    fun taskFireAt(
        task: com.chiraglabs.meru.data.TaskEntity,
        zoneId: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): Long? {
        if (task.done || !task.reminderEnabled || task.dueAt == null) return null
        return if (task.allDay) {
            // 9:00 AM on the due date
            val date = java.time.Instant.ofEpochMilli(task.dueAt).atZone(zoneId).toLocalDate()
            date.atTime(9, 0).atZone(zoneId).toInstant().toEpochMilli()
        } else {
            task.dueAt - (task.remindBefore ?: 0).coerceIn(0, 24 * 60) * 60_000L
        }
    }

    /** When it rings for the time it's planned at, or null. */
    fun taskPlannedAt(
        task: com.chiraglabs.meru.data.TaskEntity,
        zoneId: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): Long? {
        if (task.done || !task.plannedRemind || task.plannedDay == null || task.plannedMinute == null) return null
        return java.time.LocalDate.ofEpochDay(task.plannedDay).atTime(task.plannedMinute / 60, task.plannedMinute % 60).atZone(zoneId).toInstant().toEpochMilli()
    }

    /** An alarm for a planned time went off: it's still planned for now, though Android may be late with it. */
    fun shouldPostPlannedTask(
        task: com.chiraglabs.meru.data.TaskEntity?,
        now: Long,
        zoneId: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): Boolean = task?.let { taskPlannedAt(it, zoneId) }?.let { now - it in -60_000L..60 * 60_000L } == true

    /**
     * Finds the alarms to schedule for upcoming deadlines and planned times. At the same minute it rings once.
     */
    fun taskAlarmsForToday(
        tasks: List<com.chiraglabs.meru.data.TaskEntity>,
        now: Long,
        zoneId: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): List<TaskAlarmSpec> = buildList {
        for (task in tasks) {
            val due = taskFireAt(task, zoneId)?.takeIf { it > now }
            val planned = taskPlannedAt(task, zoneId)?.takeIf { it > now && it != due }
            if (due != null) add(TaskAlarmSpec(taskId = task.id, fireAt = due))
            if (planned != null) add(TaskAlarmSpec(taskId = task.id, fireAt = planned, planned = true))
        }
    }
}
