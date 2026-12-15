package com.chiraglabs.meru.ui.tasks

import com.chiraglabs.meru.data.FakeCountEventDao
import com.chiraglabs.meru.data.FakeEffortSessionDao
import com.chiraglabs.meru.data.FakeHabitDao
import com.chiraglabs.meru.data.FakeTagDao
import com.chiraglabs.meru.data.FakeTaskCompletionDao
import com.chiraglabs.meru.data.FakeTaskDao
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TaskCompletionEntity
import com.chiraglabs.meru.data.TaskEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TaskViewsAndLogbookTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private lateinit var fakeTaskDao: FakeTaskDao
    private lateinit var fakeHabitDao: FakeHabitDao
    private lateinit var fakeEffortDao: FakeEffortSessionDao
    private lateinit var fakeTagDao: FakeTagDao
    private lateinit var fakeCountDao: FakeCountEventDao
    private lateinit var fakeCompletionDao: FakeTaskCompletionDao
    private lateinit var repo: Repository

    private val now = System.currentTimeMillis()
    private val oneDayMs = 86_400_000L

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
    fun `logbook separates tasks completed today from earlier completed tasks`() = runTest(testDispatcher) {
        // Task completed today
        val taskToday = TaskEntity(
            id = 1L,
            title = "Task Finished Today",
            done = true,
            completedAt = now + 1000L,
            updatedAt = now + 1000L,
        )
        // Task completed yesterday
        val taskYesterday = TaskEntity(
            id = 2L,
            title = "Task Finished Yesterday",
            done = true,
            completedAt = now - oneDayMs + 1000L,
            updatedAt = now - oneDayMs + 1000L,
        )
        // Task completed last week
        val taskLastWeek = TaskEntity(
            id = 3L,
            title = "Task Finished Last Week",
            done = true,
            completedAt = now - 7 * oneDayMs + 1000L,
            updatedAt = now - 7 * oneDayMs + 1000L,
        )
        // Active task
        val activeTask = TaskEntity(
            id = 4L,
            title = "Active Task",
            done = false,
            dueAt = now,
        )

        fakeTaskDao.upsert(taskToday)
        fakeTaskDao.upsert(taskYesterday)
        fakeTaskDao.upsert(taskLastWeek)
        fakeTaskDao.upsert(activeTask)

        // The accomplishment record is the Logbook source of truth
        fakeCompletionDao.insert(
            TaskCompletionEntity(taskId = 2L, titleSnapshot = "Task Finished Yesterday", prioritySnapshot = 1, completedAt = now - oneDayMs + 1000L),
        )
        fakeCompletionDao.insert(
            TaskCompletionEntity(taskId = 3L, titleSnapshot = "Task Finished Last Week", prioritySnapshot = 1, completedAt = now - 7 * oneDayMs + 1000L),
        )

        val vm = TasksViewModel(repo, computationDispatcher = testDispatcher, clockFlow = flowOf(now))
        backgroundScope.launch { vm.state.collect {} }
        testDispatcher.scheduler.advanceUntilIdle()

        val state = vm.state.value
        assertEquals(listOf("Active Task"), state.rows.filter { !it.task.done }.map { it.task.title })

        assertEquals(1, state.doneToday.size)
        assertEquals("Task Finished Today", state.doneToday.first().task.title)

        assertEquals(1, state.yesterdayCompletedCount)
        assertEquals(2, state.allCompletedCount)

        // The Logbook page groups the record by day: YESTERDAY, then the day a week ago.
        val days = Logbook.days(state.logbook, state.today, is24 = true)
        assertEquals("YESTERDAY", days.first().label)
        assertEquals("1 DONE", days.first().count)
        assertEquals(2, days.size)
        // Snapshots survive row deletion
        assertTrue(state.logbook.all { it.title.isNotEmpty() })
    }

    @Test
    fun `tidy takes finished rows off the list, keeps the record, and Undo puts them back`() = runTest(testDispatcher) {
        fakeTaskDao.upsert(TaskEntity(id = 1L, title = "Old Done Task", done = true, completedAt = now - 40 * oneDayMs))
        fakeTaskDao.upsert(TaskEntity(id = 2L, title = "Recent Done Task", done = true, completedAt = now - 2 * oneDayMs))
        fakeTaskDao.upsert(TaskEntity(id = 3L, title = "Active Task", done = false))
        fakeCompletionDao.insert(TaskCompletionEntity(taskId = 1L, titleSnapshot = "Old Done Task", prioritySnapshot = 1, completedAt = now - 40 * oneDayMs))
        fakeCompletionDao.insert(TaskCompletionEntity(taskId = 2L, titleSnapshot = "Recent Done Task", prioritySnapshot = 1, completedAt = now - 2 * oneDayMs))

        val vm = TasksViewModel(repo, computationDispatcher = testDispatcher, clockFlow = flowOf(now))
        backgroundScope.launch { vm.state.collect {} }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(2, vm.state.value.finishedCount)
        assertEquals(1, vm.state.value.finishedOldCount)

        // Older than 30 days: the ROW goes, the RECORD stays
        var removed: com.chiraglabs.meru.data.RemovedTasks? = null
        vm.tidy(Logbook.TIDY_DAYS) { removed = it }
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf("Old Done Task"), removed!!.tasks.map { it.title })
        assertEquals(1, vm.state.value.finishedCount)
        assertEquals(2, vm.state.value.allCompletedCount)

        // Undo: the row is back
        vm.restoreTasks(removed!!)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(2, vm.state.value.finishedCount)

        // All finished tasks — Logbook remains fully populated
        vm.tidy(null) {}
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, vm.state.value.finishedCount)
        assertEquals(2, vm.state.value.allCompletedCount)
        assertEquals(listOf("Active Task"), vm.state.value.rows.map { it.task.title })
    }

    @Test
    fun `rows carry open tasks and today's done ones, and the dock counts overdue by date`() = runTest(testDispatcher) {
        fakeTaskDao.upsert(TaskEntity(id = 1L, title = "Stale", dueAt = now - 2 * oneDayMs))
        fakeTaskDao.upsert(TaskEntity(id = 2L, title = "DueNow", dueAt = now))
        fakeTaskDao.upsert(TaskEntity(id = 3L, title = "Old win", done = true, completedAt = now - 3 * oneDayMs))

        val vm = TasksViewModel(repo, computationDispatcher = testDispatcher, clockFlow = flowOf(now))
        backgroundScope.launch { vm.state.collect {} }
        testDispatcher.scheduler.advanceUntilIdle()

        val state = vm.state.value
        assertEquals(listOf("DueNow", "Stale"), state.rows.map { it.task.title }.sorted())
        assertTrue(state.rows.first { it.task.id == 1L }.overdue)
        assertEquals(1, TaskList.overdueCount(fakeTaskDao.tasks.values.toList(), now))
    }

    @Test
    fun `task templates carry the QuickAdd board's lists`() {
        val templates = com.chiraglabs.meru.data.TaskTemplates.all
        assertTrue(templates.isNotEmpty())

        // Shopping starts with the QuickAdd board's five staples.
        val shopping = templates.first { it.id == "shopping" }
        assertEquals("Shopping list", shopping.title)
        assertEquals(5, shopping.items.size)

        // Films and books start empty; concrete lists carry items you'd tick as written.
        assertTrue(templates.first { it.id == "movies" }.items.isEmpty())
        assertEquals("Packing list", templates.first { it.id == "packing" }.title)
        assertTrue(templates.first { it.id == "packing" }.items.isNotEmpty())
    }

    @Test
    fun `templates have short chip labels and no placeholder prose`() {
        val templates = com.chiraglabs.meru.data.TaskTemplates.all
        assertEquals(templates.size, templates.map { it.id }.toSet().size)
        templates.forEach { t ->
            assertTrue("${t.id} chip label too long", t.chipLabel.length <= 14)
            t.items.forEach { item ->
                // Placeholder-style items ("Recommended novel / fiction") read as
                // instructions, not things to tick — they are what users deleted.
                assertTrue("${t.id}: '$item' looks like a placeholder", '/' !in item && item.length <= 24)
            }
        }
    }
}
