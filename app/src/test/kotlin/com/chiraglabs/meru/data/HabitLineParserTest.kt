package com.chiraglabs.meru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitLineParserTest {

    private val moments = DEFAULT_MOMENTS.mapIndexed { i, m -> m.copy(id = i + 1L) }
    private fun parse(line: String, habits: List<Pair<Long, String>> = emptyList()) =
        HabitLineParser.parse(line, moments, habits)

    @Test
    fun `time and moment`() {
        val r = parse("Meditate 20 min after coffee")
        assertEquals("Meditate", r.name)
        assertEquals(TrackingMode.MINUTES, r.tracking)
        assertEquals(20, r.target)
        assertEquals(2L, r.anchor!!.momentId)
        assertEquals(listOf("after coffee", "20 min"), r.heard)
    }

    @Test
    fun `count before an everyday word`() {
        val r = parse("Read 20 pages before bed")
        assertEquals("Read", r.name)
        assertEquals(TrackingMode.COUNT, r.tracking)
        assertEquals("pages", r.unit)
        assertTrue(r.anchor!!.before)
        assertEquals(7L, r.anchor!!.momentId)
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
