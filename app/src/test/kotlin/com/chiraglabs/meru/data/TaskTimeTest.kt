package com.chiraglabs.meru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** "When is this task on this day?": its planned time first, then when it's due. */
class TaskTimeTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 22)
    private fun at(d: LocalDate, h: Int) = d.atTime(h, 0).atZone(zone).toInstant().toEpochMilli()
    private fun task(due: Long? = null, allDay: Boolean = false, on: LocalDate? = null, minute: Int? = 1335, minutes: Int? = 30) =
        TaskEntity(id = 1, title = "Pack", dueAt = due, allDay = allDay, plannedDay = on?.toEpochDay(), plannedMinute = minute.takeIf { on != null }, plannedMinutes = minutes.takeIf { on != null })

    @Test
    fun `planned today and due tomorrow is on both days, each with its own time`() {
        val t = task(due = at(today.plusDays(1), 18), on = today)
        assertEquals(TaskTime(1335, 30, planned = true), t.timeOn(today, today, zone))
        assertEquals(TaskTime(18 * 60, null, planned = false), t.timeOn(today.plusDays(1), today, zone))
        assertNull(t.timeOn(today.plusDays(2), today, zone))
        assertEquals(today, t.plannedFor(today))
    }

    @Test
    fun `due and planned the same day is there once, at the planned time`() {
        assertEquals(TaskTime(1335, 30, planned = true), task(due = at(today, 0), allDay = true, on = today).timeOn(today, today, zone))
    }

    @Test
    fun `an all-day task has a day and no time`() {
        assertEquals(TaskTime(null, null, planned = false), task(due = at(today, 0), allDay = true).timeOn(today, today, zone))
    }

    @Test
    fun `once its day is over a planned time counts for nothing`() {
        val t = task(due = at(today.plusDays(1), 18), on = today.minusDays(1))
        assertNull(t.plannedFor(today))
        assertNull(t.timeOn(today.minusDays(1), today, zone))
        assertNull(t.timeOn(today, today, zone))
        assertNull(task(on = today.minusDays(1)).timeOn(today, today, zone))
    }

    @Test
    fun `another time zone keeps the day and the clock time`() {
        val t = task(due = at(today.plusDays(1), 18), on = today)
        assertEquals(TaskTime(1335, 30, planned = true), t.timeOn(today, today, ZoneId.of("America/Los_Angeles")))
    }

    @Test
    fun `half a planned time is none`() {
        assertNull(task(on = today).copy(plannedMinute = null).plannedFor(today))
        assertNull(task(on = today).copy(plannedMinute = null).timeOn(today, today, zone))
    }

    @Test
    fun `a length kept with the task is used when the plan has none of its own`() {
        assertEquals(45, task(on = today, minutes = null).copy(durationMinutes = 45).timeOn(today, today, zone)!!.minutes)
        assertEquals(60, task(on = today, minutes = 60).copy(durationMinutes = 120).timeOn(today, today, zone)!!.minutes)
        assertEquals(45, task(due = at(today, 18)).copy(durationMinutes = 45).timeOn(today, today, zone)!!.minutes)
    }
}
