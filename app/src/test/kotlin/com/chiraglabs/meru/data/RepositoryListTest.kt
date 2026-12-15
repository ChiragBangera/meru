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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Lists that never end (widgets canvas, board 4) and the task widget's own
 * moves: ticking the last item leaves the task open, + adds to the top or
 * unticks what's there, "Clear N done" drops the ticked ones.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RepositoryListTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var tasks: FakeTaskDao
    private lateinit var completions: FakeTaskCompletionDao
    private lateinit var repo: Repository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        tasks = FakeTaskDao()
        completions = FakeTaskCompletionDao()
        repo = Repository(
            taskDao = tasks,
            habitDao = FakeHabitDao(),
            effortSessionDao = FakeEffortSessionDao(),
            tagDao = FakeTagDao(),
            countEventDao = FakeCountEventDao(),
            completionDao = completions,
            runInTransaction = { it() },
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private suspend fun list(vararg items: Pair<String, Boolean>, neverEnds: Boolean = true) {
        tasks.upsert(TaskEntity(id = 1, title = "Shopping", neverEnds = neverEnds, checklistJson = encodeChecklist(items.map { ChecklistItem(it.first, it.second) })))
    }

    private suspend fun items() = decodeChecklist(tasks.getById(1)!!.checklistJson).map { it.title to it.done }

    @Test
    fun `ticking the last item leaves a list that never ends open`() = runTest(testDispatcher) {
        list("Milk" to true, "Eggs" to false)
        repo.toggleChecklistItem(1, 1)
        assertFalse(tasks.getById(1)!!.done)
        assertTrue(completions.completions.isEmpty())
        assertEquals(listOf("Milk" to true, "Eggs" to true), items())
    }

    @Test
    fun `an ordinary task still completes on its last item`() = runTest(testDispatcher) {
        list("Milk" to true, "Eggs" to false, neverEnds = false)
        repo.toggleChecklistItem(1, 1)
        assertTrue(tasks.getById(1)!!.done)
    }

    @Test
    fun `a new item goes to the top, and one already there is unticked instead`() = runTest(testDispatcher) {
        list("Milk" to true, "Eggs" to false)
        repo.addToList(1, "Spinach")
        assertEquals(listOf("Spinach" to false, "Milk" to true, "Eggs" to false), items())
        repo.addToList(1, "  milk ")
        assertEquals(listOf("Spinach" to false, "Milk" to false, "Eggs" to false), items())
        repo.addToList(1, "   ")
        assertEquals(3, items().size)
    }

    @Test
    fun `the sheet's line says what each add did`() = runTest(testDispatcher) {
        list("Milk" to false, "Eggs" to true)
        assertEquals("Added Butter", repo.addToList(1, " Butter ").words)
        assertEquals("Eggs is back on the list", repo.addToList(1, "eggs").words)
        assertEquals("Milk is already on the list", repo.addToList(1, "MILK").words)
        assertEquals("", repo.addToList(1, "  ").words)
        tasks.upsert(tasks.getById(1)!!.copy(checklistJson = encodeChecklist((1..MAX_CHECKLIST_ITEMS).map { ChecklistItem("Item $it") })))
        assertEquals(ListAdd.Kind.FULL, repo.addToList(1, "One more").kind)
    }

    @Test
    fun `clear drops the ticked items and keeps the list`() = runTest(testDispatcher) {
        list("Milk" to true, "Eggs" to false, "Bread" to true)
        repo.clearDoneItems(1)
        assertEquals(listOf("Eggs" to false), items())
        repo.toggleChecklistItem(1, 0)
        repo.clearDoneItems(1)
        assertEquals(emptyList<Pair<String, Boolean>>(), items())
        assertTrue(hasChecklistFeature(tasks.getById(1)!!.checklistJson))
    }

    @Test
    fun `a widget's tick finds its item by name when the list moved`() = runTest(testDispatcher) {
        list("Milk" to false, "Eggs" to false)
        // Drawn with Eggs at 1, but Spinach was added at the top since.
        repo.addToList(1, "Spinach")
        repo.toggleChecklistItem(1, 1, "Eggs")
        assertEquals(listOf("Spinach" to false, "Milk" to false, "Eggs" to true), items())
    }
}
