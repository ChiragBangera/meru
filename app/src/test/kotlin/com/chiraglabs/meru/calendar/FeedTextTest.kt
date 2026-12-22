package com.chiraglabs.meru.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** What Meru says is in a calendar file, on Tuesday 22 December 2026 at noon in Kolkata. Every calendar here is made up. */
class FeedTextTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = LocalDateTime.of(2026, 12, 22, 12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun file(vararg events: String, head: String = "X-WR-CALNAME:Riverside Theatre") =
        (listOf("BEGIN:VCALENDAR", "VERSION:2.0") + head.split("\n").filter { it.isNotEmpty() } + events.flatMap { listOf("BEGIN:VEVENT") + it.trimIndent().split("\n") + "END:VEVENT" } + "END:VCALENDAR").joinToString("\r\n")
    private fun read(vararg events: String, head: String = "X-WR-CALNAME:Riverside Theatre") = FeedText.read(file(*events, head = head), now, zone)!!
    private fun FeedEvent.at() = Instant.ofEpochMilli(begin).atZone(if (allDay || !timeKnown) ZoneOffset.UTC else zone).toLocalDateTime().toString()
    private fun Feed.starts() = next.map { it.at() }

    @Test fun aSeason() {
        val f = read("SUMMARY:Old play\nDTSTART:20260110T190000Z\nDTEND:20260110T210000Z", "SUMMARY:The Tempest\nDTSTART:20270110T140000Z\nDTEND:20270110T163000Z", "SUMMARY:Hamlet\nDTSTART:20270627T140000Z\nDURATION:PT2H30M")
        assertEquals("Riverside Theatre", f.name)
        assertEquals(2, f.coming)
        assertEquals(LocalDate.of(2027, 1, 10), f.first)
        assertEquals(LocalDate.of(2027, 6, 27), f.last)
        assertEquals("The Tempest", f.next.first().title)
        assertEquals("2027-01-10T19:30", f.next.first().at())
        assertEquals(150 * 60_000L, f.next[1].end - f.next[1].begin)
        assertFalse(f.endless || f.unsure)
    }

    @Test fun foldedLinesAndEscapes() {
        val f = FeedText.read("\uFEFFbegin:vcalendar\nX-WR-CALNAME;X=1:Tea\\, cake \n & talk\nBEGIN:VEVENT\nSUMMARY;LANGUAGE=en:Scones\\; ja\r\n\tm\\nand \\\\ cream\nDTSTART;VALUE=DATE:20270101\nEND:VEVENT\nEND:VCALENDAR", now, zone)!!
        assertEquals("Tea, cake & talk", f.name)
        assertEquals("Scones; jam and \\ cream", f.next.single().title)
    }

    @Test fun timeZones() {
        val f = read("SUMMARY:A\nDTSTART;TZID=America/New_York:20270110T090000", "SUMMARY:B\nDTSTART;TZID=\"/a.example/20200101_1/Europe/London\":20270111T090000", "SUMMARY:C\nDTSTART:20270112T090000")
        assertEquals(listOf("2027-01-10T19:30", "2027-01-11T14:30", "2027-01-12T09:00"), f.starts())
        val g = read("SUMMARY:C\nDTSTART:20270112T090000", head = "X-WR-TIMEZONE:Europe/London")
        assertEquals(listOf("2027-01-12T14:30"), g.starts())
        val fixed = read("SUMMARY:D\nDTSTART;TZID=Island:20270112T090000", head = "BEGIN:VTIMEZONE\nTZID:Island\nBEGIN:STANDARD\nDTSTART:19700101T000000\nTZOFFSETFROM:+1000\nTZOFFSETTO:+1000\nEND:STANDARD\nEND:VTIMEZONE")
        assertEquals(listOf("2027-01-12T04:30"), fixed.starts())
        val windows = FeedText.read(file("SUMMARY:E\nDTSTART;TZID=GMT Standard Time:20270112T090000"), now, zone) { if (it == "GMT Standard Time") "Europe/London" else null }!!
        assertEquals(listOf("2027-01-12T14:30"), windows.starts())
    }

    @Test fun anUnknownTimeZoneGivesADateWithoutATime() {
        val e = read("SUMMARY:A\nDTSTART;TZID=Nowhere:20270110T090000\nDTEND;TZID=Nowhere:20270110T100000").next.single()
        assertFalse(e.timeKnown)
        assertEquals("2027-01-10T00:00", e.at())
    }

    @Test fun allDay() {
        val f = read("SUMMARY:Holiday\nDTSTART;VALUE=DATE:20270215\nDTEND;VALUE=DATE:20270220", "SUMMARY:Bins\nDTSTART:20270104")
        assertEquals(listOf("Bins", "Holiday"), f.next.map { it.title })
        assertTrue(f.next.all { it.allDay })
        assertEquals("the end isn't part of it", LocalDate.of(2027, 2, 19), f.last)
        assertEquals("today still counts", 1, read("SUMMARY:T\nDTSTART;VALUE=DATE:20261222\nDTEND;VALUE=DATE:20261223").coming)
        assertEquals(0, read("SUMMARY:T\nDTSTART;VALUE=DATE:20261221\nDTEND;VALUE=DATE:20261222").coming)
    }

    @Test fun repeats() {
        assertEquals(3, read("SUMMARY:W\nDTSTART:20270105T100000Z\nRRULE:FREQ=WEEKLY;COUNT=3").coming)
        val until = read("SUMMARY:W\nDTSTART:20270105T100000Z\nRRULE:FREQ=WEEKLY;UNTIL=20270119T100000Z")
        assertEquals(3, until.coming); assertEquals(LocalDate.of(2027, 1, 19), until.last)
        assertEquals("counted from the first, not from today", 2, read("SUMMARY:W\nDTSTART:20261215T100000Z\nRRULE:FREQ=WEEKLY;COUNT=3").coming)
        val days = read("SUMMARY:W\nDTSTART:20270104T100000Z\nRRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE;COUNT=4")
        assertEquals(LocalDate.of(2027, 1, 20), days.last)
        assertEquals(listOf("2027-01-31T00:00", "2027-03-31T00:00", "2027-05-31T00:00"), read("SUMMARY:M\nDTSTART;VALUE=DATE:20270131\nRRULE:FREQ=MONTHLY;COUNT=4").starts())
        assertEquals(listOf("2027-01-31T00:00", "2027-02-28T00:00", "2027-03-31T00:00"), read("SUMMARY:M\nDTSTART;VALUE=DATE:20270131\nRRULE:FREQ=MONTHLY;BYMONTHDAY=-1;COUNT=4").starts())
        assertEquals(listOf("2027-01-12T00:00", "2027-02-09T00:00", "2027-03-09T00:00"), read("SUMMARY:M\nDTSTART;VALUE=DATE:20270112\nRRULE:FREQ=MONTHLY;BYDAY=2TU;COUNT=4").starts())
        assertEquals(listOf("2027-01-29T00:00", "2027-02-26T00:00", "2027-03-31T00:00"), read("SUMMARY:M\nDTSTART;VALUE=DATE:20270129\nRRULE:FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1;COUNT=4").starts())
        assertEquals(listOf("2027-11-25T00:00", "2028-11-23T00:00"), read("SUMMARY:Y\nDTSTART;VALUE=DATE:20261126\nRRULE:FREQ=YEARLY;BYMONTH=11;BYDAY=4TH;COUNT=3").starts())
        assertEquals(listOf("2028-02-29T00:00"), read("SUMMARY:Y\nDTSTART;VALUE=DATE:20240229\nRRULE:FREQ=YEARLY;COUNT=2").starts())
    }

    @Test fun oneWithoutAnEnd() {
        val f = read("SUMMARY:Full moon\nDTSTART;VALUE=DATE:20200106\nRRULE:FREQ=WEEKLY")
        assertTrue(f.endless)
        assertEquals("a year of them", 52, f.coming)
        assertEquals("2026-12-28T00:00", f.next.first().at())
    }

    @Test fun daysLeftOutMovedAndCancelled() {
        val f = read(
            "UID:1\nSUMMARY:Choir\nDTSTART;TZID=Europe/London:20270105T180000\nRRULE:FREQ=WEEKLY;COUNT=4\nEXDATE;TZID=Europe/London:20270112T180000\nRDATE;TZID=Europe/London:20270107T180000",
            "UID:1\nRECURRENCE-ID;TZID=Europe/London:20270119T180000\nSUMMARY:Choir, moved\nDTSTART;TZID=Europe/London:20270120T180000",
            "UID:1\nRECURRENCE-ID;TZID=Europe/London:20270126T180000\nSTATUS:CANCELLED\nSUMMARY:Choir\nDTSTART;TZID=Europe/London:20270126T180000",
            "UID:2\nSTATUS:CANCELLED\nSUMMARY:Off\nDTSTART:20270106T180000Z",
        )
        assertEquals(3, f.coming)
        assertEquals(listOf("Choir", "Choir", "Choir, moved"), f.next.map { it.title })
        assertEquals(listOf("2027-01-05T23:30", "2027-01-07T23:30", "2027-01-20T23:30"), f.starts())
    }

    @Test fun oneBrokenEventDoesNotLoseTheOthers() {
        val f = read("SUMMARY:No date", "SUMMARY:Bad\nDTSTART:tomorrow", "SUMMARY:Odd\nDTSTART:20271399T000000Z", "SUMMARY:Far\nDTSTART:99990101T000000Z", "SUMMARY:Good\nDTSTART:20270110T140000Z\nDTEND:nonsense")
        assertEquals(listOf("Good"), f.next.map { it.title })
        assertEquals(1, f.coming)
        assertNotNull("cut off in the middle", FeedText.read(file("SUMMARY:Good\nDTSTART:20270110T140000Z").dropLast(20), now, zone))
    }

    @Test fun aRepeatMeruDoesNotKnowIsNotOver() {
        val f = read("SUMMARY:Odd\nDTSTART:20200110T140000Z\nRRULE:FREQ=YEARLY;BYWEEKNO=20")
        assertTrue(f.unsure)
        assertEquals(0, f.coming)
    }

    @Test fun onlyOldOnes() {
        val f = read("SUMMARY:A\nDTSTART:20200904T100000Z", "SUMMARY:B\nDTSTART:20200906T100000Z")
        assertEquals(0, f.coming); assertEquals(2, f.past)
        assertEquals(LocalDate.of(2020, 9, 4), f.first); assertEquals(LocalDate.of(2020, 9, 6), f.last)
        assertTrue(f.next.isEmpty())
    }

    @Test fun nothingInItAndNoName() {
        val f = read(head = "")
        assertNull(f.name)
        assertEquals(0, f.coming + f.past)
        assertNull(f.first)
        assertEquals("council.example", read(head = "X-WR-CALNAME:https://council.example/x/9f8b7c6d5e4f3a2b1c0d.ics").name)
        assertEquals("Named the newer way", read(head = "NAME:Named the newer way").name)
    }

    @Test fun anotherLanguage() = assertEquals("Családi ünnep 🎉", read("SUMMARY:Családi ünnep 🎉\nDTSTART;VALUE=DATE:20270104").next.single().title)

    @Test fun whatIsNotACalendar() {
        for (text in listOf("", "<!doctype html><html><body>BEGIN:VCALENDAR</body></html>", "{\"events\":[]}", "hello")) assertNull(text, FeedText.read(text, now, zone))
    }

    @Test fun wordsAreCutAndCannotPlayTricks() {
        val f = read("SUMMARY:\u202Eevil\u0007\u200B name\nDTSTART;VALUE=DATE:20270104", "SUMMARY:${"long ".repeat(100)}\nDTSTART;VALUE=DATE:20270105", head = "X-WR-CALNAME:${"n".repeat(500)}")
        assertEquals("evil name", f.next.first().title)
        assertTrue(f.next[1].title.length <= 81)
        assertTrue(f.name!!.length <= 61)
    }

    @Test(timeout = 20_000) fun aFileMadeToKeepMeruBusyEnds() {
        val f = FeedText.read(file(*Array(20_000) { "UID:$it\nSUMMARY:x\nDTSTART;VALUE=DATE:19000101\nRRULE:FREQ=DAILY" }), now, zone)!!
        assertTrue(f.unsure)
    }
}
