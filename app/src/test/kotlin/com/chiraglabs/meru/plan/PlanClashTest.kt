package com.chiraglabs.meru.plan

import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanOverrideEntity
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.planVersionOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The card for a meeting that landed on something planned, and Today's row about the rest of the day. */
class PlanClashTest : SeenDay() {
    private val busy = event(5, "Private appointment", 1185, 1230, busyOnly = true)
    private fun packed(at: Int = 1185) = task(1, "Pack", due = wednesday, minutes = 30).copy(plannedDay = tuesday.toEpochDay(), plannedMinute = at, plannedMinutes = 30)
    private fun of(s: DaySeen, is24: Boolean = false) = PlanClash.of(s, is24)

    @Test fun `it says what overlaps, when and whose, never the name of a private event`() {
        val c = of(seen(tasks = listOf(packed()), events = listOf(busy)))!!
        assertEquals("t:1", c.key)
        assertEquals("Pack overlaps a busy time", c.title)
        assertEquals("overlaps a busy time", c.words)
        assertEquals("7:45–8:30 pm · Personal", c.sub)
        assertEquals("Pack overlaps Design review", of(seen(tasks = listOf(packed()), events = listOf(event(5, "Design review", 1185, 1230))))!!.title)
    }

    @Test fun `only over what was planned, and only by what takes up time`() {
        assertNull(of(seen(tasks = listOf(task(1, "Cook", at = 1185)), events = listOf(busy))))
        assertNull(of(seen(tasks = listOf(packed()), events = listOf(event(5, "Maybe", 1185, 1230, free = true)))))
        assertNull(of(seen(tasks = listOf(packed(1230)), events = listOf(busy))))
        // It's over.
        assertNull(of(seen(now = 1240, tasks = listOf(packed()), events = listOf(busy))))
    }

    @Test fun `keep it settles it for that thing, for that day`() {
        val kept = Planning(hours, kept = mapOf(tuesday to setOf("t:1")))
        assertNull(of(seen(tasks = listOf(packed()), events = listOf(busy), planning = kept)))
        val other = Planning(hours, kept = mapOf(wednesday to setOf("t:1")))
        assertEquals("t:1", of(seen(tasks = listOf(packed()), events = listOf(busy), planning = other))!!.key)
    }

    @Test fun `today's row says what is free and how much has no time`() {
        val some = listOf(task(1, "Pack", due = wednesday, minutes = 30), task(2, "Bank", due = wednesday, minutes = null))
        assertEquals("4 h free · 2 things have no time", PlanWords.today(seen(tasks = some)))
        assertEquals("4 h free · 1 thing has no time", PlanWords.today(seen(tasks = some.take(1))))
        assertNull(PlanWords.today(seen()))
        // Free time isn't known before they've said when they work, or while a calendar can't be read.
        assertEquals("2 things have no time", PlanWords.today(seen(tasks = some, planning = Planning())))
        assertEquals("2 things have no time", PlanWords.today(seen(tasks = some, read = CalendarRead(Access.ON, missing = listOf("Work")))))
        // What a plan already put there isn't free any more.
        assertEquals("3 h 30 m free · 2 things have no time", PlanWords.today(seen(tasks = some + packed().copy(id = 3, plannedMinutes = 30, durationMinutes = 30))))
        // No free time left to plan.
        assertNull(PlanWords.today(seen(now = 1400, tasks = some)))
    }
}
