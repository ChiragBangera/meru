package com.chiraglabs.meru.meru

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Meru 0.4 decisions 5 and 6: step back from strong habits, suggest better times (Cards board, Day 14). */
class MeruCoachTest {

    private val now = MeruFixtures.TODAY
    private fun days(on: Int, of: Int = 21) = List(of) { it >= of - on }

    private val meditate = CoachHabit("h:1", "Meditate", Nudge.NORMAL, 88, days(19), emptyList(), 6 * 60 + 30)

    /** Read: planned 13:20 to 14:00, started after 14:00 eleven of fifteen times, usually 14:10. */
    private val read = CoachHabit(
        "h:6", "Read", Nudge.NORMAL, 61, days(9),
        List(4) { CoachStart(13 * 60 + 30, 13 * 60 + 20, 14 * 60) } + List(11) { i -> CoachStart(14 * 60 + 5 + (i % 3) * 5, 13 * 60 + 20, 14 * 60) },
        13 * 60 + 20,
    )

    @Test
    fun stepBackAfter18Of21() {
        val c = MeruCoach.changes(listOf(meditate), MeruLevel.BALANCED, emptySet(), emptyMap(), now)
        val s = c.single() as CoachChange.StepBack
        assertEquals(19, s.onPlan)
        val (title, line) = MeruCoach.words(s, is24 = true)
        assertEquals("Meditate has become a habit", title)
        assertEquals("On plan 19 of the last 21 days, strength 88. Meru will stop blooming for it. Its bead stays.", line)

        assertTrue("17 of 21 isn't enough", MeruCoach.changes(listOf(meditate.copy(onPlan = days(17))), MeruLevel.BALANCED, emptySet(), emptyMap(), now).isEmpty())
        assertTrue("needs 21 decided days", MeruCoach.changes(listOf(meditate.copy(onPlan = days(19, of = 19))), MeruLevel.BALANCED, emptySet(), emptyMap(), now).isEmpty())
        assertTrue("never on Keep me on track", MeruCoach.changes(listOf(meditate), MeruLevel.ON_TRACK, emptySet(), emptyMap(), now).isEmpty())
        assertTrue("never for Firm", MeruCoach.changes(listOf(meditate.copy(nudge = Nudge.FIRM)), MeruLevel.BALANCED, emptySet(), emptyMap(), now).isEmpty())
        assertTrue("not twice", MeruCoach.changes(listOf(meditate), MeruLevel.BALANCED, setOf("h:1"), emptyMap(), now).isEmpty())
    }

    @Test
    fun steppedBackComesBackBelow12() {
        assertEquals(setOf("h:1"), MeruCoach.comesBack(listOf(meditate.copy(onPlan = days(11))), setOf("h:1")))
        assertTrue(MeruCoach.comesBack(listOf(meditate.copy(onPlan = days(12))), setOf("h:1")).isEmpty())
        assertTrue("only what stepped back", MeruCoach.comesBack(listOf(meditate.copy(onPlan = days(3))), emptySet()).isEmpty())
    }

    @Test
    fun betterTimeAfter11LateOf15() {
        val b = MeruCoach.betterTime(read)!!
        assertEquals(14 * 60 + 10, b.usual)
        assertEquals(14 * 60, b.to)
        val (title, line) = MeruCoach.words(b, is24 = true)
        assertEquals("Read usually starts around 14:10", title)
        assertEquals("Planned for 13:20, it was late 11 of 15 times. Move it to 14:00 so it counts as on plan?", line)

        val tenLate = read.copy(starts = List(5) { CoachStart(13 * 60 + 30, 13 * 60 + 20, 14 * 60) } + List(10) { CoachStart(14 * 60 + 10, 13 * 60 + 20, 14 * 60) })
        assertNull("10 of 15 isn't enough", MeruCoach.betterTime(tenLate))
        assertNull("needs 15 starts", MeruCoach.betterTime(read.copy(starts = read.starts.drop(1))))
    }

    @Test
    fun onceAWeekAndTwoAtMost() {
        // Read was shown 3 days ago: not before 4 days from now.
        val offered = mapOf("h:6" to now - 3 * 24 * 60 * 60_000L + MeruCoach.OFFER_GAP_MS)
        val c = MeruCoach.changes(listOf(meditate, read), MeruLevel.BALANCED, emptySet(), offered, now)
        assertEquals("Read was offered 3 days ago", listOf("h:1"), c.map { it.key })
        val later = MeruCoach.changes(listOf(meditate, read), MeruLevel.BALANCED, emptySet(), offered, now + 5 * 24 * 60 * 60_000L)
        assertEquals("a week on, both: step back first", listOf("h:1", "h:6"), later.map { it.key })
        val many = (1..4).map { meditate.copy(key = "h:1$it") }
        assertEquals(2, MeruCoach.changes(many, MeruLevel.BALANCED, emptySet(), emptyMap(), now).size)
    }

