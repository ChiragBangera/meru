package com.chiraglabs.meru.plan

import com.chiraglabs.meru.plan.What.EVENT
import com.chiraglabs.meru.plan.What.HABIT
import com.chiraglabs.meru.plan.What.TASK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** Every line on the drawings, word for word. */
class PlanWordsTest {

    private val tuesday = LocalDate.of(2026, 12, 22)
    private val hours = Hours(DayOfWeek.entries.take(5).toSet(), start = 570, end = 1110, after = 30, until = 1410, before = 30)
    private val dinner = Taken("t:1", "Cook dinner", 1140, 1185, TASK)
    private val busy = Taken("g:1", "Busy", 1245, 1290, EVENT)
    private fun day(vararg taken: Taken = arrayOf(dinner, busy), date: LocalDate = tuesday, now: Int = 1110, whole: String? = null) =
        DayRoom.of(date, tuesday.atTime(now / 60, now % 60), 390, 1350, Planning(hours), taken.toList(), whole, ZoneId.of("Europe/Berlin"))

    private val pack = Thing("t:2", "Pack for the trip", TASK, 30, Rank.DUE, due = tuesday.plusDays(1))
    private val guitar = Thing("h:1", "Guitar practice", HABIT, 45, Rank.HABIT, amount = Amount(45, 180, Per.WEEK))
    private val walk = Thing("h:2", "Evening walk", HABIT, 30, Rank.HABIT, usual = 1290)
    private val shelf = Thing("t:3", "Paint the shelf", TASK, 120, Rank.SOON, due = tuesday.plusDays(4))
    private val all = listOf(pack, guitar, walk, shelf)
    private val draft = PlanDraft.make(day(), all)

    private fun sub(d: PlanDraft, key: String) = PlanWords.sub(d, d.placed.first { it.key == key }, tuesday, is24 = false)

    @Test
    fun `the free time under the title`() {
        assertEquals("2 h 30 m free before bed.", PlanWords.free(day()))
        assertEquals("30 minutes free before bed, in two short gaps.", PlanWords.free(day(Taken("g:1", "", 1140, 1230, EVENT), Taken("g:2", "", 1245, 1365, EVENT))))
        assertEquals("15 minutes free before bed.", PlanWords.free(day(Taken("g:1", "", 1140, 1365, EVENT))))
        assertEquals("No time free before bed.", PlanWords.free(day(Taken("g:1", "", 1140, 1380, EVENT))))
        assertEquals("4 h free after work.", PlanWords.free(day(date = tuesday.plusDays(1), taken = emptyArray())))
        assertEquals("4 h free after work.", PlanWords.free(day(now = 900, taken = emptyArray())))
        assertEquals("16 h 30 m free on Saturday.", PlanWords.free(day(date = tuesday.plusDays(4), taken = emptyArray())))
        assertEquals("Offsite takes up the whole day.", PlanWords.free(day(whole = "Offsite")))
    }

    @Test
    fun `the line that adds it up`() {
        assertEquals("1 h 45 m planned, 45 m left open", PlanWords.stat(draft, tuesday))
        assertEquals("1 thing overlaps", PlanWords.stat(draft.move("h:1", 1290), tuesday))
        assertEquals("Nothing planned, 2 h 30 m open", PlanWords.stat(PlanDraft.make(day(), emptyList()), tuesday))
        assertEquals("No room left today", PlanWords.stat(PlanDraft.make(day(Taken("g:1", "", 1140, 1365, EVENT)), listOf(pack)), tuesday))
        assertEquals("No room left on Wednesday", PlanWords.stat(PlanDraft.make(day(Taken("g:1", "", 1140, 1380, EVENT), date = tuesday.plusDays(1)), listOf(pack)), tuesday))
        assertEquals("1 time has passed", PlanWords.stat(draft.with(day(now = 1200), all), tuesday))
    }

