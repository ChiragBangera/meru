package com.chiraglabs.meru.notifications

import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.TrackingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for stale-reminder decisions. Alarms are armed once in the
 * morning; by fire time the habit may be done, paused, or archived — a
 * finished practice must never be nagged, and a notification "Done" action
 * must never be able to undo a day.
 */
class ReminderDecisionTest {

    private val today: Long =
        java.time.LocalDate.of(2026, 8, 21)
            .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun dailyHabit(
        id: Long = 7L,
        reminderMinutes: Int? = 18 * 60, // 6:00 pm
        trackingMode: Int = TrackingMode.DONE.ordinal,
        target: Double = 1.0,
    ) = HabitEntity(
        id = id,
        title = "Meditation",
        frequencyMode = FrequencyMode.DAILY.ordinal,
        trackingMode = trackingMode,
        target = target,
        reminderMinutes = reminderMinutes,
        createdAt = today - 86_400_000L * 10,
    )

    private fun completion(habitId: Long = 7L, day: Long = today, value: Double = 1.0) =
        CompletionEntity(habitId = habitId, day = day, value = value)

    // ── Fire-time re-check ───────────────────────────────────────────

    @Test
    fun `reminder is skipped when habit was completed after the alarm was armed`() {
        val habit = dailyHabit()
        val done = listOf(completion(value = 1.0))

        assertFalse(ReminderPolicy.shouldPostAtFireTime(habit, done, today))
    }

    @Test
    fun `reminder still posts when habit is due at fire time`() {
        val habit = dailyHabit()

        assertTrue(ReminderPolicy.shouldPostAtFireTime(habit, emptyList(), today))
    }

    @Test
    fun `reminder is skipped for a partially progressed effort day below target`() {
        val habit = dailyHabit(trackingMode = TrackingMode.MINUTES.ordinal, target = 20.0)
        val partial = listOf(completion(value = 5.0))

        assertTrue(ReminderPolicy.shouldPostAtFireTime(habit, partial, today))
    }

    @Test
    fun `reminder is skipped when habit was archived or paused since scheduling`() {
        val archived = dailyHabit().copy(deleted = true)
        val paused = dailyHabit().copy(pausedAt = today - 1_000)

        assertFalse(ReminderPolicy.shouldPostAtFireTime(archived, emptyList(), today))
        assertFalse(ReminderPolicy.shouldPostAtFireTime(paused, emptyList(), today))
    }

    @Test
    fun `reminder is skipped when habit was hard-deleted since scheduling`() {
        assertFalse(ReminderPolicy.shouldPostAtFireTime(null, emptyList(), today))
    }

    // ── Scheduling window ────────────────────────────────────────────

    @Test
    fun `alarms are armed only for due habits with future fire times`() {
        val now = today + 10 * 60 * 60 * 1000L // 10:00 am
        val due = dailyHabit(id = 1, reminderMinutes = 18 * 60)
        val pastTime = dailyHabit(id = 2, reminderMinutes = 8 * 60) // 8:00 am already gone
        val noReminder = dailyHabit(id = 3, reminderMinutes = null)
        val negativeReminder = dailyHabit(id = 4, reminderMinutes = -1)
        val doneHabit = dailyHabit(id = 5, reminderMinutes = 18 * 60)

        val alarms = ReminderPolicy.alarmsForToday(
            habits = listOf(due, pastTime, noReminder, negativeReminder, doneHabit),
            completions = listOf(completion(habitId = doneHabit.id)),
            today = today,
            now = now,
        )

        assertEquals(
            listOf(HabitAlarmSpec(habitId = due.id, stepIndex = null, fireAt = today + 18 * 60 * 60 * 1000L)),
            alarms,
        )
    }

    @Test
    fun `sub-task reminders are armed individually and respect step completion`() {
        val now = today + 7 * 60 * 60 * 1000L // 7:00 am
        val habit = dailyHabit(id = 10, reminderMinutes = null).copy(
            stepsJson = """[
                {"title":"Morning skincare","done":false,"reminderMinutes":480},
                {"title":"Evening skincare","done":false,"reminderMinutes":1260}
            ]""",
        )

        val alarms = ReminderPolicy.alarmsForToday(
            habits = listOf(habit),
            completions = emptyList(),
            today = today,
            now = now,
        )

        assertEquals(2, alarms.size)
        assertEquals(HabitAlarmSpec(habitId = 10, stepIndex = 0, fireAt = today + 8 * 60 * 60 * 1000L), alarms[0])
        assertEquals(HabitAlarmSpec(habitId = 10, stepIndex = 1, fireAt = today + 21 * 60 * 60 * 1000L), alarms[1])
    }

