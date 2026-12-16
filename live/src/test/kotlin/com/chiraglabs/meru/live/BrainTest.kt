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

    @Test fun eventsCanBeChangedAndRemoved() {
        val m = meru()
        m.keepList("x", "2027-01-10 | City Marathon 2027 | 06:30 | Asia/Kolkata")
        val add = m.call("add_events", JSONObject().put("from_list", "L1").put("remind_before", 60))
        val id = add.getJSONArray("ids").getString(0)
        assertTrue(add.getString("say"), add.getString("say").contains("6:30 AM, reminder 1 h before"))
        val ch = m.call("update_event", JSONObject().put("event", id).put("remind_before", 120))
        assertTrue(ch.toString(), ch.getString("say").contains("reminder 2 h before"))
        assertTrue(m.call("update_event", JSONObject().put("event", id).put("remind_at", "none")).getString("say").contains("no reminder"))
        assertTrue(m.call("update_event", JSONObject().put("event", id).put("delete", true)).getString("say").startsWith("Removed"))
        assertTrue(m.snapshot().events.isEmpty())
    }

    @Test fun lookedUpEventsCantBeRetyped() {
        val m = meru()
        m.keepList("x", "2027-01-10 | City Marathon 2027 | 06:30 | Asia/Kolkata")
        val typed = JSONArray().put(JSONObject().put("title", "City Marathon").put("date", "2027-01-10").put("start_time", "06:30"))
        assertTrue(m.call("add_events", JSONObject().put("events", typed)).getString("error").contains("from_list=L1"))
    }

    @Test fun anEventTheUserTypesIsInTheirOwnTimeZone() {
        val m = meru()
        val e = JSONArray().put(JSONObject().put("title", "Dentist").put("date", "2026-12-18").put("start_time", "18:00"))
        m.call("add_events", JSONObject().put("events", e))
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

    @Test fun whatIsReadEveryTurnStaysSmall() {
        val instructions = Brain.instructions("English", Evals.NOW, Evals.ZONE, meru())
        // As sent on the phone with the user's Meru (the evals add update_event for pretend events).
        val tools = Brain.tools(real = true).toString()
        // About 4 characters a token: keep the fixed part near 2,500 tokens. Raised from 10,000 to 10,100
        // on 17 Dec 2026 for report (it replaced get_stats and answers every question about the past);
        // the pretend Meru's brief here also carries 38 characters a real session doesn't.
        // 10,200 since 17 Dec 2026: add_task and update_task take remind_before (default 10 minutes early).
        // 10,750 since 17 Dec 2026: one log action for sleep, waking, meals and notes (merged from two to save ~280).
        assertTrue("instructions ${instructions.length} + tools ${tools.length} chars", instructions.length + tools.length < 10_750)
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
        assertFalse(Claims.found("I have not added anything yet."))
    }
}
