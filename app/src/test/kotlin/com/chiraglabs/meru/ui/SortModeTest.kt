package com.chiraglabs.meru.ui

import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.settings.HabitSortMode
import com.chiraglabs.meru.settings.TaskSortMode
import com.chiraglabs.meru.ui.habits.HabitRowUi
import com.chiraglabs.meru.ui.tasks.TaskUi
import org.junit.Assert.assertEquals
import org.junit.Test

class SortModeTest {

    private fun createTask(
        id: Long,
        title: String,
        priority: Int = 0,
        dueAt: Long? = null,
    ) = TaskUi(
        task = TaskEntity(
            id = id,
            title = title,
            priority = priority,
            dueAt = dueAt,
        ),
        overdue = false,
        dueToday = false,
    )

    private fun createHabitRow(
        id: Long,
        title: String,
    ) = HabitRowUi(
        habit = HabitEntity(
            id = id,
            title = title,
            icon = "meditation",
        ),
        doneToday = false,
        progress = 0f,
        todayEffort = 0.0,
        hasHistory = false,
    )

    @Test
    fun `task priority sort orders by priority high to low then dueAt`() {
        val tasks = listOf(
            createTask(id = 1, title = "Low", priority = 0, dueAt = 1000L),
            createTask(id = 2, title = "High Late", priority = 2, dueAt = 5000L),
            createTask(id = 3, title = "Medium", priority = 1, dueAt = 2000L),
            createTask(id = 4, title = "High Early", priority = 2, dueAt = 1000L),
        )

        val sorted = tasks.sortedWith(
            compareByDescending<TaskUi> { it.task.priority }
                .thenBy { it.task.dueAt ?: Long.MAX_VALUE },
        )

        assertEquals(listOf(4L, 2L, 3L, 1L), sorted.map { it.task.id })
    }

    @Test
    fun `task name sort orders alphabetically case-insensitive`() {
        val tasks = listOf(
            createTask(id = 1, title = "zebra"),
            createTask(id = 2, title = "Apple"),
            createTask(id = 3, title = "banana"),
        )

        val sorted = tasks.sortedBy { it.task.title.lowercase() }
        assertEquals(listOf("Apple", "banana", "zebra"), sorted.map { it.task.title })
    }

    @Test
    fun `habit name sort orders alphabetically case-insensitive`() {
        val habits = listOf(
            createHabitRow(id = 1, title = "Yoga"),
            createHabitRow(id = 2, title = "meditation"),
            createHabitRow(id = 3, title = "Archery"),
        )

        val sorted = habits.sortedBy { it.habit.title.lowercase() }
        assertEquals(listOf("Archery", "meditation", "Yoga"), sorted.map { it.habit.title })
    }

    @Test
    fun `task due date sort orders by earliest due date first then priority`() {
        val tasks = listOf(
            createTask(id = 1, title = "No due date", priority = 2, dueAt = null),
            createTask(id = 2, title = "Late Due", priority = 2, dueAt = 5000L),
            createTask(id = 3, title = "Early Due Low Prio", priority = 0, dueAt = 1000L),
            createTask(id = 4, title = "Early Due High Prio", priority = 2, dueAt = 1000L),
        )

        val sorted = tasks.sortedWith(
            compareBy<TaskUi> { it.task.dueAt ?: Long.MAX_VALUE }
                .thenByDescending { it.task.priority },
        )

        assertEquals(listOf(4L, 3L, 2L, 1L), sorted.map { it.task.id })
    }

    @Test
    fun `sort mode enum fallback handles invalid or old manual strings safely`() {
        fun parseHabitSort(raw: String): HabitSortMode = try {
            HabitSortMode.valueOf(raw)
        } catch (_: Exception) {
            HabitSortMode.NAME
        }

        fun parseTaskSort(raw: String): TaskSortMode = try {
            TaskSortMode.valueOf(raw)
        } catch (_: Exception) {
            TaskSortMode.PRIORITY
        }

        assertEquals(HabitSortMode.NAME, parseHabitSort("NAME"))
        assertEquals(HabitSortMode.STREAK, parseHabitSort("STREAK"))
        assertEquals(HabitSortMode.NAME, parseHabitSort("MANUAL"))
        assertEquals(HabitSortMode.NAME, parseHabitSort("INVALID_MODE"))
        assertEquals(HabitSortMode.NAME, parseHabitSort(""))

        assertEquals(TaskSortMode.PRIORITY, parseTaskSort("PRIORITY"))
        assertEquals(TaskSortMode.DUE_DATE, parseTaskSort("DUE_DATE"))
        assertEquals(TaskSortMode.NAME, parseTaskSort("NAME"))
        assertEquals(TaskSortMode.PRIORITY, parseTaskSort("MANUAL"))
        assertEquals(TaskSortMode.PRIORITY, parseTaskSort("UNKNOWN"))
        assertEquals(TaskSortMode.PRIORITY, parseTaskSort(""))
    }
}
