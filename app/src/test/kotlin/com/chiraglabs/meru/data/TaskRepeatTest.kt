package com.chiraglabs.meru.data

import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskRepeatTest {

    private val oct19 = LocalDate.of(2026, 10, 19) // a Monday

    @Test
    fun `next three of monthly on the 6th`() {
        val r = TaskRepeat(TaskRepeat.Freq.MONTHLY, monthDay = 6)
        assertEquals(
            listOf(LocalDate.of(2026, 11, 6), LocalDate.of(2026, 12, 6), LocalDate.of(2027, 1, 6)),
            r.upcoming(anchor = oct19, from = oct19, n = 3),
        )
    }

    @Test
    fun `monthly on the 31st lands on the last day of short months`() {
        val r = TaskRepeat(TaskRepeat.Freq.MONTHLY, monthDay = 31)
        assertEquals(
            listOf(LocalDate.of(2026, 10, 31), LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 31), LocalDate.of(2027, 2, 28)),
            r.upcoming(oct19, oct19, 5),
        )
    }

    @Test
    fun `weekly with no day keeps the anchor's weekday and honours the interval`() {
        val r = TaskRepeat(TaskRepeat.Freq.WEEKLY, interval = 2)
        assertEquals(listOf(oct19, oct19.plusWeeks(2), oct19.plusWeeks(4)), r.upcoming(oct19, oct19, 3))
    }

    @Test
    fun `weekdays skip the weekend`() {
        val r = TaskRepeat(TaskRepeat.Freq.WEEKLY, days = TaskRepeat.WEEKDAYS)
        val fri = LocalDate.of(2026, 10, 23)
        assertEquals(LocalDate.of(2026, 10, 26), r.nextDue(due = fri, doneOn = fri))
    }

    @Test
    fun `a late tick moves on to the first day not already past`() {
        val r = TaskRepeat(TaskRepeat.Freq.DAILY)
        // Due Oct 15, ticked Oct 19: the next one is today, not Oct 16.
        assertEquals(oct19, r.nextDue(LocalDate.of(2026, 10, 15), oct19))
        // An early tick goes to the day after the due day.
        assertEquals(oct19.plusDays(2), r.nextDue(oct19.plusDays(1), oct19))
    }

    @Test
    fun `after I finish counts from the tick`() {
        val r = TaskRepeat(TaskRepeat.Freq.AFTER, afterDays = 3)
        assertEquals(oct19.plusDays(3), r.nextDue(LocalDate.of(2026, 10, 1), oct19))
        assertEquals("3 days after I finish", r.words())
        assertEquals("6 weeks after I finish", TaskRepeat(TaskRepeat.Freq.AFTER, afterDays = 42).words())
    }

    @Test
    fun `ends after a count or on a date`() {
        val counted = TaskRepeat(TaskRepeat.Freq.DAILY, count = 2)
        assertEquals(oct19.plusDays(1), counted.nextDue(oct19, oct19))
        assertNull(counted.forNext().nextDue(oct19.plusDays(1), oct19.plusDays(1)))
        val until = TaskRepeat(TaskRepeat.Freq.WEEKLY, until = oct19.plusDays(10))
        assertEquals(oct19.plusWeeks(1), until.nextDue(oct19, oct19))
        assertNull(until.nextDue(oct19.plusWeeks(1), oct19.plusWeeks(1)))
    }

    @Test
    fun `rule round trip keeps ends`() {
        val r = TaskRepeat(TaskRepeat.Freq.WEEKLY, interval = 2, days = listOf(DayOfWeek.SATURDAY), until = LocalDate.of(2027, 3, 1), count = null)
        assertEquals("FREQ=WEEKLY;INTERVAL=2;BYDAY=SA;UNTIL=20270301", r.toRule())
        assertEquals(r, TaskRepeat.parse(r.toRule()))
        assertEquals(5, TaskRepeat.parse("FREQ=DAILY;COUNT=5")!!.count)
    }

    @Test
    fun `yearly on a date`() {
        val r = TaskRepeat(TaskRepeat.Freq.YEARLY, month = 3, monthDay = 3)
        assertEquals(LocalDate.of(2027, 3, 3), r.upcoming(oct19, oct19, 1).single())
        assertEquals("Yearly on Mar 3", r.words())
    }

    @Test
    fun `edit row words`() {
        assertEquals("Weekly on Saturday", TaskRepeat(TaskRepeat.Freq.WEEKLY, days = listOf(DayOfWeek.SATURDAY)).rowWords())
        assertEquals("Monthly on the 6th", TaskRepeat(TaskRepeat.Freq.MONTHLY, monthDay = 6).rowWords())
    }
}
