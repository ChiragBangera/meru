package com.chiraglabs.meru.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A task can have a planned time beside its due date, and a one-day time can ring. */
@RunWith(RobolectricTestRunner::class)
class Migration26to27Test {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test fun whatWasThereStaysAndNothingIsPlanned() {
        helper.createDatabase("m27", 26).use {
            it.execSQL(
                "INSERT INTO tasks (id, title, notes, dueAt, allDay, priority, done, sortOrder, createdAt, updatedAt, checklistJson, isPinned, reminderEnabled, stage, nudge, neverEnds, durationMinutes) " +
                    "VALUES (4, 'Pack', '', 12345, 1, 1, 0, 0, 1, 2, '[]', 0, 1, 1, 1, 0, 30)",
            )
            it.execSQL("INSERT INTO plan_overrides (id, habitId, day, minute, durationMinutes, extra) VALUES (5, 7, 1000, 1290, 30, 0)")
        }
        helper.runMigrationsAndValidate("m27", 27, true, AppDatabase.MIGRATION_26_27).use {
            it.query("SELECT title, dueAt, durationMinutes, reminderEnabled, plannedDay, plannedMinute, plannedMinutes, plannedRemind FROM tasks").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Pack", c.getString(0))
                assertEquals(12345L, c.getLong(1))
                assertEquals(30, c.getInt(2))
                assertEquals(1, c.getInt(3))
                assertTrue(c.isNull(4) && c.isNull(5) && c.isNull(6))
                assertEquals(0, c.getInt(7))
            }
            it.query("SELECT minute, durationMinutes, remind FROM plan_overrides").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1290, c.getInt(0))
                assertEquals(30, c.getInt(1))
                assertEquals(0, c.getInt(2))
            }
        }
    }
}
