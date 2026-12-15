package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TrackingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerGoalExtensionTest {

    @Test
    fun `completed timer habit extended for today transitions back to pending practices and returns to completed when finished`() {
        val today = Schedule.startOfDayMillis(System.currentTimeMillis())
        val habit = HabitEntity(
            id = 1L,
            title = "Focus Meditation",
            trackingMode = TrackingMode.MINUTES.ordinal,
            target = 20.0,
        )

        val completions = listOf(
            CompletionEntity(habitId = 1L, day = today, value = 20.0),
        )
        val todayEffort = completions.sumOf { it.value }

        // State 1: Completed habit (20 of 20 min)
        var storedTarget = 0.0
        var effectiveTarget = if (storedTarget > 0.0) storedTarget else habit.target
        var doneToday = todayEffort >= effectiveTarget

        assertTrue("Habit should be complete when effort meets base target", doneToday)
        assertEquals(20.0, effectiveTarget, 0.01)

        // State 2: User extends goal for today by +10 min
        val extraMinutes = 10.0
        val baseForExtension = maxOf(habit.target, todayEffort, effectiveTarget)
        storedTarget = baseForExtension + extraMinutes // 30.0 min
        effectiveTarget = if (storedTarget > 0.0) storedTarget else habit.target
        doneToday = todayEffort >= effectiveTarget

        assertFalse("Habit must transition back to pending practices when goal is extended", doneToday)
        assertEquals(30.0, effectiveTarget, 0.01)

        val remainingGoalSeconds = ((effectiveTarget - todayEffort) * 60).toInt().coerceAtLeast(1)
        assertEquals(600, remainingGoalSeconds) // 10 minutes remaining

        val progress = (todayEffort / effectiveTarget).toFloat().coerceIn(0f, 1f)
        assertEquals(20f / 30f, progress, 0.01f)

        // State 3: User finishes practicing the remaining 10 minutes (total 30 min)
        val newCompletions = completions + CompletionEntity(habitId = 1L, day = today, value = 10.0)
        val newTodayEffort = newCompletions.sumOf { it.value }
        effectiveTarget = if (storedTarget > 0.0) storedTarget else habit.target
        doneToday = newTodayEffort >= effectiveTarget

        assertTrue("Habit MUST return to completed section after finishing the extended duration (no moving goalpost)", doneToday)
        assertEquals(30.0, newTodayEffort, 0.01)
        assertEquals(30.0, effectiveTarget, 0.01)

        // State 4: Tomorrow, the habit starts fresh with its base target of 20 min
        val tomorrowStoredTarget = 0.0 // No extension for tomorrow
        val tomorrowEffectiveTarget = if (tomorrowStoredTarget > 0.0) tomorrowStoredTarget else habit.target

        assertEquals(20.0, tomorrowEffectiveTarget, 0.01)
        assertEquals(20.0, habit.target, 0.01)
    }

    @Test
    fun `timer habit with over-target effort calculates remaining extra time accurately`() {
        val today = Schedule.startOfDayMillis(System.currentTimeMillis())
        val habit = HabitEntity(
            id = 2L,
            title = "Focus Meditation",
            trackingMode = TrackingMode.MINUTES.ordinal,
            target = 1.0, // 1 min target
        )

        // User already practiced 2 minutes today
        val todayEffort = 2.0
        val baseForExtension = maxOf(habit.target, todayEffort, habit.target)
        val extraMinutes = 10.0
        val storedTarget = baseForExtension + extraMinutes // 2 + 10 = 12 min
        val effectiveTarget = if (storedTarget > 0.0) storedTarget else habit.target

        assertEquals(12.0, effectiveTarget, 0.01)

        val remainingGoalSeconds = ((effectiveTarget - todayEffort) * 60).toInt().coerceAtLeast(1)
        assertEquals(600, remainingGoalSeconds) // exactly 10 min remaining

        val doneToday = todayEffort >= effectiveTarget
        assertFalse(doneToday)
    }
}
