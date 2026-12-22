package com.chiraglabs.meru.widget

import com.chiraglabs.meru.data.ChecklistItem
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.encodeChecklist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TasksCardTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val mon = LocalDate.of(2026, 11, 16)

    private fun at(d: LocalDate, h: Int, m: Int = 0) = d.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private fun day(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()

    private val tasks = listOf(
        TaskEntity(id = 1, title = "Pay electricity bill", dueAt = day(mon.minusDays(2)), allDay = true),
        TaskEntity(id = 2, title = "Review the lease", dueAt = at(mon, 14, 30)),
        TaskEntity(id = 3, title = "Call the bank", dueAt = at(mon, 9)),
        TaskEntity(id = 4, title = "Send the rent", dueAt = day(mon.plusDays(1)), allDay = true),
        TaskEntity(id = 5, title = "Renew passport", dueAt = day(mon.plusDays(23)), allDay = true),
        TaskEntity(id = 6, title = "Learn sourdough"),
        TaskEntity(id = 7, title = "Shopping", neverEnds = true, checklistJson = encodeChecklist(listOf(ChecklistItem("Milk"), ChecklistItem("Eggs", done = true)))),
        TaskEntity(id = 8, title = "Old done", done = true, completedAt = at(mon.minusDays(3), 10)),
        TaskEntity(id = 9, title = "Water the plants", done = true, completedAt = at(mon, 8)),
    )

    private fun card(fresh: Long? = null) = TasksCard.of(tasks, mon, is24 = false, dark = false, fresh = fresh, zone = zone)

    @Test
    fun `overdue, today, then the rest, lists and done today last`() {
        val c = card()
        assertEquals(listOf("OVERDUE", "TODAY", "TOMORROW", "UPCOMING", "SOMEDAY", "NEVER ENDS", "DONE TODAY"), c.sections.map { it.label })
        assertTrue(c.sections.first().red)
        assertEquals(listOf("Call the bank" to "9:00 am", "Review the lease" to "2:30 pm"), c.sections[1].rows.map { it.name to it.sub })
        assertEquals("Sat", c.sections[0].rows.single().sub)
        assertEquals("Shopping" to "1 left", c.sections[5].rows.single().let { it.name to it.sub })
        assertTrue(c.sections[5].rows.single().list)
        assertEquals(listOf("Water the plants"), c.sections[6].rows.map { it.name })
    }

    @Test
    fun `the title counts today's tasks, the stamp the overdue`() {
        val c = card()
        assertEquals("2 tasks today", c.title)
        assertEquals("MON · 1 OVERDUE", c.stamp)
        assertFalse(c.titleOverdue)
        val none = TasksCard.of(listOf(TaskEntity(id = 1, title = "Someday")), mon, false, false, zone = zone)
        assertEquals("Nothing due today", none.title)
        assertEquals("MON", none.stamp)
        assertTrue(TasksCard.of(emptyList(), mon, false, false, zone = zone).empty)
    }

    @Test
    fun `ticking the last of today's says all done, unless something's overdue`() {
        val doneToday = TaskEntity(id = 1, title = "Call the bank", dueAt = at(mon, 9), done = true, completedAt = at(mon, 9, 5))
        val someday = TaskEntity(id = 2, title = "Learn sourdough")
        assertEquals("All done today", TasksCard.of(listOf(doneToday, someday), mon, false, false, zone = zone).title)
        val overdue = TaskEntity(id = 3, title = "Pay electricity bill", dueAt = day(mon.minusDays(2)), allDay = true)
        assertEquals("1 overdue", TasksCard.of(listOf(doneToday, overdue), mon, false, false, zone = zone).title)
        // Done today but due tomorrow: nothing was due today.
        val early = TaskEntity(id = 4, title = "Send the rent", dueAt = day(mon.plusDays(1)), allDay = true, done = true, completedAt = at(mon, 8))
        assertEquals("Nothing due today", TasksCard.of(listOf(early, someday), mon, false, false, zone = zone).title)
    }

    @Test
    fun `the headline shows the overdue count when nothing is due today`() {
        val overdue = tasks.first()
        val another = overdue.copy(id = 10, title = "Buy stamps")
        val c = TasksCard.of(listOf(overdue, another), mon, false, false, zone = zone)
        assertEquals("2 overdue", c.title)
        assertEquals("MON", c.stamp)
        assertTrue(c.titleOverdue)
    }

    @Test
    fun `a tick strikes the task where it is`() {
        val c = card().toggled(3)
        assertEquals(listOf(true, false), c.sections[1].rows.map { it.done })
        // A list is opened, never ticked.
        assertEquals(false, card().toggled(7).sections[5].rows.single().done)
    }

    @Test
    fun `just added reads so`() {
        val row = card(fresh = 6).sections.first { it.key == "someday" }.rows.single()
        assertTrue(row.fresh)
        assertEquals("just added", row.sub)
    }

    @Test
    fun `an overdue day reads as its weekday that week, then as a date`() {
        assertEquals("Sat", TasksCard.past(mon.minusDays(2), mon))
        assertEquals("Nov 2", TasksCard.past(mon.minusDays(14), mon))
    }

    @Test
    fun `a planned task is under its planned day, at its planned time`() {
        fun t(id: Long, title: String, due: LocalDate?, on: LocalDate, minute: Int) = TaskEntity(id = id, title = title, dueAt = due?.let(::day), allDay = due != null, plannedDay = on.toEpochDay(), plannedMinute = minute, plannedMinutes = 30)
        val c = TasksCard.of(
            listOf(t(1, "Pack", mon.plusDays(1), mon, 1335), t(2, "Wrap gifts", mon.plusDays(3), mon.plusDays(1), 1140), t(3, "Pass", mon.minusDays(2), mon, 1140), t(4, "Bike", null, mon.plusDays(3), 600), t(5, "Old", null, mon.minusDays(1), 600)),
            mon, is24 = false, dark = false, zone = zone,
        )
        assertEquals(
            listOf("overdue" to listOf("Pass" to "Sat"), "today" to listOf("Pack" to "10:15 pm"), "tomorrow" to listOf("Wrap gifts" to "7:00 pm"), "upcoming" to listOf("Bike" to "Thu, 10:00 am"), "someday" to listOf("Old" to "")),
            c.sections.map { s -> s.key to s.rows.map { it.name to it.sub } },
        )
        assertEquals("1 task today", c.title)
    }
}
