package com.chiraglabs.meru.widget

import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.meru.MeruAction
import com.chiraglabs.meru.meru.MeruItem
import com.chiraglabs.meru.meru.MeruKind
import com.chiraglabs.meru.meru.MeruStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitsCardTest {

    private val meditate = MeruItem(key = "h:1", title = "Morning meditation", kind = MeruKind.TIME, target = 20.0, unit = "min")
    private val water = MeruItem(key = "h:2", title = "Water", kind = MeruKind.COUNT, amount = 3.0, target = 8.0, unit = "glasses", step = 1)
    private val read = MeruItem(key = "h:3", title = "Read", kind = MeruKind.COUNT, amount = 10.0, target = 30.0, unit = "pages", step = 10)
    private val stretch = MeruItem(key = "h:4", title = "Stretch", kind = MeruKind.CHECK, done = true)
    private val journal = MeruItem(key = "h:5", title = "Journal", kind = MeruKind.CHECK)
    private val gym = MeruItem(key = "h:6", title = "Gym", kind = MeruKind.TIME, target = 45.0, unit = "min")
    private val problems = MeruItem(key = "h:7", title = "Problems solved", kind = MeruKind.TOTAL, amount = 2.0, step = 1)
    private val parcel = MeruItem(key = "t:9", title = "Pick up parcel", kind = MeruKind.TASK)

    private val k = DayState.KEPT
    private val m = DayState.MISSED
    private val o = DayState.OPEN
    private val letters = listOf("T", "W", "T", "F", "S", "S", "M")

    private fun card(nowKey: String? = "h:1", runningKey: String? = null) = HabitsCard.of(
        items = listOf(meditate, water, read, stretch, journal, gym, problems, parcel),
        days = mapOf(
            "h:1" to listOf(k, k, k, k, k, k, o),
            "h:2" to listOf(k, k, m, k, k, k, o),
            "h:4" to listOf(k, k, k, k, k, k, k),
            "h:5" to listOf(k, o),
        ),
        weekly = mapOf("h:6" to (3 to 4)),
        letters = letters,
        weekday = "MON",
        nowKey = nowKey,
        runningKey = runningKey,
    )

    @Test
    fun `today's habits, no tasks, each with its one button`() {
        val c = card()
        assertEquals(listOf("Morning meditation", "Water", "Read", "Stretch", "Journal", "Gym", "Problems solved"), c.rows.map { it.name })
        assertEquals(
            listOf(HabitAct.PILL, HabitAct.PILL, HabitAct.PILL, HabitAct.DONE, HabitAct.RING, HabitAct.PILL, HabitAct.PILL),
            c.rows.map { it.act },
        )
        assertEquals(listOf("Start", "+1", "+10", null, "Done", "Start", "+1"), c.rows.map { it.button?.label })
        assertEquals(MeruAction.PLUS, c.rows[2].button?.action)
        assertEquals(10, c.rows[2].button?.amount)
    }

    @Test
    fun `the lines say where each stands, now in its own words`() {
        val c = card()
        assertEquals(
            listOf("now · 20 min", "3 of 8 glasses", "10 of 30 pages", "kept", "", "3 of 4 this week", "2 today"),
            c.rows.map { it.sub },
        )
        assertTrue(c.rows[0].now)
    }

    @Test
    fun `the title counts kept habits, a running total left out`() {
        val c = card()
        assertEquals("1 of 6 kept", c.title)
        assertEquals("MON · HABITS", c.stamp)
        assertEquals(letters, c.letters)
    }

    @Test
    fun `seven days a row, kept green, today an ink ring, a new habit padded`() {
        val c = card()
        assertEquals(List(6) { WeekDot.KEPT } + WeekDot.TODAY, c.rows[0].week)
        assertEquals(List(7) { WeekDot.KEPT }, c.rows[3].week)
        assertEquals(List(5) { WeekDot.OPEN } + WeekDot.KEPT + WeekDot.TODAY, c.rows[4].week)
        assertEquals("6 of the last 7 days kept", c.rows[0].weekSay)
    }

    @Test
    fun `a tap shows at once`() {
        val c = card()
        val plus = c.after(MeruAction.PLUS, "h:2", 1)
        assertEquals("4 of 8 glasses", plus.rows[1].sub)
        val ticked = c.after(MeruAction.DONE, "h:5", 0)
        assertEquals(HabitAct.DONE, ticked.rows[4].act)
        assertEquals(WeekDot.KEPT, ticked.rows[4].week.last())
        assertEquals("2 of 6 kept", ticked.title)
        val started = c.after(MeruAction.START, "h:1", 0)
        assertEquals("in session", started.rows[0].sub)
        assertNull(started.rows[0].button)
    }

    @Test
    fun `the last glass keeps it`() {
        val nearly = HabitsCard.of(listOf(water.copy(amount = 7.0)), emptyMap(), emptyMap(), letters, "MON")
        val c = nearly.after(MeruAction.PLUS, "h:2", 1)
        assertEquals("kept", c.rows[0].sub)
        assertEquals("All 1 kept", c.title)
    }

    @Test
    fun `a steps habit ticks one step at a time`() {
        val steps = MeruItem(key = "h:8", title = "Morning routine", kind = MeruKind.CHECK, steps = listOf(MeruStep("Water", true), MeruStep("Stretch", false), MeruStep("Read", false)))
        val c = HabitsCard.of(listOf(steps), emptyMap(), emptyMap(), letters, "MON")
        assertEquals("1 of 3 steps", c.rows[0].sub)
        assertEquals(MeruAction.STEP_DONE, c.rows[0].button?.action)
        val one = c.after(MeruAction.STEP_DONE, "h:8", 0)
        assertEquals("2 of 3 steps", one.rows[0].sub)
        assertEquals(HabitAct.DONE, one.after(MeruAction.STEP_DONE, "h:8", 0).rows[0].act)
    }

    @Test
    fun `a session under way says so and has no button`() {
        val c = card(nowKey = null, runningKey = "h:6")
        assertEquals("in session", c.rows[5].sub)
        assertEquals(HabitAct.NONE, c.rows[5].act)
        assertTrue(c.rows[5].now)
    }

    @Test
    fun `in the day's order, any-time habits after`() {
        val evening = journal.copy(windowStart = 21 * 60)
        val morning = meditate.copy(windowStart = 6 * 60 + 40)
        val c = HabitsCard.of(listOf(evening, water, morning), emptyMap(), emptyMap(), letters, "MON")
        assertEquals(listOf("Morning meditation", "Journal", "Water"), c.rows.map { it.name })
    }

    @Test
    fun `minutes read whole`() {
        val c = HabitsCard.of(listOf(meditate.copy(amount = 2.1), gym.copy(amount = 0.4)), emptyMap(), emptyMap(), letters, "MON")
        assertEquals(listOf("2 of 20 min", "45 min"), c.rows.map { it.sub })
    }

    @Test
    fun `nothing on today`() {
        val c = HabitsCard.of(listOf(parcel), emptyMap(), emptyMap(), letters, "MON")
        assertTrue(c.empty)
        assertEquals("No habits today", c.title)
    }
}
