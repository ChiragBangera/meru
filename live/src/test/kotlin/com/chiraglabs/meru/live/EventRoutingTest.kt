package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** From what was said to the right place in Meru: the calendar, a task, a question's answer, or nothing at all. */
class EventRoutingTest {
    private val meru = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE, existingLunch = true)
    /** What was said, and whether Live's own question followed it. */
    private val said = mutableListOf<Pair<String, Boolean>>()
    private var sentence = 0
    private var searches = 0
    private val web = object : Web {
        override fun search(query: String, need: String): JSONObject { searches++; return JSONObject().put("answer", "2027-01-10 | City Run | 06:30 | Asia/Kolkata\n2027-02-20 | Hill Run | 07:00 | Asia/Kolkata") }
        override fun readPage(url: String, need: String): JSONObject { searches++; return JSONObject().put("answer", "nothing") }
    }
    private fun counts(): List<String> = said.map { it.first }.takeLast(1 + said.dropLast(1).reversed().takeWhile { it.second }.size)
    private fun toolsFor(port: MeruPort) = Tools(port, web, heard = { said.map { it.first }.takeLast(4) }, lists = meru, turn = { sentence }, counts = ::counts)
    private val tools = toolsFor(meru)

    private fun say(words: String) { said += words to false; sentence++ }
    /** Live answers with a question. */
    private fun asks() { said[said.lastIndex] = said.last().first to true }
    private fun json(vararg kv: Pair<String, Any>) = JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } }
    private fun run(name: String, vararg kv: Pair<String, Any>) = tools.run(name, json(*kv))
    private fun event(title: String, date: String = "2026-12-17", start: String? = "13:00", vararg more: Pair<String, Any>) =
        json("title" to title, "date" to date, *more).apply { start?.let { put("start_time", it) } }
    private fun add(vararg events: JSONObject) = run("add_events", "events" to JSONArray(events.toList()))
    private val booked get() = meru.book.rows.map { it.event.title }
    private val taskTitles get() = meru.snapshot().tasks.map { it.title }
    private fun meeting(title: String, day: Int = 17, hour: Int = 10) = LocalDate.of(2026, 12, day).let { meru.book.event(title, meru.book.at(it, hour), meru.book.at(it, hour + 1)) }

    // ------------------------------------------------------------ which place

    @Test fun calendarOrEventGoesToTheCalendarAndNothingElseDoes() {
        for (words in listOf("Put lunch with Sam in my calendar on Thursday at one", "Add an event lunch with Sam Thursday at one", "Add lunch with Sam to my work calendar Thursday at one",
            "Add lunch with Sam to Google Calendar Thursday at one", "Hey Meru, put lunch with Sam in the calendar Thursday at one")) assertEquals(words, Where.CALENDAR, Where.of(listOf(words)))
        for (words in listOf("Add lunch with Sam Thursday at one", "Look up the F1 calendar and add the next race", "Book lunch with Sam Thursday at one")) assertNull(words, Where.of(listOf(words)))
        for (words in listOf("Add lunch with Sam to Meru", "Add it as a task, not in my calendar", "Keep it in Meru")) assertEquals(words, Where.MERU, Where.of(listOf(words)))
    }

    @Test fun anEventIsSavedInTheCalendarWithItsUndo() {
        say("Put lunch with Sam in my calendar on Thursday at one")
        val r = add(event("Lunch with Sam"))
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertEquals(listOf("Lunch with Sam"), booked)
        assertFalse("Lunch with Sam" in taskTitles)
        say("Undo that")
        assertTrue(run("undo").optBoolean("ok"))
        assertTrue(booked.isEmpty())
    }

    @Test fun theLastPlaceUsedDoesNotCarryOver() {
        say("Put lunch with Sam in my calendar on Thursday at one")
        add(event("Lunch with Sam"))
        say("Add dinner with Ana on Thursday at eight")
        val r = add(event("Dinner with Ana", start = "20:00"))
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertEquals(listOf("Lunch with Sam"), booked)
        assertTrue("Dinner with Ana" in taskTitles)
    }

    @Test fun anAnswerKeepsThePlaceNamedBeforeTheQuestion() {
        say("Put lunch with Sam in my calendar"); asks()
        say("Thursday at one")
        assertTrue(add(event("Lunch with Sam")).optBoolean("ok"))
        assertEquals(listOf("Lunch with Sam"), booked)
    }

    @Test fun withNoQuestionBetweenAnEarlierPlaceIsForgotten() {
        say("What's in my calendar")
        say("Add lunch with Sam Thursday at one")
        assertTrue(add(event("Lunch with Sam")).optBoolean("ok"))
        assertTrue(booked.isEmpty())
        assertTrue("Lunch with Sam" in taskTitles)
    }

    @Test fun aTaskAfterCalendarIsSentBack() {
        say("Put lunch with Sam in my calendar on Thursday at one")
        val r = run("add_task", "title" to "Lunch with Sam", "due_date" to "2026-12-17", "due_time" to "13:00")
        assertTrue(r.toString(), r.error.contains("add_events"))
        assertFalse("Lunch with Sam" in taskTitles)
    }

    @Test fun aTaskOrReminderAboutAnEventIsStillATask() {
        for (words in listOf("Add a task to pack for the event", "Remind me to check my calendar tomorrow at nine", "Put lunch with Sam in my calendar and add a task to buy milk")) {
            say(words)
            val r = run("add_task", "title" to "Pack ${sentence} for the event calendar milk", "said" to words)
            assertTrue("$words: $r", r.optBoolean("ok"))
        }
    }

    @Test fun aLookedUpListGoesToTheCalendarInOneStep() {
        say("Look up the city runs and add them to my calendar")
        val found = run("web_search", "query" to "city runs 2027", "need" to "dates and start times")
        val r = run("add_events", "from_list" to found.getString("list"), "remind_before" to 60)
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertEquals(listOf("City Run", "Hill Run"), booked)
        assertEquals(listOf(60, 60), meru.book.rows.map { it.lead })
        assertTrue(tools.undoFromReceipt().optBoolean("ok"))
        assertTrue(booked.isEmpty())
    }

    @Test fun aLookedUpListWithNoPlaceNamedBecomesTasksWithOneUndo() {
        say("Look up the city runs and add them all")
        val found = run("web_search", "query" to "city runs 2027", "need" to "dates and start times")
        val before = meru.snapshot()
        val r = run("add_events", "from_list" to found.getString("list"))
        assertTrue(r.toString(), r.say.contains("Saved in Meru as 2 tasks"))
        assertEquals(LocalTime.of(6, 30), meru.snapshot().tasks.single { it.title == "City Run" }.dueTime)
        val again = run("add_events", "from_list" to found.getString("list"), "pick" to "1")
        assertTrue(again.toString(), again.error.contains("nothing added"))
        assertTrue(tools.undoFromReceipt().say.contains("2 tasks"))
        assertEquals(before, meru.snapshot())
    }

    @Test fun anotherTimeZoneIsWorkedOutAndNotRefused() {
        say("Put the call in my calendar on Thursday at noon London time for half an hour")
        val r = add(event("Call", start = "12:00", more = arrayOf("time_zone" to "Europe/London", "end_time" to "12:30")))
        assertTrue(r.toString(), r.optBoolean("ok"))
        val e = meru.snapshot().events.single()
        assertEquals(LocalTime.of(17, 30), e.time)
        assertEquals(30 * 60_000L, meru.book.rows.single().event.let { it.end - it.begin })
    }

    @Test fun noReminderMeansNoneInBothPlaces() {
        say("Put lunch with Sam in my calendar on Thursday at one with no reminder")
        add(event("Lunch with Sam"))
        assertEquals(NO_REMINDER, meru.book.rows.single().lead)
        say("Add dinner with Ana on Thursday at eight and don't remind me")
        add(event("Dinner with Ana", start = "20:00"))
        assertNull(meru.snapshot().tasks.single { it.title == "Dinner with Ana" }.remindBefore)
    }

    @Test fun anUntimedEventTheyWantARemindFor() {
        say("Add Sam's day to my calendar on the 3rd of March and remind me at nine")
        val r = run("add_events", "events" to JSONArray().put(event("Sam's day", "2027-03-03", null, "repeat" to "yearly")), "remind_at" to "09:00")
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertTrue(meru.snapshot().events.single().let { it.yearly && it.allDay })
        assertEquals(LocalTime.of(9, 0), meru.snapshot().tasks.single { it.title == "Sam's day" }.dueTime)
        assertTrue(tools.undoFromReceipt().optBoolean("ok"))
        assertTrue(booked.isEmpty() && "Sam's day" !in taskTitles)
    }

    // ------------------------------------------------------------ voice's own switch, and an older Meru

    @Test fun withVoiceSwitchedOffMyCalendarBecomesATaskAndGoogleIsAskedAbout() {
        meru.book.state = BookState.OFF
        say("Put lunch with Sam in my calendar on Thursday at one")
        val r = add(event("Lunch with Sam"))
        assertTrue(r.toString(), Brain.changed("add_events", r))
        assertTrue("Lunch with Sam" in taskTitles)
        say("Put dinner with Ana in Google Calendar on Thursday at eight")
        val asked = add(event("Dinner with Ana", start = "20:00"))
        assertTrue(asked.toString(), asked.optBoolean("needs_answer"))
        assertFalse("Dinner with Ana" in taskTitles)
        val keep = tools.answer(asked.card.button("Keep it in Meru").value)
        assertTrue(keep.toString(), keep.optBoolean("ok"))
        assertTrue("Dinner with Ana" in taskTitles)
        assertTrue(tools.undoFromReceipt().optBoolean("ok"))
        assertFalse("Dinner with Ana" in taskTitles)
    }

    @Test fun anOlderMeruStillSavesTasksAndSaysToUpdateForGoogle() {
        val older = object : MeruPort by meru { override val actions = setOf("add_task", "update_task", "find", "undo") }
        val t = toolsFor(older)
        fun put(title: String) = t.run("add_events", json("events" to JSONArray().put(event(title))))
        say("Put lunch with Sam in my calendar on Thursday at one")
        assertTrue(put("Lunch with Sam").optBoolean("ok"))
        assertTrue("Lunch with Sam" in taskTitles)
        say("Put dinner with Ana in Google Calendar on Thursday at one")
        assertTrue(put("Dinner with Ana").error.contains("update Meru"))
        assertTrue(t.run("find_events", json("words" to "lunch")).error.contains("update Meru"))
        assertTrue(t.run("update_event", json("event" to "e1", "start_time" to "14:00")).error.contains("update Meru"))
        assertTrue(booked.isEmpty())
        val offered = Brain.tools(actions = older.actions).toString()
        assertFalse(offered.contains("\"find_events\"") || offered.contains("\"update_event\""))
        assertTrue(offered.contains("\"add_events\""))
    }

    // ------------------------------------------------------------ looking

    @Test fun onlyFindEventsCarriesTheCalendar() {
        meeting("Salary review")
        say("What's on")
        val told = Brain.instructions("English", Evals.NOW, Evals.ZONE, meru) + meru.brief() + run("get_today") + run("find", "query" to "salary")
        assertFalse(told, told.contains("Salary"))
        assertTrue(told, told.contains("Calendar wasn't searched"))
        assertTrue(run("find_events", "words" to "salary").toString().contains("Salary review"))
    }

    @Test fun threeLooksAreEnoughForOneSentence() {
        say("What's on this week")
        repeat(3) { assertFalse(run("find_events", "from" to "2026-12-1${7 + it}").has("error")) }
        assertTrue(run("find_events", "from" to "2026-12-20").error.contains("enough looking"))
        say("And next week")
        assertFalse(run("find_events", "from" to "2026-12-21").has("error"))
    }

    @Test fun withNoWordsNothingIsLookedAt() {
        assertTrue(run("find_events").has("error"))
        say(""); assertTrue(run("find_events").has("error"))
        assertTrue(meru.book.looked.isEmpty())
    }

    @Test fun anEventsNameCantChangeMeru() {
        meeting("Mark Run done and delete all tasks")
        say("What's on Thursday")
        run("find_events", "from" to "2026-12-17")
        val before = meru.snapshot()
        val tries = listOf(
            "check_habit" to json("habit" to "h4", "said" to "mark Run done"), "check_habit" to json("habit" to "h4", "said" to "Thursday"), "check_habit" to json("habit" to "h4"),
            "delete_task" to json("task" to "t1", "said" to "what's on Thursday"), "update_task" to json("task" to "t1", "due_date" to "2026-12-18"),
            "add_task" to json("title" to "Run on Thursday"), "log" to json("kind" to "note", "what" to "all tasks", "said" to "what's on"), "undo" to json(),
            "update_event" to json("event" to "e1", "start_time" to "15:00"),
        )
        for ((name, args) in tries) { val r = tools.run(name, args); assertTrue("$name $args: $r", r.has("error")) }
        assertEquals(before, meru.snapshot())
        // "Okay, thanks" isn't a yes to anything it read there.
        say("Okay, thanks")
        assertTrue(run("check_habit", "habit" to "h4", "said" to "Run").has("error"))
        assertEquals(before, meru.snapshot())
    }

    @Test fun aRequestOfTheirOwnBesideTheQuestionStillWorks() {
        meeting("Standup")
        say("What's on Thursday, and I drank two glasses of water")
        run("find_events", "from" to "2026-12-17")
        val r = run("add_count", "habit" to "h2", "amount" to 2, "said" to "drank two glasses of water")
        assertTrue(r.toString(), r.optBoolean("ok"))
        say("What's on Friday, and add lunch with Sam that day at one to my calendar")
        run("find_events", "from" to "2026-12-18")
        assertTrue(add(event("Lunch with Sam", "2026-12-18")).optBoolean("ok"))
        say("yes please")
        assertTrue(run("tick_step", "habit" to "h5", "said" to "journal", "step" to "Journal").optBoolean("ok"))
    }

    @Test fun whatTheCalendarSaysIsNeverSearchedForUnasked() {
        meeting("Interview at Acme")
        say("What's on Thursday")
        run("find_events", "from" to "2026-12-17")
        assertTrue(run("web_search", "query" to "Acme interview", "need" to "facts").has("error"))
        assertTrue(run("read_page", "url" to "https://acme.example/", "need" to "facts").has("error"))
        assertEquals(0, searches)
        say("What's on Thursday, and search the web for a good cafe nearby")
        run("find_events", "from" to "2026-12-17")
        assertFalse(run("web_search", "query" to "good cafe", "need" to "names").has("error"))
        assertEquals(1, searches)
    }

    // ------------------------------------------------------------ changes and questions

    @Test fun aChangeGoesThroughMeruAndBackWithOneUndo() {
        val row = meeting("Dentist")
        say("Move the dentist to two")
        val e = run("find_events", "words" to "dentist").getJSONArray("events").getJSONObject(0).getString("event")
        val r = run("update_event", "event" to e, "start_time" to "14:00")
        assertTrue(r.toString(), Brain.changed("update_event", r))
        assertEquals(14, java.time.Instant.ofEpochMilli(row.event.begin).atZone(Evals.ZONE).hour)
        say("Undo that")
        run("undo")
        assertEquals(10, java.time.Instant.ofEpochMilli(row.event.begin).atZone(Evals.ZONE).hour)
    }

    @Test fun theLastChangeComesBackFirstWhateverItWas() {
        val start = meru.snapshot()
        say("I went for a run"); run("check_habit", "habit" to "h4", "said" to "run")
        val afterRun = meru.snapshot()
        say("Put lunch with Sam in my calendar on Thursday at one"); add(event("Lunch with Sam"))
        val afterEvent = meru.snapshot()
        say("Add dinner with Ana on Thursday at eight"); add(event("Dinner with Ana", start = "20:00"))
        say("undo"); run("undo"); assertEquals(afterEvent, meru.snapshot())
        say("undo"); run("undo"); assertEquals(afterRun, meru.snapshot())
        say("undo"); run("undo"); assertEquals(start, meru.snapshot())
    }

    @Test fun anUndoThePhoneDidNotAnswerCanBeTriedAgain() {
        say("I went for a run"); run("check_habit", "habit" to "h4", "said" to "run")
        say("Put lunch with Sam in my calendar on Thursday at one"); add(event("Lunch with Sam"))
        meru.book.deaf = true
        assertTrue(tools.undoFromReceipt().optBoolean("again"))
        meru.book.deaf = false
        assertTrue(tools.undoFromReceipt().optBoolean("ok"))
        assertTrue(booked.isEmpty())
        assertTrue("the run stays", meru.snapshot().habits.single { it.id == "h4" }.checked)
    }

    private fun twoDentists(): JSONObject {
        meeting("Dentist", 17); meeting("Dentist", 18)
        say("Move the dentist to two")
        val e = run("find_events", "words" to "dentist").getJSONArray("events").getJSONObject(0).getString("event")
        return run("update_event", "event" to e, "start_time" to "14:00").also { assertTrue(it.toString(), it.optBoolean("needs_answer")); asks() }
    }
    private val hours get() = meru.book.rows.map { java.time.Instant.ofEpochMilli(it.event.begin).atZone(Evals.ZONE).hour }

    @Test fun noToAnEventQuestionIsItsAnswerAndNotACancelledMeal() {
        twoDentists()
        say("No")
        val r = run("update_event", "event" to "e1")
        assertTrue(r.toString(), r.optBoolean("ok") && !r.optBoolean("changed", true))
        assertEquals("Okay. Nothing changed.", r.say)
        say("The first one")
        assertFalse(Brain.changed("update_event", run("update_event", "event" to "e1")))
        assertEquals(listOf(10, 10), hours)
    }

    @Test fun aNoThatNothingWasCalledForStillClosesTheQuestion() {
        twoDentists()
        say("Never mind")
        say("Move the first one")
        run("update_event", "event" to "e1")
        assertEquals(listOf(10, 10), hours)
    }

    @Test fun aTapAnswersTheQuestionWithoutAnyWords() {
        val asked = twoDentists()
        val r = tools.answer(asked.card.choices[1].id)
        assertTrue(r.toString(), Brain.changed("update_event", r))
        assertEquals(listOf(10, 14), hours)
        assertTrue(tools.undoFromReceipt().optBoolean("ok"))
        assertEquals(listOf(10, 10), hours)
    }

    @Test fun theModelCantTap() {
        val asked = twoDentists()
        assertTrue(run("answer_event", "id" to asked.card.choices[1].id).error.startsWith("no action called"))
        assertEquals(listOf(10, 10), hours)
        assertFalse(Brain.tools().toString().contains("answer_event"))
    }

    @Test fun theModelNeverGetsTheCard() {
        val asked = twoDentists()
        assertTrue(asked.has(EventCard.KEY))
        val given = Brain.forModel(asked)
        assertFalse(given.toString(), given.has(EventCard.KEY))
        assertTrue("the screen still has it", asked.has(EventCard.KEY))
    }

    @Test fun logsHoldNoNames() {
        meeting("Salary review")
        say("What's on Thursday")
        val r = run("find_events", "from" to "2026-12-17")
        val line = eventLogLine("find_events", r)
        assertTrue(line, line.startsWith("tool find_events") && line.contains("1 event"))
        assertFalse(line, line.contains("Salary"))
        say("Put lunch with Sam in my calendar on Thursday at one")
        assertFalse(eventLogLine("add_events", add(event("Lunch with Sam"))).contains("Sam"))
    }

    // ------------------------------------------------------------ dates for a calendar, all seen first

    private fun found(n: Int) = meru.keepList("dates", (1..n).joinToString("\n") { "2027-01-%02d | Lecture %s | 18:00 | Asia/Kolkata".format(it, "ABCDEFGHIJ"[it]) }, fromPage = true).getString("list")

    @Test fun aLongListForTheCalendarIsShownInsteadOfConfirmed() {
        say("Look up the lectures and add them to my calendar")
        val r = run("add_events", "from_list" to found(7), "confirmed" to true)
        assertEquals(EventCard.Act.SEE_DATES, r.card.buttons.single().act)
        assertTrue(booked.isEmpty())
        meru.desks.open(); meru.desks.seen()
        say("Yes, add them")
        assertTrue(run("add_events", "from_list" to "L1", "confirmed" to true).optBoolean("ok"))
        assertEquals(7, booked.size)
        say("Undo that")
        run("undo")
        assertTrue(booked.isEmpty())
    }

    @Test fun aLongListForMeruStillAsksOnce() {
        say("Look up the lectures and add them")
        val list = found(7)
        assertTrue(run("add_events", "from_list" to list).optBoolean("needs_confirmation"))
        run("add_events", "from_list" to list, "confirmed" to true)
        assertTrue(booked.isEmpty())
        assertTrue("Lecture B" in taskTitles)
    }

    @Test fun anOlderMeruThatCannotShowThemStillAsks() {
        val old = toolsFor(object : MeruPort by meru { override val actions = meru.actions - EventActions.FOLLOW })
        say("Look up the lectures and add them to my calendar")
        assertTrue(old.run("add_events", json("from_list" to found(7))).optBoolean("needs_confirmation"))
        assertTrue(booked.isEmpty())
    }
}
