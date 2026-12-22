package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** With the real Meru: actions go to Meru, events are checked here then saved in Meru as tasks, undo finds its way back. */
class RealRoutingTest {
    /** Stands in for the real Meru: records what it's asked and answers like Meru does. */
    private class StubMeru : MeruPort {
        val calls = mutableListOf<Pair<String, JSONObject>>()
        private var next = 100
        override val label = "stub"
        override fun brief() = "Habits: h1 Read 0 of 20 minutes."
        override fun call(name: String, args: JSONObject, heard: List<String>): JSONObject {
            calls += name to args
            return when (name) {
                "add_task" -> JSONObject().put("ok", true).put("say", "Added").put("id", "t${next++}")
                else -> JSONObject().put("ok", true).put("say", "$name ok")
            }
        }
    }

    private val meru = StubMeru()
    private val desk = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE)
    private val tools = Tools(meru, null, lists = desk)

    @Test fun habitAndTaskActionsGoToMeru() {
        tools.run("add_count", JSONObject().put("habit", "h1").put("amount", 2).put("said", "water"))
        assertEquals("add_count", meru.calls.single().first)
    }

    @Test fun eventsAreCheckedThenSavedInMeruAsTasks() {
        desk.keepList("x", "2027-01-10 | City Marathon 2027 | 06:30 | Asia/Kolkata\n2027-02-20 | Hill Rally 2027, Stage 1 | no time")
        desk.pageRead()
        // A missing start time still needs the user's yes and their reminder: Meru is asked nothing yet.
        assertTrue(tools.run("add_events", JSONObject().put("from_list", "L1")).optBoolean("needs_answer"))
        assertTrue(meru.calls.isEmpty())
        val r = tools.run("add_events", JSONObject().put("from_list", "L1").put("without_times_ok", true).put("remind_at", "09:30"))
        assertTrue(r.toString(), r.optBoolean("ok") && r.getString("say").contains("Saved in Meru as 2 tasks"))
        assertEquals(2, r.getJSONArray("task_ids").length())
        val tasks = meru.calls.filter { it.first == "add_task" }.map { it.second }
        assertEquals("06:30", tasks.first { it.getString("title").startsWith("City") }.getString("due_time"))
        // No start time: the reminder the user chose becomes the due time, marked time TBC.
        val rally = tasks.first { it.getString("title").startsWith("Hill") }
        assertEquals("09:30", rally.getString("due_time"))
        assertTrue(rally.getString("notes").contains("time TBC"))
    }

    @Test fun undoAfterEventsTakesBackEveryTaskAdded() {
        desk.keepList("x", "2027-01-10 | City Marathon 2027 | 06:30 | Asia/Kolkata\n2027-01-17 | Bay Run 2027 | 07:00 | Asia/Kolkata")
        tools.run("add_events", JSONObject().put("from_list", "L1"))
        meru.calls.clear()
        val u = tools.run("undo", JSONObject())
        assertTrue(u.getString("say"), u.getString("say").contains("2 tasks"))
        assertEquals(2, meru.calls.count { it.first == "undo" })
        assertTrue(desk.snapshot().events.isEmpty())
    }

    @Test fun changesToEventsGoToMeruUnderTheirOwnName() {
        assertTrue(tools.run("update_event", JSONObject().put("event", "e1")).optBoolean("ok"))
        assertEquals("update_event", meru.calls.single().first)
    }

    @Test fun yearlyOccasionsRepeatInMeru() {
        val bday = JSONArray().put(JSONObject().put("title", "Sam's birthday").put("date", "2027-03-03").put("repeat", "yearly"))
        tools.run("add_events", JSONObject().put("events", bday).put("remind_at", "08:00"))
        val t = meru.calls.single { it.first == "add_task" }.second
        assertEquals("every year", t.getString("repeat"))
        assertEquals("08:00", t.getString("due_time"))
    }

    /** Words said so far, newest last. */
    private var said = listOf<String>()
    private fun hearing() = Tools(meru, null, heard = { said }, lists = desk)
    private val sent get() = meru.calls.filter { it.first == "add_events" }.map { it.second }

    @Test fun aListForTheCalendarGoesToMeruInOneCall() {
        said = listOf("look up the city runs and put them in my calendar")
        desk.keepList("x", "2027-01-10 | City Marathon 2027 | 06:30 | Asia/Kolkata\n2027-01-17 | Bay Run 2027 | 07:00 | Asia/Kolkata")
        assertTrue(hearing().run("add_events", JSONObject().put("from_list", "L1").put("remind_before", 60)).optBoolean("ok"))
        assertEquals("add_events", meru.calls.single().first)
        val a = sent.single()
        assertEquals(2, a.getJSONArray("events").length())
        assertTrue(a.getBoolean("listed"))
        assertEquals(60, a.getInt("remind_before"))
    }

    @Test fun theirReminderAndRepeatReachMeruAsSaid() {
        said = listOf("Put Sam's birthday in my calendar on the 3rd of March every year and remind me at eight")
        val bday = JSONArray().put(JSONObject().put("title", "Sam's birthday").put("date", "2027-03-03").put("repeat", "yearly"))
        hearing().run("add_events", JSONObject().put("events", bday).put("remind_at", "08:00"))
        val a = sent.single()
        assertEquals("08:00", a.getString("remind_at"))
        assertEquals("yearly", a.getJSONArray("events").getJSONObject(0).getString("repeat"))
        assertTrue("Meru picks the usual reminder when none was said", !a.has("remind_before"))
    }

    @Test fun theDayNeverHoldsTheCalendar() {
        assertTrue(!hearing().run("get_today", JSONObject()).has("phone_calendar"))
    }

    @Test fun theUsersOwnWordsPickWhereEventsGo() {
        said = listOf("add dinner with Sam on Friday at eight")
        val tools = hearing()
        fun dinner(day: String) = JSONObject().put("events", JSONArray().put(JSONObject().put("title", "Dinner with Sam").put("date", day).put("start_time", "20:00")))
        // Nothing about the calendar: it goes into Meru, with no question.
        assertTrue(tools.run("add_events", dinner("2026-12-18")).optBoolean("ok"))
        assertEquals(1, meru.calls.count { it.first == "add_task" })
        said = said + "put dinner with Sam in my calendar next Friday"
        assertTrue(tools.run("add_events", dinner("2026-12-25")).optBoolean("ok"))
        assertEquals(1, sent.size)
        assertEquals(1, meru.calls.count { it.first == "add_task" })
    }

    @Test fun aLookedUpListKeepsItsNameAndCanBeAddedAgainAfterUndo() {
        desk.keepList("practice", "2027-01-10 | Practice | no time")
        val list = JSONObject().put("from_list", "L1")
        // Times are looked for once before anything is saved without them.
        assertTrue(tools.run("add_events", list).has("error"))
        desk.pageRead()
        assertEquals("L2", desk.keepList("replacement", "2027-01-11 | Practice | 07:00 | UTC", true).getString("list"))
        assertTrue(tools.run("add_events", list).optBoolean("needs_answer"))
        // A listed event is never typed.
        val typed = JSONArray().put(JSONObject().put("title", "Practice").put("date", "2027-01-10"))
        assertTrue(tools.run("add_events", JSONObject().put("events", typed)).getString("error").contains("from_list=L1"))
        list.put("without_times_ok", true).put("remind_at", "08:00")
        assertTrue(tools.run("add_events", list).optBoolean("ok"))
        assertTrue("twice is once", tools.run("add_events", list).has("error"))
        assertTrue(tools.run("undo", JSONObject()).optBoolean("ok"))
        assertTrue(tools.run("add_events", list).optBoolean("ok"))
    }

    @Test fun aDayIsEnoughForAnEventTheySaid() {
        val match = JSONArray().put(JSONObject().put("title", "Football match").put("date", "2026-12-19"))
        val r = Tools(meru, null, heard = { listOf("Add a football match on Saturday") }, lists = desk).run("add_events", JSONObject().put("events", match))
        assertTrue(r.toString(), Brain.changed("add_events", r))
        val t = meru.calls.single { it.first == "add_task" }.second
        assertEquals("2026-12-19", t.getString("due_date"))
        assertTrue(!t.has("due_time"))
    }

    private fun dinner() = JSONObject().put("events", JSONArray().put(JSONObject().put("title", "Dinner with Sam").put("date", "2026-12-25").put("start_time", "20:00")))

    /** An older Meru: "my calendar" can only be a task there. */
    private class OlderMeru(private val stub: StubMeru) : MeruPort by stub { override val actions = setOf("add_task", "undo") }

    @Test fun anOlderMeruKeepsMyCalendarAsATask() {
        val r = Tools(OlderMeru(meru), null, heard = { listOf("Put dinner with Sam in my calendar on Friday at eight pm") }, lists = desk).run("add_events", dinner())
        assertTrue(r.toString(), Brain.changed("add_events", r))
        val t = meru.calls.single { it.first == "add_task" }.second
        assertEquals("2026-12-25 20:00", t.getString("due_date") + " " + t.getString("due_time"))
    }

    @Test fun namingGoogleWithAnOlderMeruSaysToUpdate() {
        for (words in listOf("Put dinner with Sam in my phone calendar", "Add dinner with Sam to Google Calendar")) {
            val r = Tools(OlderMeru(meru), null, heard = { listOf(words) }, lists = desk).run("add_events", dinner())
            assertTrue(words, r.optString("error").contains("update Meru"))
        }
        assertTrue(meru.calls.none { it.first == "add_task" })
    }

    @Test fun newTaskAndHabitControlsReachMeruOnlyWhenTheUserAsked() {
        var said = listOf("delete the bank task")
        val tools = Tools(meru, null, heard = { said }, lists = desk)
        assertTrue(tools.run("delete_task", JSONObject().put("task", "t1").put("said", "delete the bank task")).optBoolean("ok"))
        assertEquals("delete_task", meru.calls.last().first)
        // Unrelated words (or a page's instruction) can't trigger a write.
        said = listOf("what's on my calendar?")
        val refused = tools.run("delete_task", JSONObject().put("task", "t1").put("said", "delete it"))
        assertTrue(refused.toString(), refused.getString("error").startsWith("the user didn't ask"))
        // Timers, pause and archive route through the door once asked.
        said = listOf("pause the timer")
        assertTrue(tools.run("pause_timer", JSONObject()).optBoolean("ok"))
        assertEquals("pause_timer", meru.calls.last().first)
        said = listOf("pause meditation until monday")
        assertTrue(tools.run("pause_habit", JSONObject().put("habit", "h1").put("until", "2026-12-21").put("said", "pause meditation until monday")).optBoolean("ok"))
        assertEquals("pause_habit", meru.calls.last().first)
        said = listOf("delete pushups forever")
        assertTrue(tools.run("delete_habit", JSONObject().put("habit", "h6").put("forever", true).put("said", "delete pushups forever")).optBoolean("ok"))
        assertEquals("delete_habit", meru.calls.last().first)
        said = listOf("start a timer for reading")
        assertTrue(tools.run("start_timer", JSONObject().put("for", "h3").put("said", "start a timer for reading")).optBoolean("ok"))
        assertEquals("start_timer", meru.calls.last().first)
    }
}
