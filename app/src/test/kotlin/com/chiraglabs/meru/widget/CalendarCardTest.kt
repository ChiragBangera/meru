package com.chiraglabs.meru.widget

import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.ui.calendar.CalItem
import com.chiraglabs.meru.ui.calendar.ItemLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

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

    private fun card(todayItems: List<CalItem> = today, tomorrowItems: List<CalItem> = tomorrow) = CalendarCard.of(
        weekDays = week,
        today = mon,
        todayItems = todayItems,
        tomorrowItems = tomorrowItems,
        nowMinute = 6 * 60 + 45,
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
        assertEquals(listOf("now", "9:00 am", "1:00 pm"), c.sections[0].entries.map { it.time })
        assertEquals(listOf("until 7:00 am", "task", "30 min"), c.sections[0].entries.map { it.sub })
        assertTrue(c.sections[0].entries[0].now)
        assertEquals(listOf("6:40 am" to "30 min", "all day" to "task"), c.sections[1].entries.map { it.time to it.sub })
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
