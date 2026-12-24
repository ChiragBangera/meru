package com.chiraglabs.meru.voice

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.ChecklistItem
import com.chiraglabs.meru.data.CountBehavior
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitStep
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.decodeChecklist
import com.chiraglabs.meru.data.decodeSteps
import com.chiraglabs.meru.data.encodeChecklist
import com.chiraglabs.meru.data.encodeSteps
import kotlinx.coroutines.flow.first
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
    private lateinit var timer: FakeVoiceTimer
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now(zone)
    private var clock = today.atTime(17, 30).atZone(zone).toInstant().toEpochMilli()
    private var water = 0L
    private var pushups = 0L
    private var routine = 0L
    private var read = 0L
    private var groceries = 0L

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        db.planDao().insertMoments(com.chiraglabs.meru.data.DEFAULT_MOMENTS)
        repo = Repository(db)
        timer = FakeVoiceTimer(repo) { clock }
        voice = VoiceActions(repo, db, now = { clock }, zone = zone, timer = timer)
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
        assertTrue(call("add_habit", "title" to "Stretches", "kind" to "check", heard = listOf("Add Stretches")).getString("error").contains("tick_step"))
    }

    @Test fun aNewHabitNeedsTheUsersYesAndTheirNumbers() {
        val a = arrayOf("title" to "Squats", "kind" to "count", "unit" to "squats", "target" to 50)
        assertTrue(call("add_habit", *a, heard = listOf("I did 15 squats")).getString("error").contains("hasn't asked"))
        val heard = listOf("I did 15 squats", "yes make it a habit, 25 a day")
        assertTrue(call("add_habit", *a, heard = heard).getString("error").contains("didn't say a daily target of 50"))
        val ok = say(call("add_habit", "title" to "Squats", "kind" to "count", "unit" to "squats", "target" to 25, "done_today" to 15, heard = heard))
        assertTrue(ok, ok.contains("25 squats, every day") && ok.contains("Today: 15 of 25 squats"))
        assertTrue(call("add_habit", "title" to "squats", "kind" to "count", "target" to 5, heard = listOf("Add squats, 5 a day")).getString("error").contains("already"))
    }

    @Test fun howOftenIsReadIntoMerusSchedule() {
        val s = say(call("add_habit", "title" to "Yoga", "kind" to "check", "how_often" to "3 times a week", heard = listOf("Create a Yoga habit 3 times a week")))
        assertTrue(s, s.contains("3 times a week"))
    }

    @Test fun movingATaskToAnotherDayKeepsItsTimeUnlessANewOneIsGiven() {
        val tomorrow = today.plusDays(1).toString()
        val dayAfter = today.plusDays(2).toString()
        val id = call("add_task", "title" to "Call Mum", "due_date" to tomorrow, "due_time" to "18:00").getString("id").drop(1).toLong()
        val moved = say(call("update_task", "task" to "t$id", "due_date" to dayAfter))
        assertTrue(moved, moved.contains("6:00 PM"))
        val t = runBlocking { db.taskDao().getById(id)!! }
        assertEquals(dayAfter + "T18:00", java.time.Instant.ofEpochMilli(t.dueAt!!).atZone(zone).toLocalDateTime().toString().take(16))
        assertFalse(t.allDay)
        // A new time still wins; an all-day task stays all-day when only its date moves.
        say(call("update_task", "task" to "t$id", "due_time" to "19:30"))
        val timed = runBlocking { db.taskDao().getById(id)!! }
        assertEquals(java.time.LocalTime.of(19, 30), java.time.Instant.ofEpochMilli(timed.dueAt!!).atZone(zone).toLocalTime())
        val allDayId = call("add_task", "title" to "Bins", "due_date" to tomorrow).getString("id").drop(1).toLong()
        say(call("update_task", "task" to "t$allDayId", "due_date" to dayAfter))
        val allDay = runBlocking { db.taskDao().getById(allDayId)!! }
        assertTrue(allDay.allDay)
        assertEquals(dayAfter, java.time.Instant.ofEpochMilli(allDay.dueAt!!).atZone(zone).toLocalDate().toString())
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
        assertTrue(10_000.0 in VoiceActions.numbers("ten thousand steps a day"))
        assertTrue(10_000.0 in VoiceActions.numbers("steps goal is 10,000 today"))
        assertTrue(12_000.0 in VoiceActions.numbers("12,000 steps"))
        assertTrue(12_000.0 in VoiceActions.numbers("twelve thousand"))
        assertTrue(100_000.0 in VoiceActions.numbers("one lakh"))
        assertTrue(2_500.0 in VoiceActions.numbers("twenty five hundred"))
        assertTrue(24.0 in VoiceActions.numbers("two dozen"))
        assertTrue(1_000_000.0 in VoiceActions.numbers("a million"))
    }

    @Test fun somethingAlreadyDoneIsSaidSoNotClaimed() {
        say(call("tick_checklist_item", "task" to "t$groceries", "item" to "milk", "said" to "milk"))
        val again = say(call("tick_checklist_item", "task" to "t$groceries", "item" to "milk", "said" to "milk"))
        assertTrue(again, again.contains("Milk was already ticked, nothing changed"))
        say(call("tick_step", "habit" to "h$routine", "step" to "1", "said" to "made my bed"))
        assertTrue(say(call("tick_step", "habit" to "h$routine", "step" to "1", "said" to "made my bed")).contains("already ticked"))
    }

    @Test fun tickingTheLastChecklistItemSaysTheTaskIsDone() {
        val id = call("add_task", "title" to "Pack bag", "checklist" to JSONArray(listOf("Laptop"))).getString("id").drop(1).toLong()
        val s = say(call("tick_checklist_item", "task" to "t$id", "item" to "Laptop", "said" to "packed my laptop"))
        assertTrue(s, s.contains("task is done"))
        assertTrue(runBlocking { db.taskDao().getById(id)!!.done })
        assertTrue(say(call("undo")).startsWith("Undone"))
        val reopened = runBlocking { db.taskDao().getById(id)!! }
        assertFalse(reopened.done)
        assertFalse(runBlocking { decodeChecklist(reopened.checklistJson) }.single().done)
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

    // ── The focus timer, as the app's timer service runs it ─────────────

    @Test fun theVoiceTimerStartsPausesResumesAndLogsLikeTheApp() {
        val started = say(call("start_timer", "for" to "h$read", "said" to "start a timer for reading", "minutes" to 5))
        assertTrue(started, started.contains("Read, 5 minutes"))
        assertEquals(read, timer.running?.habitId)
        assertEquals(300, timer.running?.limitSeconds)
        // Pause freezes the clock; resume continues from there.
        assertTrue(say(call("pause_timer")).contains("paused"))
        assertTrue(timer.running?.paused == true)
        assertTrue(say(call("pause_timer")).contains("already paused"))
        clock += 60_000L
        assertTrue(say(call("resume_timer")).contains("resumed"))
        assertTrue(timer.running?.paused == false)
        clock += 120_000L
        val stopped = say(call("stop_timer"))
        assertTrue(stopped, stopped.contains("Read: 2 min logged") && stopped.contains("2 of 20 minutes"))
        assertTrue(timer.running == null)
        assertEquals(2.0, runBlocking { repo.completions.first().single { it.habitId == read }.value }, 0.001)
        // Undo takes the logged session and its minutes back.
        assertTrue(say(call("undo")).startsWith("Undone"))
        assertTrue(runBlocking { repo.completions.first().none { it.habitId == read } })
    }

    @Test fun timerEdgeCasesRefuseWrongHabitsAndAlreadyRunning() {
        // Only time (minutes) habits have a focus timer, like the app.
        assertTrue(call("start_timer", "for" to "h$water", "said" to "water").getString("error").contains("add_count"))
        assertTrue(call("start_timer", "for" to "h$routine", "said" to "routine").getString("error").contains("check_habit"))
        assertTrue(call("stop_timer").getString("error").contains("no timer"))
        // Starting the one that runs leaves it alone.
        say(call("start_timer", "for" to "h$read", "said" to "read timer"))
        val again = call("start_timer", "for" to "h$read", "said" to "read timer")
        assertTrue(say(again).contains("already running"))
        assertFalse(again.optBoolean("changed", true))
        // The user's own minutes win over the clock's elapsed time.
        say(call("stop_timer", "minutes" to 7))
        assertTrue(timer.running == null)
        assertEquals(7.0, runBlocking { repo.completions.first().single { it.habitId == read }.value }, 0.001)
        // A short session is said in seconds, not rounded up to a whole minute.
        say(call("start_timer", "for" to "h$read", "said" to "read timer"))
        clock += 12_000L
        val short = say(call("stop_timer"))
        assertTrue(short, short.contains("12 sec logged") && !short.contains("1 min"))
        // Under 5 seconds logs nothing rather than a fake minute.
        say(call("start_timer", "for" to "h$read", "said" to "read timer"))
        clock += 2_000L
        val quick = call("stop_timer")
        assertTrue(quick.optBoolean("ok"))
        assertFalse(quick.optBoolean("changed", true))
        assertTrue(quick.getString("say").contains("under 5 seconds"))
        // A service that won't start is reported, not pretended.
        timer.startFails = true
        assertTrue(call("start_timer", "for" to "h$read", "said" to "read timer").getString("error").contains("couldn't start"))
    }

    // ── Task controls: edit, clear, checklist, tags, delete ─────────────

    @Test fun taskTagsStageClearingAndDeleteMirrorTheEditor() {
        runBlocking { repo.createOrGetTag("work") }
        val added = say(call("add_task", "title" to "Send report", "stage" to "Doing", "tags" to JSONArray(listOf("work")),
            "due_date" to today.plusDays(1).toString(), "due_time" to "18:00", "notes" to "draft first",
            "checklist" to JSONArray(listOf("Outline", "Write"))))
        assertTrue(added, added.contains("in Doing") && added.contains("tagged work"))
        val saved = runBlocking { db.taskDao().observeAll().first().first { it.title == "Send report" } }
        assertEquals(1L, saved.stage.toLong())
        assertEquals(listOf("work"), runBlocking { repo.getTagsForTask(saved.id) }.map { it.name })
        val updated = say(call("update_task", "task" to "t${saved.id}", "said" to "clear the date and notes, remove outline, untag work",
            "clear_due" to true, "clear_notes" to true, "remove_checklist" to JSONArray(listOf("outline")), "remove_tags" to JSONArray(listOf("work"))))
        assertTrue(updated, updated.contains("no due date") && updated.contains("note cleared") && updated.contains("removed Outline") && updated.contains("untagged work"))
        val after = runBlocking { db.taskDao().getById(saved.id)!! }
        assertEquals(null, after.dueAt)
        assertEquals("", after.notes)
        assertEquals(listOf("Write"), decodeChecklist(after.checklistJson).map { it.title })
        assertTrue(runBlocking { repo.getTagsForTask(saved.id) }.isEmpty())
        assertTrue(call("update_task", "task" to "t${saved.id}", "remove_checklist" to JSONArray(listOf("nope"))).getString("error").contains("no checklist item"))
        assertTrue(call("update_task", "task" to "t${saved.id}", "remove_tags" to JSONArray(listOf("ghost"))).getString("error").contains("no tag"))
        // Deleting is undoable, with its tags.
        runBlocking { repo.addTagToTasks(setOf(saved.id), repo.tags.first().single().id) }
        val deleted = say(call("delete_task", "task" to "t${saved.id}", "said" to "delete send report"))
        assertTrue(deleted, deleted.contains("Deleted task"))
        assertTrue(runBlocking { db.taskDao().getById(saved.id) } == null)
        assertTrue(say(call("undo")).startsWith("Undone"))
        assertTrue(runBlocking { db.taskDao().getById(saved.id) } != null)
        assertEquals(1, runBlocking { repo.getTagsForTask(saved.id) }.size)
        // Completing the last checklist item via update_task also reopens cleanly on undo.
        val box = call("add_task", "title" to "Box", "checklist" to JSONArray(listOf("A", "B"))).getString("id").drop(1).toLong()
        say(call("tick_checklist_item", "task" to "t$box", "item" to "A", "said" to "did a"))
        val doneSay = say(call("update_task", "task" to "t$box", "remove_checklist" to JSONArray(listOf("B"))))
        assertTrue(doneSay, doneSay.contains("The task is done"))
        assertTrue(runBlocking { db.taskDao().getById(box)!!.done })
        say(call("undo"))
        val restored = runBlocking { db.taskDao().getById(box)!! }
        assertFalse(restored.done)
        assertEquals(2, decodeChecklist(restored.checklistJson).size)
    }

    // ── Habit controls: plan, reminder, schedule, steps, pause, archive ──

    @Test fun habitSchedulePlanReminderAndStepsMirrorTheEditor() {
        val monday = today.plusDays(1).toString()
        val added = say(call("add_habit", "title" to "Yoga", "kind" to "check", "how_often" to "Mon and Thu",
            "when" to "after coffee", "remind_at" to "none", "steps" to JSONArray(listOf("Warm up", "Stretch")), heard = listOf("Create a Yoga habit on Mon and Thu")))
        assertTrue(added, added.contains("on Mon, Thu") && added.contains("Planned after coffee") && !added.contains("Reminder"))
        val yoga = runBlocking { db.habitDao().observeAll().first().single { it.title == "Yoga" } }
        assertEquals(FrequencyMode.WEEKDAYS.ordinal, yoga.frequencyMode)
        assertEquals("1,4", yoga.weekdays)
        assertEquals(PlanKind.MOMENT.ordinal, yoga.planKind)
        val coffee = runBlocking { db.planDao().getMoments().single { it.name == "Coffee" } }
        assertEquals(coffee.id, yoga.momentId)
        assertEquals(null, yoga.reminderMinutes)
        // Reminder time, then moving the plan carries the reminder with it.
        assertTrue(say(call("update_habit", "habit" to "h${yoga.id}", "remind_at" to "07:15")).contains("reminder at 07:15"))
        assertEquals(435, runBlocking { db.habitDao().getById(yoga.id)!!.reminderMinutes })
        val moved = say(call("update_habit", "habit" to "h${yoga.id}", "when" to "after lunch"))
        assertTrue(moved, moved.contains("after lunch") && moved.contains("reminder at 13:10"))
        assertEquals(790, runBlocking { db.habitDao().getById(yoga.id)!!.reminderMinutes })
        val bed = say(call("update_habit", "habit" to "h${yoga.id}", "when" to "before bed"))
        assertTrue(bed, bed.contains("before bedtime"))
        assertEquals(PlanKind.MOMENT.ordinal, runBlocking { db.habitDao().getById(yoga.id)!!.planKind })
        assertEquals(-30, runBlocking { db.habitDao().getById(yoga.id)!!.planMinute })
        assertTrue(say(call("update_habit", "habit" to "h${yoga.id}", "when" to "08:30")).contains("at 08:30"))
        assertEquals(PlanKind.CLOCK.ordinal, runBlocking { db.habitDao().getById(yoga.id)!!.planKind })
        assertEquals(510, runBlocking { db.habitDao().getById(yoga.id)!!.planMinute })
        assertTrue(say(call("update_habit", "habit" to "h${yoga.id}", "when" to "anytime")).contains("anytime"))
        // Schedules.
        assertTrue(say(call("update_habit", "habit" to "h${yoga.id}", "how_often" to "twice a week")).contains("2 times a week"))
        assertTrue(say(call("update_habit", "habit" to "h${yoga.id}", "how_often" to "4 times a month")).contains("4 times a month"))
        assertTrue(say(call("update_habit", "habit" to "h${yoga.id}", "how_often" to "every other day")).contains("every 2 days"))
        assertTrue(say(call("update_habit", "habit" to "h${yoga.id}", "how_often" to "weekends")).contains("weekends"))
        assertTrue(call("update_habit", "habit" to "h${yoga.id}", "how_often" to "whenever I feel like it").getString("error").contains("couldn't read how often"))
        // Steps: add one, remove one by words, and steps refused on a time habit.
        say(call("update_habit", "habit" to "h${yoga.id}", "add_steps" to JSONArray(listOf("Breathe"))))
        assertTrue(say(call("update_habit", "habit" to "h${yoga.id}", "remove_steps" to JSONArray(listOf("warm up")))).contains("steps removed: Warm up"))
        assertEquals(listOf("Stretch", "Breathe"), runBlocking { decodeSteps(db.habitDao().getById(yoga.id)!!.stepsJson).map { it.title } })
        assertTrue(call("update_habit", "habit" to "h$read", "add_steps" to JSONArray(listOf("A"))).getString("error").contains("check habits"))
        assertTrue(call("add_habit", "title" to "Plank", "kind" to "minutes", "target" to 5, "steps" to JSONArray(listOf("A")), heard = listOf("Create Plank for 5 minutes")).getString("error").contains("check habits"))
        // Unreadable plan names ask instead of saving something wrong.
        assertTrue(call("update_habit", "habit" to "h${yoga.id}", "when" to "after mars").getString("error").contains("no moment or habit"))
        assertTrue(call("update_habit", "habit" to "h${yoga.id}", "remind_at" to "soon").getString("error").contains("HH:MM or none"))
        // A new habit without a reminder gets the editor's default 9:00, and total is a running count.
        val plain = say(call("add_habit", "title" to "Evening walk", "kind" to "check", heard = listOf("Create an Evening walk habit")))
        assertTrue(plain, plain.contains("Reminder at 09:00"))
        assertEquals(540, runBlocking { db.habitDao().observeAll().first().single { it.title == "Evening walk" }.reminderMinutes })
        val planned = say(call("add_habit", "title" to "Plan tomorrow", "kind" to "check", "when" to "after coffee", heard = listOf("Add a habit called Plan tomorrow")))
        assertTrue(planned, planned.contains("Planned after coffee") && planned.contains("Reminder at 06:40"))
        assertEquals(400, runBlocking { db.habitDao().observeAll().first().single { it.title == "Plan tomorrow" }.reminderMinutes })
        val total = say(call("add_habit", "title" to "Pages", "kind" to "total", "unit" to "pages", "done_today" to 5, heard = listOf("track pages, I did 5 today")))
        assertTrue(total, total.contains("running total in pages") && total.contains("5 pages today"))
        val pages = runBlocking { db.habitDao().observeAll().first().single { it.title == "Pages" } }
        assertEquals(CountBehavior.ACCUMULATING.ordinal, pages.countBehavior)
        assertEquals("pages", pages.unitLabel)
        assertTrue(say(call("add_count", "habit" to "h${pages.id}", "amount" to 2, "said" to "two more pages")).contains("7 pages today"))
        assertTrue(call("update_habit", "habit" to "h${pages.id}", "target" to 10).getString("error").contains("no daily target"))
    }

    @Test fun habitPauseResumeArchiveAndTimesAtEarlierMoments() {
        val until = today.plusDays(7).toString()
        val paused = say(call("pause_habit", "habit" to "h$read", "until" to until))
        assertTrue(paused, paused.contains("Paused Read"))
        val row = runBlocking { db.habitDao().getById(read)!! }
        assertTrue(row.pausedAt != null && row.resumeAt == LocalDate.parse(until).atStartOfDay(zone).toInstant().toEpochMilli())
        assertTrue(say(call("undo")).startsWith("Undone"))
        assertTrue(runBlocking { db.habitDao().getById(read)!!.pausedAt == null })
        // Paused habits leave Today and resume brings them back; archived habits stay in history.
        say(call("pause_habit", "habit" to "h$read"))
        assertTrue(runBlocking { repo.habits.first().none { it.id == read } })
        assertTrue(call("resume_habit", "habit" to "h$read").optBoolean("ok"))
        assertTrue(runBlocking { repo.habits.first().any { it.id == read } })
        assertTrue(say(call("undo")).startsWith("Undone"))
        assertTrue(runBlocking { db.habitDao().getById(read)!!.pausedAt != null })
        say(call("resume_habit", "habit" to "h$read"))
        val archived = say(call("delete_habit", "habit" to "h$water"))
        assertTrue(archived, archived.contains("Archived Drink water"))
        assertTrue(runBlocking { db.habitDao().getById(water)!!.deleted })
        assertTrue(say(call("undo")).startsWith("Undone"))
        assertFalse(runBlocking { db.habitDao().getById(water)!!.deleted })
        // Forever needs the user's own "forever/permanently"; then it removes history and cannot be undone.
        assertTrue(call("delete_habit", "habit" to "h$pushups", "forever" to true, "said" to "delete pushups").getString("error").contains("forever"))
        val gone = call("delete_habit", "habit" to "h$pushups", "forever" to true, heard = listOf("delete pushups forever"))
        assertTrue(gone.toString(), gone.optBoolean("ok") && gone.getString("say").contains("forever"))
        assertTrue(runBlocking { db.habitDao().getById(pushups) } == null)
        assertTrue(call("undo").has("error"))
        // Earlier-today logging keeps the time the user said.
        say(call("add_count", "habit" to "h$water", "amount" to 1, "said" to "water at ten", "at" to "10:00"))
        val event = runBlocking { db.countEventDao().observeAll().first().last { it.habitId == water } }
        assertEquals(10, java.time.Instant.ofEpochMilli(event.createdAt).atZone(zone).hour)
        say(call("log_minutes", "habit" to "h$read", "minutes" to 5, "said" to "read at 09:15", "at" to "09:15"))
        val session = runBlocking { repo.effortSessions.first().last { it.habitId == read } }
        assertEquals(9, java.time.Instant.ofEpochMilli(session.startedAt).atZone(zone).hour)
        assertEquals(15, java.time.Instant.ofEpochMilli(session.startedAt).atZone(zone).minute)
        assertTrue(call("add_count", "habit" to "h$water", "amount" to 1, "said" to "water at 23:00", "at" to "23:00").getString("error").contains("later than now"))
    }

    // ── The usual reminder ──

    private fun saved(o: JSONObject) = runBlocking { db.taskDao().getById(o.getString("id").removePrefix("t").toLong())!! }

    @Test
    fun `a voice task gets the usual reminder unless one is said`() {
        var usual: Int? = 30
        voice = VoiceActions(repo, db, now = { clock }, zone = zone, timer = timer, usual = { usual })
        val tomorrow = today.plusDays(1).toString()
        fun add(title: String, vararg more: Pair<String, Any>) = saved(call("add_task", "title" to title, "due_date" to tomorrow, "due_time" to "15:00", *more))
        assertEquals(30, add("A").remindBefore)
        assertEquals(5, add("B", "remind_before" to 5).remindBefore)
        assertFalse(add("C", "remind_before" to -1).reminderEnabled)
        usual = -1
        val quiet = add("D")
        assertFalse(quiet.reminderEnabled)
        // Moving it doesn't give it a reminder it never had.
        call("update_task", "task" to "t${quiet.id}", "due_time" to "16:00")
        assertFalse(runBlocking { db.taskDao().getById(quiet.id)!! }.reminderEnabled)
        usual = null
        assertEquals(10, add("E").remindBefore)
    }

    @Test
    fun `an added task has a card for the screen`() {
        val card = com.chiraglabs.meru.live.EventCard.of(call("add_task", "title" to "Review slides", "due_date" to today.toString(), "due_time" to "19:00"))!!
        assertEquals("Review slides, today 7 pm", card.line)
        assertEquals("Task in Meru · reminder at 6:50 pm", card.subs.single().text)
        assertTrue(card.undo)
        assertEquals("Buy milk", com.chiraglabs.meru.live.EventCard.of(call("add_task", "title" to "Buy milk"))!!.line)
    }

    @Test
    fun `without a calendar the event actions say so`() {
        for (name in listOf("find_events", "add_events", "update_event", "answer_event", "follow_calendar")) assertTrue(call(name).getString("error").contains("no calendar"))
    }

    @Test fun aHabitDeletedForeverDoesNotBlockWhatCameBeforeIt() {
        say(call("add_task", "title" to "Buy milk"))
        say(call("delete_habit", "habit" to "h$pushups", "forever" to true, heard = listOf("delete pushups forever")))
        val no = call("undo").getString("error")
        assertTrue(no, no.contains("Pushups") && no.contains("can't be undone"))
        assertEquals("Undone (add task Buy milk).", say(call("undo")))
        assertTrue(runBlocking { db.taskDao().observeAll().first() }.none { it.title == "Buy milk" })
    }

    // ── Names, notes and finished tasks (24 Dec 2026) ───────────────────

    private fun tasks() = runBlocking { db.taskDao().observeAll().first() }
    private fun finished(title: String, notes: String = "") = runBlocking { repo.saveTask(TaskEntity(title = title, notes = notes)).also { repo.completeTasks(setOf(it)) } }
    private fun found(query: String, vararg kv: Pair<String, Any>, heard: String = "") = call("find", "query" to query, *kv, heard = listOf(heard)).getJSONArray("matches").let { m -> (0 until m.length()).map { m.getJSONObject(it).getString("id") } }

    @Test fun aTaskNameStartsWithACapital() {
        assertTrue(say(call("add_task", "title" to "call the plumber")).contains("\"Call the plumber\""))
        val t = tasks().single { it.title == "Call the plumber" }
        assertTrue(say(call("update_task", "task" to "t${t.id}", "title" to "email the plumber", "said" to "rename it")).contains("\"Email the plumber\""))
        assertTrue("only its first letter differs: nothing to do", call("update_task", "task" to "t${t.id}", "title" to "email the plumber").has("error"))
    }

    @Test fun aFinishedTaskIsNotOfferedNextToAnOpenOne() {
        val done = finished("Pay rent"); val open = runBlocking { repo.saveTask(TaskEntity(title = "Pay rent and power")) }
        assertEquals(listOf("t$open"), found("rent", heard = "Move rent to tomorrow"))
        assertEquals("made up", listOf("t$open"), found("rent", "finished" to true, heard = "Move rent to tomorrow"))
        assertEquals(listOf("t$done"), found("rent", "finished" to true, heard = "Which rent task did I finish?"))
        // By name, without looking first: the open one, and no question.
        assertTrue(say(call("update_task", "task" to "rent", "due_date" to today.plusDays(1).toString(), "said" to "move rent to tomorrow")).contains("Pay rent and power"))
        assertTrue(say(call("delete_task", "task" to "rent", "said" to "delete rent")).contains("Pay rent and power"))
        assertTrue("the finished one stays", tasks().any { it.id == done })
    }

    @Test fun anOpenTaskComesBeforeAFinishedOneOfTheSameName() {
        val done = finished("Water plants"); val open = runBlocking { repo.saveTask(TaskEntity(title = "Water plants")) }
        call("update_task", "task" to "water plants", "priority" to "high", "said" to "water plants is important")
        assertEquals(listOf(1, 2), listOf(done, open).map { id -> tasks().single { it.id == id }.priority })
        call("complete_task", "task" to "water plants", "said" to "watered the plants")
        assertTrue(tasks().single { it.id == open }.done)
    }

    @Test fun aFinishedTaskIsFoundWhenItIsTheOnlyOne() {
        val a = finished("Renew passport")
        call("find", "query" to "passport").getJSONArray("matches").let { assertEquals(1, it.length()); assertTrue(it.getJSONObject(0).getBoolean("done")) }
        // Twice in the logbook under one name: the last one, not a question.
        clock += 60_000; val b = finished("Renew passport"); assertTrue(b != a)
        assertFalse(call("update_task", "task" to "passport", "stage" to "Next", "said" to "reopen passport").toString().contains("Ask which"))
    }

    @Test fun aNoteIsAddedToAndOnlyReplacedWhenAskedFor() {
        val id = runBlocking { repo.saveTask(TaskEntity(title = "Plan the move", notes = "Two rooms.")) }
        fun note() = tasks().single { it.id == id }.notes
        fun change(vararg kv: Pair<String, Any>) = call("update_task", "task" to "t$id", "said" to "note", *kv)
        say(change("notes" to "Needs a van.")); assertEquals("Two rooms.\nNeeds a van.", note())
        assertTrue("already there", change("notes" to "Needs a van.").has("error")); assertEquals("Two rooms.\nNeeds a van.", note())
        say(change("notes" to "Two rooms.\nNeeds a van. And boxes.")); assertEquals("sent whole", "Two rooms.\nNeeds a van. And boxes.", note())
        say(change("notes" to "Van and boxes for two rooms.", "clear_notes" to true)); assertEquals("Van and boxes for two rooms.", note())
        say(call("undo")); assertEquals("Two rooms.\nNeeds a van. And boxes.", note())
        say(change("clear_notes" to true)); assertEquals("", note())
    }

    @Test fun aNoteCanBeReadToBeSummedUp() {
        runBlocking { repo.saveTask(TaskEntity(title = "Plan the move", notes = "Two rooms. Needs a van.")) }
        fun match(q: String) = call("find", "query" to q).getJSONArray("matches").getJSONObject(0)
        assertEquals("Two rooms. Needs a van.", match("move").getString("notes"))
        assertFalse("no empty ones", match("groceries").has("notes"))
        // Never half of one: a sum of half a note would lose the other half.
        runBlocking { repo.saveTask(TaskEntity(title = "Write the memoir", notes = "word ".repeat(2000))) }
        match("memoir").let { assertFalse(it.has("notes")); assertTrue(it.toString().length < 1000 && it.getBoolean("long_notes")) }
        assertFalse("not in the list of the day", call("get_today").toString().contains("Needs a van"))
    }

    @Test fun aNameThatIsAWholeStoryIsSentBack() {
        val long = "Call the landlord about the leaking tap in the kitchen and the broken heating and ask when somebody can come by to repair both"
        val r = call("add_task", "title" to long, heard = listOf("I need to $long"))
        assertTrue(r.toString(), r.getString("error").contains("notes")); assertEquals(1, tasks().size)
        val ok = call("add_task", "title" to "Call the landlord about repairs", "notes" to "Kitchen tap leaks, heating is broken. Ask when somebody can come.", heard = listOf("I need to $long"))
        assertTrue(say(ok).contains("with a note")); assertTrue(tasks().single { it.title == "Call the landlord about repairs" }.notes.contains("heating"))
        assertTrue(call("update_task", "task" to "groceries", "title" to long, "said" to "rename").has("error"))
    }

    @Test fun aFinishedTaskIsNotMistakenForTheOpenOne() {
        val done = finished("Renew the car insurance"); val open = runBlocking { repo.saveTask(TaskEntity(title = "Compare car insurance offers")) }
        clock += 86_400_000
        // The model holds on to the finished one it was just asked about.
        val no = call("complete_task", "task" to "t$done", heard = listOf("Which insurance task did I finish?", "Mark the car insurance task as done"))
        assertTrue(no.toString(), no.getString("error").contains("t$open")); assertFalse(tasks().single { it.id == open }.done)
        assertTrue(call("update_task", "task" to "t$done", "priority" to "high", heard = listOf("The car insurance is important")).getString("error").contains("t$open"))
        assertTrue(call("delete_task", "task" to "t$done", heard = listOf("Delete the car insurance task")).getString("error").contains("t$open"))
        assertEquals(1, tasks().single { it.id == done }.priority)
        // Asked for as finished, it is theirs to change, by name too.
        say(call("delete_task", "task" to "t$done", heard = listOf("Delete the finished car insurance task"))); assertTrue(tasks().none { it.id == done })
        val rent = finished("Pay rent"); runBlocking { repo.saveTask(TaskEntity(title = "Pay rent and power")) }
        say(call("update_task", "task" to "Pay rent", "stage" to "Next", heard = listOf("Reopen pay rent"))); assertFalse(tasks().single { it.id == rent }.done)
    }

    @Test fun whatIsFinishedJustNowIsSimplyDone() {
        call("complete_task", "task" to "groceries", heard = listOf("I bought the groceries, all of it"))
        runBlocking { repo.saveTask(TaskEntity(title = "Plan groceries for the party")) }
        assertTrue(say(call("complete_task", "task" to "t$groceries", heard = listOf("I bought the groceries"))).contains("already done"))
    }

    @Test fun afterARepeatIsDoneTheNextOneIsMeant() {
        val id = runBlocking { repo.saveTask(TaskEntity(title = "Water plants", dueAt = clock, recurrence = "FREQ=DAILY")) }
        val r = call("complete_task", "task" to "t$id", heard = listOf("I watered the plants")); val next = r.getString("next"); assertTrue(r.toString(), next != "t$id")
        assertTrue(call("update_task", "task" to "t$id", "priority" to "high", heard = listOf("I watered the plants", "Make it high priority")).getString("error").contains(next))
    }

    @Test fun whatIsLeftOutOfALookIsSaid() {
        val done = finished("Pay rent"); val open = runBlocking { repo.saveTask(TaskEntity(title = "Pay rent and power")) }
        for (words in listOf("Uncheck the rent task", "Didn't I pay the rent?", "Show the rent task I ticked off")) assertEquals(words, listOf("t$done"), found("rent", "finished" to true, heard = words))
        assertTrue("the open one is named", call("find", "query" to "rent", "finished" to true, heard = listOf("I finished paying the rent")).getString("also_open").contains("t$open"))
        assertEquals(1, call("find", "query" to "rent", "finished" to true, heard = listOf("Move rent to Friday")).getString("finished_too").split("; ").size)
        assertFalse("not offered unasked", call("find", "query" to "rent", heard = listOf("Move rent to Friday")).has("finished_too"))
        // Still about the finished ones a sentence later.
        val again = call("find", "query" to "rent", "finished" to true, heard = listOf("Which garage task did I finish?", "And the one for the rent?"))
        assertEquals("t$done", again.getJSONArray("matches").getJSONObject(0).getString("id"))
    }

    @Test fun longNotesNeitherBreakALookNorLoseTheirEnd() {
        val ids = (1..3).map { n -> runBlocking { repo.saveTask(TaskEntity(title = "Trip part $n", notes = "word\n".repeat(500))) } }
        val r = call("find", "query" to "trip"); assertEquals(r.toString().take(200), 3, r.getJSONArray("matches").length())
        val whole = "word ".repeat(500).trim() + " end"
        say(call("update_task", "task" to "t${ids[0]}", "notes" to whole, "clear_notes" to true, "said" to "correct the note")); assertEquals(whole, tasks().single { it.id == ids[0] }.notes)
        assertTrue(call("update_task", "task" to "t${ids[0]}", "notes" to "word ".repeat(2000), "clear_notes" to true, "said" to "correct the note").getString("error").contains("too long"))
        assertEquals(whole, tasks().single { it.id == ids[0] }.notes)
    }

    @Test fun aLongNameSentBackUnchangedIsNoRename() {
        val long = "A page somebody shared with a very long name that nobody would ever say out loud, kept as it was"
        val id = runBlocking { repo.saveTask(TaskEntity(title = long)) }
        say(call("update_task", "task" to "t$id", "title" to long, "due_date" to today.plusDays(1).toString(), "said" to "move it to tomorrow")); assertEquals(long, tasks().single { it.id == id }.title)
    }

    @Test fun anOpenTaskThatFitsWorseDoesNotStandInForAFinishedOne() {
        val mum = finished("Call mum"); val raj = runBlocking { repo.saveTask(TaskEntity(title = "Call Raj")) }
        say(call("update_task", "task" to "t$mum", "notes" to "She visits on Sunday", heard = listOf("Add a note to call mum that she visits on Sunday")))
        say(call("delete_task", "task" to "t$mum", heard = listOf("Delete the call mum task")))
        assertTrue(tasks().none { it.id == mum }); assertTrue(tasks().any { it.id == raj })
    }

    @Test fun aFinishedTaskIsBroughtBackHoweverTheySayIt() {
        val open = runBlocking { repo.saveTask(TaskEntity(title = "Pay rent and power", stage = 1)) }
        for (words in listOf("Bring back pay rent, I crossed it off by mistake", "Put pay rent back on my list", "Restore pay rent")) {
            val rent = finished("Pay rent")
            assertEquals(words, listOf("t$rent"), found("pay rent", "finished" to true, heard = words))
            say(call("update_task", "task" to "Pay rent", "stage" to "Next", heard = listOf(words)))
            assertFalse(words, tasks().single { it.id == rent }.done); assertEquals(1, tasks().single { it.id == open }.stage)
            runBlocking { repo.deleteTask(rent) }
        }
        // In words nobody thought of: the exact name and the stage say it.
        val rent = finished("Pay rent"); say(call("update_task", "task" to "Pay rent", "stage" to "Next", heard = listOf("Pay rent isn't over after all"))); assertFalse(tasks().single { it.id == rent }.done)
        assertEquals("no 'back' of a finished thing", listOf("t$open"), found("power", "finished" to true, heard = "Call back about the power"))
    }
}
