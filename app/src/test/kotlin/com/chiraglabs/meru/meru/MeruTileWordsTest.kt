package com.chiraglabs.meru.meru

import com.chiraglabs.meru.ui.meru.MeruTile
import com.chiraglabs.meru.ui.settings.switchStateWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeruTileWordsTest {
    private val now = 1_000_000_000L
    private val min = 60_000L

    @Test fun outReadsOutOnTheBoard() {
        val w = MeruTile.tileWords(on = true, can = true, until = null, now = now, dnd = false, untilMinute = null, is24 = true)
        assertEquals("Out", w.subtitle)
        assertTrue(w.spoken.contains("tuck it for 1 hour"))
    }

    @Test fun hourTuckReadsTuckedFor1h() {
        val w = MeruTile.tileWords(true, true, now + 60 * min, now, false, 15 * 60 + 30, is24 = true)
        assertEquals("Tucked for 1 h", w.subtitle)
        assertTrue(w.spoken.contains("15:30"))
    }

    @Test fun longerTuckNamesItsTimeIn12h() {
        val w = MeruTile.tileWords(true, true, now + 600 * min, now, false, 7 * 60, is24 = false)
        assertTrue(w.subtitle.startsWith("Tucked till "))
        assertTrue(!w.subtitle.contains("07:00"))
    }

    @Test fun offAndNotAllowed() {
        assertEquals("Off", MeruTile.tileWords(false, false, null, now, false, null, true).subtitle)
        assertEquals("Not over other apps", MeruTile.tileWords(true, false, null, now, false, null, true).subtitle)
    }

    @Test fun switchStates() {
        assertEquals("On", switchStateWords(true))
        assertEquals("Off", switchStateWords(false))
    }
}