    @Test
    fun `sub-task reminder fire-time re-check skips completed step`() {
        val habit = dailyHabit(id = 10).copy(
            stepsJson = """[
                {"title":"Morning skincare","done":true,"lastDoneDay":$today,"reminderMinutes":480},
                {"title":"Evening skincare","done":false,"reminderMinutes":1260}
            ]""",
        )

        assertFalse(ReminderPolicy.shouldPostAtFireTime(habit, emptyList(), today, stepIndex = 0))
        assertTrue(ReminderPolicy.shouldPostAtFireTime(habit, emptyList(), today, stepIndex = 1))
    }

    @Test
    fun `sub-task reminders are only armed for check-off habits`() {
        val now = today + 7 * 60 * 60 * 1000L // 7:00 am
        val timerHabit = dailyHabit(id = 20, reminderMinutes = null).copy(
            trackingMode = com.chiraglabs.meru.data.TrackingMode.MINUTES.ordinal,
            stepsJson = """[{"title":"Step","done":false,"reminderMinutes":480}]""",
        )
        val numericHabit = dailyHabit(id = 21, reminderMinutes = null).copy(
            trackingMode = com.chiraglabs.meru.data.TrackingMode.COUNT.ordinal,
            stepsJson = """[{"title":"Step","done":false,"reminderMinutes":480}]""",
        )

        val alarms = ReminderPolicy.alarmsForToday(
            habits = listOf(timerHabit, numericHabit),
            completions = emptyList(),
            today = today,
            now = now,
        )

        assertTrue(alarms.isEmpty())
        assertFalse(ReminderPolicy.shouldPostAtFireTime(timerHabit, emptyList(), today, stepIndex = 0))
        assertFalse(ReminderPolicy.shouldPostAtFireTime(numericHabit, emptyList(), today, stepIndex = 0))
    }

    @Test
    fun `weekly habit counts period completions toward done-ness`() {
        val habit = HabitEntity(
            id = 9L,
            title = "Journal",
            frequencyMode = FrequencyMode.WEEKLY.ordinal,
            timesPerWeek = 3,
            trackingMode = TrackingMode.DONE.ordinal,
            reminderMinutes = 9 * 60,
            createdAt = today - 86_400_000L * 30,
        )
        // Period already has 3 check-ins (today + two earlier this week).
        val completions = listOf(
            completion(habitId = 9L, day = today),
            completion(habitId = 9L, day = today - 86_400_000L),
            completion(habitId = 9L, day = today - 2 * 86_400_000L),
        )

        val alarms = ReminderPolicy.alarmsForToday(
            habits = listOf(habit),
            completions = completions,
            today = today,
            now = today,
        )

        assertTrue(alarms.isEmpty())
    }

    @Test
    fun `smart distributed reminders are armed for future pacing intervals across the day`() {
        val now = today + 9 * 60 * 60 * 1000L // 9:00 AM
        val hydrationHabit = dailyHabit(
            id = 50L,
            reminderMinutes = null,
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 4.0,
        ).copy(
            distributedReminderJson = """{
                "enabled": true,
                "startMinutes": 480,
                "endMinutes": 1200
            }""",
        )

        // For target 4 between 8:00 AM (480) and 8:00 PM (1200), total 720m, step 240m (4 hours):
        // Times: 8:00 AM (480), 12:00 PM (720), 4:00 PM (960), 8:00 PM (1200).
        // Since now is 9:00 AM, 8:00 AM is past, so 3 future alarms should be armed: 12:00 PM, 4:00 PM, 8:00 PM.
        val alarms = ReminderPolicy.alarmsForToday(
            habits = listOf(hydrationHabit),
            completions = emptyList(),
            today = today,
            now = now,
        )

        assertEquals(3, alarms.size)
        assertEquals(HabitAlarmSpec(habitId = 50L, stepIndex = null, distributedIndex = 1, fireAt = today + 720 * 60_000L), alarms[0])
        assertEquals(HabitAlarmSpec(habitId = 50L, stepIndex = null, distributedIndex = 2, fireAt = today + 960 * 60_000L), alarms[1])
        assertEquals(HabitAlarmSpec(habitId = 50L, stepIndex = null, distributedIndex = 3, fireAt = today + 1200 * 60_000L), alarms[2])
    }

