package com.chiraglabs.meru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** When a reminder rings, and what the row says about it (canvas "Meru one calendar, phase B", Reminders). */
class LeadTest {
    private val zone = ZoneId.of("America/New_York")
    private fun at(time: String) = LocalDateTime.parse("2026-12-$time").atZone(zone).toInstant().toEpochMilli()
    private val five = at("22T17:00")
    private val noon = at("22T12:00")

    @Test fun tappingGoesDownToNoneAndRoundAgain() {
        assertEquals(listOf(30, 15, 10, 5, Lead.AT_START, Lead.NONE, 30), generateSequence(30, Lead::next).take(7).toList())
    }

    @Test fun aLeadOfAnotherSizeJoinsTheSteps() {
        assertEquals(15, Lead.next(20))
        assertEquals(30, Lead.next(24 * 60))
        assertEquals(Lead.AT_START, Lead.next(3))
    }

    @Test fun eachLeadHasPlainWords() {
        assertEquals(
            listOf("30 min before", "10 min before", "When it starts", "No reminder", "1 h before", "1 h 30 m before", "1 day before", "2 days before"),
            listOf(30, 10, 0, Lead.NONE, 60, 90, 1440, 2880).map(Lead::words),
        )
    }

    @Test fun aLeadThatHasPassedFallsToTheStart() {
        assertEquals(10, Lead.fit(10, five, noon))
        assertEquals(Lead.AT_START, Lead.fit(10, five, at("22T16:55")))
        assertEquals("the moment itself has passed too", Lead.AT_START, Lead.fit(10, five, at("22T16:50")))
    }

    @Test fun aStartInThePastNeverRings() {
        assertEquals(Lead.NONE, Lead.fit(10, five, five))
        assertEquals(Lead.NONE, Lead.fit(Lead.AT_START, five, at("22T18:00")))
        assertEquals(Lead.NONE, Lead.fit(Lead.NONE, five, noon))
    }

    @Test fun ringsThatLongBefore() {
        assertEquals(at("22T16:50"), Lead.at(10, five))
        assertEquals(five, Lead.at(Lead.AT_START, five))
        assertNull(Lead.at(Lead.NONE, five))
    }

    @Test fun theRowSaysWhenAndWho() {
        fun line(lead: Int, start: Long = five, now: Long = noon, is24: Boolean = false) = leadLine(lead, start, now, is24, "Google", zone)
        assertEquals("At 4:50 pm, by Google", line(10))
        assertEquals("At 16:50, by Google", line(10, is24 = true))
        assertEquals("At 5 pm, by Google", line(Lead.AT_START))
        assertEquals("Nothing will ring", line(Lead.NONE))
        assertEquals("10 min before has passed, so at 1:15 pm", line(10, at("22T13:15"), at("22T13:10")))
        assertEquals("It has already started, so nothing will ring", line(10, five, at("22T18:00")))
        assertEquals("nothing was asked for", "Nothing will ring", line(Lead.NONE, five, at("22T18:00")))
        assertEquals("At 11:55 pm the day before, by Google", line(10, at("23T00:05")))
        assertEquals("At 5 pm on Sun 20 Dec, by Google", line(2 * 1440, five, at("19T12:00")))
    }

    @Test fun tappingSkipsWhatCantRingAnyMore() {
        fun taps(from: Int, now: Long) = generateSequence(from) { Lead.step(it, five, now) }.drop(1).take(4).toList()
        assertEquals(listOf(5, Lead.AT_START, Lead.NONE, 30), taps(10, noon))
        assertEquals("10 shows as the start, so none comes next", listOf(Lead.NONE, 5, Lead.AT_START, Lead.NONE), taps(10, at("22T16:52")))
        assertEquals(listOf(Lead.NONE, Lead.NONE), taps(10, at("22T18:00")).take(2))
    }

    @Test fun aMovedTaskKeepsEverythingButItsTime() {
        val task = TaskEntity(id = 1, title = "Send invoice", dueAt = noon, durationMinutes = 45, reminderEnabled = true, remindBefore = 10)
        assertEquals(task.copy(dueAt = five), task.movedTo(five, noon))
        assertEquals("ten minutes before has passed", Lead.AT_START, task.movedTo(five, at("22T16:55")).remindBefore)
        assertNull("older tasks ring at their time", task.copy(remindBefore = null).movedTo(five, noon).remindBefore)
    }
}
