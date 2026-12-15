package com.chiraglabs.meru.widget

import com.chiraglabs.meru.data.ChecklistItem
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.encodeChecklist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskCardTest {

    private fun shopping(vararg items: Pair<String, Boolean>, neverEnds: Boolean = true, done: Boolean = false) = TaskCard.of(
        TaskEntity(id = 7, title = "Shopping", neverEnds = neverEnds, done = done, checklistJson = encodeChecklist(items.map { ChecklistItem(it.first, it.second) })),
        due = "",
        dark = false,
    )

    @Test
    fun `what's left comes first, the ticked under it, each in the list's order`() {
        val c = shopping("Bread" to true, "Milk" to false, "Coffee beans" to true, "Eggs" to false)
        assertEquals(listOf("Milk", "Eggs", "Bread", "Coffee beans"), c.items.map { it.title })
        // Each keeps its place in the task's own list, for the tap.
        assertEquals(listOf(1, 3, 0, 2), c.items.map { it.index })
        assertEquals("2 LEFT", c.stamp)
        assertEquals(2, c.ticked)
    }

    @Test
    fun `a tick strikes the item where it is, and it sinks once sorted`() {
        val c = shopping("Milk" to false, "Eggs" to false, "Bread" to false)
        val ticked = c.toggled(0)
        assertEquals(listOf("Milk" to true, "Eggs" to false, "Bread" to false), ticked.items.map { it.title to it.done })
        assertEquals(listOf("Eggs", "Bread", "Milk"), ticked.sorted().items.map { it.title })
        assertEquals("2 LEFT", ticked.stamp)
    }

    @Test
    fun `clear takes the ticked ones away`() {
        val c = shopping("Milk" to false, "Bread" to true).cleared()
        assertEquals(listOf("Milk"), c.items.map { it.title })
        assertEquals(0, c.ticked)
    }

    @Test
    fun `a list that never ends has nothing left, then stays`() {
        val c = shopping("Milk" to true, "Bread" to true)
        assertTrue(c.nothingLeft)
        assertEquals("ALL DONE", c.stamp)
        assertFalse(shopping("Milk" to true, neverEnds = false).nothingLeft)
    }

    @Test
    fun `a task that's gone once done says so`() {
        assertEquals("DONE", shopping("Milk" to true, neverEnds = false, done = true).stamp)
        assertEquals("", TaskCard.of(TaskEntity(id = 1, title = "Call the bank"), due = "Today, 9:00 am", dark = false).stamp)
    }
}