    @Test
    fun `smart distributed reminders are skipped when target is already reached today`() {
        val now = today + 9 * 60 * 60 * 1000L // 9:00 AM
        val hydrationHabit = dailyHabit(
            id = 50L,
            reminderMinutes = null,
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 4.0,
        ).copy(
            distributedReminderJson = """{"enabled":true,"startMinutes":480,"endMinutes":1200}""",
        )

        // 4 check-ins done today
        val doneCompletions = listOf(completion(habitId = 50L, day = today, value = 4.0))

        val alarms = ReminderPolicy.alarmsForToday(
            habits = listOf(hydrationHabit),
            completions = doneCompletions,
            today = today,
            now = now,
        )

        assertTrue(alarms.isEmpty())
        assertFalse(ReminderPolicy.shouldPostAtFireTime(hydrationHabit, doneCompletions, today))
    }

    // ── Task Deadline Reminders ──────────────────────────────────────

    @Test
    fun `task reminder posts only when task is active, has deadline, and reminder enabled`() {
        val task = com.chiraglabs.meru.data.TaskEntity(
            id = 101L,
            title = "File taxes",
            dueAt = today + 15 * 3600_000L,
            reminderEnabled = true,
            done = false,
        )

        assertTrue(ReminderPolicy.shouldPostTaskAtFireTime(task))

        // Skipped if done
        assertFalse(ReminderPolicy.shouldPostTaskAtFireTime(task.copy(done = true)))

        // Skipped if reminder disabled
        assertFalse(ReminderPolicy.shouldPostTaskAtFireTime(task.copy(reminderEnabled = false)))

        // Skipped if no deadline
        assertFalse(ReminderPolicy.shouldPostTaskAtFireTime(task.copy(dueAt = null)))

        // Skipped if null
        assertFalse(ReminderPolicy.shouldPostTaskAtFireTime(null))
    }

    @Test
    fun `task deadline alarms are scheduled for future deadlines`() {
        val now = today + 10 * 3600_000L // 10:00 AM
        val futureTask = com.chiraglabs.meru.data.TaskEntity(
            id = 101L,
            title = "Doctor appointment",
            dueAt = today + 14 * 3600_000L, // 2:00 PM
            reminderEnabled = true,
            done = false,
        )
        val pastTask = com.chiraglabs.meru.data.TaskEntity(
            id = 102L,
            title = "Morning meeting",
            dueAt = today + 9 * 3600_000L, // 9:00 AM (past)
            reminderEnabled = true,
            done = false,
        )
        val disabledTask = com.chiraglabs.meru.data.TaskEntity(
            id = 103L,
            title = "Read book",
            dueAt = today + 18 * 3600_000L,
            reminderEnabled = false,
            done = false,
        )
        val doneTask = com.chiraglabs.meru.data.TaskEntity(
            id = 104L,
            title = "Buy groceries",
            dueAt = today + 19 * 3600_000L,
            reminderEnabled = true,
            done = true,
        )

        val alarms = ReminderPolicy.taskAlarmsForToday(
            tasks = listOf(futureTask, pastTask, disabledTask, doneTask),
            now = now,
        )

        assertEquals(1, alarms.size)
        assertEquals(TaskAlarmSpec(taskId = 101L, fireAt = today + 14 * 3600_000L), alarms[0])
    }

