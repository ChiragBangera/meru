package com.chiraglabs.meru.meru

import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.NUDGE_NORMAL
import com.chiraglabs.meru.data.NUDGE_QUIET
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.calculateDistributedTimes
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.data.decodeDistributedReminders
import com.chiraglabs.meru.data.decodeSteps

/**
 * Setup 2 · Hand over (0.2 board): every reminder the app sends today, as the
 * board lists them. Habits in day order, the first three on their own rows
 * and the rest together; then task due times, then the morning and evening
 * summaries. Switching a row off makes it Quiet: on the card, never a peek.
 */
object MeruHandover {

    data class Row(
        val key: String,
        val title: String,
        val line: String,
        val count: Int,
        val habitIds: List<Long> = emptyList(),
        val taskIds: List<Long> = emptyList(),
        /** Starts on: everything listed reminds today, so it's handed over unless switched off. */
        val on: Boolean = true,
        /** A dot in each habit's hue on the board; the grouped row and tasks have none. */
        val colorKey: String? = null,
        val habitId: Long = 0L,
    )

    data class Plan(val habits: List<Row>, val tasks: Row?, val summaries: Row) {
        /** "These send up to 21 notifications on a full day." */
        val total: Int get() = habits.sumOf { it.count } + (tasks?.count ?: 0) + summaries.count
        val rows: List<Row> get() = habits + listOfNotNull(tasks) + summaries
    }

    const val TASKS = "tasks"
    const val SUMMARIES = "summaries"

    /** One habit's reminders on a full day: how many, when the first comes, and the row's line. */
    private data class Sends(val habit: HabitEntity, val count: Int, val first: Int, val line: String)

    /**
     * [summaries] is how many of the overdue digest, the morning check-in and
     * the evening plan are switched on today; [summariesOn] whether Meru's
     * morning and evening peeks are.
     */
    fun build(
        habits: List<HabitEntity>,
        tasks: List<TaskEntity>,
        moments: List<MomentEntity>,
        today: Long,
        summaries: Int,
        summariesOn: Boolean,
        is24: Boolean,
    ): Plan {
        val live = habits.filter { !it.deleted && it.pausedAt == null }
        val sends = live.mapNotNull { sendsOf(it, live, moments, is24) }.sortedWith(compareBy({ it.first }, { it.habit.sortOrder }))
        // Habits that send several (paced, step alerts) keep a row each; single
        // reminders fill the rows left of four, and the rest share one row.
        val rows = if (sends.size <= 4) {
            sends.map(::single)
        } else {
            val many = sends.filter { it.count > 1 }
            val ones = sends.filter { it.count == 1 }
            val shown = ones.take((3 - many.size).coerceAtLeast(0))
            val rest = ones - shown.toSet()
            val own = sends.filter { it in many || it in shown }.map(::single)
            if (rest.isEmpty()) own else own + Row(
                key = "group",
                title = names(rest.map { it.habit.title }, max = 4),
                line = if (rest.size == 1) rest.single().line else "one each",
                count = rest.size,
                habitIds = rest.map { it.habit.id },
            )
        }

        val tomorrow = today + DAY_MS
        val withReminder = tasks.filter { !it.done && it.reminderEnabled && it.dueAt != null }
        val dueToday = withReminder.filter { it.dueAt!! in today until tomorrow }.sortedBy { it.dueAt }
        val taskRow = if (withReminder.isEmpty()) null else Row(
            key = TASKS,
            title = "Task due times",
            line = if (dueToday.isEmpty()) "None due today" else names(dueToday.map { it.title }, max = 2),
            count = dueToday.size,
            taskIds = withReminder.map { it.id },
        )

        val summaryRow = Row(
            key = SUMMARIES,
            title = "Overdue, check-in, evening plan",
            line = "fold into the morning and evening peeks",
            count = summaries,
            on = summariesOn,
        )
        return Plan(rows, taskRow, summaryRow)
    }

