package com.chiraglabs.meru.ui.tasks

import com.chiraglabs.meru.data.DEFAULT_STAGES
import com.chiraglabs.meru.data.STAGE_DONE
import com.chiraglabs.meru.data.StageEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.settings.TaskBoardMode
import com.chiraglabs.meru.settings.TaskSortMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** The TasksBoard and TasksMatrix boards' sample, column by column and square by square. */
class TaskBoardTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 10, 6) // Tue, Oct 6, as on the boards

    private fun at(day: LocalDate, hour: Int = 0, minute: Int = 0) = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun row(
        id: Long,
        title: String,
        due: Long? = null,
        allDay: Boolean = false,
        priority: Int = 1,
        stage: Int = 0,
        done: Boolean = false,
        notes: String = "",
        list: Pair<Int, Int> = 0 to 0,
    ) = TaskUi(
        task = TaskEntity(
            id = id, title = title, dueAt = due, allDay = allDay, priority = priority, stage = if (done) 3 else stage,
            done = done, completedAt = if (done) at(today, 9) else null, notes = notes,
        ),
        overdue = !done && due != null && TaskList.localDate(due, zone).isBefore(today),
        dueToday = false,
        checklistDone = list.first,
        checklistTotal = list.second,
    )

    // The board's eleven cards.
    private val rows = listOf(
        row(1, "Submit expense receipts", at(today.minusDays(4)), allDay = true, priority = 2, stage = 1),
        row(2, "Grocery run", at(today), allDay = true, priority = 0, stage = 1, list = 2 to 5),
        row(3, "Two medium problems", at(today.plusDays(3)), allDay = true, stage = 1),
        row(4, "Pay rent", at(today, 18), priority = 2),
        row(5, "Call mom", at(today, 19, 30)),
        row(6, "Water the plants", at(today.plusDays(1)), allDay = true, priority = 0),
        row(7, "Team sync notes", at(today.plusDays(2)), allDay = true),
        row(8, "Book the dentist", at(today.plusDays(8)), allDay = true, priority = 0),
        row(9, "Learn sourdough", priority = 0),
        row(10, "Renew passport", at(today.plusDays(27)), allDay = true, priority = 2, stage = 2, notes = "Waiting on the photo studio"),
        row(11, "Pay electricity bill", at(today), allDay = true, priority = 0, done = true),
    )

    private fun cols(mode: TaskBoardMode, stages: List<StageEntity> = DEFAULT_STAGES) =
        TaskBoard.columns(rows, stages, mode, TaskListFilter(), TaskSortMode.DUE_DATE, today, zone)

    @Test
    fun `your stages hold the board's cards in date order`() {
        val c = cols(TaskBoardMode.STAGES)
        assertEquals(listOf("Next", "Doing", "Waiting", "Done"), c.map { it.name })
        assertEquals(listOf(4L, 5L, 6L, 7L, 8L, 9L), c[0].cards.map { it.task.id })
        assertEquals(listOf(1L, 2L, 3L), c[1].cards.map { it.task.id })
        assertEquals(listOf(10L), c[2].cards.map { it.task.id })
        assertEquals(listOf(11L), c[3].cards.map { it.task.id })
    }

    @Test
    fun `by date puts today's done in Today and Overdue takes no drops`() {
        val c = cols(TaskBoardMode.DATE)
        assertEquals(listOf("Overdue", "Today", "Upcoming", "Someday"), c.map { it.name })
        assertEquals(listOf(1L), c[0].cards.map { it.task.id })
        assertFalse(c[0].droppable)
        assertEquals(listOf(4L, 5L, 2L, 11L), c[1].cards.map { it.task.id })
        assertEquals(listOf(9L), c[3].cards.map { it.task.id })
        assertEquals(TaskPlacement(day = today.plusDays(1)), TaskBoard.placementFor(c[2].target, today))
        assertEquals(TaskPlacement(clearDate = true), TaskBoard.placementFor(c[3].target, today))
    }

    @Test
    fun `by priority is High, Medium, Low`() {
        val c = cols(TaskBoardMode.PRIORITY)
        assertEquals(listOf("High", "Medium", "Low"), c.map { it.name })
        assertEquals(listOf(1L, 4L, 10L), c[0].cards.map { it.task.id })
        assertEquals(TaskPlacement(priority = 0), TaskBoard.placementFor(c[2].target, today))
    }

    @Test
    fun `a tap moves a card on and Done goes back to the first stage`() {
        assertEquals(1L, TaskBoard.nextStage(rows[3], DEFAULT_STAGES))
        assertEquals(2L, TaskBoard.nextStage(rows[0], DEFAULT_STAGES))
        assertEquals(STAGE_DONE, TaskBoard.nextStage(rows[9], DEFAULT_STAGES))
        assertEquals(0L, TaskBoard.nextStage(rows[10], DEFAULT_STAGES))
        // A task in a stage that was deleted sits in Next.
        val gone = row(12, "Orphan", stage = 7)
        assertEquals(listOf(4L, 5L, 6L, 7L, 8L, 12L, 9L), TaskBoard.columns(rows + gone, DEFAULT_STAGES, TaskBoardMode.STAGES, TaskListFilter(), TaskSortMode.DUE_DATE, today, zone)[0].cards.map { it.task.id })
    }

    @Test
    fun `card words as the board draws them`() {
        fun due(r: TaskUi, waiting: Boolean = false) = TaskBoard.cardDue(r, today, is24 = false, waitingNote = waiting, zone = zone)
        assertEquals("Fri, Oct 2", due(rows[0]))
        assertEquals("Today", due(rows[1]))
        assertEquals("Fri", due(rows[2]))
        assertEquals("Today 6 pm", due(rows[3]))
        assertEquals("Today 7:30 pm", due(rows[4]))
        assertEquals("Wed, Oct 14", due(rows[7]))
        assertEquals("Someday", due(rows[8]))
        assertEquals("Waiting on the photo studio", due(rows[9], TaskBoard.showsWaitingNote(TaskBoardMode.STAGES, rows[9], DEFAULT_STAGES)))
        assertFalse(TaskBoard.showsWaitingNote(TaskBoardMode.DATE, rows[9], DEFAULT_STAGES))
        assertEquals("Done today", due(rows[10]))
    }

    @Test
    fun `the matrix squares and their words`() {
        val q = TaskMatrix.squares(rows, TaskListFilter(), TaskSortMode.DUE_DATE, today, zone)
        assertEquals(listOf(1L, 4L, 5L), q[Quadrant.DO_NOW]!!.map { it.task.id })
        assertEquals(listOf(7L, 3L, 10L), q[Quadrant.PLAN_IT]!!.map { it.task.id })
        assertEquals(listOf(2L, 6L), q[Quadrant.SQUEEZE_IN]!!.map { it.task.id })
        assertEquals(listOf(8L, 9L), q[Quadrant.LET_GO]!!.map { it.task.id })
        fun words(r: TaskUi) = TaskMatrix.dueWords(r, today, is24 = false, zone = zone)
        assertEquals("Overdue · Fri,\u00A0Oct\u00A02", words(rows[0]))
        assertEquals("Today 6 pm", words(rows[3]))
        assertEquals("Today · 2 of 5", words(rows[1]))
        assertEquals("Wed", words(rows[5]))
        assertEquals("Someday", words(rows[8]))
    }

    @Test
    fun `a drop changes only the axis it crosses`() {
        // Pay rent (High, today) to Plan it: the date moves out of urgent, priority stays.
        assertEquals(TaskPlacement(day = today.plusDays(2)), TaskMatrix.placementFor(rows[3], Quadrant.DO_NOW, Quadrant.PLAN_IT, today))
        // To Squeeze in: Low, date stays.
        assertEquals(TaskPlacement(priority = 0), TaskMatrix.placementFor(rows[3], Quadrant.DO_NOW, Quadrant.SQUEEZE_IN, today))
        // Learn sourdough (Low, no date) to Do now: Medium, today.
        assertEquals(TaskPlacement(day = today, priority = 1), TaskMatrix.placementFor(rows[8], Quadrant.LET_GO, Quadrant.DO_NOW, today))
        // Urgent means due by tomorrow: tomorrow is urgent, the day after is not.
        assertTrue(TaskMatrix.urgent(rows[5], today, zone))
        assertFalse(TaskMatrix.urgent(rows[6], today, zone))
    }
}
