package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.data.CountBehavior
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitLineParser
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.TrackingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitDraftTest {

    private val meditate = HabitEntity(id = 9, title = "Meditate", planKind = PlanKind.CLOCK.ordinal, planMinute = 6 * 60 + 30)
    private fun line(text: String) = HabitDraft().withLine(HabitLineParser.parse(text, listOf(9L to "Meditate")))
    private fun save(d: HabitDraft, base: HabitEntity = HabitEntity(title = "")) = d.toHabit(base, listOf(meditate))

    @Test
    fun `after another habit saves that plan with a nudge ten minutes in`() {
        val h = save(line("Read 20 min after meditate"))
        assertEquals(PlanKind.AFTER_HABIT.ordinal, h.planKind)
        assertEquals(9L, h.afterHabitId)
        assertEquals(windowStart(h, listOf(meditate))!! + 10, h.reminderMinutes)
        assertEquals(TrackingMode.MINUTES.ordinal, h.trackingMode)
        assertEquals(5.0, h.minimumAmount, 0.0)
    }

    @Test
    fun `a clock plan with no reminder stays a clock plan`() {
        val h = save(line("Run at 6 am").copy(reminder = ReminderStyle.NONE))
        assertEquals(PlanKind.CLOCK.ordinal, h.planKind)
        assertEquals(6 * 60, h.planMinute)
        assertNull(h.reminderMinutes)
    }

    @Test
    fun `any time with a nudge comes at 9 am`() {
        val h = save(HabitDraft(title = "Water", reminder = ReminderStyle.AT))
        assertEquals(PlanKind.ANYTIME.ordinal, h.planKind)
        assertEquals(9 * 60, h.reminderMinutes)
    }

    @Test
    fun `a saved habit opens as the same draft`() {
        val d = line("Drink 8 glasses of water on weekdays").copy(reminder = ReminderStyle.PACED, tagIds = setOf(3L))
        val saved = save(d).copy(id = 7)
        // Saved, a new habit takes its colour by type and its icon from its name; both are then its own.
        assertEquals(d.copy(colorKey = "ocean", icon = "hydration", iconPicked = true), HabitDraft.from(saved, setOf(3L)))
        assertTrue(saved.distributedReminderJson != null)
        assertEquals(FrequencyMode.WEEKDAYS.ordinal, saved.frequencyMode)
    }

    @Test
    fun `a running total keeps its label and drops the goal's minimum`() {
        val h = save(HabitDraft(title = "Pushups", tracking = TrackingMode.COUNT, runningTotal = true, unit = "reps", floorOn = true, minimum = 3))
        assertEquals(CountBehavior.ACCUMULATING.ordinal, h.countBehavior)
        assertEquals("reps", h.unitLabel)
        assertEquals(0.0, h.minimumAmount, 0.0)
    }

    @Test
    fun `editing keeps the colour the habit has`() {
        val base = HabitEntity(id = 4, title = "Old", colorKey = "auto")
        assertEquals("auto", save(HabitDraft.from(base, emptySet()), base).colorKey)
    }
}
