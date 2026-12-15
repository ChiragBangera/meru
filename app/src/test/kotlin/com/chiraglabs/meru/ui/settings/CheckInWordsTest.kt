package com.chiraglabs.meru.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** Settings › Bead & card: the Check-ins row says which of the three are on. */
class CheckInWordsTest {
    @Test
    fun `names what is on, in the day's order`() {
        assertEquals("Morning, evening and Sunday", checkInWords(morning = true, evening = true, sunday = true))
        assertEquals("Morning and Sunday", checkInWords(morning = true, evening = false, sunday = true))
        assertEquals("Evening and Sunday", checkInWords(morning = false, evening = true, sunday = true))
        assertEquals("Sunday", checkInWords(morning = false, evening = false, sunday = true))
        assertEquals("Off", checkInWords(morning = false, evening = false, sunday = false))
    }
}
