package com.chiraglabs.meru.voice

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.CountBehavior
import com.chiraglabs.meru.data.CountEventEntity
import com.chiraglabs.meru.data.CountEventSource
import com.chiraglabs.meru.data.DEFAULT_MOMENTS
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.EffortSource
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.data.TaskCompletionEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TaskTagCrossRef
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

/**
 * A fixed two weeks of history, and the exact answer for each question. Today is Wed 16 Dec
 * 2026, 17:30. Every number below is worked out by hand in the comments, because Meru Live
 * checks the numbers it speaks against these answers.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReportsTest {
    private lateinit var db: AppDatabase
    private lateinit var voice: VoiceActions
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 12, 16)
    private fun at(daysAgo: Long, h: Int, m: Int) = today.minusDays(daysAgo).atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private fun dayOf(daysAgo: Long) = today.minusDays(daysAgo).atStartOfDay(zone).toInstant().toEpochMilli()
    private val made = at(30, 9, 0)

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        voice = VoiceActions(Repository(db), db, now = { at(0, 17, 30) }, zone = zone)
        db.planDao().insertMoments(DEFAULT_MOMENTS)
        val h = db.habitDao()
        val s = db.effortSessionDao()
        fun check(id: Long, title: String, daysAgo: Long, hh: Int, mm: Int, later: Boolean = false) = runBlocking {
            h.insertCompletion(CompletionEntity(habitId = id, day = dayOf(daysAgo), value = 1.0, createdAt = at(daysAgo, hh, mm), loggedLater = later))
            s.insert(EffortSessionEntity(habitId = id, habitTitle = title, habitIcon = "x", day = dayOf(daysAgo), startedAt = at(daysAgo, hh, mm), endedAt = at(daysAgo, hh, mm), source = EffortSource.CHECKIN.ordinal, loggedLater = later))
        }

        // Lunch, checked off on 12 days. Weekdays: 13:20 13:10 13:30 13:15 13:25 13:05 13:40 13:00.
        // Weekends: 14:10 13:50 14:00 14:30. One more typed in later (Wed 2 Dec), with no real time.
        val lunch = h.insertNew(HabitEntity(title = "Lunch", createdAt = made))
        listOf(1L to (13 to 20), 2L to (13 to 10), 3L to (14 to 10), 4L to (13 to 50), 5L to (13 to 30), 6L to (13 to 15),
            7L to (13 to 25), 8L to (13 to 5), 9L to (13 to 40), 10L to (14 to 0), 11L to (14 to 30), 12L to (13 to 0),
        ).forEach { (d, t) -> check(lunch, "Lunch", d, t.first, t.second) }
        check(lunch, "Lunch", 14, 21, 45, later = true)

        // Sleep, either side of midnight: 23:40 (Sun 13), 00:20 (Mon 14), 23:50 (Tue 15).
        val sleep = h.insertNew(HabitEntity(title = "Sleep", createdAt = at(3, 0, 0)))
        check(sleep, "Sleep", 3, 23, 40); check(sleep, "Sleep", 2, 0, 20); check(sleep, "Sleep", 1, 23, 50)

        // Read, 20 minutes a day. Last week (Mon 7 – Sun 13): 25, 15, 30, 20, -, 65, - = 155 min on 5 days, goal met on 4.
        val read = h.insertNew(HabitEntity(title = "Read", trackingMode = TrackingMode.MINUTES.ordinal, target = 20.0, createdAt = made))
        listOf(9L to 25.0, 8L to 15.0, 7L to 30.0, 6L to 20.0, 4L to 65.0).forEach { (d, min) ->
            h.insertCompletion(CompletionEntity(habitId = read, day = dayOf(d), value = min, createdAt = at(d, 21, 0)))
            s.insert(EffortSessionEntity(habitId = read, habitTitle = "Read", habitIcon = "x", day = dayOf(d), startedAt = at(d, 21, 0),
                endedAt = at(d, 21, 0) + (min * 60_000).toLong(), minutes = min, source = EffortSource.TIMER.ordinal,
                note = if (d == 4L) "finished the novel" else ""))
        }

        // Water, a running total. Today: +2 at 08:00, +3 at 11:00, a correction of -1 at 15:00 = 4 glasses.
        val water = h.insertNew(HabitEntity(title = "Water", trackingMode = TrackingMode.COUNT.ordinal, countBehavior = CountBehavior.ACCUMULATING.ordinal,
            unit = "glasses", createdAt = made))
        val c = db.countEventDao()
        c.insert(CountEventEntity(habitId = water, day = dayOf(0), amount = 2.0, createdAt = at(0, 8, 0)))
        c.insert(CountEventEntity(habitId = water, day = dayOf(0), amount = 3.0, createdAt = at(0, 11, 0)))
        c.insert(CountEventEntity(habitId = water, day = dayOf(0), amount = -1.0, source = CountEventSource.CORRECTION.ordinal, createdAt = at(0, 15, 0)))

        // Tasks. Fix tap: due Mon 14 12:00, done 11:00 (on time). Pay rent: due all day Tue 8, done Thu 10 (2 days late).
        // Call bank: no due date, done Tue 15 10:00. A deleted task done Mon 14. Clean gutter: open, due Mon 14 (overdue).
        val t = db.taskDao()
        val tap = t.insertNew(TaskEntity(title = "Fix tap", dueAt = at(2, 12, 0), done = true, createdAt = at(4, 9, 0), completedAt = at(2, 11, 0)))
        val rent = t.insertNew(TaskEntity(title = "Pay rent", dueAt = dayOf(8), allDay = true, done = true, createdAt = at(10, 9, 0), completedAt = at(6, 18, 0)))
        val bank = t.insertNew(TaskEntity(title = "Call bank", done = true, createdAt = at(3, 9, 0), completedAt = at(1, 10, 0)))
        val gutter = t.insertNew(TaskEntity(title = "Clean gutter", dueAt = dayOf(2), allDay = true, createdAt = at(5, 9, 0)))
        val done = db.taskCompletionDao()
        done.insert(TaskCompletionEntity(taskId = tap, titleSnapshot = "Fix tap", completedAt = at(2, 11, 0)))
        done.insert(TaskCompletionEntity(taskId = rent, titleSnapshot = "Pay rent", completedAt = at(6, 18, 0)))
        done.insert(TaskCompletionEntity(taskId = bank, titleSnapshot = "Call bank", completedAt = at(1, 10, 0)))
        done.insert(TaskCompletionEntity(taskId = null, titleSnapshot = "Old thing", completedAt = at(2, 16, 0)))
        val house = db.tagDao().insert(TagEntity(name = "House", normalizedName = "house"))
        db.tagDao().insertTaskTagCrossRefs(listOf(TaskTagCrossRef(tap, house), TaskTagCrossRef(rent, house), TaskTagCrossRef(gutter, house)))
    }

    @After
    fun tearDown() = db.close()

    private fun report(vararg kv: Pair<String, Any>): JSONObject =
        runBlocking { voice.call("report", JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } }) }

    private fun lines(o: JSONObject): List<String> {
        assertTrue(o.toString(), o.optBoolean("ok"))
        val a = o.getJSONArray("answer")
        return (0 until a.length()).map { a.getString(it) }
    }

    @Test fun whenIUsuallyHaveLunch() {
        // 12 times sorted: 13:00 … 13:25, 13:30 … 14:30. Median of an even count: (13:25 + 13:30) / 2 = 13:27.
        // The entry typed in later is left out of the times and said so.
        val o = report("about" to "lunch", "measure" to "times", "range" to "last_30_days")
        // The habit page's words: done by 14:00 on 3 days in 4 (index 9 of 12 sorted), then the middle and the ends.
        assertEquals(listOf("Lunch: usually done by 14:00; middle 13:27 over 12 days, earliest 13:00, latest 14:30 (1 logged later, times not known)"), lines(o))
        assertEquals("when it was checked off", o.getString("means"))
        assertTrue(o.getString("range"), o.getString("range").startsWith("Last 30 days (Tue 17 Nov – Wed 16 Dec)"))
    }

    @Test fun weekdaysAndWeekendsSplit() {
        // Weekdays (8): median of 13:15 and 13:20 = 13:17. Weekends (4): median of 14:00 and 14:10 = 14:05.
        val line = lines(report("about" to "Lunch", "measure" to "times", "range" to "this_month", "by" to "weekday")).single()
        assertTrue(line, line.endsWith("; weekdays 13:17 (8), weekends 14:05 (4)"))
    }

    @Test fun oneDayGivesTheActualTime() {
        assertEquals(listOf("Lunch: 13:20 on Tue 15 Dec"), lines(report("about" to "lunch", "measure" to "times", "range" to "yesterday")))
    }

    @Test fun bedtimesEitherSideOfMidnightStayTogether() {
        // 23:40, 00:20, 23:50: 40 minutes apart, not 23 hours. Typical 23:50.
        assertEquals(listOf("Sleep: usually done by 00:20; middle 23:50 over 3 days, earliest 23:40, latest 00:20"),
            lines(report("about" to "sleep", "measure" to "times", "range" to "last_7_days")))
    }

    @Test fun fewerThanThreeAreListedNotSummarised() {
        // This week is Mon 14 – Wed 16; lunch was checked off on Mon 13:10 and Tue 13:20 only.
        assertEquals(listOf("Lunch: only 2 times: Mon 14 13:10, Tue 15 13:20"), lines(report("about" to "lunch", "measure" to "times", "range" to "this_week")))
    }

    @Test fun howMuchIReadLastWeek() {
        val o = report("about" to "Read", "measure" to "amount", "range" to "last_week")
        assertEquals(listOf("Read: 2 h 35 min on 5 days; daily goal of 20 min met on 4 days"), lines(o))
        assertEquals("Last week (Mon 7 Dec – Sun 13 Dec)", o.getString("range"))
    }

    @Test fun aComparisonSaysWhatItComparesWith() {
        val l = lines(report("about" to "Read", "measure" to "amount", "range" to "last_week", "compare" to true))
        assertEquals("Before, the week before (Mon 30 Nov – Sun 6 Dec):", l[1])
        assertEquals("  Read: nothing logged", l[2])
    }

    @Test fun aRunningTotalCountsCorrections() {
        // As the habit page puts it: 3 of the 5 glasses came at 11:00, so "mostly 11:00".
        assertEquals(listOf("Water: 4 glasses on 1 day, 4 a day; mostly 11:00"), lines(report("about" to "water", "measure" to "amount", "range" to "today")))
    }

    @Test fun consistencyUsesTheSameDaysAsTheScreens() {
        // This week: Mon and Tue kept; today is still open, so it isn't counted yet.
        assertEquals(listOf("Lunch: kept 2 of 2 planned days, missed 0"), lines(report("about" to "lunch", "measure" to "consistency", "range" to "this_week")))
    }

    @Test fun whatIFinishedThisWeekAndWhatWasLate() {
        // Last 7 days (Thu 10 – Wed 16): Pay rent (Thu 10, 2 days late), Fix tap (Mon 14, on time),
        // Old thing (deleted), Call bank (no due date). Clean gutter is open and overdue.
        val l = lines(report("about" to "tasks", "measure" to "tasks_done", "range" to "last_7_days"))
        assertEquals("4 tasks finished: 1 on time, 1 late, 1 without a due date, 1 repeating or deleted, so on time isn't known", l[0])
        assertEquals("Late: Pay rent (2 days late)", l[1])
        assertEquals("Finished: Pay rent, Fix tap, Old thing, Call bank", l[2])
        assertEquals("Open now: 1, 1 overdue", l.last())
    }

    @Test fun aTagNarrowsTasks() {
        val l = lines(report("about" to "house", "measure" to "tasks_done", "range" to "this_month"))
        assertEquals("2 tasks finished: 1 on time, 1 late", l[0])
    }

    @Test fun aDayInOrderWithTimes() {
        assertEquals(listOf("10:00 Done: Call bank", "13:20 Lunch checked off", "23:50 Sleep checked off"),
            lines(report("measure" to "log", "range" to "yesterday")))
    }

    @Test fun notesOnlyWhenAsked() {
        val plain = lines(report("about" to "read", "measure" to "sessions", "range" to "last_week"))
        assertEquals(listOf("Read: 5 sessions, 2 h 35 min in all, longest 1 h 5 min (Sat 12), typical 25 min"), plain)
        val withNotes = lines(report("about" to "read", "measure" to "sessions", "range" to "last_week", "notes" to true))
        assertEquals("  Sat 12: \"finished the novel\"", withNotes.last())
    }

    @Test fun aMomentIsAPlanNotARecord() {
        assertEquals(listOf("Coffee is a moment in Your day, planned for 06:30. Meru keeps no record of when it actually happens."),
            lines(report("about" to "coffee", "measure" to "times", "range" to "this_week")))
    }

    @Test fun nothingByThatNameIsSaidPlainly() {
        val l = lines(report("about" to "swimming", "measure" to "times", "range" to "this_month"))
        assertTrue(l.single(), l.single().startsWith("Nothing in Meru is called \"swimming\""))
    }

    @Test fun wrongArgumentsAreRefusedNotGuessed() {
        assertTrue(report("about" to "lunch", "measure" to "vibes", "range" to "today").has("error"))
        assertTrue(report("about" to "lunch", "measure" to "times", "range" to "next_week").has("error"))
        assertTrue(report("about" to "lunch", "measure" to "times", "from" to "2027-01-01", "to" to "2027-01-05").has("error"))
        assertTrue(report("measure" to "log", "range" to "last_week").has("error"))
    }

    @Test fun mediansOfTimesAroundMidnight() {
        assertEquals(Reports.Typical(23 * 60 + 50, 23 * 60 + 40, 20), Reports.typicalOf(listOf(23 * 60 + 40, 20, 23 * 60 + 50)))
        assertEquals(Reports.Typical(13 * 60 + 27, 13 * 60, 14 * 60 + 30), Reports.typicalOf(listOf(13 * 60 + 25, 13 * 60 + 30, 13 * 60, 14 * 60 + 30)))
    }
}