    @Test
    fun `why each thing is there`() {
        assertEquals("45 of 180 min done this week", sub(draft, "h:1"))
        assertEquals("Around when you usually start", sub(draft, "h:2"))
        assertEquals("30 min · due tomorrow", sub(draft, "t:2"))
        val moved = draft.move("h:1", 1290)
        assertEquals("You put it here", sub(moved, "h:1"))
        assertEquals("Same time as Guitar practice", sub(moved, "h:2"))
        val later = draft.with(day(dinner, busy.copy(key = "g:2", from = 1215)), all)
        assertEquals("Runs into Busy at 8:15 pm", sub(later, "h:1"))
        assertEquals("Busy now starts at 8:15 pm, over Guitar practice.", PlanWords.changed(later, is24 = false))
        assertEquals("That time has passed", sub(draft.with(day(now = 1200), all), "h:1"))
        fun of(t: Thing) = PlanDraft.make(day(), listOf(t)).let { sub(it, t.key) }
        assertEquals("90 of 180 min by then", of(guitar.copy(amount = Amount(90, 180, Per.WEEK, byThen = true))))
        assertEquals("10 of 45 min done today", of(guitar.copy(amount = Amount(10, 45, Per.DAY))))
        assertEquals("The first gap that fits", of(guitar.copy(amount = Amount(0, 45, Per.DAY))))
        assertEquals("1 h · due Thursday", of(pack.copy(minutes = 60, due = tuesday.plusDays(2))))
        assertEquals("30 min · 2 days late", of(pack.copy(due = tuesday.minusDays(2))))
        assertEquals("30 min · due 29 Dec", of(pack.copy(due = tuesday.plusDays(7))))
        assertEquals("30 min · high priority", of(pack.copy(due = null, high = true)))
    }

    @Test
    fun `the longer reason in its sheet`() {
        fun why(d: PlanDraft, key: String) = PlanWords.why(d, d.placed.first { it.key == key }, tuesday, is24 = false)
        assertEquals("It’s the first gap that fits all 45 minutes. You’ve done 45 of 180 minutes this week.", why(draft, "h:1"))
        assertEquals("It’s around when you usually start.", why(draft, "h:2"))
        assertEquals("It’s the first gap that fits all 30 minutes. It’s due tomorrow.", why(draft, "t:2"))
        assertEquals("You put it here.", why(draft.move("h:2", 1300), "h:2"))
        assertEquals("You put it here. You’ll have done 90 of 180 minutes by then.", PlanDraft.make(day(), listOf(guitar.copy(amount = Amount(90, 180, Per.WEEK, byThen = true)))).move("h:1", 1300).let { why(it, "h:1") })
    }

    @Test
    fun `why there is no room, and what could be done`() {
        fun room(d: PlanDraft, i: Int = 0) = PlanWords.noRoom(d.waiting[i], d, tuesday, is24 = false) to PlanWords.actions(d.waiting[i], is24 = false)
        assertEquals("Needs 2 h in one go. The longest gap is 1 h 30 m." to listOf("Plan 1 h of it"), room(draft))
        val full = PlanDraft.make(day(Taken("g:1", "", 1140, 1230, EVENT), Taken("g:2", "", 1245, 1365, EVENT)), listOf(pack, guitar))
        assertEquals("Due tomorrow and needs 30 min. The longest gap is 15 min. You keep 11 to 11:30 pm free." to listOf("Use 11 pm"), room(full))
        assertEquals("Needs 45 min. The longest gap is 15 min." to listOf("Plan 15 min"), room(full, 1))
        val quarter = PlanDraft.make(day(), listOf(pack, guitar, walk, shelf.copy(minutes = 15)))
        assertEquals("Needs 15 min. There’s room, but Meru leaves a quarter of your time open." to listOf("Plan it anyway"), room(quarter))
    }

