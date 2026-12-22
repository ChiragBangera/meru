package com.chiraglabs.meru.widget

import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.ui.calendar.CalItem
import com.chiraglabs.meru.ui.calendar.ItemLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class CalendarCardTest {

    private val mon = LocalDate.of(2026, 11, 16)
    private val week = (0L..6L).map { mon.plusDays(it) }

    private val meditate = HabitEntity(id = 1, title = "Morning meditation")
    private val read = HabitEntity(id = 2, title = "Read")
    private val walk = HabitEntity(id = 3, title = "Walk")
    private val anyTime = HabitEntity(id = 4, title = "Water")
    private val bank = TaskEntity(id = 7, title = "Call the bank")
    private val rent = TaskEntity(id = 8, title = "Send the rent")

    private fun h(e: HabitEntity, minute: Int?, look: ItemLook) = CalItem("h:${e.id}", e.title, minute, look, habit = e)
    private fun t(e: TaskEntity, minute: Int?, look: ItemLook = ItemLook.TASK) = CalItem("t:${e.id}", e.title, minute, look, task = e)

    private val today = listOf(
        h(anyTime, null, ItemLook.PLANNED),
        h(read, 6 * 60, ItemLook.KEPT),
        h(meditate, 6 * 60 + 40, ItemLook.NOW),
        t(bank, 9 * 60),
        h(walk, 13 * 60, ItemLook.PLANNED),
    )
    private val tomorrow = listOf(h(meditate, 6 * 60 + 40, ItemLook.PLANNED), t(rent, null))

    private val zone = ZoneId.of("America/New_York")
    private fun at(time: String) = LocalDateTime.parse(time).atZone(zone).toInstant().toEpochMilli()
    private fun event(id: Long, title: String, from: String, to: String, calendar: String = "Work", busy: Boolean = false) =
        CalEvent(id, at(from), at(to), false, title, "", null, false, CalendarSource(1, calendar, "sam@example.com", calendar, 0xFF3F5BC4.toInt(), true, true), busy)
    private fun g(e: CalEvent, minute: Int?) = CalItem(e.key, e.title, minute, ItemLook.EVENT, event = e)

    private fun card(todayItems: List<CalItem> = today, tomorrowItems: List<CalItem> = tomorrow) = CalendarCard.of(
        weekDays = week,
        today = mon,
        todayItems = todayItems,
        tomorrowItems = tomorrowItems,
        now = at("2026-11-16T06:45"),
        zone = zone,
        is24 = false,
        minutes = { item -> if (item.look == ItemLook.NOW) 20 else 30 },
    )

    @Test
    fun `the week on top, today circled`() {
        val c = card()
        assertEquals((16..22).toList(), c.week.map { it.number })
        assertEquals(listOf(true, false, false, false, false, false, false), c.week.map { it.today })
        assertEquals("Show Monday 16 November", c.week.first().say)
    }

    @Test
    fun `today from now on, then all of tomorrow`() {
        val c = card()
        assertEquals(listOf("TODAY · MON 16", "TOMORROW · TUE 17"), c.sections.map { it.label })
        // Kept and any-time habits are left out; a task stays until it's done.
        assertEquals(listOf("Morning meditation", "Call the bank", "Walk"), c.sections[0].entries.map { it.name })
        assertEquals(listOf("now", "9 am", "1 pm"), c.sections[0].entries.map { it.time })
        assertEquals(listOf("until 7 am", "task", "30 min"), c.sections[0].entries.map { it.sub })
        assertTrue(c.sections[0].entries[0].now)
        assertEquals(listOf("6:40 am" to "30 min", "all day" to "task"), c.sections[1].entries.map { it.time to it.sub })
    }

    @Test
    fun `events sit between the rest, with their calendar and how long they are`() {
        val call = event(1, "Client call", "2026-11-16T14:00", "2026-11-16T14:45")
        val busy = event(2, "Busy", "2026-11-16T16:00", "2026-11-16T17:00", "Personal", busy = true)
        val rows = card(todayItems = today + g(call, 840) + g(busy, 960)).sections[0].entries.takeLast(2)
        assertEquals(listOf("2 pm", "4 pm"), rows.map { it.time })
        assertEquals(listOf("Client call", "Busy"), rows.map { it.name })
        assertEquals(listOf("Work · 45 min", "Personal · 1 hr"), rows.map { it.sub })
        assertEquals(0xFF3F5BC4.toInt(), rows[0].calendar)
        assertEquals(call.key, rows[0].key)
    }

    @Test
    fun `an event under way says until when, and leaves once it ends`() {
        val standup = event(1, "Stand-up", "2026-11-16T06:30", "2026-11-16T07:00")
        val over = event(2, "Early train", "2026-11-16T05:00", "2026-11-16T06:45")
        val row = card(todayItems = listOf(g(over, 300), g(standup, 390))).sections[0].entries.single()
        assertEquals(listOf("now", "Stand-up", "Work · until 7 am"), listOf(row.time, row.name, row.sub))
        assertTrue(row.now)
    }

    @Test
    fun `an all-day event is named by its calendar`() {
        val utc = LocalDate.parse("2026-11-16").atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val holiday = event(3, "Winter holidays", "2026-11-16T00:00", "2026-11-17T00:00", "Family").copy(begin = utc, end = utc + 86_400_000, allDay = true)
        val row = card(todayItems = listOf(g(holiday, null))).sections[0].entries.single()
        assertEquals(listOf("all day", "Winter holidays", "Family"), listOf(row.time, row.name, row.sub))
        assertFalse(row.now)
    }

    @Test
    fun `last night's event isn't repeated under tomorrow`() {
        val night = event(4, "Night train", "2026-11-16T22:00", "2026-11-17T06:00")
        val c = card(todayItems = listOf(g(night, 1320)), tomorrowItems = listOf(g(night, 0)))
        assertEquals(listOf(1, 0), c.sections.map { it.entries.size })
        assertEquals("Work · 8 hr", c.sections[0].entries.single().sub)
    }

    @Test
    fun `meetings that can't be shown are never silently missing`() {
        assertEquals("", CalendarCard.foot(CalendarRead(Access.NONE)))
        assertEquals("", CalendarCard.foot(CalendarRead(Access.ON)))
        assertEquals("Meetings aren’t shown. Tap to turn on access.", CalendarCard.foot(CalendarRead(Access.OFF)))
        assertEquals("Some meetings aren’t shown. Tap to see why.", CalendarCard.foot(CalendarRead(Access.ON, missing = listOf("Work"))))
    }

    @Test
    fun `it redraws when an event starts or ends`() {
        val call = event(1, "Client call", "2026-11-16T14:00", "2026-11-16T14:45")
        assertEquals(call.begin, CalendarCard.nextChange(listOf(g(call, 840)), at("2026-11-16T06:45")))
        assertEquals(call.end, CalendarCard.nextChange(listOf(g(call, 840)), at("2026-11-16T14:10")))
        assertNull(CalendarCard.nextChange(listOf(g(call, 840)), at("2026-11-16T15:00")))
    }

    @Test
    fun `an empty day says so`() {
        val c = card(todayItems = listOf(h(read, 6 * 60, ItemLook.KEPT)), tomorrowItems = emptyList())
        assertTrue(c.sections.all { it.entries.isEmpty() })
        assertEquals(listOf("Nothing more today", "Nothing planned yet"), c.sections.map { it.empty })
    }

    @Test
    fun `durations read as minutes and hours`() {
        assertEquals(listOf("20 min", "1 hr", "1 hr 30 min"), listOf(20, 60, 90).map(CalendarCard::duration))
    }
}
