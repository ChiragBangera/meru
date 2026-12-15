package com.chiraglabs.meru.ui.tasks

import com.chiraglabs.meru.data.ChecklistItem
import com.chiraglabs.meru.data.LogbookDetail
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.encodeChecklist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class BatchAndLogbookTextTest {

    private val today = LocalDate.of(2026, 10, 19)
    private val zone = ZoneId.of("Asia/Kolkata")

    private fun row(id: Long, done: Boolean = false) = TaskUi(task = TaskEntity(id = id, title = "T$id", done = done), overdue = false, dueToday = false)

    // ── Selection ───────────────────────────────────────────────────────

    @Test
    fun `select all picks open rows only and flips to none`() {
        val shown = listOf(row(1), row(2), row(3, done = true))
        val all = TaskSelection.selectAll(setOf(1L), shown)
        assertEquals(setOf(1L, 2L), all)
        assertTrue(TaskSelection.allPicked(all, shown))
        assertTrue(TaskSelection.selectAll(all, shown).isEmpty())
    }

    @Test
    fun `prune drops tasks that left the list or were finished`() {
        assertEquals(setOf(1L), TaskSelection.prune(setOf(1L, 2L, 9L), listOf(row(1), row(2, done = true))))
    }

    @Test
    fun `batch edit days`() {
        assertEquals(today, BatchEdit(date = BatchDate.TODAY).day(today))
        assertEquals(LocalDate.of(2026, 10, 26), BatchEdit(date = BatchDate.NEXT_WEEK).day(today))
        assertNull(BatchEdit(date = BatchDate.CLEAR).day(today))
        assertTrue(BatchEdit().isEmpty)
        assertTrue(BatchEdit(date = BatchDate.PICK).isEmpty)
        assertFalse(BatchEdit(priority = 2).isEmpty)
    }

    @Test
    fun `apply words say what changed`() {
        val tag = { _: Long -> "home" }
        assertEquals("Moved 3 tasks to tomorrow", TaskSelection.appliedWords(3, BatchEdit(date = BatchDate.TOMORROW), today, tag))
        assertEquals("3 tasks set to High", TaskSelection.appliedWords(3, BatchEdit(priority = 2), today, tag))
        assertEquals("Tagged 1 task #home", TaskSelection.appliedWords(1, BatchEdit(addTag = 4L), today, tag))
        assertEquals("Took #home off 2 tasks", TaskSelection.appliedWords(2, BatchEdit(removeTag = 4L), today, tag))
        assertEquals("Cleared the date on 2 tasks", TaskSelection.appliedWords(2, BatchEdit(date = BatchDate.CLEAR), today, tag))
        assertEquals("Changed 3 tasks", TaskSelection.appliedWords(3, BatchEdit(date = BatchDate.TODAY, priority = 0), today, tag))
        assertEquals("3 tasks done", TaskSelection.doneWords(3))
        assertEquals("Deleted 1 task", TaskSelection.deletedWords(1))
    }

    // ── Logbook ─────────────────────────────────────────────────────────

    @Test
    fun `detail line for a repeat, a checklist, a linked tag and a note`() {
        val monthly = TaskEntity(title = "Paid electricity bill", recurrence = "FREQ=MONTHLY;BYMONTHDAY=4")
        assertEquals("Monthly on the 4th · next on Nov 4", LogbookDetail.line(monthly, null, null, LocalDate.of(2026, 11, 4), today))

        val items = listOf("Milk", "Eggs", "Bread", "Spinach", "Coffee beans").map { ChecklistItem(it, done = true) }
        val grocery = TaskEntity(title = "Grocery run", checklistJson = encodeChecklist(items))
        val line = LogbookDetail.line(grocery, null, null, null, today)!!
        assertEquals("Checklist 5/5 · Milk, Eggs +3", LogbookDetail.shown(line))
        assertTrue(line.contains("Coffee beans"))

        assertEquals("#leetcode · added +1 to Problems solved", LogbookDetail.line(TaskEntity(title = "x"), "leetcode", "Problems solved", null, today))
        assertEquals("For Thursday 6:30", LogbookDetail.line(TaskEntity(title = "Booked the cab", notes = "\nFor Thursday 6:30\nmore"), null, null, null, today))
        assertNull(LogbookDetail.line(TaskEntity(title = "Plain"), null, null, null, today))
    }

    @Test
    fun `days group by the day finished, newest first, and search covers checklist names`() {
        fun at(day: LocalDate, h: Int, m: Int) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
        val entries = listOf(
            LogbookEntry(1, 1L, "Paid electricity bill", 1, at(today, 9, 12), "Monthly on the 4th · next on Nov 4"),
            LogbookEntry(2, 2L, "Grocery run", 1, at(today.minusDays(1), 19, 5), "Checklist 5/5 · Milk, Eggs +3\nMilk, Eggs, Bread, Spinach, Coffee beans"),
            LogbookEntry(3, null, "Reply to the landlord", 1, at(today.minusDays(1), 11, 2), null),
            LogbookEntry(4, 4L, "Weekend reset", 1, at(LocalDate.of(2026, 10, 3), 12, 30), null),
            LogbookEntry(5, 5L, "Old year", 1, at(LocalDate.of(2025, 12, 30), 8, 0), null),
        )
        val days = Logbook.days(entries, today, is24 = true, zone = zone)
        assertEquals(listOf("TODAY", "YESTERDAY", "SAT, OCT 3", "TUE, DEC 30, 2025"), days.map { it.label })
        assertEquals("2 DONE", days[1].count)
        assertEquals("19:05", days[1].rows.first().time)
        assertEquals("Checklist 5/5 · Milk, Eggs +3", days[1].rows.first().detail)
        assertEquals(Logbook.GONE, days[1].rows[1].detail)

        val coffee = Logbook.days(entries, today, is24 = true, query = "coffee", zone = zone)
        assertEquals(listOf("Grocery run"), coffee.flatMap { d -> d.rows.map { it.title } })
        assertTrue(Logbook.days(entries, today, is24 = true, query = "zzz", zone = zone).isEmpty())
    }

    @Test
    fun `tidy and keeping words`() {
        assertEquals("Nothing to remove", Logbook.finishedWords(0))
        assertEquals("41 finished tasks", Logbook.finishedWords(41))
        assertEquals("Removed 1 finished task", Logbook.removedWords(1))
        assertEquals("forever", Logbook.keepWords(0))
        assertEquals("1 year", Logbook.keepWords(365))
        assertEquals("90 days", Logbook.keepWords(90))
    }
}