    /**
     * What Start Meru writes: each habit and task in a switched-off row goes
     * Quiet; one switched back on goes Normal, and a Firm one stays Firm.
     * Only changes are returned.
     */
    fun nudges(plan: Plan, on: Map<String, Boolean>, habits: List<HabitEntity>, tasks: List<TaskEntity>): Pair<Map<Long, Int>, Map<Long, Int>> {
        val habitNudge = habits.associate { it.id to it.nudge }
        val taskNudge = tasks.associate { it.id to it.nudge }
        fun target(current: Int, rowOn: Boolean) = when {
            !rowOn -> NUDGE_QUIET
            current == NUDGE_QUIET -> NUDGE_NORMAL
            else -> current
        }
        val h = HashMap<Long, Int>()
        val t = HashMap<Long, Int>()
        for (row in plan.habits + listOfNotNull(plan.tasks)) {
            val rowOn = on[row.key] ?: row.on
            for (id in row.habitIds) {
                val cur = habitNudge[id] ?: continue
                val next = target(cur, rowOn)
                if (next != cur) h[id] = next
            }
            for (id in row.taskIds) {
                val cur = taskNudge[id] ?: continue
                val next = target(cur, rowOn).coerceAtMost(NUDGE_NORMAL)
                if (next != cur) t[id] = next
            }
        }
        return h to t
    }

    private fun single(s: Sends) = Row(
        key = "h:${s.habit.id}",
        title = s.habit.title,
        line = s.line,
        count = s.count,
        habitIds = listOf(s.habit.id),
        colorKey = s.habit.colorKey,
        habitId = s.habit.id,
    )

    private fun sendsOf(h: HabitEntity, others: List<HabitEntity>, moments: List<MomentEntity>, is24: Boolean): Sends? {
        val dist = decodeDistributedReminders(h.distributedReminderJson)
        val pacedCount = h.trackingMode == TrackingMode.COUNT.ordinal && !h.isAccumulating
        val pacedTime = h.trackingMode == TrackingMode.MINUTES.ordinal
        val paceTimes = if ((pacedCount || pacedTime) && dist?.enabled == true) {
            dist.customTimes.distinct().sorted().ifEmpty {
                calculateDistributedTimes(dist.startMinutes, dist.endMinutes, h.target.toInt(), dist.intervalMinutes)
            }
        } else {
            emptyList()
        }
        val main = h.reminderMinutes?.takeIf { paceTimes.isEmpty() && it in 0 until DAY_MINUTES }
        val stepTimes = if (h.trackingMode == TrackingMode.DONE.ordinal) {
            decodeSteps(h.stepsJson).mapNotNull { it.reminderMinutes?.takeIf { m -> m in 0 until DAY_MINUTES } }
        } else {
            emptyList()
        }
        val count = paceTimes.size + (if (main != null) 1 else 0) + stepTimes.size
        if (count == 0) return null
        val first = (paceTimes + listOfNotNull(main) + stepTimes).min()
        val stepWords = when (stepTimes.size) {
            0 -> null
            1 -> "1 step alert"
            else -> "${stepTimes.size} step alerts"
        }
        val line = when {
            paceTimes.isNotEmpty() -> "paced, ${paceTimes.size} " + if (pacedTime) "sessions" else "doses"
            main != null -> listOfNotNull(anchor(h, others, moments, main, is24), stepWords).joinToString(" · ")
            else -> stepWords.orEmpty()
        }
        return Sends(h, count, first, line)
    }

    /** "after coffee", "before bedtime", "after Meditate", "at 7:00". */
    private fun anchor(h: HabitEntity, others: List<HabitEntity>, moments: List<MomentEntity>, minute: Int, is24: Boolean): String =
        when (h.planKind) {
            PlanKind.MOMENT.ordinal -> moments.firstOrNull { it.id == h.momentId }?.let {
                (if ((h.planMinute ?: 0) < 0) "before " else "after ") + it.name.lowercase()
            } ?: ("at " + clockWords(minute, is24))
            PlanKind.AFTER_HABIT.ordinal -> others.firstOrNull { it.id == h.afterHabitId }?.let { "after ${it.title}" }
                ?: ("at " + clockWords(minute, is24))
            else -> "at " + clockWords(minute, is24)
        }

    /** "Stretch, Deep work, Read, Sunset"; past [max] names, "and 3 more". */
    private fun names(titles: List<String>, max: Int): String =
        if (titles.size <= max) titles.joinToString(", ")
        else titles.take(max - 1).joinToString(", ") + " and ${titles.size - (max - 1)} more"

    private const val DAY_MINUTES = 24 * 60
    private const val DAY_MS = 24 * 60 * 60_000L
}
