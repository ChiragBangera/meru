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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** An open call hears more than requests: half sentences, a television, a goodbye. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class SilenceTest {
    private val events = Recorder()
    private val gemini = FakeGemini()
    private val sound = CallAudio(RuntimeEnvironment.getApplication(), {})
    private val heard = mutableListOf<String>()
    private val done = mutableListOf<String>()
    private var answer: (String, JSONObject) -> JSONObject = { _, _ -> JSONObject().put("ok", true).put("say", "Added.") }
    private lateinit var session: LiveSession

    private fun start(talkBack: Boolean = false) {
        session = LiveSession("k", "m", "Kore", "system", JSONArray(), false,
            { name, args -> synchronized(done) { heard += session.heard().lastOrNull().orEmpty(); done += name }; answer(name, args) },
            { sound }, events, 200, isWrite = Brain::changed, claimCheck = true, latinOnly = true, numberCheck = true,
            talkBack = talkBack, socketUrl = gemini.url, clock = { LocalDateTime.of(2026, 12, 24, 14, 5) })
        session.start()
        waitFor { events.ready }
    }
    @After fun stop() { session.stop(); gemini.close() }

    private fun waitFor(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 4000
        while (System.currentTimeMillis() < end && !cond()) Thread.sleep(10)
        assertTrue("timed out: yours ${events.yours} done $done quiets ${events.quiets} idles ${events.idles} said ${events.gemini}", cond())
    }
    private fun back() = JSONObject(gemini.awaitClient("\"toolResponse\"")).getJSONObject("toolResponse").getJSONArray("functionResponses")
    private fun says(words: String) { gemini.voice("ACTIVITY_START"); gemini.hears(words); gemini.voice("ACTIVITY_END") }
    private fun quiet(n: Int) = waitFor { events.quiets.size == n }
    private fun noted() = gemini.sent("Note from the app")

    @Test fun anUnfinishedSentenceGetsNoAnswerAndIsJoinedToTheNext() {
        start()
        says("Add a task to buy")
        gemini.sendSilence("unfinished")
        assertEquals("SILENT", back().getJSONObject(0).getString("scheduling"))
        quiet(1)
        assertEquals(listOf(true), events.quiets)
        assertTrue(done.isEmpty())
        says("new running shoes")
        gemini.sendToolCall("add_task", JSONObject().put("title", "Buy new running shoes"))
        back()
        assertEquals(listOf("Add a task to buy new running shoes"), heard)
        assertEquals("one sentence on the screen", listOf(true, false), events.yours.map { it.second })
        assertFalse(noted())
    }

    @Test fun joinedWordsThatComeAfterTheirActionStillCount() {
        start()
        says("Add a task to buy")
        gemini.sendSilence("unfinished"); quiet(1); back()
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.sendToolCall("add_task", JSONObject().put("title", "Buy shoes"))
        Thread.sleep(150)
        gemini.hears("shoes")
        back()
        assertEquals(listOf("Add a task to buy shoes"), heard)
    }

    @Test fun anActionBesideAnUnfinishedSentenceIsNotDone() {
        start()
        says("Move the dentist to")
        gemini.sendToolCalls("update_task" to JSONObject(), "stay_silent" to JSONObject().put("reason", "unfinished"))
        val replies = back()
        assertTrue(replies.getJSONObject(0).getJSONObject("response").has("error"))
        assertEquals(listOf("SILENT", "SILENT"), (0..1).map { replies.getJSONObject(it).getString("scheduling") })
        quiet(1)
        assertTrue(done.isEmpty())
    }

    @Test fun whatWasNotForMeruIsNeverTheirWords() {
        start()
        says("And now the weather for tomorrow")
        gemini.sendSilence("not_for_me"); quiet(1); back()
        assertEquals(listOf(false), events.quiets)
        gemini.hears(" with rain in the north")
        Thread.sleep(100)
        assertTrue(session.heard().none { "weather" in it || "rain" in it })
        assertEquals("late words of it aren't shown", 1, events.yours.size)
        says("Add milk")
        gemini.sendToolCall("add_task", JSONObject().put("title", "Milk")); back()
        assertEquals(listOf("Add milk"), heard)
        assertTrue(session.heard().none { "weather" in it })
    }

    @Test fun aTelevisionBetweenTwoHalvesIsLeftOut() {
        start()
        says("Add a task to buy")
        gemini.sendSilence("unfinished"); quiet(1); back()
        says("goal for the visitors")
        gemini.sendSilence("not_for_me"); quiet(2); back()
        says("shoes")
        gemini.sendToolCall("add_task", JSONObject().put("title", "Shoes")); back()
        assertEquals(listOf("Add a task to buy shoes"), heard)
    }

    @Test fun silenceBeforeTheWordsArriveJudgesTheRightSentence() {
        start()
        says("Add milk")
        gemini.sendToolCall("add_task", JSONObject().put("title", "Milk")); back()
        waitFor { events.silentSaves == 1 }
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.sendSilence("not_for_me"); quiet(1); back()
        assertEquals("the request before it stands", "Add milk", session.heard().last())
        gemini.hears("more news at ten")
        Thread.sleep(100)
        assertTrue(session.heard().none { "news" in it })
        assertTrue(events.yours.none { "news" in it.first })
    }

    @Test fun aYesAfterATelevisionStillAnswersMerusQuestion() {
        start()
        says("What about dinner?")
        gemini.sendReply("Shall I add it for eight?")
        waitFor { events.idles.size == 1 }
        says("the match starts now")
        gemini.sendSilence("not_for_me"); quiet(1); back()
        says("Yes")
        gemini.sendToolCall("add_task", JSONObject().put("title", "Dinner")); back()
        assertEquals(listOf("What about dinner?", "Yes"), session.counts())
    }

    @Test fun soundInTheSameTurnAsSilenceIsNotPlayed() {
        start(talkBack = true)
        says("the weather is fine")
        gemini.send(JSONObject().put("toolCall", JSONObject().put("functionCalls", JSONArray().put(JSONObject().put("id", "c1").put("name", "stay_silent").put("args", JSONObject().put("reason", "not_for_me"))))))
        gemini.sendReply("I will stay silent.")
        quiet(1)
        Thread.sleep(100)
        assertTrue(events.gemini.isEmpty())
        assertTrue(events.idles.isEmpty())
        assertFalse(noted())
    }

    /** "I had lunch" from a television is no reason to ask Gemini to log it. */
    @Test fun silenceIsNeverCorrected() {
        start()
        for (words in listOf("I had lunch", "Add milk tomorrow", "Done, I saved it at 5:30")) {
            says(words); gemini.sendSilence("not_for_me"); back()
        }
        quiet(3)
        Thread.sleep(100)
        assertFalse(noted())
        assertTrue(events.claims.isEmpty())
    }

    @Test fun sayingNothingAtAllMeansItWasNotForMeru() {
        start()
        says("I had lunch")
        gemini.turnEnds()
        quiet(1)
        assertEquals(listOf(false), events.quiets)
        assertFalse(noted())
        says("Add milk")
        gemini.sendToolCall("add_task", JSONObject().put("title", "Milk")); back()
        assertEquals(listOf("Add milk"), session.heard())
    }

    /** An empty turn can come just before the action it led to. */
    @Test fun anActionAfterAnEmptyTurnStillHasItsWords() {
        start()
        says("Add milk")
        gemini.turnEnds(); quiet(1)
        gemini.sendToolCall("add_task", JSONObject().put("title", "Milk")); back()
        assertEquals(listOf("Add milk"), heard)
        says("Thanks")
        waitFor { events.yours.size == 2 }
        assertEquals(listOf("Add milk", "Thanks"), session.heard())
    }

    @Test fun aTypedSentenceWithNoReplyIsNotForgotten() {
        start()
        session.sendText("hello")
        gemini.awaitClient("hello")
        gemini.turnEnds()
        waitFor { events.idles.size == 1 }
        assertEquals(listOf("hello"), session.heard())
    }

    /** The television speaks while Meru is still looking something up. */
    @Test fun anAnswerStillOnItsWayIsHeardAfterATelevision() {
        start()
        val looking = CountDownLatch(1)
        answer = { _, _ -> looking.await(3, TimeUnit.SECONDS); JSONObject().put("ok", true).put("say", "It opens at 9:00.") }
        says("When does it open?")
        gemini.sendToolCall("web_search", JSONObject().put("query", "opening"))
        waitFor { done.size == 1 }
        says("goal for the visitors")
        gemini.sendSilence("not_for_me"); quiet(1); back()
        looking.countDown(); back()
        gemini.sendReply("It opens at 9:00.")
        waitFor { events.idles.contains("It opens at 9:00.") }
    }

    @Test fun aGoodbyeIsOneAndDoesWhatElseWasAsked() {
        start()
        says("Add milk, and goodbye")
        gemini.sendToolCalls("add_task" to JSONObject().put("title", "Milk"), "end_call" to JSONObject())
        val replies = back()
        assertEquals(2, replies.length())
        assertEquals(listOf("add_task"), done)
        waitFor { events.goodbyes == 1 && session.leaving }
    }

    @Test fun aGoodbyeInsideARequestIsNotTheEnd() {
        start()
        says("Add say goodbye to the team")
        gemini.sendToolCall("end_call", JSONObject()); back()
        Thread.sleep(100)
        assertFalse(session.leaving)
    }

    @Test fun sayingMoreAfterAGoodbyeKeepsTheCall() {
        start()
        says("Bye Meru")
        gemini.sendToolCall("end_call", JSONObject()); back()
        assertTrue(session.leaving)
        says("oh wait, add milk")
        waitFor { events.yours.size == 2 }
        assertFalse(session.leaving)
    }

    @Test fun everyAnswerCarriesTheTime() {
        start()
        says("Add milk")
        gemini.sendToolCall("add_task", JSONObject().put("title", "Milk"))
        assertEquals("Thu 2026-12-24 14:05", back().getJSONObject(0).getJSONObject("response").getString("now"))
        says("What time is it?")
        gemini.sendReply("It's 14:05.")
        waitFor { events.idles.size == 1 }
        assertFalse(noted())
    }

    @Test fun afterAReconnectItIsToldTheTimeBeforeAnythingElse() {
        start()
        says("Add milk")
        gemini.sendToolCall("add_task", JSONObject().put("title", "Milk")); back()
        gemini.handle("h1"); Thread.sleep(50)
        events.ready = false
        session.pause()
        session.resume()
        waitFor { events.ready }
        val note = gemini.awaitClient("Note from the app")
        assertTrue(note, "Thu 2026-12-24 14:05" in note && "is saved" in note && "\"turnComplete\":false" in note)
    }

    @Test fun aYesAfterAThinkingSoundIsAYes() {
        start()
        gemini.hears("Plan my evening"); gemini.sendReply("Guitar at eight. Shall I set that?"); waitFor { events.idles.isNotEmpty() }
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.hears("Hmm, let me think"); gemini.sendSilence("unfinished"); quiet(1); back()
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.hears("Yes."); waitFor { session.heard().last().contains("Yes") }
        assertEquals("Yes.", session.heard().last())
        assertEquals(listOf("Plan my evening", "Yes."), session.counts())
    }

    @Test fun aCoughDoesNotSwallowTheNextRequest() {
        start()
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.sendSilence("not_for_me"); quiet(1); back()
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.hears("Add milk")
        waitFor { session.heard().lastOrNull() == "Add milk" }
    }

    @Test fun anAnswerThatOvertakesTheQuestionIsStillHeard() {
        start()
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.hears("and now the news"); gemini.sendSilence("not_for_me"); quiet(1); back()
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.sendReply("It is five past two.")
        waitFor { events.gemini.any { "five past two" in it } }
    }

    @Test fun aNoteNeverCarriesWhatAPageCalledSomething() {
        start()
        gemini.hears("Add a task to buy milk")
        gemini.sendToolCall("add_task", JSONObject().put("title", "Milk")); back()
        waitFor { events.silentSaves == 1 }
        session.tellTime()
        val note = gemini.awaitClient("it is now")
        assertFalse(note, "Milk" in note || "Added" in note)
    }

    @Test fun notSureIsNotAYes() {
        start()
        says("Plan my evening"); gemini.sendReply("Guitar at eight. Shall I set that?"); waitFor { events.idles.isNotEmpty() }
        says("I'm not"); gemini.sendSilence("unfinished"); quiet(1); back()
        says("sure."); waitFor { session.heard().last().contains("sure") }
        assertEquals("I'm not sure.", session.heard().last())
        says("Create a habit to"); gemini.sendSilence("unfinished"); quiet(2); back()
        says("cancel one subscription a day"); waitFor { session.heard().last().contains("subscription") }
        assertTrue(session.heard().last().endsWith("Create a habit to cancel one subscription a day"))
    }

    @Test fun aTelevisionJudgedBeforeItsWordsLeavesTheHalfSentence() {
        start()
        says("Add a task to buy"); gemini.sendSilence("unfinished"); quiet(1); back()
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.sendSilence("not_for_me"); quiet(2); back()
        gemini.hears("goal for the visitors"); Thread.sleep(100)
        says("shoes"); gemini.sendToolCall("add_task", JSONObject().put("title", "Shoes")); back()
        assertEquals(listOf("Add a task to buy shoes"), heard)
    }

    @Test fun wordsAlreadyJudgedStayOutWhenSomebodySpeaksAgain() {
        start()
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.sendSilence("not_for_me"); quiet(1); back()
        gemini.voice("ACTIVITY_START")
        gemini.hears("goal for the visitors")
        gemini.voice("ACTIVITY_END")
        gemini.hears("Add milk")
        waitFor { session.heard().any { "Add milk" in it } }
        assertEquals("Add milk", session.heard().last())
        assertTrue(session.heard().none { "goal" in it })
    }

    @Test fun lateTelevisionWordsDoNotSilenceAnAnswerThatIsDue() {
        answer = { _, _ -> JSONObject().put("ok", true).put("say", "It opens at nine.") }
        start()
        says("When does the shop open?")
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.sendSilence("not_for_me"); quiet(1); back()
        gemini.sendToolCall("report", JSONObject()); back()
        gemini.hears("goal for the visitors"); Thread.sleep(50)
        gemini.sendReply("It opens at nine.")
        waitFor { events.gemini.any { "opens" in it } }
    }

    /** The order Google really sends: the words come while you are still speaking. */
    @Test fun aRequestAfterACoughIsHeardWhileItIsSpoken() {
        start()
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.sendSilence("not_for_me"); quiet(1); back()
        gemini.voice("ACTIVITY_START")
        Thread.sleep(100)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(1_200))
        gemini.hears("Add milk")
        gemini.voice("ACTIVITY_END")
        waitFor { session.heard().lastOrNull() == "Add milk" }
    }

    @Test fun helloIsAnswered() {
        start()
        says("Hello.")
        gemini.sendReply("Hi there!")
        waitFor { events.idles.any { "Hi there" in it } }
    }

    /** Gemini said the time of another zone. The correction carries the phone's, or it would be a guess again. */
    @Test fun aWrongTimeIsCorrectedWithTheRealOne() {
        start()
        says("What time is it?")
        gemini.sendReply("It is 08:35.")
        val note = gemini.awaitClient("you said 08:35")
        assertTrue(note, "Where they are it is now Thu 2026-12-24 14:05" in note)
    }

    @Test fun theRightTimeNeedsNoCorrection() {
        start()
        says("What time is it?")
        gemini.sendReply("It is 14:05.")
        waitFor { events.idles.any { "14:05" in it } }
        assertFalse(noted())
    }
}
