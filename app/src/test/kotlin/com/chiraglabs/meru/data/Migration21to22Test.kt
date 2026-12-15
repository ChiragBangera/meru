package com.chiraglabs.meru.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Room v22: an empty saved_links table; everything else untouched. */
@RunWith(RobolectricTestRunner::class)
class Migration21to22Test {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun `saved_links is added and takes a link`() {
        helper.createDatabase("m22", 21).use { d ->
            d.execSQL(
                "INSERT INTO tasks (id, title, notes, allDay, priority, done, sortOrder, createdAt, updatedAt, checklistJson, " +
                    "isPinned, reminderEnabled, stage) VALUES (1, 'T1', '', 0, 1, 0, 0, 0, 0, '[]', 0, 0, 0)",
            )
        }
        helper.runMigrationsAndValidate("m22", 22, true, AppDatabase.MIGRATION_21_22).use { d ->
            d.execSQL("INSERT INTO saved_links (habitId, title, url, savedAt) VALUES (5, 'The 20-page rule', 'https://example.com/a', 10)")
            d.query("SELECT habitId, title, doneAt FROM saved_links").use { c ->
                c.moveToFirst()
                assertEquals(5L, c.getLong(0))
                assertEquals("The 20-page rule", c.getString(1))
                assertEquals(true, c.isNull(2))
            }
            d.query("SELECT COUNT(*) FROM tasks").use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
            }
        }
    }
}
