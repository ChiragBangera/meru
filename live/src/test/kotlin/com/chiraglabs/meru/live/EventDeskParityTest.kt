package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class EventDeskParityTest {
    private fun fake() = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE)
    private fun event(day: LocalDate) = JSONObject().put("events", JSONArray().put(JSONObject()
        .put("title", "Practice").put("date", day.toString()).put("start_time", "12:00").put("time_zone", "UTC")))

    @Test fun realAndPretendUseTheRightStore() {
        val desk = fake()
        val target = fake()
        val date = Evals.NOW.toLocalDate().plusDays(2)
        val demo = Tools(desk, null)
        assertTrue(demo.run("add_events", event(date)).optBoolean("ok"))
        assertEquals("e1", desk.snapshot().events.single().id)
        assertEquals("17:30", desk.snapshot().events.single().time.toString())
        assertTrue(demo.undoFromReceipt().optBoolean("ok"))
        val original = target.snapshot()
        val real = Tools(target, null, desk = desk)
        assertTrue(real.run("add_events", event(date)).optBoolean("ok"))
        assertEquals("e2", desk.snapshot().events.single().id)
        assertTrue(target.snapshot().events.isEmpty())
        assertEquals("Practice", target.snapshot().tasks.single { it.title == "Practice" }.title)
        assertTrue(real.undoFromReceipt().optBoolean("ok"))
        assertEquals(original, target.snapshot())
        assertTrue(desk.snapshot().events.isEmpty())

        val port = object : MeruPort by target {}
        val production = Tools(port, null)
        val tomorrow = LocalDate.now().plusDays(2)
        assertTrue(production.run("add_events", event(tomorrow)).optBoolean("ok"))
        assertTrue(target.snapshot().tasks.any { it.title == "Practice" })
        assertTrue(production.run("add_events", event(tomorrow)).has("error"))
        assertTrue(production.undoFromReceipt().optBoolean("ok"))
        assertEquals(original, target.snapshot())
    }

    @Test fun listsRetainIdentityAfterLookupsAndUndo() {
        val desk = fake()
        val first = desk.keepList("practice", "2027-01-10 | Practice | no time")
        assertEquals("L1", first.getString("list"))
        val list = JSONObject().put("from_list", "L1")
        assertTrue(desk.call("add_events", list).has("error"))
        desk.pageRead()
        assertEquals("L2", desk.keepList("replacement", "2027-01-11 | Practice | 07:00 | UTC", true).getString("list"))
        assertTrue(desk.call("add_events", list).optBoolean("needs_answer"))
        assertTrue(desk.call("add_events", event(LocalDate.of(2027, 1, 10))).has("error"))
        assertTrue(desk.call("add_events", list.put("without_times_ok", true).put("remind_at", "08:00")).optBoolean("ok"))
        assertNull(desk.snapshot().events.single().time)
        assertTrue(desk.call("undo", JSONObject()).optBoolean("ok"))
        assertTrue(desk.call("add_events", JSONObject().put("from_list", "L2")).optBoolean("ok"))
        assertEquals(11, desk.snapshot().events.single().date.dayOfMonth)
    }
}
