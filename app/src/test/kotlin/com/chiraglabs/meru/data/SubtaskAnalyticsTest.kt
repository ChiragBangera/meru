package com.chiraglabs.meru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtaskAnalyticsTest {

    @Test
    fun `returns null if habit has no subtasks`() {
        val habit = HabitEntity(
            id = 1L,
            title = "Meditation",
            stepsJson = "",
        )
        val result = SubtaskAnalyticsCalculator.analyze(habit, emptyList())
        assertNull(result)
    }

    @Test
    fun `analyzes subtask completion rates and miss patterns`() {
        val today = Schedule.startOfDayMillis(System.currentTimeMillis())
        val yesterday = today - 86_400_000L

        val steps = listOf(
            HabitStep(title = "Cleanser", done = false),
            HabitStep(title = "Moisturizer", done = false),
            HabitStep(title = "Sunscreen", done = false),
        )

        val habit = HabitEntity(
            id = 10L,
            title = "Morning Skincare",
            icon = "sun",
            stepsJson = encodeSteps(steps),
            frequencyMode = FrequencyMode.DAILY.ordinal,
        )

        // Session logs: Cleanser done today and yesterday at 8:15 AM
        val session1 = EffortSessionEntity(
            habitId = 10L,
            habitTitle = "Morning Skincare",
            habitIcon = "sun",
            startedAt = yesterday + (8 * 3600_000L + 15 * 60_000L),
            endedAt = yesterday + (8 * 3600_000L + 16 * 60_000L),
            minutes = 0.0,
            day = yesterday,
            note = "Step: Cleanser",
        )
        val session2 = EffortSessionEntity(
            habitId = 10L,
            habitTitle = "Morning Skincare",
            habitIcon = "sun",
            startedAt = today + (8 * 3600_000L + 15 * 60_000L),
            endedAt = today + (8 * 3600_000L + 16 * 60_000L),
            minutes = 0.0,
            day = today,
            note = "Step: Cleanser",
        )
        // Moisturizer done only today
        val session3 = EffortSessionEntity(
            habitId = 10L,
            habitTitle = "Morning Skincare",
            habitIcon = "sun",
            startedAt = today + (8 * 3600_000L + 30 * 60_000L),
            endedAt = today + (8 * 3600_000L + 31 * 60_000L),
            minutes = 0.0,
            day = today,
            note = "Step: Moisturizer",
        )

        val result = SubtaskAnalyticsCalculator.analyze(
            habit = habit,
            sessions = listOf(session1, session2, session3),
            today = today,
            lookbackDays = 7,
        )

        assertNotNull(result)
        assertEquals(3, result!!.subtaskMetrics.size)

        // Cleanser
        val cleanser = result.subtaskMetrics.first { it.stepTitle == "Cleanser" }
        assertEquals(2, cleanser.completedCount)
        assertEquals(5, cleanser.missCount)
        assertEquals(8, cleanser.typicalHour)
        assertTrue(cleanser.typicalHourFormatted!!.contains("8:15"))

        // Sunscreen (0 completed)
        val sunscreen = result.subtaskMetrics.first { it.stepTitle == "Sunscreen" }
        assertEquals(0, sunscreen.completedCount)
        assertEquals(7, sunscreen.missCount)
        assertNull(sunscreen.typicalHour)

        // Overall rate & peak window
        assertTrue(result.overallCompletionRate > 0f)
        assertTrue(result.peakActivityWindow.contains("Morning"))
    }

    @Test
    fun `recommends bedtime reminder for evening skincare and routines`() {
        val steps = listOf(
            HabitStep(title = "Night Serum", done = false),
        )
        val habit = HabitEntity(
            id = 20L,
            title = "Night Skincare",
            icon = "moon",
            stepsJson = encodeSteps(steps),
            frequencyMode = FrequencyMode.DAILY.ordinal,
        )

        val result = SubtaskAnalyticsCalculator.analyze(
            habit = habit,
            sessions = emptyList(),
            lookbackDays = 7,
        )

        assertNotNull(result)
        val rec = result!!.subtaskMetrics.first().recommendation
        assertTrue(rec.contains("bedtime") || rec.contains("night") || rec.contains("evening") || rec.contains("wind-down"))
    }
}
