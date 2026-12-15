package com.chiraglabs.meru.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Room v18 on a real SQLite: every step from v12 is validated against the
 * exported schema, and data written at v12 arrives at v18 intact with the
 * plan, stage and moment backfills from Build plan §5.
 */
@RunWith(RobolectricTestRunner::class)
class Migration17to18Test {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    private val db = "migration-test"

    // 2026-03-04 07:15 local; local midnight comes from Schedule like the app.
    private val createdAt = java.time.LocalDateTime.of(2026, 3, 4, 7, 15)
        .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val day = Schedule.startOfDayMillis(createdAt)

    @Test
    fun `every step from v12 to v19 matches its exported schema`() {
        helper.createDatabase(db, 12).close()
        AppDatabase.ALL_MIGRATIONS.filter { it.startVersion >= 12 }.forEach { m ->
            helper.runMigrationsAndValidate(db, m.endVersion, true, m).close()
        }
    }

    @Test
    fun `migration list chains 1 to 24 without gaps`() {
        val steps = AppDatabase.ALL_MIGRATIONS.map { it.startVersion to it.endVersion }
        assertEquals((1..23).map { it to it + 1 }, steps)
    }

    @Test
    fun `v12 data survives the chain to v18 with plans, stages and moments`() {
        helper.createDatabase(db, 12).use { seedV12(it) }

        val migrated = helper.runMigrationsAndValidate(db, 18, true, *AppDatabase.ALL_MIGRATIONS)

        migrated.use { d ->
            assertEquals(3, d.count("habits"))
            assertEquals(2, d.count("effort_sessions"))
            assertEquals(2, d.count("tasks"))
            // v16 dedupe keeps the larger of the two same-day completions.
            assertEquals(1, d.count("habit_completions"))
            assertEquals(5.0, d.double("SELECT value FROM habit_completions"), 0.0)

            // Reminder → CLOCK at that minute; none → ANYTIME. Archived too.
            assertEquals(PlanKind.CLOCK.ordinal, d.int("SELECT planKind FROM habits WHERE id = 1"))
            assertEquals(405, d.int("SELECT planMinute FROM habits WHERE id = 1"))
            assertEquals(PlanKind.ANYTIME.ordinal, d.int("SELECT planKind FROM habits WHERE id = 2"))
            assertNull(d.longOrNull("SELECT planMinute FROM habits WHERE id = 2"))
            assertEquals(PlanKind.ANYTIME.ordinal, d.int("SELECT planKind FROM habits WHERE id = 3"))
            assertEquals(40, d.int("SELECT windowMinutes FROM habits WHERE id = 1"))
            // v17's streak rule (half the target) becomes the bad-day minimum.
            assertEquals(10.0, d.double("SELECT minimumAmount FROM habits WHERE id = 1"), 0.0)
            assertEquals(5.0, d.double("SELECT minimumAmount FROM habits WHERE id = 2"), 0.0)
            assertEquals(0.0, d.double("SELECT minimumAmount FROM habits WHERE id = 3"), 0.0)
            assertEquals("", d.string("SELECT why FROM habits WHERE id = 1"))

            // One plan version per habit, from the local day it was created.
            assertEquals(3, d.count("habit_plan_versions"))
            assertEquals(day, d.long("SELECT fromDay FROM habit_plan_versions WHERE habitId = 1"))
            assertEquals(PlanKind.CLOCK.ordinal, d.int("SELECT planKind FROM habit_plan_versions WHERE habitId = 1"))
            assertEquals(405, d.int("SELECT planMinute FROM habit_plan_versions WHERE habitId = 1"))
            assertEquals(40, d.int("SELECT windowMinutes FROM habit_plan_versions WHERE habitId = 2"))

            // Tasks: done → Done, open → Next, nothing timed or repeating.
            assertEquals(TaskStage.DONE.ordinal, d.int("SELECT stage FROM tasks WHERE id = 1"))
            assertEquals(TaskStage.NEXT.ordinal, d.int("SELECT stage FROM tasks WHERE id = 2"))
            assertEquals(0, d.int("SELECT COUNT(*) FROM tasks WHERE durationMinutes IS NOT NULL OR recurrence IS NOT NULL OR recurAfterDays IS NOT NULL"))

            assertEquals(0, d.int("SELECT COUNT(*) FROM habit_completions WHERE loggedLater != 0"))
            assertEquals(0, d.int("SELECT COUNT(*) FROM effort_sessions WHERE loggedLater != 0"))

            assertEquals(DEFAULT_MOMENTS.size, d.count("moments"))
            assertEquals(
                DEFAULT_MOMENTS.map { it.name to it.minuteOfDay },
                d.rows("SELECT name, minuteOfDay FROM moments ORDER BY sortOrder") { it.getString(0) to it.getInt(1) },
            )
            assertEquals(0, d.count("plan_overrides"))
            assertEquals(0, d.count("rest_days"))
            assertEquals(0, d.count("weekly_focus"))
        }
    }

