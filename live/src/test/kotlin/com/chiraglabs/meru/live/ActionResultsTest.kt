package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ActionResultsTest {
    @Test fun changedAlreadyDoneAndFailureStayDistinct() {
        fun outcome(name: String, result: JSONObject) =
            Brain.changed(name, result) to Brain.alreadyDone(name, result)
        val saved = JSONObject().put("ok", true).put("say", "Saved.")
        assertEquals(true to false, outcome("add_task", saved))
        assertEquals(false to false, outcome("find", saved))
        assertEquals(false to false, outcome("add_task", JSONObject().put("error", "Denied")))
        assertEquals(false to false, outcome("add_task", JSONObject().put("needs_answer", true)))
        assertEquals(true to false, outcome("add_events", saved.put("problems", JSONArray().put("one failed"))))
        assertEquals(false to false, outcome("add_task", saved.put("say", "Nothing changed.")))
        assertEquals(false to false, outcome("add_task", saved.put("say", "Saved.").put("changed", false)))
        assertEquals(false to true, outcome("stop_timer", saved))
        assertEquals(false to true, outcome("check_habit", saved.put("say", "Already done.")))
        assertTrue(Claims.found("I've added a task."))
    }
}
