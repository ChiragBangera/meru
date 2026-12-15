package com.chiraglabs.meru.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The completion-rule net for task checklists:
 *  R1  last item ticked  -> task auto-completes through the standard choke point
 *  R2  any item unticked -> task reopens, logbook record survives
 *  R3  item added to a done task -> task reopens
 * plus the guarantee that batch operations and unrelated edits never mutate
 * checklist state behind the user's back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RepositoryChecklistTest {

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

    private suspend fun seedTask(
        id: Long,
        items: List<ChecklistItem>,
        done: Boolean = false,
    ): TaskEntity {
        val task = TaskEntity(id = id, title = "T$id", done = done).let {
            it.copy(checklistJson = encodeChecklist(items))
        }
        fakeTaskDao.upsert(task)
        return task
    }

    // ── R1 ───────────────────────────────────────────────────────────────

    @Test
    fun `ticking the final open item auto-completes and writes one logbook event`() = runTest(testDispatcher) {
        // Fresh task: NO prior manual completion, so this record must be the
        // checklist-driven one carrying the fresh digest snapshot.
        seedTask(1L, listOf(ChecklistItem("A", done = true), ChecklistItem("B")))

        repo.toggleChecklistItem(1L, 1)

        val task = fakeTaskDao.getById(1L)!!
        assertTrue(task.done)
        assertNotNull(task.completedAt)
        assertEquals(1, fakeCompletionDao.completions.size)
        val record = fakeCompletionDao.completions.single()
        assertEquals("Checklist 2/2 · A, B", record.detailSnapshot)
    }

    @Test
    fun `unticking an item of an auto-completed task reopens but keeps the record`() = runTest(testDispatcher) {
        seedTask(1L, listOf(ChecklistItem("A"), ChecklistItem("B")))
        repo.toggleChecklistItem(1L, 0)
        repo.toggleChecklistItem(1L, 1) // now complete, record written
        val firstAt = fakeCompletionDao.completions.single().completedAt

        repo.toggleChecklistItem(1L, 1) // reopen

        val task = fakeTaskDao.getById(1L)!!
        assertFalse(task.done)
        assertNull(task.completedAt)
        assertEquals(1, fakeCompletionDao.completions.size)
        assertEquals(firstAt, fakeCompletionDao.completions.single().completedAt)

        // Re-completion stays idempotent on the FIRST timestamp
        repo.toggleChecklistItem(1L, 1)
        assertEquals(1, fakeCompletionDao.completions.size)
        assertEquals(firstAt, fakeCompletionDao.completions.single().completedAt)
    }

    @Test
    fun `adding an item to a done task reopens it`() = runTest(testDispatcher) {
        seedTask(1L, listOf(ChecklistItem("A", done = true)), done = true)

        repo.addChecklistItems(1L, listOf("B"))

        val task = fakeTaskDao.getById(1L)!!
        assertFalse(task.done)
        assertEquals(listOf("A", "B"), decodeChecklist(task.checklistJson).map { it.title })
    }

    @Test
    fun `adding respects the cap and trims blanks`() = runTest(testDispatcher) {
        seedTask(1L, List(MAX_CHECKLIST_ITEMS - 1) { ChecklistItem("F$it") })

        repo.addChecklistItems(1L, listOf("  ", "One", "Two", "Three"))

        val items = decodeChecklist(fakeTaskDao.getById(1L)!!.checklistJson)
        assertEquals(MAX_CHECKLIST_ITEMS, items.size)
        assertEquals("One", items.last().title)
    }

    // ── Isolation guarantees ─────────────────────────────────────────────

    @Test
    fun `batch completion never mutates checklist items`() = runTest(testDispatcher) {
        val items = listOf(ChecklistItem("A"), ChecklistItem("B"), ChecklistItem("C"))
        seedTask(1L, items)

        repo.setDoneTasks(setOf(1L), true)

        val task = fakeTaskDao.getById(1L)!!
        assertTrue(task.done)
        assertEquals(items, decodeChecklist(task.checklistJson))
    }

    @Test
    fun `unrelated editor save on a batch-done partial checklist does not reopen`() = runTest(testDispatcher) {
        val items = listOf(ChecklistItem("A", done = true), ChecklistItem("B"))
        val seeded = seedTask(1L, items)
        repo.setDoneTasks(setOf(1L), true) // done with partial checklist

        // Editor saves the SAME checklist back, only tags change
        repo.saveTaskWithTags(seeded.copy(done = true), tagIds = setOf())

        assertTrue(fakeTaskDao.getById(1L)!!.done)
    }

    @Test
    fun `editor save that adds an open item to a done task reopens via R3`() = runTest(testDispatcher) {
        val seeded = seedTask(1L, listOf(ChecklistItem("A", done = true)))
        repo.setDoneTasks(setOf(1L), true)

        val edited = seeded.copy(
            done = true,
            checklistJson = encodeChecklist(listOf(ChecklistItem("A", done = true), ChecklistItem("B"))),
        )
        repo.saveTaskWithTags(edited, tagIds = setOf())

        assertFalse(fakeTaskDao.getById(1L)!!.done)
    }

    // ── Mechanical safety ────────────────────────────────────────────────

    @Test
    fun `out-of-range indices are safe no-ops`() = runTest(testDispatcher) {
        seedTask(1L, listOf(ChecklistItem("A")))
        val before = fakeTaskDao.getById(1L)!!

        repo.toggleChecklistItem(1L, 5)
        repo.toggleChecklistItem(1L, -1)

        assertEquals(before.checklistJson, fakeTaskDao.getById(1L)!!.checklistJson)
        assertFalse(fakeTaskDao.getById(1L)!!.done)
    }


    // ── Fixing an item ───────────────────────────────────────────────────

    @Test
    fun `renaming an item keeps its tick and place`() = runTest(testDispatcher) {
        seedTask(30L, listOf(ChecklistItem("Mlik", done = true, completedAt = 5L), ChecklistItem("Eggs")))

        repo.renameChecklistItem(30L, 0, "Mlik", "  Milk ")

        val items = decodeChecklist(fakeTaskDao.getById(30L)!!.checklistJson)
        assertEquals(listOf("Milk", "Eggs"), items.map { it.title })
        assertTrue(items[0].done)
        assertEquals(5L, items[0].completedAt)
    }

    @Test
    fun `a blank new name changes nothing`() = runTest(testDispatcher) {
        seedTask(31L, listOf(ChecklistItem("Eggs")))

        repo.renameChecklistItem(31L, 0, "Eggs", "   ")

        assertEquals("Eggs", decodeChecklist(fakeTaskDao.getById(31L)!!.checklistJson).single().title)
    }

    @Test
    fun `renaming follows an item that moved, and ignores one that is gone`() = runTest(testDispatcher) {
        seedTask(32L, listOf(ChecklistItem("Bread"), ChecklistItem("Mlik")))

        repo.renameChecklistItem(32L, 0, "Mlik", "Milk")
        repo.renameChecklistItem(32L, 0, "Jam", "Honey")

        assertEquals(listOf("Bread", "Milk"), decodeChecklist(fakeTaskDao.getById(32L)!!.checklistJson).map { it.title })
    }

    @Test
    fun `renaming does not apply the completion rules`() = runTest(testDispatcher) {
        // Done as a whole with one item left open: fixing a word must not reopen it.
        seedTask(33L, listOf(ChecklistItem("A", done = true), ChecklistItem("Bee")), done = true)

        repo.renameChecklistItem(33L, 1, "Bee", "B")

        assertTrue(fakeTaskDao.getById(33L)!!.done)
    }

    @Test
    fun `removing the last open item completes the task`() = runTest(testDispatcher) {
        seedTask(34L, listOf(ChecklistItem("A", done = true), ChecklistItem("B")))

        repo.removeChecklistItem(34L, 1, "B")

        val task = fakeTaskDao.getById(34L)!!
        assertTrue(task.done)
        assertEquals(listOf("A"), decodeChecklist(task.checklistJson).map { it.title })
    }

    @Test
    fun `removing the only item leaves an empty list, not a done task`() = runTest(testDispatcher) {
        seedTask(35L, listOf(ChecklistItem("A")))

        repo.removeChecklistItem(35L, 0, "A")

        val task = fakeTaskDao.getById(35L)!!
        assertFalse(task.done)
        assertEquals(CHECKLIST_ENABLED_EMPTY, task.checklistJson)
    }
}
