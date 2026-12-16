package com.chiraglabs.meru.ui.onboarding

import org.junit.Assert.assertEquals
import org.junit.Test

class WhatsNewTest {
    @Test
    fun `carried line counts practices and kept sessions`() {
        assertEquals("7 practices, 412 kept sessions and every streak. Your reminders still ring at the same times.", WhatsNew.carried(7, 412))
        assertEquals("1 practice, 1 kept session and every streak. Your reminders still ring at the same times.", WhatsNew.carried(1, 1))
        assertEquals("3 practices and every streak. Your reminders still ring at the same times.", WhatsNew.carried(3, 0))
        assertEquals(8, WhatsNew.ROWS.size)
    }

    @Test
    fun `only someone from before the redesign gets a page`() {
        assertEquals(WhatsNew.Gate(1, false), WhatsNew.gate(seen = 0))
        // Saw the redesign, or Meru's or the bead's pages (gone with the bead): nothing, all marked seen.
        assertEquals(WhatsNew.Gate(null, true), WhatsNew.gate(seen = 1))
        assertEquals(WhatsNew.Gate(null, true), WhatsNew.gate(seen = 3))
        // Seen it all: nothing.
        assertEquals(WhatsNew.Gate(null, false), WhatsNew.gate(seen = 4))
        // The debug command shows the page whatever was seen.
        assertEquals(WhatsNew.Gate(1, false), WhatsNew.gate(seen = 4, force = true))
    }
}
