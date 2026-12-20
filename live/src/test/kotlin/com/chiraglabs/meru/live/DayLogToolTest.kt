package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DayLogToolTest {
    private val meru = FakeMeru()
    private var said = listOf("hi Meru, good night")
    private val tools = Tools(meru, null, heard = { said })
    private fun run(name: String, vararg kv: Pair<String, Any>) = tools.run(name, JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } })

    @Test fun goodNightIsSleepNowAndUndoTakesItBack() {
        assertTrue(run("log", "kind" to "sleep", "said" to "good night").getString("say").startsWith("Sleep logged at "))
        assertEquals(1, meru.dayLog.size)
        said = listOf("undo that")
        assertTrue(run("undo").optBoolean("ok"))
    }

    @Test fun aNoteGoesToNotesNotTheDayLog() {
        said = listOf("note that the plumber said Thursday")
        assertEquals("Noted.", run("log", "kind" to "note", "what" to "the plumber said Thursday", "said" to "note that the plumber said Thursday").getString("say"))
        assertEquals(listOf("the plumber said Thursday"), meru.notes)
        assertEquals(0, meru.dayLog.size)
    }

    @Test fun aPageCantLogForTheUser() {
        said = listOf("look up the match times")
        assertTrue(run("log", "kind" to "meal", "what" to "pizza", "said" to "pizza").has("error"))
    }

    @Test fun incompleteMealDoesNotGetClassifiedByTime() {
        said = listOf("I had")
        assertTrue(run("log", "kind" to "meal", "said" to "I had").optBoolean("needs_answer"))
        assertTrue(meru.dayLog.isEmpty())
    }

    @Test fun aMealWithoutAHabitIsJustSaved() {
        said = listOf("I had dinner")
        val r = run("log", "kind" to "meal", "label" to "dinner", "said" to "dinner")
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertEquals(1, meru.dayLog.size)
        assertEquals(6, meru.snapshot().habits.size)
    }

    @Test fun duplicateSetupSpeechWaitsForEvidenceAndNeverLoops() {
        val guard = MealReplyGuard()
        val retry = "Create a new lunch habit and mark it done."
        assertTrue(!guard.hold(retry))
        guard.result("log", JSONObject().put("ok", true).put("checked_meal", "lunch"))
        guard.nextTurn()
        assertTrue(!guard.hold("Create a new dinner habit and mark it done."))
        assertTrue(guard.hold(retry))
        guard.result("add_habit", JSONObject().put("ok", true).put("changed", false))
        assertTrue(guard.hold(retry))
        assertTrue(guard.retry())
        assertTrue(!guard.hold(retry))
        assertTrue(!guard.retry())
        guard.nextTurn()
        guard.result("find", JSONObject().put("matches", org.json.JSONArray()))
        assertTrue(!guard.hold(retry))
        guard.result("undo", JSONObject().put("ok", true))
        guard.nextTurn()
        assertTrue(!guard.hold(retry))
    }

    @Test fun missingMealActionsGetOneCorrectionWithoutPromptingForOtherTargets() {
        val repeat = "Create a new lunch habit and mark it done."
        val target = "To set this up, what would you like your daily target to be for this lunch habit?"
        assertTrue(Tools.mealCorrection(repeat, target, false)?.contains("find") == true)
        assertEquals(null, Tools.mealCorrection(repeat, "Lunch is already checked off.", false))
        assertEquals(null, Tools.mealCorrection("Create a water habit", target, false))
        assertEquals(null, Tools.mealCorrection("I had lunch", "Check it off?", true))
        assertTrue(Tools.mealCorrection("I had lunch", "I cannot do that.", false)?.contains("log") == true)
        assertTrue(Tools.isMealReport("I just had lunch."))
        assertTrue(Tools.isMealReport("I've had lunch"))
        assertTrue(!Tools.isMealReport("I had lunch with Sam"))
        assertEquals(null, Tools.mealCorrection("I did not have lunch", "Okay.", false))
    }

    @Test fun alwaysJustLogItUnticksAndIsRemembered() {
        var time = Evals.NOW
        val data = FakeMeru(now = { time }, zone = Evals.ZONE, existingLunch = true)
        val said = mutableListOf("I had lunch")
        val tools = Tools(data, null, heard = { said })
        val r = tools.run("log", JSONObject().put("kind", "meal").put("label", "lunch"))
        assertEquals("lunch", r.optString("checked_meal"))
        assertTrue(data.snapshot().habits.first { it.id == "hLunch" }.complete)
        said += "No, always just log it"
        val only = tools.run("log", JSONObject().put("kind", "reply").put("choice", "log").put("said", "No, always just log it"))
        assertTrue(only.getString("say"), only.getString("say").contains("always just log Lunch", true))
        assertTrue(!data.snapshot().habits.first { it.id == "hLunch" }.complete)
        assertEquals(1, data.dayLog.size)
        time = time.plusHours(4)
        said += "I had lunch"
        assertTrue(tools.run("log", JSONObject().put("kind", "meal").put("label", "lunch")).optBoolean("ok"))
        assertTrue(!data.snapshot().habits.first { it.id == "hLunch" }.complete)
    }

    @Test fun replayPhoneToolCallsThroughTheSameAssertionsAsTheTestApp() {
        val case = Evals.cases.single { it.id == Evals.LUNCH_CASE }
        val data = FakeMeru(now = { Evals.NOW }, existingLunch = case.existingLunch)
        val rec = EvalRecord()
        val heard = mutableListOf<String>()
        val tools = Tools(data, null, heard = { heard.toList() }, turn = { heard.size })
        val chat = Conversation()
        val before = data.snapshot()
        rec.before = before
        fun turn(tool: String, args: JSONObject) {
            val words = case.turns[heard.size]
            heard += words
            chat.speech(true, words, true)
            val r = tools.run(tool, args.put("said", words))
            chat.result(tool, r)
            rec.calls += EvalRecord.Call(tool, args, r)
            // Talk back off: what is saved, or was already, is shown and not said.
            rec.replies += if (Brain.changed(tool, r) || Brain.alreadyDone(tool, r)) "" else r.optString("say").ifBlank { r.optString("error") }
            rec.after += data.snapshot()
        }
        turn("log", JSONObject().put("kind", "meal").put("label", "lunch"))
        turn("log", JSONObject().put("kind", "reply").put("choice", "check"))
        turn("add_habit", JSONObject().put("title", "Lunch").put("kind", "check").put("done_today", 1))
        assertEquals(emptyList<String>(), case.check(rec))
        rec.replies[2] = "What is your daily target?"
        assertTrue(case.check(rec).isNotEmpty())
        assertEquals(1, chat.saved.size)
        assertEquals(3, chat.completed)
        assertTrue(tools.undoFromReceipt().optBoolean("ok"))
        assertEquals(before, data.snapshot())
    }

    @Test fun theSameActionTwiceInOneSentenceHappensOnce() {
        var turn = 1
        val data = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE)
        val said = mutableListOf("I drank two glasses of water")
        var clock = 0L
        val tools = Tools(data, null, heard = { said }, turn = { turn }, clock = { clock })
        fun drink(words: String, amount: Number = 2) = tools.run("add_count", JSONObject().put("habit", "h2").put("amount", amount).put("said", words))
        fun water() = data.snapshot().habits.first { it.id == "h2" }.amount
        assertTrue(Brain.changed("add_count", drink("two glasses of water")))
        val again = drink("I drank two glasses", 2.0)
        assertTrue(again.toString(), Brain.alreadyDone("add_count", again))
        assertEquals(4.0, water(), 0.0)
        // 20 Dec 2026, on the phone: "Okay, thanks" 6 s later came back as the same sentence, and a glass was added.
        turn = 2; clock = 6_000
        val echo = drink("Two glasses of water.")
        assertTrue(echo.toString(), Brain.alreadyDone("add_count", echo))
        assertEquals(4.0, water(), 0.0)
        // Other words, or the same ones later, count again.
        assertTrue(Brain.changed("add_count", drink("another two glasses")))
        turn = 3; said += "Undo that"
        assertTrue(Brain.changed("undo", tools.run("undo", JSONObject())))
        turn = 4; said += "I drank two glasses of water"; clock = 30_000
        assertTrue(Brain.changed("add_count", drink("two glasses of water")))
        assertEquals(6.0, water(), 0.0)
    }

    @Test fun oneUndoTakesBackOneChangeUnlessMoreWereAsked() {
        var turn = 1
        val data = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE)
        val said = mutableListOf("I drank a glass of water and did my run")
        val tools = Tools(data, null, heard = { said }, turn = { turn })
        tools.run("add_count", JSONObject().put("habit", "h2").put("amount", 1).put("said", "a glass of water"))
        tools.run("check_habit", JSONObject().put("habit", "h4").put("said", "did my run"))
        turn = 2; said += "Undo that"
        assertTrue(Brain.changed("undo", tools.run("undo", JSONObject())))
        assertTrue(Brain.alreadyDone("undo", tools.run("undo", JSONObject())))
        assertEquals(3.0, data.snapshot().habits.first { it.id == "h2" }.amount, 0.0)
        turn = 3; said += "Undo the last two things"
        tools.run("check_habit", JSONObject().put("habit", "h4").put("said", "did my run"))
        tools.run("undo", JSONObject())
        assertTrue(Brain.changed("undo", tools.run("undo", JSONObject())))
    }

    @Test fun aFailedActionMayBeTriedAgain() {
        val data = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE)
        val tools = Tools(data, null, heard = { listOf("I read for 5 minutes") }, turn = { 1 })
        val args = { JSONObject().put("habit", "h99").put("minutes", 5).put("said", "read for 5 minutes") }
        assertTrue(tools.run("log_minutes", args()).has("error"))
        assertTrue(tools.run("log_minutes", args()).has("error"))
    }

    /** Added, taken back, and asked for again at once: they mean it. */
    @Test fun theSameWordsAfterAnUndoCountAgain() {
        var turn = 1
        val data = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE)
        val said = mutableListOf("I drank a glass of water")
        val tools = Tools(data, null, heard = { said }, turn = { turn }, clock = { 0L })
        fun drink() = tools.run("add_count", JSONObject().put("habit", "h2").put("amount", 1).put("said", "I drank a glass of water"))
        assertTrue(Brain.changed("add_count", drink()))
        turn = 2; said += "Undo that"
        assertTrue(Brain.changed("undo", tools.run("undo", JSONObject())))
        turn = 3; said += "I drank a glass of water"
        assertTrue(Brain.changed("add_count", drink()))
    }

    private class Drinks {
        val data = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE)
        private var turn = 0
        private val said = mutableListOf<String>()
        val tools = Tools(data, null, heard = { said }, turn = { turn }, clock = { turn * 4_000L })
        fun drink(words: String) = tools.run("add_count", JSONObject().also { turn++; said += words }.put("habit", "h2").put("amount", 1).put("said", words))
        fun water() = data.snapshot().habits.first { it.id == "h2" }.amount
    }

    /** Saved, undone with a tap, said again: it counts, or the tick would be a lie. */
    @Test fun sayingItAgainAfterATappedUndoCounts() {
        val d = Drinks()
        val before = d.water()
        assertTrue(Brain.changed("add_count", d.drink("a glass of water")))
        assertTrue(d.tools.undoFromReceipt().optBoolean("ok"))
        assertEquals(before, d.water(), 0.0)
        assertTrue(Brain.changed("add_count", d.drink("a glass of water")))
        assertEquals(before + 1, d.water(), 0.0)
    }

    @Test fun oneMoreSaidTwiceIsTwoMore() {
        val d = Drinks()
        val before = d.water()
        d.drink("one more glass of water"); d.drink("one more glass of water")
        assertEquals(before + 2, d.water(), 0.0)
    }
}
