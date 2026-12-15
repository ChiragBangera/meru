package com.chiraglabs.meru.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Slice 4 (TaskBatch, Logbook boards): Undo on the snackbar takes a tick back
 * whole; batch Done, Apply and Delete each undo; Tidy keeps the Logbook.
 */
class RepositoryBatchUndoTest {

    private class Fixture {
        val taskDao = FakeTaskDao()
        val habitDao = FakeHabitDao()
        val effortDao = FakeEffortSessionDao()
        val tagDao = FakeTagDao()
        val countDao = FakeCountEventDao()
        val completionDao = FakeTaskCompletionDao()
        val repo = Repository(taskDao, habitDao, effortDao, tagDao, countDao, completionDao = completionDao, runInTransaction = { it() })
    }

    private fun countHabit(id: Long, tagId: Long, accumulating: Boolean) = HabitEntity(
        id = id,
        title = if (accumulating) "Problems solved" else "Push-up sets",
        trackingMode = TrackingMode.COUNT.ordinal,
        countBehavior = if (accumulating) CountBehavior.ACCUMULATING.ordinal else CountBehavior.TARGETED.ordinal,
        target = 3.0,
        linkedTagId = tagId,
    )

    @Test
    fun `undo of a tick takes back its Logbook line and the +1 on an accumulating habit`() = runTest {
        val f = Fixture()
        val tag = f.repo.createOrGetTag("leetcode")
        f.habitDao.upsert(countHabit(10L, tag.id, accumulating = true))
        f.taskDao.upsert(TaskEntity(id = 1L, title = "Two medium problems"))
        f.repo.setTagsForTask(1L, setOf(tag.id))

        f.repo.toggleTask(1L)
        assertEquals(1, f.completionDao.completions.size)
        assertEquals("#leetcode · added +1 to Problems solved", f.completionDao.completions.single().detailSnapshot)
        assertEquals(1, f.countDao.events.size)
        assertEquals(1, f.effortDao.sessions.size)

        f.repo.undoTaskCompletion(setOf(1L))
        assertFalse(f.taskDao.getById(1L)!!.done)
        assertTrue(f.completionDao.completions.isEmpty())
        assertTrue(f.countDao.events.isEmpty())
        assertTrue(f.effortDao.sessions.isEmpty())

        // A re-tick earns it again.
        f.repo.toggleTask(1L)
        assertEquals(1, f.completionDao.completions.size)
        assertEquals(1.0, f.repo.totalCountForHabit(10L).first(), 0.001)
    }

    @Test
    fun `undo of a tick takes the +1 off a daily goal count`() = runTest {
        val f = Fixture()
        val tag = f.repo.createOrGetTag("gym")
        val habit = countHabit(20L, tag.id, accumulating = false)
        f.habitDao.upsert(habit)
        f.taskDao.upsert(TaskEntity(id = 2L, title = "Push-ups"))
        f.repo.setTagsForTask(2L, setOf(tag.id))
        val today = Schedule.startOfDayMillis(System.currentTimeMillis())
        f.repo.addEffort(habit, today, 1.0, at = System.currentTimeMillis() - 60_000L)

        f.repo.toggleTask(2L)
        assertEquals(2.0, f.habitDao.completionForDay(20L, today)!!.value, 0.001)

        f.repo.undoTaskCompletion(setOf(2L))
        assertEquals(1.0, f.habitDao.completionForDay(20L, today)!!.value, 0.001)
        // The manual log stays; only the task's +1 went.
        assertEquals(1, f.countDao.events.size)
        assertEquals(1, f.effortDao.sessions.size)
    }

    @Test
    fun `reopening later keeps the Logbook line`() = runTest {
        val f = Fixture()
        f.taskDao.upsert(TaskEntity(id = 3L, title = "Pay rent"))
        f.repo.toggleTask(3L)
        f.repo.toggleTask(3L)
        assertFalse(f.taskDao.getById(3L)!!.done)
        assertEquals(1, f.completionDao.completions.size)
    }

    @Test
    fun `batch Done finishes only open tasks and undo opens exactly those`() = runTest {
        val f = Fixture()
        f.taskDao.upsert(TaskEntity(id = 1L, title = "A"))
        f.taskDao.upsert(TaskEntity(id = 2L, title = "B"))
        f.taskDao.upsert(TaskEntity(id = 3L, title = "C", done = true, completedAt = 1_000L))

        val done = f.repo.completeTasks(setOf(1L, 2L, 3L))
        assertEquals(setOf(1L, 2L), done)
        assertEquals(2, f.completionDao.completions.size)

        f.repo.undoTaskCompletion(done)
        assertFalse(f.taskDao.getById(1L)!!.done)
        assertFalse(f.taskDao.getById(2L)!!.done)
        assertTrue(f.taskDao.getById(3L)!!.done)
        assertTrue(f.completionDao.completions.isEmpty())
    }

