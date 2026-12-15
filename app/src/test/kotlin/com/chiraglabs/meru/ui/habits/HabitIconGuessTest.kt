package com.chiraglabs.meru.ui.habits

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HabitIconGuessTest {
    @Test
    fun `a typed name picks its own icon`() {
        assertEquals("walking", HabitIconGuess.from("Walk"))
        assertEquals("reading", HabitIconGuess.from("Read 20 pages"))
        assertEquals("hydration", HabitIconGuess.from("Drink water"))
        assertEquals("strength", HabitIconGuess.from("Gym"))
        assertEquals("running", HabitIconGuess.from("Long run"))
        assertEquals("programming", HabitIconGuess.from("Problems solved"))
        assertEquals("digital_detox", HabitIconGuess.from("No phone after 10"))
    }

    @Test
    fun `words inside other words do not match and unknown names stay unset`() {
        assertNull(HabitIconGuess.from("Prune the roses"))
        assertNull(HabitIconGuess.from(""))
        assertNull(HabitIconGuess.from("Xyzzy"))
    }

    @Test
    fun `a picked icon is kept and an unpicked one follows the name`() {
        assertEquals("walking", HabitDraft(title = "Walk").shownIcon)
        assertEquals("music", HabitDraft(title = "Walk", icon = "music", iconPicked = true).shownIcon)
        assertEquals("meditation", HabitDraft(title = "Xyzzy").shownIcon)
    }

    @Test
    fun `a half typed amount does not stick once the line says something else`() {
        val moments = emptyList<com.chiraglabs.meru.data.MomentEntity>()
        var d = HabitDraft()
        var prev: com.chiraglabs.meru.data.HabitLineParser.Result? = null
        val full = "Gym 3 times a week"
        for (i in 1..full.length) {
            val r = com.chiraglabs.meru.data.HabitLineParser.parse(full.take(i), moments)
            d = d.withLine(r, prev)
            prev = r
        }
        assertEquals("Gym", d.title)
        assertEquals(com.chiraglabs.meru.data.TrackingMode.DONE, d.tracking)
        assertEquals(DaysMode.WEEK, d.days)
        assertEquals(3, d.timesPerWeek)
    }
}
