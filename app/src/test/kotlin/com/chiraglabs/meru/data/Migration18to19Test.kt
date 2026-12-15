package com.chiraglabs.meru.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Room v19: a paused habit keeps its pause and gains no return day. */
@RunWith(RobolectricTestRunner::class)
class Migration18to19Test {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun `a paused habit stays paused until resumed`() {
        helper.createDatabase("m19", 18).use { d ->
            d.execSQL(insert(1, "Meditate", "1000"))
            d.execSQL(insert(2, "Read", "NULL"))
        }
        helper.runMigrationsAndValidate("m19", 19, true, AppDatabase.MIGRATION_18_19).use { d ->
            d.query("SELECT pausedAt, resumeAt FROM habits ORDER BY id").use { c ->
                c.moveToFirst()
                assertEquals(1000L, c.getLong(0))
                assertTrue(c.isNull(1))
                c.moveToNext()
                assertTrue(c.isNull(0))
                assertTrue(c.isNull(1))
            }
        }
    }

    private fun insert(id: Int, title: String, pausedAt: String) =
        "INSERT INTO habits (id, title, icon, frequencyMode, weekdays, timesPerWeek, timesPerMonth, intervalDays, " +
            "trackingMode, target, unit, createdAt, deleted, colorKey, stepsJson, sortOrder, category, countBehavior, " +
            "planKind, windowMinutes, minimumAmount, why, pausedAt) VALUES ($id, '$title', 'meditation', 0, '1,2,3,4,5', 3, 10, 2, " +
            "0, 1.0, '', 0, 0, 'auto', '[]', 0, '', 0, 3, 40, 0.0, '', $pausedAt)"
}