    @Test
    fun `batch Done on a repeating task puts the next one on and undo takes it back`() = runTest {
        val f = Fixture()
        f.taskDao.upsert(TaskEntity(id = 1L, title = "Water the plants", recurrence = "FREQ=DAILY", dueAt = System.currentTimeMillis()))
        f.repo.completeTasks(setOf(1L))
        assertEquals(2, f.taskDao.observeAll().first().size)
        assertTrue(f.completionDao.completions.single().detailSnapshot!!.startsWith("Daily · next on "))

        f.repo.undoTaskCompletion(setOf(1L))
        assertEquals(listOf(1L), f.taskDao.observeAll().first().map { it.id })
    }

    @Test
    fun `apply moves each task to the day at its own time and undo puts it back`() = runTest {
        val f = Fixture()
        val zone = ZoneId.systemDefault()
        val at = LocalDate.of(2026, 10, 19).atTime(18, 30).atZone(zone).toInstant().toEpochMilli()
        f.taskDao.upsert(TaskEntity(id = 1L, title = "Timed", dueAt = at, priority = 1))
        f.taskDao.upsert(TaskEntity(id = 2L, title = "Undated", priority = 0))

        val target = LocalDate.of(2026, 10, 23)
        val old = f.repo.placeTasks(setOf(1L, 2L), target, clearDate = false, priority = 2)
        val timed = f.taskDao.getById(1L)!!
        assertEquals(target.atTime(18, 30).atZone(zone).toInstant().toEpochMilli(), timed.dueAt)
        assertEquals(2, timed.priority)
        val undated = f.taskDao.getById(2L)!!
        assertTrue(undated.allDay)
        assertEquals(2, undated.priority)

        f.repo.restoreTaskPlacements(old)
        assertEquals(at, f.taskDao.getById(1L)!!.dueAt)
        assertNull(f.taskDao.getById(2L)!!.dueAt)
        assertEquals(0, f.taskDao.getById(2L)!!.priority)
    }

    @Test
    fun `tag add and remove report only what changed`() = runTest {
        val f = Fixture()
        val home = f.repo.createOrGetTag("home")
        f.taskDao.upsert(TaskEntity(id = 1L, title = "A"))
        f.taskDao.upsert(TaskEntity(id = 2L, title = "B"))
        f.repo.setTagsForTask(1L, setOf(home.id))

        assertEquals(setOf(2L), f.repo.addTagToTasksFresh(setOf(1L, 2L), home.id))
        // Undo of the add removes it from task 2 only; task 1 keeps its own.
        f.repo.removeTagFromTasks(setOf(2L), home.id)
        assertEquals(listOf(home.id), f.repo.getTagsForTask(1L).map { it.id })
        assertTrue(f.repo.getTagsForTask(2L).isEmpty())

        assertEquals(setOf(1L), f.repo.removeTagFromTasksHad(setOf(1L, 2L), home.id))
    }

    @Test
    fun `delete then restore brings back the task, its tags and its links`() = runTest {
        val f = Fixture()
        val tag = f.repo.createOrGetTag("leetcode")
        f.habitDao.upsert(countHabit(10L, tag.id, accumulating = true))
        f.taskDao.upsert(TaskEntity(id = 1L, title = "Two medium problems"))
        f.repo.setTagsForTask(1L, setOf(tag.id))
        f.repo.toggleTask(1L)

        val removed = f.repo.deleteTasksForUndo(setOf(1L))
        assertNull(f.taskDao.getById(1L))
        assertEquals(1, removed.size)
        assertEquals(1, removed.completionIds.size)
        assertEquals(1, removed.countEventIds.size)

        f.repo.restoreTasks(removed)
        assertTrue(f.taskDao.getById(1L)!!.done)
        assertEquals(listOf(tag.id), f.repo.getTagsForTask(1L).map { it.id })
        assertEquals(1L, f.completionDao.completions.single().taskId)
        assertEquals(1L, f.countDao.events.single().sourceTaskId)
    }

    @Test
    fun `tidy keeps every Logbook line`() = runTest {
        val f = Fixture()
        val now = System.currentTimeMillis()
        f.taskDao.upsert(TaskEntity(id = 1L, title = "Old", done = true, completedAt = now - 40 * 86_400_000L))
        f.taskDao.upsert(TaskEntity(id = 2L, title = "New", done = true, completedAt = now - 86_400_000L))
        f.taskDao.upsert(TaskEntity(id = 3L, title = "Open"))
        f.completionDao.insert(TaskCompletionEntity(taskId = 1L, titleSnapshot = "Old", completedAt = now - 40 * 86_400_000L))

        assertEquals(listOf(1L), f.repo.tidyFinishedTasks(30, now).tasks.map { it.id })
        assertEquals(listOf(2L), f.repo.tidyFinishedTasks(null, now).tasks.map { it.id })
        assertEquals(listOf(3L), f.taskDao.observeAll().first().map { it.id })
        assertEquals(1, f.completionDao.completions.size)
    }
}
