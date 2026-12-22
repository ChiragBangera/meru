package com.chiraglabs.meru.ui.calendar

import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** What the calendar sheets and notices say, word for word from the approved boards. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class CalendarSheetWordsTest {
    private val zone = ZoneId.of("America/New_York")
    private val today = LocalDate.parse("2026-12-22")
    private val work = CalendarSource(1, "w", "sam@example.com", "Work", 0, canEdit = true, syncOn = true)
    private fun at(time: String) = LocalDateTime.parse(time).atZone(zone).toInstant().toEpochMilli()
    private fun utc(date: String) = LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun event(from: Long, to: Long, allDay: Boolean = false) = CalEvent(1, from, to, allDay, "Client call", "", null, false, work, false)

    @Test fun whenSaysTheDayAndTheTime() {
        assertEquals("Today, 2–2:45 pm", event(at("2026-12-22T14:00"), at("2026-12-22T14:45")).whenWords(today, false, zone))
        assertEquals("Tomorrow, 14:00–14:45", event(at("2026-12-23T14:00"), at("2026-12-23T14:45")).whenWords(today, true, zone))
        assertEquals("Thu 24 Dec, 5–8 pm", event(at("2026-12-24T17:00"), at("2026-12-24T20:00")).whenWords(today, false, zone))
        assertEquals("Today, all day", event(utc("2026-12-22"), utc("2026-12-23"), true).whenWords(today, false, zone))
        assertEquals("Mon 21 Dec to Sun 3 Jan", event(utc("2026-12-21"), utc("2027-01-04"), true).whenWords(today, false, zone))
        assertEquals("Today, 10 pm to tomorrow, 6 am", event(at("2026-12-22T22:00"), at("2026-12-23T06:00")).whenWords(today, false, zone))
    }

    @Test fun aCalendarSaysWhatWillBeSeen() {
        assertEquals("Titles shown", sourceWords(work, on = true, busyOnly = false))
        assertEquals("Only “Busy”", sourceWords(work, on = true, busyOnly = true))
        assertEquals("Only “Busy”", sourceWords(work.copy(sharedAsBusy = true, canEdit = false), on = true, busyOnly = false))
        assertEquals("Can’t be changed here, only seen", sourceWords(work.copy(canEdit = false), on = true, busyOnly = false))
        assertEquals("Sync is off on this phone", sourceWords(work.copy(syncOn = false), on = true, busyOnly = true))
        assertNull("a calendar that's off shows nothing", sourceWords(work, on = false, busyOnly = false))
    }

    @Test fun theButtonCountsTheCalendars() {
        assertEquals("Show 4 calendars", showWords(4, before = 0))
        assertEquals("Show 1 calendar", showWords(1, before = 3))
        assertEquals("Stop showing calendars", showWords(0, before = 2))
        assertEquals("Show calendars", showWords(0, before = 0))
    }

    @Test fun aCalendarThatCouldntBeReadIsNamed() {
        assertEquals("Work couldn’t be read", missingWords(listOf("Work")))
        assertEquals("Work and Family couldn’t be read", missingWords(listOf("Work", "Family")))
        assertEquals("3 calendars couldn’t be read", missingWords(listOf("Work", "Family", "Football")))
    }

    @Test fun overlapsAreTheOtherThingsAtThatTime() {
        val call = event(at("2026-12-22T14:00"), at("2026-12-22T14:45"))
        fun block(key: String, title: String, from: Int, to: Int, look: BlockLook, event: CalEvent? = null) =
            DayBlock(key = key, title = title, from = from, to = to, meta = "", look = look, event = event)
        val blocks = listOf(
            block("a", "Lunch", 780, 840, BlockLook.KEPT), // ends as the call starts
            block(call.key, "Client call", 840, 885, BlockLook.EVENT, call),
            block("t", "Send invoice", 870, 900, BlockLook.TASK),
        )
        assertEquals(listOf("Send invoice, 2:30 pm" to "A task in Meru"), overlapWords(call, blocks, false))
        assertTrue(overlapWords(call, blocks.take(2), false).isEmpty())
    }

    @Test fun aCalendarsColourStaysReadableOnTheEventsGrey() {
        val pale = 0xFFFFF3A0.toInt()
        val grey = 0xFFE6E1D8.toInt()
        assertTrue(contrast(pale, grey) < 3.0)
        assertTrue(contrast(readable(pale, grey, 0xFF1A1814.toInt()), grey) >= 3.0)
        val blue = 0xFF3F5BC4.toInt()
        assertEquals("a readable colour is left alone", blue, readable(blue, grey, 0xFF1A1814.toInt()))
    }

    @Test fun theWarningBeforeSavingNamesOnlyWhatTakesUpTime() {
        fun block(title: String, from: Int, to: Int, free: Boolean) = DayBlock(
            key = title, title = title, from = from, to = to, meta = "", look = BlockLook.EVENT,
            event = event(at("2026-12-22T14:00"), at("2026-12-22T14:45")).copy(free = free),
        )
        assertNull(overlapNote(listOf(block("City v Spurs", 1200, 1320, free = true)), false))
        assertEquals("Overlaps Call, 8–9 pm" to "Work", overlapNote(listOf(block("City v Spurs", 1200, 1320, free = true), block("Call", 1200, 1260, free = false)), false))
    }
}
