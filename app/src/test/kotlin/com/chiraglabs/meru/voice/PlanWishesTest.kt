package com.chiraglabs.meru.voice

import android.Manifest
import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.calendar.CalendarChoices
import com.chiraglabs.meru.calendar.FakeCalendarProvider
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.live.EventCard
import com.chiraglabs.meru.plan.Hours
import com.chiraglabs.meru.plan.PlanDesk
import com.chiraglabs.meru.plan.PlanHours
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** What people say to a suggestion, from the talks with the real Gemini that went wrong. Tuesday 22 December, 6:30 pm, free from 7 to 11. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PlanWishesTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.systemDefault()
    private val date = LocalDate.of(2026, 12, 22)
    private val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
    private val repo = Repository(db)
    private var now: LocalDateTime = date.atTime(18, 30)
    private lateinit var hours: PlanHours
    private lateinit var voice: VoiceActions
    private val heard = ArrayList<String>()

    private fun at(day: LocalDate = date) = day.atStartOfDay(zone).toInstant().toEpochMilli()

    @Before fun setUp() {
        FakeCalendarProvider().install()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        val google = GoogleCalendar(app, CalendarChoices(folder.root.resolve("calendars.json")), zone)
        hours = PlanHours(folder.root.resolve("plan.json")) { date }.apply { save(Hours(DayOfWeek.entries.take(5).toSet(), start = 570, end = 1110, after = 30, until = 1410, before = 30)) }
        voice = VoiceActions(repo, db, now = { now.atZone(zone).toInstant().toEpochMilli() }, zone = zone, plan = VoicePlan(PlanDesk(repo, google, hours, zone, { null }) { now }, { PlanCalendar.READY }, { false }))
    }
    @After fun tearDown() = db.close()

    private suspend fun task(title: String, minutes: Int? = 30, due: LocalDate? = date) =
        repo.saveTask(TaskEntity(title = title, dueAt = due?.let { at(it) }, allDay = due != null, durationMinutes = minutes))
    private suspend fun habit(title: String, minutes: Double? = 45.0) = repo.saveHabit(
        HabitEntity(title = title, trackingMode = (if (minutes == null) TrackingMode.DONE else TrackingMode.MINUTES).ordinal, target = minutes ?: 1.0, planKind = PlanKind.ANYTIME.ordinal,
            createdAt = at(date.minusDays(1)), frequencyMode = FrequencyMode.DAILY.ordinal))
    private suspend fun row(id: Long) = db.taskDao().getById(id)!!

    /** One sentence, and what Gemini made of it. */
    private suspend fun say(words: String, what: String, build: JSONObject.() -> Unit = {}): JSONObject {
        if (heard.lastOrNull() != words) heard += words
        return voice.call(VoiceContract.PLAN, JSONObject().put("do", what).apply(build), heard.takeLast(4))
    }
    private fun JSONObject.items(vararg items: JSONObject) = put("items", JSONArray(items.toList()))
    private fun item(id: String, build: JSONObject.() -> Unit = {}) = JSONObject().put("item", id).apply(build)
    /** What was heard aloud: everything since the suggestion began, the last [fresh] of it since it changed. */
    private fun JSONObject.told(vararg replies: String, fresh: Int = 1, seen: Boolean = true) =
        put("told", JSONObject().put("replies", JSONArray(replies.toList())).put("fresh", fresh)).put("seen", seen)
    /** Key and start of each suggested thing, by day. */
    private fun JSONObject.plan(): Map<String, List<String>> = getJSONArray("days").let { l -> (0 until l.length()).map { l.getJSONObject(it) } }
        .associate { d -> d.getString("day").substringAfter(" ").take(10) to d.optJSONArray("suggested").let { s -> (0 until (s?.length() ?: 0)).map { s!!.getString(it) } } }
    private fun JSONObject.all() = plan().values.flatten()

    private var guitar = 0L; private var pack = 0L; private var shelf = 0L
    /** Shelf 60, guitar 45 and packing 30: all fit. */
    private suspend fun three() { guitar = habit("Guitar practice"); pack = task("Pack"); shelf = task("Paint the shelf", 60) }
    private suspend fun set() = listOf(row(pack).plannedDay != null, row(shelf).plannedDay != null, db.planDao().getPlanOverride(guitar, at(), extra = false) != null).count { it }
    private fun JSONObject.time(title: String) = all().first { it.contains(title) }.take(5).let { val (h, m) = it.split(":").map(String::toInt); if (h > 12) "${h - 12}:%02d".format(m) else "$h:%02d".format(m) }

    // ── A yes means what was said ────────────────────────────────────────

    @Test fun `a yes saves only when all of it was told`() = runBlocking<Unit> {
        three()
        val r = say("Plan my evening", "suggest")
        val two = "I'd put guitar practice at ${r.time("Guitar")} and packing at ${r.time("Pack")}. Shall I set that?"
        val asked = say("Yes", "set") { told(two) }
        assertTrue(asked.toString(), asked.getBoolean("needs_answer") && !asked.optBoolean("changed"))
        assertEquals("one was never mentioned", 0, set())
        assertTrue(asked.getString("say"), asked.getString("say").contains("Paint the shelf"))
        assertTrue(say("Yes please", "set") { told(two, asked.getString("say")) }.getBoolean("changed"))
        assertEquals(3, set())
    }

    @Test fun `told in any of the usual ways counts`() = runBlocking<Unit> {
        three()
        val r = say("Plan my evening", "suggest")
        val (g, p, s) = listOf(r.time("Guitar"), r.time("Pack"), r.time("Paint"))
        val good = listOf(
            "Guitar practice at $g, pack at $p, and painting the shelf at $s. Shall I set that?",
            "At $g guitar practice, at $p packing, and at $s the shelf. Okay?",
            "You could do guitar from $g PM for 45 minutes, then the shelf at $s p.m. for an hour, and pack at $p.",
            "Guitar practice at $g, pack at $p, and one more on your screen. Shall I set all three?",
            "", // the card shows all of it, and nothing was said beside it
        )
        val bad = listOf(
            "Guitar practice at $p, pack at $g, and paint the shelf at $s. Okay?",
            "Guitar practice at $g and pack at $p. Okay?",
            "Guitar practice at $g and two more. Pack at 3:15.",
            "Guitar practice at $g, pack at $p, and two more on your screen.",
        )
        for (told in good) {
            say("Plan my evening", "suggest")
            assertTrue(told, say("Yes", "set") { told(told) }.optBoolean("changed"))
            voice.call(VoiceContract.UNDO, JSONObject()); heard.clear()
        }
        for (told in bad) {
            say("Plan my evening", "suggest")
            assertFalse(told, say("Yes", "set") { told(told) }.optBoolean("changed"))
            assertEquals(told, 0, set()); heard.clear()
        }
    }

    @Test fun `what they can't see has to be told in full, on whatever way the yes comes in`() = runBlocking<Unit> {
        three()
        for (what in listOf("set", "suggest", "change", "drop")) {
            heard.clear()
            val r = say("Plan my evening", "suggest") { put("seen", false) }
            assertFalse(say("Yes", what) { told("Guitar practice at ${r.time("Guitar")} and two more. Shall I set all three?", seen = false) }.optBoolean("changed"))
        }
        assertEquals(0, set())
    }

    @Test fun `what was told before a change still counts for the rest`() = runBlocking<Unit> {
        three()
        val r = say("Plan my evening", "suggest")
        val first = "Guitar practice at ${r.time("Guitar")}, pack at ${r.time("Pack")} and paint the shelf at ${r.time("Paint")}. Okay?"
        val c = say("Pack at ten instead", "change") { items(item("t$pack") { put("time", "22:00") }) }
        assertTrue(c.toString(), c.getBoolean("needs_answer"))
        assertFalse("the old time", say("Yes", "set") { told(first) }.optBoolean("changed"))
        assertTrue(say("Yes please", "set") { told(first, "Packing is at 10 then. The rest is as before. Shall I set that?") }.optBoolean("changed"))
        assertEquals(1320, row(pack).plannedMinute)
    }

    @Test fun `a tap on the card needs no telling`() = runBlocking<Unit> {
        three()
        val card = EventCard.of(say("Plan my evening", "suggest"))!!
        assertTrue(voice.call(VoiceContract.ANSWER_EVENT, JSONObject().put("id", card.buttons.first().value)).getBoolean("changed"))
        assertEquals(3, set())
    }

    // ── What they want different ─────────────────────────────────────────

    @Test fun `only two things is two things, and stays two`() = runBlocking<Unit> {
        three()
        assertEquals(3, say("Plan my evening", "suggest").all().size)
        assertEquals(2, say("Only two things", "suggest") { put("most", 2) }.all().size)
        assertEquals("also as a change", 2, say("Only two things please", "change") { put("most", 2) }.all().size)
        assertEquals("in another version too", 2, say("Give me another version", "suggest") { put("other", true) }.all().size)
        assertTrue("not the number they said", say("Just one thing", "suggest") { put("most", 2) }.has("error"))
        assertEquals("until they say so", 3, say("Okay, plan everything after all", "suggest").all().size)
    }

    @Test fun `only two things when there is one says so`() = runBlocking<Unit> {
        task("Pack")
        val r = say("Plan my evening, only two things", "suggest") { put("most", 2) }
        assertEquals(1, r.all().size)
        assertTrue(r.getString("say"), r.getString("say").contains("only one", true))
    }

    @Test fun `too tired asks for less and drops nothing`() = runBlocking<Unit> {
        three()
        say("Plan my evening", "suggest")
        for (words in listOf("I'm too tired for all that", "That's too much")) {
            val r = say(words, "drop")
            assertTrue("$words: $r", r.getString("error").contains("lighter"))
        }
        val less = say("That's too much", "suggest") { put("lighter", true) }
        assertEquals(1, less.all().size)
        assertTrue(less.getBoolean("needs_answer"))
    }

    @Test fun `a change needs no special word`() = runBlocking<Unit> {
        three()
        say("Plan my evening", "suggest")
        val r = say("Hmm, guitar sounds nicer once the house is quiet", "change") { items(item("h$guitar") { put("after", "21:00") }) }
        assertFalse(r.toString(), r.has("error"))
        assertTrue(r.time("Guitar"), r.all().first { it.contains("Guitar") } >= "21:00")
    }

    @Test fun `another version is another one, and says when there is none`() = runBlocking<Unit> {
        three()
        val seen = mutableSetOf(say("Plan my evening", "suggest").all().map { it.take(11) + it.substringAfter(" ").take(9) }.toSet())
        repeat(2) { n ->
            val r = say("Give me another version${"!".repeat(n)}", "suggest") { put("other", true) }
            assertTrue("$n: $r", seen.add(r.all().map { it.take(11) + it.substringAfter(" ").take(9) }.toSet()))
            assertEquals(3, r.all().size)
        }
        heard.clear(); db.taskDao().getById(shelf)
        voice.call("delete_task", JSONObject().put("task", "t$shelf"), listOf("Delete paint the shelf"))
        voice.call("delete_task", JSONObject().put("task", "t$pack"), listOf("Delete pack"))
        now = date.atTime(21, 40)
        val r = say("Plan the last hour", "suggest")
        assertEquals(1, r.all().size)
        val same = say("Another version", "suggest") { put("other", true) }
        assertTrue(same.getString("say"), same.getString("say").contains("no other"))
        assertEquals(r.all().map { it.take(5) }, same.all().map { it.take(5) })
    }

    @Test fun `what was left out or moved by them stays so in every later version`() = runBlocking<Unit> {
        three()
        say("Plan my evening", "suggest")
        say("Leave guitar practice out", "change") { items(item("h$guitar") { put("out", true) }) }
        say("Pack at ten", "change") { items(item("t$pack") { put("time", "22:00") }) }
        for ((words, args) in listOf("Give me another version" to "other", "Plan my evening again" to "")) {
            val r = say(words, "suggest") { if (args.isNotEmpty()) put(args, true) }
            assertTrue("$words: $r", r.all().none { it.contains("Guitar") } && r.time("Pack") == "10:00")
        }
        val back = say("Put guitar practice back in", "change") { items(item("h$guitar") { put("after", "19:00") }) }
        assertTrue(back.toString(), back.all().any { it.contains("Guitar") })
        assertTrue(say("Plan it again", "suggest").all().any { it.contains("Guitar") })
    }

    @Test fun `plan it again but not before eight starts at eight`() = runBlocking<Unit> {
        three()
        say("Plan my evening", "suggest")
        assertTrue("Meru doesn't act as if it had", say("Plan it again but not before eight", "suggest").getString("error").contains("from"))
        val r = say("Plan it again but not before eight", "suggest") { put("from", "2026-12-22T20:00") }
        assertTrue(r.toString(), r.all().isNotEmpty() && r.all().all { it >= "20:00" })
        assertTrue(say("Another version", "suggest") { put("other", true) }.all().all { it >= "20:00" })
    }

    // ── Days ─────────────────────────────────────────────────────────────

    @Test fun `not before eleven and the evening kept free`() = runBlocking<Unit> {
        now = date.plusDays(3).atTime(20, 0) // Friday, so Saturday has no work
        val saturday = date.plusDays(4)
        listOf("Paint the shelf", "Clean the oven").forEach { task(it, 60, saturday) }
        val words = "Plan tomorrow, not before eleven, and keep the evening free"
        for (wrong in listOf<JSONObject.() -> Unit>({ put("from", "${saturday}T11:00") }, { put("from", "${saturday}T11:00"); put("busy", JSONArray().put(JSONObject().put("day", "$saturday").put("from", "17:00").put("to", "24:00"))) })) {
            heard.clear()
            val r = say(words, "suggest", wrong)
            assertTrue(r.toString(), r.all().size == 2 && r.all().all { it >= "11:00" && it.substring(6, 11) <= "17:00" })
        }
        heard.clear()
        say(words, "suggest") { put("from", "${saturday}T17:00"); put("to", "${saturday}T23:59") }.let { r -> assertTrue(r.toString(), r.has("error") || r.all().all { it >= "11:00" && it < "17:00" }) }
    }

    @Test fun `my week except Friday has no Friday`() = runBlocking<Unit> {
        three()
        val friday = "2026-12-25"
        val r = say("Plan my week except Friday", "suggest") { put("from", "2026-12-22"); put("to", "2026-12-27") }
        assertFalse(r.plan().toString(), friday in r.plan())
        assertEquals(5, r.plan().size)
        assertFalse("later versions as well", friday in say("Make it lighter", "suggest") { put("lighter", true) }.plan())
        assertFalse(friday in say("Plan my week again", "suggest").plan())
    }

    @Test fun `two days that aren't beside each other are both offered and both set`() = runBlocking<Unit> {
        val habit = habit("Guitar practice")
        for (send in listOf<JSONObject.() -> Unit>({ put("days", JSONArray(listOf("2026-12-24", "2026-12-26"))) }, { put("from", "2026-12-24"); put("to", "2026-12-26") }, { put("from", "2026-12-24") })) {
            heard.clear()
            val r = say("Plan Thursday and Saturday", "suggest", send)
            assertEquals(r.toString(), setOf("2026-12-24", "2026-12-26"), r.plan().keys)
            assertTrue(say("Yes", "set").getBoolean("changed"))
            assertNotNull(db.planDao().getPlanOverride(habit, at(date.plusDays(2)), extra = false)); assertNotNull(db.planDao().getPlanOverride(habit, at(date.plusDays(4)), extra = false))
            voice.call(VoiceContract.UNDO, JSONObject())
        }
        heard.clear()
        assertEquals("a stretch of days is all of them", 3, say("Plan Thursday to Saturday", "suggest") { put("from", "2026-12-24"); put("to", "2026-12-26") }.plan().size)
    }

    // ── Hours for one day ────────────────────────────────────────────────

    @Test fun `finishing at four tomorrow is for tomorrow`() = runBlocking<Unit> {
        val was = hours.state.value.hours
        task("Paint the shelf", 60, date.plusDays(1))
        val words = "I finish work at four tomorrow. Plan my day tomorrow"
        assertTrue("what they said isn't passed over", say(words, "suggest") { put("from", "2026-12-23") }.getString("error").contains("work_end"))
        val r = say(words, "suggest") { put("from", "2026-12-23"); put("work_end", "16:00") }
        assertEquals("16:30", r.all().single().take(5))
        assertEquals(was, hours.state.value.hours)
        assertEquals("the day after is as always", 1110, hours.state.value.on(date.plusDays(2))!!.second)
        // It is still so after Meru was closed.
        assertEquals(960, PlanHours(folder.root.resolve("plan.json")) { date }.state.value.on(date.plusDays(1))!!.second)
    }

    @Test fun `hours change for good only when they speak of every day`() = runBlocking<Unit> {
        val was = hours.state.value.hours!!
        assertTrue(say("I finish at four tomorrow", "hours") { put("work_end", "16:00") }.getBoolean("ok"))
        assertEquals(was, hours.state.value.hours); assertEquals(960, hours.state.value.on(date.plusDays(1))!!.second)
        voice.call(VoiceContract.UNDO, JSONObject())
        assertEquals(1110, hours.state.value.on(date.plusDays(1))!!.second)
        assertTrue(say("I finish at four", "hours") { put("work_end", "16:00") }.getString("error").contains("every day"))
        assertEquals(was, hours.state.value.hours)
        assertTrue(say("From now on I finish at four", "hours") { put("work_end", "16:00") }.getBoolean("ok"))
        assertEquals(960, hours.state.value.hours!!.end)
    }

    // ── Right after saving ───────────────────────────────────────────────

    @Test fun `yes, and then but not that one, takes only that one back`() = runBlocking<Unit> {
        for (how in listOf("drop", "set", "change")) {
            heard.clear(); three()
            say("Plan my evening", "suggest")
            assertTrue(say("Yes", "set").getBoolean("changed"))
            val r = say("But not paint the shelf", how) { if (how == "change") items(item("t$shelf") { put("out", true) }) }
            assertTrue("$how: $r", r.optBoolean("changed"))
            assertNull(row(shelf).plannedDay); assertNotNull(row(pack).plannedDay)
            val say = r.getString("say")
            assertTrue(say, say.contains("Paint the shelf") && say.contains("Pack") && say.contains("stay"))
            assertTrue("said also with talk back off", r.getJSONArray("problems").length() > 0)
            voice.call(VoiceContract.UNDO, JSONObject())
            assertNotNull("undo puts it back", row(shelf).plannedDay)
            voice.call(VoiceContract.UNDO, JSONObject())
            assertEquals(0, set())
            listOf(pack, shelf).forEach { db.taskDao().getById(it)?.let { t -> repo.saveTask(t.copy(done = true)) } }
            repo.saveHabit(db.habitDao().getById(guitar)!!.copy(deleted = true))
        }
    }

    @Test fun `a no after saving isn't answered as if nothing was set`() = runBlocking<Unit> {
        three()
        say("Plan my evening", "suggest"); say("Yes", "set")
        val r = say("I'm too tired for all that", "drop")
        assertFalse(r.toString(), r.optString("say").contains("Nothing was set"))
        assertTrue(r.optString("error").contains("undo"))
        assertEquals(3, set())
    }

    @Test fun `a yes after its time has passed gets a new time first`() = runBlocking<Unit> {
        three()
        val r = say("Plan my evening", "suggest")
        now = date.atTime(19, 20)
        val late = say("Okay, set it", "set")
        assertTrue(late.toString(), late.getBoolean("needs_answer") && late.getString("say").contains("has passed"))
        assertEquals(0, set())
        assertTrue(late.toString(), late.all().size == 3 && late.all().all { it >= "19:20" })
        assertNotEquals(r.all(), late.all())
        assertTrue(say("Yes", "set").getBoolean("changed"))
        assertEquals(3, set())
    }

    // ── Shorter answers ──────────────────────────────────────────────────

    @Test fun `at most three are named, and how many there are`() = runBlocking<Unit> {
        repeat(5) { task(listOf("Pack", "Sweep", "Iron", "Bake", "Read")[it], 15) }
        val r = say("Plan my evening", "suggest")
        val brief = r.getString("brief")
        assertEquals(brief, 3, listOf("Pack", "Sweep", "Iron", "Bake", "Read").count { it in brief })
        assertTrue(brief, brief.contains("2 more") && brief.contains("all 5"))
        assertFalse("no free stretches", r.getString("say").contains("free"))
        assertTrue("and that is enough for a yes", say("Yes", "set") { told(brief) }.getBoolean("changed"))
    }

    @Test fun `without the card fewer are offered instead of a long list`() = runBlocking<Unit> {
        repeat(8) { task("Job number ${"ABCDEFGH"[it]}", 10) }
        val r = say("Plan my evening", "suggest") { put("seen", false) }
        assertEquals(5, r.all().size)
        assertTrue(r.getString("say"), r.getString("say").contains("3 more"))
        assertTrue(say("Yes", "set") { told(r.getString("say"), seen = false) }.getBoolean("changed"))
    }

    @Test fun `what wasn't counted is offered in a sentence and can join`() = runBlocking<Unit> {
        three()
        val stretch = habit("Stretch", null); val mum = task("Call mum", 15, null)
        val r = say("Plan my evening", "suggest")
        assertTrue(r.getString("say"), r.getString("say").contains("Stretch") && r.getString("say").contains("Call mum"))
        val with = say("Yes, add stretch and call mum too", "change") { items(item("h$stretch"), item("t$mum")) }
        assertTrue(with.toString(), with.getBoolean("needs_answer") && with.all().size == 5)
        assertNull("nothing is saved on the way", row(mum).plannedDay)
        assertFalse("offered once", with.getString("say").contains("aren't in it"))
    }

    // ── One thing ────────────────────────────────────────────────────────

    @Test fun `asked to plan one thing, only that is planned`() = runBlocking<Unit> {
        three()
        val r = say("Find a time for painting the shelf tonight", "suggest") { put("only", JSONArray(listOf("t$shelf"))) }
        assertEquals(1, r.all().size)
        assertTrue(r.all().single().contains("Paint the shelf"))
        val mum = task("Call mum", 15, null)
        heard.clear()
        assertTrue("also one that has no date", say("Plan the call with mum tonight", "suggest") { put("only", JSONArray(listOf("Call mum"))) }.all().single().contains("(t$mum)"))
        assertTrue(say("Plan yoga tonight", "suggest") { put("only", JSONArray(listOf("yoga"))) }.getString("error").contains("add_task"))
    }

    // ── A yes is no number ───────────────────────────────────────────────

    @Test fun `yes to how long is asked again, shorter`() = runBlocking<Unit> {
        val bank = task("Call the bank", null)
        val r = say("Plan my evening", "suggest")
        assertTrue(r.getString("say").contains("How long does Call the bank take?"))
        val again = say("Yes", "set")
        assertTrue(again.toString(), again.getBoolean("needs_answer") && again.getString("say").contains("How many minutes"))
        assertTrue("a length nobody said", say("Yes", "change") { items(item("t$bank") { put("minutes", 240) }) }.let { it.has("error") || it.optBoolean("needs_answer") && it.all().isEmpty() })
        assertTrue(say("Well, call the bank tonight", "change") { items(item("t$bank") { put("minutes", 240) }) }.has("error"))
        assertEquals(1, say("Half an hour", "change") { items(item("t$bank") { put("minutes", 30) }) }.all().size)
    }

    @Test fun `with a plan to say yes to there is only that question`() = runBlocking<Unit> {
        three(); task("Call the bank", null)
        val say = say("Plan my evening", "suggest").getString("say")
        assertEquals(say, 1, say.count { it == '?' })
        assertTrue(say, say.contains("Call the bank"))
        assertTrue(say("Yes", "set").getBoolean("changed"))
    }
}
