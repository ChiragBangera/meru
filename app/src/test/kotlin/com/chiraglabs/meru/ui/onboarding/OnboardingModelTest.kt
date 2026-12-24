package com.chiraglabs.meru.ui.onboarding

import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.TrackingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnboardingModelTest {

    private val med = Starters.byId("med")!!
    private val read = Starters.byId("read")!!

    @Test
    fun `eight starters as the board lists them`() {
        assertEquals(
            listOf("Meditate", "Drink water", "Read", "Journal", "Stretch", "Deep work", "Walk", "Digital sunset"),
            Starters.all.map { it.name },
        )
        assertEquals("50 min on weekdays", Starters.byId("deep")!!.line)
    }

    @Test
    fun `every starter opens on a time of its own kind of day`() {
        assertEquals(listOf(450, 420, 780, 1290, 390, 570, 1140, 1320), Starters.all.map { it.minute })
    }

    @Test
    fun `plan sentence and calendar line say the time`() {
        assertEquals("At 7:30 am, I’ll meditate for 10 minutes.", OnboardWords.sentence(med, PickPlan(450, 10), false))
        assertEquals("At 13:00, I’ll read 20 pages.", OnboardWords.sentence(read, PickPlan(780, 20), true))
        assertEquals("On weekdays at 9:30 am, I’ll do 50 minutes of deep work.", OnboardWords.sentence(Starters.byId("deep")!!, PickPlan(570, 50), false))
        assertEquals("It goes on your calendar. Starting by 8:10 am counts as on plan.", OnboardWords.calendarLine(PickPlan(450, 10), false))
    }

    @Test
    fun `footer counts and reminder line`() {
        assertEquals("Pick at least one", OnboardWords.countText(0))
        assertEquals("2 of 3 chosen", OnboardWords.countText(2))
        assertEquals("That is a strong start.", OnboardWords.countNote(3))
        assertEquals("Meditate 6:40 am · Read 1:10 pm", OnboardWords.reminderLine(listOf("Meditate" to 400, "Read" to 790), false))
    }

    @Test
    fun `lock card speaks in the shade's words`() {
        val card = OnboardWords.lockCard(med, PickPlan(450, 10), false)
        assertEquals("Time to meditate.", card.title)
        assertEquals("10 min · on plan until 8:10 am", card.body)
        assertEquals(listOf("Start 10m ▶", "In 15 min", "Done ✓"), OnboardWords.lockActions(med, 10))
    }

    @Test
    fun `the first day is in time order, with your own habits among the picks`() {
        val own = DayRow(600, null, 5L, "Guitar", "15 min", "music", "auto", TrackingMode.MINUTES)
        val rows = FirstDay.rows(listOf(read to PickPlan(780, 20), med to PickPlan(450, 10), Starters.byId("sunset")!! to PickPlan(1320, 1)), listOf(own))
        assertEquals(
            listOf("7:30 Meditate 10 min", "10:00 Guitar 15 min", "13:00 Read 20 pages", "22:00 Digital sunset Once"),
            rows.map { OnboardWords.railTime(it.minute) + " " + it.name + " " + it.line },
        )
    }

    @Test
    fun `a pick becomes a habit planned at its time`() {
        val h = habitFor(Starters.byId("deep")!!, PickPlan(7 * 60, 60), remind = true, sortOrder = 1, now = 0L)
        assertEquals("Deep work", h.title)
        assertEquals(TrackingMode.MINUTES.ordinal, h.trackingMode)
        assertEquals(60.0, h.target, 0.0)
        assertEquals(FrequencyMode.WEEKDAYS.ordinal, h.frequencyMode)
        assertEquals(PlanKind.CLOCK.ordinal, h.planKind)
        assertEquals(7 * 60, h.planMinute)
        assertEquals(7 * 60, h.reminderMinutes)
        assertEquals("blue", h.colorKey)
        assertEquals(com.chiraglabs.meru.data.NUDGE_NORMAL, h.nudge)
        val quiet = habitFor(med, PickPlan(450, 10), remind = false, sortOrder = 0, now = 0L)
        assertNull(quiet.reminderMinutes)
        // No reminder: Quiet for Meru.
        assertEquals(com.chiraglabs.meru.data.NUDGE_QUIET, quiet.nudge)
    }

    @Test
    fun `first day line counts practices in words`() {
        assertEquals("Two practices, each at its own time.", OnboardWords.firstDayLine(2))
        assertEquals("One practice, at its own time.", OnboardWords.firstDayLine(1))
    }
}
