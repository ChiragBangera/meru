package com.chiraglabs.meru.notifications

import com.chiraglabs.meru.data.TaskEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class RemindBeforeTest {
    private val due = 1_800_000_000_000L

    @Test fun fireTimeMovesEarlyByTheMinutesBefore() {
        assertEquals(due, ReminderPolicy.taskFireAt(TaskEntity(title = "a", dueAt = due, reminderEnabled = true)))
        assertEquals(due, ReminderPolicy.taskFireAt(TaskEntity(title = "a", dueAt = due, reminderEnabled = true, remindBefore = 0)))
        assertEquals(due - 10 * 60_000L, ReminderPolicy.taskFireAt(TaskEntity(title = "a", dueAt = due, reminderEnabled = true, remindBefore = 10)))
        assertEquals(null, ReminderPolicy.taskFireAt(TaskEntity(title = "a", dueAt = due, reminderEnabled = false, remindBefore = 10)))
    }
}
