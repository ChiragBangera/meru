package com.chiraglabs.meru.plan

import com.chiraglabs.meru.plan.What.EVENT
import com.chiraglabs.meru.plan.What.HABIT
import com.chiraglabs.meru.plan.What.TASK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** The draft and every change to it, on the evening from the PRD: free 7:45–8:45 pm and 9:30–11 pm. */
class PlanDraftTest {

    private val tuesday = LocalDate.of(2026, 12, 22)
    private val hours = Hours(DayOfWeek.entries.take(5).toSet(), start = 570, end = 1110, after = 30, until = 1410, before = 30)
    private val dinner = Taken("t:1", "Cook dinner", 1140, 1185, TASK)
    private val busy = Taken("g:1:7:1245", "Busy", 1245, 1290, EVENT)

    private fun day(vararg taken: Taken = arrayOf(dinner, busy), now: Int = 1110) =
        DayRoom.of(tuesday, tuesday.atTime(now / 60, now % 60), 390, 1350, Planning(hours), taken.toList(), null, ZoneId.of("Europe/Berlin"))

    private fun task(key: String, minutes: Int?, rank: Rank = Rank.DUE) = Thing(key, key, TASK, minutes, rank)
    private fun habit(key: String, minutes: Int, usual: Int? = null, rank: Rank = Rank.HABIT) = Thing(key, key, HABIT, minutes, rank, usual = usual)

    private val pack = task("pack", 30)
    private val guitar = habit("guitar", 45)
    private val walk = habit("walk", 30, usual = 1292)
    private val shelf = task("shelf", 120, Rank.SOON)
    private val bank = task("bank", null, Rank.SOON)
    private val photos = task("photos", 60, Rank.LATER)
    private val evening = listOf(pack, guitar, walk, shelf, bank, photos)
    private val draft get() = PlanDraft.make(day(), evening)

    private fun PlanDraft.at(key: String) = placed.firstOrNull { it.key == key }?.from
    private fun PlanDraft.spots() = placed.map { Triple(it.key, it.from, it.to) }

    @Test
    fun `the evening example, to the minute`() {
        val d = draft
        assertEquals(listOf(Triple("guitar", 1185, 1230), Triple("walk", 1290, 1320), Triple("pack", 1335, 1365)), d.spots())
        assertEquals(listOf(150, 105), listOf(d.free, d.planned))
        assertEquals(listOf(Why.GAP, Why.USUAL, Why.GAP), d.placed.map { it.why })
        assertEquals(listOf("bank"), d.unsized.map { it.key })
        assertTrue(d.clashes.isEmpty())
        // The same day always gives the same draft, whatever order things come in.
        assertEquals(d.spots(), PlanDraft.make(day(), evening).spots())
    }

    @Test
    fun `Meru's own picks stop at three quarters`() {
        val more = task("lamp", 15, Rank.HIGH)
        val d = PlanDraft.make(day(), listOf(pack, guitar, walk, more))
        assertEquals(105, d.planned)
        // Exactly three quarters is still fine: 60 of 80.
        val short = PlanDraft.make(day(dinner, Taken("g:2", "Busy", 1265, 1380, EVENT)), listOf(task("a", 60), task("b", 15)))
        assertEquals(80, short.free)
        assertEquals(listOf("a"), short.placed.map { it.key })
    }

    @Test
    fun `nothing touches, and habits go near when they usually start`() {
        val d = PlanDraft.make(day(), listOf(habit("late", 30, usual = 1380), habit("early", 30, usual = 1100), task("x", 45)))
        assertEquals(1350, d.at("late"))
        assertEquals(1185, d.at("early"))
        assertEquals("an hour or more away isn't its usual time", Why.GAP, d.placed.first { it.key == "early" }.why)
        assertEquals(Why.USUAL, d.placed.first { it.key == "late" }.why)
        d.placed.zipWithNext().forEach { (a, b) -> assertTrue("$a $b", b.from - a.to >= 15 || a.to <= 1245 && b.from >= 1290) }
    }

    @Test
    fun `starts are on a quarter hour where that fits`() {
        assertEquals(1200, PlanDraft.make(day(Taken("g:1", "Busy", 1140, 1187, EVENT)), listOf(pack)).at("pack"))
        val tight = PlanDraft.make(day(Taken("g:1", "Busy", 1140, 1190, EVENT), Taken("g:2", "Busy", 1235, 1380, EVENT)), listOf(guitar.copy(minutes = 40)))
        assertTrue("three quarters of 45 minutes is 33", tight.placed.isEmpty())
        assertEquals(1190, tight.room("guitar", 40))
    }

    @Test
    fun `something already set goes to the next gap when a meeting lands on it, and the rest stays`() {
        val walkSet = Taken("walk", "walk", 1290, 1320, HABIT, set = true)
        val packSet = Taken("pack", "pack", 1335, 1365, TASK, set = true)
        val guitarSet = Taken("guitar", "guitar", 1185, 1230, HABIT, set = true)
        val room = day(dinner, Taken("g:1", "Busy", 1185, 1230, EVENT), guitarSet, walkSet, packSet, now = 1130)
        val d = PlanDraft.make(room, listOf(guitar.copy(rank = Rank.SET, at = 1185), walk.copy(rank = Rank.THERE, at = 1290), pack.copy(rank = Rank.THERE, at = 1335)))
        assertEquals(listOf(Triple("guitar", 1230, 1275)), d.spots())
        assertEquals(1185 to Why.NEXT, d.placed.single().let { it.was to it.why })
        // What's set counts as planned, not as taken.
        assertEquals(listOf(150, 105), listOf(d.free, d.planned))
        assertEquals(setOf("walk", "pack"), d.there.filter { it.set }.map { it.key }.toSet())
    }

