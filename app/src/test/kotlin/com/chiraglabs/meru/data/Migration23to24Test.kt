package com.chiraglabs.meru.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Room v24: a task can be a list that never ends. Every task so far is Gone. */
@RunWith(RobolectricTestRunner::class)
class Migration23to24Test {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun `every task so far ends`() {
        helper.createDatabase("m24", 23).use { d ->
            d.execSQL(
                "INSERT INTO tasks (id, title, notes, allDay, priority, done, sortOrder, createdAt, updatedAt, checklistJson, " +
                    "isPinned, reminderEnabled, stage, nudge) VALUES (1, 'Shopping', '', 0, 1, 0, 0, 0, 0, '[]', 0, 0, 0, 1)",
            )
        }
        helper.runMigrationsAndValidate("m24", 24, true, AppDatabase.MIGRATION_23_24).use { d ->
            d.query("SELECT title, neverEnds FROM tasks").use { c ->
                c.moveToFirst()
                assertEquals("Shopping", c.getString(0))
                assertEquals(0, c.getInt(1))
            }
        }
    }
}
