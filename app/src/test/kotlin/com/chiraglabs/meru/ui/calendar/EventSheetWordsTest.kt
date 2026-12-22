package com.chiraglabs.meru.ui.calendar

import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.calendar.EventDraft
import com.chiraglabs.meru.calendar.EventNow
import com.chiraglabs.meru.calendar.Hold
import com.chiraglabs.meru.data.Lead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Times and words in the add, edit and move sheets, from the approved boards of phase B. */
class EventSheetWordsTest {
    private val zone = ZoneId.of("America/New_York")
    private val today = LocalDate.parse("2026-12-22")
    private fun source(name: String, canEdit: Boolean = true, syncOn: Boolean = true) = CalendarSource(1, name, "sam@example.com", name, 0, canEdit, syncOn)
    private val work = source("Work")
    private fun day(date: String) = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun at(time: String) = LocalDateTime.parse(time).atZone(zone).toInstant().toEpochMilli()
    private val slides = EventDraft("Prepare slides", at("2026-12-22T17:00"), at("2026-12-22T17:30"), lead = 10)

    @Test fun aTimeOnTheClockStaysThatTimeWhenTheClocksChange() {
        assertEquals(at("2026-12-22T17:00"), clockMoment(day("2026-12-22"), 17 * 60, zone))
        assertEquals("spring forward", at("2027-03-14T17:00"), clockMoment(day("2027-03-14"), 17 * 60, zone))
        assertEquals("after midnight is the next day", at("2026-12-23T01:00"), clockMoment(day("2026-12-22"), 25 * 60, zone))
    }

    @Test fun anEndBeforeTheStartIsTheNextDay() {
        assertEquals(45, lengthTo(17 * 60, 17 * 60 + 45))
        assertEquals(3 * 60, lengthTo(23 * 60, 2 * 60))
        assertNull("no length at all", lengthTo(17 * 60, 17 * 60))
    }

    @Test fun whatWasAddedSaysItsTimeAndReminder() {
        assertEquals("5–5:30 pm · reminder at 4:50 pm", addedWords(slides, today, false, true, zone))
        assertEquals("17:00–17:30 · no reminder", addedWords(slides.copy(lead = Lead.NONE), today, true, true, zone))
        assertEquals("Tomorrow, 5–5:30 pm · reminder at 4:50 pm", addedWords(slides, today.minusDays(1), false, true, zone))
        val utc = LocalDate.parse("2026-12-24").atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals("Thu 24 Dec, all day", addedWords(EventDraft("Holiday", utc, utc + 86_400_000, allDay = true), today, false, true, zone))
        assertEquals("Saved on this phone. Google gets it once you’re online.", addedWords(slides, today, false, false, zone))
    }

    @Test fun calendarsThatCantTakeAnEventAreNamed() {
        val football = source("Football", canEdit = false); val old = source("Old", syncOn = false)
        assertEquals("Football isn’t listed because it can only be seen.", unlistedWords(listOf(work, football)))
        assertEquals("Football and Holidays aren’t listed because they can only be seen.", unlistedWords(listOf(football, source("Holidays", canEdit = false))))
        assertEquals("Old isn’t listed because its sync is off on this phone.", unlistedWords(listOf(work, old)))
        assertEquals("", unlistedWords(listOf(work)))
    }

    @Test fun eachHoldSaysWhy() {
        assertEquals("It repeats, so change it in Google Calendar" to "There you can pick just this day or all of them.", holdWords(Hold.REPEATS, 0))
        assertEquals("4 people are invited" to "Google Calendar lets you choose whether to tell them.", holdWords(Hold.GUESTS, 4))
        assertEquals("1 other person is invited", holdWords(Hold.GUESTS, 1)?.first)
        assertEquals("You can see this calendar but not change it" to "", holdWords(Hold.SEE_ONLY, 0))
        assertNull(holdWords(Hold.NONE, 0))
    }

    @Test fun anOverlapNamesTheThingAndItsTime() {
        val busy = CalEvent(2, at("2026-12-22T16:00"), at("2026-12-22T17:00"), false, "Busy", "", null, false, source("Personal"), true)
        val block = DayBlock("b", "Busy", 960, 1020, BlockLook.EVENT, "", event = busy)
        val task = DayBlock("t", "Send invoice", 960, 990, BlockLook.TASK, "")
        assertEquals("Overlaps Busy, 4–5 pm" to "Personal", overlapNote(listOf(block), false))
        assertEquals("Overlaps Busy, 4–5 pm, and 1 more" to "Personal", overlapNote(listOf(block, task), false))
        assertNull(overlapNote(emptyList(), false))
    }

    @Test fun movingKeepsTheRealLength() {
        val now = EventNow("Client call", "", at("2026-12-22T14:00"), at("2026-12-22T14:45"), false)
        assertEquals(at("2026-12-22T15:30") to at("2026-12-22T16:15"), movedTo(now, day("2026-12-22"), 15 * 60 + 30, zone))
    }
}
