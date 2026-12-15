package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.data.DayScore
import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.PlanWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class HabitPageTextTest {

    private val zone = ZoneOffset.UTC
    private val start = LocalDate.of(2026, 9, 1)
    private fun day(n: Long) = start.plusDays(n).atStartOfDay(zone).toInstant().toEpochMilli()

    @Test
    fun `headline compares with a month ago`() {
        assertEquals("Up 6 this month", strengthHeadline(0.86, 0.80))
        assertEquals("Down 3 this month", strengthHeadline(0.77, 0.80))
        assertEquals("Steady this month", strengthHeadline(0.801, 0.80))
    }

    @Test
    fun `a recent miss names its cost and the days since`() {
        val days = (0L..40L).map { n -> DayScore(day(n), if (n == 38L) DayState.MISSED else DayState.KEPT) }
        val s = strengthSentence(days, day(40), zone)
        assertTrue(s, s.startsWith("Friday's miss cost 5 points."))
        assertTrue(s, s.endsWith("2 kept days since are winning them back."))
    }

    @Test
    fun `starts read as a usual range and the odd one out`() {
        val w = PlanWindow(390, 40)
        val days = listOf(400, 405, 410, 412, 500).mapIndexed { i, m -> DayScore(day(i.toLong()), DayState.KEPT, window = w) to m }
        val text = startsSentence(days.map { it.first }, { d -> days.first { it.first == d }.second }, is24 = false, zone = zone)
        assertEquals("Usually 6:45–6:52 am, about 20 minutes after the window opens. One start at 8:20 am on Saturday, outside the window.", text)
    }

    @Test
    fun `milestones follow each board`() {
        val time = milestonesFor(PageKind.TIME, best = 22, kept = 40, total = 16 * 60.0, unit = "min", target = 20.0)
        assertEquals(listOf(true, true, true, false, false, false), time.map { it.reached })
        assertEquals(listOf("7", "10h", "21", "25h", "30", "66"), time.map { it.big })
        val check = milestonesFor(PageKind.CHECK, best = 21, kept = 80, total = 80.0, unit = "", target = 1.0)
        assertEquals(listOf("7", "21", "50", "100", "30", "365"), check.map { it.big })
        assertEquals(3, check.indexOfFirst { !it.reached })
        val count = milestonesFor(PageKind.COUNT, best = 40, kept = 150, total = 1204.0, unit = "glasses", target = 8.0)
        assertEquals(listOf("7", "500", "1k", "1.5k", "30", "2k"), count.map { it.big })
    }

    @Test
    fun `next milestone reads like the boards`() {
        val count = milestonesFor(PageKind.COUNT, best = 40, kept = 150, total = 1204.0, unit = "glasses", target = 8.0)
        val (bold, rest) = nextMilestoneWords(count[3], PageKind.COUNT, 1204.0, 150, 3, best = 40, perWeek = 211 / 4.0, keptPerWeek = 6.0, sessionMinutes = 8.0, sitsWord = "")
        assertEquals("Next: 1,500 glasses.", bold)
        assertEquals("1,204 so far, about five weeks to go.", rest)
        val time = milestonesFor(PageKind.TIME, best = 31, kept = 50, total = 1000.0, unit = "min", target = 20.0)
        val (b2, r2) = nextMilestoneWords(time[3], PageKind.TIME, 1000.0, 50, 2, 31, 0.0, 6.0, 20.0, "sits")
        assertEquals("Next: 25 hours.", b2)
        assertEquals("16 h 40 m so far, about 25 more sits.", r2)
    }

    @Test
    fun `short days read in part on check and count pages`() {
        val days = (0L..40L).map { n ->
            if (n == 37L) DayScore(day(n), DayState.MISSED, amount = 2.0 / 3, share = 2.0 / 3) else DayScore(day(n), DayState.KEPT, amount = 1.0, share = 1.0)
        }
        val s = strengthSentence(days, day(40), zone, PageKind.CHECK, goal = 3.0)
        assertEquals("A day counts once every step is ticked. Thursday's 2 of 3 added two thirds.", s)
        val count = (0L..40L).map { n -> DayScore(day(n), if (n == 36L) DayState.MISSED else DayState.KEPT, amount = if (n == 36L) 6.0 else 8.0, share = if (n == 36L) 0.75 else 1.0) }
        assertEquals("Short days count in part: Wednesday's 6 of 8 still added three quarters.", strengthSentence(count, day(40), zone, PageKind.COUNT, goal = 8.0))
    }

    @Test
    fun `log times say when most of the count comes`() {
        val minutes = listOf(7 * 60, 7 * 60 + 30, 8 * 60, 9 * 60, 10 * 60, 10 * 60 + 40, 15 * 60, 19 * 60)
        val s = logSentence(minutes, "glasses", 14 * 60, listOf(14 * 60, 17 * 60), is24 = false)
        assertEquals("Mostly 7–10 am in the morning. 75% of glasses come before 2 pm, so pacing now puts a dose at 2 pm and 5 pm.", s)
    }

    @Test
    fun `units read singular`() {
        assertEquals("glass", singularUnit("glasses"))
        assertEquals("page", singularUnit("pages"))
        assertEquals(null, singularUnit("times"))
    }
}
