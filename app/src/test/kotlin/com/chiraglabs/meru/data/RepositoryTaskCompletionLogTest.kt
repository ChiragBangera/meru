package com.chiraglabs.meru.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Regression net for the append-only task accomplishment record:
 * idempotent writes, survival of every row-cleanup path, and the
 * tagless-task guarantee at the single repository choke point.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RepositoryTaskCompletionLogTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private lateinit var fakeTaskDao: FakeTaskDao
    private lateinit var fakeHabitDao: FakeHabitDao
    private lateinit var fakeEffortDao: FakeEffortSessionDao
    private lateinit var fakeTagDao: FakeTagDao
    private lateinit var fakeCountDao: FakeCountEventDao
    private lateinit var fakeCompletionDao: FakeTaskCompletionDao
    private lateinit var repo: Repository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeTaskDao = FakeTaskDao()
        fakeHabitDao = FakeHabitDao()
        fakeEffortDao = FakeEffortSessionDao()
        fakeTagDao = FakeTagDao()
        fakeCountDao = FakeCountEventDao()
        fakeCompletionDao = FakeTaskCompletionDao()

        repo = Repository(
            taskDao = fakeTaskDao,
            habitDao = fakeHabitDao,
            effortSessionDao = fakeEffortDao,
            tagDao = fakeTagDao,
            countEventDao = fakeCountDao,
            completionDao = fakeCompletionDao,
            runInTransaction = { it() },
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `completing a task writes exactly one record and repeats are idempotent`() = runTest(testDispatcher) {
        fakeTaskDao.upsert(TaskEntity(id = 1L, title = "Buy milk"))
        repo.toggleTask(1L)
        assertEquals(1, fakeCompletionDao.completions.size)

        val firstAt = fakeCompletionDao.completions.single().completedAt

        // Undo -> re-do must not duplicate nor rewrite the FIRST timestamp
        repo.toggleTask(1L)
        assertEquals(1, fakeCompletionDao.completions.size)
        repo.toggleTask(1L)
        assertEquals(1, fakeCompletionDao.completions.size)
        assertEquals(firstAt, fakeCompletionDao.completions.single().completedAt)
        assertTrue(fakeCompletionDao.completions.single().taskId == 1L)
    }

    @Test
    fun `batch completion records every newly done task exactly once`() = runTest(testDispatcher) {
        fakeTaskDao.upsert(TaskEntity(id = 1L, title = "A"))
        fakeTaskDao.upsert(TaskEntity(id = 2L, title = "B", done = true))
        repo.setDoneTasks(setOf(1L, 2L, 3L), true)
        assertEquals(1, fakeCompletionDao.completions.size)
        assertEquals("A", fakeCompletionDao.completions.single().titleSnapshot)
    }

    @Test
    fun `un-completing never removes the record`() = runTest(testDispatcher) {
        fakeTaskDao.upsert(TaskEntity(id = 1L, title = "Stretch"))
        repo.toggleTask(1L)
        repo.toggleTask(1L) // undo
        assertEquals(1, fakeCompletionDao.completions.size)
        assertEquals("Stretch", fakeCompletionDao.completions.single().titleSnapshot)
    }

    @Test
    fun `deleting the task keeps the record via title snapshot`() = runTest(testDispatcher) {
        fakeTaskDao.upsert(TaskEntity(id = 1L, title = "Finished thing"))
        repo.toggleTask(1L)
        repo.deleteTask(1L)

        assertNull(fakeTaskDao.getById(1L))
        val record = fakeCompletionDao.completions.single()
        assertEquals("Finished thing", record.titleSnapshot)
        assertEquals(1L, record.taskId) // SET_NULL happens at DB level; fake keeps raw value
    }

    @Test
    fun `row cleanup paths never touch the record`() = runTest(testDispatcher) {
        fakeTaskDao.upsert(TaskEntity(id = 1L, title = "Old", done = true, completedAt = 1000L))
        fakeTaskDao.upsert(TaskEntity(id = 2L, title = "Recent", done = true, completedAt = System.currentTimeMillis()))
        fakeCompletionDao.insert(TaskCompletionEntity(taskId = 1L, titleSnapshot = "Old", prioritySnapshot = 0, completedAt = 1000L))
        fakeCompletionDao.insert(TaskCompletionEntity(taskId = 2L, titleSnapshot = "Recent", prioritySnapshot = 1, completedAt = System.currentTimeMillis()))

        repo.tidyFinishedTasks(olderThanDays = 7)
        assertEquals(2, fakeCompletionDao.count())

        repo.tidyFinishedTasks(olderThanDays = null)
        assertEquals(2, fakeCompletionDao.count())
        assertNotNull(fakeCompletionDao.completions.firstOrNull { it.titleSnapshot == "Old" })
    }

    @Test
    fun `tagless unlinked task still earns its record`() = runTest(testDispatcher) {
        // No habits, no tags anywhere in the fixture — guards the old
        // early-return-before-write regression.
        fakeTaskDao.upsert(TaskEntity(id = 1L, title = "Solo win"))
        repo.toggleTask(1L)
        assertEquals(1, fakeCompletionDao.count())
        assertEquals("Solo win", fakeCompletionDao.completions.single().titleSnapshot)
    }

    @Test
    fun `retention sweep trims only entries older than the window`() = runTest(testDispatcher) {
        val now = System.currentTimeMillis()
        val dayMs = 86_400_000L
        fakeCompletionDao.insert(TaskCompletionEntity(taskId = 1L, titleSnapshot = "Ancient", prioritySnapshot = 0, completedAt = now - 400 * dayMs))
        fakeCompletionDao.insert(TaskCompletionEntity(taskId = 2L, titleSnapshot = "Oldish", prioritySnapshot = 0, completedAt = now - 100 * dayMs))
        fakeCompletionDao.insert(TaskCompletionEntity(taskId = 3L, titleSnapshot = "Fresh", prioritySnapshot = 0, completedAt = now - dayMs))

        // Zero/negative means keep forever — no-op
        repo.trimTaskCompletionHistory(0)
        assertEquals(3, fakeCompletionDao.count())

        repo.trimTaskCompletionHistory(365)
        assertEquals(2, fakeCompletionDao.count())
        assertNull(fakeCompletionDao.completions.firstOrNull { it.titleSnapshot == "Ancient" })

        repo.trimTaskCompletionHistory(90)
        assertEquals(1, fakeCompletionDao.count())
        assertEquals("Fresh", fakeCompletionDao.completions.single().titleSnapshot)
    }
}
