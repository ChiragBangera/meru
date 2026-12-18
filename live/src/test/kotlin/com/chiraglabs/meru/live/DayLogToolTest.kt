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
}
