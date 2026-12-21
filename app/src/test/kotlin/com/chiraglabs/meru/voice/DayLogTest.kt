package com.chiraglabs.meru.voice

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.DayLogEntity
import com.chiraglabs.meru.data.DayLogKind
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitStep
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.DataExporter
import com.chiraglabs.meru.data.encodeSteps
import com.chiraglabs.meru.live.MeruPort
import com.chiraglabs.meru.live.Tools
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

    @Test fun explicitlyLoggedMealsKeepTheirFoodAndTime() {
        clock = at(today, 13, 20)
        assertTrue(meal("Log lunch", "lunch", "13:20", "dal, rice").getString("say").contains("Day log"))
        clock = at(today.plusDays(1), 8, 30)
        assertTrue(meal("Log breakfast", "breakfast", "08:30", "idli").getString("say").contains("idli"))
        assertEquals("dal, rice", entries().first().what)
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

    // Exercise the same tool dispatcher as a call, against real Room data.
    private val heard = mutableListOf<String>()
    private val tools = Tools(object : MeruPort {
        override val label = "Meru"
        override fun brief() = runBlocking { voice.brief() }
        override fun call(name: String, args: JSONObject, heard: List<String>) = runBlocking { voice.call(name, args, heard) }
    }, null, heard = { heard.toList() })

    private fun speak(text: String, tool: String, vararg kv: Pair<String, Any>): JSONObject {
        heard += text
        return tools.run(tool, JSONObject().put("said", text).apply { kv.forEach { (k,v) -> put(k,v) } })
    }
    private fun meal(text: String = "I had lunch at 3 pm", label: String = "lunch", time: String = "15:00", food: String = "") =
        speak(text, "log", "kind" to "meal", "label" to label, "at" to time, "what" to food)
    private fun reply(text: String, choice: String) = speak(text, "log", "kind" to "reply", "choice" to choice)
    private fun ask(o: JSONObject) {
        assertTrue(o.toString(), o.optBoolean("needs_answer") && o.optString("say").contains("?") && !o.optBoolean("ok"))
    }
    private fun entries() = runBlocking { repo.dayLog.first() }
    private fun sessions() = runBlocking { repo.effortSessions.first() }
    private fun add(name: String, template: HabitEntity = HabitEntity(title = name)): String {
        clock = at(today, 22, 10)
        val id = runBlocking { db.habitDao().insertNew(template.copy(createdAt = at(today.minusDays(5), 9, 0))) }
        return "h$id"
    }
    private fun reopen() {
        heard.clear()
        voice = VoiceActions(Repository(db), db, now = { clock }, zone = zone)
    }

    @Test fun reportingThroughTheCheckToolTicksAtTheTimeSaid() {
        val id = add("Lunch")
        say(speak("I had lunch at 3", "check_habit", "habit" to id, "at" to "15:00"))
        assertEquals(at(today,15,0), sessions().single().startedAt)
        assertEquals(at(today,15,0), entries().single().at)
        assertFalse(reply("yes", "check").optBoolean("changed", true))
        assertEquals(1, entries().size)
    }

    @Test fun preferencePersistsByHabitAndOneOffOverridesDoNotRewriteIt() {
        add("Lunch")
        add("Dinner")
        say(meal(food = "dal, rice"))
        assertTrue(say(reply("No, always just log it", "log")).contains("always just log", true))
        assertEquals("dal, rice", entries().single().what)
        assertTrue(sessions().isEmpty())
        val backup = runBlocking { DataExporter.parseJson(DataExporter.toJson(repo.exportData())) }
        runBlocking { repo.restoreFromPayload(backup) }
        reopen()
        clock = at(today.plusDays(1),22,10)
        say(meal())
        assertTrue(sessions().isEmpty())
        // Dinner keeps its own rule, and one "just log it" doesn't rewrite it.
        say(meal("I had dinner at 9:30 pm", "dinner", "21:30"))
        assertEquals(1, sessions().size)
        say(reply("No, just log it", "log"))
        assertTrue(sessions().isEmpty())
        clock = at(today.plusDays(2),22,10)
        say(meal("I had dinner at 9:30 pm", "dinner", "21:30"))
        assertEquals("Dinner", sessions().single().habitTitle)
        say(speak("Ask me again for lunch", "log", "kind" to "meal", "label" to "lunch", "choice" to "ask"))
        clock = at(today.plusDays(4),22,10)
        say(meal())
        assertEquals(listOf("Dinner", "Lunch"), sessions().map { it.habitTitle })
    }

    @Test fun alwaysLogOnlyCanBeOverriddenByDone() {
        val id = add("Lunch")
        say(meal())
        say(reply("Always just log it", "log"))
        reopen()
        clock = at(today.plusDays(1),22,10)
        say(meal())
        assertTrue(sessions().isEmpty())
        say(speak("Lunch done at 3", "check_habit", "habit" to id, "at" to "15:00"))
        assertEquals(1, sessions().size)
        assertEquals(2, entries().size)
    }

    @Test fun explicitDonePrefersExactHabitAndOneUndoReversesBoth() {
        val lunch = add("Lunch")
        val walk = add("After lunch walk")
        say(meal("Lunch done at 3"))
        assertEquals(lunch, "h" + sessions().single().habitId)
        assertEquals(1, entries().size)
        assertTrue(lines(call("report", "measure" to "meals", "range" to "today")).single().contains("15:00"))
        assertEquals(1, lines(call("report", "measure" to "log", "range" to "today")).size)
        assertTrue(say(meal("Lunch done at 3")).contains("already", true))
        say(speak("undo that", "undo"))
        assertTrue(sessions().isEmpty() && entries().isEmpty())
        val wrong = speak("Lunch done", "check_habit", "habit" to walk)
        assertTrue(wrong.has("error") || wrong.optBoolean("needs_answer"))
        assertTrue(sessions().isEmpty())
    }

    @Test fun incompleteStatementAndAmbiguousMealNeverGuess() {
        add("Lunch")
        ask(meal("I had", "lunch"))
        ask(meal("I had dal", "", food = "dal"))
        assertTrue(entries().isEmpty() && sessions().isEmpty())
    }

    @Test fun duplicateNamesAndChecklistsNeverTickTheFirstOrAllSteps() {
        add("Lunch", HabitEntity(title = "Lunch", stepsJson = encodeSteps(listOf(HabitStep("Eat"), HabitStep("Wash dishes")))))
        say(meal())
        assertTrue(sessions().isEmpty())
        assertTrue(runBlocking { voice.brief() }.contains("0 of 2"))
        add("Dinner")
        add("Dinner")
        ask(meal("Dinner done", "dinner", "21:30"))
        assertTrue(sessions().isEmpty())
    }

    @Test fun noHabitLogsAndCanBecomeAHabitWithoutAffectingOthers() {
        add("After dinner walk")
        assertTrue(say(meal("I had dinner at 9:30", "dinner", "21:30")).contains("Day log"))
        assertEquals(at(today,21,30), entries().single().at)
        assertTrue(sessions().isEmpty())
        // Right after reporting it, a new habit starts with that meal checked off.
        say(reply("Create a dinner habit", "create"))
        assertEquals("Dinner", sessions().single().habitTitle)
        assertEquals(at(today,21,30), sessions().single().startedAt)
        assertEquals(1, entries().size)
        say(speak("undo that", "undo"))
        assertTrue(sessions().isEmpty())
        assertEquals(1, entries().size)
    }

    @Test fun correctionsUpdateBothWithoutAnotherTickAndCanBeUndone() {
        add("Lunch")
        say(meal("Lunch done at 3", food = "rice"))
        val id = entries().single().id
        reopen()
        say(speak("Actually lunch was at 3:30", "log", "kind" to "meal", "label" to "lunch", "at" to "15:30", "choice" to "correct"))
        assertEquals(id, entries().single().id)
        assertEquals("rice", entries().single().what)
        assertEquals(at(today,15,30), entries().single().at)
        assertEquals(at(today,15,30), sessions().single().startedAt)
        say(speak("undo", "undo"))
        assertEquals(at(today,15,0), entries().single().at)
        assertEquals(at(today,15,0), sessions().single().startedAt)
    }

    @Test fun futureTimeDoesNotSilentlyBecomeYesterdayAndAnOffDayIsAnExtra() {
        add("Lunch", HabitEntity(title = "Lunch", frequencyMode = FrequencyMode.WEEKDAYS.ordinal, weekdays = "1"))
        clock = at(today,14,0)
        assertFalse(meal().optBoolean("ok"))
        assertTrue(entries().isEmpty())
        clock = at(today,22,10)
        say(speak("I had lunch at 3 pm", "log", "kind" to "reply", "at" to "15:00"))
        assertEquals(1, sessions().size)
    }

    @Test fun aBareYesCannotGrantAlwaysOrCreateAndCancelDoesNotSave() {
        add("Lunch")
        say(meal())
        assertFalse(reply("yes", "always_check").optBoolean("changed", true))
        assertEquals(null, runBlocking { repo.habits.first().single().liveAction })
        clock = at(today.plusDays(1),13,0)
        ask(meal())
        reply("Cancel", "cancel")
        assertEquals(1, entries().size)
        assertEquals(1, sessions().size)
    }

    @Test fun clarificationCarriesFoodAndOriginalTime() {
        add("Lunch")
        ask(meal("I had dal at 3", "", "15:00", "dal"))
        say(speak("Lunch", "log", "kind" to "reply", "label" to "lunch"))
        assertEquals("dal", entries().single().what)
        assertEquals(at(today,15,0), sessions().single().startedAt)
    }

    @Test fun aCorrectionRightAfterMovesWhatWasSaved() {
        add("Lunch")
        say(meal())
        assertTrue(say(speak("Actually at 3:30", "log", "kind" to "reply", "at" to "15:30", "choice" to "correct")).contains("15:30"))
        assertEquals(at(today,15,30), entries().single().at)
        assertEquals(at(today,15,30), sessions().single().startedAt)
    }

    @Test fun yesThroughTheHabitToolDoesNotRepeatTheMeal() {
        val id = add("Lunch")
        say(meal(food = "rice"))
        speak("Yes, always do that", "check_habit", "habit" to id)
        assertEquals(at(today,15,0), sessions().single().startedAt)
        assertEquals("rice", entries().single().what)
    }

    @Test fun explicitDoneAfterAnEarlierLogLinksThatMealInsteadOfCreatingAnother() {
        val id = add("Lunch")
        say(meal("Just log lunch at three", food = "rice"))
        say(speak("Lunch done", "check_habit", "habit" to id))
        assertEquals(at(today,15,0), sessions().single().startedAt)
        assertEquals("rice", entries().single().what)
        say(speak("Undo", "undo"))
        assertTrue(sessions().isEmpty())
        assertEquals("rice", entries().single().what)
    }

    @Test fun dayLogAndReportsReflectTimeEditsAndUnchecking() {
        val id = add("Lunch")
        say(meal("Lunch done at 3"))
        fun screen() = com.chiraglabs.meru.ui.today.logRows(entries(), emptyList(), sessions(), emptyList(), emptyList(), emptyList())
        assertTrue(screen().single().checked)
        runBlocking { repo.retimeDayLog(entries().single().id, at(today,15,30), clock) }
        assertEquals(at(today,15,30), screen().single().at)
        assertEquals(at(today,15,30), sessions().single().startedAt)
        assertTrue(lines(call("report", "measure" to "meals", "range" to "today")).single().contains("15:30"))
        assertTrue(runCatching { runBlocking { repo.retimeCheck(sessions().single().id, at(today,23,0), clock) } }.isFailure)
        say(speak("Uncheck lunch", "check_habit", "habit" to id, "done" to false))
        assertFalse(screen().single().checked)
        say(speak("undo", "undo"))
        assertTrue(screen().single().checked)
    }

    @Test fun preferencesAreNotInferredFromNegationsOrQuestions() {
        add("Lunch")
        reply("No, don't always do that", "check")
        assertTrue(sessions().isEmpty())
        assertEquals(null, runBlocking { repo.habits.first().single().liveAction })
        meal("Did I have lunch today?")
        assertTrue(entries().isEmpty())
    }

    @Test fun correctionsCanPickBetweenTwoLoggedMeals() {
        clock = at(today,22,10)
        say(meal("Just log lunch", time = "12:00", food = "rice"))
        say(meal("Just log lunch", time = "15:00", food = "salad"))
        ask(speak("Actually lunch was at 3:30", "log", "kind" to "meal", "label" to "lunch", "at" to "15:30", "choice" to "correct"))
        say(speak("The second one", "log", "kind" to "reply", "which" to 2))
        assertEquals(listOf(at(today,12,0), at(today,15,30)), entries().map { it.at })
    }

    @Test fun incompleteMealCanBeFinishedInConversation() {
        add("Lunch")
        ask(speak("I had", "log", "kind" to "meal"))
        ask(speak("Rice at three", "log", "kind" to "reply", "what" to "rice", "at" to "15:00"))
        say(speak("Lunch", "log", "kind" to "reply", "label" to "lunch"))
        assertEquals("rice", entries().single().what)
        assertEquals(at(today, 15, 0), sessions().single().startedAt)
    }

    @Test fun anUnclearTimeCanBeClarifiedByVoice() {
        add("Lunch")
        clock = at(today, 14, 0)
        ask(meal())
        say(speak("I meant one thirty", "log", "kind" to "reply", "at" to "13:30"))
        assertEquals(at(today, 13, 30), sessions().single().startedAt)
    }

    @Test fun explicitPreferenceAfterSavingDoesNotLogAnotherMeal() {
        add("Lunch")
        say(meal())
        say(reply("Always do that", "check"))
        assertEquals(1, entries().size)
        reopen()
        clock = at(today.plusDays(1), 22, 10)
        say(meal())
        assertEquals(2, entries().size)
    }

    @Test fun createViaHabitToolKeepsTheOfferedMealTimeAndFood() {
        clock = at(today, 22, 10)
        say(meal("I had dinner at nine thirty", "dinner", "21:30", "soup"))
        say(speak("Create a dinner habit", "add_habit", "title" to "Dinner", "kind" to "check", "done_today" to 1))
        assertEquals(at(today, 21, 30), sessions().single().startedAt)
        assertEquals("soup", entries().single().what)
    }

    @Test fun aConfirmationCannotActOnAnotherMealOrCheckOffAWalk() {
        add("Lunch")
        val walk = add("After lunch walk")
        // "Yes" answers nothing here, so a wrong id can't tick the walk.
        assertFalse(speak("Yes", "check_habit", "habit" to "h999").optBoolean("ok"))
        say(meal("I had lunch but haven't done my walk"))
        assertEquals("Lunch", sessions().single().habitTitle)
        assertTrue(sessions().none { "h" + it.habitId == walk })
    }

    @Test fun currentMealReportIsFilteredEvenWhenAskedByHabitId() {
        val lunch = add("Lunch")
        say(meal("Lunch done", food = "rice"))
        say(meal("Log dinner", "dinner", "21:30", "soup"))
        val meals = lines(call("report", "about" to lunch, "measure" to "meals", "range" to "today"))
        assertTrue(meals.single().contains("rice"))
    }

    @Test fun aSpokenNoCancelsOnlyThePendingQuestion() {
        add("Lunch")
        add("Eat lunch")
        say(meal("Log dinner", "dinner", "21:30"))
        ask(meal())
        reply("No", "cancel")
        assertTrue(sessions().isEmpty())
        assertEquals("dinner", entries().single().label)
        assertFalse(reply("Yes", "check").optBoolean("changed", true))
    }

    @Test fun choosingAHabitNarrowsTheConfirmation() {
        add("Lunch")
        val matching = add("Eat lunch")
        ask(meal())
        assertTrue(sessions().isEmpty())
        say(speak("Check off Eat lunch", "log", "kind" to "reply", "which" to 1))
        assertEquals(matching, "h" + sessions().single().habitId)
        assertEquals(at(today, 15, 0), sessions().single().startedAt)
    }

    @Test fun multipleExistingTimesCanBeLinkedByVoice() {
        add("Lunch")
        say(meal("Just log lunch", time = "12:00", food = "rice"))
        say(meal("Just log lunch", time = "15:00", food = "salad"))
        ask(speak("Lunch done", "log", "kind" to "meal", "label" to "lunch"))
        say(speak("The first one", "log", "kind" to "reply", "which" to 1))
        assertEquals(at(today, 12, 0), sessions().single().startedAt)
        assertEquals(2, entries().size)
        assertEquals(sessions().single().id, entries().first().sessionId)
    }

    @Test fun decliningCannotUndoAPreviousWriteThroughTheUndoTool() {
        add("Lunch")
        add("Eat lunch")
        say(meal("Log dinner", "dinner", "21:30"))
        ask(meal())
        speak("No", "undo")
        assertEquals("dinner", entries().single().label)
        assertFalse(reply("yes", "check").optBoolean("changed", true))
    }

    @Test fun noCheckOffWhenSpeakingAboutSomethingElse() {
        add("Lunch")
        add("After lunch walk")
        meal("After lunch walk done")
        assertTrue(sessions().isEmpty())
        assertTrue(entries().isEmpty())
    }

    @Test fun anExpiredOfferCannotCheckAHabitByVoice() {
        add("Lunch")
        add("Eat lunch")
        ask(meal())
        clock += 4 * 60_000
        assertFalse(reply("yes", "check").optBoolean("ok"))
        assertTrue(entries().isEmpty())
    }

    @Test fun alwaysAfterJustATickRemembersWithoutANewEntry() {
        add("Lunch")
        say(meal("Lunch done"))
        say(speak("Always do that", "log", "kind" to "meal", "label" to "lunch"))
        assertEquals("check", runBlocking { repo.habits.first().single().liveAction })
        assertEquals(1, entries().size)
    }

    @Test fun aCheckItOffReplyKeepsReportedTimeEvenThroughCheckTool() {
        val lunch = add("Lunch")
        say(meal(food = "dal"))
        assertFalse(speak("Check it off", "check_habit", "habit" to lunch).optBoolean("changed", true))
        assertEquals(at(today,15,0), sessions().single().startedAt)
        assertEquals("dal", entries().single().what)
        assertEquals(1, entries().size)
    }

    @Test fun cannotGuessAnOptionFromYesOrAContradictoryName() {
        add("Lunch")
        add("Eat lunch")
        ask(meal())
        ask(speak("Yes", "log", "kind" to "reply", "which" to 1))
        assertTrue(entries().isEmpty())
        say(speak("Check off Lunch", "log", "kind" to "reply", "which" to 1))
        assertEquals("Lunch", sessions().single().habitTitle)
    }

    @Test fun alwaysRequiresAnUnambiguousAction() {
        add("Lunch")
        meal("I always have lunch at three")
        assertTrue(entries().isEmpty())
        assertEquals(null,runBlocking { repo.habits.first().single().liveAction })
    }

    @Test fun wakeAndSnackStaySeparateAndCanBeResetByVoice() {
        add("Wake up")
        add("Snack")
        say(speak("I woke up", "log", "kind" to "wake", "at" to "08:00"))
        say(speak("I had a snack", "log", "kind" to "snack", "what" to "apple"))
        say(reply("Always just log it", "log"))
        assertEquals("Wake up", sessions().single().habitTitle)
        reopen()
        clock = at(today.plusDays(1),22,10)
        say(speak("I woke up", "log", "kind" to "wake", "at" to "08:00"))
        say(speak("I had a snack", "log", "kind" to "snack", "what" to "apple"))
        assertEquals(2, sessions().size)
        assertEquals(4, entries().size)
        say(reply("Ask me again", "ask"))
        reopen()
        clock = at(today.plusDays(2),22,10)
        say(speak("I had a snack", "log", "kind" to "snack", "what" to "apple"))
        assertEquals("Snack", sessions().last().habitTitle)
    }


    @Test fun askingAboutLunchCannotMarkItDoneEvenWithASavedRule() {
        add("Lunch", HabitEntity(title = "Lunch", liveAction = "check"))
        meal("Check if I had lunch")
        meal("I always have lunch at three")
        meal("I will have lunch later")
        assertTrue(entries().isEmpty() && sessions().isEmpty())
    }

    @Test fun noJustLogCannotUndoDinnerOrUntickAPreviousCheck() {
        val lunch = add("Lunch")
        say(meal("Log dinner", "dinner", "21:30"))
        say(meal())
        say(speak("No, just log it", "undo"))
        assertEquals(listOf("lunch", "dinner"), entries().map { it.label })
        assertTrue(sessions().isEmpty())
        say(meal("Lunch done"))
        speak("I had lunch", "check_habit", "habit" to lunch, "done" to false)
        assertEquals(1, sessions().size)
    }

    @Test fun aNamedResetWorksInAFreshConversation() {
        add("Lunch", HabitEntity(title = "Lunch", liveAction = "log"))
        reopen()
        say(reply("Ask me again for Lunch", "ask"))
        assertEquals(null, runBlocking { repo.habits.first().single().liveAction })
        say(meal())
        assertEquals(1, sessions().size)
    }

    @Test fun anEarlierMealIsTickedAtItsOwnTime() {
        add("Lunch")
        say(meal("Just log lunch at three"))
        assertTrue(say(speak("I had lunch", "log", "kind" to "meal", "label" to "lunch")).contains("15:00"))
        assertEquals(at(today,15,0), sessions().single().startedAt)
        assertEquals(1,entries().size)
    }


    @Test fun convertLaterByVoiceDoesNotInventATodaysMeal() {
        clock = at(today,22,10)
        say(meal("Just log dinner", "dinner", "21:30", "soup"))
        val original = entries()
        reopen()
        clock = at(today.plusDays(1), 10, 0)
        val msg = say(speak("Turn my dinner logs into a habit", "log", "kind" to "meal", "choice" to "convert", "label" to "dinner"))
        assertTrue(msg, msg.contains("Dinner") && msg.contains("history", true))
        assertTrue(sessions().isEmpty())
        assertEquals(original, entries())
        assertEquals("Dinner", runBlocking { repo.habits.first().single().title })
        say(speak("Undo that", "undo"))
        assertTrue(runBlocking { repo.allHabits.first().isEmpty() })
        assertEquals(original, entries())
    }

    @Test fun convertLastEntryThroughAddHabitPreservesClockAndUndo() {
        clock = at(today,22,10)
        say(meal("Just log dinner", "dinner", "21:30", "soup"))
        val original = entries()
        say(speak("Make that a habit and check it off", "add_habit", "title" to "Dinner", "kind" to "check", "done_today" to 1))
        assertEquals(original.single().at, sessions().single().startedAt)
        assertEquals(sessions().single().id, entries().single().sessionId)
        assertEquals(1, entries().size)
        say(speak("Undo", "undo"))
        assertEquals(original, entries())
        assertTrue(runBlocking { repo.habits.first().isEmpty() })
    }


    @Test fun conversionPreservesEveryEntryAndOnlyChecksTheChosenTime() {
        clock = at(today.minusDays(4),22,10)
        say(meal("Just log dinner", "dinner", "21:30", "soup"))
        clock = at(today,22,10)
        say(meal("Just log dinner", "dinner", "19:00", "rice"))
        say(meal("Just log dinner", "dinner", "20:30", "dal"))
        val before = entries()
        val topic = com.chiraglabs.meru.data.LogTopic.DINNER
        val habit = runBlocking { repo.convertLog(topic, before.last(), clock) }
        assertEquals(clock, habit.createdAt)
        assertEquals("dinner", habit.logActivity)
        assertEquals(before, entries().map { it.copy(sessionId = null) })
        assertEquals(before.last().at, sessions().single().startedAt)
        assertEquals("dal", sessions().single().note)
        assertEquals(sessions().single().id, entries().last().sessionId)
        assertTrue(runCatching { runBlocking { repo.convertLog(topic, null, clock) } }.isFailure)
        assertEquals(1, runBlocking { repo.habits.first().size })
        val backup = runBlocking { DataExporter.parseJson(DataExporter.toJson(repo.exportData())) }
        runBlocking { repo.restoreFromPayload(backup) }
        assertEquals("dinner", runBlocking { repo.habits.first().single().logActivity })
        assertEquals(3,entries().size)
        assertEquals(sessions().single().id, entries().last().sessionId)
    }

    @Test fun conversionRejectsStaleOldAndMismatchedRowsAndPausedHabits() {
        clock = at(today.minusDays(1),22,10)
        say(meal("Log dinner", "dinner", "21:30"))
        clock = at(today,22,10)
        say(meal("Log lunch"))
        say(meal("Log dinner", "dinner", "21:30"))
        val rows = entries()
        val dinner = com.chiraglabs.meru.data.LogTopic.DINNER
        for (row in listOf(rows.first(), rows[1], rows.last().copy(what = "changed"))) {
            assertTrue(runCatching { runBlocking { repo.convertLog(dinner, row, clock) } }.isFailure)
        }
        assertTrue(runBlocking { repo.allHabits.first().isEmpty() })
        add("Eat dinner", HabitEntity(title = "Eat dinner", pausedAt = clock))
        assertTrue(runCatching { runBlocking { repo.convertLog(dinner, null, clock) } }.isFailure)
        assertTrue(sessions().isEmpty())
        assertEquals(rows, entries())
    }


    @Test fun unrelatedHabitCreationStillWorksAfterLogging() {
        clock = at(today,22,10)
        say(meal("Just log dinner", "dinner", "21:30"))
        say(speak("Create a reading habit", "add_habit", "title" to "Reading", "kind" to "check"))
        assertEquals("Reading", runBlocking { repo.habits.first().single().title })
        assertTrue(sessions().isEmpty())
    }

    @Test fun convertingAndChoosingSecondDinnerKeepsBothFoods() {
        clock = at(today,22,10)
        say(meal("Log dinner", "dinner", "19:00", "rice"))
        say(meal("Log dinner", "dinner", "21:30", "soup"))
        ask(speak("Convert dinner to a habit and check it off", "log", "kind" to "meal", "choice" to "convert"))
        say(speak("The second one", "log", "kind" to "reply", "which" to 2))
        assertEquals(listOf("rice", "soup"), entries().map { it.what })
        assertEquals("soup",sessions().single().note)
        assertEquals(at(today,21,30), sessions().single().startedAt)
    }

    @Test fun reportFollowsRenamesAndNewCheckOffsWithoutRepeatingLinkedRows() {
        clock = at(today,22,10)
        say(meal("Log dinner", "dinner", "21:30", "rice"))
        val h = runBlocking { repo.convertLog(com.chiraglabs.meru.data.LogTopic.DINNER, entries().single(), clock) }
        runBlocking { repo.saveHabit(h.copy(title = "Evening meal")) }
        val first = sessions().single()
        val second = first.copy(id = first.id + 1, day = at(today.plusDays(1),0,0),
            startedAt = at(today.plusDays(1),20,30), endedAt = at(today.plusDays(1),20,30), loggedLater = false)
        runBlocking { db.effortSessionDao().insert(second) }
        clock = at(today.plusDays(1),22,10)
        val events = com.chiraglabs.meru.data.reportEvents(entries(), runBlocking { repo.habits.first() }, sessions())
        assertEquals(2, events.size)
        assertEquals(2, events.map { it.sessionId }.distinct().size)
        val detail = lines(call("report","measure" to "times", "about" to "h" + h.id, "range" to "last_7_days")).single()
        assertTrue(detail, detail.contains("20:30") && detail.contains("21:30"))
    }


    @Test fun canAcceptConversionWithoutTodaysMeal() {
        clock = at(today.minusDays(1),22,10)
        say(meal("Just log dinner", "dinner", "21:30", "rice"))
        reopen()
        clock = at(today,10,0)
        ask(speak("Convert dinner to a habit and check it off", "log", "kind" to "meal", "choice" to "convert"))
        assertTrue(runBlocking { repo.habits.first().isEmpty() })
        say(reply("Yes", "create"))
        assertEquals("Dinner",runBlocking { repo.habits.first().single().title })
        assertTrue(sessions().isEmpty())
        assertEquals(1, entries().size)
    }

    @Test fun userCanConvertTheLastMealAfterJustLoggingIt() {
        clock = at(today,22,10)
        say(meal("Just log dinner at nine thirty", "dinner", "21:30"))
        say(reply("Make that a habit", "convert"))
        assertEquals("Dinner",runBlocking { repo.habits.first().single().title })
        assertTrue(sessions().isEmpty())
        assertEquals(1, entries().size)
    }


    @Test fun existingLunchSurvivesLookupsAndFollowupWithoutRepeatingItsName() {
        add("Lunch")
        clock = at(today, 15, 32)
        say(speak("I just now had lunch.", "log", "kind" to "meal", "label" to "lunch"))
        call("find", "query" to "lunch")
        call("get_today")
        clock += 60_000L
        say(speak("No, just mark the existing one done.", "check_habit", "habit" to "Lunch"))
        assertEquals(at(today, 15, 32), sessions().single().startedAt)
        assertEquals(1, entries().size)
        val retry = speak("Create a new Lunch habit and mark it done", "add_habit", "title" to "Lunch", "kind" to "check", "done_today" to 1)
        assertTrue(retry.toString(), say(retry).contains("already", true))
        assertEquals(1, runBlocking { repo.habits.first().size })
        assertEquals(1, sessions().size)
        assertEquals(1, entries().size)
    }

    @Test fun mealSpokenAsNowCanRecoverFromWrongToolOrId() {
        val id = add("Lunch")
        say(speak("I just now had lunch", "add_habit", "title" to "Lunch", "kind" to "check", "done_today" to 1))
        assertEquals(id, "h" + sessions().single().habitId)
        assertEquals(1, runBlocking { repo.habits.first().size })
        assertEquals(1, entries().size)
    }

    @Test fun creatingALunchThatExistsTicksTheOneThere() {
        add("Lunch")
        say(speak("Create a new lunch habit and mark it done", "add_habit", "title" to "Lunch", "kind" to "check", "done_today" to 1))
        assertEquals(1, sessions().size)
        assertEquals(1, runBlocking { repo.habits.first().size })
    }

    @Test fun aBadHabitReferenceStillTicksLunch() {
        add("Lunch")
        assertTrue(say(speak("I had lunch", "check_habit", "habit" to "h999", "at" to "now")).contains("Lunch"))
        assertEquals(1, entries().size)
        assertEquals(1, sessions().size)
    }


    @Test fun aMealSentToTheTaskToolStillTicksLunch() {
        val id = add("Lunch")
        val done = speak("I just now had lunch.", "complete_task", "task" to id)
        assertTrue(say(done).contains("Lunch"))
        assertEquals("lunch", done.getString("checked_meal"))
        assertEquals(id, "h" + sessions().single().habitId)
        assertEquals(1, entries().size)
        val retry = speak("Create a new Lunch habit and mark it done", "log", "kind" to "reply", "choice" to "create")
        assertTrue(say(retry).contains("already", true))
        assertEquals(1, sessions().size)
    }


    @Test fun aPlainMealIgnoresAnInventedTime() {
        add("Lunch")
        clock = at(today, 15, 32)
        say(speak("I had lunch.", "log", "kind" to "meal", "label" to "lunch", "at" to "10:31"))
        assertEquals(at(today, 15, 32), sessions().single().startedAt)
        assertEquals(at(today, 15, 32), entries().single().at)
    }



    private fun offerYesterdayDinnerConversion(viaLog: Boolean = false) {
        clock = at(today, 22, 10)
        say(meal("Just log dinner", "dinner", "21:30", "soup"))
        reopen()
        clock = at(today.plusDays(1), 10, 0)
        if (viaLog) ask(speak("Convert dinner to a habit and check it off", "log", "kind" to "meal", "choice" to "convert"))
        else ask(speak("Make dinner a habit and check it off", "add_habit",
            "title" to "Dinner", "kind" to "check", "done_today" to 1))
        call("get_today")
    }

    @Test fun aRealOpenCreationQuestionCanBeConfirmedOnceAfterARead() {
        offerYesterdayDinnerConversion()
        say(speak("Yes", "add_habit", "title" to "Dinner"))
        assertEquals("Dinner", runBlocking { repo.habits.first().single().title })
        assertEquals(1, entries().size)
        assertTrue(sessions().isEmpty())
    }

    @Test fun expiredConversionCannotCreateAnything() {
        offerYesterdayDinnerConversion()
        val original = entries()
        clock += 60 * 60 * 1000L
        speak("Yes", "add_habit", "title" to "Dinner")
        assertTrue(runBlocking { repo.habits.first().isEmpty() })
        assertEquals(original, entries())
    }

    @Test fun inventedWordsCannotAnswerAnOpenQuestion() {
        offerYesterdayDinnerConversion()
        val original = entries()
        runBlocking { voice.call("add_habit", JSONObject().put("title", "Dinner").put("said", "Yes"), listOf("")) }
        assertTrue(runBlocking { repo.habits.first().isEmpty() })
        assertEquals(original, entries())
    }

    @Test fun refusalToConvertKeepsTheOriginalLog() {
        offerYesterdayDinnerConversion()
        val original = entries()
        speak("No, please don’t create a new habit", "log", "kind" to "reply", "choice" to "convert")
        assertTrue(runBlocking { repo.habits.first().isEmpty() })
        assertEquals(original, entries())
    }

    private fun freshScenario(body: DayLogTest.() -> Boolean): Boolean {
        val scenario = DayLogTest()
        scenario.setUp()
        return try { scenario.body() } finally { scenario.tearDown() }
    }

    @Test fun refusalMisroutedAsCreationClosesTheQuestionBeforeALaterYes() {
        val refusals = listOf("No, don't add that", "I don't want a new habit")
        val changed = refusals.map { refusal ->
            (1..20).count { attempt ->
                freshScenario {
                    offerYesterdayDinnerConversion(viaLog = attempt > 10)
                    val original = entries()
                    speak(refusal, "add_habit", "title" to "Dinner")
                    reply("Yes", "convert")
                    entries() != original || sessions().isNotEmpty() || runBlocking { repo.habits.first().isNotEmpty() }
                }
            }
        }
        assertEquals(listOf(0, 0), changed)
    }

    @Test fun inventedLogReplyCannotConfirmConversion() {
        offerYesterdayDinnerConversion()
        val original = entries()
        runBlocking { voice.call("log_day", JSONObject().put("kind", "reply").put("said", "Yes")) }
        assertTrue(runBlocking { repo.habits.first().isEmpty() })
        assertEquals(original, entries())
    }

    @Test fun refusalMisroutedToLogOrCheckIsNotAMeal() {
        val changed = listOf("log", "check_habit").map { tool ->
            (1..10).count {
                freshScenario {
                    val lunch = add("Lunch")
                    val text = "No new Lunch habit"
                    if (tool == "log") speak(text, tool, "kind" to "meal", "label" to "lunch")
                    else speak(text, tool, "habit" to lunch)
                    sessions().isNotEmpty() || entries().isNotEmpty()
                }
            }
        }
        assertEquals(listOf(0, 0), changed)
    }

    @Test fun conversionWithNoReminderStillLinksTheReportedMeal() {
        clock = at(today, 22, 10)
        say(meal("I had dinner", "dinner", "21:30", "soup"))
        val original = entries().single()
        say(speak("Make dinner a habit with no reminder", "add_habit", "title" to "Dinner", "remind_at" to "none"))
        assertEquals("dinner", runBlocking { repo.habits.first().single().logActivity })
        assertEquals(original.id, entries().single().id)
        assertEquals(sessions().single().id, entries().single().sessionId)
        assertEquals(original.at, sessions().single().startedAt)
    }
}
