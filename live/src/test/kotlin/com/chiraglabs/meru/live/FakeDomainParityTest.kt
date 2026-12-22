package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FakeDomainParityTest {
    @Test fun sharedUndoRestoresExactlyOneSnapshot() {
        var notifications = 0
        val meru = FakeMeru({ Evals.NOW }, Evals.ZONE, existingLunch = true) { notifications++ }
        val before = mutableListOf<MeruState>()
        fun action(name: String, request: String) {
            before += meru.snapshot()
            val reply = meru.call(name, JSONObject(request), listOf("Put the race in my calendar on the 2nd of January"))
            assertTrue(reply.toString(), reply.optBoolean("ok"))
            assertNotEquals(before.last(), meru.snapshot())
            assertEquals(before.size, notifications)
        }
        action("check_habit", """{"habit":"h4","said":"Run"}""")
        action("add_count", """{"habit":"h2","amount":2,"said":"two glasses of water"}""")
        action("log_minutes", """{"habit":"h3","minutes":5,"said":"Read five minutes"}""")
        action("tick_step", """{"habit":"h5","step":"Stretch","said":"stretch"}""")
        action("tick_checklist_item", """{"task":"t3","item":"Milk","said":"milk"}""")
        action("start_timer", """{"for":"h1","said":"meditate"}""")
        action("stop_timer", """{"minutes":12}""")
        action("log_day", """{"kind":"meal","label":"lunch","said":"I had lunch"}""")
        action("add_events", """{"events":[{"title":"Race","date":"2027-01-02"}]}""")
        action("add_note", """{"text":"Check results"}""")
        meru.call("report", JSONObject().put("measure", "meals"))
        for (prior in before.asReversed()) {
            assertTrue(meru.call("undo", JSONObject()).optBoolean("ok"))
            assertEquals(prior, meru.snapshot())
        }
        assertEquals(2 * before.size, notifications)
        assertTrue(meru.call("undo", JSONObject()).has("error"))
    }

    @Test fun onlyThirtySnapshotsAreRetainedAcrossDomains() {
        val meru = FakeMeru({ Evals.NOW }, Evals.ZONE)
        repeat(31) { meru.call("add_note", JSONObject().put("text", "note $it")) }
        repeat(30) { assertTrue(meru.call("undo", JSONObject()).optBoolean("ok")) }
        assertTrue(meru.call("undo", JSONObject()).has("error"))
        assertEquals(listOf("note 0"), meru.notes)
    }
}
