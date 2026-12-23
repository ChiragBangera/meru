package com.chiraglabs.meru.voice

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.CountBehavior
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitStep
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.encodeSteps
import com.chiraglabs.meru.live.Brain
import com.chiraglabs.meru.live.MeruPort
import com.chiraglabs.meru.live.Tools
import kotlinx.coroutines.flow.first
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

/** What they did yesterday or last night is saved on that day, or not at all. Never on today. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class YesterdayTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var tools: Tools
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 12, 16)
    private val yesterday = today.minusDays(1)
    private var clock = at(today, 11, 15)
    private val heard = mutableListOf<String>()
    private fun at(day: LocalDate, h: Int = 0, m: Int = 0) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
        val voice = VoiceActions(repo, db, now = { clock }, zone = zone)
        tools = Tools(object : MeruPort {
            override val label = "Meru"
            override fun brief() = runBlocking { voice.brief() }
            override fun call(name: String, args: JSONObject, heard: List<String>) = runBlocking { voice.call(name, args, heard) }
        }, null, heard = { heard.takeLast(4) }, turn = { heard.size }, clock = { clock })
    }
    @After fun tearDown() = db.close()

    private fun add(name: String, mode: TrackingMode = TrackingMode.DONE, target: Double = 1.0, unit: String = "", steps: List<String> = emptyList(), made: LocalDate = today.minusDays(9), total: Boolean = false) = "h" + runBlocking {
        db.habitDao().insertNew(HabitEntity(title = name, trackingMode = mode.ordinal, target = target, unit = unit, stepsJson = encodeSteps(steps.map { HabitStep(it) }),
            countBehavior = if (total) CountBehavior.ACCUMULATING.ordinal else CountBehavior.TARGETED.ordinal, createdAt = at(made, 9)))
    }
    private fun says(words: String) { heard += words }
    private fun call(tool: String, vararg kv: Pair<String, Any>): JSONObject =
        tools.run(tool, JSONObject().put("said", heard.last()).apply { kv.forEach { (k, v) -> put(k, v) } })
    private fun saved(tool: String, r: JSONObject): String {
        assertTrue("not saved: $r", Brain.changed(tool, r) && !r.has("needs_answer") && !r.has("error"))
        return r.getString("say")
    }
    /** What each day holds: "yesterday 2.0". */
    private fun days() = runBlocking { repo.completions.first() }.map { (if (it.day == at(today)) "today" else if (it.day == at(yesterday)) "yesterday" else "other") + " " + it.value }
    private fun entries() = runBlocking { repo.dayLog.first() }
    private fun sessions() = runBlocking { repo.effortSessions.first() }

    // ---------------------------------------------------------------- last night, in the day log

    @Test fun dinnerLastNightIsNotDinnerNow() {
        add("Dinner")
        says("I had dinner last night")
        val r = call("log", "kind" to "meal", "label" to "dinner")
        assertTrue(r.toString(), r.optBoolean("needs_answer") && r.getString("say").contains("last night"))
        assertTrue(days().isEmpty() && entries().isEmpty())
        says("Around nine")
        assertTrue(saved("log", call("log", "kind" to "reply", "at" to "09:00")).contains("yesterday"))
        assertEquals(at(yesterday, 21), entries().single().at)
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun theTimeCanComeBackAsAMealOrThroughTheHabit() {
        val id = add("Dinner")
        says("I had dinner yesterday")
        assertTrue(call("check_habit", "habit" to id).optBoolean("needs_answer"))
        says("At nine")
        saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00"))
        assertEquals(at(yesterday, 21), entries().single().at)
    }

    @Test fun theVoiceMayHaveAskedForTheTimeItself() {
        add("Dinner")
        clock = at(today, 22, 10)
        says("I had dinner last night")
        says("At nine")
        call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00")
        says("Dinner")
        saved("log", call("log", "kind" to "reply", "label" to "dinner"))
        assertEquals(at(yesterday, 21), entries().single().at)
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun lastNightAtATime() {
        add("Dinner"); add("Snack")
        says("I had dinner at 9 last night")
        assertTrue(saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00")).contains("yesterday"))
        says("I had a snack at 1 last night")
        saved("log", call("log", "kind" to "snack", "at" to "01:00"))
        assertEquals(listOf(at(yesterday, 21), at(today, 1)), entries().map { it.at }.sorted())
        assertEquals(listOf("today 1.0", "yesterday 1.0"), days().sorted())
        says("Undo that"); saved("undo", call("undo"))
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun afterMidnightLastNightIsTheDayJustOver() {
        add("Dinner")
        clock = at(today, 0, 40)
        says("I had dinner at 8 last night")
        saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "20:00"))
        assertEquals(at(yesterday, 20), entries().single().at)
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun sleepLastNightNeedsItsTime() {
        clock = at(today, 7, 30)
        says("I slept well last night")
        assertTrue(call("log", "kind" to "sleep").optBoolean("needs_answer"))
        assertTrue(entries().isEmpty())
        says("I went to bed at 11 last night")
        saved("log", call("log", "kind" to "sleep", "at" to "23:00"))
        assertEquals(at(yesterday, 23), entries().single().at)
        says("I went to bed at half past twelve last night")
        saved("log", call("log", "kind" to "sleep", "at" to "00:30"))
        assertEquals(at(today, 0, 30), entries().maxOf { it.at })
    }

    @Test fun twoMealsOnTwoDaysEachKeepTheirOwn() {
        add("Dinner"); add("Breakfast")
        says("I had dinner at 9 last night and breakfast at 8 today")
        saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", "said" to "I had dinner at 9 last night"))
        saved("log", call("log", "kind" to "meal", "label" to "breakfast", "at" to "08:00", "said" to "breakfast at 8 today"))
        assertEquals(listOf(at(yesterday, 21), at(today, 8)), entries().map { it.at }.sorted())
        says("I had lunch and last night I had pizza")
        assertTrue(call("log", "kind" to "meal", "label" to "lunch").optBoolean("needs_answer"))
        assertEquals(2, entries().size)
    }

    @Test fun dinnerSavedNowMovesToLastNightWhenTheyPutItRight() {
        add("Dinner")
        says("I had dinner"); saved("log", call("log", "kind" to "meal", "label" to "dinner"))
        says("Actually that was last night at nine")
        assertTrue(call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00").getString("error").contains("Undo it"))
        saved("undo", call("undo"))
        saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00"))
        assertEquals(listOf("yesterday 1.0"), days())
        assertEquals(at(yesterday, 21), entries().single().at)
    }

    @Test fun anOlderMealIsRefused() {
        says("I had dinner at 9 two days ago")
        assertTrue(call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00").has("error"))
        assertTrue(entries().isEmpty())
    }

    @Test fun yesterdaysLeftoversAreEatenToday() {
        add("Lunch")
        says("I had yesterday's leftovers for lunch")
        saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        assertEquals(listOf("today 1.0"), days())
    }

    // ---------------------------------------------------------------- yesterday, on habits

    @Test fun aHabitDoneYesterdayIsTickedYesterday() {
        val run = add("Run")
        says("I went for a run yesterday")
        assertTrue(saved("check_habit", call("check_habit", "habit" to run)).contains("yesterday"))
        assertEquals(listOf("yesterday 1.0"), days())
        says("I went for a run yesterday")
        clock += 60_000
        assertEquals("Run was already done yesterday. Nothing changed.", call("check_habit", "habit" to run).getString("say"))
        says("I went for a run")
        assertTrue(!saved("check_habit", call("check_habit", "habit" to run)).contains("yesterday"))
        assertEquals(listOf("today 1.0", "yesterday 1.0"), days().sorted())
        says("Undo that"); saved("undo", call("undo"))
        says("Undo that again"); saved("undo", call("undo"))
        assertTrue("${days()}", days().isEmpty() && sessions().isEmpty())
    }

    @Test fun aHabitDoneYesterdayAtATimeKeepsIt() {
        val run = add("Run")
        says("I went for a run at 7 pm yesterday")
        assertTrue(saved("check_habit", call("check_habit", "habit" to run, "at" to "19:00")).contains("yesterday at 19:00"))
        assertEquals(at(yesterday, 19), sessions().single().startedAt)
    }

    @Test fun aTickCanBeTakenOffYesterday() {
        val run = add("Run")
        says("I went for a run yesterday"); saved("check_habit", call("check_habit", "habit" to run))
        says("I went for a run"); saved("check_habit", call("check_habit", "habit" to run))
        says("Untick my run from yesterday")
        assertTrue(saved("check_habit", call("check_habit", "habit" to run, "done" to false)).contains("yesterday"))
        assertEquals(listOf("today 1.0"), days())
        says("Undo that"); saved("undo", call("undo"))
        assertEquals(listOf("today 1.0", "yesterday 1.0"), days().sorted())
    }

    @Test fun countsAndMinutesGoOnYesterday() {
        val water = add("Drink water", TrackingMode.COUNT, 8.0, "glasses"); val read = add("Read", TrackingMode.MINUTES, 20.0)
        says("I drank two glasses yesterday")
        assertEquals("Drink water: 2 of 8 glasses yesterday.", saved("add_count", call("add_count", "habit" to water, "amount" to 2)))
        says("I read for twenty minutes yesterday")
        assertEquals("Read: 20 of 20 minutes yesterday, done that day.", saved("log_minutes", call("log_minutes", "habit" to read, "minutes" to 20)))
        assertEquals(listOf("yesterday 2.0", "yesterday 20.0"), days().sorted())
        says("Undo that"); saved("undo", call("undo"))
        says("Undo that again"); saved("undo", call("undo"))
        assertTrue("${days()}", days().isEmpty())
    }

    @Test fun aRunningTotalGoesOnYesterday() {
        val km = add("Kilometres", TrackingMode.COUNT, 1.0, "km", total = true)
        says("I did five kilometres yesterday")
        assertTrue(saved("add_count", call("add_count", "habit" to km, "amount" to 5)).contains("yesterday"))
        assertEquals(at(yesterday), runBlocking { repo.countEvents.first() }.single().day)
    }

    @Test fun aDrinkYouCountGoesOnYesterdayHoweverItIsFiled() {
        add("Drink water", TrackingMode.COUNT, 8.0, "glasses")
        says("I drank two glasses of water last night")
        saved("log", call("log", "kind" to "drink", "what" to "two glasses of water"))
        assertEquals(listOf("yesterday 2.0"), days())
        assertTrue(entries().isEmpty())
    }

    @Test fun theDayStaysThroughAShortAnswer() {
        val read = add("Read", TrackingMode.MINUTES, 20.0)
        says("I read yesterday")
        says("Thirty minutes")
        saved("log_minutes", call("log_minutes", "habit" to read, "minutes" to 30, "said" to "read thirty minutes"))
        assertEquals(listOf("yesterday 30.0"), days())
        // A sentence of its own is about today again.
        says("I read for ten minutes")
        saved("log_minutes", call("log_minutes", "habit" to read, "minutes" to 10))
        assertEquals(listOf("today 10.0", "yesterday 30.0"), days().sorted())
    }

    @Test fun oneMoreIsForTheDayOfTheLast() {
        val water = add("Drink water", TrackingMode.COUNT, 8.0, "glasses"); add("Run")
        says("I drank a glass of water yesterday"); saved("add_count", call("add_count", "habit" to water, "amount" to 1))
        says("One more"); saved("add_count", call("add_count", "habit" to water, "amount" to 1))
        assertEquals(listOf("yesterday 2.0"), days())
        says("I drank a glass of water"); saved("add_count", call("add_count", "habit" to water, "amount" to 1))
        says("I went for a run yesterday")
        says("One more"); saved("add_count", call("add_count", "habit" to water, "amount" to 1))
        assertEquals(listOf("today 2.0", "yesterday 2.0"), days().sorted())
    }

    @Test fun oneGlassOnEachDay() {
        val water = add("Drink water", TrackingMode.COUNT, 8.0, "glasses")
        says("I drank a glass of water yesterday and a glass today")
        assertTrue(call("add_count", "habit" to water, "amount" to 1).has("error"))
        saved("add_count", call("add_count", "habit" to water, "amount" to 1, "said" to "I drank a glass of water yesterday"))
        saved("add_count", call("add_count", "habit" to water, "amount" to 1, "said" to "a glass today"))
        assertEquals(listOf("today 1.0", "yesterday 1.0"), days().sorted())
    }

    @Test fun anotherThingInTheSentenceIsAskedAbout() {
        val run = add("Run"); val water = add("Drink water", TrackingMode.COUNT, 8.0, "glasses")
        says("I went for a run yesterday and drank two glasses of water")
        saved("check_habit", call("check_habit", "habit" to run))
        assertTrue(call("add_count", "habit" to water, "amount" to 2).getString("error").contains("which day"))
        assertEquals(listOf("yesterday 1.0"), days())
        says("Yesterday")
        saved("add_count", call("add_count", "habit" to water, "amount" to 2))
        assertEquals(listOf("yesterday 1.0", "yesterday 2.0"), days().sorted())
    }

    @Test fun aWholeRoutineYesterdayLeavesTodaysStepsAlone() {
        val id = add("Morning routine", steps = listOf("Make bed", "Stretch"))
        says("I finished my morning routine yesterday")
        saved("check_habit", call("check_habit", "habit" to id))
        assertEquals(1, days().size); assertTrue("${days()}", days().single().startsWith("yesterday"))
        assertTrue(runBlocking { voiceSteps(id) }.none { it })
        says("Undo that"); saved("undo", call("undo"))
        assertTrue(days().isEmpty())
    }
    private suspend fun voiceSteps(id: String) = com.chiraglabs.meru.data.decodeSteps(db.habitDao().getById(id.drop(1).toLong())!!.stepsJson, forDay = at(today)).map { it.done }

    @Test fun whatCannotGoOnThatDayIsRefusedNotPutOnToday() {
        val routine = add("Morning routine", steps = listOf("Make bed", "Stretch")); val new = add("Yoga", made = today); val run = add("Run")
        says("I stretched yesterday")
        assertTrue(call("tick_step", "habit" to routine, "step" to "Stretch").getString("error").contains("yesterday"))
        says("I did yoga yesterday")
        assertTrue(call("check_habit", "habit" to new).getString("error").contains("today"))
        says("I went for a run two days ago")
        assertTrue(call("check_habit", "habit" to run).getString("error").contains("yesterday"))
        says("Create a swimming habit, I swam yesterday")
        assertTrue(call("add_habit", "title" to "Swimming", "kind" to "check", "done_today" to 1).getString("error").contains("done_today"))
        assertTrue("${days()}", days().isEmpty())
        assertTrue(runBlocking { voiceSteps(routine) }.none { it })
    }
}
