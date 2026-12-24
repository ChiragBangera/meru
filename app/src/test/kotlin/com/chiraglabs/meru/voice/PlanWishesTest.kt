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
    /** What was heard aloud in this conversation so far. */
    private fun JSONObject.told(vararg replies: String, seen: Boolean = true) =
        put("told", JSONObject().put("replies", JSONArray(replies.toList()))).put("seen", seen)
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

    // ── What a second look found ─────────────────────────────────────────

    private fun day(n: Long) = date.plusDays(n)
    private suspend fun guitarOn(n: Long) = db.planDao().getPlanOverride(guitar, at(day(n)), extra = false)

    @Test fun `a week with a daily habit can be set with what Meru says itself`() = runBlocking<Unit> {
        guitar = habit("Guitar practice"); task("Pack")
        val r = say("Plan my week", "suggest") { told() }
        assertTrue(r.getString("brief"), r.getString("brief").contains("more"))
        assertTrue(say("Yes", "set") { told(r.getString("brief")) }.optBoolean("changed"))
        assertNotNull(guitarOn(4))
    }

    @Test fun `the end of one thing is not the start of another`() = runBlocking<Unit> {
        guitar = habit("Guitar practice"); pack = task("Pack")
        for (seen in listOf(true, false)) for (told in listOf("Guitar practice from 7 to 7:45. Shall I set that?", "Guitar practice at 7. You're busy until 7:45.")) {
            heard.clear(); voice.call(VoiceContract.PLAN, JSONObject().put("do", "drop"), listOf("No"))
            say("Plan my evening", "suggest") { put("seen", seen) }
            say("Guitar at seven and pack at quarter to eight", "change") { items(item("h$guitar") { put("time", "19:00") }, item("t$pack") { put("time", "19:45") }); put("seen", seen) }
            assertFalse("$seen $told", say("Yes", "set") { told(told, seen = seen) }.optBoolean("changed"))
        }
        assertNull(row(pack).plannedDay)
    }

    @Test fun `what changed behind a saved move has to be told as well`() = runBlocking<Unit> {
        guitar = habit("Guitar practice"); val bank = task("Call the bank", 60, null)
        val r = say("Plan my evening", "suggest") { told() }
        val first = "Guitar practice at ${r.time("Guitar")}. Shall I set that?"
        assertEquals("7:00", r.time("Guitar"))
        assertTrue(say("Put call the bank at seven today", "change") { items(item("t$bank") { put("time", "19:00"); put("day", "2026-12-22") }); told(first) }.toString(), row(bank).plannedMinute == 1140)
        val yes = say("Yes, set the plan", "set") { told(first, "Shall I still set the plan?") }
        assertFalse(yes.toString(), yes.optBoolean("changed")); assertNull(guitarOn(0))
    }

    @Test fun `another time is agreed to however it is asked`() = runBlocking<Unit> {
        shelf = task("Paint the shelf", 60); pack = task("Pack")
        repo.saveTask(row(shelf).copy(plannedDay = date.toEpochDay(), plannedMinute = 1200, plannedMinutes = 60))
        val r = say("Put pack at eight tonight", "change") { items(item("t$pack") { put("time", "20:00") }); told() }
        assertTrue(r.toString(), r.getBoolean("needs_answer"))
        val card = r.getJSONObject("card").toString()
        val time = Regex("""\d+(:\d+)? pm""").findAll(card).map { it.value }.last { it != "8 pm" }
        val wrong = say("Yes", "set") { told("Pack can't go at 8. How about 6:50 instead?") }
        assertFalse(wrong.optBoolean("changed")); assertTrue(wrong.getString("say"), wrong.getString("say").contains(time) && wrong.getString("say").contains("Pack"))
        assertTrue(say("Yes please", "set") { told("Pack can't go at 8. How about 6:50 instead?", "Pack can't go at 8 because you're busy. How about $time instead?") }.optBoolean("changed"))
    }

    @Test fun `how many have no room isn't how many there are`() = runBlocking<Unit> {
        listOf("Swim", "Iron", "Bake", "Sweep", "Read", "Draw", "Write", "Knit", "Cook").forEach { task(it, 45) }
        val r = say("Plan my evening", "suggest") { told() }
        val told = r.optString("brief").ifEmpty { r.getString("say") }
        assertTrue(told, Regex("No room for .* and \\d more").containsMatchIn(told))
        assertTrue(told, say("Yes", "set") { told(told) }.optBoolean("changed"))
    }

    @Test fun `what was said about a refused suggestion isn't said about the next one`() = runBlocking<Unit> {
        guitar = habit("Guitar practice"); pack = task("Pack", 30, day(1))
        val r = say("Plan my evening", "suggest") { told() }
        val old = "Guitar practice at ${r.time("Guitar")}. Shall I set that?"
        say("No", "drop") { told(old) }
        val t = say("Plan tomorrow", "suggest") { put("from", "2026-12-23"); told(old, "Okay.") }
        assertEquals(2, t.all().size)
        assertFalse(say("Yes", "set") { told(old, "Okay.", "Tomorrow, pack at ${t.time("Pack")}. Shall I set that?") }.optBoolean("changed"))
        assertFalse("another day", say("Yes please", "set") { told(old, "Okay.", "Today, pack at ${t.time("Pack")} and guitar practice at ${t.time("Guitar")}.") }.optBoolean("changed"))
        assertTrue(say("Yes, do it", "set") { told(old, "Okay.", "Tomorrow, pack at ${t.time("Pack")} and guitar practice at ${t.time("Guitar")}.") }.optBoolean("changed"))
    }

    @Test fun `two things with one name are both told`() = runBlocking<Unit> {
        habit("Workout", 30.0); val t = task("Workout", 30)
        val r = say("Plan my evening", "suggest") { told() }
        val at = r.all().map { it.take(5) }.map { "${it.take(2).toInt() - 12}:${it.drop(3)}" }
        assertFalse(say("Yes", "set") { told("Workout at ${at[0]} pm. Shall I set that?", seen = false) }.optBoolean("changed"))
        assertTrue(say("Yes please", "set") { told("Workout at ${at[0]} pm. Shall I set that?", "Workout at ${at[0]} pm for 30 min, workout at ${at[1]} pm for 30 min. Shall I set that?", seen = false) }.optBoolean("changed"))
        assertNotNull(row(t).plannedDay)
    }

    @Test fun `parts of the day, one time for all and what was taken out are understood`() = runBlocking<Unit> {
        now = date.plusDays(3).atTime(20, 0)
        val sat = day(4)
        val run = task("Run", 30, sat); val yoga = task("Yoga", 30, sat); val draw = task("Draw", 30, sat)
        fun JSONObject.set3() = items(item("t$run") { put("time", "08:00") }, item("t$yoga") { put("time", "14:00") }, item("t$draw") { put("time", "19:00") })
        for (told in listOf("In the morning, run at 8, in the afternoon yoga at 2, and in the evening draw at 7. Okay?", "Run at 8, this afternoon yoga at 2, and draw at 7 in the evening.", "At 8 run, at 2 yoga and at 7 draw.")) {
            heard.clear(); say("Plan tomorrow", "suggest") { put("from", "$sat") }
            val c = say("Run at 8, yoga at 2 pm and draw at 7 pm", "change") { set3() }
            assertTrue(c.toString(), c.optBoolean("needs_answer"))
            assertTrue(told, say("Yes", "set") { told(told, seen = false) }.optBoolean("changed"))
            voice.call(VoiceContract.UNDO, JSONObject())
        }
        heard.clear(); say("Plan tomorrow", "suggest") { put("from", "$sat") }
        say("Leave run out, yoga at 2 pm and draw at 7 pm", "change") { items(item("t$run") { put("out", true) }, item("t$yoga") { put("time", "14:00") }, item("t$draw") { put("time", "19:00") }) }
        assertTrue(say("Yes", "set") { told("I took out run at 8, so it's yoga at 2 and draw at 7. Shall I set that?", seen = false) }.optBoolean("changed"))
    }

    @Test fun `one time for all of them, and a reason, are understood`() = runBlocking<Unit> {
        guitar = habit("Guitar practice"); pack = task("Pack", 30, day(1))
        val r = say("Plan tomorrow and Thursday", "suggest") { put("from", "2026-12-23"); put("to", "2026-12-24") }
        val (g1, g2) = r.plan().values.map { l -> l.first { it.contains("Guitar") }.take(5) }
        assertEquals(g1, g2)
        val g = "${g1.take(2).toInt() - 12}${g1.drop(2)}"
        assertFalse("not the time", say("Yes", "set") { told("Guitar practice tomorrow and on Thursday, both at 6:10 PM, and pack tomorrow at ${r.time("Pack")}.", seen = false) }.optBoolean("changed"))
        val told = "Pack at ${r.time("Pack")} tomorrow, because it's due then. Guitar practice tomorrow and on Thursday, both at $g PM. Shall I set that?"
        assertTrue(told, say("Yes please", "set") { told(told, seen = false) }.optBoolean("changed"))
    }

    @Test fun `what is said to be left out can't be set, and a wrong name can`() = runBlocking<Unit> {
        three()
        val r = say("Plan my evening", "suggest")
        val (g, p, s) = listOf(r.time("Guitar"), r.time("Pack"), r.time("Paint"))
        for (told in listOf("I left pack out. Guitar practice at $g and paint the shelf at $s.", "Guitar practice at $g and paint the shelf at $s, without pack."))
            assertFalse(told, say("Yes", "set") { told(told) }.optBoolean("changed").also { heard.clear(); say("Plan my evening", "suggest") })
        val busy = "Paint the shelf at $s and guitar practice at $g. How about a break at $p?"
        assertFalse(busy, say("Yes", "set") { told(busy) }.optBoolean("changed").also { heard.clear(); say("Plan my evening", "suggest") })
        if (!p.endsWith(":00")) { val told = "Guitar practice at $g, paint the shelf at $s, and the pecking at $p. Shall I set that?"; assertTrue(told, say("Yes", "set") { told(told) }.optBoolean("changed")) }
    }

    @Test fun `work until four today is about today`() = runBlocking<Unit> {
        val was = hours.state.value.hours
        for (words in listOf("I work until four today", "I usually finish at six but today at four")) {
            assertTrue(words, say(words, "hours") { put("work_end", "16:00") }.optBoolean("ok"))
            assertEquals(words, was, hours.state.value.hours); assertEquals(960, hours.state.value.on(date)!!.second)
        }
        assertTrue("one weekday isn't all of them", say("On Mondays I finish at four", "hours") { put("work_end", "16:00") }.has("error"))
        assertEquals(was, hours.state.value.hours)
        assertTrue(say("From tomorrow on I finish at four", "hours") { put("work_end", "16:00") }.optBoolean("ok"))
        assertEquals(960, hours.state.value.hours!!.end)
    }

    @Test fun `one lighter day leaves the others as they are`() = runBlocking<Unit> {
        guitar = habit("Guitar practice"); habit("Stretch well", 20.0)
        val r = say("Plan my week", "suggest")
        val friday = "2026-12-25"
        assertEquals(2, r.plan().getValue(friday).size)
        for ((words, args) in listOf<Pair<String, JSONObject.() -> Unit>>("Make Friday lighter" to { put("lighter", true); put("from", friday) }, "Only one thing on Friday" to { put("most", 1); put("from", friday) })) {
            val l = say(words, "suggest", args)
            assertEquals("$words: $l", 1, l.plan().getValue(friday).size)
            assertEquals(r.plan() - friday, l.plan() - friday)
        }
        assertEquals("and stays so", 1, say("Plan my week again", "suggest").plan().getValue(friday).size)
    }

    @Test fun `a wish and a change in one sentence both count`() = runBlocking<Unit> {
        three()
        say("Plan my evening", "suggest")
        val r = say("Only two things, and guitar at eight", "change") { put("most", 2); items(item("h$guitar") { put("time", "20:00") }) }
        assertTrue(r.toString(), r.all().size == 2 && r.time("Guitar") == "8:00")
        val v = say("Give me another version without guitar", "suggest") { put("other", true); items(item("h$guitar") { put("out", true) }) }
        assertTrue(v.toString(), v.all().none { it.contains("Guitar") })
        assertTrue(say("Plan my evening again", "suggest").all().none { it.contains("Guitar") })
        voice.call(VoiceContract.PLAN, JSONObject().put("do", "drop"), listOf("No")); heard.clear()
        val n = say("Plan my evening without guitar", "suggest") { items(item("h$guitar") { put("out", true) }) }
        assertTrue(n.toString(), n.all().size == 2 && n.all().none { it.contains("Guitar") })
        voice.call(VoiceContract.PLAN, JSONObject().put("do", "drop"), listOf("No")); heard.clear()
        assertTrue("not passed on", say("Plan my evening without guitar", "suggest").optString("error").contains("out"))
    }

    @Test fun `a length Meru knows needs no asking`() = runBlocking<Unit> {
        guitar = habit("Guitar practice")
        val r = say("Move guitar to tomorrow evening", "change") { items(item("h$guitar") { put("day", "2026-12-23"); put("after", "17:00"); put("minutes", 45) }) }
        assertFalse(r.toString(), r.has("error"))
        val bank = task("Call the bank", null)
        heard += "I want to call the bank for 25 minutes"
        val b = say("Tomorrow evening", "change") { items(item("t$bank") { put("day", "2026-12-23"); put("after", "17:00"); put("minutes", 25) }) }
        assertFalse(b.toString(), b.has("error"))
    }

    @Test fun `not before eleven holds for both days`() = runBlocking<Unit> {
        guitar = habit("Guitar practice")
        val r = say("Plan Thursday and Saturday, not before eleven", "suggest") { put("days", JSONArray(listOf("2026-12-24", "2026-12-26"))); put("from", "2026-12-24T11:00") }
        assertTrue(r.toString(), r.all().size == 2 && r.all().all { it >= "11:00" })
    }

    @Test fun `a day to keep free is no day to plan`() = runBlocking<Unit> {
        guitar = habit("Guitar practice")
        for (words in listOf("Plan my week but keep Friday free", "Plan my week, nothing on Friday", "Plan my week and leave Friday out")) for (send in listOf<JSONObject.() -> Unit>({}, { put("from", "2026-12-22"); put("to", "2026-12-27") })) {
            heard.clear()
            val r = say(words, "suggest", send)
            assertTrue("$words: $r", r.plan().size == 5 && "2026-12-25" !in r.plan())
        }
        voice.call(VoiceContract.PLAN, JSONObject().put("do", "drop"), listOf("No")); heard.clear()
        val r = say("I finish work at four today, plan my week", "suggest") { put("work_end", "16:00") }
        assertEquals(r.toString(), 6, r.plan().size)
        assertEquals(960, hours.state.value.on(date)!!.second)
        heard.clear()
        val e = say("Plan my week, and keep Friday evening free", "suggest")
        assertTrue(e.toString(), e.plan().size == 6 && e.plan().getValue("2026-12-25").all { it.substring(6, 11) <= "17:00" })
    }

    @Test fun `the whole evening is more than the one thing before`() = runBlocking<Unit> {
        three()
        say("Find a time for painting the shelf tonight", "suggest") { put("only", JSONArray(listOf("t$shelf"))) }
        assertEquals(3, say("Now plan my whole evening", "suggest").all().size)
    }

    @Test fun `too many and how many they want in one sentence`() = runBlocking<Unit> {
        three()
        say("Plan my evening", "suggest")
        assertEquals(2, say("Three things is too much, make it two", "suggest") { put("most", 2) }.all().size)
    }

    private suspend fun setThree() { three(); say("Plan my evening", "suggest"); assertTrue(say("Yes", "set").getBoolean("changed")) }

    @Test fun `not this one, just that one takes out this one`() = runBlocking<Unit> {
        for (send in listOf<JSONObject.() -> Unit>({}, { items(item("t$shelf") { put("out", true) }) })) {
            heard.clear(); setThree()
            val r = say("But not the shelf, just pack and guitar", "change", send)
            assertTrue(r.toString(), row(shelf).plannedDay == null && row(pack).plannedDay != null && guitarOn(0) != null)
            repeat(2) { voice.call(VoiceContract.UNDO, JSONObject()) }
            listOf(pack, shelf).forEach { repo.saveTask(row(it).copy(done = true)) }; repo.saveHabit(db.habitDao().getById(guitar)!!.copy(deleted = true))
        }
    }

    @Test fun `when it could be either of two, Meru asks`() = runBlocking<Unit> {
        val mum = task("Call mum", 15); val bank = task("Call the bank", 15)
        say("Plan my evening", "suggest"); say("Yes", "set")
        val r = say("But not the call", "change") { items(item("t$mum") { put("out", true) }) }
        assertTrue(r.toString(), r.optString("error").contains("which"))
        assertTrue(row(mum).plannedDay != null && row(bank).plannedDay != null)
    }

    @Test fun `not on Friday takes out Friday's`() = runBlocking<Unit> {
        guitar = habit("Guitar practice")
        say("Plan my week", "suggest"); say("Yes", "set")
        val r = say("But not guitar on Friday", "change") { items(item("h$guitar") { put("out", true); put("on", "2026-12-25") }) }
        assertTrue(r.toString(), r.optBoolean("changed"))
        assertNull(guitarOn(3)); assertNotNull(guitarOn(2)); assertNotNull(guitarOn(4))
        voice.call(VoiceContract.UNDO, JSONObject())
        assertNotNull(guitarOn(3))
    }

    @Test fun `a new plan without something leaves the saved one alone`() = runBlocking<Unit> {
        setThree()
        val r = say("Now plan tomorrow, but without guitar", "suggest") { put("from", "2026-12-23"); items(item("h$guitar") { put("out", true) }) }
        assertNotNull(r.toString(), guitarOn(0))
        assertTrue(r.toString(), r.has("days") && r.all().none { it.contains("Guitar") })
    }

    @Test fun `only one thing still asks how long it takes`() = runBlocking<Unit> {
        task("Call the bank", null)
        assertTrue(say("Plan just one thing tonight", "suggest") { put("most", 1) }.getString("say").contains("How long does Call the bank take?"))
        task("Pack")
        heard.clear()
        val say = say("Plan two things tonight", "suggest") { put("most", 2) }.getString("say")
        assertTrue(say, !say.contains("only one") && say.contains("how long Call the bank takes"))
    }

    @Test fun `what they moved since stays, and Meru says so`() = runBlocking<Unit> {
        setThree()
        repo.saveTask(row(pack).copy(plannedMinute = 1335))
        val r = say("But not guitar and pack", "change") { items(item("h$guitar") { put("out", true) }, item("t$pack") { put("out", true) }) }
        assertNull(guitarOn(0)); assertEquals(1335, row(pack).plannedMinute)
        val say = r.getString("say")
        assertTrue(say, say.contains("Guitar practice is out") && say.contains("Pack stays. You moved it yourself after."))
    }

    @Test fun `what they added gets a new time too when its time has passed`() = runBlocking<Unit> {
        pack = task("Pack"); val stretch = habit("Stretch", null)
        say("Plan my evening", "suggest")
        val added = say("Add stretch too", "change") { items(item("h$stretch") { put("time", "19:00") }) }
        assertTrue(added.toString(), added.optBoolean("needs_answer") && added.all().any { it.startsWith("19:00") && it.contains("Stretch") })
        now = date.atTime(19, 40)
        val r = say("Yes", "set")
        assertTrue(r.toString(), r.optBoolean("needs_answer") && r.all().size == 2 && r.all().all { it >= "19:40" })
    }

    @Test fun `on a night shift today's end is the shift they are in`() = runBlocking<Unit> {
        hours.save(Hours(DayOfWeek.entries.take(5).toSet(), start = 1320, end = 360, after = 0, until = 1320, before = 0))
        now = day(1).atTime(1, 0)
        assertTrue(say("I finish work at four today", "hours") { put("work_end", "04:00") }.toString(), hours.state.value.on(date) == 1320 to 240)
        assertEquals(1320 to 360, hours.state.value.on(day(1)))
    }

    // ── What a third look found ──────────────────────────────────────────

    private suspend fun no() { voice.call(VoiceContract.PLAN, JSONObject().put("do", "drop"), listOf("No")); heard.clear() }

    @Test fun `left out in any words is left out`() = runBlocking<Unit> {
        three()
        for (seen in listOf(true, false)) for (last in listOf<(String, String) -> String>(
            { _, _ -> "No problem, I'll skip the shelf today. Shall I set guitar practice and pack?" }, { g, p -> "Okay, no shelf then. Guitar practice at $g and pack at $p. Shall I set that?" },
            { g, p -> "Sure, just guitar practice at $g and pack at $p then. Shall I set that?" }, { g, p -> "Okay, paint the shelf is not in it. Guitar practice at $g and pack at $p. Shall I set that?" },
            { _, _ -> "Sure, we'll do the shelf another day. Shall I set the rest?" }, { _, _ -> "Okay, paint the shelf an hour later. Shall I set that?" },
            { g, p -> "Guitar practice at $g and pack at $p. Shall I set those two?" },
            { g, p -> "Guitar practice at $g and pack at $p. There's no room for paint the shelf. Shall I set that?" }, { g, p -> "Guitar practice at $g and pack at $p. I've moved paint the shelf to tomorrow. Okay?" })) {
            no(); val r = say("Plan my evening", "suggest") { told() }
            val (g, p, s) = listOf(r.time("Guitar"), r.time("Pack"), r.time("Paint"))
            heard += "Not the shelf"
            val told = last(g, p)
            assertFalse("$seen $told", say("Yes", "set") { told("Guitar practice at $g, pack at $p and paint the shelf at $s. Shall I set that?", told, seen = seen) }.optBoolean("changed"))
        }
        assertEquals(0, set())
    }

    @Test fun `little words are no names`() = runBlocking<Unit> {
        for (title in listOf("Water the plants", "Write thesis", "Fill forms", "YouTube video", "Settle bills")) {
            no(); val g = task("Guitar practice"); val t = task(title)
            val r = say("Plan my evening", "suggest") { told() }
            for (told in listOf("Guitar practice at ${r.time("Guitar")}. Shall I set the plan?", "Guitar practice at ${r.time("Guitar")}. Shall I set that for you?"))
                assertFalse("$title: $told", say("Yes", "set") { told(told) }.optBoolean("changed").also { no(); say("Plan my evening", "suggest") { told() } })
            listOf(g, t).forEach { repo.saveTask(row(it).copy(done = true)) }
        }
    }

    @Test fun `Meru's own words are always enough`() = runBlocking<Unit> {
        for (title in listOf("Mindfulness", "10 minute meditation", "Fill forms", "Forest walk", "Prepare for Monday", "Friday report", "Call Andrew", "Therapy", "Android course", "Out with the dog", "Two more pages", "Run", "Skip rope", "No spend day")) for (days in 1..2) {
            no(); val a = task("Pack"); val t = task(title); val b = task("Swim laps", 45, day(1))
            fun JSONObject.range() = if (days == 2) put("from", "2026-12-22").put("to", "2026-12-23") else this
            val words = if (days == 2) "Plan today and tomorrow" else "Plan my evening"
            for (seen in listOf(true, false)) for (key in listOf("say", "brief")) {
                val r = say(words, "suggest") { range(); told(seen = seen) }
                val text = r.optString(key)
                if (text.isEmpty() || key == "brief" && !seen) continue
                assertTrue("$title $seen: $text", say("Yes", "set") { told(text, seen = seen) }.optBoolean("changed"))
                voice.call(VoiceContract.UNDO, JSONObject()); no()
                // Said a second time, after a yes that came too early.
                say(words, "suggest") { range(); told(seen = seen) }
                val again = say("Yes", "set") { told("Shall I set the plan?", seen = seen) }
                assertFalse(again.optBoolean("changed"))
                assertTrue("$title $seen again: ${again.getString("say")}", say("Yes please", "set") { told("Shall I set the plan?", again.getString("say"), seen = seen) }.optBoolean("changed"))
                voice.call(VoiceContract.UNDO, JSONObject()); no()
            }
            // And in Gemini's words.
            if (days == 1) {
                val r = say(words, "suggest") { told() }
                val told = r.all().map { "${it.substringAfter(" ").substringBefore(" (")} at ${it.take(2).toInt() - 12}${it.substring(2, 5)}" }.let { it.dropLast(1).joinToString(", ") + " and " + it.last() } + ". Shall I set that?"
                assertTrue("$title: $told", say("Yes", "set") { told(told, seen = false) }.optBoolean("changed"))
                voice.call(VoiceContract.UNDO, JSONObject())
            }
            listOf(a, t, b).forEach { repo.saveTask(row(it).copy(done = true)) }
        }
    }

    @Test fun `a reason and a new time in one sentence`() = runBlocking<Unit> {
        shelf = task("Paint the shelf", 60); pack = task("Pack")
        repo.saveTask(row(shelf).copy(plannedDay = date.toEpochDay(), plannedMinute = 1200, plannedMinutes = 60))
        for (told in listOf<(String) -> String>({ "You're busy at 8, so how about $it instead?" }, { "8 is taken, so how about $it?" }, { "Pack can't go at 8, so how about $it?" })) {
            no(); repo.saveTask(row(pack).copy(plannedDay = null, plannedMinute = null, plannedMinutes = null))
            val r = say("Put pack at eight tonight", "change") { items(item("t$pack") { put("time", "20:00") }); told() }
            val time = Regex("""\d+(:\d+)? pm""").findAll(r.getJSONObject("card").toString()).map { it.value }.last { it != "8 pm" }
            assertTrue(told(time), say("Yes", "set") { told(told(time)) }.optBoolean("changed"))
        }
    }

    @Test fun `two tasks due tomorrow aren't the two that weren't named`() = runBlocking<Unit> {
        three()
        for (more in listOf("You have two tasks due tomorrow.", "There are two things without a length.", "Two other things have no date.")) {
            no(); val r = say("Plan my evening", "suggest") { told() }
            assertFalse(more, say("Yes", "set") { told("Guitar practice at ${r.time("Guitar")}. $more Shall I set that?") }.optBoolean("changed"))
        }
    }

    @Test fun `other hours count for the day they were said for`() = runBlocking<Unit> {
        guitar = habit("Guitar practice")
        say("I start work at seven tomorrow, plan my evening", "suggest") { put("from", "2026-12-22T17:00"); put("work_start", "07:00") }
        assertEquals(570 to 1110, hours.state.value.on(date)); assertEquals(420 to 1110, hours.state.value.on(day(1)))
        no(); say("I finish work at four today, plan Thursday", "suggest") { put("from", "2026-12-24"); put("work_end", "16:00") }
        assertEquals(570 to 960, hours.state.value.on(date)); assertEquals(570 to 1110, hours.state.value.on(day(2)))
        no(); assertEquals(6, say("I finish work at five, plan my week", "suggest").plan().size)
    }

    @Test fun `a free day is a day to plan`() = runBlocking<Unit> {
        guitar = habit("Guitar practice")
        for ((words, from) in listOf("I have nothing planned today, plan my day" to "2026-12-22", "I have tomorrow off, plan my day" to "2026-12-23", "Not today, tomorrow" to "2026-12-23", "Not Friday, Saturday" to "2026-12-26")) {
            no(); assertEquals(words, setOf(from), say(words, "suggest") { put("from", from) }.plan().keys)
        }
        no(); assertEquals(6, say("I have Friday off, plan my week", "suggest") { put("from", "2026-12-22"); put("to", "2026-12-27") }.plan().size)
    }

    @Test fun `a part of a day to leave out is only that part`() = runBlocking<Unit> {
        guitar = habit("Guitar practice")
        for (words in listOf("Plan my week except Friday evening", "Plan my week, nothing on Friday evening")) {
            no(); val r = say(words, "suggest") { put("from", "2026-12-22"); put("to", "2026-12-27") }
            assertTrue("$words $r", r.plan().size == 6 && r.plan().getValue("2026-12-25").none { it >= "17:00" })
        }
        no(); val r = say("Plan Saturday, but not Saturday morning", "suggest") { put("from", "2026-12-26") }
        assertTrue("$r", r.all().size == 1 && r.all()[0] >= "12:00")
    }

    @Test fun `another version of the week stays the week`() = runBlocking<Unit> {
        guitar = habit("Guitar practice"); habit("Stretch well", 20.0)
        for ((words, args) in listOf<Pair<String, JSONObject.() -> Unit>>("Plan it again without Friday" to {}, "Make it lighter and keep Friday free" to { put("lighter", true) }, "Give me another version without Friday" to { put("other", true) })) {
            no(); say("Plan my week", "suggest"); val r = say(words, "suggest", args)
            assertTrue("$words: $r", r.plan().size == 5 && "2026-12-25" !in r.plan())
        }
        no(); say("Plan my week", "suggest")
        assertEquals(6, say("Plan it again but keep Friday evening free", "suggest").plan().size)
        no(); val next = say("Plan next week", "suggest")
        assertEquals(next.plan().keys, say("Make the week lighter", "suggest") { put("lighter", true) }.plan().keys)
    }

    @Test fun `Friday of next week is next week's`() = runBlocking<Unit> {
        guitar = habit("Guitar practice")
        val r = say("Plan next week except Friday", "suggest") { put("from", "2026-12-28"); put("to", "2027-01-03") }
        assertTrue("$r", r.plan().size == 6 && "2027-01-01" !in r.plan())
        no(); val k = say("Plan next week and keep Friday evening free", "suggest") { put("from", "2026-12-28"); put("to", "2027-01-03") }
        assertTrue("$k", k.plan().size == 7 && k.plan().getValue("2027-01-01").none { it >= "17:00" })
    }

    @Test fun `so many a day is for each day`() = runBlocking<Unit> {
        habit("Guitar practice"); habit("Stretch well", 20.0); habit("Read a book", 20.0)
        val r = say("Plan my week, at most two things a day", "suggest") { put("from", "2026-12-22"); put("to", "2026-12-27"); put("most", 2) }
        assertEquals(listOf(2, 2, 2, 2, 2, 2), r.plan().values.map { it.size })
        assertEquals(6, say("Only one thing a day", "suggest") { put("most", 1) }.all().size)
    }

    @Test fun `left out on one day of a new plan, and at most two with one of their own`() = runBlocking<Unit> {
        three()
        val r = say("Plan my week, but no guitar on Friday", "suggest") { put("from", "2026-12-22"); put("to", "2026-12-27"); items(item("h$guitar") { put("out", true); put("on", "2026-12-25") }) }
        assertEquals("$r", 5, r.all().count { it.contains("Guitar") }); assertTrue(r.plan().getValue("2026-12-25").none { it.contains("Guitar") })
        no(); val two = say("Plan my evening, only two things, and guitar at eight", "suggest") { put("most", 2); items(item("h$guitar") { put("time", "20:00") }) }
        assertTrue("$two", two.all().size == 2 && two.time("Guitar") == "8:00")
    }

    @Test fun `not all of it is no new start`() = runBlocking<Unit> {
        three(); now = day(4).atTime(13, 0)
        say("Plan my evening", "suggest") { put("from", "2026-12-26T17:00") }
        say("Pack at ten", "change") { items(item("t$pack") { put("time", "22:00") }) }
        val r = say("I can't do all of it, make it lighter", "suggest") { put("lighter", true) }
        assertTrue("$r", r.all().all { it >= "17:00" } && r.time("Pack") == "10:00")
    }

    // ── The newest reply decides ─────────────────────────────────────────

    @Test fun `what was offered last is what a yes is for`() = runBlocking<Unit> {
        three()
        for (seen in listOf(true, false)) for (last in listOf("Sure, 8 o'clock instead. Shall I set that?", "How about 8 instead?", "Okay, tomorrow at 7 then?", "Okay, everything an hour later. Shall I set that?", "I'll swap them. Okay?", "Let's do that tomorrow instead. Okay?",
            "Okay, just the pack then. Shall I set that?", "Sure, let's keep it to just the pack.", "Okay, pack and guitar only. Shall I set that?", "Okay, just those two. Shall I set them?", "Sure, I'll put the shelf tomorrow. Shall I set that?", "Sure, shelf tomorrow. Okay?",
            "Sure, the shelf in the morning. Okay?", "Okay, I'll leave that one out. Shall I set the rest?", "Okay, I'll take it out. Shall I set the plan?", "Alright, the big one goes. Shall I set the plan?")) {
            no(); val r = say("Plan my evening", "suggest") { told() }
            val all = "Guitar practice at ${r.time("Guitar")}, pack at ${r.time("Pack")} and paint the shelf at ${r.time("Paint")}. Shall I set that?"
            heard += "Hmm, I'd like it another way"
            assertFalse("$seen $last", say("Yes", "set") { told(all, last, seen = seen) }.optBoolean("changed"))
        }
        assertEquals(0, set())
        for (last in listOf("Shall I set the plan?", "Okay. Shall I still set all three for you?", "Sure, shall I go ahead and set it now?")) {
            no(); val r = say("Plan my evening", "suggest") { told() }
            assertTrue(last, say("Yes", "set") { told("Guitar practice at ${r.time("Guitar")}, pack at ${r.time("Pack")} and paint the shelf at ${r.time("Paint")}. Shall I set that?", last, seen = false) }.optBoolean("changed"))
            voice.call(VoiceContract.UNDO, JSONObject())
        }
    }

    @Test fun `five things, and how many are on the screen`() = runBlocking<Unit> {
        listOf("Swim", "Iron", "Bake", "Sweep", "Draw").forEach { task(it, 20) }
        val r = say("Plan my evening", "suggest") { told() }
        assertTrue(r.getString("brief"), r.getString("brief").contains("2 more on your screen"))
        val first = r.all().take(3).joinToString(", ") { "${it.substringAfter(" ").substringBefore(" (")} at ${it.take(2).toInt() - 12}${it.substring(2, 5)}" }
        assertFalse(say("Yes", "set") { told("Today $first. 3 more on your screen. Shall I set all 5?") }.optBoolean("changed"))
        assertTrue(first, say("Yes please", "set") { told("Today $first. 2 more are on your screen. Shall I set all 5?") }.optBoolean("changed"))
    }

    @Test fun `everything except one keeps that one`() = runBlocking<Unit> {
        setThree()
        for (words in listOf("Take everything out except guitar", "Remove everything except guitar", "Cancel all of it but guitar", "Leave guitar in, take the rest out")) for (send in listOf<JSONObject.() -> Unit>({}, { items(item("t$shelf") { put("out", true) }, item("t$pack") { put("out", true) }) })) {
            val r = say(words, "change", send)
            assertTrue("$words $r", guitarOn(0) != null && row(shelf).plannedDay == null && row(pack).plannedDay == null)
            voice.call(VoiceContract.UNDO, JSONObject()); assertEquals("undone", 3, set())
        }
        val r = say("Take guitar out", "change") { items(item("t$pack") { put("out", true) }) }
        assertTrue("two readings: ask $r", r.has("error")); assertEquals(3, set())
    }

    @Test fun `nothing on an evening is room, and tonight can be kept free`() = runBlocking<Unit> {
        guitar = habit("Guitar practice")
        for (words in listOf("I have nothing on tomorrow evening, plan it", "I've got nothing tomorrow evening, plan something", "There's nothing on tomorrow evening, so plan it", "I've nothing on tomorrow, plan my day")) {
            no(); assertEquals(words, 1, say(words, "suggest") { put("from", "2026-12-23") }.all().size)
        }
        for (words in listOf("Plan my week but keep tonight free", "Plan my week, nothing tonight", "Plan my week except this evening")) for (send in listOf<JSONObject.() -> Unit>({}, { put("from", "2026-12-22"); put("to", "2026-12-27") })) {
            no(); val r = say(words, "suggest", send)
            assertTrue("$words $r", r.plan().size == 6 && r.plan().getValue("2026-12-22").isEmpty())
        }
        no(); assertEquals("asked for after all", 1, say("Plan this evening", "suggest") { put("from", "2026-12-22T17:00") }.all().size)
    }

    @Test fun `keep Friday free is about the week that is open`() = runBlocking<Unit> {
        guitar = habit("Guitar practice")
        for (words in listOf("Keep Friday free", "Not on Friday", "Skip Friday", "Leave Friday out", "Don't plan anything on Friday")) for (what in listOf("suggest", "change", "drop")) for (from in listOf(null, "2026-12-25")) {
            no(); say("Plan my week", "suggest")
            val r = say(words, what) { from?.let { put("from", it) } }
            assertTrue("$words $what $from: $r", r.has("days") && r.plan().size == 5 && "2026-12-25" !in r.plan())
        }
        no(); say("Plan my week", "suggest")
        val r = say("No, keep tonight free", "suggest")
        assertTrue("$r", r.plan().size == 6 && r.plan().getValue("2026-12-22").isEmpty())
    }

    @Test fun `all good but take that one out takes out that one`() = runBlocking<Unit> {
        setThree()
        for (words in listOf("All good, but take out guitar", "That's all fine but skip the guitar", "Both are fine but drop guitar", "Keep the others but take guitar out", "Leave the rest, just take guitar out", "Keep everything else, take out guitar", "Everything's fine except guitar, take that out", "Keep everything except guitar"))
            for (send in listOf<JSONObject.() -> Unit>({}, { items(item("h$guitar") { put("out", true) }) })) {
                val r = say(words, "change", send)
                assertTrue("$words $r", guitarOn(0) == null && row(shelf).plannedDay != null && row(pack).plannedDay != null)
                voice.call(VoiceContract.UNDO, JSONObject()); assertEquals("undone", 3, set())
            }
    }

    @Test fun `a number, a length or other days in the last reply are a new offer`() = runBlocking<Unit> {
        three()
        for (seen in listOf(true, false)) for (last in listOf<(String, String, String) -> String>({ _, _, _ -> "Okay, 8 then?" }, { _, _, _ -> "8:30 then. Shall I set that?" }, { _, _, _ -> "Okay, just two then. Shall I set that?" },
            { _, _, _ -> "Okay, guitar practice tomorrow, and the rest stays as it is. Shall I set it?" }, { _, _, _ -> "Sure, I'll put guitar practice on Thursday. The rest stays the same. Okay?" },
            { g, p, s -> "Sure, guitar practice at $g for 20 minutes, pack at $p and paint the shelf at $s. Shall I set that?" }, { g, p, s -> "Guitar practice at $g for half an hour, pack at $p, paint the shelf at $s." })) {
            no(); val r = say("Plan my evening", "suggest") { told() }
            val (g, p, s) = listOf(r.time("Guitar"), r.time("Pack"), r.time("Paint"))
            heard += "Hmm, another way"
            assertFalse("$seen ${last(g, p, s)}", say("Yes", "set") { told("Guitar practice at $g, pack at $p and paint the shelf at $s. Shall I set that?", last(g, p, s), seen = seen) }.optBoolean("changed"))
        }
        no(); val r = say("Plan my evening", "suggest") { told() }
        assertTrue("the right lengths", say("Yes", "set") { told("Guitar practice at ${r.time("Guitar")} for 45 minutes, pack at ${r.time("Pack")} for half an hour, and paint the shelf at ${r.time("Paint")} for an hour.", seen = false) }.optBoolean("changed"))
    }

    @Test fun `weekdays aren't the weekend`() = runBlocking<Unit> {
        guitar = habit("Guitar practice")
        val r = say("Plan my week", "suggest") { told() }
        heard += "Not at the weekend"
        for (last in listOf("Sure, no guitar at the weekend, just guitar practice at 7 on weekdays. Shall I set that?", "Okay, guitar practice at 7 pm on weekdays then."))
            assertFalse(last, say("Yes", "set") { told(r.getString("say"), last) }.optBoolean("changed").also { no(); say("Plan my week", "suggest") { told() } })
        assertTrue(say("Yes", "set") { told("Guitar practice at 7 pm on weekdays and guitar practice at 6:15 am at the weekend. Shall I set that?", seen = false) }.optBoolean("changed"))
    }

    @Test fun `not tonight is a no, and tonight can still be used later`() = runBlocking<Unit> {
        pack = task("Pack")
        for (words in listOf("Not tonight", "No, not tonight", "Not this evening, thanks")) for (what in listOf("drop", "suggest", "change")) {
            no(); say("Plan my evening", "suggest")
            val r = say(words, what)
            assertTrue("$words $what: $r", r.optBoolean("ok") && !r.optBoolean("needs_answer"))
            assertEquals(1, say("Okay, plan my day after all", "suggest").all().size)
        }
        no(); say("Plan my week but keep tonight free", "suggest")
        val r = say("Actually, put pack at eight tonight", "change") { items(item("t$pack") { put("time", "20:00"); put("day", "2026-12-22") }) }
        assertFalse(r.toString(), r.optString("say").contains("busy"))
    }

    // ── What the real Gemini did (24 Dec) ────────────────────────────────

    @Test fun `yes but not what isn't in it is a yes`() = runBlocking<Unit> {
        three(); val big = task("Sort the attic", 600)
        for (words in listOf("Yes, but not the attic.", "Yeah, without the attic", "Okay, just leave out the attic")) for (what in listOf("set", "change", "suggest")) {
            no(); val r = say("Plan my evening", "suggest") { told() }
            assertTrue("$words $what", say(words, what) { told(r.getString("say")) }.optBoolean("changed"))
            assertTrue(row(big).plannedDay == null && set() == 3)
            voice.call(VoiceContract.UNDO, JSONObject())
        }
    }

    @Test fun `yes but not one of them suggests the rest`() = runBlocking<Unit> {
        three()
        for (words in listOf("Yes, but not the shelf.", "Yes, without the shelf", "Not the shelf", "Leave out the shelf")) for (what in listOf("set", "change")) {
            no(); val r = say("Plan my evening", "suggest") { told() }
            val next = say(words, what) { told(r.getString("say")) }
            assertTrue("$words $what $next", next.optBoolean("needs_answer") && next.all().size == 2 && next.all().none { it.contains("shelf") })
            assertEquals(0, set())
            assertTrue(say("Yes", "set") { told(r.getString("say"), next.getString("say")) }.optBoolean("changed"))
            assertEquals(2, set()); voice.call(VoiceContract.UNDO, JSONObject())
        }
    }

    @Test fun `just the guitar is a plan with the guitar`() = runBlocking<Unit> {
        three()
        for (words in listOf("Just the guitar then.", "Only guitar practice, please", "Okay, just guitar", "Yes, just the guitar")) for (what in listOf("set", "change", "drop", "suggest")) {
            no(); say("Plan my evening", "suggest"); say("Make it lighter", "suggest") { put("lighter", true) }
            val r = say(words, what)
            assertTrue("$words $what $r", r.optBoolean("needs_answer") && r.all().size == 1 && r.all()[0].contains("Guitar"))
            assertEquals(0, set())
        }
        no(); say("Plan my evening", "suggest")
        val r = say("Just the guitar and the pack", "set")
        assertEquals("$r", 2, r.all().size)
    }

    @Test fun `what isn't only about one of them stays with Live`() = runBlocking<Unit> {
        three(); no(); say("Plan my evening", "suggest")
        for (words in listOf("Just the guitar at nine", "Just do it later", "Yes, but call Sam first", "Yes, but not so late")) assertTrue(words, say(words, "set").has("error"))
        assertEquals(0, set())
    }

    @Test fun `nothing after nine`() = runBlocking<Unit> {
        three()
        fun ends(r: JSONObject) = r.all().all { l -> l.take(5).let { val (h, m) = it.split(":").map(String::toInt); h * 60 + m } < 21 * 60 }
        for (words in listOf("Plan my evening, but nothing after nine", "Plan my evening. But nothing after 9:00.", "Plan my evening, nothing later than 9 pm", "Plan my evening, not after 21:00")) {
            no(); val r = say(words, "suggest")
            assertTrue("$words $r", r.all().isNotEmpty() && ends(r) && r.all().size < 3)
        }
        for (what in listOf("suggest", "change", "set")) {
            no(); say("Plan my evening", "suggest")
            val r = say("Nothing after nine, please", what)
            assertTrue("$what $r", r.optBoolean("needs_answer") && r.all().isNotEmpty() && ends(r) && r.all().size < 3)
            assertTrue("it stays so", ends(say("Another version", "suggest") { put("other", true) }))
        }
        no(); assertEquals("all of the evening again", 3, say("Plan my evening again", "suggest").all().size)
    }

    @Test fun `two a day stays two a day`() = runBlocking<Unit> {
        guitar = habit("Guitar practice"); habit("Yoga"); habit("Reading")
        no(); val r = say("Plan my week, two things a day", "suggest") { put("most", 2) }
        assertTrue("$r", r.plan().values.all { it.size == 2 })
        val next = say("Keep Friday free", "suggest") { put("most", 2) }
        assertTrue("$next", next.plan().size == 5 && next.plan().values.all { it.size == 2 })
        assertEquals("said now", 2, say("Only two things in all", "suggest") { put("most", 2) }.all().size)
    }

    @Test fun `what Live adds to plan my evening saves nothing`() = runBlocking<Unit> {
        three(); val cook = repo.saveTask(TaskEntity(title = "Cook dinner", dueAt = at() + 19 * 3_600_000L, allDay = false, durationMinutes = 45)); val before = row(cook)
        for (words in listOf("Plan my evening", "Can you plan my evening please?")) for (more in listOf<JSONObject.() -> Unit>({ put("after", "18:00") }, { put("time", "20:00") }, { put("after", "18:00"); put("minutes", 45) })) {
            no(); val r = say(words, "suggest") { items(item("t$cook", more), item("h$guitar") { put("after", "19:00") }) }
            assertTrue("$words $r", r.optBoolean("needs_answer") && !r.optBoolean("changed"))
            assertEquals(before.copy(updatedAt = 0), row(cook).copy(updatedAt = 0)); assertEquals(0, set())
        }
        no(); val r = say("Plan my evening, with pack at nine", "suggest") { items(item("t$pack") { put("time", "21:00") }, item("h$guitar") { put("after", "19:00") }) }
        assertTrue("$r", r.all().any { it.startsWith("21:00") && it.contains("Pack") })
    }

    @Test fun `take the guitar out is about the guitar, whatever is sent`() = runBlocking<Unit> {
        three()
        for (words in listOf("Actually, take the guitar out.", "Take the guitar out", "Not the guitar", "Leave out the guitar")) for (what in listOf("change", "suggest", "set", "drop")) {
            no(); say("Plan my evening", "suggest")
            val r = say(words, what) { items(item("t$pack") { put("after", "20:00") }, item("t$shelf") { put("after", "18:00") }) }
            assertTrue("$words $what $r", r.optBoolean("needs_answer") && r.all().size == 2 && r.all().none { it.contains("Guitar") })
            assertEquals(0, set())
        }
    }

    @Test fun `my week is up to Sunday, whatever days are sent`() = runBlocking<Unit> {
        guitar = habit("Guitar practice"); habit("Yoga"); habit("Reading")
        val sent = JSONArray((23..29).map { "2026-12-$it" })
        for (words in listOf("Plan my week, two things a day", "Plan the rest of my week")) {
            no(); assertEquals(words, (22..27).map { "2026-12-$it" }.toSet(), say(words, "suggest") { put("days", sent) }.plan().keys)
        }
        no(); say("Plan my week, two things a day", "suggest") { put("most", 2) }
        val r = say("Keep Friday free", "suggest") { put("most", 2); put("lighter", true); put("days", sent) }
        assertTrue("$r", r.plan().size == 5 && r.plan().values.all { it.size == 2 })
        // Said as well, it counts.
        assertTrue(say("Keep Saturday free too, and make it lighter", "suggest") { put("lighter", true) }.all().size < 8)
        no(); assertEquals(setOf("2026-12-24", "2026-12-26"), say("Plan Thursday and Saturday this week", "suggest") { put("days", JSONArray(listOf("2026-12-24", "2026-12-26"))) }.plan().keys)
    }

    @Test fun `made up work hours and actions don't stop a plan`() = runBlocking<Unit> {
        three(); val hours = Regex("work_end|work_start")
        no(); assertEquals(3, say("Plan my evening", "suggest") { put("work_end", "19:18") }.all().size)
        assertTrue("said, so it is checked", hours.containsMatchIn(say("I finish work at eight today, plan my evening", "suggest") { put("work_end", "21:30") }.optString("error")))
        no(); say("Plan my week", "suggest")
        val r = say("Keep Friday free", "other") { put("lighter", true) }
        assertTrue("$r", r.optBoolean("needs_answer") && r.plan().size == 5)
        no(); say("Plan my evening", "suggest")
        assertTrue(say("Another version please", "other").optBoolean("needs_answer"))
        no(); assertTrue("nothing to go by", say("Hello there", "other").has("error"))
    }

    @Test fun `only two things is two things, also when Live leaves it out`() = runBlocking<Unit> {
        three()
        for (words in listOf("Plan my evening. Only two things.", "Plan my evening, just two things", "Plan my evening, at most 2 things", "Plan my evening with no more than two tasks")) {
            no(); assertEquals(words, 2, say(words, "suggest").all().size)
        }
        no(); say("Plan my evening", "suggest"); assertEquals(2, say("Only two things please", "suggest").all().size)
        no(); say("Plan my evening", "suggest"); assertEquals(2, say("Only two things please", "set").all().size)
        no(); assertEquals("no limit was said", 3, say("I have two things due, plan my evening", "suggest").all().size)
        no(); assertTrue("two a day", say("Plan my week, only two things a day", "suggest").all().size > 2)
    }

    @Test fun `everything out except one, before it is set`() = runBlocking<Unit> {
        three()
        for (words in listOf("Take everything out except the guitar.", "Remove everything but guitar", "Drop all of it except guitar practice", "Skip everything except guitar")) for (what in listOf("change", "set", "drop", "suggest")) {
            no(); say("Plan my evening", "suggest")
            val r = say(words, what) { if (what == "change") items(item("h$guitar") { put("time", "19:45"); put("minutes", 45) }) }
            assertTrue("$words $what $r", r.optBoolean("needs_answer") && r.all().single().contains("Guitar"))
            assertEquals(0, set())
        }
    }

    @Test fun `having nothing after seven is room`() = runBlocking<Unit> {
        three()
        for (words in listOf("I've got nothing after seven tonight, plan my evening", "I have nothing after seven, plan my evening", "I don't have anything after seven, plan my evening")) {
            no(); assertEquals(words, 3, say(words, "suggest").all().size)
        }
        no(); assertTrue(say("Plan my evening, don't put anything after nine", "suggest").all().size < 3)
    }

    @Test fun `nothing after eight on Friday is about Friday`() = runBlocking<Unit> {
        guitar = habit("Guitar practice"); habit("Yoga"); habit("Reading")
        fun late(r: JSONObject) = r.plan().filterValues { l -> l.any { it.take(2).toInt() >= 20 } }.keys
        no(); val all = say("Plan my week", "suggest"); assertTrue("$all", "2026-12-25" in late(all) && late(all).size > 2)
        for (words in listOf("Nothing after eight on Friday, please", "On Friday, nothing after eight", "Nothing on Friday after eight")) for (send in listOf<JSONObject.() -> Unit>({}, { put("from", "2026-12-25"); put("to", "2026-12-25T20:00") })) {
            no(); say("Plan my week", "suggest"); val r = say(words, "suggest", send)
            assertTrue("$words $r", r.plan().size == 6 && late(r) == late(all) - "2026-12-25")
        }
        no(); val r = say("Plan my week, but nothing after eight on Friday", "suggest")
        assertTrue("$r", r.plan().size == 6 && late(r) == late(all) - "2026-12-25")
    }

    @Test fun `a thing meant in other words keeps the time that was said`() = runBlocking<Unit> {
        three(); val gym = habit("Gym")
        no(); val r = say("Plan my evening, workout at eight", "suggest") { items(item("h$gym") { put("time", "20:00") }) }
        assertTrue("$r", r.all().any { it.startsWith("20:00") && it.contains("Gym") } || r.optString("say").contains("Gym is at 8"))
    }

    @Test fun `weekdays are not all of the week`() = runBlocking<Unit> {
        guitar = habit("Guitar practice")
        no(); assertEquals((22..25).map { "2026-12-$it" }.toSet(), say("Plan my weekdays this week", "suggest") { put("days", JSONArray((22..25).map { "2026-12-$it" })) }.plan().keys)
        no(); assertEquals(setOf("2026-12-26", "2026-12-27"), say("Plan the weekend of this week", "suggest") { put("days", JSONArray(listOf("2026-12-26", "2026-12-27"))) }.plan().keys)
    }

    @Test fun `a yes after leaving one day out is a yes`() = runBlocking<Unit> {
        guitar = habit("Guitar practice"); habit("Yoga"); habit("Reading")
        suspend fun week(seen: Boolean, out: Boolean, last: (String) -> String): Boolean {
            no(); val r = say("Plan my week", "suggest") { told() }
            val first = if (seen) r.optString("brief").ifEmpty { r.getString("say") } else r.getString("say")
            val next = if (!out) r else say("Skip the guitar on Sunday", "change") { items(item("h$guitar") { put("out", true); put("on", "2026-12-27") }); told(first, seen = seen) }
            val given = if (seen) next.getString("brief") else next.getString("say")
            if (out && seen) assertTrue(given, given.contains("The rest is as before"))
            return say("Yes, set it", "set") { told(first, "Got it. I will leave Guitar practice off your schedule for Sunday.", last(given), seen = seen) }.optBoolean("changed").also { if (it) voice.call(VoiceContract.UNDO, JSONObject()) }
        }
        for (seen in listOf(true, false)) assertTrue("read out as given, $seen", week(seen, true) { it })
        // Live says it is out, and it never was.
        for (seen in listOf(true, false)) assertFalse("not really out, $seen", week(seen, false) { "Guitar practice is out on Sunday. The rest is as before. Shall I set that?" })
        for (seen in listOf(true, false)) assertFalse("another day, $seen", week(seen, true) { "Guitar practice is out on Saturday. The rest is as before. Shall I set that?" })
    }

    @Test fun `a date with its weekday, and another version nobody asked for`() = runBlocking<Unit> {
        guitar = habit("Guitar practice"); habit("Yoga"); habit("Reading")
        for (day in listOf("Sun 2026-12-27", "2026-12-27")) for (key in listOf("day", "on")) for (other in listOf(true, false)) {
            no(); say("Plan my week", "suggest")
            val r = say("Skip the guitar on Sunday", "change") { if (other) put("other", true); items(item("h$guitar") { put("out", true); put(key, day) }) }
            assertTrue("$day $key $other $r", r.optBoolean("needs_answer") && r.all().size == 17 && r.plan().getValue("2026-12-27").none { it.contains("Guitar") })
        }
    }

    // ── What a lookup gave ───────────────────────────────────────────────

    private fun JSONObject.web(lengths: List<Int> = emptyList(), vararg times: JSONObject) = put("from_web", JSONObject().put("same", true).put("lengths", JSONArray(lengths)).put("times", JSONArray(times.toList())))
    private fun busy(from: String? = null, to: String? = null, day: LocalDate = date) = JSONObject().put("day", day.toString()).apply { from?.let { put("from", it) }; to?.let { put("to", it) } }

    @Test fun `a length from the web is used when it was found, and Meru says so`() = runBlocking<Unit> {
        val id = task("Paint the shelf", null)
        val words = "Find out how long it takes to paint the shelf, and plan it for this evening"
        val no = say(words, "suggest") { items(item("t$id") { put("minutes", 60) }).web(listOf(90)) }
        assertFalse("not what was found: $no", no.toString().contains("60 min"))
        val r = say(words, "suggest") { items(item("t$id") { put("minutes", 90) }).web(listOf(90)) }
        assertTrue(r.toString(), r.getString("say").contains("from the web") && r.getBoolean("needs_answer"))
        assertTrue(r.toString(), r.getString("say").trim().endsWith("?"))
        assertTrue(say("Yes", "set") { told(r.getString("say")) }.optBoolean("changed"))
        assertEquals(90, row(id).plannedMinutes)
    }

    @Test fun `a found date without a time keeps the day free`() = runBlocking<Unit> {
        three()
        val r = say("Look up when the parade is, and plan my evening around it", "suggest") { put("busy", JSONArray(listOf(busy()))).web() }
        assertEquals(r.toString(), 3, r.all().size)
    }

    @Test fun `a found time is kept free, and one nobody gave is not`() = runBlocking<Unit> {
        three()
        val words = "Look up when the parade is, and plan my evening around it"
        val found = JSONObject().put("day", date.toString()).put("from", "20:00").put("to", "21:30")
        assertTrue(say(words, "suggest") { put("busy", JSONArray(listOf(busy("19:00", "23:00")))).web(emptyList(), found) }.has("error"))
        val r = say(words, "suggest") { put("busy", JSONArray(listOf(busy("20:00", "21:30")))).web(emptyList(), found) }
        assertTrue(r.toString(), r.all().isNotEmpty() && r.all().none { it.take(5) in "20:00".."21:29" })
    }

    @Test fun `their own busy time still counts beside a lookup`() = runBlocking<Unit> {
        three()
        val r = say("Look up the weather and plan my evening, I'm out from eight to nine", "suggest") { put("busy", JSONArray(listOf(busy("20:00", "21:00")))).web() }
        assertTrue(r.toString(), !r.has("error") && r.all().none { it.take(5) in "20:00".."20:59" })
    }

    @Test fun `a task keeps a length that was found`() = runBlocking<Unit> {
        heard += "Find out how long it takes to paint the shelf and add a task for it"
        suspend fun add(name: String, minutes: Int) = voice.call(VoiceContract.ADD_TASK, JSONObject().put("title", name).put("minutes", minutes).web(listOf(90)), heard).let { db.taskDao().getById(it.getString("id").drop(1).toLong())!!.durationMinutes }
        assertEquals(90, add("Paint the shelf", 90)); assertNull(add("Paint the door", 60))
    }

    @Test fun `their own day is taken, also right after a lookup`() = runBlocking<Unit> {
        three()
        val r = say("Plan today, I have a wedding", "suggest") { put("busy", JSONArray(listOf(busy()))).web() }
        assertTrue(r.toString(), r.all().isEmpty())
    }

    @Test fun `something found that ends at midnight or later is kept free`() = runBlocking<Unit> {
        three()
        for ((end, sent) in listOf("00:00" to "00:00", "01:00" to "01:00", "00:00" to null)) {
            val found = JSONObject().put("day", date.toString()).put("from", "21:00").put("to", end)
            val r = say("Look up when the concert is tonight and plan my evening around it", "suggest") { put("busy", JSONArray(listOf(busy("21:00", sent)))).web(emptyList(), found) }
            assertTrue("$end $sent $r", !r.has("error") && r.all().isNotEmpty() && r.all().none { it.take(5) >= "21:00" })
        }
    }

    @Test fun `work days are gone only when they say so`() = runBlocking<Unit> {
        val was = hours.state.value
        say("My work days are long", "hours") { put("work_days", JSONArray()) ; put("work_days", "none") }
        assertEquals(was, hours.state.value)
    }

    @Test fun `something new is added before it is planned`() = runBlocking<Unit> {
        three()
        val r = say("Plan cleaning a chain for this evening", "suggest") { put("items", JSONArray().put(JSONObject().put("time", "20:00").put("minutes", 30))) }
        assertTrue(r.toString(), r.optString("error").contains("add_task first"))
    }

    /** From the phone: Gemini sent "at most two", which nobody said, and the one task became a plan for the whole day. */
    @Test fun `one named thing is planned alone when nobody said how many`() = runBlocking<Unit> {
        three(); val tomorrow = date.plusDays(1).toString()
        val r = say("Find out how long it takes to paint a shelf. And plan it for tomorrow evening.", "suggest") {
            put("days", JSONArray(listOf(tomorrow))); put("most", 2); items(item("t$shelf") { put("minutes", 90); put("after", "17:00") }).web(listOf(90))
        }
        assertFalse(r.toString(), r.has("error") || r.optString("say").contains("Pack"))
        if (row(shelf).plannedDay == null) assertTrue("$r", say("Yes, set it.", "set") { told(r.getString("say")) }.optBoolean("changed"))
        assertEquals("${date.plusDays(1).toEpochDay()} 90 null", "${row(shelf).plannedDay} ${row(shelf).plannedMinutes} ${row(pack).plannedDay}")
        say("Yes, set it.", "set").let { assertFalse("nothing else is waiting: $it", it.optBoolean("needs_answer") || it.optBoolean("changed")) }
    }
}
