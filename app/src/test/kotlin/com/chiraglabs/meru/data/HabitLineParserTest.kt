package com.chiraglabs.meru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitLineParserTest {

    private fun parse(line: String, habits: List<Pair<Long, String>> = emptyList()) = HabitLineParser.parse(line, habits)

    @Test
    fun `an everyday word is part of the name, not a time`() {
        val r = parse("Meditate 20 min after coffee")
        assertEquals("Meditate after coffee", r.name)
        assertEquals(TrackingMode.MINUTES, r.tracking)
        assertEquals(20, r.target)
        assertNull(r.anchor)
        assertEquals(listOf("20 min"), r.heard)
    }

    @Test
    fun `a count`() {
        val r = parse("Read 20 pages")
        assertEquals("Read", r.name)
        assertEquals(TrackingMode.COUNT, r.tracking)
        assertEquals("pages", r.unit)
    }

    @Test
    fun `times a week at a clock time`() {
        val r = parse("Run 3 times a week at 6 am")
        assertEquals("Run", r.name)
        assertEquals(FrequencyMode.WEEKLY, r.frequency)
        assertEquals(3, r.timesPerWeek)
        assertEquals(6 * 60, r.clockMinute)
        assertNull(r.tracking)
    }

    @Test
    fun `after another habit`() {
        val r = parse("Journal after Meditate", habits = listOf(9L to "Meditate"))
        assertEquals("Journal", r.name)
        assertEquals(9L, r.anchor!!.habitId)
        assertEquals("after Meditate", r.heard.single())
    }

    @Test
    fun `of is dropped from counts`() {
        val r = parse("Drink 8 glasses of water on weekdays")
        assertEquals("Drink water", r.name)
        assertEquals(8, r.target)
        assertEquals("1,2,3,4,5", r.weekdays)
    }

    @Test
    fun `a plain name is just a name`() {
        val r = parse("floss")
        assertEquals("Floss", r.name)
        assertTrue(r.heard.isEmpty())
    }

    @Test
    fun `pm and minutes on the clock`() {
        assertEquals(21 * 60 + 30, parse("Stretch at 9:30pm").clockMinute)
    }
}
