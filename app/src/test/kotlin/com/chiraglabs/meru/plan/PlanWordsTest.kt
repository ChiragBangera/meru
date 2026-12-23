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

/** What planning says, word for word. */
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
    fun `why each thing is there`() {
        assertEquals("45 of 180 min done this week", sub(draft, "h:1"))
        assertEquals("Around when you usually start", sub(draft, "h:2"))
        assertEquals("30 min · due tomorrow", sub(draft, "t:2"))
        assertEquals("You put it here", sub(PlanDraft.make(day(), listOf(guitar)).hand("h:1", 1290, 45), "h:1"))
        val moved = draft.hand("h:1", 1290, 45)
        assertEquals("Same time as Guitar practice", sub(moved, "h:2"))
        val later = draft.with(day(dinner, busy.copy(key = "g:2", from = 1215)), all)
        assertEquals("Runs into Busy at 8:15 pm", sub(later, "h:1"))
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
    fun `after setting it`() {
        assertEquals("3 things have a time this evening", PlanWords.set(draft.placed.map { it.from }, tuesday, tuesday))
        assertEquals("1 thing has a time on Wednesday", PlanWords.set(listOf(1185), tuesday.plusDays(1), tuesday))
        assertEquals("1 thing has a time today", PlanWords.set(listOf(800), tuesday, tuesday))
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
    fun `about another day, the day it's due has its name`() {
        val wednesday = tuesday.plusDays(1)
        assertEquals("due Wednesday", PlanWords.due(wednesday, tuesday, on = wednesday))
        assertEquals("due Thursday", PlanWords.due(tuesday.plusDays(2), tuesday, on = wednesday))
        assertEquals("due today", PlanWords.due(tuesday, tuesday, on = wednesday))
        assertEquals("1 day late", PlanWords.due(tuesday.minusDays(1), tuesday, on = wednesday))
        assertEquals("due tomorrow", PlanWords.due(wednesday, tuesday, on = tuesday))
    }

    @Test
    fun `after finding another time`() {
        assertEquals("Pack moved to 8:30 pm", PlanWords.another(Another.At("Pack", 1230, com.chiraglabs.meru.data.SetPlan(tuesday, emptyList(), emptyList())), tuesday, tuesday, is24 = false))
        assertEquals("Meru can’t read all your calendars, so it can’t tell what’s free.", PlanWords.another(Another.Unread, tuesday, tuesday, is24 = false))
    }

    @Test
    fun `their hours in Settings`() {
        fun of(vararg days: DayOfWeek) = PlanWords.hours(hours.copy(days = days.toSet()), is24 = false)
        assertEquals("Monday to Friday, 9:30 am to 6:30 pm", PlanWords.hours(hours, is24 = false))
        assertEquals("Monday and Thursday, 9:30 am to 6:30 pm", of(DayOfWeek.THURSDAY, DayOfWeek.MONDAY))
        assertEquals("Saturday, 9:30 am to 6:30 pm", of(DayOfWeek.SATURDAY))
        assertEquals("Every day, 9:30 am to 6:30 pm", of(*DayOfWeek.entries.toTypedArray()))
        assertEquals("No set hours", of())
        assertEquals("Not set yet. Meru asks the first time it plans", PlanWords.hours(null, is24 = false))
    }
}
