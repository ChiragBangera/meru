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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit

/**
 * What belongs to one thing you said. Google sends your words, its actions and its replies with no
 * promised order, so a save must stay tied to the sentence that asked for it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class LiveSessionTurnTest {
    private val events = Recorder()
    private val gemini = FakeGemini()
    private val sound = CallAudio(RuntimeEnvironment.getApplication(), {})
    private val heardByTool = mutableListOf<String>()
    private val turns = mutableListOf<Int>()
    private var answer: (String, JSONObject) -> JSONObject = { _, _ -> JSONObject().put("ok", true).put("say", "Breakfast checked off at 10:30.") }
    private lateinit var session: LiveSession

    private fun start(talkBack: Boolean = false) {
        session = LiveSession(
            "k", "m", "Kore", "system", JSONArray(), false,
            { name, args ->
                synchronized(heardByTool) { heardByTool += session.heard().lastOrNull().orEmpty(); turns += session.utterance }
                answer(name, args)
            },
            { sound }, events, 200, isWrite = Brain::changed,
            claimCheck = true, latinOnly = true, numberCheck = true, talkBack = talkBack, socketUrl = gemini.url,
        )
        session.start()
        waitFor { events.ready }
    }

    @After fun stop() { session.stop(); gemini.close() }

    private fun waitFor(timeoutMs: Long = 4000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end && !cond()) Thread.sleep(10)
        val seen = synchronized(events) { "yours ${events.yours} tools ${events.tools} claims ${events.claims} said ${events.gemini}" }
        assertTrue("timed out: $seen", cond())
    }

    private fun log(said: String) = gemini.sendToolCall("log", JSONObject().put("kind", "meal").put("label", "breakfast").put("said", said))
    private fun sentBack() = JSONObject(gemini.awaitClient("\"toolResponse\"")).getJSONObject("toolResponse")
        .getJSONArray("functionResponses").getJSONObject(0)
    /** How Gemini was told to treat each answer of one batch, in order. */
    private fun scheduling() = JSONObject(gemini.awaitClient("\"toolResponse\"")).getJSONObject("toolResponse")
        .getJSONArray("functionResponses").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("scheduling") } }

    @Test fun wordsThatArriveAfterTheSaveStillBelongToIt() {
        start()
        gemini.hears("I had breakfast")
        log("I had breakfast at 10:30")
        sentBack()
        gemini.hears(" at 10:30.")
        gemini.sendReply("I've checked off Breakfast.")
        Thread.sleep(300)
        assertEquals(emptyList<String>(), events.claims)
        assertEquals("the save was spoken", emptyList<String>(), events.gemini)
        assertEquals("I had breakfast at 10:30.", session.heard().last())
        assertEquals(listOf(true, false), events.yours.map { it.second })
    }

    @Test fun theNextSentenceStartsAfreshEvenWhenTheSaveGotNoReply() {
        start()
        gemini.hears("I had breakfast.")
        log("I had breakfast")
        sentBack()
        gemini.voice("ACTIVITY_START")
        gemini.hears("How was my week?")
        gemini.sendReply("You kept most of it.")
        waitFor { events.idles.isNotEmpty() }
        assertEquals("How was my week?", session.heard().last())
        assertEquals(listOf("You kept most of it."), events.gemini)
    }

    @Test fun anActionThatOvertakesItsWordsWaitsForThem() {
        start()
        gemini.hears("Yes.")
        gemini.sendReply("What can I do for you?")
        waitFor { events.idles.isNotEmpty() }
        gemini.voice("ACTIVITY_START")
        gemini.voice("ACTIVITY_END")
        log("I had breakfast")
        Thread.sleep(150)
        gemini.hears("I had breakfast.")
        sentBack()
        assertEquals(listOf("I had breakfast."), heardByTool)
        Thread.sleep(200)
        assertEquals(1, events.silentSaves)
        gemini.sendReply("Breakfast is checked off.")
        Thread.sleep(200)
        assertEquals(emptyList<String>(), events.claims)
        assertEquals(listOf("What can I do for you?"), events.gemini)
    }

    @Test fun anActionWhoseWordsNeverComeIsNotJudgedByThePreviousSentence() {
        start()
        gemini.hears("Undo that.")
        gemini.sendReply("Which one?")
        waitFor { events.idles.isNotEmpty() }
        gemini.voice("ACTIVITY_START")
        log("I had breakfast")
        sentBack()
        assertEquals(listOf(""), heardByTool)
    }

    @Test fun oneSentenceIsOneTurnHoweverManyActionsItTakes() {
        start()
        gemini.hears("I had breakfast.")
        log("I had breakfast"); sentBack()
        log("I had breakfast"); sentBack()
        gemini.voice("ACTIVITY_START")
        gemini.hears("I had a coffee too.")
        log("I had a coffee too"); sentBack()
        assertEquals(turns.toString(), turns[0], turns[1])
        assertTrue(turns.toString(), turns[2] > turns[1])
    }

    @Test fun alreadyDoneIsShownNotSpoken() {
        answer = { _, _ -> JSONObject().put("ok", true).put("changed", false).put("say", "Already saved. Breakfast checked off at 10:30.") }
        start()
        gemini.hears("I had breakfast.")
        log("I had breakfast")
        sentBack()
        gemini.sendReply("Breakfast is already checked off.")
        waitFor { events.silentSaves == 1 }
        Thread.sleep(200)
        assertEquals(emptyList<String>(), events.gemini)
        assertEquals(emptyList<String>(), events.claims)
    }

    @Test fun aRefusalIsTakenQuietly() {
        answer = { _, _ -> JSONObject().put("ok", true).put("changed", false).put("say", "Nothing saved.") }
        start()
        gemini.hears("No.")
        gemini.sendToolCall("log", JSONObject().put("kind", "reply").put("choice", "cancel").put("said", "No"))
        sentBack()
        gemini.sendReply("Okay, nothing saved.")
        Thread.sleep(300)
        assertEquals(emptyList<String>(), events.gemini)
        assertEquals(emptyList<String>(), events.claims)
    }

    @Test fun aRetryThatWorksIsQuiet() {
        var calls = 0
        answer = { _, _ -> if (calls++ == 0) JSONObject().put("error", "use add_count") else JSONObject().put("ok", true).put("say", "Drink water: 4 of 8.") }
        start()
        gemini.hears("I drank two glasses of water.")
        gemini.sendToolCall("log_minutes", JSONObject().put("habit", "h2").put("said", "two glasses of water")); sentBack()
        gemini.sendToolCall("add_count", JSONObject().put("habit", "h2").put("said", "two glasses of water")); sentBack()
        gemini.sendReply("Done, four of eight glasses.")
        waitFor { events.silentSaves == 1 }
        Thread.sleep(200)
        assertEquals(emptyList<String>(), events.gemini)
    }

    @Test fun aSaveTellsGoogleToStaySilentBesideTheAnswer() {
        start()
        gemini.hears("I had breakfast.")
        log("I had breakfast")
        val r = sentBack()
        assertEquals("SILENT", r.optString("scheduling"))
        assertFalse(r.getJSONObject("response").has("scheduling"))
    }

    @Test fun aQuestionOrTalkBackAsksGoogleToSpeakWhenItIsIdle() {
        answer = { _, _ -> JSONObject().put("needs_answer", true).put("say", "Which meal was it?") }
        start()
        gemini.hears("I had rice.")
        log("I had rice")
        assertEquals("WHEN_IDLE", sentBack().optString("scheduling"))
        session.stop()
        assertTrue(events.claims.isEmpty())
    }

    @Test fun talkBackOnSpeaksASave() {
        start(talkBack = true)
        gemini.hears("I had breakfast.")
        log("I had breakfast")
        assertEquals("WHEN_IDLE", sentBack().optString("scheduling"))
        gemini.sendReply("Breakfast is checked off.")
        waitFor { events.idles.isNotEmpty() }
        assertEquals(listOf("Breakfast is checked off."), events.gemini)
    }

    private fun lunchAndWater(found: JSONArray) {
        answer = { name, _ ->
            when (name) {
                "find" -> JSONObject().put("matches", found).put("count", found.length())
                "add_count" -> JSONObject().put("ok", true).put("say", "Drink water: 2 of 8 glasses.")
                else -> JSONObject().put("ok", true).put("say", "Lunch checked off at 13:00.")
            }
        }
        start()
        gemini.hears("I had lunch at 1:00 and drank two glasses of water.")
        gemini.sendToolCalls(
            "log" to JSONObject().put("kind", "meal").put("label", "lunch").put("said", "I had lunch at 1:00"),
            "find" to JSONObject().put("query", "Drink water"),
        )
    }

    /** 20 Dec 2026, on the phone: lunch was saved, its water was looked up, and the session went quiet there. */
    @Test fun aLookupBesideASaveLetsTheRestOfTheRequestHappen() {
        lunchAndWater(JSONArray().put(JSONObject().put("id", "h4").put("habit", "Drink water")))
        assertEquals(listOf("SILENT", "WHEN_IDLE"), scheduling())
        assertEquals("not finished yet", 0, events.silentSaves)
        gemini.sendToolCall("add_count", JSONObject().put("habit", "h4").put("amount", 2).put("said", "two glasses of water"))
        assertEquals("SILENT", sentBack().getString("scheduling"))
        waitFor { events.silentSaves == 1 }
        assertTrue("spoke: ${events.gemini}", events.gemini.isEmpty())
    }

    @Test fun aQuestionAboutTheOtherHalfIsHeard() {
        lunchAndWater(JSONArray())
        sentBack()
        gemini.sendReply("I don't see a water habit. Should I add one?")
        waitFor { events.idles.isNotEmpty() }
        assertEquals(listOf("I don't see a water habit. Should I add one?"), events.idles)
    }

    /** 20 Dec 2026, on the phone: the "26" in its own question was sent back as a made-up number. */
    @Test fun aQuestionIsNotCheckedForNumbers() {
        start()
        gemini.hears("Move the match.")
        gemini.sendReply("To Saturday, December 26th?")
        waitFor { events.idles.isNotEmpty() }
        Thread.sleep(150)
        assertEquals(listOf("To Saturday, December 26th?"), events.idles)
        assertFalse("it was asked to correct itself", gemini.sent("[Note from the app"))
    }

    private fun breakfastSaved() {
        start()
        gemini.hears("I had breakfast at 10:30.")
        log("I had breakfast at 10:30")
        sentBack()
        waitFor { events.silentSaves == 1 }
        gemini.voice("ACTIVITY_START")
    }

    /** 20 Dec 2026, on the phone: "Yes" after a save was answered "Got it. What would you like to do next?" */
    @Test fun aYesAfterASaveNeedsNoAnswer() {
        breakfastSaved()
        gemini.hears("Yes.")
        gemini.sendReply("Got it. What would you like to do next?")
        waitFor { events.silentSaves == 2 }
        assertEquals("it was spoken", emptyList<String>(), events.gemini)
        assertFalse("it was asked to try again", gemini.sent("[Note from the app"))
    }

    @Test fun aNewRequestAfterASaveIsStillAnswered() {
        breakfastSaved()
        gemini.hears("Thanks, and move the match.")
        gemini.sendReply("Which match?")
        waitFor { events.idles.isNotEmpty() }
        assertEquals(listOf("Which match?"), events.idles)
    }

    @Test fun aYesToAQuestionIsAnAnswer() {
        start()
        gemini.hears("Move the match.")
        gemini.sendReply("To Saturday?")
        waitFor { events.idles.size == 1 }
        gemini.voice("ACTIVITY_START")
        gemini.hears("Yes.")
        gemini.sendReply("Which match do you mean?")
        waitFor { events.idles.size == 2 }
        assertEquals("Which match do you mean?", events.idles.last())
    }

    /**
     * 20 Dec 2026, on the phone: "No, just log it" got "Got it, just logged your lunch" twice, with
     * nothing done, and the user saw nothing. The second try must know what stands now, and if that
     * fails too, the screen has to say so.
     */
    @Test fun aCorrectionThatWasOnlyClaimedIsTriedAgainThenAdmitted() {
        breakfastSaved()
        gemini.hears("No, just log it.")
        gemini.sendReply("Got it, just logged your breakfast.")
        val note = gemini.awaitClient("[Note from the app")
        assertTrue(note, note.contains("Breakfast checked off at 10:30."))
        assertEquals("not given up yet", 0, events.nothingDone)
        gemini.sendReply("It's logged now.")
        waitFor { events.nothingDone == 1 }
        assertEquals("a false claim was spoken", emptyList<String>(), events.gemini)
    }

    /** 20 Dec 2026, on the phone: lunch and water in one sentence were confirmed aloud three times, one per action. */
    @Test fun oneSentenceGetsOneSpokenReplyHoweverManyActions() {
        start(talkBack = true)
        gemini.hears("I had lunch at 1:00 and drank two glasses of water.")
        gemini.sendToolCalls(
            "log" to JSONObject().put("kind", "meal").put("label", "lunch").put("said", "I had lunch at 1:00"),
            "add_count" to JSONObject().put("habit", "h4").put("amount", 2).put("said", "drank two glasses of water"),
        )
        assertEquals(listOf("SILENT", "WHEN_IDLE"), scheduling())
    }

    /** The model sees short tools; everything behind them keeps its own names. */
    @Test fun aShortToolReachesTheActionItStandsFor() {
        start()
        gemini.hears("Stop the timer.")
        gemini.sendToolCall("timer", JSONObject().put("do", "stop"))
        assertEquals("the answer goes back under the name Gemini used", "timer", sentBack().getString("name"))
        waitFor { events.tools.isNotEmpty() }
        assertEquals(listOf("stop_timer"), events.tools)
    }

    /** The lookup can come first. The save beside it must not close the request before the water is added. */
    @Test fun aLookupBeforeASaveAlsoLetsTheRestHappen() {
        answer = { name, _ -> if (name == "find") JSONObject().put("count", 1) else JSONObject().put("ok", true).put("say", "Lunch checked off at 13:00.") }
        start()
        gemini.hears("I drank two glasses of water and had lunch.")
        gemini.sendToolCalls(
            "find" to JSONObject().put("query", "Drink water"),
            "log" to JSONObject().put("kind", "meal").put("label", "lunch").put("said", "had lunch"),
        )
        assertEquals(listOf("SILENT", "WHEN_IDLE"), scheduling())
        assertEquals("not finished yet", 0, events.silentSaves)
        gemini.sendToolCall("add_count", JSONObject().put("habit", "h4").put("amount", 2).put("said", "two glasses of water"))
        assertEquals("SILENT", sentBack().getString("scheduling"))
        waitFor { events.silentSaves == 1 }
    }

    /** Two messages at once: a quick save must not end the session under the slower lookup. */
    @Test fun aSaveWaitsForTheActionStillRunning() {
        val slow = CountDownLatch(1)
        answer = { name, _ -> if (name == "find") { slow.await(3, TimeUnit.SECONDS); JSONObject().put("count", 1) } else JSONObject().put("ok", true).put("say", "Lunch checked off at 13:00.") }
        start()
        gemini.hears("I had lunch and drank two glasses of water.")
        gemini.sendToolCall("find", JSONObject().put("query", "Drink water"))
        waitFor { synchronized(heardByTool) { heardByTool.size == 1 } }
        gemini.sendToolCall("log", JSONObject().put("kind", "meal").put("label", "lunch").put("said", "I had lunch"))
        assertEquals("SILENT", sentBack().getString("scheduling"))
        Thread.sleep(150)
        assertEquals("the lookup is still running", 0, events.silentSaves)
        slow.countDown()
        assertEquals("WHEN_IDLE", sentBack().getString("scheduling"))
    }

    /** With Talk back on there is one reply, also when two actions finish at the same moment: never none. */
    @Test fun twoActionsFinishingTogetherStillGetOneReply() {
        val together = CyclicBarrier(2)
        answer = { _, _ -> together.await(3, TimeUnit.SECONDS); JSONObject().put("ok", true).put("say", "Done.") }
        start(talkBack = true)
        gemini.hears("I had breakfast and did my run.")
        repeat(60) { i ->
            gemini.sendToolCall("log", JSONObject().put("said", "I had breakfast"))
            gemini.sendToolCall("check_habit", JSONObject().put("habit", "h1").put("said", "did my run"))
            assertEquals("round $i", listOf("SILENT", "WHEN_IDLE"), listOf(sentBack().getString("scheduling"), sentBack().getString("scheduling")).sorted())
        }
    }

    @Test fun thanksAfterAnAnswerNeedsNoAnswer() {
        start()
        gemini.hears("How was my week?")
        gemini.sendReply("You kept most of it.")
        waitFor { events.idles.size == 1 }
        gemini.voice("ACTIVITY_START")
        gemini.hears("Thanks.")
        gemini.sendReply("You're welcome.")
        waitFor { events.silentSaves == 1 }
        assertEquals(listOf("You kept most of it."), events.gemini)
        assertFalse("it was asked to save something", gemini.sent("[Note from the app"))
    }

    @Test fun findingSomethingIsAQuestion() {
        answer = { _, _ -> JSONObject().put("count", 1) }
        start()
        gemini.hears("Find my dentist task.")
        gemini.sendToolCall("find", JSONObject().put("query", "dentist"))
        sentBack()
        gemini.sendReply("It's on Thursday.")
        waitFor { events.idles.isNotEmpty() }
        assertEquals(listOf("It's on Thursday."), events.idles)
        assertFalse(gemini.sent("[Note from the app"))
    }

    /** Small talk is not a failed save. */
    @Test fun onlyAClaimedSaveIsReportedAsNotSaved() {
        start()
        gemini.hears("I'm tired.")
        gemini.sendReply("Take it easy tonight.")
        gemini.awaitClient("[Note from the app")
        gemini.sendReply("Rest well.")
        waitFor { events.idles.isNotEmpty() }
        assertEquals(0, events.nothingDone)
        assertEquals("it was spoken", emptyList<String>(), events.gemini)
    }

    /** The squats weren't saved. The lunch tick alone would hide that. */
    @Test fun aFailureIsNotHiddenByAnotherSave() {
        answer = { name, _ -> if (name == "add_count") JSONObject().put("error", "no habit h9") else JSONObject().put("ok", true).put("say", "Lunch checked off at 13:00.") }
        start()
        gemini.hears("I did 20 squats and had lunch.")
        gemini.sendToolCall("add_count", JSONObject().put("habit", "h9").put("amount", 20).put("said", "I did 20 squats")); sentBack()
        gemini.sendToolCall("log", JSONObject().put("kind", "meal").put("label", "lunch").put("said", "had lunch"))
        assertEquals("WHEN_IDLE", sentBack().getString("scheduling"))
        gemini.sendReply("Lunch is in. You have no squats habit.")
        waitFor { events.idles.isNotEmpty() }
        assertEquals(listOf("Lunch is in. You have no squats habit."), events.gemini)
        assertEquals(0, events.silentSaves)
    }

    /** 20 Dec 2026, on the phone: lunch said twice got "Got it." and then "That didn't save", though it was saved. */
    @Test fun sayingTheSameThingAgainIsAlreadyDone() {
        breakfastSaved()
        gemini.hears("I had breakfast, at 10:30")
        waitFor { session.needsNothing() }
        gemini.sendReply("Got it.")
        waitFor { events.silentSaves == 2 }
        assertFalse("it was asked to save it again", gemini.sent("[Note from the app"))
        assertEquals(0, events.nothingDone)
    }

    @Test fun sayingItAgainAfterAnUndoIsANewRequest() {
        breakfastSaved()
        session.undone()
        gemini.hears("I had breakfast at 10:30.")
        gemini.sendReply("Got it.")
        gemini.awaitClient("[Note from the app")
    }

    @Test fun oneMoreIsNeverAlreadyDone() {
        start()
        gemini.hears("One more.")
        gemini.sendToolCall("add_count", JSONObject().put("habit", "h4").put("said", "One more")); sentBack()
        waitFor { events.silentSaves == 1 }
        gemini.voice("ACTIVITY_START")
        gemini.hears("One more.")
        gemini.sendReply("Got it.")
        gemini.awaitClient("[Note from the app")
    }

    @Test fun aYesToAQuestionIsNotNothing() {
        breakfastSaved()
        gemini.hears("Move the match.")
        gemini.sendReply("To Saturday?")
        waitFor { events.idles.isNotEmpty() }
        gemini.voice("ACTIVITY_START")
        gemini.hears("Yes.")
        waitFor { events.yours.last().first == "Yes." }
        assertFalse(session.needsNothing())
    }

    /** 20 Dec 2026, on the phone: "It was lunch" after lunch was saved cost 22,000 tokens of checking. */
    @Test fun confirmingWhatWasSavedIsAlreadyDone() {
        breakfastSaved()
        gemini.hears("Yes, it was breakfast.")
        gemini.sendReply("Got it, logged your breakfast.")
        waitFor { events.silentSaves == 2 }
        assertFalse("it was asked to save it again", gemini.sent("[Note from the app"))
    }

    @Test fun aDifferentTimeOrANoIsNotAConfirmation() {
        breakfastSaved()
        gemini.hears("It was breakfast at 11:45.")
        gemini.sendReply("Got it, logged your breakfast.")
        gemini.awaitClient("[Note from the app")
        gemini.sendReply("It's logged now.")
        waitFor { events.nothingDone == 1 }
        gemini.voice("ACTIVITY_START")
        gemini.hears("That was not breakfast.")
        gemini.sendReply("Got it, changed it.")
        gemini.awaitClient("[Note from the app")
    }

    /**
     * 20 Dec 2026, on the phone, 8 sessions of 206: the action and the end of its turn come milliseconds
     * apart. When the turn ended first, Meru waited a second for words it already had, then dropped them.
     */
    @Test fun theWordsOfAnActionAreNeverLostToTheEndOfItsTurn() {
        start()
        repeat(80) { n ->
            gemini.voice("ACTIVITY_START")
            gemini.hears("I had breakfast, take $n.")
            gemini.voice("ACTIVITY_END")
            log("I had breakfast, take $n")
            sentBack()
            assertEquals("I had breakfast, take $n.", heardByTool.last())
        }
    }

    /** The same moment however it is written: you say "one", Meru keeps 13:00. */
    @Test fun theSameTimeInTwelveOrTwentyFourHoursIsAConfirmation() {
        answer = { _, _ -> JSONObject().put("ok", true).put("say", "Lunch checked off at 13:00 and saved in Day log.") }
        breakfastSaved()
        gemini.hears("Lunch was at 1:00.")
        gemini.sendReply("Got it, I've already logged that for you.")
        waitFor { events.silentSaves == 2 }
        gemini.voice("ACTIVITY_START")
        gemini.hears("It was lunch at 1:00 p.m.")
        gemini.sendReply("Got it, I've already logged that for you.")
        waitFor { events.silentSaves == 3 }
        assertFalse("it was asked to save it again", gemini.sent("[Note from the app"))
        gemini.voice("ACTIVITY_START")
        gemini.hears("It was lunch at 1:00 a.m.")
        gemini.sendReply("Got it, logged that.")
        gemini.awaitClient("[Note from the app")
    }

    /** 20 Dec 2026, on the phone: "No, just log it" was answered "Got it, logged." twice, and nothing was changed. */
    @Test fun justLogItIsSpelledOutWhenTheVoiceOnlySaysItDid() {
        breakfastSaved()
        gemini.hears("No, just log it.")
        gemini.sendReply("Got it, logged.")
        val note = gemini.awaitClient("[Note from the app")
        assertTrue(note, note.contains("log with kind reply and choice log"))
    }

    /**
     * 20 Dec 2026, on the phone: one event in three with a day but no time got "What time?" or "Which Saturday?"
     * first, whatever the instructions said. Meru holds that question back once and has it added instead.
     */
    @Test fun aDayIsEnoughSoTheQuestionIsNotAsked() {
        start()
        gemini.hears("Put a picnic in my calendar for Thursday.")
        gemini.sendReply("What time should I schedule it for?")
        val note = gemini.awaitClient("[Note from the app")
        assertTrue(note, note.contains("A day is enough"))
        gemini.sendToolCall("add_events", JSONObject())
        sentBack()
        waitFor { events.silentSaves == 1 }
        assertEquals("the question was spoken", emptyList<String>(), events.gemini)
    }

    @Test fun withTalkBackOnOnlyTheAnswerIsSpoken() {
        start(talkBack = true)
        gemini.hears("Put a picnic in my calendar for Thursday.")
        gemini.sendReply("Which Thursday do you mean?")
        gemini.awaitClient("[Note from the app")
        gemini.sendToolCall("add_events", JSONObject())
        sentBack()
        gemini.sendReply("Your picnic is on Thursday.")
        waitFor { events.gemini.isNotEmpty() }
        assertEquals(listOf("Your picnic is on Thursday."), events.gemini)
    }

    @Test fun aSecondQuestionIsAskedOutLoud() {
        start()
        gemini.hears("Add something on Thursday.")
        gemini.sendReply("What should I add?")
        gemini.awaitClient("[Note from the app")
        gemini.sendReply("What should I add on Thursday?")
        waitFor { events.gemini.isNotEmpty() }
        assertEquals(listOf("What should I add on Thursday?"), events.gemini)
    }

    @Test fun aQuestionAboutAnythingElseIsAskedAtOnce() {
        start()
        gemini.hears("Add the meeting.")
        gemini.sendReply("Which day is it?")
        waitFor { events.gemini.isNotEmpty() }
        assertFalse(gemini.sent("[Note from the app"))
    }

    /** 20 Dec 2026, on the phone: a timer stopped at once was answered "Got it." aloud. It stopped, as asked. */
    @Test fun aTimerStoppedAtOnceIsDoneNotSpoken() {
        answer = { _, _ -> JSONObject().put("ok", true).put("changed", false).put("say", "Timer stopped; under 5 seconds, nothing logged.") }
        start()
        gemini.hears("Stop the timer.")
        gemini.sendToolCall("stop_timer", JSONObject())
        assertEquals("SILENT", sentBack().getString("scheduling"))
        waitFor { events.silentSaves == 1 }
        assertEquals(emptyList<String>(), events.gemini)
    }
}
