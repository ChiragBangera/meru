package com.chiraglabs.meru.voice

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.DayLogEntity
import com.chiraglabs.meru.data.DayLogKind
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitStep
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.decodeSteps
import com.chiraglabs.meru.data.encodeSteps
import com.chiraglabs.meru.live.Brain
import com.chiraglabs.meru.live.FakeMeru
import com.chiraglabs.meru.live.MeruPort
import com.chiraglabs.meru.live.Tools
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
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * A clear request is done, once, with no question: voice does what a tap would. Every call goes
 * through the same dispatcher and Room code as a real session.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClearCommandTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val zone = ZoneId.systemDefault()
    /** A Wednesday. */
    private val today = LocalDate.of(2026, 12, 16)
    private var clock = at(today, 11, 15)
    private lateinit var timer: FakeVoiceTimer
    private lateinit var tools: Tools
    private lateinit var voice: VoiceActions
    private val heard = mutableListOf<String>()

    private fun at(day: LocalDate, h: Int, m: Int) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
        timer = FakeVoiceTimer(repo) { clock }
        voice = VoiceActions(repo, db, now = { clock }, zone = zone, timer = timer)
        tools = Tools(object : MeruPort {
            override val label = "Meru"
            override fun brief() = runBlocking { voice.brief() }
            override fun call(name: String, args: JSONObject, heard: List<String>) = runBlocking { voice.call(name, args, heard) }
        }, null, heard = { heard.toList() }, lists = FakeMeru(now = { LocalDateTime.ofInstant(Instant.ofEpochMilli(clock), zone) }, zone = zone))
    }

    @After fun tearDown() = db.close()

    private fun add(name: String, template: HabitEntity = HabitEntity(title = name)): String =
        "h" + runBlocking { db.habitDao().insertNew(template.copy(createdAt = at(today.minusDays(5), 9, 0))) }

    /** The user says [words]; the model answers with one or more calls for them. */
    private fun says(words: String) { heard += words }
    private fun call(tool: String, vararg kv: Pair<String, Any>): JSONObject =
        tools.run(tool, JSONObject().put("said", heard.last()).apply { kv.forEach { (k, v) -> put(k, v) } })

    private fun saved(tool: String, r: JSONObject) {
        assertTrue("asked or failed instead of saving: $r", Brain.changed(tool, r) && !r.has("needs_answer") && !r.has("error"))
    }
    /** Nothing more to do, and nothing to say about it. */
    private fun quiet(tool: String, r: JSONObject) {
        assertTrue(r.toString(), r.optBoolean("ok") && !r.has("needs_answer") && !r.has("error"))
        assertFalse("changed something twice: $r", Brain.changed(tool, r))
    }
    private fun entries() = runBlocking { repo.dayLog.first() }
    private fun ticks() = runBlocking { repo.completions.first() }
    private fun sessions() = runBlocking { repo.effortSessions.first() }

    // ------------------------------------------------------------ meals

    @Test fun aReportedMealTicksItsHabitWithoutAsking() {
        add("Breakfast")
        says("I had breakfast")
        saved("log", call("log", "kind" to "meal", "label" to "breakfast"))
        assertEquals(clock, sessions().single().startedAt)
        assertEquals("breakfast", entries().single().label)
    }

    @Test fun aReportedMealIsTickedAtTheTimeSaid() {
        add("Breakfast")
        says("I had breakfast at 10 30")
        saved("log", call("log", "kind" to "meal", "label" to "breakfast", "at" to "10:30"))
        assertEquals(at(today, 10, 30), sessions().single().startedAt)
        assertEquals(at(today, 10, 30), entries().single().at)
    }

    @Test fun theHabitToolGivesTheSameResultAsTheLogTool() {
        val id = add("Breakfast")
        says("I had breakfast at 10 30")
        saved("check_habit", call("check_habit", "habit" to id, "at" to "10:30"))
        assertEquals(at(today, 10, 30), sessions().single().startedAt)
        assertEquals(1, entries().size)
    }

    @Test fun aSecondCallForTheSameWordsNeitherRepeatsNorComplains() {
        val id = add("Breakfast")
        says("I had breakfast at 10 30")
        saved("log", call("log", "kind" to "meal", "label" to "breakfast", "at" to "10:30"))
        quiet("check_habit", call("check_habit", "habit" to id))
        quiet("log", call("log", "kind" to "meal", "label" to "breakfast", "at" to "10:30"))
        quiet("log", call("log", "kind" to "reply", "choice" to "check"))
        assertEquals(1, ticks().size)
        assertEquals(1, entries().size)
    }

    @Test fun aYesAfterTheSaveIsNotAnError() {
        val id = add("Breakfast")
        says("I had breakfast")
        saved("log", call("log", "kind" to "meal", "label" to "breakfast"))
        says("Yes.")
        quiet("log", call("log", "kind" to "reply", "choice" to "check"))
        quiet("check_habit", call("check_habit", "habit" to id))
        assertEquals(1, ticks().size)
    }

    @Test fun aMealWithNoHabitIsLoggedWithoutAnOffer() {
        says("I had dinner at 9")
        clock = at(today, 22, 10)
        saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00"))
        assertEquals(at(today, 21, 0), entries().single().at)
        assertTrue(ticks().isEmpty())
    }

    @Test fun twoMealsInOneSentenceAreBothSaved() {
        add("Breakfast"); add("Lunch")
        clock = at(today, 14, 0)
        says("I had breakfast at 9 and lunch at 1")
        saved("log", call("log", "kind" to "meal", "label" to "breakfast", "at" to "09:00"))
        saved("log", call("log", "kind" to "meal", "label" to "lunch", "at" to "13:00"))
        assertEquals(2, ticks().size)
        assertEquals(listOf(at(today, 9, 0), at(today, 13, 0)), entries().map { it.at }.sorted())
    }

    @Test fun yesterdaysMealTicksYesterday() {
        add("Dinner")
        says("I had dinner at 9 pm yesterday")
        saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "21:00", "date" to today.minusDays(1).toString()))
        assertEquals(at(today.minusDays(1), 0, 0), ticks().single().day)
        assertEquals(at(today.minusDays(1), 21, 0), entries().single().at)
    }

    @Test fun aMealOnAFewTimesAWeekHabitStillTicksIt() {
        add("Lunch", HabitEntity(title = "Lunch", frequencyMode = FrequencyMode.WEEKLY.ordinal, timesPerWeek = 5))
        says("I had lunch")
        saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        assertEquals(1, ticks().size)
    }

    @Test fun aMealAlreadyLoggedButNotTickedIsLinkedNotRepeated() {
        add("Lunch")
        clock = at(today, 16, 0)
        runBlocking { db.dayLogDao().insert(DayLogEntity(kind = DayLogKind.MEAL.ordinal, label = "lunch", at = at(today, 13, 0), createdAt = at(today, 13, 0))) }
        says("I had lunch")
        saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        assertEquals(at(today, 13, 0), sessions().single().startedAt)
        assertEquals(1, entries().size)
    }

    @Test fun alwaysJustLogIsKeptForNextTime() {
        add("Lunch")
        says("I had lunch")
        saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        says("No, always just log it")
        saved("log", call("log", "kind" to "reply", "choice" to "log"))
        assertTrue("the tick should come off", ticks().isEmpty())
        assertEquals(1, entries().size)
        clock = at(today.plusDays(1), 13, 0)
        says("I had lunch")
        saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        assertTrue(ticks().isEmpty())
        assertEquals(2, entries().size)
    }

    /** "No, just log it" takes back the tick of the meal saved just before, however late it comes. */
    @Test fun justLogItTakesTheTickBackAndKeepsTheMeal() {
        val lunch = add("Lunch"); add("Walk")
        val ways: List<Pair<String, () -> JSONObject>> = listOf(
            "No, just log it" to { call("log", "kind" to "reply", "choice" to "log", "label" to "lunch") },
            "No, just log lunch" to { call("log", "kind" to "meal", "label" to "lunch") },
            "Just log it" to { call("log", "kind" to "meal", "label" to "lunch") },
            "No, just log lunch, don't tick it" to { call("check_habit", "habit" to lunch, "done" to false) },
        )
        for ((words, act) in ways) for (between in listOf("nothing", "time")) {
            clock = at(today, 14, 0)
            says("I had lunch at 1")
            saved("log", call("log", "kind" to "meal", "label" to "lunch", "at" to "13:00"))
            assertEquals(1, ticks().size)
            if (between == "time") clock += 10 * 60_000L
            says(words)
            saved("log", act())
            assertTrue("$words after $between: the tick stayed", ticks().isEmpty())
            assertEquals("$words after $between", at(today, 13, 0), entries().single().at)
            // One undo brings the tick back, the next takes the meal.
            says("Undo that"); saved("undo", call("undo")); assertEquals(1, ticks().size)
            says("Undo that as well"); saved("undo", call("undo"))
            assertTrue(ticks().isEmpty() && entries().isEmpty())
        }
    }

    /** The voice says it is about the meal just saved, in whatever words they put it. */
    @Test fun justLogItInFullerWordsTakesTheTickBack() {
        clock = at(today, 14, 0)
        add("Lunch"); add("Walk")
        for (words in listOf("No, just log it, don't tick the habit", "Don't tick the habit", "Just log it, don't count it")) for (sent in listOf("log", "correct")) {
            says("I had lunch at 1"); saved("log", call("log", "kind" to "meal", "label" to "lunch", "at" to "13:00"))
            says(words)
            // The real Gemini called it a correction of the meal, with its time.
            saved("log", if (sent == "log") call("log", "kind" to "reply", "choice" to "log") else call("log", "kind" to "meal", "choice" to sent, "label" to "lunch", "at" to "13:00", "date" to today.toString()))
            assertTrue("$words $sent", ticks().isEmpty()); assertEquals(1, entries().size)
            says("Undo that"); saved("undo", call("undo"))
            says("Undo that as well"); saved("undo", call("undo"))
        }
        says("I had lunch at 1"); saved("log", call("log", "kind" to "meal", "label" to "lunch", "at" to "13:00"))
        says("Just log my walk, don't tick it"); call("log", "kind" to "reply", "choice" to "log")
        assertEquals("another habit is named", 1, ticks().size)
    }

    /** The wrong tool for the same words: an undo would take the meal away as well. */
    @Test fun justLogItIsNeverAnUndo() {
        add("Lunch")
        says("I had lunch"); saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        says("Just log it"); saved("log", call("undo"))
        assertTrue(ticks().isEmpty())
        assertEquals(1, entries().size)
    }

    /** Lunch keeps its tick when the words, the meal or the food are about something else. */
    @Test fun justLogSomethingElseLeavesTheMealAlone() {
        add("Lunch"); val run = add("Run")
        fun lunch() { says("I had lunch at 1"); saved("log", call("log", "kind" to "meal", "label" to "lunch", "at" to "13:00")) }
        for (wait in listOf(0, 6 * 60)) for (kind in listOf("meal", "reply")) {
            clock = at(today, 14, 0)
            lunch()
            clock += wait * 60_000L
            says("Just log a pizza")
            val r = call("log", "kind" to kind, "label" to "dinner", "what" to "pizza")
            assertTrue(r.toString(), r.optBoolean("needs_answer"))
            assertEquals(1, ticks().size); assertEquals("", entries().single().what)
            if (kind == "meal") {
                says("Dinner"); saved("log", call("log", "kind" to "reply", "label" to "dinner"))
                assertEquals("pizza", entries().single { it.label == "dinner" }.what)
                assertEquals(1, ticks().size)
                says("Undo that"); saved("undo", call("undo"))
            }
            says("Undo that as well"); saved("undo", call("undo"))
            assertTrue(ticks().isEmpty() && entries().isEmpty())
        }
        clock = at(today, 14, 0)
        lunch()
        says("I went for a run"); says("Just log it")
        // The words name no habit, so Meru asks. The question is about the run, and Lunch stays ticked.
        assertTrue(call("check_habit", "habit" to run).getString("error").contains("Run"))
        assertEquals(1, ticks().size)
    }

    @Test fun justLogItInANewConversationIsNotAboutTheOldMeal() {
        add("Lunch")
        says("I had lunch"); saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        runBlocking { voice.newConversation() }
        says("Just log it"); call("log", "kind" to "reply", "choice" to "log")
        assertEquals(1, ticks().size)
    }

    @Test fun aRuleSaidWithAReportKeepsTheReport() {
        val id = add("Lunch")
        clock = at(today, 14, 0)
        for ((words, want) in listOf("Lunch at one, and always just log it" to "log", "I grabbed lunch at one, always check it off" to "check", "I had lunch at one, always just log it" to "log")) {
            says(words)
            saved("log", call("log", "kind" to "meal", "label" to "lunch", "at" to "13:00"))
            assertEquals(words, at(today, 13, 0), entries().single().at)
            assertEquals(words, if (want == "check") 1 else 0, ticks().size)
            assertEquals(words, want, runBlocking { db.habitDao().getById(id.drop(1).toLong()) }!!.liveAction)
            says("Undo that"); saved("undo", call("undo"))
            assertTrue(entries().isEmpty())
        }
    }

    @Test fun aRuleSaidOnItsOwnLogsNoMeal() {
        val id = add("Lunch"); add("Snack")
        fun rule(title: String) = runBlocking { db.habitDao().observeAll().first() }.single { it.title == title }.liveAction
        for ((i, words) in listOf("Always just log lunch", "From now on, only log lunch", "Always just log lunch when I have it").withIndex()) {
            says(words)
            val r = if (i == 1) call("check_habit", "habit" to id) else call("log", "kind" to "meal", "label" to "lunch", "choice" to "log")
            assertTrue(r.toString(), r.getString("say").contains("always just log Lunch"))
            assertEquals(words, "log", rule("Lunch"))
            assertTrue("$words logged a lunch nobody had", entries().isEmpty() && ticks().isEmpty())
            says("Undo that"); saved("undo", call("undo")); assertEquals(null, rule("Lunch"))
        }
        says("Always just log my snacks"); saved("log", call("log", "kind" to "snack"))
        assertEquals("log", rule("Snack"))
        says("Always check off lunch"); saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        assertEquals("check", rule("Lunch"))
        assertTrue(entries().isEmpty() && ticks().isEmpty())
        // No such habit: there is nothing to keep, and still nothing to log.
        says("Always just log dinner")
        val none = call("log", "kind" to "meal", "label" to "dinner")
        assertFalse(none.toString(), Brain.changed("log", none))
        assertTrue(entries().isEmpty())
        // With a report in the same words it is both.
        says("I had lunch, always just log it"); saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        assertEquals("log", rule("Lunch")); assertEquals(1, entries().size); assertTrue(ticks().isEmpty())
    }

    // Silence makes a wrong save worse than a question, so these must come out right on their own.

    @Test fun aBareClockTimeIsReadTheWayTheMealMakesSense() {
        add("Lunch"); add("Dinner")
        clock = at(today, 22, 10)
        says("I had lunch at 1")
        saved("log", call("log", "kind" to "meal", "label" to "lunch", "at" to "01:00"))
        says("I had dinner at 9")
        saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "09:00"))
        assertEquals(listOf(at(today, 13, 0), at(today, 21, 0)), entries().map { it.at }.sorted())
    }

    @Test fun anHourSaidWithAmIsKeptEvenWhenOdd() {
        add("Dinner")
        says("I had dinner at 1 am")
        saved("log", call("log", "kind" to "meal", "label" to "dinner", "at" to "01:00"))
        assertEquals(at(today, 1, 0), entries().single().at)
    }

    @Test fun aSecondCallThatAddsTheTimeMovesItInsteadOfRepeating() {
        add("Breakfast")
        says("I had breakfast at 10 30")
        saved("log", call("log", "kind" to "meal", "label" to "breakfast"))
        call("log", "kind" to "meal", "label" to "breakfast", "at" to "10:30")
        assertEquals(at(today, 10, 30), sessions().single().startedAt)
        assertEquals(at(today, 10, 30), entries().single().at)
    }

    @Test fun aMealIsKeptWhenSomethingElseWasNotDone() {
        add("Lunch"); add("Walk")
        says("I had lunch but haven't done my walk")
        saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        assertEquals("Lunch", sessions().single().habitTitle)
    }

    @Test fun aMealThatWasSkippedIsNotSaved() {
        add("Lunch")
        says("I didn't have lunch")
        call("log", "kind" to "meal", "label" to "lunch")
        assertTrue(entries().isEmpty() && ticks().isEmpty())
    }

    @Test fun aSecondSnackIsLoggedEvenWhenTheHabitIsTicked() {
        add("Snack")
        says("I had a snack")
        saved("log", call("log", "kind" to "snack", "what" to "apple"))
        clock += 3 * 3_600_000L
        says("I had another snack")
        saved("log", call("log", "kind" to "snack", "what" to "nuts"))
        assertEquals(listOf("apple", "nuts"), entries().map { it.what })
        assertEquals(1, ticks().size)
    }

    @Test fun foodSaidAfterTheSaveIsAddedToIt() {
        add("Lunch")
        says("I had lunch")
        saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        says("It was rice and dal")
        saved("log", call("log", "kind" to "reply", "what" to "rice and dal"))
        assertEquals("rice and dal", entries().single().what)
        assertEquals(1, ticks().size)
    }

    @Test fun aNoAfterASaveNeverClaimsNothingWasSaved() {
        add("Lunch")
        says("I had lunch")
        saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        says("No")
        val r = call("log", "kind" to "reply", "choice" to "cancel")
        assertFalse(r.toString(), r.optString("say").contains("Nothing saved"))
        assertEquals(1, ticks().size)
    }

    @Test fun mealsWithStepsAreLoggedAndTheStepsLeftAlone() {
        add("Lunch", HabitEntity(title = "Lunch", stepsJson = encodeSteps(listOf(HabitStep("Eat"), HabitStep("Wash dishes")))))
        says("I had lunch")
        saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        assertTrue(ticks().isEmpty())
        assertEquals(1, entries().size)
    }

    @Test fun aPausedMealHabitIsLeftAloneAndTheMealLogged() {
        add("Lunch", HabitEntity(title = "Lunch", pausedAt = at(today.minusDays(1), 9, 0)))
        says("I had lunch")
        saved("log", call("log", "kind" to "meal", "label" to "lunch"))
        assertTrue(ticks().isEmpty())
        assertEquals(1, entries().size)
    }

    @Test fun twoHabitsForTheSameMealStillNeedAChoice() {
        val lunch = add("Lunch"); val eat = add("Eat lunch")
        says("I had lunch")
        assertTrue(call("log", "kind" to "meal", "label" to "lunch").optBoolean("needs_answer"))
        says("Eat lunch")
        saved("check_habit", call("check_habit", "habit" to eat))
        assertEquals(eat, "h" + ticks().single().habitId)
        assertTrue(lunch != eat)
    }

    // ------------------------------------------------------------ habits

    @Test fun aWholeRoutineTicksEveryStepLikeATap() {
        val id = add("Morning routine", HabitEntity(title = "Morning routine",
            stepsJson = encodeSteps(listOf(HabitStep("Make bed"), HabitStep("Stretch"), HabitStep("Journal")))))
        says("I finished my morning routine")
        saved("check_habit", call("check_habit", "habit" to id))
        fun steps() = runBlocking { decodeSteps(db.habitDao().getById(id.drop(1).toLong())!!.stepsJson, forDay = at(today, 0, 0)) }
        assertTrue(steps().all { it.done })
        assertEquals(1, ticks().size)
        says("Undo that")
        saved("undo", call("undo"))
        assertTrue(steps().none { it.done })
        assertTrue(ticks().isEmpty())
    }

    @Test fun undoingAWholeRoutineKeepsTheStepsTickedBefore() {
        val id = add("Morning routine", HabitEntity(title = "Morning routine",
            stepsJson = encodeSteps(listOf(HabitStep("Make bed"), HabitStep("Stretch")))))
        says("Made my bed")
        saved("tick_step", call("tick_step", "habit" to id, "step" to "Make bed"))
        says("I finished my morning routine")
        saved("check_habit", call("check_habit", "habit" to id))
        says("Undo that")
        saved("undo", call("undo"))
        val steps = runBlocking { decodeSteps(db.habitDao().getById(id.drop(1).toLong())!!.stepsJson, forDay = at(today, 0, 0)) }
        assertEquals(listOf(true, false), steps.map { it.done })
    }

    @Test fun pointingAtTheHabitTheVoiceNamedIsEnough() {
        val id = add("Breakfast")
        says("Yes, check it off")
        saved("check_habit", call("check_habit", "habit" to id))
        assertEquals(1, ticks().size)
    }

    @Test fun somethingElseByNameNeverLandsOnTheNearestHabit() {
        val id = add("Pushups")
        says("I did squats")
        assertTrue(call("check_habit", "habit" to id).has("error"))
        assertTrue(ticks().isEmpty())
    }

    @Test fun anExtraDayIsRecordedLikeATap() {
        val id = add("Gym", HabitEntity(title = "Gym", frequencyMode = FrequencyMode.WEEKDAYS.ordinal, weekdays = "1"))
        says("I went to the gym")
        saved("check_habit", call("check_habit", "habit" to id))
        assertEquals(1, ticks().size)
    }

    @Test fun startingTheRunningTimerAgainIsQuiet() {
        val read = add("Read", HabitEntity(title = "Read", trackingMode = TrackingMode.MINUTES.ordinal, target = 20.0))
        says("Start reading")
        saved("start_timer", call("start_timer", "for" to read))
        quiet("start_timer", call("start_timer", "for" to read, "minutes" to 20))
    }

    @Test fun startingAnotherTimerLogsTheFirstAndSwitches() {
        val read = add("Read", HabitEntity(title = "Read", trackingMode = TrackingMode.MINUTES.ordinal, target = 20.0))
        val sit = add("Meditate", HabitEntity(title = "Meditate", trackingMode = TrackingMode.MINUTES.ordinal, target = 10.0))
        says("Start reading")
        saved("start_timer", call("start_timer", "for" to read))
        clock += 5 * 60_000L
        says("Start meditating")
        saved("start_timer", call("start_timer", "for" to sit))
        assertEquals("Meditate", runBlocking { timer.current() }!!.title)
        assertEquals(5.0, ticks().single().value, 0.01)
    }

    private fun read(name: String = "Read") = add(name, HabitEntity(title = name, trackingMode = TrackingMode.MINUTES.ordinal, target = 20.0))
    private fun minutes() = ticks().sumOf { it.value }
    /** A timer for reading that has run for [ms]. */
    private fun reading(ms: Long): String {
        val id = read()
        says("Start reading"); saved("start_timer", call("start_timer", "for" to id))
        clock += ms
        return id
    }

    private fun noHabits() = runBlocking { db.habitDao().observeAll().first().forEach { h -> repo.hardDeleteHabit(h.id) } }

    @Test fun theMinutesSentWithTheStopAreTheTimers() {
        for ((words, want) in listOf("Okay, stop. I did 12 minutes" to 12, "Stop the timer, I read for twenty five minutes" to 25, "Stop, I did half an hour" to 30, "I'm done, I did an hour and ten minutes" to 70,
            "Stop, I did two and a half hours" to 150, "Stop. I did a quarter of an hour" to 15)) {
            reading(2_000)
            says(words)
            saved("stop_timer", call("stop_timer", "minutes" to want))
            assertEquals(words, want.toDouble(), minutes(), 0.0)
            assertEquals(null, runBlocking { timer.current() })
            says("Undo that"); saved("undo", call("undo"))
            assertEquals(0.0, minutes(), 0.0)
            noHabits()
        }
    }

    /** What a length in the sentence means is the voice's to understand. Without minutes, the measured time stands, and it hears that. */
    @Test fun withoutMinutesSentTheMeasuredTimeIsLogged() {
        for (words in listOf("Stop the 12 minute timer", "Stop, and remind me in 12 minutes", "Stop, I'll do 12 minutes more later", "Stop. I did 12 minutes of yoga", "Stop, did I do 12 minutes?",
            "Stop. I didn't do the full 25 minutes", "Stop the timer, I couldn't do 25 minutes", "Stop, 25 minutes is too long", "Stop, I was supposed to do 20 minutes")) {
            read("Yoga"); reading(8 * 60_000L)
            says(words)
            val r = call("stop_timer")
            saved("stop_timer", r)
            assertEquals(words, 8.0, minutes(), 0.01)
            assertTrue("$words: $r", r.optString("next").contains("8 min"))
            noHabits()
        }
        reading(8 * 60_000L)
        says("Stop")
        assertFalse(call("stop_timer").has("next"))
    }

    @Test fun minutesTheyNeverSaidAreNotLogged() {
        reading(8 * 60_000L)
        says("Stop, I did 12 minutes")
        assertTrue(call("stop_timer", "minutes" to 25).getString("error").contains("25"))
        assertTrue("it still runs", runBlocking { timer.current() } != null)
        assertEquals(0.0, minutes(), 0.0)
        saved("stop_timer", call("stop_timer", "minutes" to 12))
        assertEquals(12.0, minutes(), 0.0)
    }

    @Test fun minutesSaidJustBeforeTheStopAreTheTimers() {
        reading(8 * 60_000L)
        says("I did 12 minutes"); says("Stop the timer")
        saved("stop_timer", call("stop_timer", "minutes" to 12))
        assertEquals(12.0, minutes(), 0.0)
        noHabits()
        // The length the timer was started for isn't one they did.
        val read = read("Read")
        says("Start a 25 minute timer for reading"); saved("start_timer", call("start_timer", "for" to read, "minutes" to 25))
        says("Stop the timer")
        assertTrue(call("stop_timer", "minutes" to 25).has("error"))
    }

    /** "I did 12 minutes" names no habit. It is the timer's only right after it stopped, in the same conversation. */
    @Test fun minutesWithoutANameAreForTheTimerThatJustStopped() {
        val read = reading(10 * 60_000L); val yoga = read("Yoga")
        says("Stop"); saved("stop_timer", call("stop_timer"))
        says("I did 12 minutes of yoga")
        assertTrue(call("log_minutes", "habit" to read, "minutes" to 12).has("error"))
        says("I did 12 minutes")
        assertTrue(call("log_minutes", "habit" to yoga, "minutes" to 12).has("error"))
        assertTrue(call("log_minutes", "habit" to read, "minutes" to 15).has("error"))
        assertEquals(10.0, minutes(), 0.01)
        runBlocking { voice.newConversation() }
        assertTrue(call("log_minutes", "habit" to read, "minutes" to 12).has("error"))
        assertEquals(10.0, minutes(), 0.01)
    }

    @Test fun theMinutesSaidRightAfterTheStopReplaceWhatItMeasured() {
        val id = reading(10 * 60_000L)
        says("Stop"); saved("stop_timer", call("stop_timer"))
        assertEquals(10.0, minutes(), 0.01)
        says("I did 12 minutes")
        assertTrue(saved("log_minutes", call("log_minutes", "habit" to id, "minutes" to 12)).toString(), minutes() == 12.0)
        quiet("log_minutes", call("log_minutes", "habit" to id, "minutes" to 12))
        assertEquals(1, sessions().size)
        says("Undo that"); saved("undo", call("undo")); assertEquals(10.0, minutes(), 0.01)
        says("Undo that too"); saved("undo", call("undo")); assertEquals(0.0, minutes(), 0.0)
        assertTrue(sessions().isEmpty())
    }

    @Test fun theMinutesCanComeThroughTheStoppedTimerToo() {
        reading(2_000)
        says("Stop"); call("stop_timer")
        assertEquals(0.0, minutes(), 0.0)
        says("I did 12 minutes")
        saved("stop_timer", call("stop_timer", "minutes" to 12))
        assertEquals(12.0, minutes(), 0.0)
    }

    @Test fun stoppingAndLoggingForOneSentenceIsOneReading() {
        for (stopFirst in listOf(true, false)) {
            val id = reading(3 * 60_000L)
            says("Okay, stop. I did 12 minutes")
            val both = listOf("stop_timer" to { call("stop_timer") }, "log_minutes" to { call("log_minutes", "habit" to id, "minutes" to 12) }).let { if (stopFirst) it else it.reversed() }
            saved(both[0].first, both[0].second())
            val second = both[1].second()
            if (!stopFirst) quiet(both[1].first, second)
            assertEquals(1, sessions().size)
            assertEquals("stop first: $stopFirst", 12.0, minutes(), 0.0)
            assertEquals(null, runBlocking { timer.current() })
            noHabits()
        }
    }

    @Test fun moreMinutesAfterTheTimerAreAdded() {
        val id = reading(10 * 60_000L)
        says("Stop"); saved("stop_timer", call("stop_timer"))
        says("I read 5 more minutes"); saved("log_minutes", call("log_minutes", "habit" to id, "minutes" to 5))
        assertEquals(15.0, minutes(), 0.01)
        clock += 10 * 60_000L
        says("I read for 5 minutes"); saved("log_minutes", call("log_minutes", "habit" to id, "minutes" to 5))
        assertEquals(20.0, minutes(), 0.01)
    }

    // ------------------------------------------------------------ tasks

    @Test fun aTimeThatHasPassedWithNoDaySaidMeansTomorrow() {
        clock = at(today, 18, 0)
        says("Remind me to water the plants at 7 am")
        saved("add_task", call("add_task", "title" to "Water the plants", "due_date" to today.toString(), "due_time" to "07:00"))
        val t = runBlocking { db.taskDao().observeAll().first() }.single()
        assertEquals(at(today.plusDays(1), 7, 0), t.dueAt)
    }

    @Test fun aPassedTimeSaidForTodayIsStillQuestioned() {
        clock = at(today, 18, 0)
        says("Remind me to water the plants today at 7 am")
        assertTrue(call("add_task", "title" to "Water the plants", "due_date" to today.toString(), "due_time" to "07:00").has("error"))
        assertTrue(runBlocking { db.taskDao().observeAll().first() }.isEmpty())
    }

    @Test fun aBareHourThatMayBeTonightIsQuestionedNotMovedToTomorrow() {
        clock = at(today, 18, 0)
        says("Remind me to water the plants at 7")
        assertTrue(call("add_task", "title" to "Water the plants", "due_date" to today.toString(), "due_time" to "07:00").has("error"))
    }

    @Test fun completingTheSameTaskTwiceInOneGoIsQuiet() {
        val id = runBlocking { repo.saveTask(TaskEntity(title = "Call the bank", createdAt = clock, updatedAt = clock)) }
        says("I called the bank")
        saved("complete_task", call("complete_task", "task" to "t$id"))
        quiet("complete_task", call("complete_task", "task" to "t$id"))
    }

    @Test fun aTaskWithAStartAndAnEndKeepsBoth() {
        says("Add a task to review slides from 5 to 6 today")
        val r = call("add_task", "title" to "Review slides", "due_date" to today.toString(), "due_time" to "17:00", "minutes" to 60)
        saved("add_task", r)
        fun task() = runBlocking { db.taskDao().observeAll().first() }.single()
        assertEquals(60, task().durationMinutes)
        assertEquals(at(today, 17, 0), task().dueAt)
        assertTrue(r.toString(), r.getString("say").contains("today at 5:00 PM until 6:00 PM"))
        assertEquals("Review slides, today 5–6 pm", com.chiraglabs.meru.live.EventCard.of(r)!!.line)
        // Moved, it stays as long as it was. Longer only when they say so.
        val id = "t${task().id}"
        says("Move the slides task to 7 today"); saved("update_task", call("update_task", "task" to id, "due_time" to "19:00"))
        assertEquals(60, task().durationMinutes)
        says("Make the slides task two hours long")
        assertTrue(call("update_task", "task" to id, "minutes" to 120).also { saved("update_task", it) }.getString("say").contains("until 9:00 PM"))
        assertEquals(120, task().durationMinutes)
        says("Undo that"); saved("undo", call("undo"))
        assertEquals(60, task().durationMinutes)
        says("Move the slides task from 8 to 8 30 today, make it"); call("update_task", "task" to id, "due_time" to "20:00", "minutes" to 45)
        assertEquals("45 was never said", false, task().durationMinutes == 45)
    }

    /** What the real Gemini sent once: six as the time, and an hour. */
    @Test fun theEndIsNotTakenForTheStart() {
        says("Add a task to review slides tomorrow from 5:00 to 6:00 in the evening")
        val day = "due_date" to today.plusDays(1).toString()
        val no = call("add_task", "title" to "Review slides", day, "due_time" to "18:00", "minutes" to 60).getString("error")
        assertTrue(no, no.contains("starts") && no.contains("18:00"))
        assertTrue(runBlocking { db.taskDao().observeAll().first() }.isEmpty())
        saved("add_task", call("add_task", "title" to "Review slides", day, "due_time" to "17:00", "minutes" to 60))
        val task = runBlocking { db.taskDao().observeAll().first() }.single()
        says("Move the slides task to between seven and eight tomorrow")
        assertTrue(call("update_task", "task" to "t${task.id}", "due_time" to "20:00", "minutes" to 60).getString("error").contains("starts"))
        assertEquals(at(today.plusDays(1), 17, 0), runBlocking { db.taskDao().getById(task.id) }!!.dueAt)
        // It stands at five, so "from five to six" moves it to six.
        says("Move the slides task from five to six")
        saved("update_task", call("update_task", "task" to "t${task.id}", "due_time" to "18:00", "minutes" to 60))
        assertEquals(at(today.plusDays(1), 18, 0), runBlocking { db.taskDao().getById(task.id) }!!.dueAt)
        assertEquals(60, runBlocking { db.taskDao().getById(task.id) }!!.durationMinutes)
    }

    @Test fun aLengthThatIsNotSavedIsSaid() {
        says("Add a task to review slides at 5 today")
        val r = call("add_task", "title" to "Review slides", "due_date" to today.toString(), "due_time" to "17:00", "minutes" to 45)
        saved("add_task", r)
        assertEquals(null, runBlocking { db.taskDao().observeAll().first() }.single().durationMinutes)
        assertTrue(r.toString(), r.getJSONArray("problems").getString(0).contains("45"))
        val id = "t" + runBlocking { db.taskDao().observeAll().first() }.single().id
        says("Make it longer")
        assertTrue(call("update_task", "task" to id, "minutes" to 45).getString("error").contains("45"))
        says("Two and a half hours")
        val ok = call("update_task", "task" to id, "minutes" to 150)
        saved("update_task", ok)
        assertFalse(ok.has("problems"))
        assertEquals(150, runBlocking { db.taskDao().observeAll().first() }.single().durationMinutes)
    }

    @Test fun aTaskWithNoTimeCanHaveALength() {
        says("Add a task to tidy the desk for twenty minutes")
        val r = call("add_task", "title" to "Tidy the desk", "minutes" to 20)
        saved("add_task", r)
        assertEquals(20, runBlocking { db.taskDao().observeAll().first() }.single().durationMinutes)
        assertTrue(r.toString(), r.getString("say").contains("20 minutes long"))
        assertEquals("Tidy the desk, 20 minutes", com.chiraglabs.meru.live.EventCard.of(r)!!.line)
    }

    // ------------------------------------------------------------ still unclear

    @Test fun onlyAnUnclearReportIsQuestioned() {
        add("Lunch")
        says("I ate")
        assertTrue(call("log", "kind" to "meal").optBoolean("needs_answer"))
        says("I had lunch at 3")
        assertTrue("a time still to come is unclear", call("log", "kind" to "meal", "label" to "lunch", "at" to "15:00").optBoolean("needs_answer"))
        assertTrue(entries().isEmpty() && ticks().isEmpty())
    }

    // ------------------------------------------------------------ drinks

    private fun glasses() = add("Drink water", HabitEntity(title = "Drink water", trackingMode = TrackingMode.COUNT.ordinal, target = 8.0, unitLabel = "glasses"))

    /** 20 Dec 2026, on the phone: two times in four this went to the day log and the habit stayed at 0. */
    @Test fun aDrinkYouCountGoesOnItsHabitHoweverTheVoiceFilesIt() {
        glasses()
        says("I drank a glass of water.")
        val r = call("log", "kind" to "drink", "what" to "glass of water", "choice" to "log")
        saved("log", r)
        assertTrue(r.toString(), r.getString("say").contains("1 of 8 glasses"))
        says("I drank two more glasses of water")
        assertTrue(call("log", "kind" to "drink", "what" to "water").getString("say").contains("3 of 8 glasses"))
        assertTrue("it is counted, not logged as well", entries().isEmpty())
    }

    @Test fun anotherDrinkStaysInTheDayLog() {
        glasses()
        says("I had a glass of wine")
        saved("log", call("log", "kind" to "drink", "what" to "glass of wine"))
        assertEquals("the water habit moved", emptyList<Any>(), ticks().toList())
        assertEquals(1, entries().size)
    }

    /** Millilitres aren't glasses: never guess how many. */
    @Test fun anUnclearAmountIsLeftToTheVoice() {
        val id = glasses()
        says("I drank 500 ml of water")
        val r = call("log", "kind" to "drink", "what" to "500 ml of water")
        assertTrue(r.toString(), r.getString("error").contains(id) && r.getString("error").contains("add_count"))
        assertTrue(entries().isEmpty() && ticks().isEmpty())
    }

    /** Counted and logged for the same sentence, in either order: it was one glass. */
    @Test fun aDrinkBothCountedAndLoggedIsOneDrink() {
        val id = glasses()
        says("I drank a glass of water")
        saved("add_count", call("add_count", "habit" to id, "amount" to 1))
        quiet("log", call("log", "kind" to "drink", "what" to "water"))
        clock += 60_000
        says("I drank a glass of water")
        saved("log", call("log", "kind" to "drink", "what" to "water"))
        quiet("add_count", call("add_count", "habit" to id, "amount" to 1))
        assertEquals(2.0, ticks().single().value, 0.0)
    }

    @Test fun aDrinkSaidAgainAfterAnUndoCounts() {
        val id = glasses()
        says("I drank a glass of water")
        saved("log", call("log", "kind" to "drink", "what" to "water"))
        says("Undo that")
        saved("undo", call("undo"))
        says("I drank a glass of water")
        saved("add_count", call("add_count", "habit" to id, "amount" to 1))
        assertEquals(1.0, ticks().single().value, 0.0)
    }

    /** The words can still be arriving between the two calls. */
    @Test fun aDrinkIsCountedOnceWhileItsSentenceGrows() {
        val id = glasses()
        says("I drank two glasses")
        saved("log", call("log", "kind" to "drink", "what" to "two glasses of water"))
        heard[heard.lastIndex] = "I drank two glasses of water."
        quiet("add_count", call("add_count", "habit" to id, "amount" to 2))
        assertEquals(2.0, ticks().single().value, 0.0)
    }

    @Test fun aDrinkIsMatchedByWholeWords() {
        glasses()
        add("Eat greens", HabitEntity(title = "Eat greens", trackingMode = TrackingMode.COUNT.ordinal, target = 3.0, unitLabel = "servings"))
        says("I had a glass of watermelon juice")
        saved("log", call("log", "kind" to "drink", "what" to "glass of watermelon juice"))
        says("I had a green tea")
        saved("log", call("log", "kind" to "drink", "what" to "green tea"))
        assertEquals("a habit moved", emptyList<Any>(), ticks().toList())
        assertEquals(2, entries().size)
    }

    @Test fun aHabitNamedAfterItsDrinkCountsIt() {
        add("Coffee", HabitEntity(title = "Coffee", trackingMode = TrackingMode.COUNT.ordinal, target = 2.0, unitLabel = "cups"))
        says("I had a cup of coffee")
        saved("log", call("log", "kind" to "drink", "what" to "cup of coffee"))
        assertEquals(1.0, ticks().single().value, 0.0)
    }

    @Test fun aVagueAmountIsNeverCountedAsOne() {
        glasses()
        for (words in listOf("I drank a few glasses of water", "I drank a couple glasses of water", "I drank a glass and a half of water", "I drank half a glass of water")) {
            says(words)
            val r = call("log", "kind" to "drink", "what" to "water")
            assertTrue("$words: $r", r.optString("error").contains("add_count"))
        }
        assertTrue(entries().isEmpty() && ticks().isEmpty())
    }

    @Test fun oneMoreAddsOneEachTime() {
        val id = glasses()
        says("I drank a glass of water")
        saved("add_count", call("add_count", "habit" to id, "amount" to 1))
        says("One more")
        saved("add_count", call("add_count", "habit" to id, "amount" to 1))
        says("One more")
        saved("add_count", call("add_count", "habit" to id, "amount" to 1))
        assertEquals(3.0, ticks().single().value, 0.0)
    }

    /** The voice can name a thing instead of looking its id up first, which costs a whole extra turn. */
    @Test fun aNameWorksWhereAnIdIsAskedFor() {
        runBlocking { listOf("Book a dentist appointment", "Call the bank", "Call the plumber").forEach { repo.saveTask(TaskEntity(title = it, createdAt = clock, updatedAt = clock)) } }
        glasses()
        says("Delete the dentist task")
        saved("delete_task", call("delete_task", "task" to "dentist"))
        says("I called the bank")
        saved("complete_task", call("complete_task", "task" to "call the bank"))
        says("I drank a glass of water")
        saved("add_count", call("add_count", "habit" to "water", "amount" to 1))
        // The bank is finished, so it isn't one of them.
        runBlocking { repo.saveTask(TaskEntity(title = "Call the school", createdAt = clock, updatedAt = clock)) }
        says("Delete the call task")
        val r = call("delete_task", "task" to "call")
        assertTrue("several match, so it asks: $r", r.getString("error").contains("matches several") && !r.getString("error").contains("bank"))
        assertEquals(3, runBlocking { db.taskDao().observeAll().first() }.size)
    }

    /** 20 Dec 2026, on the phone: the voice called this answer a "convert", and Meru asked about habits instead of saving. */
    @Test fun theAnswerToWhichMealIsTakenWhateverTheVoiceCallsIt() {
        add("Lunch", HabitEntity(title = "Lunch"))
        says("I had some rice and dal.")
        assertTrue(call("log", "kind" to "meal", "choice" to "log", "what" to "rice and dal").optBoolean("needs_answer"))
        says("It was lunch.")
        saved("log", call("log", "kind" to "meal", "choice" to "convert", "label" to "lunch"))
        assertEquals("rice and dal", entries().single().what)
        assertEquals(1, ticks().size)
    }
}
