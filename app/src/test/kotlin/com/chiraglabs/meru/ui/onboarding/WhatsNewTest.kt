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
    fun `each page comes to the people it's for`() {
        // From 0.2 with Meru on, on a phone that can show the bead: the bead's page, then 0.4's.
        assertEquals(WhatsNew.Gate(3, false), WhatsNew.gate(seen = 2, meruOn = true, beadOffered = true))
        // Android Go: straight to 0.4's.
        assertEquals(WhatsNew.Gate(4, false), WhatsNew.gate(seen = 2, meruOn = true, beadOffered = false))
        // From 0.3 with Meru on: 0.4's page.
        assertEquals(WhatsNew.Gate(4, false), WhatsNew.gate(seen = 3, meruOn = true, beadOffered = true))
        // Meru off, having passed Meru by: no page, Today's one card instead (Screens04 board 5).
        assertEquals(WhatsNew.Gate(null, true, meruOffCard = true), WhatsNew.gate(seen = 2, meruOn = false, beadOffered = true))
        assertEquals(WhatsNew.Gate(null, true, meruOffCard = true), WhatsNew.gate(seen = 3, meruOn = false, beadOffered = true))
        // From before the redesign, Meru off: its page, never Meru's; Today's card instead.
        assertEquals(WhatsNew.Gate(1, false, meruOffCard = true), WhatsNew.gate(seen = 0, meruOn = false, beadOffered = true))
        assertEquals(WhatsNew.Gate(null, true, meruOffCard = true), WhatsNew.gate(seen = 1, meruOn = false, beadOffered = true))
        // Seen it all: nothing.
        assertEquals(WhatsNew.Gate(null, false), WhatsNew.gate(seen = 4, meruOn = true, beadOffered = true))
        assertEquals(WhatsNew.Gate(null, false), WhatsNew.gate(seen = 4, meruOn = false, beadOffered = true))
        // The debug command shows the newest whatever was seen.
        assertEquals(WhatsNew.Gate(4, false), WhatsNew.gate(seen = 4, meruOn = false, beadOffered = false, force = true))
    }

    /** Every page a run would show, gate first, then each page's follower (Meru's own page ends a run). */
    private fun run(seen: Int, meruOn: Boolean, beadOffered: Boolean): List<Int> {
        val pages = mutableListOf<Int>()
        var page = WhatsNew.gate(seen, meruOn, beadOffered).first
        while (page != null) {
            pages += page
            if (page == WhatsNew.MERU) break
            page = WhatsNew.after(page, meruOn, beadOffered)
        }
        return pages
    }

    @Test
    fun `each updater sees each page meant for them once`() {
        // From 0.2, Meru on: the bead's page, then 0.4's (not skipped after the bead's).
        assertEquals(listOf(3, 4), run(seen = 2, meruOn = true, beadOffered = true))
        assertEquals(listOf(4), run(seen = 2, meruOn = true, beadOffered = false))
        assertEquals(listOf(4), run(seen = 3, meruOn = true, beadOffered = true))
        // Before the redesign, Meru on: the redesign, then Meru's (whose setup shows the rest).
        assertEquals(listOf(1, 2), run(seen = 0, meruOn = true, beadOffered = true))
        // Meru off: never a Meru page; only the redesign page if it was missed.
        assertEquals(listOf(1), run(seen = 0, meruOn = false, beadOffered = true))
        assertEquals(emptyList<Int>(), run(seen = 1, meruOn = false, beadOffered = true))
        assertEquals(emptyList<Int>(), run(seen = 2, meruOn = false, beadOffered = true))
        assertEquals(emptyList<Int>(), run(seen = 4, meruOn = true, beadOffered = true))
        // After the bead's page (Not now, or back from Over other apps): 0.4's, then done.
        assertEquals(4, WhatsNew.after(WhatsNew.BEAD, meruOn = true, beadOffered = true))
        assertEquals(null, WhatsNew.after(WhatsNew.EDITION, meruOn = true, beadOffered = true))
        assertEquals(null, WhatsNew.after(1, meruOn = false, beadOffered = true))
    }
}
