package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

/** The app's own checks around the model: sources, claims, events, lookups, and no hints. */
class BrainTest {
    private fun meru() = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE)

    // ------------------------------------------------------------ facts must be in the source

    @Test fun aDateTheSourceNeverShowsIsDropped() {
        // What happened on 15 Dec: a listing for 11 November, answered as "today, 22:00".
        val page = "PVR Nexus Mall · Wed 11 Nov · Ramayana (3D)(Hindi) · 10:00 PM · 07:15 PM"
        val g = Grounding.check("2026-12-15 | Ramayana (3D) at PVR Nexus Mall | 22:00 | Asia/Kolkata", page)
        assertEquals(1, g.dropped.size)
        assertTrue(g.answer, g.answer.startsWith("MISSING"))
    }

    @Test fun datesAndTimesInCommonSpellingsAreKept() {
        val page = """
            Round 1 · Sunday 7th March 2027 · Race 14:00 local
            Mar 21, 2027 - start 3 pm
            Shakedown 29-30 January 2027
            Final on 10/07/2027 at 2.00 p.m.
        """.trimIndent()
        val lines = """
            2027-03-07 | Round 1 | 14:00 | Europe/Madrid
            2027-03-21 | Round 2 | 15:00 | Europe/London
            2027-01-29 | Shakedown | no time | 2027-01-30
            2027-07-10 | Final | 14:00 | Europe/London
        """.trimIndent()
        val g = Grounding.check(lines, page)
        assertTrue(g.dropped.toString(), g.dropped.isEmpty())
    }

    @Test fun aTimeTheSourceNeverShowsIsDropped() {
        val g = Grounding.check("2027-03-07 | Round 1 | 13:00 | Europe/Madrid", "Round 1 on 7 March 2027 at 14:00")
        assertEquals(listOf("Round 1 (time not in source)"), g.dropped)
    }

    // ------------------------------------------------------------ claims

    @Test fun claimsOfAChangeAreSpottedButQuestionsAreNot() {
        assertTrue(Claims.found("Awesome. I've set up your Lunges habit with a daily target of 25."))
        assertTrue(Claims.found("You're right. I'll set a reminder for 9 PM so you can get ready."))
        assertTrue(Claims.found("My apologies! I’ll add them without the early reminders instead."))
        assertFalse(Claims.found("Would you like me to set up a new habit for squats?"))
        assertFalse(Claims.found("I couldn't find any upcoming showtimes."))
        assertFalse(Claims.found("I found the schedule, but it doesn't list start times."))
        assertFalse(Claims.found("Should I add them with a reminder?"))
    }

    // ------------------------------------------------------------ events

    @Test fun relativeDaysInUserWordsFixAnOffByOneModelDate() {
        val m = meru()
        val said = mutableListOf("Add a task to buy milk tomorrow at five pm")
        val t = Tools(m, null, heard = { said })
        val added = t.run("add_task", JSONObject().put("title", "Buy milk").put("due_date", "2026-12-15").put("due_time", "17:00"))
        assertTrue(added.toString(), added.optBoolean("ok"))
        assertTrue(added.getString("say"), added.getString("say").contains("tomorrow at 5:00 PM"))
        said += "Move Buy groceries to tomorrow"
        val moved = t.run("update_task", JSONObject().put("task", "t3").put("due_date", "2026-12-15"))
        assertTrue(moved.toString(), moved.getString("say").contains("due tomorrow"))
        val m2 = meru()
        val said2 = mutableListOf("Add an event for a meeting tomorrow at 2 pm")
        val t2 = Tools(m2, null, heard = { said2 })
        val events = JSONArray().put(JSONObject().put("title", "Meeting").put("date", "2026-12-15").put("start_time", "14:00"))
        val ev = t2.run("add_events", JSONObject().put("events", events))
        assertTrue(ev.toString(), ev.optBoolean("ok") && ev.getString("say").contains("tomorrow 14:00"))
        // "The day after tomorrow" is two days on.
        val said3 = mutableListOf("Add a task to pack the day after tomorrow")
        val m3 = meru()
        val t3 = Tools(m3, null, heard = { said3 })
        val far = t3.run("add_task", JSONObject().put("title", "Pack"))
        assertTrue(far.toString(), far.getString("say").contains("Thu 17 Dec"))
    }

    /** 24 Dec 2026, on the phone: the task for Sunday was saved for tomorrow, because the sentence had a "tomorrow" too. */
    @Test fun eachTaskKeepsItsOwnDayWhenASentenceNamesTwo() {
        val sunday = Evals.NOW.toLocalDate().with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.SUNDAY))
        val today = Evals.NOW.toLocalDate()
        fun add(words: String, day: java.time.LocalDate?): String? {
            val m = meru()
            val before = m.snapshot().tasks.map { it.id }
            val r = Tools(m, null, heard = { listOf(words) }).run("add_task", JSONObject().put("title", "Scan the photos").apply { day?.let { put("due_date", it.toString()) } })
            assertTrue(r.toString(), r.optBoolean("ok"))
            return m.snapshot().tasks.first { it.id !in before }.dueDate?.toString()
        }
        val two = "Add a task to buy a washer tomorrow, and another to scan the photos on Sunday"
        assertEquals("$sunday", add(two, sunday))
        assertEquals("${today.plusDays(1)}", add(two, today.plusDays(1)))
        assertEquals("$today", add("Add a task to scan the photos today and one to call Sam tomorrow", today))
        assertEquals("${today.plusDays(1)}", add("Add a task to scan the photos tomorrow", today))
    }

    @Test fun alwaysJustLogItIsAboutTheMealJustSaved() {
        val m = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE, existingLunch = true)
        val said = mutableListOf("I had lunch")
        val t = Tools(m, null, heard = { said })
        assertEquals("lunch", t.run("log", JSONObject().put("kind", "meal").put("label", "lunch")).optString("checked_meal"))
        said += "Always just log it"
        // Even if the model sends it as another meal, it is about the one just saved.
        val r = t.run("log", JSONObject().put("kind", "meal").put("choice", "log").put("label", "lunch"))
        assertTrue(r.toString(), r.getString("say").contains("always just log Lunch", true))
        assertTrue(!m.snapshot().habits.first { it.id == "hLunch" }.complete)
        said += "I had lunch"
        val again = t.run("log", JSONObject().put("kind", "meal").put("label", "lunch"))
        assertTrue(again.toString(), again.optBoolean("ok") && !again.has("checked_meal"))
    }

    @Test fun justLogItNeverLogsASecondSnack() {
        val m = meru()
        val said = mutableListOf("I had a snack.")
        val t = Tools(m, null, heard = { said })
        assertTrue(t.run("log", JSONObject().put("kind", "snack")).optBoolean("ok"))
        said += "Just log it."
        val r = t.run("log", JSONObject().put("kind", "snack").put("said", "Just log it."))
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertEquals(1, m.snapshot().dayLog.size)
        assertTrue(m.snapshot().habits.none { it.title.contains("snack", true) })
    }

    @Test fun anExplicitNewHabitCanShareAStepName() {
        val m = meru()
        val said = mutableListOf("Create a habit called Journaling")
        val tools = Tools(m, null, heard = { said })
        val r = tools.run("add_habit", JSONObject().put("title", "Journaling").put("kind", "check"))
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertTrue(m.snapshot().habits.any { it.title == "Journaling" })
        // Without an explicit new-habit request the step guard still applies.
        val m2 = meru()
        val said2 = mutableListOf("I did my journal habit")
        val t2 = Tools(m2, null, heard = { said2 })
        val r2 = t2.run("add_habit", JSONObject().put("title", "Journal").put("kind", "check"))
        assertTrue(r2.has("error"))
    }

    @Test fun aShortReplyToTheReminderQuestionCanAddTheEvent() {
        fun asked(): Triple<FakeMeru, MutableList<String>, Tools> {
            val m = meru()
            m.keepList("x", "2027-02-20 | Hill Rally 2027, Stage 1 | no time")
            m.pageRead()
            val said = mutableListOf("Add the hill rally")
            val tools = Tools(m, null, heard = { said })
            val ask = tools.run("add_events", JSONObject().put("from_list", "L1"))
            assertTrue(ask.toString(), ask.optBoolean("needs_answer"))
            assertTrue(m.snapshot().events.isEmpty())
            return Triple(m, said, tools)
        }
        val (m, said, tools) = asked()
        said += "Nine am"
        val r = tools.run("add_events", JSONObject().put("from_list", "L1").put("without_times_ok", true).put("remind_at", "09:00"))
        assertTrue(r.toString(), r.optBoolean("ok"))
        val saved = m.snapshot().tasks.single { it.title.startsWith("Hill Rally") }
        assertEquals("the time is a reminder, and says so", LocalTime.of(9, 0) to "time TBC", saved.dueTime to saved.notes)
        // A bare "no" to the reminder question is not a meal cancellation: the model calls with none.
        val (m2, said2, t2) = asked()
        said2 += "No"
        val r2 = t2.run("add_events", JSONObject().put("from_list", "L1").put("without_times_ok", true).put("remind_at", "none"))
        assertTrue(r2.toString(), r2.optBoolean("ok") && m2.snapshot().tasks.single { it.title.startsWith("Hill Rally") }.dueTime == null)
    }

    @Test fun aNoReminderAnswerIsKeptWhenTheModelOmitsRemindAt() {
        val m = meru()
        m.keepList("x", "2027-02-20 | Hill Rally 2027, Stage 1 | no time")
        m.pageRead()
        val said = mutableListOf("Add the hill rally")
        val tools = Tools(m, null, heard = { said })
        assertTrue(tools.run("add_events", JSONObject().put("from_list", "L1")).optBoolean("needs_answer"))
        said += "No reminder."
        val r = tools.run("add_events", JSONObject().put("from_list", "L1").put("without_times_ok", true))
        assertTrue(r.toString(), r.optBoolean("ok"))
        val e = m.snapshot().tasks.single { it.title.startsWith("Hill Rally") }
        assertTrue("added a reminder nobody asked for", e.dueTime == null && e.remindBefore == null)
    }

    @Test fun retypedEventsAreDroppedWhenAddingFromTheList() {
        val m = meru()
        m.keepList("x", "2027-01-29 | Speed Series 2027 preseason test 1, Circuit A | no time\n2027-02-06 | Speed Series 2027 preseason test 2, Circuit B | no time")
        m.pageRead()
        val said = mutableListOf("Yes, add them to my calendar without times, and no reminder")
        val tools = Tools(m, null, heard = { said })
        val args = JSONObject().put("from_list", "L1").put("pick", "all").put("without_times_ok", true)
            .put("events", JSONArray().put(JSONObject().put("title", "Retyped").put("date", "2027-01-29")))
        val r = tools.run("add_events", args)
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertEquals(2, m.snapshot().events.size)
        assertTrue("typed copy should be dropped", !args.has("events"))
        assertTrue("no reminder should be saved", m.snapshot().events.all { it.remindBefore == null } && m.snapshot().tasks.none { "Speed" in it.title })
    }

    @Test fun anAddedEventCanBeChangedButOnlyTheCalendarDeletesIt() {
        val m = meru()
        m.keepList("x", "2027-01-10 | City Marathon 2027 | 06:30 | Asia/Kolkata")
        val said = mutableListOf("Add the City Marathon in January to my calendar and remind me an hour before")
        val tools = Tools(m, null, heard = { said })
        fun lead() = m.book.rows.single().lead
        val add = tools.run("add_events", JSONObject().put("from_list", "L1").put("remind_before", 60))
        assertTrue(add.toString(), add.optBoolean("ok"))
        assertEquals(60, lead())
        // A change of mind about what was just added is the user's own request, with no new lookup.
        said += "Actually, make the reminder for the City Marathon two hours before"
        val id = tools.run("find_events", JSONObject().put("words", "marathon")).getJSONArray("events").getJSONObject(0).getString("event")
        val r = tools.run("update_event", JSONObject().put("event", id).put("remind_before", 120))
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertEquals(120, lead())
        said += "Set the City Marathon to no reminder"
        assertTrue(tools.run("update_event", JSONObject().put("event", id).put("remind_before", -1)).optBoolean("ok"))
        assertEquals(NO_REMINDER, lead())
        said += "Delete the City Marathon"
        assertTrue(!Brain.changed("update_event", tools.run("update_event", JSONObject().put("event", id).put("delete", true))))
        assertEquals(1, m.snapshot().events.size)
    }

    @Test fun lookedUpEventsCantBeRetyped() {
        val m = meru()
        m.keepList("x", "2027-01-10 | City Marathon 2027 | 06:30 | Asia/Kolkata")
        val typed = JSONArray().put(JSONObject().put("title", "City Marathon").put("date", "2027-01-10").put("start_time", "06:30"))
        val r = Tools(m, null, heard = { listOf("Add the City Marathon to my calendar") }).run("add_events", JSONObject().put("events", typed))
        assertTrue(r.toString(), r.getString("error").contains("from_list=L1"))
    }

    @Test fun anEventTheUserTypesIsInTheirOwnTimeZone() {
        val m = meru()
        val e = JSONArray().put(JSONObject().put("title", "Dentist").put("date", "2026-12-18").put("start_time", "18:00"))
        Tools(m, null, heard = { listOf("Put the dentist in my calendar on Friday at six in the evening") }).run("add_events", JSONObject().put("events", e))
        assertEquals(LocalTime.of(18, 0), m.snapshot().events.single().time)
    }

    // ------------------------------------------------------------ the app's own second look

    @Test fun whenTimesAreMissingTheAppReadsAPageItself() {
        val m = meru()
        var reads = 0
        val web = object : Web {
            override fun search(query: String, need: String) = JSONObject()
                .put("answer", "2027-03-07 | Round 1, Circuit C | no time\nMISSING: start times")
                .put("sources", JSONArray().put(JSONObject().put("url", "https://www.instagram.com/p/x")).put(JSONObject().put("url", "https://example.test/calendar")))
            override fun readPage(url: String, need: String): JSONObject {
                reads++
                assertFalse("skips pages that need a login", url.contains("instagram"))
                return JSONObject().put("answer", "2027-03-07 | Round 1, Circuit C | 14:00 | Europe/Madrid")
            }
        }
        val r = Tools(m, web).run("web_search", JSONObject().put("query", "q").put("need", "n"))
        assertEquals(1, reads)
        assertEquals(0, r.getInt("without_time"))
        assertEquals("example.test", r.getString("via"))
        assertFalse("no source lists for the model to re-read", r.has("sources"))
    }

    // ------------------------------------------------------------ no hints

    /**
     * What the assistant reads must stay general: no named sites, no topics from tests, evals or
     * fixtures, no phrases from the test script. Add words here whenever a new test topic appears.
     */
    @Test fun theAssistantIsGivenNoHints() {
        // The user's own data (the summary of their day) is theirs, not a hint: only the fixed text is checked.
        val m = meru()
        val read = (Brain.instructions("English", Evals.NOW, Evals.ZONE, m).replace(m.brief(), "") + Brain.tools().toString()).lowercase()
        val banned = listOf(
            "f1", "formula", "grand prix", "motogp", "wimbledon", "cricket", "india", "madrid", "coldplay", "ramayana", "cinema", "movie",
            "f1calendar", "bookmyshow", "district.in", "wikipedia", "rally", "marathon", "festival", "speed series",
            "squat", "lunge", "pushup", "glasses", "mum", "sam's", "birthday", "plumber", "passport", "milk", "accent",
        )
        val found = banned.filter { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(read) }
        assertTrue("hints found in what the assistant reads: $found", found.isEmpty())
    }

    @Test fun theModelIsToldToActNotToAskPermission() {
        val told = Brain.instructions("English", Evals.NOW, Evals.ZONE, meru())
        assertTrue(told.contains("Never ask whether"))
        listOf("then WAIT", "Relay its question", "choice check, log or cancel").forEach { assertFalse(it, told.contains(it)) }
    }

    @Test fun silenceAndGoodbyeAreAlwaysOffered() {
        for (tools in listOf(Brain.tools(), Brain.tools(report = false, actions = setOf("get_today")))) {
            val names = (0 until tools.length()).map { tools.getJSONObject(it).getString("name") }
            assertTrue("$names", names.containsAll(listOf("stay_silent", "end_call")))
        }
    }

    @Test fun anUnfinishedSentenceIsNotAskedAbout() {
        val told = Brain.instructions("English", Evals.NOW, Evals.ZONE, meru())
        assertFalse(told.contains("incomplete"))
        assertTrue(told.contains("call stay_silent and change nothing"))
    }

    @Test fun quietInstructionIsOnlySentWhenTalkBackIsOff() {
        val m = meru()
        assertTrue(Brain.instructions("English", Evals.NOW, Evals.ZONE, m, talkBack = false).contains("Talk back off"))
        assertFalse(Brain.instructions("English", Evals.NOW, Evals.ZONE, m, talkBack = true).contains("Talk back off"))
    }

    @Test fun whatIsReadEveryTurnStaysSmall() {
        val all = meru().let { m -> object : MeruPort by m { override val actions = m.actions + PlanActions.NAME } }
        val instructions = Brain.instructions("English", Evals.NOW, Evals.ZONE, all)
        // As sent on the phone with the user's Meru (the evals add update_event for pretend events).
        val tools = Brain.tools().toString()
        // About 4 characters a token: keep the fixed part near 2,500 tokens. Raised from 10,000 to 10,100
        // on 17 Dec 2026 for report (it replaced get_stats and answers every question about the past);
        // the pretend Meru's brief here also carries 38 characters a real session doesn't.
        // 10,200 since 17 Dec 2026: add_task and update_task take remind_before (default 10 minutes early).
        // 10,750 since 17 Dec 2026: one log action for sleep, waking, meals and notes (merged from two to save ~280).
        // 14,965 on 24 Dec 2026, with an open call: 1,000 characters of older text went for what it needs.
        // 14,991 with what a plan can be asked for.
        // 15,000: the voice mirrors the app's task and habit controls (timers, pause/resume/delete, plan/reminder,
        // checklist removal, task clearing/tags) and every tool says how to resolve the right item first.
        assertTrue("instructions ${instructions.length} + tools ${tools.length} chars", instructions.length + tools.length < 15_000)
    }

    @Test fun whatWasDoneCanBeGivenItsDay() {
        val tools = Brain.tools()
        for (name in listOf("check_habit", "add_count", "log_minutes", "tick", "log")) {
            val tool = (0 until tools.length()).map { tools.getJSONObject(it) }.single { it.getString("name") == name }
            val date = tool.getJSONObject("parameters").getJSONObject("properties").optJSONObject("date")
            assertEquals(name, "STRING", date?.optString("type"))
        }
        assertTrue(Brain.instructions("English", Evals.NOW, Evals.ZONE, meru()).contains("date only if it wasn't done today"))
    }

    @Test fun aTaskCanBeGivenALength() {
        val tools = Brain.tools()
        for (name in listOf("add_task", "update_task")) {
            val tool = (0 until tools.length()).map { tools.getJSONObject(it) }.single { it.getString("name") == name }
            assertTrue(name, tool.getJSONObject("parameters").getJSONObject("properties").has("minutes"))
        }
        val m = meru()
        assertTrue(m.call("add_task", JSONObject().put("title", "Review slides").put("due_time", "18:00").put("minutes", 60)).getString("say").contains("for 60 minutes"))
        assertEquals(60, m.snapshot().tasks.last().minutes)
        m.call("update_task", JSONObject().put("task", m.snapshot().tasks.last().id).put("minutes", 90))
        assertEquals(90, m.snapshot().tasks.last().minutes)
    }

    @Test fun newToolsAreOfferedOnlyWhenTheConnectedMeruAnswersThem() {
        val old = Brain.tools(report = true, actions = setOf("report", "add_task", "update_task", "find")).toString()
        assertFalse("older Meru has no timer tools", old.contains("\"timer\""))
        assertFalse("older Meru can't delete tasks", old.contains("\"delete_task\""))
        assertFalse("older Meru can't pause habits", old.contains("\"habit_state\""))
        assertTrue(old.contains("\"add_task\"") && old.contains("\"find\""))
        val full = Brain.tools(report = true, actions = FakeMeru().actions).toString()
        listOf("timer", "habit_state", "tick", "delete_task").forEach { assertTrue("missing $it", full.contains("\"$it\"")) }
        val some = Brain.tools(report = true, actions = setOf("find", "start_timer", "stop_timer", "pause_habit")).toString()
        assertTrue(some, some.contains("start or stop") && !some.contains("resume"))
    }

    @Test fun everyEvalCaseHasAUniqueName() {
        assertEquals(Evals.cases.size, Evals.cases.map { it.id }.toSet().size)
    }

    // ------------------------------------------------------------ eval failures of 15 Dec, kept as regressions

    @Test fun aNewHabitNeedsTheUsersAskAndTheirTarget() {
        var said = listOf("I did 15 squats")
        val tools = Tools(meru(), null, heard = { said })
        val a = JSONObject().put("title", "Squats").put("kind", "count").put("target", 50).put("unit", "squats")
        assertTrue(tools.run("add_habit", a).getString("error").contains("hasn't asked"))
        said = listOf("I did 15 squats", "yes make it a habit, 25 a day")
        assertTrue(tools.run("add_habit", a).getString("error").contains("didn't say a daily target of 50"))
        assertTrue(tools.run("add_habit", JSONObject(a.toString()).put("target", 25).put("done_today", 15)).getString("say").contains("Today: 15 of 25"))
    }

    @Test fun numbersAreReadFromWordsToo() {
        assertTrue(25.0 in Tools.numbers("twenty five a day"))
        assertTrue(30.0 in Tools.numbers("half an hour"))
        assertTrue(15.0 in Tools.numbers("I did fifteen squats"))
        assertFalse(20.0 in Tools.numbers("twenty five"))
        assertTrue(10_000.0 in Tools.numbers("ten thousand steps a day"))
        assertTrue(10_000.0 in Tools.numbers("steps goal is 10,000 today"))
        assertTrue(12_000.0 in Tools.numbers("12,000 steps"))
        assertTrue(12_000.0 in Tools.numbers("twelve thousand"))
        assertTrue(100_000.0 in Tools.numbers("one lakh"))
        assertTrue(2_500.0 in Tools.numbers("twenty five hundred"))
        assertTrue(24.0 in Tools.numbers("two dozen"))
        assertTrue(1_000_000.0 in Tools.numbers("a million"))
    }

    @Test fun stoppingTheTimerLogsOnce() {
        val m = meru()
        m.call("start_timer", JSONObject().put("for", "h1"))
        m.call("stop_timer", JSONObject().put("minutes", 12))
        assertTrue(m.call("log_minutes", JSONObject().put("habit", "h1").put("minutes", 12)).getString("error").contains("already logged"))
        assertEquals(12.0, m.snapshot().habits.first { it.id == "h1" }.amount, 0.0)
    }

    @Test fun namedItemsAreTickedNotTheWholeTask() {
        val m = meru()
        val r = m.call("complete_task", JSONObject().put("task", "t3").put("said", "I got the milk and the eggs"))
        assertTrue(r.toString(), r.getString("error").contains("tick_checklist_item"))
        assertFalse(m.snapshot().tasks.first { it.id == "t3" }.done)
        assertTrue(m.call("complete_task", JSONObject().put("task", "t3").put("said", "groceries are done")).optBoolean("ok"))
    }

    @Test fun aStepIsNotANewHabit() {
        val r = meru().call("add_habit", JSONObject().put("title", "Stretches").put("kind", "check"))
        assertTrue(r.toString(), r.getString("error").contains("tick_step"))
    }

    @Test fun theSummaryNamesStepsAndItems() {
        val b = meru().brief()
        assertTrue(b, b.contains("steps: Make bed ✓, Stretch, Journal") && b.contains("items: Milk, Eggs, Bread, Coffee"))
    }

    @Test fun moreClaimShapes() {
        assertTrue(Claims.found("I've got Sam's birthday down for March 3rd. Would you like a reminder?"))
        assertTrue(Claims.found("Perfect, I've checked off Lunch and saved it in your day log."))
        assertTrue(Claims.found("Lunch has been checked off for today."))
        assertTrue(Claims.found("I've completed the task and logged the minutes."))
        assertFalse(Claims.found("I have not added anything yet."))
    }

    /** Google bills every tool on every turn: on 20 Dec 2026 they were two thirds of it, so alike ones are one. */
    @Test fun shortToolsStandForTheActionsMeruKnows() {
        fun real(name: String, vararg kv: Pair<String, Any>) =
            Brain.resolve(name, JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } }).let { (n, a) -> n to a.toString().let(::JSONObject).let { o -> o.keys().asSequence().sorted().associateWith { o.get(it) } } }
        assertEquals("start_timer" to mapOf<String, Any>("for" to "h3", "minutes" to 20, "said" to "read"), real("timer", "do" to "start", "habit" to "h3", "minutes" to 20, "said" to "read"))
        assertEquals("pause_timer" to mapOf<String, Any>(), real("timer", "do" to "Pause"))
        assertEquals("pause_habit" to mapOf<String, Any>("habit" to "h1", "until" to "2026-12-25"), real("habit_state", "do" to "pause", "habit" to "h1", "until" to "2026-12-25"))
        assertEquals("delete_habit" to mapOf<String, Any>("habit" to "h1"), real("habit_state", "do" to "archive", "habit" to "h1"))
        assertEquals("delete_habit" to mapOf<String, Any>("forever" to true, "habit" to "h1"), real("habit_state", "do" to "delete_forever", "habit" to "h1"))
        assertEquals("tick_step" to mapOf<String, Any>("done" to false, "habit" to "h5", "step" to "2"), real("tick", "in" to "h5", "item" to "2", "done" to false))
        assertEquals("tick_checklist_item" to mapOf<String, Any>("item" to "milk", "task" to "t3"), real("tick", "in" to "t3", "item" to "milk"))
        assertEquals("find" to mapOf<String, Any>("query" to "run"), real("find", "query" to "run"))
    }

    /** Meru's own hints name its actions; the model only knows the short ones. */
    @Test fun hintsNameTheToolsTheModelHas() {
        val hint = Brain.forModel(JSONObject().put("error", "Read is paused; resume it with resume_habit first. Or use tick_step, start_timer, stop_timer."))
        val text = hint.getString("error")
        listOf("resume_habit", "tick_step", "start_timer", "stop_timer").forEach { assertFalse(text, text.contains(it)) }
        assertTrue(text, text.contains("habit_state") && text.contains("tick") && text.contains("timer"))
    }

    /** 20 Dec 2026, on the phone: one time in three an event with a day but no time got "What time?" instead of being added. */
    @Test fun onlyLookedUpEventsNeedAYesToHavingNoTimes() {
        val tools = Brain.tools().let { t -> (0 until t.length()).map { t.getJSONObject(it) } }
        val add = tools.single { it.getString("name") == "add_events" }
        assertTrue(add.toString(), add.getString("description").contains("never ask for a time"))
        val agreed = add.getJSONObject("parameters").getJSONObject("properties").getJSONObject("without_times_ok").getString("description")
        assertTrue(agreed, agreed.startsWith("from_list only"))
    }
}
