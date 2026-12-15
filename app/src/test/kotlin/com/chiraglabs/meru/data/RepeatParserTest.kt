package com.chiraglabs.meru.data

import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RepeatParserTest {

    private fun p(s: String) = RepeatParser.parse(s)

    @Test
    fun `the Recurring board's line`() {
        val r = p("Pay rent every month on the 6th at 6pm")!!
        assertEquals("Pay rent", r.title)
        assertEquals(TaskRepeat(TaskRepeat.Freq.MONTHLY, monthDay = 6), r.repeat)
        assertEquals(18 * 60, r.minute)
        assertEquals("every month on the 6th at 6pm", r.phrase)
    }

    @Test
    fun `everyday words`() {
        assertEquals(TaskRepeat(TaskRepeat.Freq.DAILY), p("Floss daily")!!.repeat)
        assertEquals(TaskRepeat(TaskRepeat.Freq.DAILY), p("Floss every day")!!.repeat)
        assertEquals(TaskRepeat(TaskRepeat.Freq.WEEKLY, days = TaskRepeat.WEEKDAYS), p("Stand-up weekdays 9:30am")!!.repeat)
        assertEquals(9 * 60 + 30, p("Stand-up weekdays 9:30am")!!.minute)
        assertEquals(TaskRepeat(TaskRepeat.Freq.WEEKLY, days = listOf(DayOfWeek.THURSDAY)), p("Bins every Thursday")!!.repeat)
        assertEquals(TaskRepeat(TaskRepeat.Freq.WEEKLY, interval = 2, days = listOf(DayOfWeek.THURSDAY)), p("Bins every other thursday")!!.repeat)
        assertEquals(
            TaskRepeat(TaskRepeat.Freq.WEEKLY, days = listOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)),
            p("Gym every mon and thu at 7am")!!.repeat,
        )
        assertEquals(TaskRepeat(TaskRepeat.Freq.MONTHLY, monthDay = 1), p("Rent on the 1st of every month")!!.repeat)
        assertEquals(TaskRepeat(TaskRepeat.Freq.YEARLY, month = 3, monthDay = 3), p("Mum's birthday every year on mar 3")!!.repeat)
        assertEquals(TaskRepeat(TaskRepeat.Freq.DAILY, interval = 3), p("Check tyres every 3 days")!!.repeat)
    }

    @Test
    fun `after I finish`() {
        assertEquals(TaskRepeat(TaskRepeat.Freq.AFTER, afterDays = 3), p("Water plants every 3 days after I finish")!!.repeat)
        assertEquals(TaskRepeat(TaskRepeat.Freq.AFTER, afterDays = 42), p("Haircut 6 weeks after I finish")!!.repeat)
        assertEquals("Haircut", p("Haircut 6 weeks after I finish")!!.title)
    }

    @Test
    fun `a time before the repeat`() {
        val r = p("Pay rent at 6pm every month")!!
        assertEquals("Pay rent", r.title)
        assertEquals(18 * 60, r.minute)
    }

    @Test
    fun `words that only look like repeats stay text`() {
        assertNull(p("Write weekly report"))
        assertNull(p("Take a day"))
        assertNull(p("Read 3 days"))
        assertNull(p("Daily"))
        assertNull(p("Call mom tomorrow 6pm"))
    }
}
