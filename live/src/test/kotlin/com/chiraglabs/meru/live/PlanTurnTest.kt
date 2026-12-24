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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Planning in a conversation: what is said aloud, whose "yes" it is, and what the log keeps. Meru's answers are made up here; its rules have their own tests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class PlanTurnTest {
    private class Desk : MeruPort {
        val fake = FakeMeru({ Evals.NOW }, Evals.ZONE)
        var takesBack = false
        var refuses = false
        val calls = mutableListOf<Pair<String, JSONObject>>()
        override val label = "Meru"
        override val actions = fake.actions + PlanActions.NAME
        override fun brief() = fake.brief()
        override fun call(name: String, args: JSONObject, heard: List<String>): JSONObject {
            calls += name to JSONObject(args.toString())
            if (name == "answer_event") return set()
            if (name != PlanActions.NAME) return fake.call(name, args, heard)
            if (args.optString("do") == "hours") return JSONObject().put("error", "work_end isn't a time they said")
            if (refuses && args.optString("do") == "set") return JSONObject().put("error", "they said more than yes, so nothing is set")
            if (takesBack) return JSONObject().put("ok", true).put("changed", true).put("say", "Paint the shelf is out again. Guitar at 7:45 pm stays.").put("problems", JSONArray(listOf("Guitar at 7:45 pm stays.")))
            return when (args.optString("do")) {
                "free" -> JSONObject().put("ok", true).put("changed", false).put("say", "Today: free 7:45–8:45 pm.").put("days", days(1))
                "suggest" -> JSONObject().put("needs_answer", true).put("changed", false).put("say", "Guitar at 7:45 pm for 45 min. Shall I set that?").put("days", days(if (args.has("to")) 5 else 1))
                    .apply { if (args.has("to")) put("brief", "Today: Guitar at 7:45 pm. 4 more on the other days. Shall I set that?") }
                    .put(EventCard.KEY, EventCard(EventCard.Kind.ASK, "YOUR TURN", "A plan for today", buttons = listOf(EventCard.Button("Set it", EventCard.Act.ANSWER, "p1"))).json())
                "set" -> set()
                "drop" -> JSONObject().put("ok", true).put("changed", false).put("say", "Okay. Nothing changed.")
                else -> JSONObject().put("ok", true).put("changed", true).put("say", "Guitar is at 9 pm today.")
                    .put(EventCard.KEY, EventCard(EventCard.Kind.DONE, "PLANNED", "Guitar · today, 9 pm", undo = true, notice = "Plan set").json())
            }
        }
        private fun set() = JSONObject().put("ok", true).put("changed", true).put("say", "Set. Guitar at 7:45 pm.").put(EventCard.KEY, EventCard(EventCard.Kind.DONE, "PLANNED", "Guitar", undo = true, notice = "Plan set").json())
        private fun days(n: Int) = JSONArray((1..n).map { JSONObject().put("day", "day $it").put("free", JSONArray(listOf("19:45-20:45"))) })
        val plans get() = calls.filter { it.first == PlanActions.NAME }.map { it.second.optString("do") }
    }

    private val meru = Desk()
    private val script = ScriptedProvider()
    private val events = Recorder()
    private lateinit var session: LiveSession
    private var screen = true
    private val tools = Tools(meru, null, heard = { session.heard() }, turn = { session.utterance }, counts = { session.counts() }, onScreen = { screen }, spoken = { session.spoken() })
    init {
        session = LiveSession(SessionOptions("model", "Kore", "fixed", JSONArray(), false, 1200), script, tools::run, { null }, events, isWrite = Brain::changed, claimCheck = true, numberCheck = true)
        session.start()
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

    @Test fun aSuggestionIsSaidAndSettingItIsQuiet() {
        session.sendText("Plan my evening")
        val given = call("plan", "do" to "suggest")
        assertFalse("the card is for the screen", given.has(EventCard.KEY))
        reply("I've put guitar at 7:45 for 45 minutes. Shall I set that?")
        assertTrue(spoken, spoken.contains("Shall I set that?"))
        assertTrue("it asks, so it claims nothing", events.claims.isEmpty())
        val before = spoken
        session.sendText("Yes")
        call("plan", "do" to "set")
        reply("Done, guitar is set.")
        assertEquals(before, spoken)
        assertEquals(listOf("suggest", "set"), meru.plans)
    }

    private fun JSONObject.told() = getJSONObject("told").let { t -> t.getJSONArray("replies").let { l -> (0 until l.length()).map(l::getString) } }

    @Test fun aYesCarriesWhatWasReallySaid() {
        session.sendText("What can you do for me?"); reply("I can plan your day.")
        session.sendText("Plan my evening"); call("plan", "do" to "suggest"); reply("Guitar at 7:45. Shall I set that?")
        session.sendText("Yes"); call("complete_task", "task" to "t1", "said" to "Yes")
        val set = meru.calls.last().second
        assertEquals(listOf("I can plan your day.", "Guitar at 7:45. Shall I set that?"), set.told())
        assertEquals("known when it was made", listOf("I can plan your day."), meru.calls.first { it.first == "plan" }.second.told())
        assertTrue(set.getBoolean("seen"))
    }

    @Test fun whatWasSaidBeforeAChangeIsKeptApart() {
        session.sendText("Plan my evening"); call("plan", "do" to "suggest"); reply("Guitar at 7:45. Shall I set that?")
        session.sendText("Later please"); call("plan", "do" to "suggest"); reply("Then at 9. Okay?")
        screen = false
        session.sendText("Yes"); call("plan", "do" to "set")
        assertEquals(listOf("Guitar at 7:45. Shall I set that?", "Then at 9. Okay?"), meru.calls.last().second.told())
        assertFalse(meru.calls.last().second.getBoolean("seen"))
    }

    @Test fun aReplyThatWasCutOffCountsOnlyAsFarAsItWasHeard() {
        val said = Spoken()
        said.add("Guitar at 7:45 and packing at 9. Okay?")
        said.cut("Guitar at 7:45")
        assertEquals(listOf("Guitar at 7:45"), said.all())
        said.cut("Something else")
        assertEquals("that wasn't this reply", listOf("Guitar at 7:45"), said.all())
    }

    @Test fun theModelCantMakeUpWhatWasSaid() {
        session.sendText("Plan my evening"); call("plan", "do" to "suggest"); reply("Guitar at 7:45. Shall I set that?")
        session.sendText("Yes"); call("plan", "do" to "set", "seen" to true, "told" to JSONObject().put("replies", JSONArray(listOf("all of it"))))
        assertEquals(listOf("Guitar at 7:45. Shall I set that?"), meru.calls.last().second.told())
    }

    @Test fun setIsNotSaidBeforeItIs() {
        session.sendText("Plan my evening"); call("plan", "do" to "suggest"); reply("Guitar at 7:45. Shall I set that?")
        // "Yes", and Gemini says it is done without calling anything.
        session.sendText("Yes"); reply("All set, guitar is at 7:45.")
        assertEquals("${events.claims}", 1, events.claims.size)
    }

    /** The real Gemini, 24 Dec: refused, and "I've locked in" was said all the same. */
    @Test fun aRefusedPlanIsNeverLockedIn() {
        for (words in listOf("Got it, I've locked in guitar and your walk.", "All set, guitar is at 7:45.", "Okay, guitar is locked in.")) {
            events.claims.clear()
            session.sendText("Plan my evening"); call("plan", "do" to "suggest"); reply("Guitar at 7:45. Shall I set that?")
            meru.refuses = true
            session.sendText("Yes, but not the shelf"); call("plan", "do" to "set"); reply(words)
            assertEquals("$words ${events.claims}", 1, events.claims.size)
            meru.refuses = false
        }
    }

    @Test fun aThankYouForSomethingElseIsNoClaim() {
        session.sendText("Plan my evening"); call("plan", "do" to "suggest"); reply("Guitar at 7:45. Shall I set that?")
        session.sendText("Add milk to my tasks"); call("add_task", "title" to "Milk"); reply("Milk is added.")
        session.sendText("Great, thanks"); reply("You're welcome, milk is added.")
        assertTrue("${events.claims}", events.claims.isEmpty())
    }

    @Test fun whatStaysIsSaidAfterTakingOneThingOut() {
        meru.takesBack = true
        session.sendText("But not the shelf"); call("plan", "do" to "drop"); reply("The shelf is out. Guitar stays.")
        assertTrue(spoken, spoken.contains("Guitar stays"))
    }

    @Test fun freeTimeIsAnAnswer() {
        session.sendText("Look at my evening and tell me what is open")
        call("plan", "do" to "free")
        reply("You're free from 7:45 to 8:45.")
        assertTrue(spoken.contains("7:45"))
    }

    @Test fun aClearMoveIsQuiet() {
        session.sendText("Move guitar to nine")
        call("plan", "do" to "change")
        reply("I moved guitar to nine.")
        assertEquals("", spoken)
    }

    @Test fun aBareYesOrNoIsForThePlanWhateverIsCalled() {
        session.sendText("Plan my evening"); call("plan", "do" to "suggest"); reply("Guitar at 7:45. Shall I set that?")
        session.sendText("Okay"); call("complete_task", "task" to "t1", "said" to "Okay")
        assertEquals(listOf("suggest", "set"), meru.plans)
        assertFalse(meru.calls.any { it.first == "complete_task" })
        session.sendText("Plan it again for tonight"); call("plan", "do" to "suggest"); reply("Guitar at 7:45. Shall I set that?")
        session.sendText("No."); call("undo")
        assertEquals("a no undoes nothing", listOf("suggest", "set", "suggest", "drop"), meru.plans)
        assertFalse(meru.calls.any { it.first == "undo" })
    }

    @Test fun aLongerNoIsStillANo() {
        for (no in listOf("No, leave it.", "No thanks, never mind", "Nah. Not now")) {
            session.sendText("Plan my evening, please"); call("plan", "do" to "suggest"); reply("Guitar at 7:45. Shall I set that?")
            // Gemini answers it without calling anything: there is nothing it should have done.
            session.sendText(no); reply("Got it, I won't schedule anything for now.")
            assertTrue("$no: ${events.claims}", events.claims.isEmpty())
        }
        assertFalse(TalkBackRules.isRefusal("No, leave the shelf out"))
    }

    @Test fun theSameRefusalOverAndOverIsStopped() {
        session.sendText("I work until six")
        repeat(2) { assertFalse(call("plan", "do" to "hours").getString("error").contains("don't call")) }
        val third = call("plan", "do" to "hours").getString("error")
        assertTrue(third, third.startsWith("work_end isn't a time they said") && third.contains("don't call it again"))
        session.sendText("I mean until seven")
        assertFalse("a new sentence starts again", call("plan", "do" to "hours").getString("error").contains("don't call"))
    }

    @Test fun aYesAfterSomethingElseWasSavedIsNotSentToThePlan() {
        session.sendText("Plan my evening"); call("plan", "do" to "suggest"); reply("Guitar at 7:45. Shall I set that?")
        session.sendText("I drank two glasses of water"); assertTrue(call("add_count", "habit" to "h2", "amount" to 2, "said" to "two glasses of water").toString(), meru.calls.last().first == "add_count")
        session.sendText("Okay"); call("add_count", "habit" to "h2", "amount" to 2, "said" to "two glasses of water")
        assertEquals(listOf("suggest"), meru.plans)
    }

    @Test fun aYesToALaterQuestionIsNotForThePlan() {
        session.sendText("Plan my evening"); call("plan", "do" to "suggest"); reply("Guitar at 7:45. Shall I set that?")
        session.sendText("Do I have milk on my list?"); call("find", "query" to "milk"); reply("No. Shall I add it?")
        session.sendText("Yes"); call("add_task", "title" to "Milk", "said" to "Do I have milk on my list?")
        assertEquals(listOf("suggest"), meru.plans)
    }

    @Test fun aPlanSetThroughAnotherNameIsNotLogged() {
        session.sendText("Plan my evening"); call("plan", "do" to "suggest"); reply("Shall I set that?")
        ShadowLog.clear()
        session.sendText("Okay"); call("complete_task", "task" to "t1", "said" to "Okay")
        val log = ShadowLog.getLogs().joinToString("\n") { it.msg }
        assertFalse(log, log.contains("7:45") || log.contains("Guitar"))
    }

    @Test fun aTapSetsItWithOneUndo() {
        session.sendText("Plan my evening"); call("plan", "do" to "suggest"); reply("Guitar at 7:45. Shall I set that?")
        val r = tools.answer("p1")
        session.tapped(r)
        assertEquals("p1", meru.calls.last().second.getString("id"))
        assertEquals("plan", r.getString("resolved_as"))
        tools.undoFromReceipt()
        assertEquals("undo", meru.calls.last().first)
    }

    @Test fun withoutTheCardEverythingIsSaid() {
        session.sendText("Plan my week")
        val seen = call("plan", "do" to "suggest", "to" to "2026-12-20")
        assertTrue(seen.toString(), seen.getString("say").startsWith("Today: Guitar") && seen.getString("next").contains("only this"))
        assertFalse(seen.has("brief"))
        screen = false
        session.sendText("Plan my week again")
        val unseen = call("plan", "do" to "suggest", "to" to "2026-12-20")
        assertTrue(unseen.toString(), unseen.getString("say").startsWith("Guitar at") && unseen.getString("next").contains("every day"))
        assertFalse(unseen.has("brief"))
    }

    @Test fun theLogKeepsNoTimesAndNoNames() {
        ShadowLog.clear()
        session.sendText("Plan it"); call("plan", "do" to "suggest", "from" to "2026-12-16"); reply("Guitar at 7:45. Shall I set that?")
        val log = ShadowLog.getLogs().joinToString("\n") { it.msg }
        assertTrue(log, log.contains("tool plan -> asked"))
        assertFalse(log, log.contains("7:45") || log.contains("Guitar"))
    }

    @Test fun planningTomorrowIsNotAddingSomethingOnADay() {
        for (s in listOf("Plan tomorrow", "Plan my day today", "Plan the rest of today", "Plan Thursday", "Plan out my week from Monday to Friday")) {
            assertFalse(s, TalkBackRules.namesADay(s))
            assertEquals(s, ": plan", TalkBackRules.rightTool(s))
        }
        assertTrue(TalkBackRules.namesADay("Plan a picnic on Saturday"))
    }

    @Test fun anOlderMeruIsNotOfferedIt() {
        val old = object : MeruPort by meru { override val actions = meru.actions - PlanActions.NAME }
        assertFalse(Brain.tools(actions = old.actions).toString().contains("\"plan\""))
        assertFalse(Brain.instructions("English", Evals.NOW, Evals.ZONE, old).contains("Free time, planning"))
        assertTrue(Brain.instructions("English", Evals.NOW, Evals.ZONE, meru).contains("Free time, planning"))
        assertTrue(Tools(old, null, heard = { listOf("Plan my day") }).run("plan", JSONObject().put("do", "suggest")).getString("error").contains("update Meru"))
    }

    @Test fun theConversationShowsTheSuggestionThenWhatWasSet() {
        val c = Conversation()
        c.result("plan", tools.run("plan", JSONObject().put("do", "suggest")))
        assertEquals(EventCard.Kind.ASK, c.card!!.kind)
        c.result("plan", tools.run("plan", JSONObject().put("do", "set")))
        assertEquals("Plan set", c.doneLine)
        c.result("plan", JSONObject().put("ok", true).put("changed", false).put("resolved_as", "plan").put("say", "That is already set."))
        assertEquals("Already set", c.doneLine)
    }

    @Test fun `what Live takes as a no, Meru does too`() {
        val one = listOf("No", "Nope", "Nah", "No thanks", "No thank you", "Cancel", "Cancel that", "Never mind", "Nevermind", "Forget it", "Leave it", "Not now")
        for (no in one + one.flatMap { a -> one.map { "$a, ${it.lowercase()}." } }) {
            assertTrue(no, TalkBackRules.isRefusal(no))
            assertTrue(no, SaidWords(no, java.time.LocalDate.of(2026, 12, 22)).refuses)
        }
        for (more in listOf("Not now, on Friday", "Cancel the dentist", "No, at nine")) assertFalse(more, SaidWords(more, java.time.LocalDate.of(2026, 12, 22)).refuses)
    }
}