    // ── Before saving ────────────────────────────────────────────────────

    @Test
    fun `a new meeting holds back only what it hits`() {
        val moved = day(dinner, Taken("g:1:7:1215", "Busy", 1215, 1290, EVENT))
        val c = draft.check(moved, evening)
        assertEquals(listOf("walk", "pack"), c.fits.map { it.key })
        assertEquals(listOf("guitar" to Held.CLASH), c.held.map { it.placed.key to it.why })
        assertEquals(1215, c.held.single().with?.from)
        // Shown before anything is tapped.
        val seen = draft.with(moved, evening)
        assertEquals("guitar" to "g:1:7:1215", seen.clashes.single().let { it.key to it.with?.key })
        assertEquals(draft.spots(), seen.spots())
    }

    @Test
    fun `what you put on a meeting yourself is set there, unless the meeting grows`() {
        val d = draft.hand("guitar", 1230, 45).anyway("guitar")
        assertTrue(d.clashes.none { it.key == "guitar" })
        assertTrue(d.check(day(), evening).held.none { it.placed.key == "guitar" })
        assertTrue("shorter is fine", d.check(day(dinner, busy.copy(to = 1260)), evening).held.isEmpty())
        assertEquals(Held.CLASH, d.check(day(dinner, busy.copy(from = 1235)), evening).held.first { it.placed.key == "guitar" }.why)
        assertEquals(Held.CLASH, d.check(day(dinner, busy, Taken("g:9", "New", 1260, 1290, EVENT)), evening).held.first { it.placed.key == "guitar" }.why)
    }

    @Test
    fun `a time that has passed is held back only after its quarter hour`() {
        val d = draft
        assertTrue(d.check(day(now = 1187), evening).held.isEmpty())
        assertEquals(listOf("guitar" to Held.PASSED), d.check(day(now = 1200), evening).held.map { it.placed.key to it.why })
        assertEquals("guitar" to null, d.with(day(now = 1200), evening).clashes.single().let { it.key to it.with })
    }

    @Test
    fun `gone, done or given a time elsewhere leaves the draft`() {
        val left = evening.filter { it.key != "guitar" }.map { if (it.key == "pack") it.copy(rank = Rank.THERE, at = 1200) else it }
        assertEquals(listOf("walk"), draft.with(day(), left).placed.map { it.key })
        assertEquals(setOf("guitar", "pack"), draft.check(day(), left).held.filter { it.why == Held.GONE }.map { it.placed.key }.toSet())
    }

    @Test
    fun `two dozen late tasks give a short plan`() {
        val many = (1..24).map { task("late$it", if (it % 5 == 0) null else 30) }
        val d = PlanDraft.make(day(), many)
        assertEquals(90, d.planned)
        assertEquals(4, d.unsized.size)
        assertEquals(3, d.placed.size)
    }

    @Test
    fun `an all-day event leaves no room, and a hand still can`() {
        val whole = DayRoom.of(tuesday, tuesday.atTime(18, 30), 390, 1350, Planning(hours), emptyList(), "Offsite", ZoneId.of("Europe/Berlin"))
        val d = PlanDraft.make(whole, listOf(pack))
        assertTrue(d.placed.isEmpty() && d.free == 0)
        assertEquals(1200, d.hand("pack", 1200, 30).at("pack"))
    }

    @Test
    fun `an event that takes the whole day is noticed, in the draft and before saving`() {
        val away = DayRoom.of(tuesday, tuesday.atTime(18, 30), 390, 1350, Planning(hours), listOf(dinner), "Offsite", ZoneId.of("Europe/Berlin"))
        val d = draft.with(away, evening)
        assertEquals(listOf("Offsite", "Offsite", "Offsite"), d.clashes.map { it.with?.title })
        val checked = draft.check(away, evening)
        assertTrue(checked.fits.isEmpty())
        assertEquals(setOf(Held.CLASH), checked.held.mapTo(HashSet()) { it.why })
        // Put there on purpose after it was known: that is theirs to decide.
        val mine = d.hand("guitar", 1185, 45).anyway("guitar")
        assertEquals(listOf("guitar"), mine.check(away, evening).fits.map { it.key })
    }

    @Test
    fun `a quarter hour stays clear of what an earlier plan set`() {
        val set = Taken("h:9", "Stretch", 1140, 1185, HABIT, set = true)
        assertEquals(1200, PlanDraft.make(day(set, busy), listOf(guitar)).at("guitar"))
        // What only sits at its usual time or is due then keeps no gap, as before.
        assertEquals(1185, PlanDraft.make(day(), listOf(guitar)).at("guitar"))
    }

    @Test
    fun `left out, it stays out, and nothing else moves`() {
        val d = draft.leave("guitar")
        assertEquals(listOf(1290, 1335), d.placed.map { it.from })
        assertTrue(draft.leave("bank").unsized.isEmpty())
    }
}
