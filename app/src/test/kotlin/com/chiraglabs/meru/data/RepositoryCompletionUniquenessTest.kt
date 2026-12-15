package com.chiraglabs.meru.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the UNIQUE(habitId, day) + INSERT OR IGNORE contract in
 * habit_completions and the UNIQUE(habitId, sourceTaskId) contract in
 * count_events: concurrent or repeated writes collapse to one row instead
 * of duplicating history or throwing.
 */
class RepositoryCompletionUniquenessTest {

    private val day = 86_400_000L * 20_000

    private class Fixture {
        val taskDao = FakeTaskDao()
        val habitDao = FakeHabitDao()
        val effortDao = FakeEffortSessionDao()
        val tagDao = FakeTagDao()
        val countEventDao = FakeCountEventDao()
        val repo = Repository(taskDao, habitDao, effortDao, tagDao, countEventDao)
    }

    private fun doneHabit(id: Long = 1L) = HabitEntity(
        id = id,
        title = "Habit $id",
        trackingMode = TrackingMode.DONE.ordinal,
    )

    @Test
    fun `double completeCheckIn same day writes one row and one session`() = runTest {
        val f = Fixture()
        f.habitDao.upsert(doneHabit())
        f.repo.completeCheckIn(f.habitDao.getById(1L)!!, day)
        f.repo.completeCheckIn(f.habitDao.getById(1L)!!, day)

        val completions = f.habitDao.observeAllCompletions().first()
            .filter { it.habitId == 1L && it.day == day }
        assertEquals(1, completions.size)
        assertEquals(1, f.effortDao.sessions.count { it.habitId == 1L && it.day == day })
    }

    @Test
    fun `duplicate raw inserts are ignored not duplicated`() = runTest {
        val f = Fixture()
        val first = f.habitDao.insertCompletion(CompletionEntity(habitId = 1L, day = day, value = 1.0))
        val second = f.habitDao.insertCompletion(CompletionEntity(habitId = 1L, day = day, value = 1.0))
        assertTrue(first != -1L)
        assertEquals(-1L, second)
        assertEquals(1.0, f.habitDao.completionForDay(1L, day)!!.value, 0.001)
    }

    @Test
    fun `same linked task credits two accumulating habits but never twice`() = runTest {
        val f = Fixture()
        val tag = f.repo.createOrGetTag("Shared")
        val habitA = HabitEntity(
            id = 10L, title = "A",
            trackingMode = TrackingMode.COUNT.ordinal,
            countBehavior = CountBehavior.ACCUMULATING.ordinal,
            linkedTagId = tag.id,
        )
        val habitB = HabitEntity(
            id = 11L, title = "B",
            trackingMode = TrackingMode.COUNT.ordinal,
            countBehavior = CountBehavior.ACCUMULATING.ordinal,
            linkedTagId = tag.id,
        )
        f.habitDao.upsert(habitA)
        f.habitDao.upsert(habitB)
        val task = TaskEntity(id = 100L, title = "Shared work", done = false)
        f.taskDao.upsert(task)
        f.repo.setTagsForTask(task.id, setOf(tag.id))

        f.repo.toggleTask(task.id)

        assertEquals(1, f.repo.countEventsForHabit(habitA.id).first().size)
        assertEquals(1, f.repo.countEventsForHabit(habitB.id).first().size)

        // Re-triggering completion is idempotent per habit.
        f.repo.setDoneTasks(setOf(task.id), true)
        assertEquals(1, f.repo.countEventsForHabit(habitA.id).first().size)
        assertEquals(1, f.repo.countEventsForHabit(habitB.id).first().size)
    }

    @Test
    fun `completeStep is idempotent and never undoes`() = runTest {
        val f = Fixture()
        f.habitDao.upsert(
            doneHabit().copy(
                stepsJson = encodeSteps(listOf(HabitStep("Sit"), HabitStep("Breathe"))),
                target = 2.0,
            ),
        )
        val habit = f.habitDao.getById(1L)!!

        f.repo.completeStep(habit, 0, day)
        f.repo.completeStep(f.habitDao.getById(1L)!!, 0, day)

        val steps = decodeSteps(f.habitDao.getById(1L)!!.stepsJson, forDay = day)
        assertTrue(steps[0].done)
        // Exactly one CHECKIN session for the step despite the double tap.
        assertEquals(
            1,
            f.effortDao.sessions.count { it.habitId == 1L && it.day == day && it.note == "Step: Sit" },
        )
    }
}
