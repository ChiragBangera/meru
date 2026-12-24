package com.chiraglabs.meru.live

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A lookup in a conversation: how long it may take, what is said when it can't be done, and nothing said twice or for show. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class WebTurnTest {
    private var slow = 0L
    private var pageSlow = 0L
    private var answer = "The next city marathon is on 26 September in the park."
    private var extra: JSONObject.() -> Unit = {}
    private var searches = 0
    private val web = object : Web {
        override fun search(query: String, need: String): JSONObject { searches++; Thread.sleep(slow); return JSONObject().put("via", "web").put("answer", answer).put("sources", JSONArray().put(JSONObject().put("url", "https://a.example/x"))).apply(extra) }
        override fun readPage(url: String, need: String): JSONObject { Thread.sleep(pageSlow); return JSONObject().put("answer", "2027-09-26 | Marathon | 09:00 | Asia/Kolkata") }
    }
    private val script = ScriptedProvider()
    private val events = Recorder()
    private lateinit var session: LiveSession
    private val meru = FakeMeru({ Evals.NOW }, Evals.ZONE)
    private val tools = Tools(meru, web, heard = { session.heard() }, turn = { session.utterance }, counts = { session.counts() }, spoken = { session.spoken() }, patience = 300)
    init {
        session = LiveSession(SessionOptions("model", "Kore", "fixed", JSONArray(), false, 1200), script, tools::run, { null }, events, isWrite = Brain::changed, claimCheck = true)
        session.start()
    }
    @After fun stop() = session.stop()

    private fun call(name: String, vararg kv: Pair<String, Any>, ends: Boolean = true): JSONObject {
        val done = CountDownLatch(1)
        lateinit var given: JSONObject
        script.emit(ProviderEvent.Actions(listOf(ActionCall("a", name, JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } }))) { given = it.first().result; done.countDown() })
        if (ends) script.emit(ProviderEvent.Content(complete = true))
        assertTrue(done.await(5, TimeUnit.SECONDS))
        return given
    }
    private fun reply(text: String) { script.emit(ProviderEvent.Content(output = text)); script.emit(ProviderEvent.Content(complete = true)) }
    private val spoken get() = synchronized(events) { events.gemini.joinToString("|") }
    private fun find() = call("web_search", "query" to "city marathon", "need" to "when")

    // ── How long it may take ─────────────────────────────────────────────

    @Test fun aSlowLookupIsGivenUp() {
        slow = 3000; session.sendText("When is the next city marathon?")
        val t = System.nanoTime(); val r = find()
        assertTrue("$r", r.has("error")); assertTrue((System.nanoTime() - t) / 1_000_000 < 1500)
        assertTrue("no more time in this sentence", find().has("error")); assertEquals(1, searches)
        slow = 0; session.sendText("And the one after that?"); assertFalse(find().has("error"))
    }

    @Test fun whatWasFoundIsKeptWhenThePageIsSlow() {
        pageSlow = 3000; answer = "2027-09-26 | Marathon | no time"
        session.sendText("When is the next city marathon?")
        assertEquals(1, find().optInt("rows"))
    }

    // ── What can't be done is said ───────────────────────────────────────

    @Test fun aFailedWebSearchIsToldOnce() {
        extra = { put("search_down", "allowance") }
        session.sendText("When is the next city marathon?"); assertTrue(find().optString("tell").contains("allowance"))
        session.sendText("And in the south?"); assertFalse(find().has("tell"))
    }

    @Test fun whyTheSearchFailedIsKept() {
        for ((code, why) in listOf(432 to "allowance", 429 to "allowance", 401 to "key", 500 to "failed", 200 to "", 204 to "nothing")) {
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                val url = chain.request().url
                val (c, body) = when {
                    url.host == "api.tavily.com" && code == 204 -> 200 to """{"results":[]}"""
                    url.host == "api.tavily.com" -> code to """{"results":[{"title":"T","url":"https://t.example","content":"The marathon is on 26 September 2027 at 9:00"}]}"""
                    url.encodedPath.contains("api.php") -> 200 to """{"query":{"search":[{"title":"Marathon"}]}}"""
                    else -> 200 to "<p>${"The marathon is on 26 September 2027. ".repeat(9)}</p>"
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(c).message("fixture").body(body.toResponseBody()).build()
            }.build()
            val r = WebSearch("fixture", http, PageExtractor { _, _, _ -> "2027-09-26 | Marathon | 09:00 | from 1" }).search("marathon", "when")
            assertEquals("$code $r", why, r.optString("search_down"))
            if (code == 200) assertTrue("$r", r.getString("answer").contains("link https://t.example")) else assertEquals("Wikipedia", r.getString("via"))
        }
    }

    @Test fun endAndPlaceMustStandInTheSource() {
        val r = Grounding.check("2027-09-26 | Marathon | 09:00 | UTC | end 13:00 | at City Park\n2027-09-26 | Walk | 09:00 | UTC | end 15:00 | at Evil Square", "26 September 2027, 9:00 to 13:00, City Park")
        assertEquals("2027-09-26 | Marathon | 09:00 | UTC | end 13:00 | at City Park\n2027-09-26 | Walk | 09:00 | UTC", r.answer)
    }

    // ── Nothing twice, and nothing for show ──────────────────────────────

    @Test fun theSameAnswerIsNotSaidTwice() {
        session.sendText("When is the next city marathon? Add a task to sign up for the marathon")
        find(); reply("The next city marathon is on 26 September, in the park.")
        call("add_task", "title" to "Sign up for the marathon"); reply("The next city marathon is on 26 September in the park.")
        assertEquals("The next city marathon is on 26 September, in the park.", spoken)
        assertTrue(script.corrections.toString(), script.corrections.isEmpty())
    }

    @Test fun somethingNewIsStillSaid() {
        session.sendText("When is the next city marathon? Add a task to sign up for the marathon")
        find(); reply("The next city marathon is on 26 September.")
        call("add_task", "title" to "Sign up for the marathon"); reply("For which day should I add the task?")
        assertTrue(spoken, spoken.endsWith("For which day should I add the task?"))
        reply("The next city marathon is on 27 September."); assertTrue("another number", spoken.endsWith("27 September."))
    }

    @Test fun aSecondQuestionGetsItsAnswer() {
        session.sendText("When is the next city marathon?"); find(); reply("The next city marathon is on 26 September.")
        session.sendText("Say that again?"); reply("The next city marathon is on 26 September.")
        assertEquals(2, spoken.split("|").size)
    }

    @Test fun sayingItSearchesWithoutSearching() {
        session.sendText("When is the next city marathon?"); reply("Let me look that up for you.")
        assertEquals(1, script.corrections.size); assertTrue(script.corrections.single(), script.corrections.single().contains("web_search"))
        reply("I'm still searching for it."); assertEquals("once", 1, script.corrections.size)
    }

    @Test fun aRealSearchIsAnnouncedInPeace() {
        session.sendText("When is the next city marathon?")
        script.emit(ProviderEvent.Content(output = "Let me look that up.")); find(); reply("It's on 26 September.")
        session.sendText("What can you do?"); reply("I can search the web for you. Shall I look something up?")
        session.sendText("What do I have today?"); reply("Let me look at your tasks. You have three.")
        assertTrue(script.corrections.toString(), script.corrections.isEmpty())
    }

    @Test fun aSavedNameIsNotReadToTheModelAsANote() {
        session.sendText("Look up Ravi's shop and add a task to call Ravi"); find(); call("add_task", "title" to "Call Ravi")
        session.sendText("Make it louder somehow"); reply("Okay, it is louder now.")
        assertTrue(script.corrections.isNotEmpty()); assertFalse(script.corrections.toString(), script.corrections.toString().contains("Ravi"))
    }

    @Test fun aLookupFromBeforeMayBeSpokenOf() {
        session.sendText("When is the next city marathon?"); find(); reply("It's on 26 September.")
        session.sendText("Where did you get that?"); reply("I looked that up on the web just now.")
        assertTrue(script.corrections.toString(), script.corrections.isEmpty())
        session.sendText("And the one in spring?"); reply("I'll look that up."); assertEquals(1, script.corrections.size)
    }

    @Test fun aConfirmationOrACorrectionIsNoRepeat() {
        val before = "The next city marathon is on 26 September."
        assertTrue(TalkBackRules.repeats("The next city marathon is on 26 September", before))
        assertFalse(TalkBackRules.repeats("The next city marathon is not on 26 September", before))
        assertFalse(TalkBackRules.repeats("I've added the city marathon on 26 September", before))
    }

    @Test fun eachReasonIsToldOnce() {
        extra = { put("search_down", "nothing") }; session.sendText("When is the marathon?"); assertTrue(find().optString("tell").contains("found nothing"))
        extra = { put("search_down", "allowance") }; session.sendText("And in spring?"); assertTrue(find().optString("tell").contains("allowance"))
        session.sendText("And in the north?"); assertFalse(find().has("tell"))
    }

    // ── From the phone, 24 Dec 2026 ──────────────────────────────────────

    /** The save came in the middle of the sentence, and the rest of it was taken for the same answer again. */
    @Test fun aSentenceThatASaveCutsInTwoIsFinished() {
        session.sendText("When is the next city marathon? Add it to my tasks"); find()
        script.emit(ProviderEvent.Content(output = "The next city marathon is on"))
        call("add_task", "title" to "City marathon", ends = false)
        reply("26 September. I've added it to your tasks.")
        assertEquals("The next city marathon is on 26 September. I've added it to your tasks.", spoken.replace("|", " "))
    }

    /** With the whole answer given, only that it is saved needs no words. */
    @Test fun afterAWholeAnswerThatItIsSavedStaysUnsaid() {
        session.sendText("When is the next city marathon? Add it to my tasks"); find()
        script.emit(ProviderEvent.Content(output = "The next city marathon is on 26 September."))
        call("add_task", "title" to "City marathon", ends = false); reply("I've added it to your tasks.")
        assertEquals("The next city marathon is on 26 September.", spoken)
    }

    @Test fun aLookupAskedForTogetherWithASaveIsDoneFirst() {
        session.sendText("Look up the city marathon and add a task to sign up for the marathon")
        val done = CountDownLatch(1); var order = emptyList<String>()
        script.emit(ProviderEvent.Actions(listOf(ActionCall("a", "add_task", JSONObject().put("title", "Sign up for the marathon")), ActionCall("b", "web_search", JSONObject().put("query", "city marathon")))) { r -> order = r.map { it.call.id }; done.countDown() })
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals("answers go back as they were asked", listOf("a", "b"), order)
        assertTrue(meru.snapshot().tasks.last().notes, meru.snapshot().tasks.last().notes.contains("https://a.example/x"))
    }

    /** A time Meru only proposes needs no source. One it states as a fact still does. */
    @Test fun aProposedTimeIsNotTakenForAFact() {
        val t = Tools(meru, web, heard = { session.heard() })
        fun corrections(reply: String): List<String> {
            val p = ScriptedProvider(); lateinit var s: LiveSession
            s = LiveSession(SessionOptions("model", "Kore", "fixed", JSONArray(), false, 1200), p, t::run, { null }, Recorder(), isWrite = Brain::changed, numberCheck = true)
            s.start(); s.sendText("Find out how long cleaning takes and plan it for tomorrow evening")
            val done = CountDownLatch(1)
            p.emit(ProviderEvent.Actions(listOf(ActionCall("a", "web_search", JSONObject().put("query", "cleaning")))) { done.countDown() })
            assertTrue(done.await(5, TimeUnit.SECONDS)); p.emit(ProviderEvent.Content(complete = true))
            p.emit(ProviderEvent.Content(output = reply)); p.emit(ProviderEvent.Content(complete = true)); s.stop()
            return p.corrections
        }
        answer = "15 minutes to 2 hours"
        assertEquals(emptyList<String>(), corrections("It takes between 15 minutes and 2 hours. I suggest planning it for tomorrow at 6:00 PM."))
        assertEquals("a fact", 1, corrections("It takes 40 minutes. I suggest planning it for tomorrow at 6:00 PM.").size)
        assertEquals("a time as a fact", 1, corrections("The shop opens at 6:00 PM.").size)
    }
}
