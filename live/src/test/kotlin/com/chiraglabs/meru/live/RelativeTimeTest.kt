package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** "In an hour" is counted by the phone, however long ago Gemini was last told the time. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class RelativeTimeTest {
    private var now = LocalDateTime.of(2026, 12, 24, 14, 5)
    private val sent = mutableListOf<JSONObject>()
    private var said = ""
    private val fake = FakeMeru(now = { now })
    private val meru = object : MeruPort by fake {
        override fun call(name: String, args: JSONObject, heard: List<String>): JSONObject { sent += JSONObject(args.toString()); return JSONObject().put("ok", true).put("say", "Done.") }
    }
    private val tools = Tools(meru, null, heard = { listOf(said) }, lists = fake)
    private fun run(name: String, words: String, args: JSONObject): JSONObject { said = words; tools.run(name, args); return sent.last() }

    @Test fun inAnHourIsWorkedOutFromThePhonesClock() {
        val a = run("add_task", "Remind me to call the bank in an hour", JSONObject().put("title", "Call the bank").put("due_time", "+60"))
        assertEquals("15:05 2026-12-24", a.getString("due_time") + " " + a.getString("due_date"))
        now = now.plusHours(3)
        assertEquals("18:05", run("add_task", "Remind me to call the shop in an hour", JSONObject().put("title", "Call the shop").put("due_time", "+60")).getString("due_time"))
    }

    @Test fun acrossMidnightItIsTheNextDay() {
        now = LocalDateTime.of(2026, 12, 31, 23, 30)
        val a = run("add_task", "Remind me to call home in an hour", JSONObject().put("title", "Call home").put("due_time", "+60").put("due_date", "2026-12-31"))
        assertEquals("00:30 2027-01-01", a.getString("due_time") + " " + a.getString("due_date"))
    }

    @Test fun anotherDayInTheWordsDoesNotMoveIt() {
        val a = run("add_task", "In an hour remind me to pack for tomorrow", JSONObject().put("title", "Pack for tomorrow").put("due_time", "+60"))
        assertEquals("2026-12-24", a.getString("due_date"))
    }

    @Test fun agoIsCountedBackAndTodayNeedsNoDate() {
        val a = JSONObject().put("habit", "h1").put("at", "-20")
        RelativeTime.settle(a, now)
        assertEquals("13:45", a.getString("at"))
        assertFalse(a.has("date"))
        now = LocalDateTime.of(2026, 12, 25, 0, 10)
        val b = JSONObject().put("at", "-20 min")
        RelativeTime.settle(b, now)
        assertEquals("23:50 2026-12-24", b.getString("at") + " " + b.getString("date"))
    }

    @Test fun timesInsideAListAreCountedToo() {
        val a = JSONObject().put("events", JSONArray().put(JSONObject().put("start_time", "+90")).put(JSONObject().put("start_time", "18:00")))
        RelativeTime.settle(a, now)
        assertEquals(listOf("15:35", "18:00"), (0..1).map { a.getJSONArray("events").getJSONObject(it).getString("start_time") })
    }

    @Test fun aClockTimeStaysAsItIs() {
        val a = JSONObject().put("due_time", "08:30").put("due_date", "2026-12-25")
        assertFalse(RelativeTime.settle(a, now))
        assertEquals("08:30", a.getString("due_time"))
    }

    @Test fun busyForTheNextTwoHours() {
        fun busy(b: JSONObject) = JSONObject().put("busy", JSONArray().put(b)).also { RelativeTime.settle(it, now) }.getJSONArray("busy").getJSONObject(0)
        val a = busy(JSONObject().put("to", "+120"))
        assertEquals("16:05", a.getString("to"))
        assertEquals("2026-12-24", a.getString("day"))
        val b = busy(JSONObject().put("from", "+60").put("to", "+90"))
        assertEquals("15:05 15:35", b.getString("from") + " " + b.getString("to"))
        now = LocalDateTime.of(2026, 12, 24, 23, 0)
        val c = busy(JSONObject().put("to", "+120"))
        assertEquals("the rest of today", "24:00 2026-12-24", c.getString("to") + " " + c.getString("day"))
    }

    @Test fun afterAndBeforeAnHourFromNow() {
        val a = JSONObject().put("items", JSONArray().put(JSONObject().put("item", "t1").put("after", "+60")))
        RelativeTime.settle(a, now)
        assertEquals("15:05", a.getJSONArray("items").getJSONObject(0).getString("after"))
    }
}
