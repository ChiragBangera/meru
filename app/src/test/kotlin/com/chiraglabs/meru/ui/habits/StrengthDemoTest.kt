package com.chiraglabs.meru.ui.habits

import org.junit.Assert.assertEquals
import org.junit.Test

class StrengthDemoTest {
    @Test
    fun `board's starting misses give 69 percent and a 5 day streak`() {
        val (vals, streaks) = strengthDemo(STRENGTH_DEMO_MISSES)
        assertEquals(69, Math.round(vals.last() * 100).toInt())
        assertEquals(5, streaks.last())
    }

    @Test
    fun `a steady month reaches about 80 percent`() {
        val (vals, streaks) = strengthDemo(emptySet())
        assertEquals(80, Math.round(vals.last() * 100).toInt())
        assertEquals(30, streaks.last())
    }

    @Test
    fun `a miss on the last day zeroes the streak but not strength`() {
        val (vals, streaks) = strengthDemo(setOf(29))
        assertEquals(0, streaks.last())
        assertEquals(true, vals.last() > 0.7)
    }
}
