package com.chiraglabs.meru.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Room v25: a task can remind some minutes early. Every task so far keeps reminding at its time. */
@RunWith(RobolectricTestRunner::class)
class Migration24to25Test {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun `every task so far reminds at its time`() {
        helper.createDatabase("m25", 24).use { d ->
            d.execSQL(
                "INSERT INTO tasks (id, title, notes, dueAt, allDay, priority, done, sortOrder, createdAt, updatedAt, checklistJson, " +
                    "isPinned, reminderEnabled, stage, nudge, neverEnds) VALUES (1, 'Dentist', '', 1000, 0, 1, 0, 0, 0, 0, '[]', 0, 1, 0, 1, 0)",
            )
        }
        helper.runMigrationsAndValidate("m25", 25, true, AppDatabase.MIGRATION_24_25).use { d ->
            d.query("SELECT title, remindBefore FROM tasks").use { c ->
                c.moveToFirst()
                assertEquals("Dentist", c.getString(0))
                assertTrue(c.isNull(1))
            }
            // The day log and notes arrive empty.
            d.query("SELECT COUNT(*) FROM day_log").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
            d.query("SELECT COUNT(*) FROM notes").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        }
    }
}
