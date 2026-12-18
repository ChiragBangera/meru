package com.chiraglabs.meru.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class Migration25to26Test {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test fun oldMealsStayVisibleAndUnlinked() {
        helper.createDatabase("m26", 25).use {
            it.execSQL("INSERT INTO day_log VALUES (1, 2, 12345, 'lunch', 'dal', 1, 23456)")
        }
        helper.runMigrationsAndValidate("m26", 26, true, AppDatabase.MIGRATION_25_26).use {
            it.query("SELECT what, sessionId FROM day_log").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("dal", c.getString(0))
                assertTrue(c.isNull(1))
            }
        }
    }
}
