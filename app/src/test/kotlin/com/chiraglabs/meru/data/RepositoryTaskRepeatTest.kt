package com.chiraglabs.meru.data

import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

/** Ticking a repeating task files it and puts the next one on the list; Undo takes that back. */
@OptIn(ExperimentalCoroutinesApi::class)
class RepositoryTaskRepeatTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var tasks: FakeTaskDao
    private lateinit var tags: FakeTagDao
    private lateinit var completions: FakeTaskCompletionDao
    private lateinit var repo: Repository
    private val zone = ZoneId.systemDefault()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        tasks = FakeTaskDao()
        tags = FakeTagDao()
        completions = FakeTaskCompletionDao()
        repo = Repository(
            taskDao = tasks,
            habitDao = FakeHabitDao(),
            effortSessionDao = FakeEffortSessionDao(),
            tagDao = tags,
            countEventDao = FakeCountEventDao(),
            completionDao = completions,
            runInTransaction = { it() },
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun at(date: LocalDate, hour: Int) = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `tick makes the next one with the same checklist unticked`() = runTest(testDispatcher) {
        val today = LocalDate.now(zone)
        tasks.upsert(
            TaskEntity(
                id = 1L, title = "Water plants", notes = "Balcony first", priority = 2,
                dueAt = at(today, 18), reminderEnabled = true,
                checklistJson = encodeChecklist(listOf(ChecklistItem("Fern", done = true), ChecklistItem("Basil"))),
                recurrence = "FREQ=DAILY",
            ),
        )
        tags.insert(TagEntity(id = 7L, name = "Home", normalizedName = "home"))
        tags.insertTaskTagCrossRefs(listOf(TaskTagCrossRef(1L, 7L)))
        repo.toggleTask(1L)

        val all = tasks.observeAll().first()
        assertEquals(2, all.size)
        val next = all.single { it.id != 1L }
        assertFalse(next.done)
        assertEquals("Balcony first", next.notes)
        assertEquals(2, next.priority)
        assertEquals("FREQ=DAILY", next.recurrence)
        assertEquals(at(today.plusDays(1), 18), next.dueAt)
        assertEquals(listOf(false, false), decodeChecklist(next.checklistJson).map { it.done })
        assertEquals(listOf(7L), tags.taskTags.filter { it.taskId == next.id }.map { it.tagId })
        assertEquals(1, completions.completions.size)
    }

    @Test
    fun `undo takes the next one back and a re-tick makes it again`() = runTest(testDispatcher) {
        val today = LocalDate.now(zone)
        tasks.upsert(TaskEntity(id = 1L, title = "Pay rent", dueAt = at(today, 18), recurrence = "FREQ=MONTHLY;BYMONTHDAY=${today.dayOfMonth}"))
        repo.toggleTask(1L)
        assertEquals(2, tasks.observeAll().first().size)
        repo.toggleTask(1L) // Undo
        assertEquals(listOf(1L), tasks.observeAll().first().map { it.id })
        repo.toggleTask(1L)
        assertEquals(2, tasks.observeAll().first().size)
    }

    @Test
    fun `the next one starts without a planned time, and undo still finds it`() = runTest(testDispatcher) {
        val today = LocalDate.now(zone)
        tasks.upsert(
            TaskEntity(id = 1L, title = "Water plants", dueAt = at(today, 18), recurrence = "FREQ=DAILY", plannedDay = today.toEpochDay(), plannedMinute = 1290, plannedMinutes = 30, plannedRemind = true),
        )
        repo.toggleTask(1L)
        val next = tasks.observeAll().first().single { it.id != 1L }
        assertEquals(listOf(null, null, null, false), listOf(next.plannedDay, next.plannedMinute, next.plannedMinutes, next.plannedRemind))
        repo.toggleTask(1L) // Undo
        val back = tasks.observeAll().first().single()
        assertEquals(1290, back.plannedMinute)
    }

    @Test
    fun `another due date leaves the planned time alone`() = runTest(testDispatcher) {
        val today = LocalDate.now(zone)
        tasks.upsert(TaskEntity(id = 1L, title = "Pack", dueAt = at(today.minusDays(2), 18), plannedDay = today.toEpochDay(), plannedMinute = 1335, plannedMinutes = 30))
        repo.moveTasksToToday(setOf(1L))
        repo.placeTask(1L, day = today.plusDays(3))
        val t = tasks.getById(1L)!!
        assertEquals(at(today.plusDays(3), 18), t.dueAt)
        assertEquals(listOf<Any?>(today.toEpochDay(), 1335, 30), listOf(t.plannedDay, t.plannedMinute, t.plannedMinutes))
    }

    @Test
    fun `a counted repeat stops at its last one`() = runTest(testDispatcher) {
        val today = LocalDate.now(zone)
        tasks.upsert(TaskEntity(id = 1L, title = "Physio", dueAt = at(today, 9), recurrence = "FREQ=DAILY;COUNT=2"))
        repo.toggleTask(1L)
        val next = tasks.observeAll().first().single { it.id != 1L }
        assertEquals("FREQ=DAILY;COUNT=1", next.recurrence)
        repo.toggleTask(next.id)
        assertEquals(2, tasks.observeAll().first().size)
    }

    @Test
    fun `after I finish counts from the tick and lands all day without a due date`() = runTest(testDispatcher) {
        tasks.upsert(TaskEntity(id = 1L, title = "Haircut", recurAfterDays = 42))
        repo.toggleTask(1L)
        val next = tasks.observeAll().first().single { it.id != 1L }
        assertEquals(LocalDate.now(zone).plusDays(42).atStartOfDay(zone).toInstant().toEpochMilli(), next.dueAt)
        assertEquals(true, next.allDay)
        assertEquals(42, next.recurAfterDays)
    }
}
