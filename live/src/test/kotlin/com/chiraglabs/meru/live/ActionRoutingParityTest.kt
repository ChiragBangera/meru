package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ActionRoutingParityTest {
    private val meru = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE, existingLunch = true)
    private var now = 100_000L
    private var turn = 1
    private var words = "I drank two glasses of water"
    private val tools = Tools(meru, null, heard = { listOf(words) }, turn = { turn }, clock = { now })

    @Test fun sameTurnEchoAndExplicitMore() {
        fun add(amount: Number): Boolean {
            val request = JSONObject().put("habit", "h2").put("amount", amount).put("said", words)
            return Brain.changed("add_count", tools.run("add_count", request))
        }
        assertTrue(add(2))
        assertFalse(add(2.0))
        turn++
        now += 14_999
        assertFalse(add(2))
        now++
        assertTrue(add(2))
        turn++
        words = "One more glass of water"
        assertTrue(add(1))
        assertFalse(add(1))
        turn++
        assertTrue(add(1))
        words = "Undo that"
        turn++
        assertTrue(Brain.changed("undo", tools.run("undo", JSONObject())))
        assertFalse(Brain.changed("undo", tools.run("undo", JSONObject())))
        words = "I drank two glasses of water"
        turn++
        assertTrue(add(2))
        assertEquals(9.0, meru.snapshot().habits.single { it.id == "h2" }.amount, 0.0)
    }

    @Test fun lookupAndRefusalKeepPendingTarget() {
        val calls = mutableListOf<Pair<String, List<String>>>()
        val port = object : MeruPort by meru {
            override fun call(name: String, args: JSONObject, heard: List<String>): JSONObject {
                calls += name to heard
                if (name == "log_day") return JSONObject().put("needs_answer", true)
                return JSONObject()
            }
        }
        val tools = Tools(port, null, heard = { listOf(words) })
        words = "I had lunch"
        tools.run("add_habit", JSONObject().put("title", "Lunch"))
        tools.run("find", JSONObject().put("query", "Lunch"))
        words = "No, just log it"
        tools.run("undo", JSONObject())
        assertEquals(listOf("log_day", "find", "log_day"), calls.map { it.first })
        assertEquals(listOf(words), calls.last().second)
        for (text in listOf("I don't want a new habit", "No, don't add that", "")) {
            words = text
            val reply = tools.run("add_habit", JSONObject().put("title", "Cycling").put("said", "Create a new habit"))
            assertTrue(reply.toString(), reply.has("error"))
        }
        assertEquals(3, calls.size)
    }
}
