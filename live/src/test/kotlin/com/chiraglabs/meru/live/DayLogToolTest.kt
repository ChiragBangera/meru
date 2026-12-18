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

    @Test fun aMealWithoutAHabitAsksBeforeSaving() {
        said = listOf("I had dinner")
        assertTrue(run("log", "kind" to "meal", "label" to "dinner", "said" to "dinner").optBoolean("needs_answer"))
        assertTrue(meru.dayLog.isEmpty())
        said += "just log it"
        assertTrue(run("log", "kind" to "reply", "choice" to "log", "said" to "just log it").optBoolean("ok"))
        assertEquals(1, meru.dayLog.size)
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

    @Test fun yesAlwaysDoThatKeepsThePromptedChoiceAndRemembers() {
        val data = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE, existingLunch = true)
        val said = mutableListOf("I had lunch")
        val tools = Tools(data, null, heard = { said })
        val ask = tools.run("log", JSONObject().put("kind", "meal").put("label", "lunch"))
        assertTrue(ask.toString(), ask.optBoolean("needs_answer"))
        said += "Yes, always do that"
        // Even if the model guesses choice=log, "always do that" confirms the offered check-off.
        val r = tools.run("log", JSONObject().put("kind", "reply").put("choice", "log").put("label", "lunch").put("said", "yes always do that"))
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertTrue(r.getString("say"), r.getString("say").contains("Lunch checked off and logged"))
        assertTrue(r.getString("say").contains("always check off Lunch", true))
        assertTrue(data.snapshot().habits.first { it.id == "hLunch" }.complete)
        assertEquals(1, data.dayLog.size)
    }

    @Test fun replayPhoneToolCallsThroughTheSameAssertionsAsTheTestApp() {
        val case = Evals.cases.single { it.id == Evals.LUNCH_CASE }
        val data = FakeMeru(now = { Evals.NOW }, existingLunch = case.existingLunch)
        val rec = EvalRecord()
        val heard = mutableListOf<String>()
        val tools = Tools(data, null, heard = { heard.toList() })
        val chat = Conversation()
        fun turn(tool: String, args: JSONObject) {
            val words = case.turns[heard.size]
            heard += words
            chat.speech(true, words, true)
            val r = tools.run(tool, args.put("said", words))
            chat.result(tool, r)
            rec.calls += EvalRecord.Call(tool, args, r)
            rec.replies += r.optString("say")
            rec.after += data.snapshot()
        }
        turn("log", JSONObject().put("kind", "meal").put("label", "lunch"))
        turn("complete_task", JSONObject().put("task", "hLunch"))
        heard += case.turns.last()
        val lookup = tools.run("find", JSONObject().put("query", "lunch"))
        assertTrue(lookup.optString("say").contains("already checked off"))
        assertTrue(!Brain.changed("find", lookup))
        heard.removeAt(heard.lastIndex)
        turn("add_habit", JSONObject().put("title", "Lunch").put("kind", "check").put("done_today", 1))
        assertEquals(emptyList<String>(), case.check(rec))
        rec.replies[2] = "What is your daily target? " + rec.replies[2]
        assertTrue(case.check(rec).isNotEmpty())
        assertEquals(1, chat.saved.size)
        assertEquals(rec.after.first().tasks, rec.final.tasks)
        assertTrue(tools.undoFromReceipt().optBoolean("ok"))
        assertEquals(rec.after.first(), data.snapshot())
    }
}