    @Test
    fun morningCardShowsTheChanges() {
        val at = MeruFixtures.at(MeruFixtures.hm(6, 14))
        val morning = MeruMemory(day = MeruFixtures.TODAY, morningDone = true, lastReason = BloomReason.MORNING, lastBloomAt = at)
        val changes = MeruCoach.changes(listOf(meditate, read), MeruLevel.BALANCED, emptySet(), emptyMap(), now)
        val inputs = MeruFixtures.inputs(MeruFixtures.hm(6, 14), bead = true).copy(coach = changes)
        val card = MeruEngine.dayCard(inputs, morning)
        assertEquals("Good morning", card.title)
        assertNull("the changes take the now panel's place", card.now)
        assertEquals(listOf("Meditate has become a habit", "Read usually starts around 14:10"), card.changes.map { it.title })
        assertEquals(listOf("Sounds good", "Move to 14:00"), card.changes.map { it.yes.label })
        assertEquals(listOf("Keep blooming", "Leave it"), card.changes.map { it.no.label })
        assertEquals(14 * 60, card.changes[1].yes.amount)
        assertTrue("Meditate is still on the list", card.later.any { it.key == "h:1" })
        // Later in the day it's not the morning card: no changes.
        val noon = MeruEngine.dayCard(MeruFixtures.inputs(MeruFixtures.hm(12, 30), bead = true).copy(coach = changes), morning)
        assertTrue(noon.changes.isEmpty())
    }

    @Test
    fun shownChangesStayOnTodaysCardUntilAnswered() {
        val habits = listOf(meditate, read)
        val first = MeruCoach.changes(habits, MeruLevel.BALANCED, emptySet(), emptyMap(), now)
        assertEquals(listOf("h:1", "h:6"), first.map { it.key })
        // The card opened at 7:00: both marked shown (not again for a week, but kept today).
        val opened = now + 7 * 60 * 60_000L
        val dayEnd = now + 24 * 60 * 60_000L
        val notBefore = first.associate { it.key to opened + MeruCoach.OFFER_GAP_MS }
        val shown = first.associate { it.key to dayEnd }
        val later = opened + 60_000L
        val again = MeruCoach.changes(habits, MeruLevel.BALANCED, emptySet(), MeruCoach.offerNotBefore(notBefore, shown, later), later)
        assertEquals("a refresh of the open card keeps both", listOf("h:1", "h:6"), again.map { it.key })
        // Leave it on Read: only its own row goes.
        val answered = notBefore + ("h:6" to later + MeruCoach.DECLINED_GAP_MS)
        val third = CoachHabit("h:7", "Walk", Nudge.NORMAL, 90, days(20), emptyList(), 18 * 60)
        val after = MeruCoach.changes(habits + third, MeruLevel.BALANCED, emptySet(), MeruCoach.offerNotBefore(answered, MeruCoach.afterAnswer(shown, "h:6"), later), later)
        assertEquals("Meditate stays, and no third comes in today", listOf("h:1"), after.map { it.key })
        // Answer Meditate too: the card has no rows left, and still no third or fourth comes in today.
        val fourth = CoachHabit("h:8", "Stretch", Nudge.NORMAL, 90, days(20), emptyList(), 19 * 60)
        val both = answered + ("h:1" to later + MeruCoach.DECLINED_GAP_MS)
        val bothShown = MeruCoach.afterAnswer(MeruCoach.afterAnswer(shown, "h:6"), "h:1")
        assertTrue(
            "answering both brings no new ones today",
            MeruCoach.changes(habits + third + fourth, MeruLevel.BALANCED, emptySet(), MeruCoach.offerNotBefore(both, bothShown, later), later).isEmpty(),
        )
        // Tomorrow the untouched habits may be offered again.
        assertEquals(
            listOf("h:7", "h:8"),
            MeruCoach.changes(habits + third + fourth, MeruLevel.BALANCED, emptySet(), MeruCoach.offerNotBefore(both, bothShown, dayEnd + 60_000L), dayEnd + 60_000L).map { it.key },
        )
        // Tomorrow: a week's gap for both.
        val tomorrow = dayEnd + 60_000L
        assertTrue(MeruCoach.changes(habits, MeruLevel.BALANCED, emptySet(), MeruCoach.offerNotBefore(answered, MeruCoach.afterAnswer(shown, "h:6"), tomorrow), tomorrow).isEmpty())
    }

    @Test
    fun steppedBackOnlyOnLightAndBalancedWithTheSwitchOn() {
        val stored = setOf("h:1")
        assertEquals(stored, MeruCoach.activeSteppedBack(stored, MeruLevel.BALANCED, stepBackOn = true))
        assertEquals(stored, MeruCoach.activeSteppedBack(stored, MeruLevel.LIGHT, stepBackOn = true))
        assertTrue("Keep me on track never steps back", MeruCoach.activeSteppedBack(stored, MeruLevel.ON_TRACK, stepBackOn = true).isEmpty())
        assertTrue("switch off: blooms come back", MeruCoach.activeSteppedBack(stored, MeruLevel.BALANCED, stepBackOn = false).isEmpty())
    }

    @Test
    fun steppedBackHabitBloomsOnKeepMeOnTrack() {
        val day = MeruMemory(day = MeruFixtures.TODAY, morningDone = true)
        fun bloomAt(level: MeruLevel, stepOn: Boolean = true): MeruBloom? {
            val active = MeruCoach.activeSteppedBack(setOf("h:1"), level, stepOn)
            // As MeruSource reads it: a stepped-back Normal habit is quiet.
            val items = listOf(MeruFixtures.meditate).map { if (it.key in active && it.nudge == Nudge.NORMAL) it.copy(nudge = Nudge.QUIET) else it }
            return MeruEngine.decide(MeruFixtures.inputs(6 * 60 + 40, items, level = level), day).bloom
        }
        assertNull("stepped back: no bloom on Balanced", bloomAt(MeruLevel.BALANCED))
        assertEquals(BloomReason.DUE, bloomAt(MeruLevel.ON_TRACK)?.reason)
        assertEquals(BloomReason.DUE, bloomAt(MeruLevel.BALANCED, stepOn = false)?.reason)
    }
}
