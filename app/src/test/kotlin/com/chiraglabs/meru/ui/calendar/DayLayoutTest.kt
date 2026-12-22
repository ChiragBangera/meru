package com.chiraglabs.meru.ui.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where things go: who shares the width, which time is free, how a long event spans days, what fits a clash. */
class DayLayoutTest {
    private fun block(key: String, from: Int, to: Int, look: BlockLook = BlockLook.TASK) = DayBlock(key, key, from, to, look, "")
    private fun h(hour: Int, minute: Int = 0) = hour * 60 + minute

    @Test fun overlappingBlocksShareTheWidth() {
        val lanes = lanes(listOf(block("a", h(9, 30), h(11)), block("b", h(10, 30), h(11, 30))))
        assertEquals(Lane(0, 2), lanes["a"])
        assertEquals(Lane(1, 2), lanes["b"])
    }

    @Test fun blocksThatOnlyTouchKeepTheFullWidth() {
        val lanes = lanes(listOf(block("a", h(9), h(10)), block("b", h(10), h(11))))
        assertEquals(setOf(Lane(0, 1)), lanes.values.toSet())
    }

    @Test fun aThirdBlockUsesTheLaneThatIsFreeAgain() {
        val lanes = lanes(listOf(block("a", h(9), h(12)), block("b", h(9, 30), h(10)), block("c", h(10), h(11))))
        assertEquals(mapOf("a" to Lane(0, 2), "b" to Lane(1, 2), "c" to Lane(1, 2)), lanes)
    }

    @Test fun anOverlapInTheMorningLeavesTheAfternoonWide() {
        val lanes = lanes(listOf(block("a", h(9), h(10)), block("b", h(9), h(10)), block("c", h(14), h(15))))
        assertEquals(Lane(0, 1), lanes["c"])
    }

    @Test fun twoThingsAtOneMomentAreBothSeen() {
        val lanes = lanes(listOf(block("a", h(9), h(9)), block("b", h(9), h(9))))
        assertEquals(setOf(Lane(0, 2), Lane(1, 2)), lanes.values.toSet())
    }

    @Test fun sharedBlocksStartAtTheirOwnTimeAndShortOnesStackBelow() {
        val time = Timeline(listOf(Segment(h(5), h(24), false)), 56f / 60f, 0f)
        val side = listOf(block("a", h(9, 30), h(11)), block("b", h(10, 30), h(11, 30)))
        val tops = blockTops(time, side)
        assertEquals(60 * 56f / 60f, tops.getValue("b") - tops.getValue("a"), 0.01f)
        val stacked = blockTops(time, listOf(block("a", h(9), h(9, 20)), block("b", h(9, 20), h(9, 40))))
        assertTrue(stacked.getValue("b") >= stacked.getValue("a") + 36f)
    }

    @Test fun freeTimeIsAnHourOrMoreBetweenThings() {
        val busy = listOf(h(9) to h(10), h(10, 59) to h(12), h(13) to h(14))
        assertEquals(listOf(Gap(h(7), h(9)), Gap(h(12), h(13)), Gap(h(14), h(22))), freeGaps(busy, h(7), h(22)))
    }

    @Test fun freeTimeLooksPastOverlapsAndLongThings() {
        assertEquals(listOf(Gap(h(14), h(15))), freeGaps(listOf(h(9) to h(14), h(10) to h(11), h(15) to h(22)), h(9), h(22)))
    }

    @Test fun thereIsNoFreeTimeOnceTheDayIsOver() = assertTrue(freeGaps(emptyList(), h(23), h(22)).isEmpty())

    @Test fun theSuggestedTimeEndsBeforeTheMeetingAndAfterTheOneBefore() {
        // Deep work, 9:30 for 1 h 45 m; Stand-up 9–9:15, Dentist 11–12: the board's own case.
        val events = listOf(Busy("Stand-up", h(9), h(9, 15)), Busy("Dentist", h(11), h(12)))
        assertEquals(Clash("Dentist", h(11), h(9, 15)), clash(h(9, 30), 105, events, emptyList(), h(6), h(23)))
    }

    @Test fun theSuggestedTimeAlsoAvoidsOtherHabits() {
        val clash = clash(h(10, 30), 60, listOf(Busy("Dentist", h(11), h(12))), listOf(h(9) to h(10), h(12) to h(12, 30)), h(6), h(23))
        assertEquals(h(10), clash?.start)
    }

    @Test fun aClashWithNowhereToGoOffersNoTime() {
        val clash = clash(h(9), 60, listOf(Busy("Offsite", h(6), h(23))), emptyList(), h(6), h(23))
        assertEquals("Offsite", clash?.with)
        assertNull(clash?.start)
    }

    @Test fun finishingAsTheMeetingStartsIsNotAClash() =
        assertNull(clash(h(10), 60, listOf(Busy("Dentist", h(11), h(12))), emptyList(), h(6), h(23)))

    @Test fun longEventsStackAsBarsAndReuseAFreeRow() {
        val bars = bars(listOf(Span("a", 0, 3), Span("b", 2, 6), Span("c", 4, 5)))
        assertEquals(mapOf("a" to 0, "b" to 1, "c" to 0), bars)
    }

    @Test fun aMonthCellHoldsThreeLinesAndCountsTheRest() {
        assertEquals(CellRows(0, 3, 0), cellRows(emptyList(), 3))
        assertEquals(CellRows(0, 2, 2), cellRows(emptyList(), 4))
        assertEquals(CellRows(1, 1, 2), cellRows(listOf(0), 3))
        assertEquals(CellRows(2, 1, 0), cellRows(listOf(0, 1), 1))
        // A third bar has no line of its own, so it joins the count.
        assertEquals(CellRows(2, 0, 2), cellRows(listOf(0, 1, 2), 1))
    }
}
