package com.chiraglabs.meru.voice

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.CountBehavior
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.EffortSource
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TrackingMode
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone

/** The awkward cases: nothing at all, a clock change, deleted and paused habits, look-alike names, Monday morning. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReportsEdgeTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var saved: TimeZone
    private val zone = ZoneId.of("America/New_York")
    private var clock = 0L
    private fun at(day: LocalDate, h: Int, m: Int) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private fun dayOf(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        saved = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
    }

    @After
    fun tearDown() { db.close(); TimeZone.setDefault(saved) }

    private fun report(vararg kv: Pair<String, Any>) = runBlocking { VoiceActions(repo, db, now = { clock }, zone = zone).call("report", JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } }) }
    private fun lines(o: JSONObject): List<String> { assertTrue(o.toString(), o.optBoolean("ok")); val a = o.getJSONArray("answer"); return (0 until a.length()).map { a.getString(it) } }

    private fun check(id: Long, title: String, day: LocalDate, h: Int, m: Int) = runBlocking {
        db.habitDao().insertCompletion(CompletionEntity(habitId = id, day = dayOf(day), value = 1.0, createdAt = at(day, h, m)))
        db.effortSessionDao().insert(EffortSessionEntity(habitId = id, habitTitle = title, habitIcon = "x", day = dayOf(day), startedAt = at(day, h, m), endedAt = at(day, h, m), source = EffortSource.CHECKIN.ordinal))
    }

    @Test fun anEmptyMeruAnswersEveryQuestionPlainly() {
        clock = at(LocalDate.of(2026, 12, 16), 12, 0)
        for (m in Reports.MEASURES) for (r in listOf("today", "yesterday", "this_week", "last_week", "last_7_days", "this_month", "last_month", "last_30_days", "this_year", "all_time")) {
            val o = report("measure" to m, "range" to r)
            assertTrue("$m $r: $o", o.optBoolean("ok") || o.has("error"))
        }
    }

    @Test fun lunchAtOneStaysAtOneAcrossTheClockChange() {
        // US clocks go back on Sun 1 Nov 2026. Lunch at 13:00 local every day from 28 Oct to 4 Nov.
        val lunch = runBlocking { db.habitDao().insertNew(HabitEntity(title = "Lunch", createdAt = at(LocalDate.of(2026, 10, 1), 9, 0))) }
        (28..31).forEach { check(lunch, "Lunch", LocalDate.of(2026, 10, it), 13, 0) }
        (1..4).forEach { check(lunch, "Lunch", LocalDate.of(2026, 11, it), 13, 0) }
        clock = at(LocalDate.of(2026, 11, 4), 18, 0)
        assertEquals(listOf("Lunch: usually done by 13:00; middle 13:00 over 8 days, earliest 13:00, latest 13:00"),
            lines(report("about" to "lunch", "measure" to "times", "range" to "last_30_days")))
    }

    @Test fun deletedPausedAndLookAlikeHabits() {
        val day = LocalDate.of(2026, 12, 16)
        clock = at(day, 18, 0)
        val read = runBlocking { db.habitDao().insertNew(HabitEntity(title = "Read", createdAt = at(day.minusDays(10), 9, 0))) }
        val bible = runBlocking { db.habitDao().insertNew(HabitEntity(title = "Read Bible", createdAt = at(day.minusDays(10), 9, 0))) }
        val old = runBlocking { db.habitDao().insertNew(HabitEntity(title = "Guitar", deleted = true, createdAt = at(day.minusDays(10), 9, 0))) }
        listOf(1L, 2L, 3L).forEach { check(read, "Read", day.minusDays(it), 21, 0); check(old, "Guitar", day.minusDays(it), 19, 30) }
        check(bible, "Read Bible", day.minusDays(1), 7, 0)
        // "Read" is Read, not Read Bible; "bible" finds Read Bible.
        assertTrue(lines(report("about" to "read", "measure" to "times", "range" to "last_7_days")).single().startsWith("Read: usually done by 21:00"))
        assertTrue(lines(report("about" to "bible", "measure" to "times", "range" to "this_week")).single().startsWith("Read Bible: 07:00 on") ||
            lines(report("about" to "bible", "measure" to "times", "range" to "this_week")).single().startsWith("Read Bible: only 1 time"))
        // A deleted habit's history is still the user's when asked for by name.
        assertTrue(lines(report("about" to "Guitar", "measure" to "times", "range" to "last_7_days")).single().startsWith("Guitar: usually done by 19:30"))
        // ...but it isn't in "all habits".
        assertTrue(lines(report("measure" to "times", "range" to "this_week")).none { it.startsWith("Guitar") })
    }

    @Test fun mondayMorningThisWeekIsStillOpen() {
        val monday = LocalDate.of(2026, 12, 14)
        clock = at(monday, 8, 0)
        runBlocking { db.habitDao().insertNew(HabitEntity(title = "Gym", createdAt = at(monday.minusDays(20), 9, 0))) }
        assertEquals(listOf("Gym: no planned days decided yet (today is still open)"),
            lines(report("about" to "gym", "measure" to "consistency", "range" to "this_week")))
    }

    @Test fun aHugeTitleIsCutInAnswers() {
        val day = LocalDate.of(2026, 12, 16)
        clock = at(day, 18, 0)
        val long = "Practice " + "very ".repeat(200) + "hard"
        val id = runBlocking { db.habitDao().insertNew(HabitEntity(title = long, createdAt = at(day.minusDays(5), 9, 0))) }
        listOf(1L, 2L, 3L).forEach { check(id, long, day.minusDays(it), 6, 0) }
        val line = lines(report("measure" to "times", "range" to "this_week")).single()
        assertTrue(line.length.toString(), line.length < 250)
    }

    @Test fun allThreeHabitTypesAndRunningTotalsShowUpCorrectlyInReports() {
        val day = LocalDate.now(zone)
        clock = at(day, 18, 0)
        val d = dayOf(day)
        val stamp = day.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH))
        val short = day.format(java.time.format.DateTimeFormatter.ofPattern("EEE d", java.util.Locale.ENGLISH))
        runBlocking {
            val h = db.habitDao()
            val run = h.insertNew(HabitEntity(title = "Run", createdAt = at(day.minusDays(10), 9, 0)))
            val water = h.insertNew(HabitEntity(title = "Water", trackingMode = TrackingMode.COUNT.ordinal, target = 8.0, unit = "glasses", createdAt = at(day.minusDays(10), 9, 0)))
            val read = h.insertNew(HabitEntity(title = "Read", trackingMode = TrackingMode.MINUTES.ordinal, target = 20.0, createdAt = at(day.minusDays(10), 9, 0)))
            val pages = h.insertNew(HabitEntity(title = "Pages", trackingMode = TrackingMode.COUNT.ordinal, countBehavior = CountBehavior.ACCUMULATING.ordinal,
                unitLabel = "pages", createdAt = at(day.minusDays(10), 9, 0)))
            repo.completeCheckIn(h.getById(run)!!, d, at(day, 7, 0))
            repo.addEffort(h.getById(water)!!, d, 2.0, at = at(day, 8, 0))
            repo.addCountEvent(pages, 3.0, day = d, at = at(day, 9, 0))
            repo.addEffort(h.getById(read)!!, d, 15.0, at = at(day, 10, 0))
        }
        // Every log row appears once: the count habits' zero-minute marker sessions are not "0 min" rows.
        assertEquals(listOf("07:00 Run checked off", "08:00 Water +2 glasses", "09:00 Pages +3 pages", "10:00 Read 15 min"),
            lines(report("measure" to "log", "range" to "today")))
        // Check (DONE): done days and the time it was checked off.
        assertEquals(listOf("Run: done on 1 day"), lines(report("about" to "run", "measure" to "amount", "range" to "today")))
        assertEquals(listOf("Run: 07:00 on $stamp"), lines(report("about" to "run", "measure" to "times", "range" to "today")))
        // Count with a goal: amount + daily goal, and the count event is the time source (not its marker session).
        assertEquals(listOf("Water: 2 glasses on 1 day, 2 a day; daily goal of 8 glasses met on 0 days"),
            lines(report("about" to "water", "measure" to "amount", "range" to "today")))
        assertEquals(listOf("Water: 08:00 on $stamp"), lines(report("about" to "water", "measure" to "times", "range" to "today")))
        assertEquals("when it was logged", report("about" to "water", "measure" to "times", "range" to "today").getString("means"))
        // Time habit: minutes, sessions and goal.
        assertEquals(listOf("Read: 15 min on 1 day; daily goal of 20 min met on 0 days"),
            lines(report("about" to "read", "measure" to "amount", "range" to "today")))
        assertEquals(listOf("Read: 1 session, 15 min in all, longest 15 min ($short), typical 15 min"),
            lines(report("about" to "read", "measure" to "sessions", "range" to "today")))
        // Running total: amount counts, and every scoring measure answers with the same clear line instead of nothing.
        assertEquals(listOf("Pages: 3 pages on 1 day, 3 a day; mostly 09:00"),
            lines(report("about" to "pages", "measure" to "amount", "range" to "today")))
        val hint = listOf("Pages is a running total with no daily goal; ask for amount.")
        for (measure in listOf("consistency", "streak", "days", "sessions")) {
            assertEquals(measure, hint, lines(report("about" to "pages", "measure" to measure, "range" to "last_7_days")))
        }
    }
}
