package com.chiraglabs.meru.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Room v20: one-day moves stay moves; a day can then also hold an extra session. */
@RunWith(RobolectricTestRunner::class)
class Migration19to20Test {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun `existing overrides become plain moves and an extra fits beside them`() {
        helper.createDatabase("m20", 19).use { d ->
            d.execSQL(
                "INSERT INTO habits (id, title, icon, frequencyMode, weekdays, timesPerWeek, timesPerMonth, intervalDays, " +
                    "trackingMode, target, unit, createdAt, deleted, colorKey, stepsJson, sortOrder, category, countBehavior, " +
                    "planKind, windowMinutes, minimumAmount, why) VALUES (1, 'Deep work', 'work', 0, '1,2,3,4,5', 3, 10, 2, " +
                    "2, 50.0, '', 0, 0, 'auto', '[]', 0, '', 0, 1, 40, 0.0, '')",
            )
            d.execSQL("INSERT INTO plan_overrides (id, habitId, day, minute, durationMinutes) VALUES (1, 1, 86400000, 630, 50)")
        }
        helper.runMigrationsAndValidate("m20", 20, true, AppDatabase.MIGRATION_19_20).use { d ->
            d.query("SELECT minute, extra FROM plan_overrides").use { c ->
                c.moveToFirst()
                assertEquals(630, c.getInt(0))
                assertEquals(0, c.getInt(1))
            }
            d.execSQL("INSERT INTO plan_overrides (habitId, day, minute, durationMinutes, extra) VALUES (1, 86400000, 900, 50, 1)")
            d.query("SELECT COUNT(*) FROM plan_overrides").use { c ->
                c.moveToFirst()
                assertEquals(2, c.getInt(0))
            }
        }
    }
}
