package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DestinationParityTest {
    @Test fun undoUsesOriginalOwnerInReverseOrder() {
        val desk = FakeMeru({ Evals.NOW }, Evals.ZONE)
        val local = FakeMeru({ Evals.NOW }, Evals.ZONE)
        val original = local.snapshot()
        val removed = mutableListOf<Long>()
        val written = mutableListOf<CalendarAdd>()
        val phone = object : CalendarStore {
            override fun available() = true
            override fun upcoming(days: Long, limit: Int) = emptyList<CalendarEvent>()
            override fun add(e: CalendarAdd): Long? {
                if (e.title == "Unavailable") return null
                written += e
                return written.size.toLong()
            }
            override fun remove(id: Long): Boolean = removed.add(id)
        }
        val tools = Tools(local, null, desk = desk, calendar = phone)
        fun save(destination: String, vararg events: String) = tools.run("add_events",
            JSONObject().put("to", destination).put("remind_at", "09:00").put("events", JSONArray(events.map { JSONObject(it) })))
        assertTrue(tools.run("check_habit", JSONObject().put("habit", "h4").put("said", "Run")).optBoolean("ok"))
        val afterHabit = local.snapshot()
        assertTrue(save("meru", """{"title":"Training","date":"2027-02-01","start_time":"17:30"}""").optBoolean("ok"))
        val afterTask = local.snapshot()
        val batch = save("calendar",
            """{"title":"Race","date":"2027-02-20","start_time":"10:00"}""",
            """{"title":"Anniversary","date":"2027-02-21","repeat":"yearly"}""",
            """{"title":"Unavailable","date":"2027-02-22"}""")
        assertTrue(batch.toString(), batch.optBoolean("ok"))
        assertEquals(1, batch.getJSONArray("problems").length())
        assertEquals(10, written.first().remindBefore)
        assertEquals(afterTask.tasks.size + 1, local.snapshot().tasks.size)
        assertTrue(tools.run("update_event", JSONObject()).has("error"))
        assertTrue(tools.undoFromReceipt().optBoolean("ok"))
        assertEquals(listOf(1L, 2L), removed)
        assertEquals(afterTask, local.snapshot())
        assertTrue(tools.run("undo", JSONObject()).optBoolean("ok"))
        assertEquals(afterHabit, local.snapshot())
        assertTrue(tools.run("undo", JSONObject()).optBoolean("ok"))
        assertEquals(original, local.snapshot())
        assertTrue(desk.snapshot().events.isEmpty())
        assertEquals(2, removed.size)
    }
}
