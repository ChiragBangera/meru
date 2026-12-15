package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.TrackingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitPartitionKeyTest {

    private fun createHabitRow(id: Long, title: String, doneToday: Boolean): HabitRowUi {
        val habit = HabitEntity(
            id = id,
            title = title,
            trackingMode = TrackingMode.DONE.ordinal,
            target = 1.0,
        )
        return HabitRowUi(
            habit = habit,
            doneToday = doneToday,
            progress = if (doneToday) 1f else 0f,
            todayEffort = if (doneToday) 1.0 else 0.0,
            hasHistory = doneToday,
            steps = emptyList(),
        )
    }

    @Test
    fun `pending and completed partition produces mutually exclusive ID sets on state change`() {
        val rows = listOf(
            createHabitRow(1L, "Focus Meditation", doneToday = false),
            createHabitRow(2L, "Hydration Goal", doneToday = false),
            createHabitRow(3L, "Morning Journal", doneToday = false),
        )

        // Initially all pending
        val (pending1, completed1) = rows.partition { !it.doneToday }
        val pendingIds1 = pending1.map { it.habit.id }.toSet()
        val completedIds1 = completed1.map { it.habit.id }.toSet()

        assertTrue(pendingIds1.intersect(completedIds1).isEmpty())
        assertEquals(setOf(1L, 2L, 3L), pendingIds1)
        assertTrue(completedIds1.isEmpty())

        // User checks in Morning Journal (id 3)
        val updatedRows = rows.map {
            if (it.habit.id == 3L) it.copy(doneToday = true, todayEffort = 1.0, progress = 1f, hasHistory = true) else it
        }
        val (pending2, completed2) = updatedRows.partition { !it.doneToday }
        val pendingIds2 = pending2.map { it.habit.id }.toSet()
        val completedIds2 = completed2.map { it.habit.id }.toSet()

        // Critical verification: NO overlapping keys between pending and completed sections
        assertTrue("Pending and completed must never share habit keys", pendingIds2.intersect(completedIds2).isEmpty())
        assertEquals(setOf(1L, 2L), pendingIds2)
        assertEquals(setOf(3L), completedIds2)
        assertEquals(3, (pendingIds2 + completedIds2).size)
    }

    @Test
    fun `reordering pending rows while maintaining completed rows preserves all unique IDs`() {
        val rows = listOf(
            createHabitRow(1L, "Focus Meditation", doneToday = false),
            createHabitRow(2L, "Hydration Goal", doneToday = false),
            createHabitRow(3L, "Morning Journal", doneToday = true),
        )
        val (statePending, stateCompleted) = rows.partition { !it.doneToday }

        // Swap pending 1 and 2 locally
        val reorderedPending = listOf(statePending[1], statePending[0])
        val fullReorderedIds = reorderedPending.map { it.habit.id } + stateCompleted.map { it.habit.id }

        assertEquals(listOf(2L, 1L, 3L), fullReorderedIds)
        assertEquals(3, fullReorderedIds.distinct().size)
    }

    @Test
    fun `toggling completion back to pending seamlessly transitions without duplicate keys`() {
        val completedRow = createHabitRow(3L, "Morning Journal", doneToday = true)
        val rows = listOf(completedRow)

        val (pending, completed) = rows.partition { !it.doneToday }
        assertTrue(pending.isEmpty())
        assertEquals(1, completed.size)

        // Toggle back to pending
        val untoggled = rows.map { it.copy(doneToday = false, todayEffort = 0.0, progress = 0f) }
        val (newPending, newCompleted) = untoggled.partition { !it.doneToday }

        assertTrue(newCompleted.isEmpty())
        assertEquals(1, newPending.size)
        assertEquals(3L, newPending.first().habit.id)
    }
}
