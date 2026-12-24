package com.chiraglabs.meru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class PlanScoreTest {

    private val zone = ZoneOffset.UTC
    private val start = LocalDate.of(2026, 9, 1) // a Tuesday

    private fun day(n: Long): Long = start.plusDays(n).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun at(n: Long, minute: Int): Long = day(n) + minute * 60_000L


    private fun habit(
        id: Long = 1,
        tracking: TrackingMode = TrackingMode.DONE,
        target: Double = 1.0,
        minimum: Double = 0.0,
        kind: PlanKind = PlanKind.CLOCK,
        planMinute: Int? = 6 * 60 + 30,
        afterHabitId: Long? = null,
        frequency: FrequencyMode = FrequencyMode.DAILY,
        timesPerWeek: Int = 3,
        pausedAt: Long? = null,
    ) = HabitEntity(
        id = id, title = "h$id", createdAt = day(0), trackingMode = tracking.ordinal, target = target,
        minimumAmount = minimum, planKind = kind.ordinal, planMinute = planMinute,
        afterHabitId = afterHabitId, frequencyMode = frequency.ordinal, timesPerWeek = timesPerWeek, pausedAt = pausedAt,
    )

    private fun book(
        habits: List<HabitEntity>,
        versions: List<HabitPlanVersionEntity> = habits.map { planVersionOf(it, day(0)) },
        overrides: List<PlanOverrideEntity> = emptyList(),
        rest: List<RestDayEntity> = emptyList(),
    ) = PlanBook(versions, overrides, rest, habits, zone)

    private fun done(h: HabitEntity, n: Long, minute: Int, value: Double = 1.0) =
        CompletionEntity(habitId = h.id, day = day(n), value = value, createdAt = at(n, minute)) to
            EffortSessionEntity(habitId = h.id, habitTitle = "", habitIcon = "", day = day(n), startedAt = at(n, minute), endedAt = at(n, minute))

    private fun score(h: HabitEntity, b: PlanBook, logs: List<Pair<CompletionEntity, EffortSessionEntity>>, today: Long) =
        PlanScore.score(h, b, logs.map { it.first }, logs.map { it.second }, day(today))

    @Test
    fun `a start inside the habit's window is on plan, later is kept but off plan`() {
        val h = habit()
        val s = score(h, book(listOf(h)), listOf(done(h, 0, 6 * 60 + 45), done(h, 1, 9 * 60)), today = 1)
        assertEquals(DayState.KEPT, s.days[0].state)
        assertTrue(s.days[0].onPlan)
        assertEquals(DayState.KEPT, s.days[1].state)
        assertFalse(s.days[1].onPlan)
        assertEquals(PlanWindow(390, 40), s.days[0].window)
    }

    @Test
    fun `a missed day breaks the streak but strength only fades`() {
        val h = habit()
        val logs = (0L..29L).filter { it != 20L }.map { done(h, it, 6 * 60 + 35) }
        val s = score(h, book(listOf(h)), logs, today = 29)
        assertEquals(DayState.MISSED, s.days[20].state)
        assertEquals(9, s.streak)
        assertEquals(20, s.best)
        assertTrue(s.strength in 0.70..0.80)
    }

    @Test
    fun `a steady month reaches about 80 percent strength`() {
        val h = habit()
        val s = score(h, book(listOf(h)), (0L..29L).map { done(h, it, 6 * 60 + 35) }, today = 29)
        assertEquals(0.80, s.strength, 0.01)
        assertEquals(1.0, s.onPlanRate!!, 1e-9)
    }

    @Test
    fun `today stays open and never counts as missed`() {
        val h = habit()
        val s = score(h, book(listOf(h)), listOf(done(h, 0, 400)), today = 1)
        assertEquals(DayState.OPEN, s.days[1].state)
        assertEquals(1, s.streak)
    }

    @Test
    fun `the bad-day minimum is part done and holds the streak`() {
        val h = habit(tracking = TrackingMode.MINUTES, target = 20.0, minimum = 5.0)
        val s = score(h, book(listOf(h)), listOf(done(h, 0, 400, 20.0), done(h, 1, 400, 6.0), done(h, 2, 400, 2.0)), today = 3)
        assertEquals(DayState.KEPT, s.days[0].state)
        assertEquals(DayState.PART, s.days[1].state)
        assertEquals(DayState.MISSED, s.days[2].state)
        assertEquals(2, s.best)
    }

    @Test
    fun `a short day earns its share of strength, not a flat half`() {
        val h = habit(tracking = TrackingMode.COUNT, target = 8.0)
        val short = score(h, book(listOf(h)), listOf(done(h, 0, 400, 6.0)), today = 1)
        val nothing = score(h, book(listOf(h)), emptyList(), today = 1)
        assertEquals(0.75, short.days[0].share, 1e-9)
        assertEquals(0.75 * (1 - STRENGTH_KEEP), short.strength, 1e-9)
        assertEquals(0.0, nothing.strength, 1e-9)
        assertEquals(0, short.streak)
    }

    @Test
    fun `without a minimum, short of the goal is missed`() {
        val h = habit(tracking = TrackingMode.COUNT, target = 8.0)
        val s = score(h, book(listOf(h)), listOf(done(h, 0, 400, 3.0)), today = 1)
        assertEquals(DayState.MISSED, s.days[0].state)
    }

    @Test
    fun `rest days and paused days are skipped`() {
        val h = habit(pausedAt = at(3, 600))
        val b = book(listOf(h), rest = listOf(RestDayEntity(day = day(1))))
        val s = score(h, b, listOf(done(h, 0, 400), done(h, 2, 400)), today = 5)
        assertEquals(DayState.SKIPPED, s.days[1].state)
        assertEquals(DayState.SKIPPED, s.days[4].state)
        assertEquals(2, s.streak)
    }

    @Test
    fun `a changed plan scores past days against the old version`() {
        val h = habit(kind = PlanKind.CLOCK, planMinute = 21 * 60)
        val versions = listOf(
            planVersionOf(h.copy(planKind = PlanKind.CLOCK.ordinal, planMinute = 7 * 60), day(0)),
            planVersionOf(h, day(2)),
        )
        val s = score(h, book(listOf(h), versions), listOf(done(h, 1, 7 * 60 + 10), done(h, 2, 7 * 60 + 10)), today = 2)
        assertTrue(s.days[1].onPlan)
        assertFalse(s.days[2].onPlan)
    }

    @Test
    fun `just today moves only that day`() {
        val h = habit(kind = PlanKind.CLOCK, planMinute = 7 * 60)
        val b = book(listOf(h), overrides = listOf(PlanOverrideEntity(habitId = 1, day = day(1), minute = 12 * 60, durationMinutes = 20)))
        assertEquals(12 * 60, b.windowFor(h, day(1))!!.startMinute)
        assertEquals(7 * 60, b.windowFor(h, day(2))!!.startMinute)
    }

    @Test
    fun `after a habit follows its start plus its length`() {
        val meditate = habit(id = 1, tracking = TrackingMode.MINUTES, target = 20.0)
        val journal = habit(id = 2, kind = PlanKind.AFTER_HABIT, afterHabitId = 1)
        val b = book(listOf(meditate, journal))
        assertEquals(6 * 60 + 50, b.windowFor(journal, day(0))!!.startMinute)
    }

    @Test
    fun `any time is on plan when the goal is met`() {
        val h = habit(kind = PlanKind.ANYTIME, tracking = TrackingMode.COUNT, target = 8.0)
        val s = score(h, book(listOf(h)), listOf(done(h, 0, 1300, 8.0)), today = 1)
        assertNull(s.days[0].window)
        assertTrue(s.days[0].onPlan)
    }

    @Test
    fun `a short week counts its shortfall as missed`() {
        // Starts Tuesday; Mon Sep 7 opens the first full week.
        val h = habit(frequency = FrequencyMode.WEEKLY, timesPerWeek = 3)
        val logs = listOf(done(h, 6, 400), done(h, 8, 400))
        val s = score(h, book(listOf(h)), logs, today = 14)
        val week2 = s.days.filter { it.day in day(6)..day(12) }
        assertEquals(2, week2.count { it.state == DayState.KEPT })
        assertEquals(1, week2.count { it.state == DayState.MISSED })
        assertEquals(0, s.streak)
    }

    @Test
    fun `a part-done today lifts strength as you go but never lowers it`() {
        val h = habit(tracking = TrackingMode.MINUTES, target = 20.0)
        val month = (0L..9L).map { done(h, it, 6 * 60 + 35, value = 20.0) }
        val before = score(h, book(listOf(h)), month, today = 10).strength
        val most = score(h, book(listOf(h)), month + done(h, 10, 6 * 60 + 35, value = 17.0), today = 10).strength
        val little = score(h, book(listOf(h)), month + done(h, 10, 6 * 60 + 35, value = 1.0), today = 10).strength
        assertTrue(most > before)
        assertEquals(before, little, 1e-9)
    }

    @Test
    fun `the day runs from the usual start to the usual end, wider for what is planned outside it`() {
        fun ends(vararg at: Int, until: Int? = null) = dayEnds(at.map { PlanWindow(it, 40) }, until).let { it.wake to it.bed }
        assertEquals(DAY_STARTS_MINUTE to DAY_ENDS_MINUTE, ends())
        assertEquals("an early run", 5 * 60 to DAY_ENDS_MINUTE, ends(5 * 60, 13 * 60))
        assertEquals("a late one", DAY_STARTS_MINUTE to 23 * 60 + 40, ends(23 * 60))
        assertEquals("past midnight it is the end of the night before", DAY_STARTS_MINUTE to DAY_ENDS_MINUTE, ends(30))
        assertEquals("Your hours decide", DAY_STARTS_MINUTE to 60, ends(23 * 60, until = 60))
        assertEquals(24 * 60, DayEnds(375, 60).lastMinute)
    }
}
