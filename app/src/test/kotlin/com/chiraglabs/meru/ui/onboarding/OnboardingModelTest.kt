package com.chiraglabs.meru.ui.onboarding

import com.chiraglabs.meru.data.DEFAULT_MOMENTS
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.TrackingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingModelTest {

    private val moments = DEFAULT_MOMENTS.mapIndexed { i, m -> m.copy(id = i + 1L) }
    private fun moment(name: String) = moments.first { it.name == name }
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
    fun `plan sentence and calendar line read like the board`() {
        val coffee = moment("Coffee")
        assertEquals("After coffee, I’ll meditate for 10 minutes.", OnboardWords.sentence(med, coffee, 10))
        assertEquals("After lunch, I’ll read 20 pages.", OnboardWords.sentence(read, moment("Lunch"), 20))
        assertEquals("It goes on your calendar at about 6:40 am, right after coffee.", OnboardWords.calendarLine(coffee, coffee.minuteOfDay, false))
        assertEquals("When work ends, I’ll meditate for 10 minutes.", OnboardWords.sentence(med, moment("Work ends"), 10))
        assertEquals("On weekdays, after coffee, I’ll do 50 minutes of deep work.", OnboardWords.sentence(Starters.byId("deep")!!, coffee, 50))
    }

    @Test
    fun `bedtime is before, twenty minutes ahead on the calendar`() {
        val bed = moment("Bedtime")
        assertEquals("Before bed", OnboardWords.moment(bed).phrase)
        assertEquals(-30, OnboardWords.offset(bed))
        assertEquals(22 * 60 + 10, OnboardWords.slot(bed))
        assertEquals("Before bed, I’ll put my screens away.", OnboardWords.sentence(Starters.byId("sunset")!!, bed, 1))
    }

    @Test
    fun `moment chips and the well use the board's words`() {
        val wake = OnboardWords.moment(moment("Waking up"))
        assertEquals("I wake up", wake.chip)
        assertEquals("Waking up", wake.well)
        assertEquals("After I wake up", wake.phrase)
        assertEquals("After shower", OnboardWords.moment(moment("Shower")).phrase)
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
        val coffee = moment("Coffee")
        val card = OnboardWords.lockCard(med, coffee, coffee.minuteOfDay, 10, false)
        assertEquals("Coffee done? Time to meditate.", card.title)
        assertEquals("10 min · on plan until 7:10 am", card.body)
        assertEquals(listOf("Start 10m ▶", "In 15 min", "Done ✓"), OnboardWords.lockActions(med, 10))
    }

    @Test
    fun `first day lists each moment once, practices under it, then the evening plan`() {
        val coffee = moment("Coffee")
        val picks = listOf(
            med to PickPlan(coffee.id, 10),
            read to PickPlan(moment("Lunch").id, 20),
            Starters.byId("water")!! to PickPlan(coffee.id, 8),
        )
        val rows = FirstDay.rows(picks, moments, { it.minuteOfDay }, emptyList(), 21 * 60, "Thursday")
        assertEquals(
            listOf("6:30 Coffee", "6:40 Meditate", "6:40 Drink water", "13:00 Lunch", "13:10 Read", "21:00 Plan"),
            rows.map {
                OnboardWords.railTime(it.minute) + " " + when (it) {
                    is DayRow.Moment -> it.name
                    is DayRow.Practice -> it.name
                    is DayRow.EveningPlan -> "Plan"
                }
            },
        )
        assertEquals("10 min · after coffee", (rows[1] as DayRow.Practice).line)
        assertTrue(FirstDay.rows(picks, moments, { it.minuteOfDay }, emptyList(), null, "Thursday").none { it is DayRow.EveningPlan })
    }

    @Test
    fun `a before-bed practice comes before Bedtime, and the evening plan sits at its time`() {
        val bed = moment("Bedtime")
        val rows = FirstDay.rows(listOf(Starters.byId("sunset")!! to PickPlan(bed.id, 1)), moments, { it.minuteOfDay }, emptyList(), 21 * 60, "Tuesday")
        assertEquals(listOf("21:00", "22:10", "22:30"), rows.map { OnboardWords.railTime(it.minute) })
        assertTrue(rows[0] is DayRow.EveningPlan && rows[1] is DayRow.Practice && rows[2] is DayRow.Moment)
    }

    @Test
    fun `a moved moment moves the slot`() {
        val coffee = moment("Coffee")
        assertEquals(7 * 60 + 10, OnboardWords.slot(coffee, 7 * 60))
    }

    @Test
    fun `a pick becomes a habit planned at its moment`() {
        val coffee = moment("Coffee")
        val h = habitFor(Starters.byId("deep")!!, PickPlan(coffee.id, 60), coffee, 7 * 60, remind = true, sortOrder = 1, now = 0L)
        assertEquals("Deep work", h.title)
        assertEquals(TrackingMode.MINUTES.ordinal, h.trackingMode)
        assertEquals(60.0, h.target, 0.0)
        assertEquals(FrequencyMode.WEEKDAYS.ordinal, h.frequencyMode)
        assertEquals(PlanKind.MOMENT.ordinal, h.planKind)
        assertEquals(coffee.id, h.momentId)
        assertEquals(0, h.planMinute)
        assertEquals(7 * 60 + 10, h.reminderMinutes)
        assertEquals("blue", h.colorKey)
        assertEquals(com.chiraglabs.meru.data.NUDGE_NORMAL, h.nudge)
        val quiet = habitFor(med, PickPlan(coffee.id, 10), coffee, coffee.minuteOfDay, remind = false, sortOrder = 0, now = 0L)
        assertNull(quiet.reminderMinutes)
        // No reminder: Quiet for Meru.
        assertEquals(com.chiraglabs.meru.data.NUDGE_QUIET, quiet.nudge)
    }

    @Test
    fun `first day line counts practices in words`() {
        assertEquals("Two practices, each tied to a moment you already have.", OnboardWords.firstDayLine(2))
        assertEquals("One practice, tied to a moment you already have.", OnboardWords.firstDayLine(1))
    }
}
