package com.chiraglabs.meru.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Board stages and drops: Done completes, leaving Done reopens, a deleted stage's tasks go to Next. */
class RepositoryStageTest {
    private val tasks = FakeTaskDao()
    private val stages = FakeStageDao()
    private val completions = FakeTaskCompletionDao()
    private val zone = ZoneId.of("Asia/Kolkata")
    private val repo = Repository(
        taskDao = tasks,
        habitDao = FakeHabitDao(),
        effortSessionDao = FakeEffortSessionDao(),
        tagDao = FakeTagDao(),
        countEventDao = FakeCountEventDao(),
        completionDao = completions,
        runInTransaction = { it() },
        stageDao = stages,
    )

    @Test
    fun `into Done completes with a Logbook line and out of Done reopens into the stage`() = runTest {
        val id = repo.saveTask(TaskEntity(title = "Pay rent"))
        repo.setTaskStage(id, 1L)
        assertEquals(1, tasks.tasks[id]!!.stage)
        repo.setTaskStage(id, STAGE_DONE)
        assertTrue(tasks.tasks[id]!!.done)
        assertEquals(STAGE_DONE.toInt(), tasks.tasks[id]!!.stage)
        assertEquals(1, completions.completions.size)
        repo.setTaskStage(id, 2L)
        assertFalse(tasks.tasks[id]!!.done)
        assertEquals(2, tasks.tasks[id]!!.stage)
    }

    @Test
    fun `a new stage goes before Done and deleting it sends its tasks to Next`() = runTest {
        repo.addStage("Review")
        val order = repo.stages.first()
        assertEquals(listOf("Next", "Doing", "Waiting", "Review", "Done"), order.map { it.name })
        val review = order.first { it.name == "Review" }
        assertEquals(4L, review.id)
        val id = repo.saveTask(TaskEntity(title = "Draft"))
        repo.setTaskStage(id, review.id)
        repo.deleteStage(review.id)
        assertEquals(0, tasks.tasks[id]!!.stage)
        assertEquals(listOf("Next", "Doing", "Waiting", "Done"), repo.stages.first().map { it.name })
        // Next and Done stay.
        repo.deleteStage(STAGE_NEXT)
        repo.deleteStage(STAGE_DONE)
        assertEquals(4, repo.stages.first().size)
    }

    @Test
    fun `moving a stage reorders the columns and Done stays last`() = runTest {
        repo.moveStage(2L, -1)
        assertEquals(listOf("Next", "Waiting", "Doing", "Done"), repo.stages.first().map { it.name })
        repo.moveStage(STAGE_DONE, -1)
        assertEquals("Done", repo.stages.first().last().name)
        repo.renameStage(1L, "  In progress ")
        assertEquals("In progress", repo.stages.first().first { it.id == 1L }.name)
    }

    @Test
    fun `placing keeps the time of day and Undo puts it all back`() = runTest {
        val day = LocalDate.of(2026, 10, 6)
        val due = day.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        val id = repo.saveTask(TaskEntity(title = "Pay rent", dueAt = due, priority = 2, reminderEnabled = true))
        val old = repo.placeTask(id, day = day.plusDays(2), priority = 0, zone = zone)!!
        val moved = tasks.tasks[id]!!
        assertEquals(day.plusDays(2).atTime(18, 0).atZone(zone).toInstant().toEpochMilli(), moved.dueAt)
        assertEquals(0, moved.priority)
        repo.placeTask(id, clearDate = true, zone = zone)
        assertEquals(null, tasks.tasks[id]!!.dueAt)
        assertFalse(tasks.tasks[id]!!.reminderEnabled)
        repo.restoreTaskPlacement(old)
        val back = tasks.tasks[id]!!
        assertEquals(due, back.dueAt)
        assertEquals(2, back.priority)
        assertTrue(back.reminderEnabled)
        // An undated task dropped on a day becomes all day.
        val loose = repo.saveTask(TaskEntity(title = "Learn sourdough"))
        repo.placeTask(loose, day = day, zone = zone)
        assertTrue(tasks.tasks[loose]!!.allDay)
        assertEquals(day.atStartOfDay(zone).toInstant().toEpochMilli(), tasks.tasks[loose]!!.dueAt)
    }
}
