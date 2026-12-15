package com.chiraglabs.meru.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Room v21: the four stages are seeded under the old ordinals, so every task keeps its column. */
@RunWith(RobolectricTestRunner::class)
class Migration20to21Test {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun `stages are seeded and task stages still point at them`() {
        helper.createDatabase("m21", 20).use { d ->
            listOf(1 to 0, 2 to 1, 3 to 2).forEach { (id, stage) ->
                d.execSQL(
                    "INSERT INTO tasks (id, title, notes, allDay, priority, done, sortOrder, createdAt, updatedAt, checklistJson, " +
                        "isPinned, reminderEnabled, stage) VALUES ($id, 'T$id', '', 0, 1, 0, 0, 0, 0, '[]', 0, 0, $stage)",
                )
            }
            d.execSQL(
                "INSERT INTO tasks (id, title, notes, allDay, priority, done, sortOrder, createdAt, updatedAt, checklistJson, " +
                    "isPinned, reminderEnabled, stage, completedAt) VALUES (4, 'T4', '', 0, 1, 1, 0, 0, 0, '[]', 0, 0, 3, 5)",
            )
        }
        helper.runMigrationsAndValidate("m21", 21, true, AppDatabase.MIGRATION_20_21).use { d ->
            d.query("SELECT id, name, colorKey, sortOrder FROM stages ORDER BY sortOrder").use { c ->
                val got = buildList { while (c.moveToNext()) add(listOf(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3))) }
                assertEquals(DEFAULT_STAGES.map { listOf(it.id, it.name, it.colorKey, it.sortOrder) }, got)
            }
            d.query("SELECT t.id, s.name FROM tasks t JOIN stages s ON s.id = t.stage ORDER BY t.id").use { c ->
                val got = buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) }
                assertEquals(listOf(1L to "Next", 2L to "Doing", 3L to "Waiting", 4L to "Done"), got)
            }
        }
    }
}
