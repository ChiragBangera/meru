package com.chiraglabs.meru.ui.tasks

import com.chiraglabs.meru.data.Lead
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TaskRepeat
import com.chiraglabs.meru.data.TaskTemplates
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskDraftTest {

    private val mon = LocalDate.of(2026, 10, 19)
    private val zone = ZoneId.of("Asia/Kolkata")

    @Test
    fun `date chips`() {
        assertEquals(mon, DateChoice.TODAY.day(mon))
        assertEquals(LocalDate.of(2026, 10, 24), DateChoice.WEEKEND.day(mon))
        assertEquals(LocalDate.of(2026, 10, 26), DateChoice.NEXT_MON.day(mon))
        assertEquals(DateChoice.CUSTOM, DateChoice.of(LocalDate.of(2026, 11, 2), mon))
        assertEquals(DateChoice.NONE, DateChoice.of(null, mon))
        // On a Saturday, Weekend is today.
        assertEquals(LocalDate.of(2026, 10, 24), DateChoice.WEEKEND.day(LocalDate.of(2026, 10, 24)))
    }

    @Test
    fun `the board's lines`() {
        val d = TaskDraft(day = mon, minute = 18 * 60, remind = true)
        assertEquals("Today at 6 pm · lands in the evening part of Today and on the calendar", TaskWords.lands(d, mon, false))
        assertEquals("Today, all day · shows at the top of the day", TaskWords.lands(d.copy(minute = null), mon, false))
        assertEquals("At 9 am on the day", TaskWords.remind(d.copy(minute = null), false))
        assertEquals("Tomorrow, 6:00 pm", TaskWords.chip(d.copy(day = mon.plusDays(1)), mon, false))
        assertEquals("Weekly on Saturday · next one appears when this is done", TaskWords.repeatRow(TaskRepeat(TaskRepeat.Freq.WEEKLY, days = listOf(DayOfWeek.SATURDAY))))
        assertEquals("monthly on the 6th, 6 pm", TaskWords.understood(TaskRepeat(TaskRepeat.Freq.MONTHLY, monthDay = 6), 18 * 60, false))
        assertEquals("the date and the time", TaskWords.joinChanges(listOf("the date", "the time")))
    }

    @Test
    fun `round trip through a task`() {
        val d = TaskDraft(title = "Grocery run", notes = "Bags", day = mon, minute = 18 * 60, priority = 2, remind = true, repeat = TaskRepeat(TaskRepeat.Freq.WEEKLY, days = listOf(DayOfWeek.SATURDAY)))
        val t = d.toTask(null, zone)
        assertEquals("FREQ=WEEKLY;BYDAY=SA", t.recurrence)
        assertEquals(d, TaskDraft.of(t, emptySet(), zone))
        assertEquals(listOf("the date", "the priority"), d.copy(day = mon.plusDays(1), priority = 1).changesFrom(d))
        // No date means no reminder is stored.
        assertEquals(false, d.copy(day = null, minute = null).toTask(null, zone).reminderEnabled)
    }

    @Test
    fun `when it's done is Gone, Never ends or Comes back`() {
        val weekly = TaskRepeat(TaskRepeat.Freq.WEEKLY, days = listOf(DayOfWeek.SATURDAY))
        assertEquals(WhenDone.GONE, TaskDraft(title = "Call the bank").whenDone)
        assertEquals(WhenDone.NEVER, TaskDraft(title = "Shopping", neverEnds = true).whenDone)
        assertEquals(WhenDone.BACK, TaskDraft(title = "Rent", repeat = weekly).whenDone)

        val shopping = TaskDraft(title = "Shopping", neverEnds = true)
        val t = shopping.toTask(null, zone)
        assertEquals(true, t.neverEnds)
        assertNull(t.recurrence)
        assertEquals(shopping, TaskDraft.of(t, emptySet(), zone))
        // A list that never ends never repeats too.
        assertEquals(false, shopping.copy(repeat = weekly).toTask(null, zone).neverEnds)
        assertEquals(listOf("when it's done"), shopping.copy(neverEnds = false).changesFrom(shopping))
        assertEquals("Stays there for good", WhenDone.NEVER.home)
    }

    @Test
    fun `quick add reads a date or a repeat`() {
        val now = LocalDateTime.of(2026, 10, 19, 9, 0)
        val date = QuickRead.of("Call mom tomorrow 6pm", now, zone)!!
        assertEquals("Call mom", date.title)
        assertEquals(mon.plusDays(1), date.day)
        assertEquals(18 * 60, date.minute)
        val rent = QuickRead.of("Pay rent every month on the 6th at 6pm", now, zone)!!
        assertEquals("Pay rent", rent.title)
        assertEquals(LocalDate.of(2026, 11, 6), rent.day)
        assertEquals(TaskRepeat(TaskRepeat.Freq.MONTHLY, monthDay = 6), rent.repeat)
        assertNull(QuickRead.of("Grocery run", now, zone))
        // A daily at 8 am typed at 9 am starts tomorrow.
        assertEquals(mon.plusDays(1), QuickRead.firstDue(TaskRepeat(TaskRepeat.Freq.DAILY), 8 * 60, now))
    }

    @Test
    fun `templates carry the board's notes`() {
        val shopping = TaskTemplates.all.first { it.id == "shopping" }
        assertEquals("Shopping list · 5 items: milk, eggs, bread +2. Tick them off on the card.", shopping.note)
    }

    @Test
    fun `repeat form round trip`() {
        val base = LocalDate.of(2026, 10, 24)
        listOf(
            TaskRepeat(TaskRepeat.Freq.DAILY),
            TaskRepeat(TaskRepeat.Freq.WEEKLY, days = TaskRepeat.WEEKDAYS),
            TaskRepeat(TaskRepeat.Freq.WEEKLY, days = listOf(DayOfWeek.SATURDAY)),
            TaskRepeat(TaskRepeat.Freq.MONTHLY, monthDay = 6, count = 12),
            TaskRepeat(TaskRepeat.Freq.YEARLY, month = 3, monthDay = 3),
            TaskRepeat(TaskRepeat.Freq.WEEKLY, interval = 2, days = listOf(DayOfWeek.THURSDAY), until = LocalDate.of(2027, 1, 1)),
            TaskRepeat(TaskRepeat.Freq.AFTER, afterDays = 42),
            TaskRepeat(TaskRepeat.Freq.AFTER, afterDays = 3),
        ).forEach { r -> assertEquals(r, RepeatForm.of(r, base).toRepeat()) }
        // Nothing yet: weekly on the task's own day.
        assertEquals(TaskRepeat(TaskRepeat.Freq.WEEKLY, days = listOf(DayOfWeek.SATURDAY)), RepeatForm.of(null, base).toRepeat())
        assertEquals(RepeatPreset.CUSTOM, RepeatForm.of(TaskRepeat(TaskRepeat.Freq.DAILY, interval = 3), base).preset)
    }

    private val noon = mon.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `a reminder keeps the size it was given`() {
        val task = TaskDraft(title = "Call", day = mon, minute = 18 * 60).withLead(20).toTask(null, zone, noon)
        assertEquals(true to 20, task.reminderEnabled to task.remindBefore)
        val d = TaskDraft.of(task, emptySet(), zone)
        assertEquals(20, d.lead)
        assertEquals("an unrelated edit leaves it", 20, d.copy(title = "Call back").toTask(task, zone, noon).remindBefore)
        assertEquals("off and on again too", 20, d.withLead(Lead.NONE).copy(remind = true).lead)
        assertEquals(listOf("the reminder"), d.withLead(5).changesFrom(d))
    }

    @Test
    fun `a reminder from before leads were kept stays at the time`() {
        val old = TaskEntity(title = "Old", dueAt = noon + 3_600_000L, reminderEnabled = true)
        val d = TaskDraft.of(old, emptySet(), zone)
        assertEquals(Lead.AT_START, d.lead)
        assertNull(d.copy(title = "Older").toTask(old, zone, noon).remindBefore)
    }

    @Test
    fun `a lead that has passed is saved as the start, but an old one isn't rung again`() {
        val d = TaskDraft(title = "Call", day = mon, minute = 12 * 60 + 5).withLead(10)
        assertEquals(Lead.AT_START, d.toTask(null, zone, noon).remindBefore)
        val earlier = d.toTask(null, zone, noon - 3_600_000L)
        assertEquals(10, earlier.remindBefore)
        assertEquals("it rang five minutes ago", 10, TaskDraft.of(earlier, emptySet(), zone).copy(title = "Call Asha").toTask(earlier, zone, noon).remindBefore)
    }

    @Test
    fun `quick add takes the usual reminder`() {
        val at6 = QuickState(text = "Call", picked = TaskDraft(day = mon, minute = 18 * 60))
        fun lead(usual: Int?, q: QuickState = at6) = q.draft(mon, false, mon.atTime(12, 0), usual).lead
        assertEquals(15, lead(15))
        assertEquals(Lead.NONE, lead(Lead.NONE))
        assertEquals("before it's answered, at the time as always", Lead.AT_START, lead(null))
        assertEquals("turned on for this one", Lead.AT_START, lead(Lead.NONE, at6.copy(remind = true)))
        assertEquals(Lead.NONE, lead(15, at6.copy(remind = false)))
        assertEquals("no time, no reminder", Lead.NONE, lead(15, QuickState(text = "Call")))
    }

    @Test
    fun `saving a task keeps its planned time, and the cross clears it`() {
        val planned = TaskEntity(id = 4, title = "Pack", plannedDay = 20_809, plannedMinute = 1335, plannedMinutes = 30, plannedRemind = true)
        val d = TaskDraft.of(planned, emptySet())
        val saved = d.copy(title = "Pack the bag", priority = 2).toTask(planned)
        assertEquals(listOf(20_809L, 1335, 30, true), listOf(saved.plannedDay, saved.plannedMinute, saved.plannedMinutes, saved.plannedRemind))
        val cleared = d.copy(unplanned = true)
        assertEquals(listOf("the planned time"), cleared.changesFrom(d))
        assertEquals(planned.copy(plannedDay = null, plannedMinute = null, plannedMinutes = null, plannedRemind = false).plannedDay, cleared.toTask(planned).plannedDay)
        assertEquals(null, cleared.toTask(planned).plannedMinute)
        assertEquals(null, cleared.toTask(planned).plannedMinutes)
        assertEquals(false, cleared.toTask(planned).plannedRemind)
    }
}
