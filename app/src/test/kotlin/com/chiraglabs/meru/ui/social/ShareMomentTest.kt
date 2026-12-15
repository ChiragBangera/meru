package com.chiraglabs.meru.ui.social

import com.chiraglabs.meru.data.CountBehavior
import com.chiraglabs.meru.data.DayScore
import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitScore
import com.chiraglabs.meru.data.TrackingMode
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ShareMomentTest {

    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 10, 19)
    private fun day(back: Long): Long = today.minusDays(back).atStartOfDay(zone).toInstant().toEpochMilli()

    private fun score(states: List<DayScore>, streak: Int = 2, strength: Double = 0.87, onPlan: Double? = 0.92) =
        HabitScore(strength = strength, streak = streak, best = 9, onPlanRate = onPlan, keptLast30 = 0, plannedLast30 = 0, days = states)

    private val meditate = HabitEntity(id = 1, title = "Meditate", icon = "meditation", trackingMode = TrackingMode.MINUTES.ordinal, target = 20.0)

    @Test
    fun statsCardReadsLikeTheBoard() {
        // 52 days kept (one of them part), then a miss yesterday and today still open.
        val days = (60L downTo 2L).map { b ->
            DayScore(day(b), if (b > 53) DayState.MISSED else if (b == 10L) DayState.PART else DayState.KEPT, share = if (b == 10L) 0.6 else 1.0)
        } + DayScore(day(1), DayState.MISSED) + DayScore(day(0), DayState.OPEN)
        val m = ShareMoment.of(meditate, score(days), totalMinutes = 1000.0, lifetime = 0.0, today = day(0))
        assertEquals("MEDITATE · DAY 52", m.kicker)
        assertEquals("16 h 40 m", m.big)
        assertEquals("2-day streak · strength 87 · 92% on plan", m.line)
        assertEquals("52 days\nof sitting.", m.headline)
        assertEquals("52 days", m.stickerBig)
        assertEquals("16 h 40 m · on plan 92%", m.stickerLine)
        assertEquals(87, m.strength)
        assertEquals(16, m.strip.size)
        // Oldest first: day 15 back is first, today is last.
        assertEquals(listOf(3, 3, 3, 3, 3, 2, 3, 3, 3, 3, 3, 3, 3, 3, 0, 0), m.strip)
    }

    @Test
    fun countAndCheckHabitsSayWhatTheyCount() {
        val read = HabitEntity(id = 2, title = "Read", icon = "book", trackingMode = TrackingMode.COUNT.ordinal, target = 20.0, unit = "pages")
        val m = ShareMoment.of(read, score(listOf(DayScore(day(0), DayState.KEPT)), onPlan = null), 0.0, 412.0, day(0))
        assertEquals("412 pages", m.big)
        assertEquals("2-day streak · strength 87", m.line)
        assertEquals("1 day\nof Read.", m.headline)
        assertEquals("412 pages", m.stickerBig)
        assertEquals("1 day", m.stickerLine)

        val walk = HabitEntity(id = 3, title = "Walk", icon = "walk")
        val w = ShareMoment.of(walk, score(listOf(DayScore(day(1), DayState.KEPT), DayScore(day(0), DayState.KEPT))), 0.0, 0.0, day(0))
        assertEquals("2 days", w.big)
        assertEquals("2-day streak · on plan 92%", w.stickerLine)
    }

    @Test
    fun runningTotalsHaveNoStreak() {
        val pushups = HabitEntity(id = 4, title = "Push-ups", icon = "fitness", trackingMode = TrackingMode.COUNT.ordinal, unit = "reps", countBehavior = CountBehavior.ACCUMULATING.ordinal)
        val m = ShareMoment.of(pushups, score(emptyList(), streak = 0, strength = 0.0, onPlan = null), 0.0, 1.0, day(0))
        assertEquals("1 rep", m.big)
        assertEquals("Running total · strength 0", m.line)
        assertEquals(List(16) { 0 }, m.strip)
    }
}
