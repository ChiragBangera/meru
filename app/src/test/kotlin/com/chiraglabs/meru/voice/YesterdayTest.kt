package com.chiraglabs.meru.voice

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.CountBehavior
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitStep
import com.chiraglabs.meru.data.PlanKind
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

/** What they did yesterday or last night is saved on that day, or not at all. The voice sends the day; their words have to back it. */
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

    private fun add(name: String, mode: TrackingMode = TrackingMode.DONE, target: Double = 1.0, unit: String = "", steps: List<String> = emptyList(), made: LocalDate = today.minusDays(9), total: Boolean = false, planned: Int? = null) = "h" + runBlocking {
        db.habitDao().insertNew(HabitEntity(title = name, planKind = (if (planned == null) PlanKind.ANYTIME else PlanKind.CLOCK).ordinal, planMinute = planned, trackingMode = mode.ordinal, target = target, unit = unit, stepsJson = encodeSteps(steps.map { HabitStep(it) }),
            countBehavior = if (total) CountBehavior.ACCUMULATING.ordinal else CountBehavior.TARGETED.ordinal, createdAt = at(made, 9)))
    }
    private fun says(words: String) { heard += words }
    private val onYesterday = "date" to yesterday.toString()
    private val onToday = "date" to today.toString()
    /** Nothing was saved, and the voice hears which days it can send. */
    private fun needsADay(r: JSONObject) {
        val e = r.optString("error")
        assertTrue(r.toString(), e.contains(yesterday.toString()) && e.contains(today.toString()))
    }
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

    // ---------------------------------------------------------------- the day the voice sends

    @Test fun anotherDayInTheirWordsNeedsADate() {
        val run = add("Run"); val water = add("Drink water", TrackingMode.COUNT, 8.0, "glasses"); val read = add("Read", TrackingMode.MINUTES, 20.0); add("Dinner")
        says("I went for a run yesterday"); needsADay(call("check_habit", "habit" to run))
        says("I drank two glasses last night"); needsADay(call("add_count", "habit" to water, "amount" to 2))
        says("I read twenty minutes yesterday"); needsADay(call("log_minutes", "habit" to read, "minutes" to 20))
        says("I had dinner at nine last night"); needsADay(call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00"))
        says("I went for a run on Monday"); needsADay(call("check_habit", "habit" to run))
        says("Untick my run from yesterday"); needsADay(call("check_habit", "habit" to run, "done" to false))
        assertTrue(days().isEmpty() && entries().isEmpty())
    }

    /** "Yesterday" about something else in the sentence is the voice's to understand, not a rule's. */
    @Test fun yesterdayAboutSomethingElseIsToday() {
        val workout = add("Workout"); val read = add("Read", TrackingMode.MINUTES, 20.0)
        says("I did the workout I missed yesterday")
        needsADay(call("check_habit", "habit" to workout))
        saved("check_habit", call("check_habit", "habit" to workout, onToday))
        says("I read twenty minutes of the book I bought yesterday")
        needsADay(call("log_minutes", "habit" to read, "minutes" to 20))
        saved("log_minutes", call("log_minutes", "habit" to read, "minutes" to 20, onToday))
        assertEquals(listOf("today 1.0", "today 20.0"), days().sorted())
    }

    @Test fun aDateNeedsTheirWords() {
        val run = add("Run"); add("Dinner")
        says("I went for a run")
        assertTrue(call("check_habit", "habit" to run, onYesterday).has("error"))
        says("I had dinner at nine")
        assertTrue(call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", onYesterday).has("error"))
        says("I went for a run yesterday")
        for (wrong in listOf(today.minusDays(2), today.plusDays(1))) assertTrue(call("check_habit", "habit" to run, "date" to wrong.toString()).has("error"))
        assertTrue(call("check_habit", "habit" to run, "date" to "yesterday").getString("error").contains("YYYY-MM-DD"))
        assertTrue(days().isEmpty() && entries().isEmpty())
        // As Gemini often sends a day.
        saved("check_habit", call("check_habit", "habit" to run, "date" to "${yesterday}T21:00:00Z"))
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun aQuestionAboutYesterdayDoesNotMoveTheAnswer() {
        val id = add("Meditate")
        says("Did I meditate yesterday?")
        says("Okay, mark it done")
        saved("check_habit", call("check_habit", "habit" to id))
        assertEquals(listOf("today 1.0"), days())
    }

    @Test fun yesterdayByItsName() {
        val run = add("Run")
        says("I went for a run on Tuesday")
        saved("check_habit", call("check_habit", "habit" to run, onYesterday))
        says("I went for a run on Monday")
        assertTrue(call("check_habit", "habit" to run, onYesterday).has("error"))
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun aHabitNamedAfterTodayNeedsNoDate() {
        val id = add("Wednesday review")
        says("I did my Wednesday review")
        saved("check_habit", call("check_habit", "habit" to id))
        assertEquals(listOf("today 1.0"), days())
    }

    // ---------------------------------------------------------------- last night, in the day log

    @Test fun dinnerLastNightIsNotDinnerNow() {
        add("Dinner")
        says("I had dinner last night")
        val r = call("log", "kind" to "meal", "label" to "dinner", onYesterday)
        assertTrue(r.toString(), r.optBoolean("needs_answer") && r.getString("say").contains("What time"))
        assertTrue(days().isEmpty() && entries().isEmpty())
        says("Around nine")
        assertTrue(saved("log", call("log", "kind" to "reply", "at" to "09:00")).contains("yesterday"))
        assertEquals(at(yesterday, 21), entries().single().at)
        assertEquals(listOf("yesterday 1.0"), days())
    }

    /** "What time yesterday?" "No, I had it today": the answer changes the day. */
    @Test fun anAnswerThatSaysTodayIsNotPutOnYesterday() {
        add("Lunch")
        clock = at(today, 14, 0)
        says("I had lunch yesterday")
        assertTrue(call("log", "kind" to "meal", "label" to "lunch", onYesterday).optBoolean("needs_answer"))
        says("No, I had it today at one")
        needsADay(call("log", "kind" to "reply", "at" to "13:00"))
        assertTrue(days().isEmpty() && entries().isEmpty())
        saved("log", call("log", "kind" to "reply", "at" to "13:00", onToday))
        assertEquals(at(today, 13), entries().single().at)
        assertEquals(listOf("today 1.0"), days())
    }

    @Test fun theDaySentWithAnAnswerIsKeptWithoutANewTime() {
        add("Dinner"); add("Lunch")
        clock = at(today, 14, 0)
        says("I had dinner last night")
        assertTrue(call("log", "kind" to "meal", "label" to "dinner", onYesterday).optBoolean("needs_answer"))
        says("Sorry, I meant today")
        assertTrue(!saved("log", call("log", "kind" to "reply", onToday)).contains("yesterday"))
        assertEquals(clock, entries().single().at)

        says("I had a pizza at one")
        assertTrue(call("log", "kind" to "meal", "what" to "pizza", "at" to "13:00").optBoolean("needs_answer"))
        says("Lunch, yesterday")
        assertTrue(saved("log", call("log", "kind" to "reply", "label" to "lunch", onYesterday)).contains("yesterday"))
        assertEquals(at(yesterday, 13), entries().single { it.label == "lunch" }.at)
    }

    @Test fun lastNightAnswersATimeThatIsLaterThanNow() {
        add("Dinner")
        clock = at(today, 10, 0)
        says("I had dinner at nine")
        assertTrue(call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00").optBoolean("needs_answer"))
        says("Last night")
        saved("log", call("log", "kind" to "reply", onYesterday))
        assertEquals(at(yesterday, 21), entries().single().at)
    }

    /** Something else was done by voice in between, so only the saved entry knows about the dinner. */
    @Test fun yesterdaysEntryIsPutRightNotRepeated() {
        for (habit in listOf(false, true)) {
            if (habit) add("Dinner")
            says("I had dinner at nine last night")
            saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", onYesterday))
            val task = if (habit) "Call the bank" else "Buy milk"
            says("Add a task: $task"); saved("add_task", call("add_task", "title" to task))
            says("Change the time of yesterday's dinner to eight")
            saved("log", call("log", "kind" to "meal", "label" to "dinner", "choice" to "correct", "at" to "20:00", onYesterday))
            assertEquals(at(yesterday, 20), entries().single().at)
            says("Actually yesterday's dinner was pasta")
            saved("log", call("log", "kind" to "meal", "label" to "dinner", "choice" to "correct", "what" to "pasta", onYesterday))
            assertEquals("pasta", entries().single().what)
            assertEquals(at(yesterday, 20), entries().single().at)
            runBlocking { db.dayLogDao().getAll().forEach { db.dayLogDao().delete(it.id) } }
        }
    }

    @Test fun theTimeCanComeBackAsAMealWithItsDay() {
        val id = add("Dinner")
        says("I had dal for dinner yesterday")
        assertTrue(call("check_habit", "habit" to id, "what" to "dal", onYesterday).optBoolean("needs_answer"))
        says("At nine")
        // As a meal it could be another one, so the voice says which day it means.
        needsADay(call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00"))
        saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", onYesterday))
        assertEquals(at(yesterday, 21), entries().single().at)
        assertEquals("dal", entries().single().what)
    }

    @Test fun theVoiceMayHaveAskedForTheTimeItself() {
        add("Dinner")
        clock = at(today, 22, 10)
        says("I had dinner last night")
        says("At nine")
        // They said no meal this time, so the voice doesn't get to name it.
        assertTrue(call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", onYesterday).optBoolean("needs_answer"))
        says("Dinner")
        saved("log", call("log", "kind" to "reply", "label" to "dinner"))
        assertEquals(at(yesterday, 21), entries().single().at)
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun theNextMealIsNotOnTheDayOfTheLast() {
        add("Dinner"); add("Breakfast"); add("Lunch")
        clock = at(today, 14, 0)
        says("I had dinner at nine last night")
        saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", onYesterday))
        says("Breakfast at eight")
        assertTrue(!saved("log", call("log", "kind" to "meal", "label" to "breakfast", "at" to "08:00")).contains("yesterday"))
        assertEquals(listOf(at(yesterday, 21), at(today, 8)), entries().map { it.at }.sorted())
        // Also with a question about last night still open.
        for (kind in listOf("meal", "reply")) {
            says("I had dinner last night")
            assertTrue(call("log", "kind" to "meal", "label" to "dinner", onYesterday).optBoolean("needs_answer"))
            says("Lunch at one")
            saved("log", call("log", "kind" to kind, "label" to "lunch", "at" to "13:00"))
            assertEquals(kind, at(today, 13), entries().maxOf { it.at })
            says("Undo that"); saved("undo", call("undo"))
        }
    }

    @Test fun lastNightAtATime() {
        add("Dinner"); add("Snack")
        says("I had dinner at 9 last night")
        assertTrue(saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", onYesterday)).contains("yesterday"))
        says("I had a snack at 1 last night")
        // One in the morning yesterday was the night before.
        assertTrue(call("log", "kind" to "snack", "at" to "01:00", onYesterday).getString("error").contains(today.toString()))
        saved("log", call("log", "kind" to "snack", "at" to "01:00", onToday))
        assertEquals(listOf(at(yesterday, 21), at(today, 1)), entries().map { it.at }.sorted())
        assertEquals(listOf("today 1.0", "yesterday 1.0"), days().sorted())
        says("Undo that"); saved("undo", call("undo"))
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun theSmallHoursAfterAQuestionAreTodays() {
        add("Snack")
        says("I had a snack last night")
        assertTrue(call("log", "kind" to "snack", onYesterday).optBoolean("needs_answer"))
        says("Around one")
        assertTrue(call("log", "kind" to "reply", "at" to "01:00").has("error"))
        saved("log", call("log", "kind" to "snack", "at" to "01:00", onToday))
        assertEquals(at(today, 1), entries().single().at)
    }

    @Test fun afterMidnightLastNightIsTheDayJustOver() {
        add("Dinner")
        clock = at(today, 0, 40)
        says("I had dinner at 8 last night")
        saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "20:00", onYesterday))
        assertEquals(at(yesterday, 20), entries().single().at)
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun sleepLastNightNeedsItsTime() {
        clock = at(today, 7, 30)
        says("I slept well last night")
        assertTrue(call("log", "kind" to "sleep", onYesterday).optBoolean("needs_answer"))
        assertTrue(entries().isEmpty())
        says("I went to bed at 11 last night")
        saved("log", call("log", "kind" to "sleep", "at" to "23:00", onYesterday))
        assertEquals(at(yesterday, 23), entries().single().at)
        says("I went to bed at half past twelve last night")
        assertTrue(call("log", "kind" to "sleep", "at" to "00:30", onYesterday).has("error"))
        saved("log", call("log", "kind" to "sleep", "at" to "00:30", onToday))
        assertEquals(at(today, 0, 30), entries().maxOf { it.at })
    }

    @Test fun wakingUpIsThisMorning() {
        clock = at(today, 7, 30)
        for (words in listOf("Last night I went to bed at eleven and woke up at seven", "I went to bed at 11 last night and woke up at 7")) {
            says(words)
            saved("log", call("log", "kind" to "sleep", "at" to "23:00", onYesterday))
            saved("log", call("log", "kind" to "wake", "at" to "07:00", "said" to "woke up at seven"))
            assertEquals(words, listOf(at(yesterday, 23), at(today, 7)), entries().map { it.at }.sorted())
            says("Undo that"); saved("undo", call("undo"))
            says("Undo that as well"); saved("undo", call("undo"))
        }
        says("Last night I went to bed at eleven and woke up at seven")
        assertTrue("seven yesterday morning was before that night", call("log", "kind" to "wake", "at" to "07:00", onYesterday).has("error"))
        says("Yesterday I woke up at six")
        needsADay(call("log", "kind" to "wake", "at" to "06:00"))
        saved("log", call("log", "kind" to "wake", "at" to "06:00", onYesterday))
        assertEquals(at(yesterday, 6), entries().single().at)
    }

    @Test fun twoMealsOnTwoDaysEachKeepTheirOwn() {
        add("Dinner"); add("Breakfast"); add("Lunch")
        says("I had dinner at 9 last night and breakfast at 8 today")
        saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", onYesterday))
        saved("log", call("log", "kind" to "meal", "label" to "breakfast", "at" to "08:00", onToday))
        assertEquals(listOf(at(yesterday, 21), at(today, 8)), entries().map { it.at }.sorted())
        clock = at(today, 14, 0)
        says("I had lunch at one yesterday and at one today")
        saved("log", call("log", "kind" to "meal", "label" to "lunch", "at" to "13:00", onYesterday))
        saved("log", call("log", "kind" to "meal", "label" to "lunch", "at" to "13:00", onToday))
        assertEquals(listOf(at(yesterday, 13), at(today, 13)), entries().filter { it.label == "lunch" }.map { it.at }.sorted())
    }

    @Test fun dinnerSavedNowMovesToLastNightWhenTheyPutItRight() {
        add("Dinner")
        says("I had dinner"); saved("log", call("log", "kind" to "meal", "label" to "dinner"))
        says("Actually that was last night at nine")
        assertTrue(call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", onYesterday).getString("error").contains("Undo it"))
        saved("undo", call("undo"))
        saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", onYesterday))
        assertEquals(listOf("yesterday 1.0"), days())
        assertEquals(at(yesterday, 21), entries().single().at)
    }

    @Test fun aPlainReportKeepsTheDayTheVoiceSent() {
        add("Dinner")
        says("Did you save anything for yesterday?")
        says("I had dinner")
        assertTrue(call("log", "kind" to "meal", "label" to "dinner", onYesterday).optBoolean("needs_answer"))
        assertTrue(entries().isEmpty())
    }

    @Test fun choosingTheHabitKeepsTheDay() {
        add("Dinner"); val other = add("Dinner at home")
        runBlocking { db.habitDao().upsert(db.habitDao().getById(other.drop(1).toLong())!!.copy(logActivity = "dinner")) }
        clock = at(today, 22, 10)
        says("I had dinner at nine last night")
        assertTrue(call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", onYesterday).optBoolean("needs_answer"))
        says("The first one, at nine")
        saved("log", call("log", "kind" to "reply", "which" to 1, "at" to "21:00"))
        assertEquals(at(yesterday, 21), entries().single().at)
    }

    @Test fun anOlderMealIsRefused() {
        says("I had dinner at 9 two days ago")
        for (date in listOf(null, today.minusDays(2), yesterday)) {
            assertTrue(call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", *listOfNotNull(date?.let { "date" to it.toString() }).toTypedArray()).has("error"))
        }
        assertTrue(entries().isEmpty())
    }

    @Test fun yesterdaysLeftoversAreEatenToday() {
        add("Lunch")
        says("I had yesterday's leftovers for lunch")
        saved("log", call("log", "kind" to "meal", "label" to "lunch", onToday))
        assertEquals(listOf("today 1.0"), days())
    }

    // ---------------------------------------------------------------- yesterday, on habits

    @Test fun aHabitDoneYesterdayIsTickedYesterday() {
        val run = add("Run")
        says("I went for a run yesterday")
        assertTrue(saved("check_habit", call("check_habit", "habit" to run, onYesterday)).contains("yesterday"))
        assertEquals(listOf("yesterday 1.0"), days())
        says("I went for a run yesterday")
        clock += 60_000
        assertEquals("Run was already done yesterday. Nothing changed.", call("check_habit", "habit" to run, onYesterday).getString("say"))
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
        assertTrue(saved("check_habit", call("check_habit", "habit" to run, "at" to "19:00", onYesterday)).contains("yesterday at 19:00"))
        assertEquals(at(yesterday, 19), sessions().single().startedAt)
    }

    @Test fun aTickCanBeTakenOffYesterday() {
        val run = add("Run")
        says("I went for a run yesterday"); saved("check_habit", call("check_habit", "habit" to run, onYesterday))
        says("I went for a run"); saved("check_habit", call("check_habit", "habit" to run))
        says("Untick my run from yesterday")
        assertTrue(saved("check_habit", call("check_habit", "habit" to run, "done" to false, onYesterday)).contains("yesterday"))
        assertEquals(listOf("today 1.0"), days())
        says("Undo that"); saved("undo", call("undo"))
        assertEquals(listOf("today 1.0", "yesterday 1.0"), days().sorted())
    }

    @Test fun countsAndMinutesGoOnYesterday() {
        val water = add("Drink water", TrackingMode.COUNT, 8.0, "glasses"); val read = add("Read", TrackingMode.MINUTES, 20.0)
        says("I drank two glasses yesterday")
        assertEquals("Drink water: 2 of 8 glasses yesterday.", saved("add_count", call("add_count", "habit" to water, "amount" to 2, onYesterday)))
        says("I read for twenty minutes yesterday")
        assertEquals("Read: 20 of 20 minutes yesterday, done that day.", saved("log_minutes", call("log_minutes", "habit" to read, "minutes" to 20, onYesterday)))
        assertEquals(listOf("yesterday 2.0", "yesterday 20.0"), days().sorted())
        says("Undo that"); saved("undo", call("undo"))
        says("Undo that again"); saved("undo", call("undo"))
        assertTrue("${days()}", days().isEmpty())
    }

    @Test fun aRunningTotalGoesOnYesterday() {
        val km = add("Kilometres", TrackingMode.COUNT, 1.0, "km", total = true)
        says("I did five kilometres yesterday")
        assertTrue(saved("add_count", call("add_count", "habit" to km, "amount" to 5, onYesterday)).contains("yesterday"))
        assertEquals(at(yesterday), runBlocking { repo.countEvents.first() }.single().day)
    }

    @Test fun aDrinkYouCountGoesOnYesterdayHoweverItIsFiled() {
        add("Drink water", TrackingMode.COUNT, 8.0, "glasses")
        says("I drank two glasses of water last night")
        saved("log", call("log", "kind" to "drink", "what" to "two glasses of water", onYesterday))
        assertEquals(listOf("yesterday 2.0"), days())
        assertTrue(entries().isEmpty())
    }

    @Test fun theDayStaysThroughAShortAnswer() {
        val read = add("Read", TrackingMode.MINUTES, 20.0)
        says("I read yesterday")
        says("Thirty minutes")
        saved("log_minutes", call("log_minutes", "habit" to read, "minutes" to 30, "said" to "read thirty minutes", onYesterday))
        assertEquals(listOf("yesterday 30.0"), days())
        // A sentence of its own is about today again.
        says("I read for ten minutes")
        saved("log_minutes", call("log_minutes", "habit" to read, "minutes" to 10))
        assertEquals(listOf("today 10.0", "yesterday 30.0"), days().sorted())
    }

    @Test fun oneMoreIsForTheDayOfTheLast() {
        val water = add("Drink water", TrackingMode.COUNT, 8.0, "glasses"); add("Run")
        says("I drank a glass of water yesterday"); saved("add_count", call("add_count", "habit" to water, "amount" to 1, onYesterday))
        says("One more"); saved("add_count", call("add_count", "habit" to water, "amount" to 1, onYesterday))
        assertEquals(listOf("yesterday 2.0"), days())
        says("I drank a glass of water"); saved("add_count", call("add_count", "habit" to water, "amount" to 1))
        says("I went for a run yesterday")
        says("One more"); saved("add_count", call("add_count", "habit" to water, "amount" to 1))
        assertEquals(listOf("today 2.0", "yesterday 2.0"), days().sorted())
    }

    @Test fun oneGlassOnEachDay() {
        val water = add("Drink water", TrackingMode.COUNT, 8.0, "glasses")
        says("I drank a glass of water yesterday and a glass today")
        needsADay(call("add_count", "habit" to water, "amount" to 1))
        saved("add_count", call("add_count", "habit" to water, "amount" to 1, onYesterday))
        saved("add_count", call("add_count", "habit" to water, "amount" to 1, onToday))
        assertEquals(listOf("today 1.0", "yesterday 1.0"), days().sorted())
    }

    @Test fun anotherThingInTheSentenceIsAskedAbout() {
        val run = add("Run"); val water = add("Drink water", TrackingMode.COUNT, 8.0, "glasses")
        says("I went for a run yesterday and drank two glasses of water")
        saved("check_habit", call("check_habit", "habit" to run, onYesterday))
        needsADay(call("add_count", "habit" to water, "amount" to 2))
        assertEquals(listOf("yesterday 1.0"), days())
        says("Yesterday")
        saved("add_count", call("add_count", "habit" to water, "amount" to 2, onYesterday))
        assertEquals(listOf("yesterday 1.0", "yesterday 2.0"), days().sorted())
    }

    @Test fun aWholeRoutineYesterdayLeavesTodaysStepsAlone() {
        val id = add("Morning routine", steps = listOf("Make bed", "Stretch"))
        says("I finished my morning routine yesterday")
        saved("check_habit", call("check_habit", "habit" to id, onYesterday))
        assertEquals(1, days().size); assertTrue("${days()}", days().single().startsWith("yesterday"))
        assertTrue(runBlocking { voiceSteps(id) }.none { it })
        says("Undo that"); saved("undo", call("undo"))
        assertTrue(days().isEmpty())
    }
    private suspend fun voiceSteps(id: String) = com.chiraglabs.meru.data.decodeSteps(db.habitDao().getById(id.drop(1).toLong())!!.stepsJson, forDay = at(today)).map { it.done }

    @Test fun whatCannotGoOnThatDayIsRefusedNotPutOnToday() {
        val routine = add("Morning routine", steps = listOf("Make bed", "Stretch")); val new = add("Yoga", made = today); val run = add("Run")
        says("I stretched yesterday")
        for (date in listOf(emptyArray(), arrayOf<Pair<String, Any>>(onYesterday))) assertTrue(call("tick_step", "habit" to routine, "step" to "Stretch", *date).has("error"))
        assertTrue(runBlocking { voiceSteps(routine) }.none { it })
        says("I did yoga yesterday")
        assertTrue(call("check_habit", "habit" to new, onYesterday).getString("error").contains("today"))
        says("I went for a run two days ago")
        assertTrue(call("check_habit", "habit" to run, "date" to today.minusDays(2).toString()).getString("error").contains("yesterday"))
        says("Create a swimming habit, I swam yesterday")
        assertTrue(call("add_habit", "title" to "Swimming", "kind" to "check", "done_today" to 1).getString("error").contains("done_today"))
        says("I cycled yesterday"); says("Create a cycling habit")
        assertTrue(call("add_habit", "title" to "Cycling", "kind" to "check", "done_today" to 1).getString("error").contains("done_today"))
        assertTrue("${days()}", days().isEmpty())
        assertTrue(runBlocking { voiceSteps(routine) }.none { it })
        // The stretch they skipped yesterday, done today.
        says("I did the stretch I skipped yesterday")
        saved("tick_step", call("tick_step", "habit" to routine, "step" to "Stretch", onToday))
        assertEquals(1, runBlocking { voiceSteps(routine) }.count { it })
    }

    /** One "undo that" takes back one thing, also when that one can't be undone any more. */
    @Test fun anUndoThatFailsDoesNotReachWhatCameBefore() {
        clock = at(today, 14, 0)
        says("Add a task to call the bank"); saved("add_task", call("add_task", "title" to "Call the bank"))
        says("I had lunch at 1"); saved("log", call("log", "kind" to "meal", "label" to "lunch", "at" to "13:00"))
        runBlocking { db.dayLogDao().update(entries().single().copy(what = "soup")) }
        fun tasks() = runBlocking { db.taskDao().observeAll().first() }.count { it.title == "Call the bank" }
        says("Undo that")
        val no = call("undo").getString("error")
        assertTrue(no, no.contains("only if they ask"))
        assertTrue(call("undo").has("error"))
        assertEquals(1, tasks())
        says("Undo again"); saved("undo", call("undo"))
        assertEquals(0, tasks())
    }

    // ---------------------------------------------------------------- after midnight, no day named

    @Test fun dinnerAtOneIsYesterdaysDinner() {
        add("Dinner", planned = 20 * 60)
        clock = at(today, 1, 5)
        says("I just had dinner")
        val said = saved("log", call("log", "kind" to "meal", "label" to "dinner"))
        assertTrue(said, said.contains("Dinner checked off for yesterday, at 01:05"))
        assertEquals("the real time", clock, sessions().single().startedAt)
        assertEquals(clock, entries().single().at)
        assertEquals(listOf("yesterday 1.0"), days())
        says("I had dinner"); clock += 600_000L
        assertTrue(!Brain.changed("log", call("log", "kind" to "meal", "label" to "dinner")))
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun saidTheNextDayWithItsTimeItIsStillYesterdays() {
        val dinner = add("Dinner", planned = 20 * 60)
        clock = at(today, 22, 0)
        says("I had dinner at 1 am")
        assertTrue(saved("check_habit", call("check_habit", "habit" to dinner, "at" to "01:00")).contains("for yesterday, at 01:00"))
        assertEquals(at(today, 1), sessions().single().startedAt)
        says("Now I've had dinner")
        saved("log", call("log", "kind" to "meal", "label" to "dinner"))
        assertEquals(listOf("today 1.0", "yesterday 1.0"), days().sorted())
    }

    @Test fun theDayTheySayWins() {
        val run = add("Evening run", planned = 20 * 60)
        clock = at(today, 1, 0)
        says("Tick off my evening run for today")
        saved("check_habit", call("check_habit", "habit" to run, onToday))
        assertEquals(listOf("today 1.0"), days())
    }

    @Test fun aDayOnlyTheVoiceSentDoesNot() {
        val run = add("Evening run", planned = 20 * 60)
        clock = at(today, 1, 0)
        says("I did my evening run tonight")
        assertTrue(saved("check_habit", call("check_habit", "habit" to run, onToday)).contains("for yesterday"))
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun lastNightAtOneIsKeptOnTheNight() {
        val run = add("Evening run", planned = 20 * 60); val dawn = add("Workout", planned = 6 * 60)
        says("I went for my evening run last night at one")
        assertTrue(saved("check_habit", call("check_habit", "habit" to run, onYesterday, "at" to "01:00")).contains("for yesterday, at 01:00"))
        assertEquals(at(today, 1), sessions().single().startedAt)
        assertEquals(listOf("yesterday 1.0"), days())
        says("I did my workout last night at one")
        assertTrue(call("check_habit", "habit" to dawn, onYesterday, "at" to "01:00").has("error"))
    }

    @Test fun anEveningTimeSaidAfterMidnightIsTheEveningJustOver() {
        val run = add("Evening run", planned = 20 * 60)
        clock = at(today, 0, 40)
        says("I did my evening run at nine")
        saved("check_habit", call("check_habit", "habit" to run, "at" to "21:00"))
        assertEquals(at(yesterday, 21), sessions().single().startedAt)
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun amountsAndRoutinesFollowTheSameRule() {
        val read = add("Read", TrackingMode.MINUTES, 20.0, planned = 21 * 60); val pages = add("Pages", TrackingMode.COUNT, 10.0, "pages", planned = 21 * 60)
        val down = add("Wind down", steps = listOf("Lights", "Tea"), planned = 22 * 60)
        clock = at(today, 0, 30)
        says("I read for twenty minutes"); assertTrue(saved("log_minutes", call("log_minutes", "habit" to read, "minutes" to 20)).contains("yesterday"))
        says("I read four pages"); assertTrue(saved("add_count", call("add_count", "habit" to pages, "amount" to 4)).contains("yesterday"))
        says("I dimmed the lights"); assertTrue(saved("tick_step", call("tick_step", "habit" to down, "step" to "Lights")).contains("yesterday"))
        says("I finished my wind down"); assertTrue(saved("check_habit", call("check_habit", "habit" to down)).contains("yesterday"))
        assertEquals(listOf("yesterday 1.0", "yesterday 20.0", "yesterday 4.0"), days().sorted())
        says("Undo that"); saved("undo", call("undo"))
        assertEquals("the lights stay ticked", listOf("yesterday 0.5", "yesterday 20.0", "yesterday 4.0"), days().sorted())
    }

    @Test fun justLogItOpensTheNightsHabitAgain() {
        add("Dinner", planned = 20 * 60)
        clock = at(today, 1, 5)
        says("I just had dinner"); saved("log", call("log", "kind" to "meal", "label" to "dinner"))
        says("No, just log it"); saved("log", call("log", "kind" to "reply", "choice" to "log"))
        assertTrue(days().isEmpty())
        assertEquals(clock, entries().single().at)
    }

    @Test fun aCheckFromTheNightCanBeCorrectedAndCleared() {
        val run = add("Evening run", planned = 20 * 60)
        clock = at(today, 1, 0)
        says("I did my evening run"); saved("check_habit", call("check_habit", "habit" to run))
        says("Actually my evening run was at 12:30"); saved("check_habit", call("check_habit", "habit" to run, "at" to "00:30"))
        assertEquals(at(today, 0, 30), sessions().single().startedAt)
        says("Uncheck my evening run"); saved("check_habit", call("check_habit", "habit" to run, "done" to false))
        assertTrue(days().isEmpty())
    }

    /** The row says it was written just before now, as it does on a phone. */
    private fun writtenNow() = runBlocking {
        db.habitDao().observeAllCompletions().first().forEach { db.habitDao().upsertCompletion(it.copy(createdAt = clock - 60_000L)) }
    }

    @Test fun anEveningTimeSavedAfterMidnightIsKnownOnTheNextWords() {
        val read = add("Read", planned = 21 * 60 + 30)
        clock = at(today, 0, 40)
        says("I read at eleven"); saved("check_habit", call("check_habit", "habit" to read, "at" to "23:00")); writtenNow()
        val again = call("check_habit", "habit" to read, "at" to "23:00")
        assertTrue(again.toString(), !again.has("error") && !Brain.changed("check_habit", again))
        says("Actually my read was at a quarter past midnight"); saved("check_habit", call("check_habit", "habit" to read, "at" to "00:15"))
        assertEquals(at(today, 0, 15), sessions().single().startedAt)
        says("Uncheck my read"); saved("check_habit", call("check_habit", "habit" to read, "done" to false))
        assertTrue(days().isEmpty())
    }

    @Test fun aTimeAddedToAMealAfterMidnightIsTheEveningJustOver() {
        add("Dinner", planned = 20 * 60)
        clock = at(today, 0, 30)
        says("I had dinner"); saved("log", call("log", "kind" to "meal", "label" to "dinner")); writtenNow()
        says("It was at eleven pm"); saved("log", call("log", "kind" to "reply", "at" to "23:00"))
        assertEquals(at(yesterday, 23), entries().single().at)
        assertEquals(at(yesterday, 23), sessions().single().startedAt)
        says("It was at a quarter past midnight"); saved("log", call("log", "kind" to "reply", "at" to "00:15"))
        assertEquals(at(today, 0, 15), entries().single().at)
        says("Actually it was at nine"); saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", "choice" to "correct"))
        assertEquals(at(yesterday, 21), entries().single().at)
        says("Actually it was at a quarter past midnight"); saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "00:15", "choice" to "correct"))
        assertEquals(at(today, 0, 15), entries().single().at)
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun theDayNamedBeforeTheQuestionIsKept() {
        add("Dinner", planned = 20 * 60)
        says("I had dinner yesterday"); call("log", "kind" to "meal", "label" to "dinner", onYesterday)
        says("Half past midnight"); saved("log", call("log", "kind" to "reply", "at" to "00:30"))
        assertEquals(at(yesterday, 0, 30), entries().single().at)
        assertEquals(listOf("yesterday 1.0"), days())
    }

    @Test fun theEveningsMealIsTickedAfterMidnightNotLoggedTwice() {
        add("Dinner", planned = 20 * 60)
        clock = at(yesterday, 20, 0)
        says("Just log dinner"); saved("log", call("log", "kind" to "meal", "label" to "dinner", "choice" to "log"))
        clock = at(today, 0, 30)
        says("Mark dinner done"); saved("log", call("log", "kind" to "meal", "label" to "dinner"))
        assertEquals(1, entries().size)
        assertEquals(at(yesterday, 20), sessions().single().startedAt)
        assertEquals(1, runBlocking { db.habitDao().observeAllCompletions().first() }.size)
    }

    // ---------------------------------------------------------------- one night after another

    @Test fun aSecondLateNightIsItsOwnDinner() {
        add("Dinner", planned = 20 * 60)
        clock = at(yesterday, 1)
        says("I had dinner"); saved("log", call("log", "kind" to "meal", "label" to "dinner")); writtenNow()
        clock = at(today, 1)
        says("I had dinner"); saved("log", call("log", "kind" to "meal", "label" to "dinner"))
        assertEquals(listOf(at(yesterday, 1), at(today, 1)), entries().map { it.at }.sorted())
        assertEquals(listOf(at(yesterday, 1), at(today, 1)), sessions().map { it.startedAt }.sorted())
        assertEquals(listOf("other 1.0", "yesterday 1.0"), days().sorted())
    }

    @Test fun dinnerTheNextEveningIsNotTheOneFromTheNight() {
        add("Dinner", planned = 20 * 60)
        clock = at(today, 1)
        says("I had dinner"); saved("log", call("log", "kind" to "meal", "label" to "dinner")); writtenNow()
        clock = at(today, 20, 30)
        says("I had dinner"); saved("log", call("log", "kind" to "meal", "label" to "dinner"))
        assertEquals(listOf(at(today, 1), at(today, 20, 30)), entries().map { it.at }.sorted())
        assertEquals(listOf("today 1.0", "yesterday 1.0"), days().sorted())
    }

    @Test fun aMealOnlyLoggedTheNightBeforeIsNotTonights() {
        add("Dinner", planned = 20 * 60)
        clock = at(yesterday, 1)
        says("Just log dinner"); saved("log", call("log", "kind" to "meal", "label" to "dinner", "choice" to "log"))
        clock = at(today, 1)
        says("I had dinner"); saved("log", call("log", "kind" to "meal", "label" to "dinner"))
        assertEquals(listOf(at(yesterday, 1), at(today, 1)), entries().map { it.at }.sorted())
    }

    @Test fun thisMorningSaidBeforeTheQuestionIsToday() {
        val read = add("Read", TrackingMode.MINUTES, 20.0, planned = 21 * 60)
        clock = at(today, 5)
        says("I read this morning"); says("Twenty minutes")
        saved("log_minutes", call("log_minutes", "habit" to read, "minutes" to 20, "said" to "I read twenty minutes"))
        assertEquals(listOf("today 20.0"), days())
    }

    @Test fun aDaySaidAboutSomethingElseBeforeDoesNotCarryOver() {
        add("Run"); val read = add("Read", TrackingMode.MINUTES, 20.0, planned = 21 * 60)
        clock = at(today, 0, 30)
        says("I went for a run today"); says("I read twenty minutes")
        saved("log_minutes", call("log_minutes", "habit" to read, "minutes" to 20))
        assertEquals(listOf("yesterday 20.0"), days())
    }

    @Test fun aStepYesterdayDidNotAskForIsTodaysByVoiceToo() {
        val sunday = LocalDate.of(2026, 12, 13)
        val h = add("Evening routine", steps = listOf("Lights", "Pack bag"), planned = 22 * 60, made = sunday.minusDays(9))
        val id = h.drop(1).toLong()
        runBlocking { db.habitDao().upsert(db.habitDao().getById(id)!!.copy(stepsJson = encodeSteps(listOf(HabitStep("Lights"), HabitStep("Pack bag", weekdaysOnly = true))))) }
        clock = at(sunday.plusDays(1), 0, 30)
        says("I packed my bag for the evening routine"); val say = saved("tick_step", call("tick_step", "habit" to h, "step" to "Pack bag"))
        assertTrue(say, "yesterday" !in say)
        val steps = runBlocking { com.chiraglabs.meru.data.decodeSteps(db.habitDao().getById(id)!!.stepsJson, forDay = at(sunday.plusDays(1))) }
        assertEquals(listOf(false, true), steps.map { it.done })
    }
}