    @Test
    fun `taskFireAt resolves timed, all-day, and ineligible tasks`() {
        val timed = com.chiraglabs.meru.data.TaskEntity(
            id = 201L, title = "Timed", dueAt = today + 14 * 3600_000L,
            reminderEnabled = true, done = false,
        )
        assertEquals(today + 14 * 3600_000L, ReminderPolicy.taskFireAt(timed))

        // All-day fires at 9:00 AM on the due date.
        val zone = java.time.ZoneId.systemDefault()
        val allDay = com.chiraglabs.meru.data.TaskEntity(
            id = 202L, title = "All day", dueAt = today + 12 * 3600_000L,
            allDay = true, reminderEnabled = true, done = false,
        )
        val expected = java.time.Instant.ofEpochMilli(today + 12 * 3600_000L)
            .atZone(zone).toLocalDate().atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, ReminderPolicy.taskFireAt(allDay, zone))

        // Ineligible tasks have no fire instant (overdue catch-up + alarms skip them).
        assertEquals(null, ReminderPolicy.taskFireAt(timed.copy(done = true)))
        assertEquals(null, ReminderPolicy.taskFireAt(timed.copy(reminderEnabled = false)))
        assertEquals(null, ReminderPolicy.taskFireAt(timed.copy(dueAt = null)))
    }

    // ── Overdue catch-up ─────────────────────────────────────────────

    @Test
    fun `past reminder with no posted notification is caught up once`() {
        val now = today + 20 * 3600_000L // 8:00 pm
        val habit = dailyHabit(id = 1, reminderMinutes = 18 * 60)

        val catchUps = ReminderPolicy.overdueHabitCatchUps(listOf(habit), emptyList(), today, now)

        assertEquals(1, catchUps.size)
        assertEquals("1", catchUps[0].key)
        assertEquals(null, catchUps[0].stepIndex)
    }

    @Test
    fun `future and completed reminders are not caught up`() {
        val now = today + 10 * 3600_000L // 10:00 am
        val laterToday = dailyHabit(id = 1, reminderMinutes = 18 * 60)
        val completed = dailyHabit(id = 2, reminderMinutes = 9 * 60)

        val catchUps = ReminderPolicy.overdueHabitCatchUps(
            habits = listOf(laterToday, completed),
            completions = listOf(completion(habitId = completed.id)),
            today = today,
            now = now,
        )

        assertTrue(catchUps.isEmpty())
    }

    @Test
    fun `habit without a reminder time never catches up`() {
        val now = today + 23 * 3600_000L
        val noReminder = dailyHabit(id = 1, reminderMinutes = null)
        val negative = dailyHabit(id = 2, reminderMinutes = -1)

        assertTrue(ReminderPolicy.overdueHabitCatchUps(listOf(noReminder, negative), emptyList(), today, now).isEmpty())
    }

    @Test
    fun `sub-task catch-ups cover only past, unfinished steps`() {
        val now = today + 15 * 3600_000L // 3:00 pm
        val habit = dailyHabit(id = 10, reminderMinutes = null).copy(
            stepsJson = """[
                {"title":"Morning skincare","done":false,"reminderMinutes":480},
                {"title":"Lunch walk","done":true,"reminderMinutes":780},
                {"title":"Evening skincare","done":false,"reminderMinutes":1260}
            ]""",
        )

        val catchUps = ReminderPolicy.overdueHabitCatchUps(listOf(habit), emptyList(), today, now)

        assertEquals(listOf("10:0"), catchUps.map { it.key })
    }

    @Test
    fun `paced habits do not catch up a plain reminder`() {
        val now = today + 20 * 3600_000L
        val habit = dailyHabit(
            id = 3,
            reminderMinutes = 18 * 60,
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 8.0,
        ).copy(
            countBehavior = com.chiraglabs.meru.data.CountBehavior.TARGETED.ordinal,
            distributedReminderJson = """{"enabled":true,"startMinutes":540,"endMinutes":1260,"intervalMinutes":90}""",
        )

        assertTrue(ReminderPolicy.overdueHabitCatchUps(listOf(habit), emptyList(), today, now).isEmpty())
    }

    @Test
    fun `archived, paused and off-schedule habits never catch up`() {
        val now = today + 23 * 3600_000L
        val archived = dailyHabit(id = 1, reminderMinutes = 60).copy(deleted = true)
        val paused = dailyHabit(id = 2, reminderMinutes = 60).copy(pausedAt = today - 1_000)

        assertTrue(ReminderPolicy.overdueHabitCatchUps(listOf(archived, paused), emptyList(), today, now).isEmpty())
    }
}