    @Test
    fun `after setting it`() {
        assertEquals("3 things have a time this evening", PlanWords.set(draft.placed.map { it.from }, tuesday, tuesday))
        assertEquals("1 thing has a time on Wednesday", PlanWords.set(listOf(1185), tuesday.plusDays(1), tuesday))
        assertEquals("1 thing has a time today", PlanWords.set(listOf(800), tuesday, tuesday))
        val c = draft.check(day(dinner, busy.copy(key = "g:2", from = 1215)), all)
        assertEquals("Busy now starts at 8:15 pm", PlanWords.held(c.held.single(), is24 = false))
        val late = draft.check(day(now = 1200), all).held.single()
        assertEquals("7:45 pm has passed", PlanWords.held(late, is24 = false))
        assertEquals("It’s done or has changed", PlanWords.held(late.copy(why = Held.GONE), is24 = false))
        assertEquals("Cook dinner is there now", PlanWords.held(late.copy(why = Held.CLASH, with = dinner), is24 = false))
    }

    @Test
    fun `what can be added`() {
        assertEquals("No date · 1 h", PlanWords.add(shelf.copy(due = null, minutes = 60), null, tuesday))
        assertEquals("Saturday, 2 January · 45 min", PlanWords.add(shelf.copy(due = LocalDate.of(2027, 1, 2), minutes = 45), null, tuesday))
        assertEquals("No date · no length yet", PlanWords.add(shelf.copy(due = null, minutes = null), null, tuesday))
        assertEquals("Takes 20 min in a plan", PlanWords.add(walk.copy(minutes = 20), null, tuesday))
        assertEquals("20 pages · takes 20 min in a plan", PlanWords.add(walk.copy(minutes = 20), "20 pages", tuesday))
        assertEquals("Due Thursday", PlanWords.unsized(pack.copy(due = tuesday.plusDays(2)), tuesday))
        assertEquals("High priority", PlanWords.unsized(pack.copy(due = null, high = true), tuesday))
        assertEquals("No date", PlanWords.unsized(pack.copy(due = null), tuesday))
    }

    @Test
    fun `undo names what stayed, and why`() {
        fun u(back: Int, vararg stays: com.chiraglabs.meru.data.Stays) = PlanWords.undone(com.chiraglabs.meru.data.Undone(back, stays.toList()))
        val walk = com.chiraglabs.meru.data.Stays("Evening walk", false)
        assertNull(u(3))
        assertEquals("2 of 3 undone" to "Evening walk stays. You moved it yourself after.", u(2, walk))
        assertEquals("2 of 3 undone" to "Evening walk stays. It’s done.", u(2, walk.copy(done = true)))
        assertEquals("0 of 2 undone" to "Evening walk and Pack stay. You changed them yourself after.", u(0, walk, com.chiraglabs.meru.data.Stays("Pack", true)))
    }

    @Test
    fun `what was held back is counted`() {
        fun held(why: Held, with: Taken? = null) = HeldBack(Placed("t:9", 1200, 30, Why.GAP), "Pack", why, with)
        fun end(set: Int, vararg held: HeldBack) = PlanWords.partly(
            Ending.Partly(if (set == 0) null else com.chiraglabs.meru.data.SetPlan(tuesday, List(set) { com.chiraglabs.meru.data.PlanItem("t:$it", 1200, 30) }, emptyList()), held.toList(), PlanDraft.make(day(), emptyList())),
        )
        assertEquals("2 of 3 are set" to "Your calendar changed just before saving, so Meru held one back.", end(2, held(Held.CLASH, busy)))
        assertEquals("1 of 3 is set" to "Something changed just before saving, so Meru held 2 back.", end(1, held(Held.CLASH, busy), held(Held.GONE)))
        assertEquals("Nothing is set yet" to "Something changed just before saving, so Meru held it back.", end(0, held(Held.PASSED)))
    }

    @Test
    fun `on another day's page, the day it's due has its name`() {
        val wednesday = tuesday.plusDays(1)
        assertEquals("due Wednesday", PlanWords.due(wednesday, tuesday, on = wednesday))
        assertEquals("due Thursday", PlanWords.due(tuesday.plusDays(2), tuesday, on = wednesday))
        assertEquals("due today", PlanWords.due(tuesday, tuesday, on = wednesday))
        assertEquals("1 day late", PlanWords.due(tuesday.minusDays(1), tuesday, on = wednesday))
        assertEquals("due tomorrow", PlanWords.due(wednesday, tuesday, on = tuesday))
    }
}
