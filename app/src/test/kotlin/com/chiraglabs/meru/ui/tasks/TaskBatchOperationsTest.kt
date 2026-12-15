package com.chiraglabs.meru.ui.tasks

import com.chiraglabs.meru.data.TaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskBatchOperationsTest {

    private fun createTask(
        id: Long,
        title: String,
        done: Boolean = false,
        priority: Int = 0,
        dueAt: Long? = null,
    ) = TaskEntity(
        id = id,
        title = title,
        done = done,
        priority = priority,
        dueAt = dueAt,
    )

    @Test
    fun `toggle selection adds and removes task ids correctly`() {
        var selectedIds = setOf<Long>()

        fun toggle(id: Long) {
            selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
        }

        toggle(1L)
        assertEquals(setOf(1L), selectedIds)

        toggle(2L)
        assertEquals(setOf(1L, 2L), selectedIds)

        toggle(1L)
        assertEquals(setOf(2L), selectedIds)

        toggle(2L)
        assertTrue(selectedIds.isEmpty())
    }

    @Test
    fun `select all and deselect all toggles whole collection`() {
        val allTaskIds = setOf(10L, 20L, 30L, 40L)
        var selectedIds = setOf(10L)

        val isAllSelected = selectedIds.size == allTaskIds.size
        assertFalse(isAllSelected)

        // Select all
        selectedIds = allTaskIds
        assertEquals(4, selectedIds.size)
        assertTrue(selectedIds.size == allTaskIds.size)

        // Deselect all
        selectedIds = emptySet()
        assertTrue(selectedIds.isEmpty())
    }

    @Test
    fun `allSelectedDone correctly detects when all or some selected tasks are completed`() {
        val tasks = listOf(
            createTask(id = 1L, title = "Task 1", done = true),
            createTask(id = 2L, title = "Task 2", done = true),
            createTask(id = 3L, title = "Task 3", done = false),
        )

        // When selecting only done tasks
        val selectedOnlyDone = setOf(1L, 2L)
        val selectedTasks1 = tasks.filter { it.id in selectedOnlyDone }
        val allDone1 = selectedTasks1.isNotEmpty() && selectedTasks1.all { it.done }
        assertTrue(allDone1)

        // When selecting mixed tasks
        val selectedMixed = setOf(1L, 2L, 3L)
        val selectedTasks2 = tasks.filter { it.id in selectedMixed }
        val allDone2 = selectedTasks2.isNotEmpty() && selectedTasks2.all { it.done }
        assertFalse(allDone2)
    }

    @Test
    fun `batch deletion removes selected ids from master list`() {
        val tasks = listOf(
            createTask(id = 1L, title = "A"),
            createTask(id = 2L, title = "B"),
            createTask(id = 3L, title = "C"),
            createTask(id = 4L, title = "D"),
        )
        val toDelete = setOf(2L, 4L)

        val remaining = tasks.filterNot { it.id in toDelete }
        assertEquals(listOf(1L, 3L), remaining.map { it.id })
    }

    @Test
    fun `batch priority update applies new priority to selected subset`() {
        val tasks = listOf(
            createTask(id = 1L, title = "A", priority = 0),
            createTask(id = 2L, title = "B", priority = 0),
            createTask(id = 3L, title = "C", priority = 0),
        )
        val selectedIds = setOf(1L, 3L)
        val newPriority = 2 // High

        val updated = tasks.map { task ->
            if (task.id in selectedIds) task.copy(priority = newPriority) else task
        }

        assertEquals(2, updated.first { it.id == 1L }.priority)
        assertEquals(0, updated.first { it.id == 2L }.priority)
        assertEquals(2, updated.first { it.id == 3L }.priority)
    }

    @Test
    fun `batch due date update applies date and allDay flags correctly`() {
        val tasks = listOf(
            createTask(id = 1L, title = "A", dueAt = null),
            createTask(id = 2L, title = "B", dueAt = 1000L),
        )
        val selectedIds = setOf(1L, 2L)
        val targetDueAt = 55555L

        val updated = tasks.map { task ->
            if (task.id in selectedIds) task.copy(dueAt = targetDueAt, allDay = true) else task
        }

        assertTrue(updated.all { it.dueAt == 55555L && it.allDay })
    }
}
