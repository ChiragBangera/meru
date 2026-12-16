package com.chiraglabs.meru.voice

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.ChecklistItem
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitStep
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.decodeChecklist
import com.chiraglabs.meru.data.encodeChecklist
import com.chiraglabs.meru.data.encodeSteps
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Meru Live's actions on a real (in-memory) Meru: the checks the voice test app proved on
 * 15 Dec 2026, now enforced by Meru itself. The clock is today at 17:30.
 */
@RunWith(RobolectricTestRunner::class)
class VoiceActionsTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var voice: VoiceActions
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now(zone)
    private val clock = today.atTime(17, 30).atZone(zone).toInstant().toEpochMilli()
    private var water = 0L
    private var pushups = 0L
    private var routine = 0L
    private var read = 0L
    private var groceries = 0L

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
        voice = VoiceActions(repo, db, now = { clock }, zone = zone)
        val made = clock - 7 * 86_400_000L
        water = repo.saveHabit(HabitEntity(title = "Drink water", trackingMode = TrackingMode.COUNT.ordinal, target = 8.0, unit = "glasses", createdAt = made))
        pushups = repo.saveHabit(HabitEntity(title = "Pushups", trackingMode = TrackingMode.COUNT.ordinal, target = 50.0, unit = "pushups", createdAt = made))
        read = repo.saveHabit(HabitEntity(title = "Read", trackingMode = TrackingMode.MINUTES.ordinal, target = 20.0, createdAt = made))
        routine = repo.saveHabit(
            HabitEntity(title = "Morning routine", stepsJson = encodeSteps(listOf(HabitStep("Make bed"), HabitStep("Stretch"), HabitStep("Journal"))), createdAt = made),
        )
        groceries = repo.saveTask(
            TaskEntity(title = "Buy groceries", dueAt = clock, checklistJson = encodeChecklist(listOf(ChecklistItem("Milk"), ChecklistItem("Eggs"), ChecklistItem("Bread")))),
        )
    }

    @After
    fun tearDown() = db.close()

    private fun call(name: String, vararg kv: Pair<String, Any>, heard: List<String> = emptyList()) =
        runBlocking { voice.call(name, JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } }, heard) }

    private fun say(o: JSONObject): String {
        assertTrue("expected ok, got $o", o.optBoolean("ok"))
        return o.getString("say")
    }

    @Test fun aCountIsAddedThroughMeruAndReadBack() {
        assertTrue(say(call("add_count", "habit" to "h$water", "amount" to 2, "said" to "drank 2 glasses")).contains("2 of 8 glasses"))
        assertTrue(say(call("undo")).startsWith("Undone"))
        assertTrue(say(call("add_count", "habit" to "h$water", "amount" to 1, "said" to "water")).contains("1 of 8 glasses"))
    }

    @Test fun theUsersWordsMustFitTheHabit() {
        val e = call("add_count", "habit" to "h$pushups", "amount" to 15, "said" to "15 squats")
        assertTrue(e.toString(), e.getString("error").contains("'Pushups'"))
    }

    @Test fun minutesAndKindsAreKeptApart() {
        assertTrue(say(call("log_minutes", "habit" to "h$read", "minutes" to 15, "said" to "read")).contains("15 of 20 minutes"))
        assertTrue(call("add_count", "habit" to "h$read", "amount" to 2, "said" to "read").getString("error").contains("log_minutes"))
    }

    @Test fun stepsAreTickedAndAStepIsNotANewHabit() {
        assertTrue(say(call("tick_step", "habit" to "h$routine", "step" to "stretch", "said" to "stretched")).contains("Left: Make bed, Journal"))
        assertTrue(call("add_habit", "title" to "Stretches", "kind" to "check").getString("error").contains("tick_step"))
    }

    @Test fun aNewHabitNeedsTheUsersYesAndTheirNumbers() {
        val a = arrayOf("title" to "Squats", "kind" to "count", "unit" to "squats", "target" to 50)
        assertTrue(call("add_habit", *a, heard = listOf("I did 15 squats")).getString("error").contains("hasn't asked"))
        val heard = listOf("I did 15 squats", "yes make it a habit, 25 a day")
        assertTrue(call("add_habit", *a, heard = heard).getString("error").contains("didn't say a daily target of 50"))
        val ok = say(call("add_habit", "title" to "Squats", "kind" to "count", "unit" to "squats", "target" to 25, "done_today" to 15, heard = heard))
        assertTrue(ok, ok.contains("25 squats, every day") && ok.contains("Today: 15 of 25 squats"))
        assertTrue(call("add_habit", "title" to "squats", "kind" to "count", "target" to 5).getString("error").contains("already"))
    }

    @Test fun howOftenIsReadIntoMerusSchedule() {
        val s = say(call("add_habit", "title" to "Yoga", "kind" to "check", "how_often" to "3 times a week"))
        assertTrue(s, s.contains("3 times a week"))
    }

    @Test fun tasksReadBackWhatWasSavedAndRefuseThePast() {
        val tomorrow = today.plusDays(1).toString()
        val s = say(call("add_task", "title" to "Call Mum", "due_date" to tomorrow, "due_time" to "18:00"))
        assertTrue(s, s.contains("tomorrow at 6:00 PM"))
        assertTrue(call("add_task", "title" to "x", "due_date" to today.minusDays(1).toString()).getString("error").contains("has passed"))
        assertTrue(call("add_task", "title" to "x", "due_time" to "10:00").getString("error").contains("tomorrow"))
        val r = say(call("add_task", "title" to "Stand-up", "repeat" to "every weekday", "due_date" to tomorrow, "due_time" to "09:30"))
        assertTrue(r, r.contains("repeats"))
    }

    @Test fun namedItemsAreTickedNotTheWholeTask() {
        val e = call("complete_task", "task" to "t$groceries", "said" to "I got the milk and the eggs")
        assertTrue(e.toString(), e.getString("error").contains("tick_checklist_item"))
        assertTrue(say(call("tick_checklist_item", "task" to "t$groceries", "item" to "milk", "said" to "got the milk")).contains("Left: Eggs, Bread"))
        val items = runBlocking { decodeChecklist(db.taskDao().getById(groceries)!!.checklistJson) }
        assertTrue(items[0].done)
        assertFalse(runBlocking { db.taskDao().getById(groceries)!!.done })
        assertTrue(say(call("complete_task", "task" to "t$groceries", "said" to "groceries are done")).startsWith("Done"))
        say(call("undo"))
        assertFalse(runBlocking { db.taskDao().getById(groceries)!!.done })
    }

    @Test fun stagesAndChecklistItemsCanBeChanged() {
        assertTrue(say(call("update_task", "task" to "t$groceries", "stage" to "waiting")).contains("moved to Waiting"))
        assertTrue(say(call("update_task", "task" to "t$groceries", "add_checklist" to JSONArray(listOf("Coffee")))).contains("Coffee"))
        assertEquals(4, runBlocking { decodeChecklist(db.taskDao().getById(groceries)!!.checklistJson).size })
    }

    @Test fun theBriefIsShortAndNamesStepsAndItems() {
        val b = runBlocking { voice.brief() }
        assertTrue(b, b.contains("h$water Drink water 0 of 8 glasses") && b.contains("steps: Make bed, Stretch, Journal") && b.contains("items: Milk, Eggs, Bread"))
        assertTrue("about ${b.length} chars", b.length < 700)
    }

    @Test fun unknownAndAmbiguousNamesAsk() {
        runBlocking { repo.saveHabit(HabitEntity(title = "Read the news", createdAt = clock)) }
        assertTrue(call("check_habit", "habit" to "read", "said" to "read").let { it.has("ok") || it.getString("error").contains("several") })
        assertTrue(call("check_habit", "habit" to "fly", "said" to "fly").getString("error").contains("no habit"))
    }

    @Test fun timeHelpers() {
        assertEquals(LocalTime.of(6, 30), VoiceActions.clock("06:30"))
        assertTrue(25.0 in VoiceActions.numbers("twenty five a day"))
    }

    @Test fun somethingAlreadyDoneIsSaidSoNotClaimed() {
        say(call("tick_checklist_item", "task" to "t$groceries", "item" to "milk", "said" to "milk"))
        val again = say(call("tick_checklist_item", "task" to "t$groceries", "item" to "milk", "said" to "milk"))
        assertTrue(again, again.contains("Milk was already ticked, nothing changed"))
        say(call("tick_step", "habit" to "h$routine", "step" to "1", "said" to "made my bed"))
        assertTrue(say(call("tick_step", "habit" to "h$routine", "step" to "1", "said" to "made my bed")).contains("already ticked"))
    }

    @Test fun howItWentComesFromTheEffortPagesNumbers() {
        say(call("add_count", "habit" to "h$water", "amount" to 8, "said" to "eight glasses of water"))
        say(call("log_minutes", "habit" to "h$read", "minutes" to 25, "said" to "read"))
        say(call("complete_task", "task" to "t$groceries", "said" to "groceries"))
        val week = call("get_stats", "span" to "week")
        assertTrue(week.toString(), week.optBoolean("ok"))
        assertTrue(week.getString("span"), week.getString("span").startsWith("Last 7 days"))
        val rows = (0 until week.getJSONArray("habits").length()).map { week.getJSONArray("habits").getString(it) }
        assertTrue(rows.toString(), rows.any { it.startsWith("Drink water") })
        assertTrue(rows.toString(), rows.any { it.startsWith("Read") })
        assertEquals(1, week.getInt("tasks_done"))
        // One habit, over the month.
        val read = call("get_stats", "span" to "this month", "habit" to "h$read")
        assertTrue(read.getString("span"), read.getString("span").startsWith("Last 30 days"))
        assertTrue(read.toString(), (0 until read.getJSONArray("habits").length()).all { read.getJSONArray("habits").getString(it).startsWith("Read") })
        assertFalse(read.has("tasks_done"))
        assertTrue(call("get_stats", "span" to "year").getString("span").startsWith("This year"))
        assertTrue(call("get_stats", "span" to "week", "habit" to "h999").has("error"))
    }

    @Test fun aTimedTaskRemindsTenMinutesEarlyUnlessToldOtherwise() {
        val tomorrow = today.plusDays(1).toString()
        val dentist = call("add_task", "title" to "Dentist", "due_date" to tomorrow, "due_time" to "15:00")
        assertTrue(say(dentist), say(dentist).contains("reminder at 14:50 (10 minutes before)"))
        val id = dentist.getString("id").drop(1).toLong()
        assertEquals(10, runBlocking { db.taskDao().getById(id) }!!.remindBefore)
        // "At the exact time" is 0.
        val exact = call("add_task", "title" to "Call Sam", "due_date" to tomorrow, "due_time" to "09:00", "remind_before" to 0)
        assertTrue(say(exact), say(exact).contains("reminder at 09:00") && !say(exact).contains("before"))
        // "15 minutes before" changes just the reminder.
        val moved = call("update_task", "task" to "t$id", "remind_before" to 15)
        assertTrue(say(moved), say(moved).contains("reminder at 14:45 (15 minutes before)"))
        // An all-day task has no time to remind before.
        assertTrue(call("add_task", "title" to "Bin day", "due_date" to tomorrow).getString("say").let { !it.contains("reminder") })
    }

    @Test fun tooSoonToRemindEarlyRemindsAtTheTime() {
        // It's 17:30; something at 17:35 can't remind 10 minutes before.
        val soon = call("add_task", "title" to "Stretch", "due_date" to today.toString(), "due_time" to "17:35")
        assertTrue(say(soon), say(soon).contains("reminder at 17:35") && !say(soon).contains("before"))
    }
}
