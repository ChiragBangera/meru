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
        assertTrue(call("add_events", "from_list" to "L1").getString("error").contains("read_page"))
        meru.pageRead()
        // Still no time: the user is asked, nothing is added by default.
        assertTrue(call("add_events", "from_list" to "L1", "confirmed" to true).optBoolean("needs_answer"))
        assertTrue(meru.snapshot().events.isEmpty())
        val preview = call("add_events", "from_list" to "L1", "without_times_ok" to true, "remind_at" to "none")
        assertTrue(preview.optBoolean("needs_confirmation"))
        assertTrue(meru.snapshot().events.isEmpty())

        val s = say(call("add_events", "from_list" to "L1", "confirmed" to true, "without_times_ok" to true, "remind_at" to "none"))
        assertTrue(s, s.contains("Added 8 events") && s.contains("Bahrain Grand Prix, Sun 14 Mar 2027 at 8:30 PM") && s.contains("1 without a start time"))
        assertEquals(8, meru.snapshot().events.size)

        // Asking again adds nothing.
        assertTrue(call("add_events", "from_list" to "L1", "pick" to "first 2").getString("error").contains("nothing added"))
        // Undo takes the whole batch back.
        say(call("undo"))
        assertTrue(meru.snapshot().events.isEmpty())
        assertTrue(say(call("add_events", "from_list" to "L1", "pick" to "first 3")).contains("Added 3 events"))
    }

    @Test fun onlyPastResultsComeBackAsAWarningNotAList() {
        val r = meru.keepList("next match", "2026-08-22 | Real Madrid vs Espanyol, La Liga | 19:30 | UTC")
        assertFalse(r.has("list"))
        assertTrue(r.getString("warning").contains("past"))
    }

    @Test fun typedEventsAreForAFewTheUserSaid() {
        val five = JSONArray((1..5).map { JSONObject().put("title", "Race $it").put("date", "2027-0$it-01") })
        assertTrue(call("add_events", "events" to five).getString("error").contains("from_list"))
        val bday = JSONArray().put(JSONObject().put("title", "Sam's birthday").put("date", "2027-03-03").put("repeat", "yearly"))
        // No start time and no reminder chosen: the app makes it ask, no time is assumed.
        assertTrue(call("add_events", "events" to bday).optBoolean("needs_answer"))
        assertTrue(say(call("add_events", "events" to bday, "remind_at" to "none")).contains("Sam's birthday, Wed 3 Mar 2027, all day, no reminder"))
        assertTrue(meru.snapshot().events.single().yearly)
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
        assertTrue(call("add_events", "from_list" to "L1").getString("error").contains("read_page"))
        meru.pageRead()
        assertTrue(call("add_events", "from_list" to "L1").optBoolean("needs_answer"))
        // "Remind me at 9:30": a reminder, never a start time.
        val s = say(call("add_events", "from_list" to "L1", "without_times_ok" to true, "remind_at" to "09:30"))
        assertTrue(s, s.contains("Fri 29 Jan 2027 to Sat 30 Jan 2027, all day, reminder 9:30 AM on the day"))
        val race = meru.snapshot().events.first { it.title == "Some race" }
        assertEquals(null, race.time)
        assertEquals("time TBC", race.note)
        assertEquals(java.time.LocalTime.of(9, 30), race.remindAt)
        assertTrue(call("add_events", "from_list" to "L1", "without_times_ok" to true, "remind_at" to "half nine").getString("error").contains("HH:MM"))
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

    @Test fun timedThingsRemindTenMinutesEarlyUnlessToldOtherwise() {
        val m = FakeMeru()
        val d = java.time.LocalDate.now().plusDays(2).toString()
        assertTrue(m.call("add_task", JSONObject().put("title", "Dentist").put("due_date", d).put("due_time", "15:00")).getString("say").contains("reminder at 14:50 (10 minutes before)"))
        assertTrue(m.call("add_task", JSONObject().put("title", "Call").put("due_date", d).put("due_time", "09:00").put("remind_before", 0)).getString("say").contains("reminder at 09:00"))
        val ev = JSONArray().put(JSONObject().put("title", "Match").put("date", d).put("start_time", "18:00"))
        assertTrue(m.call("add_events", JSONObject().put("events", ev)).getString("say").contains("reminder 10 min before"))
    }
}