    @Test
    fun `deleting a habit takes its plan rows with it`() {
        helper.createDatabase(db, 12).use { seedV12(it) }
        helper.runMigrationsAndValidate(db, 18, true, *AppDatabase.ALL_MIGRATIONS).use { d ->
            d.execSQL("PRAGMA foreign_keys = ON")
            d.execSQL("INSERT INTO plan_overrides (habitId, day, minute, durationMinutes) VALUES (2, $day, 600, 20)")
            d.execSQL("INSERT INTO rest_days (day, habitId) VALUES ($day, 2)")
            d.execSQL("INSERT INTO rest_days (day, habitId) VALUES ($day, NULL)")
            d.execSQL("DELETE FROM habits WHERE id = 2")
            assertEquals(0, d.int("SELECT COUNT(*) FROM habit_plan_versions WHERE habitId = 2"))
            assertEquals(0, d.count("plan_overrides"))
            assertEquals(1, d.count("rest_days"))
        }
    }

    @Test
    fun `a fresh install starts with the default moments`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(AppDatabase.FILE_NAME)
        val fresh = AppDatabase.get(context)
        try {
            assertEquals(
                DEFAULT_MOMENTS.map { it.name },
                kotlinx.coroutines.runBlocking { fresh.planDao().getMoments() }.map { it.name },
            )
        } finally {
            fresh.close()
        }
    }

    private fun seedV12(d: SupportSQLiteDatabase) {
        val habitCols = "id, title, icon, frequencyMode, weekdays, timesPerWeek, timesPerMonth, intervalDays, " +
            "trackingMode, target, unit, reminderMinutes, createdAt, deleted, colorKey, stepsJson, sortOrder, category, countBehavior"
        d.execSQL("INSERT INTO habits ($habitCols) VALUES (1, 'Meditate', 'meditation', 0, '1,2,3,4,5', 3, 10, 2, 2, 20, '', 405, $createdAt, 0, 'auto', '[]', 0, '', 0)")
        d.execSQL("INSERT INTO habits ($habitCols) VALUES (2, 'Read', 'book', 0, '1,2,3,4,5', 3, 10, 2, 1, 10, 'pages', NULL, $createdAt, 0, 'auto', '[]', 1, '', 0)")
        d.execSQL("INSERT INTO habits ($habitCols) VALUES (3, 'Old', 'meditation', 0, '1,2,3,4,5', 3, 10, 2, 0, 1, '', NULL, $createdAt, 1, 'auto', '[]', 2, '', 0)")
        d.execSQL("INSERT INTO habit_completions (habitId, day, value, createdAt) VALUES (2, $day, 3, $createdAt)")
        d.execSQL("INSERT INTO habit_completions (habitId, day, value, createdAt) VALUES (2, $day, 5, $createdAt)")
        d.execSQL(
            "INSERT INTO effort_sessions (habitId, habitTitle, habitIcon, day, startedAt, endedAt, minutes, source, note) " +
                "VALUES (1, 'Meditate', 'meditation', $day, $createdAt, $createdAt, 20, 0, 'calm')",
        )
        d.execSQL(
            "INSERT INTO effort_sessions (habitId, habitTitle, habitIcon, day, startedAt, endedAt, minutes, source, note) " +
                "VALUES (NULL, 'Gone', 'meditation', $day, $createdAt, $createdAt, 0, 2, '')",
        )
        d.execSQL(
            "INSERT INTO tasks (id, title, notes, allDay, priority, done, sortOrder, createdAt, updatedAt, completedAt, checklistJson) " +
                "VALUES (1, 'Call mum', '', 0, 1, 1, 0, $createdAt, $createdAt, $createdAt, '[]')",
        )
        d.execSQL(
            "INSERT INTO tasks (id, title, notes, allDay, priority, done, sortOrder, createdAt, updatedAt, completedAt, checklistJson) " +
                "VALUES (2, 'Pay rent', '', 0, 2, 0, 1, $createdAt, $createdAt, NULL, '[]')",
        )
    }
}

private fun SupportSQLiteDatabase.count(table: String): Int = int("SELECT COUNT(*) FROM $table")

private fun SupportSQLiteDatabase.int(sql: String): Int = query(sql).use { it.moveToFirst(); it.getInt(0) }

private fun SupportSQLiteDatabase.long(sql: String): Long = query(sql).use { it.moveToFirst(); it.getLong(0) }

private fun SupportSQLiteDatabase.longOrNull(sql: String): Long? =
    query(sql).use { it.moveToFirst(); if (it.isNull(0)) null else it.getLong(0) }

private fun SupportSQLiteDatabase.double(sql: String): Double = query(sql).use { it.moveToFirst(); it.getDouble(0) }

private fun SupportSQLiteDatabase.string(sql: String): String = query(sql).use { it.moveToFirst(); it.getString(0) }

private fun <T> SupportSQLiteDatabase.rows(sql: String, map: (android.database.Cursor) -> T): List<T> =
    query(sql).use { c -> buildList { while (c.moveToNext()) add(map(c)) } }
