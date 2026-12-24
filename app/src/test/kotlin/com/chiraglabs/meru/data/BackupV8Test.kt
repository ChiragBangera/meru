package com.chiraglabs.meru.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Backup format 8 carries the Room v18 tables, and a file from before it
 * restores to what the v18 migration gives an old install.
 */
@RunWith(RobolectricTestRunner::class)
class BackupV8Test {

    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    private val created = java.time.LocalDateTime.of(2026, 3, 4, 7, 15)
        .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = Repository(db)
    }

    @After
    fun tearDown() = db.close()

    /** A format-7 file as 0.0.11 writes it: no plans or stages. */
    private val format7 = """
        {
          "version": 7,
          "exportedAt": "2026-10-01T08:00:00+05:30",
          "habits": [
            {"id": 1, "title": "Meditate", "icon": "meditation", "trackingMode": 2, "target": 20,
             "frequencyMode": 0, "reminderMinutes": 405, "createdAt": "2026-03-04T07:15:00+05:30", "deleted": false},
            {"id": 2, "title": "Read", "icon": "book", "trackingMode": 1, "target": 10,
             "frequencyMode": 0, "reminderMinutes": null, "createdAt": "2026-03-04T07:15:00+05:30", "deleted": false}
          ],
          "habit_completions": [
            {"id": 1, "habitId": 2, "day": "2026-03-04T00:00:00+05:30", "value": 5, "createdAt": "2026-03-04T21:00:00+05:30"}
          ],
          "effort_sessions": [],
          "tasks": [
            {"id": 1, "title": "Call mum", "done": true, "completedAt": "2026-03-05T10:00:00+05:30",
             "createdAt": "2026-03-04T07:15:00+05:30"},
            {"id": 2, "title": "Pay rent", "done": false, "createdAt": "2026-03-04T07:15:00+05:30"}
          ]
        }
    """.trimIndent()

    @Test
    fun `a format 7 file parses with the v18 defaults`() {
        val p = DataExporter.parseJson(format7)
        assertEquals(PlanKind.CLOCK.ordinal, p.habits[0].planKind)
        assertEquals(405, p.habits[0].planMinute)
        assertEquals(PlanKind.ANYTIME.ordinal, p.habits[1].planKind)
        // Same bad-day minimum as the in-place upgrade (streaks kept at half).
        assertEquals(10.0, p.habits[0].minimumAmount, 0.0)
        assertEquals(5.0, p.habits[1].minimumAmount, 0.0)
        assertEquals(TaskStage.DONE.ordinal, p.tasks[0].stage)
        assertEquals(TaskStage.NEXT.ordinal, p.tasks[1].stage)
        assertNull(p.planVersions)
        assertNull(p.weeklyFocus)
    }

    @Test
    fun `restoring a format 7 file fills plans and keeps this week's focus`() = runBlocking {
        repo.setWeeklyFocus("Sit before screens")

        val payload = DataExporter.parseJson(format7)
        repo.restoreFromPayload(payload)

        val plan = db.planDao()
        val versions = plan.getPlanVersions()
        assertEquals(listOf(1L, 2L), versions.map { it.habitId })
        assertEquals(Schedule.startOfDayMillis(payload.habits[0].createdAt), versions[0].fromDay)
        assertEquals(PlanKind.CLOCK.ordinal, versions[0].planKind)
        assertEquals("Sit before screens", repo.weeklyFocus().first())
    }

    @Test
    fun `format 8 round-trips every new table and column`() = runBlocking {
        val habitId = repo.saveHabit(HabitEntity(title = "Meditate", reminderMinutes = 405, why = "Calm mornings", minimumAmount = 5.0))
        repo.saveTask(TaskEntity(title = "Draft", stage = TaskStage.WAITING.ordinal, durationMinutes = 30, recurrence = "FREQ=WEEKLY;BYDAY=MO"))
        val today = Schedule.startOfDayMillis(System.currentTimeMillis())
        db.planDao().insertPlanOverrides(listOf(PlanOverrideEntity(habitId = habitId, day = today, minute = 600, durationMinutes = 20)))
        db.planDao().insertRestDays(listOf(RestDayEntity(day = today), RestDayEntity(day = today, habitId = habitId)))
        repo.setWeeklyFocus("One thing at a time")

        val before = repo.exportData()
        val json = DataExporter.toJson(before)
        assertTrue(DataExporter.isMeruBackup(json))
        repo.restoreFromPayload(DataExporter.parseJson(json))
        val after = repo.exportData()

        assertEquals(before.habits, after.habits)
        assertEquals(before.tasks, after.tasks)
        assertEquals(before.planVersions, after.planVersions)
        assertEquals(before.planOverrides, after.planOverrides)
        assertEquals(before.restDays, after.restDays)
        assertEquals(before.weeklyFocus, after.weeklyFocus)
        assertEquals("Calm mornings", after.habits.single().why)
        assertEquals(TaskStage.WAITING.ordinal, after.tasks.single().stage)
    }

    @Test
    fun `a backup from when habits could follow a moment keeps every time`() = runBlocking {
        val before = repo.saveHabit(HabitEntity(title = "Wind down", planKind = PlanKind.CLOCK.ordinal, planMinute = 1, reminderMinutes = 1330))
        val lost = repo.saveHabit(HabitEntity(title = "Lost", planKind = PlanKind.CLOCK.ordinal, planMinute = 2))
        val o = org.json.JSONObject(DataExporter.toJson(repo.exportData()))
        o.put("moments", org.json.JSONArray("""[{"id":7,"name":"Bedtime","minuteOfDay":1350,"sortOrder":6}]"""))
        fun old(row: org.json.JSONObject, moment: Long) = row.put("planKind", 0).put("momentId", moment).put("planMinute", -30)
        for (table in listOf("habits", "habit_plan_versions")) {
            val rows = o.getJSONArray(table)
            for (i in 0 until rows.length()) rows.getJSONObject(i).let { r -> old(r, if (r.optLong("habitId", r.optLong("id")) == before || r.optLong("habitId") == before) 7 else 99) }
        }
        repo.restoreFromPayload(DataExporter.parseJson(o.toString()))

        val habits = repo.allHabits.first().associateBy { it.id }
        assertEquals(PlanKind.CLOCK.ordinal to 1320, habits.getValue(before).let { it.planKind to it.planMinute })
        assertEquals("its reminder comes at that time", 1320, habits.getValue(before).reminderMinutes)
        assertEquals(PlanKind.ANYTIME.ordinal to null, habits.getValue(lost).let { it.planKind to it.planMinute })
        assertEquals(listOf<Any?>(PlanKind.CLOCK.ordinal to 1320, PlanKind.ANYTIME.ordinal to null), db.planDao().getPlanVersions().sortedBy { it.habitId }.map { it.planKind to it.planMinute })
    }

    @Test
    fun `saving a habit records its plan, and a changed plan starts tomorrow`() = runBlocking {
        val id = repo.saveHabit(HabitEntity(title = "Walk", createdAt = created))
        val first = db.planDao().getPlanVersions().single()
        assertEquals(Schedule.startOfDayMillis(created), first.fromDay)
        assertEquals(PlanKind.ANYTIME.ordinal, first.planKind)

        val habit = db.habitDao().getById(id)!!
        val planned = habit.copy(planKind = PlanKind.CLOCK.ordinal, planMinute = 7 * 60)
        repo.saveHabit(planned)
        repo.saveHabit(planned.copy(title = "Walk outside"))

        val versions = db.planDao().getPlanVersions()
        assertEquals(2, versions.size)
        assertEquals(PlanKind.CLOCK.ordinal, versions[1].planKind)
        assertEquals(420, versions[1].planMinute)
        val zone = java.time.ZoneId.systemDefault()
        val tomorrow = java.time.LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(tomorrow, versions[1].fromDay)
    }

    @Test
    fun `completing and reopening a task moves its stage`() = runBlocking {
        val id = repo.saveTask(TaskEntity(title = "Draft", stage = TaskStage.DOING.ordinal))
        repo.toggleTask(id)
        assertEquals(TaskStage.DONE.ordinal, db.taskDao().getById(id)!!.stage)
        repo.toggleTask(id)
        assertEquals(TaskStage.NEXT.ordinal, db.taskDao().getById(id)!!.stage)
    }

    @Test
    fun `the weekly intention moves out of settings once`() = runBlocking {
        assertTrue(repo.adoptLegacyWeeklyIntention("  Rest well "))
        assertEquals("Rest well", repo.weeklyFocus().first())
        repo.adoptLegacyWeeklyIntention("Something else")
        assertEquals("Rest well", repo.weeklyFocus().first())
    }

    /**
     * A backup exported from a real phone, kept out of git in .captures/.
     * Skipped when none is there.
     */
    @Test
    fun `a real backup restores into v18 count for count`() = runBlocking {
        val file = File("../.captures").listFiles()
            ?.filter { it.extension == "json" && DataExporter.isMeruBackup(it.readText()) }
            ?.maxByOrNull { it.lastModified() }
        assumeTrue("No backup in .captures/", file != null)
        val payload = DataExporter.parseJson(file!!.readText())

        repo.restoreFromPayload(payload)
        val back = repo.exportData()

        assertEquals(payload.habits.size, back.habits.size)
        assertEquals(payload.completions.size, back.completions.size)
        assertEquals(payload.sessions.size, back.sessions.size)
        assertEquals(payload.tasks.size, back.tasks.size)
        assertEquals(payload.tags.size, back.tags.size)
        assertEquals(payload.countEvents.size, back.countEvents.size)
        assertEquals(payload.taskCompletions.size, back.taskCompletions.size)
        assertEquals(payload.habits.size, back.planVersions!!.map { it.habitId }.distinct().size)
        assertEquals(payload.tasks.count { it.done }, back.tasks.count { it.stage == TaskStage.DONE.ordinal })
        back.habits.forEach { h ->
            val expected = if (h.reminderMinutes != null) PlanKind.CLOCK.ordinal else PlanKind.ANYTIME.ordinal
            if (h.planKind != PlanKind.AFTER_HABIT.ordinal) {
                assertEquals(h.title, expected, h.planKind)
            }
        }
    }
}
