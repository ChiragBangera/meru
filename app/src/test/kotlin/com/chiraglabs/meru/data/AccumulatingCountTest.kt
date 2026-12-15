package com.chiraglabs.meru.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccumulatingCountTest {

    private val day = 86_400_000L * 20_000

    private class Fixture {
        val taskDao = FakeTaskDao()
        val habitDao = FakeHabitDao()
        val effortDao = FakeEffortSessionDao()
        val tagDao = FakeTagDao()
        val countEventDao = FakeCountEventDao()
        val repo = Repository(taskDao, habitDao, effortDao, tagDao, countEventDao)
    }

    private fun accumulatingHabit(
        id: Long = 1L,
        title: String = "Books Read",
        unitLabel: String = "books",
        linkedTagId: Long? = null,
    ) = HabitEntity(
        id = id,
        title = title,
        trackingMode = TrackingMode.COUNT.ordinal,
        countBehavior = CountBehavior.ACCUMULATING.ordinal,
        unitLabel = unitLabel,
        linkedTagId = linkedTagId,
    )

    @Test
    fun `schedule engine never completes accumulating count habits`() {
        val habit = accumulatingHabit()
        val index = Schedule.CompletionIndex.of(emptyList())

        assertTrue(habit.isAccumulating)
        assertFalse(Schedule.isComplete(habit, index, day))
        assertEquals(0f, Schedule.periodProgress(habit, index, day), 0.001f)
    }

    @Test
    fun `manual count events append to history and increment lifetime total`() = runTest {
        val f = Fixture()
        val habit = accumulatingHabit(id = 1L)
        f.habitDao.upsert(habit)

        f.repo.addCountEvent(habit.id, amount = 1.0, source = CountEventSource.MANUAL, day = day, note = "Finished book 1")
        f.repo.addCountEvent(habit.id, amount = 2.0, source = CountEventSource.MANUAL, day = day, note = "Finished 2 short novellas")

        val events = f.repo.countEventsForHabit(habit.id).first()
        assertEquals(2, events.size)

        val total = f.repo.totalCountForHabit(habit.id).first()
        assertEquals(3.0, total, 0.001)
    }

    @Test
    fun `corrections adjust total with CORRECTION source`() = runTest {
        val f = Fixture()
        val habit = accumulatingHabit(id = 1L)
        f.habitDao.upsert(habit)

        f.repo.addCountEvent(habit.id, amount = 5.0, source = CountEventSource.MANUAL, day = day)
        f.repo.logCountCorrection(habit.id, delta = -1.0, day = day, note = "Logged 1 extra by mistake")

        val events = f.repo.countEventsForHabit(habit.id).first()
        assertEquals(2, events.size)
        assertEquals(CountEventSource.CORRECTION.ordinal, events.first { it.amount < 0 }.source)

        val total = f.repo.totalCountForHabit(habit.id).first()
        assertEquals(4.0, total, 0.001)
    }

    @Test
    fun `completing a linked task automatically logs count event idempotently`() = runTest {
        val f = Fixture()
        val tag = f.repo.createOrGetTag("Reading")
        val habit = accumulatingHabit(id = 10L, linkedTagId = tag.id)
        f.habitDao.upsert(habit)

        val task = TaskEntity(id = 100L, title = "Read Chapter 4", done = false)
        f.taskDao.upsert(task)
        f.repo.setTagsForTask(task.id, setOf(tag.id))

        // Complete the task
        f.repo.toggleTask(task.id)
        assertTrue(f.taskDao.getById(task.id)?.done == true)

        var events = f.repo.countEventsForHabit(habit.id).first()
        assertEquals(1, events.size)
        assertEquals(CountEventSource.LINKED_TASK.ordinal, events.single().source)
        assertEquals(100L, events.single().sourceTaskId)
        assertEquals(1.0, events.single().amount, 0.001)

        // Attempting duplicate completion / re-triggering completion must be idempotent
        f.repo.setDoneTasks(setOf(task.id), true)
        events = f.repo.countEventsForHabit(habit.id).first()
        assertEquals(1, events.size) // Remains 1

        val total = f.repo.totalCountForHabit(habit.id).first()
        assertEquals(1.0, total, 0.001)
    }

    @Test
    fun `uncompleting or deleting a linked task never deletes count events`() = runTest {
        val f = Fixture()
        val tag = f.repo.createOrGetTag("Workout")
        val habit = accumulatingHabit(id = 5L, linkedTagId = tag.id)
        f.habitDao.upsert(habit)

        val task = TaskEntity(id = 50L, title = "Morning pushups", done = false)
        f.taskDao.upsert(task)
        f.repo.setTagsForTask(task.id, setOf(tag.id))

        // Complete
        f.repo.toggleTask(task.id)
        assertEquals(1, f.countEventDao.events.size)

        // Uncomplete (toggle back to false)
        f.repo.toggleTask(task.id)
        assertFalse(f.taskDao.getById(task.id)?.done == true)
        assertEquals(1, f.countEventDao.events.size) // Preserved!

        // Delete task
        f.repo.deleteTask(task.id)
        assertEquals(1, f.countEventDao.events.size) // Preserved!
    }
}
