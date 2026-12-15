package com.chiraglabs.meru.meru

import com.chiraglabs.meru.meru.MeruFixtures.DayState
import com.chiraglabs.meru.meru.MeruFixtures.hm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The golden test from the Engine board: the sample Tuesday from the Rules
 * board (9 things to do and 1 overdue task) sends 21 notifications today. On
 * Balanced, Meru gives 8 silent blooms.
 */
class MeruTuesdayTest {

    /** You on Tuesday: answering, keeping and logging water on pace. */
    private val you: Map<Int, (DayState) -> DayState> = buildMap {
        put(hm(6, 17)) { it.copy(checkIns = emptyList()) }
        put(hm(6, 20)) { it.copy(overdue = emptyList()) }
        put(hm(6, 52)) { it.keep("h:1") }
        put(hm(7, 5)) { it.keep("h:2") }
        put(hm(8, 12)) { it.keep("h:3") }
        put(hm(11, 5)) { it.keep("h:4") }
        put(hm(13, 41)) { it.keep("h:6") }
        put(hm(18, 4)) { it.keep("t:1") }
        put(hm(19, 41)) { it.keep("t:2") }
        put(hm(22, 3)) { it.keep("h:7") }
        for ((dose, _) in MeruFixtures.waterDoses) put(dose + 3) { it.add("h:5", 1.0) }
    }

    @Test
    fun `the sample Tuesday is 8 silent blooms on Balanced`() {
        val run = MeruFixtures.runDay(you, DayState())
        val got = run.blooms.map { (minute, b) -> "${minute / 60}:${(minute % 60).toString().padStart(2, '0')} ${b.reason} ${b.keys}" }
        assertEquals(
            listOf(
                "6:15 MORNING []",
                "6:40 DUE [h:1]",
                "8:00 DUE [h:3, h:5]",
                "9:30 DUE [h:4]",
                "13:30 DUE [h:6]",
                "18:00 DUE [t:1]",
                "19:30 DUE [t:2]",
                "21:50 EVENING [h:7]",
            ),
            got,
        )
    }

    @Test
    fun `checking every minute gives the same 8, so no alarm is ever missed`() {
        val byAlarm = MeruFixtures.runDay(you, DayState()).blooms.map { it.first to it.second.keys }
        val everyMinute = MeruFixtures.runDay(you, DayState(), everyMinute = true).blooms.map { it.first to it.second.keys }
        assertEquals(everyMinute, byAlarm)
    }

    @Test
    fun `the cards along the way read like the boards`() {
        val frames = MeruFixtures.runDay(you, DayState()).frames.toMap()
        fun at(h: Int, m: Int) = frames.entries.last { it.key <= hm(h, m) }.value

        val morning = at(6, 15).peek!!
        assertEquals("Good morning · 9 today", morning.title)
        assertEquals("Did you keep digital sunset?", morning.body)
        assertEquals("1 overdue", morning.alert)
        assertEquals(listOf("Yes, kept it", "No"), morning.buttons.map { it.label })

        val overdue = at(6, 17).card
        assertEquals("Submit expense receipts · due Fri", overdue.title)
        assertEquals(listOf("Done", "Today, 18:30", "Tomorrow"), overdue.buttons.map { it.label })

        val two = at(8, 0).peek!!
        assertEquals(CardState.TWO_AT_ONCE, two.state)
        assertEquals("2 now · Stretch, Water", two.title)
        assertEquals("Stretch 10 min, until 8:40 · Water 0 of 8", two.body)
        assertEquals(listOf("Start 10 min", "+1 water", "Later"), two.buttons.map { it.label })

        val read = at(13, 30).peek!!
        assertEquals("Read · after lunch, until 14:00", read.title)
        assertEquals(listOf("Start Read", "Later", "Not today"), read.buttons.map { it.label })

        val evening = at(21, 50).peek!!
        assertEquals(CardState.CLOSE_DAY, evening.state)
        assertEquals("1 left today · 8 kept", evening.title)
        assertEquals("Next 22:00: Digital sunset", evening.body)
        assertEquals(listOf("Start now", "Not today", "Shape it"), evening.buttons.map { it.label })

        val night = at(23, 0).card
        assertEquals(CardState.NIGHT, night.state)
        assertEquals("Quiet until morning", night.title)
    }

    @Test
    fun `with the bead the same day adds the chain and All kept, and never peeks`() {
        val keeps = mapOf(hm(6, 52) to "h:1", hm(7, 5) to "h:2", hm(8, 12) to "h:3", hm(11, 5) to "h:4", hm(13, 41) to "h:6", hm(18, 4) to "t:1", hm(19, 41) to "t:2", hm(22, 3) to "h:7")
        val script = you.toMutableMap()
        for ((minute, key) in keeps) script[minute] = { it.keptAt(key, minute) }
        val run = MeruFixtures.runDay(script, DayState(), bead = true)
        val got = run.blooms.map { (minute, b) -> "${minute / 60}:${(minute % 60).toString().padStart(2, '0')} ${b.reason} ${b.keys}" }
        assertEquals(
            listOf(
                "6:15 MORNING []",
                "6:40 DUE [h:1]",
                "6:53 CHAIN [h:2]",
                "8:00 DUE [h:3, h:5]",
                "9:30 DUE [h:4]",
                "13:30 DUE [h:6]",
                "18:00 DUE [t:1]",
                "19:30 DUE [t:2]",
                "21:50 EVENING [h:7]",
                "22:04 ALL_KEPT []",
            ),
            got,
        )
        assertTrue("the bead blooms instead of peeking", run.frames.all { (_, f) -> f.peek == null && f.bead != null })
    }

    @Test
    fun `nothing peeks during quiet hours`() {
        val blooms = MeruFixtures.runDay(you, DayState()).blooms
        assertTrue(blooms.none { (m, _) -> m >= hm(22, 30) || m < hm(6, 15) })
    }
}
