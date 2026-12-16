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

data class TaskAlarmSpec(
    val taskId: Long,
    val fireAt: Long,
)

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

    /**
     * The alarms to arm for today: list of [HabitAlarmSpec] for every habit
     * and sub-task that has a reminder time, is still due, and whose fire time
     * is in the future relative to [now]. [shiftMinutes] moves a habit's
     * single reminder for today only: a "just today" move on the calendar
     * takes its nudge with it.
     */
    fun alarmsForToday(
        habits: List<HabitEntity>,
        completions: List<CompletionEntity>,
        today: Long,
        now: Long,
        shiftMinutes: Map<Long, Int> = emptyMap(),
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
                    val times = if (distConfig.customTimes.isNotEmpty()) {
                        distConfig.customTimes
                    } else {
                        com.chiraglabs.meru.data.calculateDistributedTimes(
                            startMinutes = distConfig.startMinutes,
                            endMinutes = distConfig.endMinutes,
                            targetCount = habit.target.toInt(),
                            customIntervalMinutes = distConfig.intervalMinutes,
                        )
                    }
                    for ((idx, minOfDay) in times.withIndex()) {
                        val fireAt = today + minOfDay * 60_000L
                        if (fireAt > now) {
                            add(HabitAlarmSpec(habitId = habit.id, stepIndex = null, distributedIndex = idx, fireAt = fireAt))
                        }
                    }
                }
            } else {
                // 2. Standard single habit-level reminder
                val mainMinutes = habit.reminderMinutes
                if (mainMinutes != null && mainMinutes >= 0) {
                    val isDue = if (habit.isAccumulating) true else Schedule.isDue(habit, completions, today)
                    if (isDue) {
                        val minute = (mainMinutes + (shiftMinutes[habit.id] ?: 0)).coerceIn(0, 24 * 60 - 1)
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
        shiftMinutes: Map<Long, Int> = emptyMap(),
    ): List<HabitCatchUpSpec> = buildList {
        for (habit in habits) {
            if (habit.deleted || habit.pausedAt != null || !Schedule.isScheduledOn(habit, today)) continue

            val distConfig = com.chiraglabs.meru.data.decodeDistributedReminders(habit.distributedReminderJson)
            val isTargetedCount = habit.trackingMode == com.chiraglabs.meru.data.TrackingMode.COUNT.ordinal &&
                habit.countBehavior == com.chiraglabs.meru.data.CountBehavior.TARGETED.ordinal
            val isMinutes = habit.trackingMode == com.chiraglabs.meru.data.TrackingMode.MINUTES.ordinal
            val isPaced = (isTargetedCount || isMinutes) && distConfig?.enabled == true

            val mainMinutes = habit.reminderMinutes
            if (!isPaced && mainMinutes != null && mainMinutes >= 0) {
                val fireAt = today + (mainMinutes + (shiftMinutes[habit.id] ?: 0)).coerceIn(0, 24 * 60 - 1) * 60_000L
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

    /**
     * Finds task deadline alarms to schedule for upcoming deadlines.
     */
    fun taskAlarmsForToday(
        tasks: List<com.chiraglabs.meru.data.TaskEntity>,
        now: Long,
        zoneId: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): List<TaskAlarmSpec> = buildList {
        for (task in tasks) {
            val fireAt = taskFireAt(task, zoneId) ?: continue
            if (fireAt > now) {
                add(TaskAlarmSpec(taskId = task.id, fireAt = fireAt))
            }
        }
    }
}
