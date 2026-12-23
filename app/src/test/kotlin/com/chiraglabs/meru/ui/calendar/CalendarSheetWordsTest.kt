package com.chiraglabs.meru.ui.calendar

import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.calendar.Choice
import com.chiraglabs.meru.calendar.Coverage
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
        val shown = Choice(work.key, "Work", false)
        val busy = shown.copy(busyOnly = true)
        assertEquals("Titles shown", sourceWords(work, shown))
        assertEquals("Only “Busy”", sourceWords(work, busy))
        assertEquals("Only “Busy”", sourceWords(work.copy(sharedAsBusy = true, canEdit = false), shown))
        assertEquals("Can’t be changed here, only seen", sourceWords(work.copy(canEdit = false), shown))
        assertEquals("Titles shown · leaves your time free", sourceWords(work, shown.copy(takesTime = false)))
        assertEquals("Titles shown", sourceWords(work, shown.copy(takesTime = true)))
        assertEquals("Sync is off, so nothing new arrives", sourceWords(work.copy(syncOn = false), busy))
        assertNull("a calendar that's off shows nothing", sourceWords(work, null))
        assertEquals("Sync is off", sourceWords(work.copy(syncOn = false), null))
    }

    @Test fun oneSwitchForEverythingInAnAccount() {
        val home = work.copy(id = 2, key = "h", name = "Home", syncOn = false)
        val other = work.copy(id = 3, key = "o", account = "alex@example.com", name = "Alex")
        val mine = listOf(work, home)
        val before = mapOf("w" to Choice("w", "Work", busyOnly = true, takesTime = false), "o" to Choice("o", "Alex", false))
        assertEquals(false, allShown(mine, before))
        val on = showAll(mine, before, true)
        assertEquals("what was set for one stays", before["w"], on["w"])
        assertEquals("one that isn't syncing is shown too", Choice("h", "Home", false), on["h"])
        assertTrue(allShown(mine, on))
        val off = showAll(mine, on, false)
        assertEquals("the other account is left alone", setOf("o"), off.keys)
        assertEquals("one calendar has its own switch already", listOf(true, false), listOf(mine, listOf(other)).map(::hasAllSwitch))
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

    @Test fun aCalendarThatFollowsALinkSaysSo() {
        val football = work.copy(key = "sam@example.com\nabc@import.calendar.google.com", name = "Football", canEdit = false)
        val shown = Choice(football.key, "Football", false)
        assertEquals("Follows a link · leaves your time free", sourceWords(football, shown))
        assertEquals("Follows a link · takes up your time", sourceWords(football, shown.copy(takesTime = true)))
        assertEquals("Only “Busy” · leaves your time free", sourceWords(football, shown.copy(busyOnly = true)))
        assertEquals("Follows a link", sourceWords(football, null))
        assertEquals("Its 2 reminders will stop", sourceWords(football, null, reminders = 2))
        assertEquals("Its reminder will stop", sourceWords(football, null, reminders = 1))
    }

    @Test fun howFarAFollowedCalendarGoesIsNeverAGuess() {
        val google = "Google decides when to check the link for changes, and Meru can’t hurry it."
        assertEquals("Events here run until 24 May. $google", coverageWords(Coverage.Until(LocalDate.parse("2027-05-24")), today))
        assertEquals("Events here go on for a year or more. $google", coverageWords(Coverage.Until(LocalDate.parse("2027-12-20")), today))
        assertEquals("Nothing coming up. That’s normal between seasons, but a new season may use a new link.", coverageWords(Coverage.Nothing, today))
        assertEquals("the phone can't say", google, coverageWords(null, today))
    }

    @Test fun eachAccountSaysHowManyCalendarsAreHere() {
        assertEquals("1 calendar here", hereWords(1, phoneSyncs = true))
        assertEquals("3 calendars here", hereWords(3, phoneSyncs = true))
        assertEquals("3 calendars here · sync is off on this phone", hereWords(3, phoneSyncs = false))
    }
}
