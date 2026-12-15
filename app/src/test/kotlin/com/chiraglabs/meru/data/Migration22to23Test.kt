package com.chiraglabs.meru.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Room v23: how Meru nudges each habit and task. Normal by default; a habit
 * with no reminder that isn't paced, and a task with its reminder off, start
 * Quiet (Meru 0.2 decisions 6 and 8).
 */
@RunWith(RobolectricTestRunner::class)
class Migration22to23Test {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    private val habitCols = "id, title, icon, frequencyMode, weekdays, timesPerWeek, timesPerMonth, intervalDays, " +
        "trackingMode, target, unit, reminderMinutes, distributedReminderJson, createdAt, deleted, colorKey, stepsJson, " +
        "sortOrder, category, countBehavior, planKind, windowMinutes, minimumAmount, why"

    private fun habit(id: Int, title: String, reminder: String, paced: String, steps: String = "[]") =
        "INSERT INTO habits ($habitCols) VALUES ($id, '$title', 'work', 0, '1,2,3,4,5', 3, 10, 2, 1, 8.0, '', $reminder, $paced, " +
            "0, 0, 'auto', '$steps', 0, '', 0, 1, 40, 0.0, '')"

    private fun task(id: Int, title: String, reminder: Int) =
        "INSERT INTO tasks (id, title, notes, allDay, priority, done, sortOrder, createdAt, updatedAt, checklistJson, " +
            "isPinned, reminderEnabled, stage) VALUES ($id, '$title', '', 0, 1, 0, 0, 0, 0, '[]', 0, $reminder, 0)"

    @Test
    fun `nudge starts Normal, or Quiet where the reminder was off`() {
        helper.createDatabase("m23", 22).use { d ->
            d.execSQL(habit(1, "Meditate", "400", "NULL"))
            d.execSQL(habit(2, "Floss", "NULL", "NULL"))
            d.execSQL(habit(3, "Water", "NULL", "'{\"enabled\":true,\"startMinutes\":480,\"endMinutes\":1200}'"))
            d.execSQL(habit(4, "Stretch", "NULL", "'{\"enabled\":false,\"startMinutes\":480,\"endMinutes\":1200}'"))
            // Written with spaces, as some older builds and the seed script do.
            d.execSQL(habit(5, "Walk", "NULL", "'{\"enabled\": false, \"startMinutes\": 480}'"))
            // No reminder of its own, but a step with its alert: it reminded, so Normal.
            d.execSQL(habit(6, "Journal", "NULL", "NULL", "[{\"title\": \"Three lines\", \"done\": false, \"reminderMinutes\": 430}]"))
            d.execSQL(task(1, "Pay rent", 1))
            d.execSQL(task(2, "Someday", 0))
        }
        helper.runMigrationsAndValidate("m23", 23, true, AppDatabase.MIGRATION_22_23).use { d ->
            d.query("SELECT title, nudge FROM habits ORDER BY id").use { c ->
                val got = buildList { while (c.moveToNext()) add(c.getString(0) to c.getInt(1)) }
                assertEquals(
                    listOf("Meditate" to NUDGE_NORMAL, "Floss" to NUDGE_QUIET, "Water" to NUDGE_NORMAL, "Stretch" to NUDGE_QUIET, "Walk" to NUDGE_QUIET, "Journal" to NUDGE_NORMAL),
                    got,
                )
            }
            d.query("SELECT title, nudge FROM tasks ORDER BY id").use { c ->
                val got = buildList { while (c.moveToNext()) add(c.getString(0) to c.getInt(1)) }
                assertEquals(listOf("Pay rent" to NUDGE_NORMAL, "Someday" to NUDGE_QUIET), got)
            }
        }
    }
}
