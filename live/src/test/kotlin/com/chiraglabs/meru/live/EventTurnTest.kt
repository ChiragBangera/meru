package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A conversation about events, turn by turn: which sentences count, what is said aloud, and what the log keeps. Talk back is off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class EventTurnTest {
    private val meru = FakeMeru({ Evals.NOW }, Evals.ZONE)
    private val script = ScriptedProvider()
    private val events = Recorder()
    private lateinit var session: LiveSession
    private val tools = Tools(meru, null, heard = { session.heard() }, turn = { session.utterance }, counts = { session.counts() })
    init {
        session = LiveSession(SessionOptions("model", "Kore", "fixed", JSONArray(), false, 1200), script, tools::run, { null }, events, isWrite = Brain::changed, claimCheck = true)
        session.start()
        for (day in listOf(17, 18)) LocalDate.of(2026, 12, day).let { meru.book.event(if (day == 17) "Dentist" else "Standup", meru.book.at(it, 10), meru.book.at(it, 11)) }
    }
    @After fun stop() = session.stop()

    private fun call(name: String, vararg kv: Pair<String, Any>): JSONObject {
        val done = CountDownLatch(1)
        lateinit var given: JSONObject
        script.emit(ProviderEvent.Actions(listOf(ActionCall("a", name, JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } }))) { given = it.first().result; done.countDown() })
        script.emit(ProviderEvent.Content(complete = true))
        assertTrue(done.await(3, TimeUnit.SECONDS))
        return given
    }
    private fun reply(text: String) {
        script.emit(ProviderEvent.Content(output = text))
        script.emit(ProviderEvent.Content(complete = true))
    }
    private val spoken get() = synchronized(events) { events.gemini.joinToString("") }

    @Test fun onlySentencesLiveAskedAboutCountTogether() {
        session.sendText("What's the weather like"); reply("I can't tell from here.")
        session.sendText("Put lunch in my calendar"); reply("Which day?")
        session.sendText("Thursday at one")
        assertEquals(listOf("Put lunch in my calendar", "Thursday at one"), session.counts())
        reply("Saved.")
        session.sendText("Thanks")
        assertEquals(listOf("Thanks"), session.counts())
    }

    @Test fun answeringBeforeTheQuestionIsOverStillAnswersIt() {
        session.sendText("Can you put lunch in my calendar")
        script.emit(ProviderEvent.Content(output = "Which day, and what time?"))
        session.sendText("Thursday at one")
        script.emit(ProviderEvent.Content(interrupted = true, complete = true))
        assertEquals(listOf("Can you put lunch in my calendar", "Thursday at one"), session.counts())
        session.sendText("I drank some water")
        assertEquals("the cut-off question was about the first sentence only", listOf("I drank some water"), session.counts())
    }

    @Test fun lookingForAChangeAndMakingItIsSilent() {
        session.sendText("Move the dentist to two")
        val e = call("find_events", "words" to "dentist").getJSONArray("events").getJSONObject(0).getString("event")
        assertTrue(call("update_event", "event" to e, "start_time" to "14:00").optBoolean("ok"))
        reply("I moved the dentist to two.")
        assertEquals("", spoken)
        assertTrue(events.claims.isEmpty())
    }

    @Test fun aQuestionAboutTheCalendarIsAnswered() {
        session.sendText("What's on Thursday")
        call("find_events", "from" to "2026-12-17")
        reply("The dentist at ten.")
        assertEquals("The dentist at ten.", spoken)
    }

    @Test fun aQuestionBesideASaveIsStillAnswered() {
        session.sendText("What's on Thursday, and add lunch with Sam at one that day to my calendar")
        call("find_events", "from" to "2026-12-17")
        call("add_events", "events" to JSONArray().put(JSONObject().put("title", "Lunch with Sam").put("date", "2026-12-17").put("start_time", "13:00")))
        reply("The dentist at ten.")
        assertEquals("The dentist at ten.", spoken)
    }

    @Test fun nothingFoundForAChangeIsSaid() {
        session.sendText("Move the haircut to two")
        call("find_events", "words" to "haircut")
        reply("I found nothing called haircut.")
        assertEquals("I found nothing called haircut.", spoken)
    }

    @Test fun aSecondLookThatFindsItClearsTheFirst() {
        session.sendText("Move the tooth appointment, the dentist, to two")
        call("find_events", "words" to "tooth")
        val e = call("find_events", "words" to "dentist").getJSONArray("events").getJSONObject(0).getString("event")
        assertTrue(call("update_event", "event" to e, "start_time" to "14:00").optBoolean("ok"))
        reply("Moved.")
        assertEquals("", spoken)
    }

    @Test fun theModelHearsWhatATapDidAndNothingFromTheCard() {
        meru.book.event("Dentist", meru.book.at(LocalDate.of(2026, 12, 19), 9), meru.book.at(LocalDate.of(2026, 12, 19), 10))
        session.sendText("Move the dentist to two")
        val e = call("find_events", "words" to "dentist").getJSONArray("events").getJSONObject(0).getString("event")
        val asked = call("update_event", "event" to e, "start_time" to "14:00")
        assertTrue(asked.optBoolean("needs_answer"))
        assertFalse(asked.has(EventCard.KEY))
        reply("Which one, Thursday or Saturday?")
        val r = tools.answer(synchronized(events) { events.results.last() }.card.choices[0].id)
        session.tapped(r)
        assertTrue(script.corrections.last(), script.corrections.last().contains("tapped") && script.corrections.last().contains("Say nothing"))
        // "Okay" after a tap asks for nothing.
        session.sendText("Okay")
        assertTrue(session.needsNothing())
    }

    @Test fun theLogKeepsNoNamesOfTheirs() {
        ShadowLog.clear()
        session.sendText("What's on Thursday")
        call("find_events", "from" to "2026-12-17")
        reply("The dentist at ten.")
        val log = ShadowLog.getLogsForTag("MeruLive").joinToString("\n") { it.msg }
        assertTrue(log, log.contains("tool find_events -> 1 event"))
        assertFalse(log, log.contains("dentist", true))
    }
}
