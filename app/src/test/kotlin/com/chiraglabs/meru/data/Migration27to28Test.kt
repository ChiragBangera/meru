package com.chiraglabs.meru.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Your day's moments are gone; every habit planned around one keeps the time it had. */
@RunWith(RobolectricTestRunner::class)
class Migration27to28Test {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    /** A habit as version 27 stored it, with every column that has no default filled in. */
    private fun SupportSQLiteDatabase.habit(id: Long, kind: Int, moment: Long?, minute: Int?, reminder: Int? = null) {
        val given = mapOf<String, Any?>("id" to id, "title" to "H$id", "planKind" to kind, "momentId" to moment, "planMinute" to minute, "reminderMinutes" to reminder)
        val names = ArrayList<String>()
        val values = ArrayList<Any?>()
        query("PRAGMA table_info(habits)").use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1)
                val must = c.getInt(3) == 1 && c.isNull(4)
                if (name !in given && !must) continue
                names += name
                values += if (name in given) given[name] else if (c.getString(2) == "TEXT") "" else 0
            }
        }
        execSQL("INSERT INTO habits (${names.joinToString()}) VALUES (${names.joinToString { "?" }})", values.toTypedArray())
    }

    private fun SupportSQLiteDatabase.version(habit: Long, day: Long, kind: Int, moment: Long?, minute: Int?) = execSQL(
        "INSERT INTO habit_plan_versions (habitId, fromDay, planKind, momentId, planMinute, windowMinutes) VALUES (?, ?, ?, ?, ?, 40)", arrayOf<Any?>(habit, day, kind, moment, minute),
    )

    private fun SupportSQLiteDatabase.plans(table: String, key: String) = query("SELECT planKind, planMinute, momentId FROM $table ORDER BY $key").use { c ->
        buildList { while (c.moveToNext()) add(Triple(c.getInt(0), if (c.isNull(1)) null else c.getInt(1), if (c.isNull(2)) null else c.getLong(2))) }
    }

    @Test fun habitsAroundAMomentKeepTheirTime() {
        helper.createDatabase("m28", 27).use {
            it.execSQL("INSERT INTO moments (id, name, minuteOfDay, sortOrder) VALUES (1, 'Coffee', 395, 0), (2, 'Bedtime', 1350, 1), (3, 'Early', 10, 2)")
            it.habit(1, kind = 0, moment = 1, minute = null, reminder = 405)
            it.habit(2, kind = 0, moment = 2, minute = -30)
            it.habit(3, kind = 0, moment = 3, minute = -30)
            it.habit(4, kind = 0, moment = 99, minute = null)
            it.habit(5, kind = 1, moment = null, minute = 600)
            it.habit(6, kind = 2, moment = null, minute = null)
            it.habit(7, kind = 3, moment = null, minute = null)
            it.version(1, 1000, 1, null, 500)
            it.version(1, 2000, 0, 1, null)
            it.version(2, 1000, 0, 2, -30)
        }
        helper.runMigrationsAndValidate("m28", 28, true, AppDatabase.MIGRATION_27_28).use {
            assertEquals(
                listOf(Triple(1, 395, null), Triple(1, 1320, null), Triple(1, 0, null), Triple(3, null, null), Triple(1, 600, null), Triple(2, null, null), Triple(3, null, null)),
                it.plans("habits", "id"),
            )
            assertEquals(listOf(Triple(1, 500, null), Triple(1, 395, null), Triple(1, 1320, null)), it.plans("habit_plan_versions", "habitId, fromDay"))
            it.query("SELECT title, reminderMinutes FROM habits WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("H1", c.getString(0))
                assertEquals("at its time, as Edit habit says", 395, c.getInt(1))
            }
            it.query("SELECT name FROM sqlite_master WHERE name = 'moments'").use { c -> assertFalse(c.moveToFirst()) }
        }
    }
}
