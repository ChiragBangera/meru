package com.chiraglabs.meru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class QuickAddParserTest {

    private val zone = ZoneId.of("Asia/Kolkata")

    /** Wednesday 2026-09-30, 10:00. */
    private val now = LocalDateTime.of(2026, 9, 30, 10, 0)

    private fun parse(text: String) = QuickAddParser.parse(text, now, zone)

    private fun due(r: QuickAddParser.Result?): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(r!!.dueAt), zone)

    @Test
    fun `tomorrow with a time`() {
        val r = parse("Call mom tomorrow 6pm")
        assertEquals("Call mom", r!!.title)
        assertEquals(LocalDateTime.of(2026, 10, 1, 18, 0), due(r))
        assertEquals("tomorrow 6pm", r.phrase)
    }

    @Test
    fun `date only uses the editor's default time`() {
        assertEquals(LocalDateTime.of(2026, 10, 1, 18, 0), due(parse("Pay rent tomorrow")))
        assertEquals(LocalDateTime.of(2026, 9, 30, 18, 0), due(parse("Pay rent today")))
    }

    @Test
    fun `weekday names mean the coming one`() {
        assertEquals(LocalDateTime.of(2026, 10, 2, 18, 0), due(parse("Submit report fri")))
        assertEquals(LocalDateTime.of(2026, 10, 5, 18, 0), due(parse("Submit report on Monday")))
        // Today's own weekday is today.
        assertEquals(LocalDateTime.of(2026, 9, 30, 18, 0), due(parse("Standup wednesday")))
    }

    @Test
    fun `next weekday and next week`() {
        // Said on a Wednesday: "next fri" is the Friday of next week.
        assertEquals(LocalDateTime.of(2026, 10, 9, 18, 0), due(parse("Dentist next fri")))
        assertEquals(LocalDateTime.of(2026, 10, 5, 18, 0), due(parse("Plan trip next week")))
    }

    @Test
    fun `time forms`() {
        assertEquals(LocalDateTime.of(2026, 9, 30, 19, 30), due(parse("Gym at 7:30pm")))
        assertEquals(LocalDateTime.of(2026, 9, 30, 18, 30), due(parse("Gym 18:30")))
        assertEquals(LocalDateTime.of(2026, 9, 30, 18, 0), due(parse("Gym at 6 pm")))
        assertEquals(LocalDateTime.of(2026, 9, 30, 19, 0), due(parse("Gym at 7")))
        assertEquals(LocalDateTime.of(2026, 9, 30, 12, 0), due(parse("Lunch with Sam at noon")))
        assertEquals(LocalDateTime.of(2026, 9, 30, 20, 0), due(parse("Call dad tonight")))
    }

    @Test
    fun `a time already passed today rolls to tomorrow`() {
        assertEquals(LocalDateTime.of(2026, 10, 1, 8, 0), due(parse("Run 8am")))
    }

    @Test
    fun `time before date also works`() {
        assertEquals(LocalDateTime.of(2026, 10, 1, 9, 0), due(parse("Send invoice 9am tomorrow")))
        assertEquals("Send invoice", parse("Send invoice 9am tomorrow")!!.title)
    }

    @Test
    fun `leaves ordinary titles alone`() {
        assertNull(parse("Buy 6 eggs"))
        assertNull(parse("Buy eggs 6"))
        assertNull(parse("Read Tomorrow and Tomorrow and Tomorrow again"))
        assertNull(parse("tomorrow"))
        assertNull(parse("Fix bug 404"))
        assertNull(parse("Watch The Day After Tomorrow movie"))
        assertNull(parse("Next steps"))
    }

    @Test
    fun `connector words before the date are dropped from the title`() {
        assertEquals("Meet Sam", parse("Meet Sam on fri")!!.title)
        assertEquals("Finish slides", parse("Finish slides by tomorrow")!!.title)
        assertNotNull(parse("Finish slides, tomorrow"))
        assertEquals("Finish slides", parse("Finish slides, tomorrow")!!.title)
    }
}
