package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** The pretend Meru's checks, on a fixed clock: Tue 15 Dec 2026, 17:30 in India. */
class FakeMeruTest {
    private var clock = LocalDateTime.of(2026, 12, 15, 17, 30)
    private val meru = FakeMeru(now = { clock }, zone = ZoneId.of("Asia/Kolkata"))

    private fun call(name: String, vararg kv: Pair<String, Any>): JSONObject =
        meru.call(name, JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } })

    /** Events come through a conversation: what was said decides where they go. */
    private var words = "Add them to my calendar"
    private val tools = Tools(meru, null, heard = { listOf(words) })
    private fun add(vararg kv: Pair<String, Any>) = tools.run("add_events", JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } })

    private fun say(o: JSONObject): String {
        assertTrue("expected ok, got $o", o.optBoolean("ok"))
        return o.getString("say")
    }

    @Test fun startingNowRunsATimerAndStoppingLogsMinutes() {
        say(call("start_timer", "for" to "meditation"))
        assertEquals("h1", meru.snapshot().timer?.targetId)
        assertTrue(call("start_timer", "for" to "h3").getString("error").contains("already running"))
        clock = clock.plusMinutes(12)
        val s = say(call("stop_timer"))
        assertTrue(s, s.contains("12 min logged") && s.contains("12 of 10 minutes") && s.contains("done for today"))
        assertEquals(null, meru.snapshot().timer)
    }

    @Test fun countsMinutesAndStepsEachHaveTheirOwnAction() {
        assertTrue(say(call("add_count", "habit" to "water", "amount" to 2)).contains("4 of 8 glasses"))
        assertTrue(call("add_count", "habit" to "h1", "amount" to 2).getString("error").contains("log_minutes"))
        assertTrue(say(call("log_minutes", "habit" to "read", "minutes" to 15)).contains("15 of 20 minutes"))
        assertTrue(call("start_timer", "for" to "pushups").getString("error").contains("add_count"))
        assertTrue(say(call("tick_step", "habit" to "morning routine", "step" to "stretch")).contains("Left: Journal"))
        assertTrue(say(call("tick_step", "habit" to "h5", "step" to "3")).contains("habit done"))
        assertTrue(meru.snapshot().habits.first { it.id == "h5" }.complete)
        assertTrue(say(call("check_habit", "habit" to "pushups")).contains("50 of 50"))
    }

    @Test fun tasksReadBackWhatWasSavedAndRefusePastTimes() {
        val s = say(call("add_task", "title" to "Call Mum", "due_date" to "2026-12-16", "due_time" to "18:00"))
        assertTrue(s, s.contains("tomorrow at 6:00 PM"))
        assertTrue(call("add_task", "title" to "x", "due_date" to "2026-12-14").getString("error").contains("has passed"))
        assertTrue(call("add_task", "title" to "x", "due_time" to "10:00").getString("error").contains("tomorrow"))
        val g = say(call("add_task", "title" to "Groceries for the party", "checklist" to JSONArray(listOf("Chips", "Soda")), "priority" to "high"))
        assertTrue(g, g.contains("high priority") && g.contains("2 checklist items"))
        // "groceries" now matches two tasks: the app asks instead of guessing.
        assertTrue(call("complete_task", "task" to "groceries").getString("error").contains("several"))
        assertTrue(say(call("tick_checklist_item", "task" to "t3", "item" to "milk")).contains("Left: Eggs, Bread, Coffee"))
        assertTrue(say(call("update_task", "task" to "t4", "stage" to "waiting", "due_date" to "2026-12-21")).contains("moved to waiting"))
        assertTrue(say(call("complete_task", "task" to "t3")).contains("3 checklist items were still open"))
    }

    @Test fun searchListsAreAddedByReferenceWithoutDuplicatesOrPastDates() {
        val answer = """
            2026-08-22 | Real Madrid vs Espanyol, La Liga | 19:30 | UTC
            2027-03-14 | Bahrain Grand Prix Grand Prix | 15:00 | Europe/London
            2027-03-21 | Saudi Arabian Grand Prix | 18:00 | Europe/London
            2027-04-04 | Australian Grand Prix | 06:00 | Europe/London
            2027-04-11 | Japanese Grand Prix | 07:00 | Europe/London
            2027-04-18 | Chinese Grand Prix | 08:00 | Europe/London
            2027-05-02 | Miami Grand Prix | 21:00 | Europe/London
            2027-07-11 | Hungarian Grand Prix | 14:00 | Europe/London
            2027-08-01 | Hungarian Grand Prix | 14:00 | Europe/London
            2027-11-21 | Las Vegas Grand Prix
            MISSING: Las Vegas start time
        """.trimIndent()
        val list = meru.keepList("F1 2027", answer)
        assertEquals("L1", list.getString("list"))
        assertEquals(9, list.getInt("rows"))
        assertEquals(1, list.getInt("dropped_past"))
        assertEquals(1, list.getInt("without_time"))

        // Las Vegas has no start time: the app wants one look at a page first.
        assertTrue(add("from_list" to "L1").getString("error").contains("read_page"))
        meru.pageRead()
        // Still no time, and more than a few: they are looked at first, and nothing is added by default.
        assertTrue(add("from_list" to "L1", "confirmed" to true, "without_times_ok" to true).optBoolean("needs_answer"))
        assertTrue(meru.snapshot().events.isEmpty())
        val shown = meru.desks.now.value!!
        assertEquals(8, shown.count)
        assertTrue(shown.rows.last().line, shown.rows.last().line.endsWith("no time given"))

        val s = say(tools.answer(DatesDesk.ADD))
        assertTrue(s, s.contains("8 dates"))
        val bahrain = meru.snapshot().events.first { it.title == "Bahrain Grand Prix" }
        assertEquals(LocalDateTime.of(2027, 3, 14, 20, 30), bahrain.date.atTime(bahrain.time))
        assertEquals("no start time is a day", null, meru.snapshot().events.single { it.title.startsWith("Las Vegas") }.time)
        assertEquals(8, meru.snapshot().events.size)

        // Asking again adds nothing.
        val again = add("from_list" to "L1", "pick" to "first 2")
        assertTrue(again.toString(), !Brain.changed("add_events", again) && say(again).contains("already"))
        assertEquals(8, meru.snapshot().events.size)
        // Undo takes the whole batch back.
        say(tools.undoFromReceipt())
        assertTrue(meru.snapshot().events.isEmpty())
        assertTrue(say(add("from_list" to "L1", "pick" to "first 3")).contains("3 events"))
    }

    @Test fun onlyPastResultsComeBackAsAWarningNotAList() {
        val r = meru.keepList("next match", "2026-08-22 | Real Madrid vs Espanyol, La Liga | 19:30 | UTC")
        assertFalse(r.has("list"))
        assertTrue(r.getString("warning").contains("past"))
    }

    @Test fun typedEventsAreForAFewTheUserSaid() {
        val five = JSONArray((1..5).map { JSONObject().put("title", "Race $it").put("date", "2027-0$it-01") })
        assertTrue(add("events" to five).getString("error").contains("from_list"))
        val bday = JSONArray().put(JSONObject().put("title", "Sam's birthday").put("date", "2027-03-03").put("repeat", "yearly"))
        // A day is enough: it's an all-day event, and what they get is read back. No time is assumed.
        val added = say(add("events" to bday))
        assertTrue(added, added.contains("Sam's birthday") && added.contains("3 Mar"))
        assertTrue(meru.snapshot().events.single().yearly)
    }

    @Test fun tickingTheLastItemCompletesTheTaskLikeMeru() {
        say(call("tick_checklist_item", "task" to "t3", "item" to "milk"))
        say(call("tick_checklist_item", "task" to "t3", "item" to "eggs"))
        say(call("tick_checklist_item", "task" to "t3", "item" to "bread"))
        val last = say(call("tick_checklist_item", "task" to "t3", "item" to "coffee"))
        assertTrue(last, last.contains("task is done"))
        assertTrue(meru.snapshot().tasks.first { it.id == "t3" }.done)
    }

    @Test fun undoWalksBackOneChangeAtATime() {
        say(call("add_count", "habit" to "h2", "amount" to 3))
        say(call("check_habit", "habit" to "run"))
        say(call("undo"))
        assertFalse(meru.snapshot().habits.first { it.id == "h4" }.complete)
        assertEquals(5.0, meru.snapshot().habits.first { it.id == "h2" }.amount, 0.0)
        assertTrue(call("find", "query" to "eggs").getInt("count") == 1)
    }

    @Test fun theUsersOwnWordsMustFitTheHabit() {
        val e = call("add_count", "habit" to "h6", "amount" to 15, "said" to "15 squats")
        assertTrue(e.toString(), e.getString("error").contains("'Pushups'") && e.getString("error").contains("add_habit"))
        assertEquals(0.0, meru.snapshot().habits.first { it.id == "h6" }.amount, 0.0)
        // The unit counts as a name, and word endings are forgiven.
        assertTrue(say(call("add_count", "habit" to "h2", "amount" to 2, "said" to "drank 2 glasses")).contains("4 of 8"))
        say(call("check_habit", "habit" to "h4", "said" to "went for a run"))
        say(call("tick_step", "habit" to "h5", "step" to "stretch", "said" to "stretched"))
        assertTrue(call("start_timer", "for" to "h1", "said" to "yoga").getString("error").contains("Meditate"))
        assertTrue(call("tick_checklist_item", "task" to "t3", "item" to "1", "said" to "passport").has("error"))
        say(call("tick_checklist_item", "task" to "t3", "item" to "milk", "said" to "got the milk"))
    }

    @Test fun newHabitsWorkLikeTheSeededOnes() {
        val s = say(call("add_habit", "title" to "Squats", "kind" to "count", "target" to 50, "unit" to "squats"))
        assertTrue(s, s.contains("New habit \"Squats\": 50 squats, every day"))
        assertTrue(call("add_habit", "title" to "squats", "kind" to "count").getString("error").contains("already"))
        assertTrue(say(call("add_count", "habit" to "squats", "amount" to 15, "said" to "15 squats")).contains("Squats: 15 of 50 squats"))
        assertTrue(say(call("add_habit", "title" to "Plank", "kind" to "minutes", "target" to 5)).contains("5 minutes"))
    }

    @Test fun rowsWithoutStartTimesAreFlaggedSoItLooksAgain() {
        val r = meru.keepList("finals", "2027-07-10 | Ladies' Singles Final, Wimbledon | Europe/London\n2027-07-11 | Gentlemen's Singles Final, Wimbledon | Europe/London")
        assertEquals(2, r.getInt("without_time"))
        assertTrue(r.getString("missing").contains("start times for 2 of 2"))
    }

    @Test fun eventsWithoutTimesWaitForAYesAndGetAReminderNotAStartTime() {
        // A guessed "all day" is just another missing time now.
        val l = meru.keepList("tests", "2027-01-29 | Pre-season test, Sepang | no time | 2027-01-30\n2027-03-14 | Some race | no time")
        assertEquals(2, l.getInt("without_time"))
        assertTrue(add("from_list" to "L1").getString("error").contains("read_page"))
        meru.pageRead()
        assertTrue(add("from_list" to "L1").optBoolean("needs_answer"))
        // "Remind me at 9:30": a reminder, never a start time.
        say(add("from_list" to "L1", "without_times_ok" to true, "remind_at" to "09:30"))
        val (test, race) = meru.snapshot().events.sortedBy { it.date }
        assertEquals(java.time.LocalDate.of(2027, 1, 30), test.endDate)
        assertEquals(null, race.time)
        assertEquals(java.time.LocalTime.of(9, 30), meru.snapshot().tasks.single { it.title.contains("Some race") }.dueTime)
        assertTrue(add("from_list" to "L1", "without_times_ok" to true, "remind_at" to "half nine").getString("error").contains("HH:MM"))
    }

    @Test fun aNewHabitTakesWhatWasAlreadyDone() {
        val s = say(call("add_habit", "title" to "Squats", "kind" to "count", "unit" to "squats", "target" to 50, "how_often" to "every other day", "done_today" to 15))
        assertTrue(s, s.contains("Today: 15 of 50 squats"))
        assertTrue(say(call("add_habit", "title" to "Gratitude", "kind" to "check", "done_today" to 1)).contains("done"))
    }

    @Test fun theStartingSummaryIsShort() {
        val b = meru.brief()
        assertTrue(b, b.contains("h2 Drink water 2 of 8 glasses") && b.contains("t2 Pay electricity bill overdue") && b.contains("2 more open tasks"))
        assertTrue("about ${b.length} chars", b.length < 700)
    }

    @Test fun habitsCanBeChangedAndCountsNeedATarget() {
        assertTrue(call("add_habit", "title" to "Squats", "kind" to "count", "unit" to "squats").getString("error").contains("how many"))
        say(call("add_habit", "title" to "Squats", "kind" to "count", "unit" to "squats", "target" to 20))
        assertTrue(say(call("update_habit", "habit" to "squats", "target" to 50)).contains("target 50 squats a day"))
        assertTrue(call("update_habit", "habit" to "h4", "target" to 3).getString("error").contains("no target"))
    }

    @Test fun changingATaskReminderAndAddingOneCloseByWorkLikeMeru() {
        val m = FakeMeru(now = { clock }, zone = ZoneId.of("Asia/Kolkata"))
        fun args(vararg kv: Pair<String, Any>) = JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } }
        val added = m.call("add_task", args("title" to "Standup", "due_date" to "2026-12-16", "due_time" to "09:00"))
        val id = added.getString("id")
        assertTrue(added.getString("say").contains("reminder at 08:50 (10 minutes before)"))
        val changed = m.call("update_task", args("task" to id, "remind_before" to 15))
        assertTrue(changed.toString(), changed.getString("say").contains("reminder at 08:45 (15 minutes before)"))
        assertEquals(15, m.snapshot().tasks.first { it.id == id }.remindBefore)
        // Changing only the day keeps its time.
        val moved = m.call("update_task", args("task" to id, "due_date" to "2026-12-17"))
        assertTrue(moved.toString(), moved.getString("say").contains("Thu 17 Dec at 9:00 AM"))
        assertEquals(java.time.LocalTime.of(9, 0), m.snapshot().tasks.first { it.id == id }.dueTime)
        // Too close for 10 minutes before: remind at the time.
        clock = LocalDateTime.of(2026, 12, 15, 20, 55)
        assertTrue(m.call("add_task", args("title" to "Call", "due_date" to "2026-12-15", "due_time" to "21:00")).getString("say").contains("reminder at 21:00"))
    }

    @Test fun timedThingsRemindTenMinutesEarlyUnlessToldOtherwise() {
        val m = FakeMeru()
        val d = java.time.LocalDate.now().plusDays(2).toString()
        assertTrue(m.call("add_task", JSONObject().put("title", "Dentist").put("due_date", d).put("due_time", "15:00")).getString("say").contains("reminder at 14:50 (10 minutes before)"))
        assertTrue(m.call("add_task", JSONObject().put("title", "Call").put("due_date", d).put("due_time", "09:00").put("remind_before", 0)).getString("say").contains("reminder at 09:00"))
        val ev = JSONArray().put(JSONObject().put("title", "Match").put("date", d).put("start_time", "18:00"))
        val t = Tools(m, null, heard = { listOf("Put the match in my calendar at six pm") })
        assertTrue(t.run("add_events", JSONObject().put("events", ev)).getString("say").contains("reminder at 17:50"))
    }

    @Test fun alwaysDoThatRemembersTheMealChoicePerHabit() {
        val m = FakeMeru(now = { clock }, zone = ZoneId.of("Asia/Kolkata"), existingLunch = true)
        fun c(name: String, vararg kv: Pair<String, Any>) = m.call(name, JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } })
        // The first report checks Lunch off; "always just log it" takes the tick back and remembers.
        assertTrue(say(c("log_day", "kind" to "meal", "label" to "lunch", "said" to "I had lunch")).contains("checked off"))
        val saved = say(c("log_day", "kind" to "reply", "choice" to "log", "said" to "Always just log it"))
        assertTrue(saved, saved.contains("always just log Lunch", true))
        assertTrue(m.snapshot().habits.first { it.id == "hLunch" }.complete.not())
        // The next report is logged, still without checking off Lunch.
        clock = clock.plusHours(1)
        val again = say(c("log_day", "kind" to "meal", "label" to "lunch", "said" to "I had lunch"))
        assertTrue(again, again.contains("Lunch logged at"))
        assertEquals(2, m.dayLog.size)
        assertTrue(m.snapshot().habits.first { it.id == "hLunch" }.complete.not())
        // "Yes" after a save has nothing left to do.
        val m2 = FakeMeru(now = { clock }, zone = ZoneId.of("Asia/Kolkata"), existingLunch = true)
        say(m2.call("log_day", JSONObject().put("kind", "meal").put("label", "lunch").put("said", "I had lunch")))
        val yes = m2.call("log_day", JSONObject().put("kind", "reply").put("said", "Yes"))
        assertTrue(yes.toString(), Brain.alreadyDone("log", yes))
        assertEquals(1, m2.dayLog.size)
        assertTrue(m2.snapshot().habits.first { it.id == "hLunch" }.complete)
    }

    @Test fun dayLogAndNotesReportLikeTheApp() {
        say(call("log_day", "kind" to "meal", "label" to "lunch", "choice" to "log", "said" to "just log it"))
        say(call("log_day", "kind" to "sleep", "said" to "good night"))
        say(call("add_note", "text" to "the plumber said Thursday"))
        fun lines(o: JSONObject): String {
            assertTrue(o.optBoolean("ok"))
            val a = o.getJSONArray("answer")
            return (0 until a.length()).joinToString("\n") { a.getString(it) }
        }
        val meals = lines(call("report", "measure" to "meals", "about" to "lunch", "range" to "today"))
        assertTrue(meals, meals.contains("Lunch: 1 time"))
        val times = lines(call("report", "measure" to "times", "about" to "lunch", "range" to "today"))
        assertTrue(times, times.contains("Lunch: 1 time, last at"))
        assertTrue(lines(call("report", "measure" to "meals", "range" to "today")).contains("Lunch: 1 time"))
        assertTrue(lines(call("report", "measure" to "sleep", "range" to "today")).contains("Bedtime: 1 time"))
        assertTrue(lines(call("report", "measure" to "notes", "range" to "today")).contains("Note: the plumber said Thursday"))
    }

    @Test fun timerControlsPauseResumeAndRefuseNonTimeHabits() {
        assertTrue(say(call("start_timer", "for" to "h3", "minutes" to 5)).contains("Read, 5 minutes"))
        assertTrue(say(call("pause_timer")).contains("paused"))
        assertTrue(call("pause_timer").getString("say").contains("already paused"))
        clock = clock.plusMinutes(10)
        assertTrue(say(call("resume_timer")).contains("resumed"))
        assertTrue(call("resume_timer").getString("say").contains("already running"))
        clock = clock.plusMinutes(7)
        val s = say(call("stop_timer"))
        assertTrue(s, s.contains("7 min logged"))
        assertEquals(7.0, meru.snapshot().habits.first { it.id == "h3" }.amount, 0.0)
        // A few seconds is logged as seconds (fractional minutes like the app), never rounded up to a minute.
        say(call("start_timer", "for" to "h3", "minutes" to 5))
        clock = clock.plusSeconds(12)
        val short = say(call("stop_timer"))
        assertTrue(short, short.contains("12 sec logged") && short.contains("7.2 of 20 minutes") && !short.contains("1 min"))
        // Under 5 seconds logs nothing, as the app's timer service discards accidental taps.
        val before = meru.snapshot().habits.first { it.id == "h3" }.amount
        say(call("start_timer", "for" to "h3", "minutes" to 5))
        clock = clock.plusSeconds(2)
        val tap = say(call("stop_timer"))
        assertTrue(tap, tap.contains("under 5 seconds"))
        assertEquals(before, meru.snapshot().habits.first { it.id == "h3" }.amount, 0.0)
        // Only time habits have the focus timer, like the app.
        assertTrue(call("start_timer", "for" to "h4").getString("error").contains("check_habit"))
        assertTrue(call("start_timer", "for" to "h6").getString("error").contains("add_count"))
        assertTrue(call("stop_timer").getString("error").contains("no timer"))
        // Short habit names still match their -ing words: "running" finds Run.
        assertEquals(1, call("find", "query" to "running").getInt("count"))
    }

    @Test fun taskTagsStageClearAndDeleteMirrorTheEditor() {
        val added = say(call("add_task", "title" to "Send report", "stage" to "Doing", "tags" to JSONArray(listOf("work")),
            "due_date" to "2026-12-16", "due_time" to "18:00", "notes" to "draft",
            "checklist" to JSONArray(listOf("Outline", "Write"))))
        assertTrue(added, added.contains("in doing") && added.contains("tagged work"))
        val id = meru.snapshot().tasks.first { it.title == "Send report" }.id
        val updated = say(call("update_task", "task" to id, "clear_due" to true, "clear_notes" to true,
            "remove_checklist" to JSONArray(listOf("outline")), "remove_tags" to JSONArray(listOf("work")), "add_tags" to JSONArray(listOf("home"))))
        assertTrue(updated, updated.contains("no due date") && updated.contains("note cleared") && updated.contains("removed Outline") && updated.contains("tagged home"))
        val t = meru.snapshot().tasks.first { it.id == id }
        assertEquals(null, t.dueDate)
        assertEquals("", t.notes)
        assertEquals(listOf("Write"), t.checklist.map { it.title })
        assertEquals(listOf("home"), t.tags)
        assertTrue(say(call("delete_task", "task" to id)).contains("Deleted task"))
        assertTrue(meru.snapshot().tasks.none { it.id == id })
        assertTrue(say(call("undo")).startsWith("Undone"))
        assertTrue(meru.snapshot().tasks.any { it.id == id })
    }

    @Test fun habitPauseResumeArchivePlanReminderAndStepsMirrorTheEditor() {
        val added = say(call("add_habit", "title" to "Yoga", "kind" to "check", "how_often" to "Mon and Thu",
            "when" to "after coffee", "remind_at" to "07:00", "steps" to JSONArray(listOf("Warm up", "Stretch"))))
        assertTrue(added, added.contains("Planned after coffee") && added.contains("Reminder at 07:00") && added.contains("2 steps"))
        val id = meru.snapshot().habits.first { it.title == "Yoga" }.id
        val yoga = meru.snapshot().habits.first { it.id == id }
        assertEquals("Mon and Thu", yoga.often)
        assertEquals("after coffee", yoga.whenText)
        assertEquals("07:00", yoga.reminderAt)
        say(call("update_habit", "habit" to id, "remind_at" to "07:15"))
        assertEquals("07:15", meru.snapshot().habits.first { it.id == id }.reminderAt)
        say(call("update_habit", "habit" to id, "remove_steps" to JSONArray(listOf("warm up"))))
        assertEquals(listOf("Stretch"), meru.snapshot().habits.first { it.id == id }.steps.map { it.title })
        assertTrue(call("update_habit", "habit" to "h1", "add_steps" to JSONArray(listOf("A"))).getString("error").contains("check habits"))
        // Paused habits leave the brief; resume brings them back; deleting archives with undo.
        assertTrue(say(call("pause_habit", "habit" to "h1", "until" to "2026-12-20")).contains("Paused Meditate"))
        assertFalse(meru.brief().contains("Meditate"))
        assertTrue(say(call("resume_habit", "habit" to "h1")).contains("Resumed Meditate"))
        assertTrue(meru.brief().contains("Meditate"))
        assertTrue(say(call("delete_habit", "habit" to "h4")).contains("Archived Run"))
        assertTrue(meru.snapshot().habits.none { it.id == "h4" })
        assertTrue(say(call("undo")).startsWith("Undone"))
        assertTrue(meru.snapshot().habits.any { it.id == "h4" })
        // A running total has no goal; counts add up.
        val total = say(call("add_habit", "title" to "Pages", "kind" to "total", "unit" to "pages", "done_today" to 5))
        assertTrue(total, total.contains("running total in pages") && total.contains("5 pages today"))
        val pages = meru.snapshot().habits.first { it.title == "Pages" }
        assertTrue(pages.total)
        assertTrue(say(call("add_count", "habit" to pages.id, "amount" to 2)).contains("7 pages today"))
        assertTrue(call("update_habit", "habit" to pages.id, "target" to 10).getString("error").contains("no daily target"))
    }

    @Test fun anotherDayIsNotPutOnToday() {
        val before = meru.snapshot()
        assertTrue(call("check_habit", "habit" to before.habits.first().id, "date" to clock.toLocalDate().minusDays(1).toString()).has("error"))
        assertEquals(before, meru.snapshot())
    }

    @Test fun aRuleSaidOnItsOwnLogsNoMeal() {
        val m = FakeMeru(now = { clock }, zone = ZoneId.of("Asia/Kolkata"), existingLunch = true)
        fun log(said: String) = m.call("log_day", JSONObject().put("kind", "meal").put("label", "lunch").put("said", said))
        assertTrue(say(log("Always just log lunch")).contains("always just log Lunch"))
        assertTrue(m.dayLog.isEmpty())
        say(log("I grabbed lunch, always just log it"))
        assertEquals(1, m.dayLog.size)
        clock = clock.plusHours(1)
        say(log("I had lunch"))
        assertEquals(2, m.dayLog.size)
        assertFalse(m.snapshot().habits.single { it.id == "hLunch" }.checked)
    }
}
