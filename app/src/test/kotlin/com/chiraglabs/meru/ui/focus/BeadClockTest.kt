package com.chiraglabs.meru.ui.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BeadClockTest {

    @Test
    fun `a bead a minute up to an hour`() {
        val s = BeadClock.state(20 * 60, 7 * 60 + 42)
        assertEquals(20, s.count)
        assertEquals(60, s.unitSeconds)
        assertEquals(7, s.full)
        assertEquals(0.7f, s.liveFill, 0.001f)
        assertEquals(1, s.round)
        assertFalse(s.goalMet)
        assertEquals("EACH BEAD · ONE MINUTE · THE TOP BEAD IS THE GOAL", s.legend)
    }

    @Test
    fun `five minutes a bead past an hour`() {
        val s = BeadClock.state(90 * 60, 0)
        assertEquals(18, s.count)
        assertEquals(300, s.unitSeconds)
    }

    @Test
    fun `an open session past its goal starts a second round`() {
        // TimerOpen board: 50 min goal, 53:41 in.
        val s = BeadClock.state(50 * 60, 53L * 60 + 41)
        assertTrue(s.goalMet)
        assertEquals(2, s.round)
        assertEquals(3, s.full)
        assertEquals("Second round", roundWord(s.round))
    }

    @Test
    fun `phase words follow the share done`() {
        assertEquals("Settle in", phaseWord(0.05f, paused = false, done = false))
        assertEquals("Focusing", phaseWord(0.385f, paused = false, done = false))
        assertEquals("Finish strong", phaseWord(0.95f, paused = false, done = false))
        assertEquals("Paused", phaseWord(0.5f, paused = true, done = false))
    }

    @Test
    fun `big clock never goes negative`() {
        assertEquals("12:18", bigClock(738))
        assertEquals("1:02:33", bigClock(3753))
        assertEquals("0:00", bigClock(-4))
    }

    @Test
    fun `a timed session ends full, an open one starts a second round`() {
        val timed = BeadClock.state(5 * 60, 5 * 60, open = false)
        assertEquals(5, timed.full)
        assertEquals(1, timed.round)
        assertTrue(timed.goalMet)
        val open = BeadClock.state(5 * 60, 5 * 60, open = true)
        assertEquals(0, open.full)
        assertEquals(2, open.round)
    }

    @Test
    fun `an open session aims at what is left of today, or a whole goal once it is met`() {
        val h = com.chiraglabs.meru.data.HabitEntity(id = 1, title = "Meditate", createdAt = 0L, target = 20.0)
        fun facts(today: Double) = FocusFacts(h, "", null, null, 0, 0, 0, 0, 0.0, 0.0, goalMinutes = 20.0, todayMinutes = today)
        assertEquals(20 * 60, facts(0.0).openGoalSeconds())
        assertEquals((11.5 * 60).toInt(), facts(8.5).openGoalSeconds())
        assertEquals(20 * 60, facts(19.5).openGoalSeconds())
        assertEquals(20 * 60, facts(25.0).openGoalSeconds())
    }
}
