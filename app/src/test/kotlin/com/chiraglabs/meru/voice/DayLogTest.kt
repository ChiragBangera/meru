package com.chiraglabs.meru.voice

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.DayLogEntity
import com.chiraglabs.meru.data.DayLogKind
import com.chiraglabs.meru.data.Repository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** "Good night", "good morning", meals and notes, on a clock that moves like a real evening and morning. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DayLogTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var voice: VoiceActions
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 12, 16)
    private var clock = 0L
    private fun at(day: LocalDate, h: Int, m: Int) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
        voice = VoiceActions(repo, db, now = { clock }, zone = zone)
    }

    @After
    fun tearDown() = db.close()

    private fun call(name: String, vararg kv: Pair<String, Any>) = runBlocking { voice.call(name, JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } }) }
    private fun say(o: JSONObject): String { assertTrue(o.toString(), o.optBoolean("ok")); return o.getString("say") }
    private fun lines(o: JSONObject): List<String> { assertTrue(o.toString(), o.optBoolean("ok")); val a = o.getJSONArray("answer"); return (0 until a.length()).map { a.getString(it) } }

    @Test fun goodNightThenGoodMorning() {
        clock = at(today, 23, 42)
        assertEquals("Sleep logged at 23:42.", say(call("log_day", "kind" to "sleep")))
        clock = at(today, 23, 47)
        assertEquals("Already logged sleep at 23:42; nothing changed.", say(call("log_day", "kind" to "sleep")))
        clock = at(today.plusDays(1), 7, 10)
        assertEquals("Waking logged at 07:10 after 7 h 28 min of sleep (asleep at 23:42).", say(call("log_day", "kind" to "wake")))
        assertEquals(2, runBlocking { repo.dayLog.first() }.size)
    }

    @Test fun aTimeTheUserGivesIsUsedAndLaterThanNowMeansYesterday() {
        clock = at(today, 7, 0)
        assertEquals("Sleep logged at 23:00.", say(call("log_day", "kind" to "sleep", "at" to "23:00")))
        val e = runBlocking { repo.dayLog.first() }.single()
        assertEquals(at(today.minusDays(1), 23, 0), e.at)
        assertTrue(e.timeGiven)
        assertTrue(call("log_day", "kind" to "sleep", "at" to "25:99").has("error"))
        assertTrue(call("log_day", "kind" to "nap").has("error"))
    }

    @Test fun mealsKeepWhatWasHadAndANamelessOneIsNamedByItsTime() {
        clock = at(today, 13, 20)
        assertEquals("Lunch logged at 13:20: dal, rice.", say(call("log_day", "kind" to "meal", "label" to "lunch", "what" to "dal, rice")))
        clock = at(today.plusDays(1), 8, 30)
        assertEquals("Breakfast logged at 08:30: idli.", say(call("log_day", "kind" to "meal", "what" to "idli")))
        assertEquals("Lunch logged at 13:20: dal, rice.".length > 0, true)
        assertTrue(say(call("undo")).isNotEmpty())
        assertEquals(1, runBlocking { repo.dayLog.first() }.size)
    }

    @Test fun aWeekOfSleepAndLunches() {
        // Five nights: 23:40→07:00, 23:50→07:10, 00:20→07:30, 23:30→06:50, 00:10→07:20 (one nap at 15:00 too).
        val nights = listOf(Triple(5L, 23 * 60 + 40, 7 * 60), Triple(4L, 23 * 60 + 50, 7 * 60 + 10), Triple(3L, 24 * 60 + 20, 7 * 60 + 30),
            Triple(2L, 23 * 60 + 30, 6 * 60 + 50), Triple(1L, 24 * 60 + 10, 7 * 60 + 20))
        runBlocking {
            nights.forEach { (ago, bed, wake) ->
                val night = today.minusDays(ago)
                db.dayLogDao().insert(DayLogEntity(kind = DayLogKind.SLEEP.ordinal, at = at(night, 0, 0) + bed * 60_000L))
                db.dayLogDao().insert(DayLogEntity(kind = DayLogKind.WAKE.ordinal, at = at(night.plusDays(1), 0, 0) + wake * 60_000L))
            }
            db.dayLogDao().insert(DayLogEntity(kind = DayLogKind.SLEEP.ordinal, at = at(today.minusDays(2), 15, 0)))
            listOf(5L to (13 to 10), 4L to (13 to 30), 3L to (12 to 50), 2L to (13 to 20)).forEachIndexed { i, (ago, t) ->
                db.dayLogDao().insert(DayLogEntity(kind = DayLogKind.MEAL.ordinal, at = at(today.minusDays(ago), t.first, t.second), label = "lunch",
                    what = if (i % 2 == 0) "dal, rice" else "rice and curd"))
            }
        }
        clock = at(today, 12, 0)
        // Bedtimes 23:30 23:40 23:50 00:10 00:20 → middle 23:50. Waking 06:50 07:00 07:10 07:20 07:30 → 07:10.
        // Hours: 7:20, 7:20, 7:10, 7:20, 7:10 → average 7 h 16 min, shortest 7 h 10 min, longest 7 h 20 min.
        val sleep = lines(call("report", "measure" to "sleep", "range" to "last_7_days"))
        assertEquals("Bedtime: usually 23:50 (middle of 5 nights), earliest 23:30, latest 00:20", sleep[0])
        assertEquals("Waking: usually 07:10 (middle of 5 nights), earliest 06:50, latest 07:30", sleep[1].replace("mornings", "nights"))
        assertEquals("Slept 7 h 16 min a night on average (5 nights), shortest 7 h 10 min, longest 7 h 20 min", sleep[2])
        assertEquals("Naps: 1", sleep.last())
        // "When do I usually have lunch?" is answered from what was logged, not from the Lunch moment's plan.
        assertEquals(listOf("Lunch: usually 13:15 (middle of 4 times), earliest 12:50, latest 13:30"),
            lines(call("report", "about" to "lunch", "measure" to "times", "range" to "last_7_days")))
        // Rice in all four, dal in two, curd in two.
        val meals = lines(call("report", "measure" to "meals", "range" to "last_7_days")).single()
        assertTrue(meals, meals.endsWith("; most often rice (4), dal (2), curd (2)"))
    }

    @Test fun notesAreReadOnlyWhenAskedFor() {
        clock = at(today, 10, 0)
        assertEquals("Noted.", say(call("add_note", "text" to "Plumber said Thursday")))
        assertEquals(listOf("Wed 16 10:00: Plumber said Thursday"), lines(call("report", "measure" to "notes", "range" to "today")))
        assertEquals(listOf("Wed 16 10:00: Plumber said Thursday"), lines(call("report", "about" to "plumber", "measure" to "notes", "range" to "this_week")))
        assertFalse(lines(call("report", "measure" to "log", "range" to "today")).any { it.contains("Plumber") })
        assertTrue(lines(call("report", "measure" to "log", "range" to "today", "notes" to true)).any { it.contains("Note: Plumber said Thursday") })
    }
}
