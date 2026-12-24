package com.chiraglabs.meru.voice

import android.Manifest
import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.calendar.CalendarChoices
import com.chiraglabs.meru.calendar.Choice
import com.chiraglabs.meru.calendar.FakeCalendarProvider
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.live.EventCard
import com.chiraglabs.meru.live.MeruPort
import com.chiraglabs.meru.live.Tools
import com.chiraglabs.meru.plan.Hours
import com.chiraglabs.meru.plan.PlanDesk
import com.chiraglabs.meru.plan.PlanHours
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** Planning by voice, from the words to the database. Tuesday 22 December, 6:30 pm: free from 7 to 11, dinner and a busy hour taken out. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class VoicePlanTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.systemDefault()
    private val date = LocalDate.of(2026, 12, 22)
    private val phone = FakeCalendarProvider()
    private val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
    private val repo = Repository(db)
    private var now: LocalDateTime = date.atTime(18, 30)
    private var calendar = PlanCalendar.READY
    private lateinit var google: GoogleCalendar
    private lateinit var hours: PlanHours
    private lateinit var voice: VoiceActions

    private fun at(time: Int, day: LocalDate = date) = day.atStartOfDay(zone).toInstant().toEpochMilli() + time * 60_000L
    private val work = Hours(DayOfWeek.entries.take(5).toSet(), start = 570, end = 1110, after = 30, until = 1410, before = 30)

    @Before fun setUp() {
        phone.install()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        google = GoogleCalendar(app, CalendarChoices(folder.root.resolve("calendars.json")), zone)
        phone.calendar(1, "Personal")
        google.choices.save(google.sources().map { Choice(it.key, it.name, true) })
        hours = PlanHours(folder.root.resolve("plan.json")) { date }.apply { save(work) }
        val desk = PlanDesk(repo, google, hours, zone, { null }) { now }
        voice = VoiceActions(repo, db, now = { now.atZone(zone).toInstant().toEpochMilli() }, zone = zone, plan = VoicePlan(desk, { calendar }, { false }))
    }

    @After fun tearDown() = db.close()

    private suspend fun task(title: String, minutes: Int?, due: LocalDate? = date) =
        repo.saveTask(TaskEntity(title = title, dueAt = due?.let { at(0, it) }, allDay = due != null, durationMinutes = minutes))
    private suspend fun habit(title: String, minutes: Double = 45.0, weekly: Int? = null) = repo.saveHabit(
        HabitEntity(title = title, trackingMode = TrackingMode.MINUTES.ordinal, target = minutes, planKind = PlanKind.ANYTIME.ordinal, createdAt = at(0, date.minusDays(1)),
            frequencyMode = (if (weekly == null) FrequencyMode.DAILY else FrequencyMode.WEEKLY).ordinal, timesPerWeek = weekly ?: 3),
    )
    private suspend fun row(id: Long) = db.taskDao().getById(id)!!
    private suspend fun put(id: Long, day: LocalDate = date) = db.planDao().getPlanOverride(id, at(0, day), extra = false)

    private fun args(what: String, build: JSONObject.() -> Unit = {}) = JSONObject().put("do", what).apply(build)
    private fun JSONObject.items(vararg items: JSONObject) = put("items", JSONArray(items.toList()))
    private fun item(id: String, build: JSONObject.() -> Unit = {}) = JSONObject().put("item", id).apply(build)
    private suspend fun plan(a: JSONObject, vararg heard: String) = voice.call(VoiceContract.PLAN, a, heard.toList())

    private var evening = longArrayOf()
    /** Dinner 7 to 7:45, busy 8:45 to 9:30, guitar and packing waiting. */
    private suspend fun evening() {
        val dinner = task("Cook dinner", 45)
        repo.saveTask(row(dinner).copy(plannedDay = date.toEpochDay(), plannedMinute = 1140, plannedMinutes = 45))
        phone.event(7, 1, "Dentist with Priya", at(1245), at(1290))
        evening = longArrayOf(habit("Guitar"), task("Pack", 30))
    }
    private val guitar get() = evening[0]
    private val pack get() = evening[1]

    // ── Looking ──────────────────────────────────────────────────────────

    @Test fun `when am I free gives the day and changes nothing`() = runBlocking<Unit> {
        evening()
        val r = plan(args("free"), "When am I free tonight?")
        val day = r.getJSONArray("days").getJSONObject(0)
        assertEquals("""["19:45-20:45","21:30-23:00"]""", day.getJSONArray("free").toString())
        assertTrue(day.toString().contains("Cook dinner") && day.toString().contains("busy"))
        assertTrue(r.getString("say"), r.getString("say").contains("7:45–8:45 pm"))
        assertFalse(r.getBoolean("changed"))
        assertFalse(r.has("needs_answer"))
        // It made no suggestion, so an "okay" sets nothing.
        assertTrue(plan(args("set"), "When am I free tonight?", "Okay").has("error"))
        assertNull(put(guitar))
    }

    @Test fun `a day may come with a time`() = runBlocking<Unit> {
        evening()
        fun JSONObject.dates() = getJSONArray("days").let { l -> (0 until l.length()).map { l.getJSONObject(it).getString("day").substringAfter(" ").take(10) } }
        assertEquals(listOf("2026-12-22"), plan(args("free") { put("from", "2026-12-22T18:30:00Z"); put("to", "2026-12-22T23:59:59Z") }, "When am I free tonight?").dates())
        assertEquals(listOf("2026-12-23"), plan(args("free") { put("from", "2026-12-23T00:00:00"); put("to", "2026-12-24T00:00:00") }, "When am I free tomorrow?").dates())
        assertEquals(listOf("2026-12-23"), plan(args("free") { put("to", "2026-12-24T00:00:00") }, "When am I free tomorrow?").dates())
        // In a change the time isn't dropped without a word: it has to be sent as the time.
        assertTrue(plan(args("change") { items(item("t$pack") { put("day", "2026-12-22T21:45:00Z") }) }, "Put packing at a quarter to ten tonight").getString("error").contains("YYYY-MM-DD"))
        assertTrue(plan(args("free") { put("from", "Friday") }, "When am I free on Friday?").has("error"))
    }

    @Test fun `free time before work is told, and nothing is suggested there`() = runBlocking<Unit> {
        habit("Guitar")
        val r = plan(args("free") { put("from", "2026-12-24") }, "When am I free Thursday morning?")
        val free = r.getJSONArray("days").getJSONObject(0).getJSONArray("free")
        assertTrue(r.toString(), free.getString(0).endsWith("-09:30") && free.getString(1) == "19:00-23:00")
        assertTrue(r.getString("say"), r.getString("say").contains("9:30 am"))
        assertTrue(plan(args("suggest") { put("from", "2026-12-24") }, "Plan Thursday").times().all { it >= "19:00" })
    }

    /** When each suggested thing starts. */
    private fun JSONObject.times() = getJSONArray("days").let { l -> (0 until l.length()).flatMap { n -> l.getJSONObject(n).optJSONArray("suggested").let { s -> (0 until (s?.length() ?: 0)).map { s.getString(it).take(5) } } } }

    /** A suggestion for the days and times Gemini sends. Its Z is the person's own time. */
    private fun sent(from: String, to: String? = null) = args("suggest") { put("from", from); to?.let { put("to", it) } }
    private val saturday = "2026-12-26"
    private val evening26 = sent("${saturday}T17:00:00Z", "${saturday}T23:59:59Z")
    private val afternoon26 = sent("${saturday}T12:00:00Z", "${saturday}T18:00:00Z")

    @Test fun `only the part of the day that is sent is planned, also after a change`() = runBlocking<Unit> {
        now = date.plusDays(4).atTime(12, 0)
        val jobs = listOf("Paint the shelf", "Clean the oven", "Sort photos").map { task(it, 120, date.plusDays(4)) }
        fun evening(r: JSONObject, n: Int) = r.times().let { t -> assertTrue("$t in $r", t.size == n && t.all { it >= "17:00" }) }
        val r = plan(evening26, "Plan my evening")
        evening(r, 2)
        assertTrue("the third has no room then", r.has("no_room"))
        assertTrue("the rest of the day is still open", r.getJSONArray("days").getJSONObject(0).getJSONArray("free").getString(0).startsWith("12:00"))
        val out = plan(args("change") { items(item("t${jobs[0]}") { put("out", true) }) }, "Plan my evening", "Leave painting the shelf out")
        evening(out, 1)
        // A time they say themselves goes where they say.
        val moved = plan(args("change") { items(item("t${jobs[1]}") { put("time", "14:00") }) }, "Leave painting the shelf out", "Put the oven at two in the afternoon")
        assertTrue(moved.toString(), "14:00" in moved.times())
    }

    @Test fun `without times sent the whole rest of the day is planned, whatever part they mention`() = runBlocking<Unit> {
        now = date.plusDays(4).atTime(12, 0)
        task("Paint the shelf", 60, date.plusDays(4))
        for (words in listOf("Plan my day", "I'm busy only in the morning, plan my day", "My meetings are only in the afternoon, plan my day", "Plan my day but not the evening", "Plan my evening walk"))
            for (a in listOf(args("suggest"), sent(saturday), sent("${saturday}T00:00:00Z", "${saturday}T23:59:59Z"), sent("${saturday}T00:00", "2026-12-27T00:00"), sent("${saturday}T07:00:00Z", "${saturday}T22:00:00Z")))
                assertEquals("$words $a", listOf("12:00"), plan(a, words).times())
    }

    @Test fun `times sent count only when their words name a part of the day or one of them`() = runBlocking<Unit> {
        now = date.plusDays(4).atTime(12, 0)
        task("Paint the shelf", 60, date.plusDays(4))
        for (words in listOf("Plan my day", "Plan my Saturday, I have a call at three", "Good evening, plan my day", "Good evening Meru. Plan my day"))
            assertEquals(words, listOf("12:00"), plan(evening26, words).times())
        for (words in listOf("Plan my evening", "What should I do tonight?", "I'm busy this afternoon, plan the rest", "Plan my day from five", "Organise Saturday night"))
            assertEquals(words, listOf("17:00"), plan(evening26, words).times())
        // What isn't busy is theirs to send: Gemini understands the sentence.
        assertEquals(listOf("12:00"), plan(sent("${saturday}T12:00:00Z", "${saturday}T17:00:00Z"), "I'm busy this evening, plan the rest of the day").times())
        assertEquals("nothing sent for the end", listOf("17:00"), plan(sent("${saturday}T17:00:00Z"), "Plan my evening").times())
    }

    @Test fun `the same part of several days counts when they said every one`() = runBlocking<Unit> {
        now = date.plusDays(4).atTime(12, 0)
        habit("Guitar")
        val both = sent("${saturday}T17:00:00Z", "2026-12-27T23:59:59Z")
        for (words in listOf("Plan my evenings this week", "Plan every evening this week"))
            assertEquals(words, listOf("17:00", "17:00"), plan(both, words).times())
        for (words in listOf("Plan tonight and the rest of the week", "Plan this evening and tomorrow"))
            assertTrue(words, plan(both, words).times().let { it.size == 2 && it.last() < "12:00" })
        // From now on isn't a part of each day.
        assertTrue(plan(sent("${saturday}T12:00:00Z", "2026-12-27T23:59:59Z"), "I work only in the mornings, plan my week").times().last() < "12:00")
        assertTrue(plan(args("suggest"), "I work only in the mornings, plan my week").times().last() < "12:00")
        val next = plan(sent("${saturday}T17:00:00Z", "2027-01-03T23:59:59Z"), "Plan this evening and next week").times()
        assertTrue("$next", next.size == 7 && next.last() < "12:00")
    }

    @Test fun `the part that was sent is kept while Meru asks for their hours`() = runBlocking<Unit> {
        now = date.plusDays(4).atTime(12, 0)
        hours = PlanHours(folder.root.resolve("none.json")) { date }
        voice = VoiceActions(repo, db, now = { now.atZone(zone).toInstant().toEpochMilli() }, zone = zone, plan = VoicePlan(PlanDesk(repo, google, hours, zone, { null }) { now }, { calendar }, { false }))
        task("Paint the shelf", 60, date.plusDays(4))
        plan(evening26, "Plan my evening")
        val r = plan(args("hours") { put("work_days", "weekdays"); put("work_start", "09:00"); put("work_end", "17:00"); put("day_ends", "23:00") }, "Plan my evening", "Nine to five on weekdays, and my day ends at eleven")
        assertEquals(r.toString(), listOf("17:00"), r.times())
    }

    @Test fun `an afternoon that is set leaves the evening to plan`() = runBlocking<Unit> {
        now = date.plusDays(4).atTime(12, 0)
        task("Paint the shelf", 120, date.plusDays(4)); task("Clean the oven", 120, date.plusDays(4))
        assertEquals(2, plan(afternoon26, "Plan my afternoon").times().size)
        assertEquals(2, plan(args("set"), "Plan my afternoon", "Yes").getInt("set"))
        task("Sort photos", 60, date.plusDays(4))
        val r = plan(evening26, "Plan my evening")
        assertEquals(r.toString(), listOf("17:00"), r.times())
    }

    @Test fun `two things moved out of the part that is planned go one after the other`() = runBlocking<Unit> {
        now = date.plusDays(4).atTime(12, 0)
        val guitar = habit("Guitar"); val bag = task("Pack", 30, date.plusDays(4))
        assertEquals(2, plan(evening26, "Plan my evening").times().size)
        val r = plan(args("change") { items(item("h$guitar") { put("after", "12:00"); put("before", "18:00") }, item("t$bag") { put("after", "12:00"); put("before", "18:00") }) },
            "Plan my evening", "Move guitar and packing to the afternoon")
        assertEquals(r.toString(), listOf("12:00", "13:00"), r.times())
        val late = plan(args("change") { items(item("h$guitar") { put("after", "20:00") }, item("t$bag") { put("after", "20:00") }) }, "Move guitar and packing to the afternoon", "Put guitar and packing after 8")
        assertEquals(late.toString(), listOf("20:00", "21:00"), late.times())
    }

    @Test fun `the free time beside a taken one is offered, also outside the part that is planned`() = runBlocking<Unit> {
        now = date.plusDays(4).atTime(12, 0)
        val oven = task("Clean the oven", 60, date.plusDays(4)); val bag = task("Pack", 60, date.plusDays(4))
        phone.event(7, 1, "Dentist", at(14 * 60, date.plusDays(4)), at(14 * 60 + 30, date.plusDays(4)))
        plan(evening26, "Plan my evening")
        val r = plan(args("change") { items(item("t$oven") { put("time", "14:00") }) }, "Plan my evening", "Put the oven at two")
        assertTrue(r.getString("say"), "14:30" in r.times() && r.getString("say").contains("2:30 pm"))
        // Two of them at the same taken time get two times.
        val two = plan(args("change") { items(item("t$oven") { put("time", "14:00") }, item("t$bag") { put("time", "14:00") }) }, "Put the oven at two", "Put the oven and packing at two")
        assertEquals(two.toString(), listOf("14:30", "15:45"), two.times())
        // And at a free one the first keeps it.
        val free = plan(args("change") { items(item("t$oven") { put("time", "17:00") }, item("t$bag") { put("time", "17:00") }) }, "Put the oven and packing at two", "Put the oven and packing at five")
        assertEquals(free.toString(), listOf("17:00", "18:15"), free.times())
    }

    @Test fun `one that stays over a meeting on purpose keeps its place beside one that moves`() = runBlocking<Unit> {
        now = date.plusDays(4).atTime(12, 0)
        val oven = task("Clean the oven", 60, date.plusDays(4)); val bag = task("Pack", 60, date.plusDays(4))
        phone.event(7, 1, "Dentist", at(14 * 60, date.plusDays(4)), at(14 * 60 + 30, date.plusDays(4)))
        plan(evening26, "Plan my evening")
        val r = plan(args("change") { items(item("t$oven") { put("time", "14:00"); put("anyway", true) }, item("t$bag") { put("time", "14:00") }) }, "Plan my evening", "Put the oven at two anyway, and packing at two")
        assertEquals(r.toString(), listOf("14:00", "15:15"), r.times())
        assertTrue(r.getString("say"), r.getString("say").contains("so Pack would go to 3:15 pm"))
    }

    @Test fun `what a meeting landed on finds another time in all of the day`() = runBlocking<Unit> {
        now = date.plusDays(4).atTime(12, 0)
        val oven = task("Clean the oven", 60, date.plusDays(4))
        repo.saveTask(row(oven).copy(plannedDay = date.plusDays(4).toEpochDay(), plannedMinute = 840, plannedMinutes = 60))
        phone.event(7, 1, "Dentist", at(14 * 60, date.plusDays(4)), at(14 * 60 + 30, date.plusDays(4)))
        phone.event(8, 1, "Party", at(17 * 60, date.plusDays(4)), at(23 * 60, date.plusDays(4)))
        val r = plan(evening26, "Plan my evening")
        assertEquals(r.toString(), listOf("14:30"), r.times())
    }

    @Test fun `on a Sunday a week is today, and next week is offered`() = runBlocking<Unit> {
        now = date.plusDays(5).atTime(12, 0)
        task("Paint the shelf", 60, date.plusDays(5))
        fun JSONObject.dates() = getJSONArray("days").let { l -> (0 until l.length()).map { l.getJSONObject(it).getString("day").substringAfter(" ").take(10) } }
        val r = plan(args("suggest"), "Plan my week")
        assertEquals(listOf("2026-12-27"), r.dates())
        assertTrue(r.getString("say"), r.getString("say").contains("next week"))
        // One question at a time, and it is about today.
        assertTrue(r.getString("say").endsWith("Shall I set that?"))
        val next = plan(args("suggest"), "Plan my week", "No, plan next week")
        assertEquals("2026-12-28" to "2027-01-03", next.dates().let { it.first() to it.last() })
        assertFalse(next.getString("say").contains("ends today"))
        assertFalse(plan(args("suggest"), "Plan my day").getString("say").contains("next week"))
        now = date.plusDays(4).atTime(12, 0)
        assertFalse("on a Saturday there is a week left", plan(args("suggest"), "Plan my week").getString("say").contains("next week"))
    }

    @Test fun `an event is only ever busy`() = runBlocking<Unit> {
        evening()
        for (r in listOf(plan(args("free"), "When am I free?"), plan(args("suggest"), "Plan my evening"),
            plan(args("change") { items(item("t$pack") { put("time", "21:00") }) }, "Put packing at nine"))) {
            assertFalse(r.toString(), r.toString().contains("Dentist") || r.toString().contains("Priya") || r.toString().contains("Personal"))
        }
    }

    @Test fun `a suggestion waits for a yes, and the yes sets it`() = runBlocking<Unit> {
        evening()
        val r = plan(args("suggest"), "Plan the rest of my day")
        assertTrue(r.getBoolean("needs_answer"))
        assertFalse(r.optBoolean("changed", true))
        assertNull(put(guitar))
        val card = EventCard.of(r)!!
        assertEquals(listOf("Set it", "Not now"), card.buttons.map { it.label })
        assertTrue(card.subs.any { it.text.contains("Guitar") } && card.subs.any { it.text.contains("Pack") })
        val set = plan(args("set"), "Plan the rest of my day", "Yes")
        assertTrue(set.toString(), set.getBoolean("ok"))
        assertEquals(1200 to 1290, put(guitar)!!.minute to row(pack).plannedMinute)
        assertEquals("the due date stays", at(0), row(pack).dueAt)
        assertEquals("Plan set", EventCard.of(set)!!.notice)
    }

    @Test fun `a yes counts only for the suggestion as they last heard it`() = runBlocking<Unit> {
        evening()
        assertTrue("in the same sentence", plan(args("suggest"), "Plan my evening and yes").getBoolean("needs_answer"))
        assertTrue(plan(args("set"), "Plan my evening and yes").has("error"))
        val changed = plan(args("change") { items(item("t$pack") { put("time", "19:45") }) }, "Plan my evening and yes", "Packing first, at quarter to eight")
        assertTrue(changed.getBoolean("needs_answer"))
        assertTrue(plan(args("set"), "Plan my evening and yes", "Packing first, at quarter to eight").has("error"))
        assertTrue("a yes with something else in it", plan(args("set"), "Packing first, at quarter to eight", "Yes, but guitar at nine").has("error"))
        assertNull(row(pack).plannedDay)
        plan(args("set"), "Packing first, at quarter to eight", "Yes please")
        assertEquals(1185 to 1290, row(pack).plannedMinute to put(guitar)!!.minute)
    }

    @Test fun `leaving one thing out is not a no to all of it`() = runBlocking<Unit> {
        evening()
        plan(args("suggest"), "Plan the rest of my day")
        val r = plan(args("drop"), "Plan the rest of my day", "Leave packing out, and put guitar at half past nine")
        assertTrue(r.toString(), r.optString("error").contains("change"))
        val c = plan(args("change") { items(item("t$pack") { put("out", true) }, item("h$guitar") { put("time", "21:30") }) }, "Plan the rest of my day", "Leave packing out, and put guitar at half past nine")
        assertTrue(c.toString(), c.optBoolean("needs_answer") && !c.getString("say").contains("Pack at"))
        // A no in other words still ends it.
        assertTrue(plan(args("drop"), "Leave packing out, and put guitar at half past nine", "Forget the whole plan for today").optBoolean("ok"))
        assertTrue(plan(args("set"), "Forget the whole plan for today", "Yes").has("error"))
    }

    @Test fun `the day a thing is on already may come along when another one's day was said`() = runBlocking<Unit> {
        val guitar = habit("Guitar", weekly = 3); val shelf = task("Paint the shelf", 60, date.plusDays(1)); val pack = task("Pack", 30)
        val words = "Leave painting the shelf out, and put guitar on Friday at eight in the evening"
        val r = plan(args("suggest"), "Plan my week")
        val on = r.getJSONArray("days").let { l -> (0 until l.length()).map { l.getJSONObject(it) } }.first { it.optJSONArray("suggested").toString().contains("Paint") }.getString("day").substringAfter(" ").take(10)
        assertFalse("not the day they said", on == "2026-12-25")
        val c = plan(args("change") { items(item("t$shelf") { put("out", true); put("day", on) }, item("h$guitar") { put("day", "2026-12-25"); put("time", "20:00") }) }, "Plan my week", words)
        assertTrue(c.toString(), c.getString("brief").contains("Paint the shelf is out") && c.getString("brief").contains("Guitar at 8 pm on Friday"))
        // Its own part of the sentence names no day, so staying where it is isn't against their words.
        val both = plan(args("change") { items(item("t$pack") { put("day", "2026-12-22"); put("time", "21:00") }, item("h$guitar") { put("day", "2026-12-25"); put("time", "19:00") }) }, words, "Put packing at nine, and guitar on Friday at seven in the evening")
        assertTrue(both.toString(), both.optBoolean("needs_answer"))
        // The day they did name for it still counts.
        val wrong = plan(args("change") { items(item("h$guitar") { put("day", "2026-12-24"); put("time", "20:00") }) }, words, "Put guitar on Friday at eight")
        assertTrue(wrong.toString(), wrong.getString("error").contains("Guitar") && wrong.getString("error").contains("2026-12-25"))
    }

    @Test fun `a time for a task they have already doesn't make a second one`() = runBlocking<Unit> {
        val trip = task("Pack for the trip", 30, date.plusDays(1))
        suspend fun add(words: String, title: String = "pack for the trip") = voice.call("add_task", JSONObject().put("title", title).put("due_date", "2026-12-22").put("due_time", "21:00"), listOf(words))
        suspend fun count() = db.taskDao().observeAll().first().size
        val r = add("Put pack for the trip at nine tonight")
        assertTrue(r.toString(), r.optString("error").contains("t$trip") && r.getString("error").contains("plan"))
        assertEquals(1, count())
        // Asked for in so many words, or another thing: it is added.
        assertTrue(add("Add another task, pack for the trip, at nine tonight").optBoolean("ok"))
        assertTrue(add("Put pack for the gym at nine tonight", "Pack for the gym").optBoolean("ok"))
        assertEquals(3, count())
    }

    @Test fun `one more with the same name is added when that is what they asked`() = runBlocking<Unit> {
        suspend fun add(title: String, day: String, time: String, vararg heard: String) = voice.call("add_task", JSONObject().put("title", title).put("due_date", day).put("due_time", time), heard.toList())
        suspend fun count(title: String): Int { val all = db.taskDao().observeAll().first(); return all.count { it.title == title } }
        // The same thing at two times, in one sentence.
        val twice = "I have to take my pills at eight and at ten tonight"
        assertTrue(add("Take my pills", "2026-12-22", "20:00", twice).optBoolean("ok"))
        val second = add("Take my pills", "2026-12-22", "22:00", twice)
        assertTrue(second.toString(), second.optBoolean("ok"))
        // "Do you want another one?" "Yes."
        task("Buy milk", null)
        val ask = "Buy milk on Saturday at ten in the morning"
        assertTrue(add("Buy milk", "2026-12-26", "10:00", ask).has("error"))
        val yes = add("Buy milk", "2026-12-26", "10:00", ask, "Yes")
        assertTrue(yes.toString(), yes.optBoolean("ok"))
        // The yes was for that one, once.
        assertTrue(add("Buy milk", "2026-12-27", "10:00", ask, "Yes", "Buy milk on Sunday at ten in the morning").has("error"))
        // The answer to "when?" doesn't say "add" again.
        task("Call mum", null)
        val told = add("Call mum", "2026-12-23", "21:00", "Add a task to call mum", "Tomorrow at nine in the evening")
        assertTrue(told.toString(), told.optBoolean("ok"))
        // But what "add" already gave them isn't added again.
        assertTrue(add("Call mum", "2026-12-24", "21:00", "Add a task to call mum", "Tomorrow at nine in the evening", "Thursday at nine in the evening").has("error"))
        // On two days, in one sentence.
        val days = "I need to take out the bins on Thursday and on Monday"
        for (day in listOf("2026-12-24", "2026-12-28")) { val r = add("Take out the bins", day, "", days); assertTrue(r.toString(), r.optBoolean("ok")) }
        // A closer look at the one just added isn't another one.
        assertTrue(add("Take out the bins", "2026-12-28", "09:00", days).has("error"))
        // "Add" was about something else.
        task("Pack for the trip", 30, date.plusDays(1))
        assertTrue(add("Pack for the trip", "2026-12-22", "21:00", "Add socks to my packing list", "And put it at nine tonight").has("error"))
        assertTrue(add("Buy milk", "2026-12-24", "09:00", "Remind me to buy milk on Thursday at nine in the morning").optBoolean("ok"))
        for ((title, n) in listOf("Take my pills" to 2, "Buy milk" to 3, "Call mum" to 2, "Take out the bins" to 2, "Pack for the trip" to 1)) assertEquals(title, n, count(title))
    }

    @Test fun `a due time moves when they correct it, also to an earlier day`() = runBlocking<Unit> {
        val id = repo.saveTask(TaskEntity(title = "Send the invoice", dueAt = at(1020, date.plusDays(3)), allDay = false, reminderEnabled = true))
        val r = voice.call("update_task", JSONObject().put("task", "t$id").put("due_date", "2026-12-24").put("due_time", "17:00"), listOf("Send the invoice, Friday at five", "No, Thursday at five"))
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertEquals(at(1020, date.plusDays(2)), row(id).dueAt)
        assertNull(row(id).plannedDay)
    }

    @Test fun `a real no ends the suggestion, whatever the things in it are called`() = runBlocking<Unit> {
        evening()
        for (t in listOf("Write notes", "Cancel gym membership", "Therapy worksheet")) task(t, 10)
        for (no in listOf("Not today, thanks", "Not now.", "Cancel the plan", "Forget the plan", "No, cancel that")) {
            assertTrue(plan(args("suggest"), "Plan the rest of my day").getBoolean("needs_answer"))
            val r = plan(args("drop"), "Plan the rest of my day", no)
            assertTrue("$no: $r", r.optBoolean("ok"))
            assertTrue(no, plan(args("set"), "Plan the rest of my day", no, "Yes").has("error"))
        }
        // One of them by name still isn't a no to the rest.
        plan(args("suggest"), "Plan the rest of my day")
        val rest = plan(args("drop"), "Plan the rest of my day", "Leave the therapy worksheet out")
        assertTrue("$rest", rest.getBoolean("needs_answer") && !rest.getString("say").contains("Therapy") && rest.getString("say").contains("Pack"))
    }

    @Test fun `a no to the only thing in question names it`() = runBlocking<Unit> {
        evening()
        val q = plan(args("change") { items(item("t$pack") { put("time", "21:00") }) }, "Put packing at nine tonight")
        assertTrue(q.toString(), q.getBoolean("needs_answer"))
        val r = plan(args("drop"), "Put packing at nine tonight", "No, leave packing where it was")
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertTrue(plan(args("set"), "Put packing at nine tonight", "No, leave packing where it was", "Yes").has("error"))
    }

    @Test fun `a time that is past this morning and still to come tonight is tonight`() = runBlocking<Unit> {
        evening()
        val first = "Plan the rest of my day"
        for (then in listOf("Put packing at a quarter to ten instead", "Yes, but put packing at a quarter to ten")) {
            plan(args("suggest"), first)
            val r = plan(args("change") { items(item("t$pack") { put("time", "09:45") }) }, first, then)
            assertTrue("$then: $r", r.optBoolean("needs_answer") && r.getString("say").contains("Pack at 9:45 pm"))
            assertNull(row(pack).plannedDay)
            assertTrue("the same sentence sets nothing", plan(args("set"), first, then).has("error"))
            assertTrue(plan(args("set"), first, then, "Yes").optBoolean("changed"))
            assertEquals(1305, row(pack).plannedMinute)
            voice.call("undo", JSONObject(), listOf("Undo that"))
        }
        // Said as the morning, it is the morning: the nearest time that is left is offered.
        plan(args("suggest"), first)
        val am = plan(args("change") { items(item("t$pack") { put("time", "09:45") }) }, first, "No, put packing at 9:45 am")
        assertTrue(am.toString(), am.getString("say").contains("9:45 am has passed"))
        // Without a suggestion it is saved, and said.
        assertTrue(plan(args("drop"), "No, put packing at 9:45 am", "No").optBoolean("ok"))
        val now = plan(args("change") { items(item("t$pack") { put("time", "09:45") }) }, "Put packing at a quarter to ten")
        assertTrue(now.toString(), now.getBoolean("changed") && now.getString("say").contains("9:45 pm"))
        assertEquals(1305, row(pack).plannedMinute)
    }

    @Test fun `a no to one of several things keeps the rest open`() = runBlocking<Unit> {
        evening()
        val run = habit("Running", 20.0)
        plan(args("suggest"), "Plan the rest of my day")
        val r = plan(args("drop"), "Plan the rest of my day", "Leave the run out")
        assertTrue("$run: $r", r.getBoolean("needs_answer") && !r.getString("say").contains("Running") && r.getString("say").contains("Pack"))
        assertTrue(plan(args("drop"), "Plan the rest of my day", "I don't want any of that").optBoolean("ok"))
        // New times for two things they had set: a no to one of them.
        val desk = listOf(task("Fold laundry", 30), task("Sweep the hall", 30))
        desk.forEachIndexed { i, id -> repo.saveTask(row(id).copy(plannedDay = date.plusDays(1).toEpochDay(), plannedMinute = 1200 + i * 30, plannedMinutes = 30)) }
        val busy = "I'm busy tomorrow from eight to nine in the evening"
        val q = plan(args("change") { put("busy", JSONArray().put(JSONObject().put("day", "2026-12-23").put("from", "20:00").put("to", "21:00"))) }, busy)
        assertTrue(q.toString(), q.optBoolean("needs_answer"))
        assertTrue(plan(args("drop"), busy, "Leave the laundry where it is").optString("error").contains("change"))
    }

    @Test fun `what was saved on the way is in the short version too`() = runBlocking<Unit> {
        val guitar = habit("Guitar", weekly = 3); val laundry = task("Laundry", 30)
        repo.saveTask(row(laundry).copy(plannedDay = date.toEpochDay(), plannedMinute = 1200, plannedMinutes = 30))
        plan(args("suggest"), "Plan my week")
        val r = plan(args("change") { items(item("t$laundry") { put("day", "2026-12-22"); put("time", "21:00") }, item("h$guitar") { put("day", "2026-12-25"); put("time", "20:00") }) }, "Plan my week", "Put laundry at nine tonight, and put guitar on Friday at eight in the evening")
        assertEquals(r.toString(), 1260, row(laundry).plannedMinute)
        assertTrue(r.getString("brief"), r.getString("brief").contains("Laundry is at 9 pm") && r.getString("brief").contains("Guitar at 8 pm on Friday"))
    }

    @Test fun `the first week plan reads their hours back in the short version`() = runBlocking<Unit> {
        hours = PlanHours(folder.root.resolve("none.json")) { date }
        voice = VoiceActions(repo, db, now = { now.atZone(zone).toInstant().toEpochMilli() }, zone = zone, plan = VoicePlan(PlanDesk(repo, google, hours, zone, { null }) { now }, { calendar }, { false }))
        task("Paint the shelf", 60)
        plan(args("suggest"), "Plan my week")
        val r = plan(args("hours") { put("work_days", "weekdays"); put("work_start", "09:00"); put("work_end", "17:00"); put("day_ends", "23:00") }, "Plan my week", "Nine to five on weekdays, and my day ends at eleven")
        assertTrue(r.toString(), r.getString("brief").startsWith("You work ") && r.getString("brief").contains("your day ends at 11 pm"))
    }

    @Test fun `the short version says what has no room`() = runBlocking<Unit> {
        habit("Guitar"); val fence = task("Paint the fence", null)
        plan(args("suggest"), "Plan my week")
        val r = plan(args("change") { items(item("t$fence") { put("minutes", 720) }) }, "Plan my week", "Twelve hours")
        val brief = r.getString("brief")
        assertTrue(r.toString(), brief.contains("Paint the fence needs 12 h") && !brief.contains("Nothing else is different"))
    }

    @Test fun `the short version says what is in the way of something set`() = runBlocking<Unit> {
        val guitar = habit("Guitar"); val bank = task("Call the bank", 60, date.plusDays(2))
        repo.saveTask(row(bank).copy(plannedDay = date.plusDays(2).toEpochDay(), plannedMinute = 1200, plannedMinutes = 60))
        phone.event(9, 1, "Party", at(0, date.plusDays(2)) + 1, at(1439, date.plusDays(2)))
        val r = plan(args("suggest"), "Plan my week")
        assertTrue(r.toString(), r.getString("say").contains("Call the bank at 8 pm is in the way"))
        assertTrue(r.getString("brief"), r.getString("brief").contains("Call the bank at 8 pm is in the way"))
        // Said once, not after every change.
        val again = plan(args("change") { items(item("h$guitar") { put("day", "2026-12-25"); put("time", "20:00") }) }, "Plan my week", "Put guitar on Friday at eight in the evening")
        assertFalse(again.getString("brief"), again.getString("brief").contains("Call the bank"))
    }

    @Test fun `the short version says a day that is left out when another one moves`() = runBlocking<Unit> {
        val guitar = habit("Guitar")
        plan(args("suggest"), "Plan my week")
        val r = plan(args("change") { items(item("h$guitar") { put("out", true); put("day", "2026-12-23") }, item("h$guitar") { put("day", "2026-12-24"); put("time", "20:00") }) }, "Plan my week", "Skip guitar on Wednesday, and put Thursday's at eight in the evening")
        val brief = r.getString("brief")
        assertTrue(r.toString(), brief.contains("Guitar at 8 pm on Thursday") && brief.contains("Guitar is out tomorrow"))
    }

    @Test fun `a time before a task's deadline is a plan, not a new deadline`() = runBlocking<Unit> {
        val trip = task("Pack for the trip", 30, date.plusDays(1))
        suspend fun update(words: String, day: String, time: String = "21:00") = voice.call("update_task", JSONObject().put("task", "t$trip").put("due_date", day).put("due_time", time), listOf(words))
        val r = update("Put pack for the trip at nine tonight", "2026-12-22")
        assertTrue(r.toString(), r.optString("error").contains("plan"))
        assertEquals("the deadline stays", at(0, date.plusDays(1)) to true, row(trip).run { dueAt to allDay })
        // They say it's the deadline, or it is only made exact or later: that is what update_task is for.
        assertTrue(update("Packing is due tonight at nine", "2026-12-22").optBoolean("ok"))
        assertTrue(update("Make packing Thursday at nine", "2026-12-24").optBoolean("ok"))
    }

    @Test fun `an approval with set it or go ahead behind it is a yes`() = runBlocking<Unit> {
        evening()
        for (yes in listOf("Looks good, set it.", "Sounds good, go ahead", "Perfect, lock it in", "That's fine, do it please")) {
            plan(args("suggest"), "Plan the rest of my day")
            val r = plan(args("set"), "Plan the rest of my day", yes)
            assertTrue("$yes: $r", r.optBoolean("changed"))
            voice.call("undo", JSONObject(), listOf("Undo that"))
        }
        for (no in listOf("Looks good, set it for Friday", "Good, but move guitar", "Looks good, set it at nine")) {
            plan(args("suggest"), "Plan the rest of my day")
            assertTrue(no, plan(args("set"), "Plan the rest of my day", no).has("error"))
            assertNull(no, put(guitar))
        }
    }

    @Test fun `a week has a short version for when the times are on the screen`() = runBlocking<Unit> {
        habit("Guitar"); val shelf = task("Paint the shelf", 60)
        val r = plan(args("suggest"), "Plan my week")
        val brief = r.getString("brief")
        assertTrue(brief, brief.startsWith("Today: ") && brief.contains("Paint the shelf at") && !brief.contains("Thursday:") && brief.contains("4 more") && brief.endsWith("Shall I set all 7?"))
        val c = plan(args("change") { items(item("t$shelf") { put("day", "2026-12-24"); put("time", "20:00") }) }, "Plan my week", "Put painting the shelf on Thursday at eight in the evening")
        val changed = c.getString("brief")
        assertTrue(changed, changed.contains("Paint the shelf at 8") && changed.contains("on Thursday") && !changed.contains("Friday") && changed.endsWith("Shall I set all 7?"))
        val out = plan(args("change") { items(item("t$shelf") { put("out", true) }) }, "Plan my week", "Put painting the shelf on Thursday at eight in the evening", "Leave painting the shelf out").getString("brief")
        assertTrue(out, out.contains("Paint the shelf is out"))
        assertFalse("one day is said in full", plan(args("suggest"), "Plan my evening").has("brief"))
    }

    @Test fun `yes to something else, or much later, sets nothing`() = runBlocking<Unit> {
        evening()
        plan(args("suggest"), "Plan my evening")
        // Live asked something else in between, so the plan's sentence isn't in the ones that count.
        assertTrue(plan(args("set"), "Yes").has("error"))
        assertTrue("asked for in so many words", plan(args("set"), "Set the plan").getBoolean("ok"))
        voice.call(VoiceContract.UNDO, JSONObject())
        plan(args("suggest"), "Plan my evening")
        now = now.plusHours(13)
        assertTrue(plan(args("set"), "Plan my evening", "Yes").has("error"))
        assertNull(put(guitar))
    }

    @Test fun `a suggestion outlives a paused call`() = runBlocking<Unit> {
        evening()
        assertEquals("", voice.openPlan())
        plan(args("suggest"), "Plan my evening")
        now = now.plusMinutes(100)
        val open = voice.openPlan()
        assertTrue(open, open.contains("not set yet") && open.contains("guitar", true))
        assertTrue(plan(args("set"), "Plan my evening", "Yes").getBoolean("ok"))
        assertNotNull(put(guitar))
        assertEquals("", voice.openPlan())
    }

    @Test fun `a busy time that can't be read isn't taken for the whole day`() = runBlocking<Unit> {
        evening()
        val r = plan(args("suggest") { put("busy", JSONArray().put(JSONObject().put("to", "soon"))) }, "I'm busy for a while, plan my evening")
        assertTrue("$r", r.has("error"))
    }

    @Test fun `no ends it`() = runBlocking<Unit> {
        evening()
        plan(args("suggest"), "Plan my evening")
        assertFalse(plan(args("drop"), "Plan my evening", "No").getBoolean("changed"))
        assertTrue(plan(args("set"), "Plan my evening", "No", "Yes").has("error"))
        plan(args("suggest"), "Plan my evening")
        // The model never called anything for the no.
        assertTrue(plan(args("set"), "Plan my evening", "Never mind", "Yes").has("error"))
        assertNull(put(guitar))
    }

    @Test fun `a second yes says it is set already, and undo takes the whole plan back`() = runBlocking<Unit> {
        evening()
        plan(args("suggest"), "Plan my evening")
        plan(args("set"), "Plan my evening", "Yes")
        val again = plan(args("set"), "Yes", "Yes")
        assertFalse(again.getBoolean("changed"))
        assertTrue(again.getString("say").contains("already", true))
        voice.call(VoiceContract.UNDO, JSONObject())
        assertNull(put(guitar))
        assertNull(row(pack).plannedDay)
        assertTrue("taken back, so there's nothing set", plan(args("set"), "Yes").has("error"))
    }

    @Test fun `a meeting that arrives before the yes holds back only what it hits`() = runBlocking<Unit> {
        evening()
        plan(args("suggest"), "Plan my evening")
        phone.event(8, 1, "Call with Sam", at(1200), at(1230))
        val r = plan(args("set"), "Plan my evening", "Yes")
        assertTrue(r.getBoolean("ok"))
        assertNull(put(guitar))
        assertEquals(1290, row(pack).plannedMinute)
        assertTrue(r.getJSONArray("problems").getString(0).contains("Guitar"))
        assertFalse(r.toString().contains("Sam"))
        assertEquals("1 of 2 set", EventCard.of(r)!!.notice)
    }

    @Test fun `the card's buttons do the same`() = runBlocking<Unit> {
        evening()
        val card = EventCard.of(plan(args("suggest"), "Plan my evening"))!!
        voice.call(VoiceContract.ANSWER_EVENT, JSONObject().put("id", card.buttons.first { it.label == "Set it" }.value))
        assertEquals(1200, put(guitar)!!.minute)
        assertTrue("used once", voice.call(VoiceContract.ANSWER_EVENT, JSONObject().put("id", card.buttons[0].value)).toString().contains("already", true))
        val next = EventCard.of(plan(args("suggest") { put("from", "2026-12-23") }, "Plan tomorrow"))!!
        voice.call(VoiceContract.ANSWER_EVENT, JSONObject().put("id", next.buttons.first { it.label == "Not now" }.value))
        assertTrue(plan(args("set"), "Plan tomorrow", "Yes").has("error"))
    }

    // ── Moving ───────────────────────────────────────────────────────────

    @Test fun `a clear move is saved at once, with one undo`() = runBlocking<Unit> {
        evening()
        val r = plan(args("change") { items(item("t$pack") { put("day", "2026-12-24"); put("time", "19:00") }) }, "Move packing to Thursday at 7")
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertEquals(date.plusDays(2).toEpochDay() to 1140, row(pack).let { it.plannedDay to it.plannedMinute })
        assertEquals("the deadline is its own thing", at(0), row(pack).dueAt)
        assertNull("nothing else was planned with it", put(guitar))
        assertTrue(EventCard.of(r)!!.undo)
        voice.call(VoiceContract.UNDO, JSONObject())
        assertNull(row(pack).plannedDay)
    }

    @Test fun `an evening without a time is the first room in it`() = runBlocking<Unit> {
        evening()
        plan(args("change") { items(item("t$pack") { put("day", "2026-12-23") }) }, "Move packing to tomorrow evening")
        assertEquals(date.plusDays(1).toEpochDay() to 1140, row(pack).let { it.plannedDay to it.plannedMinute })
        assertNull("a length nobody said isn't kept", row(task("Call the bank", null).also { b -> plan(args("change") { items(item("t$b") { put("day", "2026-12-24") }) }, "Put call the bank on Thursday") }).durationMinutes)
    }

    @Test fun `two things swap in one step`() = runBlocking<Unit> {
        evening()
        plan(args("suggest"), "Plan my evening"); plan(args("set"), "Plan my evening", "Yes")
        val r = plan(args("change") { items(item("h$guitar") { put("time", "21:30") }, item("t$pack") { put("time", "19:45") }) }, "Swap guitar and packing")
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertEquals(1290 to 1185, put(guitar)!!.minute to row(pack).plannedMinute)
        voice.call(VoiceContract.UNDO, JSONObject())
        assertEquals(1200 to 1290, put(guitar)!!.minute to row(pack).plannedMinute)
    }

    @Test fun `a time that is taken isn't saved, and the nearest one is offered`() = runBlocking<Unit> {
        evening()
        val r = plan(args("change") { items(item("t$pack") { put("time", "21:00") }) }, "Put packing at nine")
        assertTrue(r.getBoolean("needs_answer"))
        assertNull(row(pack).plannedDay)
        assertTrue(r.getString("say"), r.getString("say").contains("busy") && r.getString("say").contains("9:30 pm"))
        plan(args("set"), "Put packing at nine", "Yes")
        assertEquals(1290, row(pack).plannedMinute)
        plan(args("change") { items(item("t$pack") { put("time", "21:00"); put("anyway", true) }) }, "No, put it at nine anyway")
        assertEquals(1260, row(pack).plannedMinute)
    }

    @Test fun `a time that has passed is refused`() = runBlocking<Unit> {
        evening()
        assertTrue(plan(args("change") { items(item("t$pack") { put("time", "15:00") }) }, "Put packing at three").toString().contains("passed"))
        assertTrue(plan(args("change") { items(item("t$pack") { put("day", "2026-12-20") }) }, "Put packing on Sunday").has("error"))
        assertNull(row(pack).plannedDay)
    }

    @Test fun `a time nobody said isn't used`() = runBlocking<Unit> {
        evening()
        assertTrue(plan(args("change") { items(item("t$pack") { put("time", "22:00") }) }, "Put packing at eight").has("error"))
        assertTrue(plan(args("change") { items(item("t$pack") { put("time", "22:00") }) }, "Thanks, that's nice").has("error"))
        assertTrue(plan(args("change") { items(item("t$pack") { put("time", "22:00") }) }).has("error"))
    }

    @Test fun `a habit of every day gets another time on its day, and a goal's session goes to another`() = runBlocking<Unit> {
        evening()
        val walk = habit("Evening walk", 30.0, weekly = 1)
        // Tomorrow has a guitar of its own.
        plan(args("change") { items(item("h$guitar") { put("day", "2026-12-23"); put("time", "20:00") }) }, "Move guitar to tomorrow at eight")
        assertEquals(1200 to null, put(guitar, date.plusDays(1))!!.minute to put(guitar))
        plan(args("change") { items(item("h$walk") { put("day", "2026-12-23"); put("time", "21:30") }) }, "Put my evening walk tomorrow at 9:30")
        plan(args("change") { items(item("h$walk") { put("day", "2026-12-25"); put("time", "21:30") }) }, "Move the walk to Friday")
        assertNull("it left Wednesday", put(walk, date.plusDays(1)))
        assertEquals(1290, put(walk, date.plusDays(3))!!.minute)
        voice.call(VoiceContract.UNDO, JSONObject())
        assertEquals(1290, put(walk, date.plusDays(1))!!.minute)
    }

    @Test fun `a habit isn't put on a day it doesn't have`() = runBlocking<Unit> {
        val h = repo.saveHabit(HabitEntity(title = "Swim", trackingMode = TrackingMode.MINUTES.ordinal, target = 30.0, planKind = PlanKind.ANYTIME.ordinal, createdAt = at(0, date.minusDays(9)),
            frequencyMode = FrequencyMode.WEEKDAYS.ordinal, weekdays = "2"))
        val r = plan(args("change") { items(item("h$h") { put("day", "2026-12-23"); put("time", "20:00") }) }, "Move swim to tomorrow at eight")
        assertTrue(r.toString(), r.getString("error").contains("Swim"))
        assertNull(put(h, date.plusDays(1)))
    }

    @Test fun `a move of something else leaves the suggestion open`() = runBlocking<Unit> {
        evening()
        val rent = task("Pay rent", 15, date.plusDays(20))
        plan(args("suggest"), "Plan my evening")
        assertTrue(plan(args("change") { items(item("t$rent") { put("day", "2026-12-24"); put("time", "20:00") }) }, "Plan my evening", "Put pay rent on Thursday at 8").getBoolean("ok"))
        assertEquals(1200, row(rent).plannedMinute)
        assertTrue(plan(args("set"), "Set the plan").getBoolean("ok"))
        assertEquals(1200, put(guitar)!!.minute)
    }

    @Test fun `busy until nine suggests a new time for what is in the way`() = runBlocking<Unit> {
        evening()
        plan(args("suggest"), "Plan my evening"); plan(args("set"), "Plan my evening", "Yes")
        val r = plan(args("change") { put("busy", JSONArray().put(JSONObject().put("day", "2026-12-22").put("from", "18:30").put("to", "21:00"))) }, "I'm busy until 9. What now?")
        assertTrue(r.toString(), r.getBoolean("needs_answer"))
        assertEquals("nothing moves before the yes", 1200, put(guitar)!!.minute)
        // Dinner was in the way as well and takes the last gap, so guitar is named.
        assertTrue(r.getString("say"), r.getString("say").contains("Guitar at 8 pm is in the way"))
        plan(args("set"), "I'm busy until 9. What now?", "Yes")
        assertEquals(1335 to 1200, db.taskDao().observeAll().first().first { it.title == "Cook dinner" }.plannedMinute to put(guitar)!!.minute)
    }

    @Test fun `left out of the suggestion, or taken off the day`() = runBlocking<Unit> {
        evening()
        plan(args("suggest"), "Plan my evening")
        val r = plan(args("change") { items(item("t$pack") { put("out", true) }) }, "Plan my evening", "Leave packing out")
        assertFalse(EventCard.of(r)!!.subs.any { it.text.contains("Pack") })
        plan(args("set"), "Leave packing out", "Yes")
        assertNull(row(pack).plannedDay)
        assertEquals(1200, put(guitar)!!.minute)
        plan(args("change") { items(item("h$guitar") { put("out", true) }) }, "Take guitar off my evening")
        assertNull(put(guitar))
        voice.call(VoiceContract.UNDO, JSONObject())
        assertEquals(1200, put(guitar)!!.minute)
    }

    @Test fun `a task without a length is asked about, and remembered`() = runBlocking<Unit> {
        evening()
        val bank = task("Call the bank", null)
        val r = plan(args("suggest"), "Plan my evening")
        assertTrue(r.getString("say"), r.getString("say").contains("Call the bank"))
        plan(args("change") { items(item("t$bank") { put("minutes", 15) }) }, "Plan my evening", "The bank takes 15 minutes")
        plan(args("set"), "The bank takes 15 minutes", "Yes")
        assertEquals(15, row(bank).durationMinutes)
        assertNotNull(row(bank).plannedDay)
    }

    // ── A week ───────────────────────────────────────────────────────────

    @Test fun `plan my week is today to Sunday, whatever days the model sent`() = runBlocking<Unit> {
        evening(); habit("Run", 30.0, weekly = 3); task("Clean the shed", 90, date.plusDays(4))
        val r = plan(args("suggest"), "Plan my week")
        assertEquals(6, r.getJSONArray("days").length())
        assertTrue(plan(args("set"), "Plan my week", "Yes").getBoolean("ok"))
        assertEquals(6, (0L..5L).count { put(guitar, date.plusDays(it)) != null })
        assertEquals(1, db.planDao().getPlanOverridesForDay(at(0, date.plusDays(5))).count { it.habitId == guitar })
        voice.call(VoiceContract.UNDO, JSONObject())
        assertEquals(0, (0L..5L).count { put(guitar, date.plusDays(it)) != null })
        val next = plan(args("suggest"), "Plan next week")
        assertTrue(next.getJSONArray("days").getJSONObject(0).getString("day").contains("2026-12-28"))
        assertEquals(7, next.getJSONArray("days").length())
    }

    @Test fun `a very full week still fits in one answer`() = runBlocking<Unit> {
        evening()
        repeat(12) { habit("A habit with quite a long name, number $it", 15.0) }
        repeat(20) { task("A task with a really long name that goes on and on for a while, number $it", 30, date.plusDays(it % 6L)) }
        val r = plan(args("suggest"), "Plan my week")
        assertTrue(r.optString("error"), r.getBoolean("needs_answer"))
        assertTrue("${r.toString().length}", r.toString().length < 8_000)
        assertTrue("${JSONObject(r.toString()).apply { remove("card") }.toString().length}", JSONObject(r.toString()).apply { remove("card") }.toString().length < 6_500)
    }

    // ── Their calendar and hours ─────────────────────────────────────────

    @Test fun `with voice's calendar off, no answer depends on an event`() = runBlocking<Unit> {
        evening()
        calendar = PlanCalendar.OFF
        suspend fun all(): List<String> = listOf(
            plan(args("free"), "When am I free?"), plan(args("suggest"), "Plan my evening"),
            plan(args("change") { items(item("t$pack") { put("time", "21:00") }) }, "Plan my evening", "Packing at nine"),
            plan(args("set"), "Packing at nine", "Yes"),
        ).map { r -> r.toString().replace(Regex("""\bp\d+\b"""), "p") }.also { voice.call(VoiceContract.UNDO, JSONObject()) }
        val with = all()
        phone.instances.clear()
        assertEquals(with, all())
        assertFalse(with[0].contains("\"free\""))
        assertTrue(with[0].contains("Google Calendar"))
    }

    @Test fun `with no calendar in Meru there is nothing to leave out`() = runBlocking<Unit> {
        evening()
        calendar = PlanCalendar.NONE
        val r = plan(args("free"), "When am I free?")
        assertTrue(r.getJSONArray("days").getJSONObject(0).has("free"))
        assertFalse(r.toString().contains("Calendar"))
    }

    @Test fun `a calendar that can't be read means no time is called free`() = runBlocking<Unit> {
        evening()
        shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
        val r = plan(args("free"), "When am I free?")
        assertFalse(r.toString(), r.getJSONArray("days").getJSONObject(0).has("free"))
        assertTrue(r.has("careful"))
    }

    @Test fun `hours are asked once, and the plan goes on from there`() = runBlocking<Unit> {
        evening()
        java.io.File(folder.root, "plan.json").delete()
        hours = PlanHours(folder.root.resolve("plan.json")) { date }
        voice = VoiceActions(repo, db, now = { now.atZone(zone).toInstant().toEpochMilli() }, zone = zone, plan = VoicePlan(PlanDesk(repo, google, hours, zone, { null }) { now }, { calendar }, { false }))
        assertTrue(plan(args("suggest"), "Plan my evening").getBoolean("needs_answer"))
        val r = plan(args("hours") { put("work_start", "09:30"); put("work_end", "18:30"); put("day_ends", "23:30") }, "Plan my evening", "9:30 to 6:30, and I sleep at 11:30 pm")
        assertEquals(DayOfWeek.entries.take(5).toSet() to listOf(570, 1110, 1410), hours.state.value.hours!!.let { it.days to listOf(it.start, it.end, it.until) })
        assertTrue(r.toString(), EventCard.of(r)!!.subs.any { it.text.contains("Guitar") })
        assertTrue(plan(args("set"), "9:30 to 6:30, and I sleep at 11:30 pm", "Yes").getBoolean("ok"))
        assertTrue(plan(args("hours") { put("day_off", "2026-12-24") }, "I'm off on Thursday").getBoolean("ok"))
        assertFalse(hours.state.value.works(date.plusDays(2)))
        voice.call(VoiceContract.UNDO, JSONObject())
        assertTrue(hours.state.value.works(date.plusDays(2)))
        plan(args("hours") { put("remind", false) }, "Don't remind me about planned things")
        assertFalse(hours.state.value.remind)
    }

    @Test fun `in Settings and by voice, hours can be work on no day`() = runBlocking<Unit> {
        plan(args("hours") { put("work_days", "none"); put("day_ends", "23:00") }, "I don't work, and my day ends at 11")
        assertEquals(emptySet<DayOfWeek>() to 1380, hours.state.value.hours!!.let { it.days to it.until })
        plan(args("hours") { put("work_days", "Mon to Thu"); put("work_start", "09:00"); put("work_end", "17:00") }, "I work Monday to Thursday, 9 to 5")
        assertEquals(DayOfWeek.entries.take(4).toSet() to 1380, hours.state.value.hours!!.let { it.days to it.until })
        assertTrue(plan(args("hours") { put("work_start", "10:00") }, "I start work at 9").has("error"))
    }

    // ── What Live gets wrong ─────────────────────────────────────────────

    @Test fun `a wrong day, name or yes from Live does nothing`() = runBlocking<Unit> {
        evening()
        assertTrue("another day than they said", plan(args("suggest") { put("from", "2026-12-24") }, "Plan Wednesday").has("error"))
        assertTrue("another thing than they said", plan(args("change") { items(item("t$pack") { put("time", "21:30") }) }, "Put guitar at 9:30").getString("error").contains("Guitar"))
        assertTrue("nothing like it", plan(args("change") { items(item("t999") { put("time", "21:30") }) }, "Put packing at 9:30").has("error"))
        assertTrue(plan(args("dance"), "Dance").has("error"))
        assertNull(row(pack).plannedDay)
        plan(args("suggest"), "Plan my evening")
        assertTrue("a yes sent as a change is still a yes", plan(args("change") { items(item("t$pack") { put("time", "21:30") }) }, "Plan my evening", "Yes").getInt("set") == 2)
    }

    @Test fun `a new conversation has no suggestion`() = runBlocking<Unit> {
        evening()
        plan(args("suggest"), "Plan my evening")
        voice.newConversation()
        assertTrue(plan(args("set"), "Plan my evening", "Yes").has("error"))
    }

    @Test fun `two goals' sessions on different days need one question`() = runBlocking<Unit> {
        val run = habit("Run", 30.0, weekly = 3)
        for (day in listOf("2026-12-23" to "tomorrow", "2026-12-24" to "Thursday")) plan(args("change") { items(item("h$run") { put("day", day.first); put("time", "20:00") }) }, "Put a run at eight ${day.second}")
        assertTrue(put(run, date.plusDays(1)) != null && put(run, date.plusDays(2)) != null)
        assertTrue(plan(args("change") { items(item("h$run") { put("day", "2026-12-25"); put("time", "20:00") }) }, "Move my run to Friday at eight").getString("error").contains("Ask which"))
        assertTrue(plan(args("change") { items(item("h$run") { put("day", "2026-12-25"); put("time", "20:00"); put("on", "2026-12-24") }) }, "Move Thursday's run to Friday at eight").getBoolean("ok"))
        assertNull(put(run, date.plusDays(2)))
        assertNotNull(put(run, date.plusDays(1)))
    }

    // ── Through Live ─────────────────────────────────────────────────────

    /** As Meru Live calls it: the same tools, the same way in, and what they said so far. */
    private inner class Talk {
        val said = mutableListOf<String>()
        val port = object : MeruPort {
            override val label = "Meru"
            override val actions = VoiceContract.ACTIONS.toSet()
            override fun brief() = ""
            override fun call(name: String, args: JSONObject, heard: List<String>) = runBlocking { voice.call(name, args, heard) }
        }
        val tools = Tools(port, null, heard = { said.toList() }, turn = { said.size })
        fun say(words: String) { said += words }
        fun call(name: String, a: JSONObject) = tools.run(name, a)
    }

    @Test fun `a whole conversation, with one undo for what was set`() = runBlocking<Unit> {
        evening()
        val t = Talk()
        t.say("When am I free tonight?")
        assertTrue(t.call("plan", args("free")).getString("say").contains("7:45–8:45 pm"))
        t.say("Plan the rest of my day")
        assertTrue(t.call("plan", args("suggest")).getBoolean("needs_answer"))
        t.say("Packing first, at quarter to eight")
        assertTrue(t.call("plan", args("change") { items(item("t$pack") { put("time", "19:45") }) }).getBoolean("needs_answer"))
        assertNull(row(pack).plannedMinute)
        t.say("Okay")
        val set = t.call("undo", JSONObject())
        assertTrue("whatever is called, a bare yes sets it: $set", set.getBoolean("changed"))
        assertEquals(1185, row(pack).plannedMinute)
        assertNotNull(put(guitar))
        t.say("Move guitar to tomorrow evening")
        assertTrue(t.call("plan", args("change") { items(item("h$guitar") { put("day", "2026-12-23") }) }).getBoolean("changed"))
        assertNotNull(put(guitar, date.plusDays(1)))
        t.say("Undo that")
        assertTrue(t.call("undo", JSONObject()).getBoolean("ok"))
        assertNull(put(guitar, date.plusDays(1)))
        t.say("Undo that too")
        assertTrue(t.call("undo", JSONObject()).getBoolean("ok"))
        assertNull(row(pack).plannedMinute)
        assertNull(put(guitar))
    }

    @Test fun `through Live a planned task keeps its deadline`() = runBlocking<Unit> {
        evening()
        val t = Talk()
        repo.saveTask(row(pack).copy(plannedDay = date.toEpochDay(), plannedMinute = 1290, plannedMinutes = 30))
        val due = row(pack).dueAt
        t.say("Do the packing tomorrow instead")
        val refused = t.call("update_task", JSONObject().put("task", "t$pack").put("due_date", "2026-12-23"))
        assertTrue(refused.toString(), refused.getString("error").contains("plan"))
        assertTrue(t.call("plan", args("change") { items(item("t$pack") { put("day", "2026-12-23") }) }).getBoolean("changed"))
        assertEquals(date.plusDays(1).toEpochDay() to due, row(pack).plannedDay to row(pack).dueAt)
    }

    @Test fun `a tap on the card sets it, through Live`() = runBlocking<Unit> {
        evening()
        val t = Talk()
        t.say("Plan my evening")
        val card = EventCard.of(t.call("plan", args("suggest")))!!
        assertTrue(t.tools.answer(card.buttons.first().value).getBoolean("changed"))
        assertNotNull(put(guitar))
        assertTrue(t.tools.undoFromReceipt().getBoolean("ok"))
        assertNull(put(guitar))
    }

    // ── The older actions ────────────────────────────────────────────────

    @Test fun `a planned task keeps its due date unless they talk about it`() = runBlocking<Unit> {
        evening()
        plan(args("change") { items(item("t$pack") { put("time", "21:30") }) }, "Packing at 9:30")
        val moved = voice.call(VoiceContract.UPDATE_TASK, JSONObject().put("task", "t$pack").put("due_date", "2026-12-23"), listOf("Move packing to tomorrow"))
        assertTrue(moved.getString("error").contains("plan"))
        assertEquals(at(0), row(pack).dueAt)
        assertTrue(voice.call(VoiceContract.UPDATE_TASK, JSONObject().put("task", "t$pack").put("due_date", "2026-12-23"), listOf("Packing is due tomorrow")).getBoolean("ok"))
        val loose = task("Pay rent", 15)
        assertTrue("without a planned time it works as before", voice.call(VoiceContract.UPDATE_TASK, JSONObject().put("task", "t$loose").put("due_date", "2026-12-23"), listOf("Move pay rent to tomorrow")).getBoolean("ok"))
    }

    @Test fun `a habit's usual time changes only for good`() = runBlocking<Unit> {
        evening()
        val one = voice.call(VoiceContract.UPDATE_HABIT, JSONObject().put("habit", "h$guitar").put("when", "20:00"), listOf("Move guitar to eight tonight"))
        assertTrue(one.getString("error").contains("plan"))
        assertTrue(voice.call(VoiceContract.UPDATE_HABIT, JSONObject().put("habit", "h$guitar").put("when", "20:00"), listOf("From now on guitar is at eight, starting tonight")).getBoolean("ok"))
    }

    // ── Several things in one sentence, and other finds of the review ────

    @Test fun `a sentence that changes the suggestion and moves something else does both`() = runBlocking<Unit> {
        evening()
        val rent = task("Pay rent", 15, date.plusDays(20))
        val both = args("change") { items(item("t$rent") { put("day", "2026-12-24"); put("time", "20:00") }, item("t$pack") { put("time", "19:45") }) }
        plan(args("suggest"), "Plan my evening")
        val r = plan(both, "Plan my evening", "Put pay rent on Thursday at 8 and packing at quarter to eight")
        assertTrue(r.toString(), r.getBoolean("needs_answer"))
        assertEquals(1200, row(rent).plannedMinute)
        assertTrue(r.getString("say"), r.getString("say").contains("Pack at 7:45 pm") && r.getString("say").contains("Pay rent"))
        plan(args("set"), "Put pay rent on Thursday at 8 and packing at quarter to eight", "Yes")
        assertEquals(1185, row(pack).plannedMinute)
        assertNotNull(put(guitar))
    }

    @Test fun `when half of a sentence can't be done, none of it is, and that is said`() = runBlocking<Unit> {
        evening()
        val rent = task("Pay rent", 15, date.plusDays(20))
        plan(args("suggest"), "Plan my evening")
        val r = plan(args("change") { items(item("t$pack") { put("time", "19:45") }, item("t$rent") { put("out", true) }) }, "Plan my evening", "Packing at quarter to eight, and take pay rent off")
        assertTrue(r.toString(), r.getString("error").contains("Pay rent"))
        plan(args("set"), "Set the plan")
        assertEquals(1290, row(pack).plannedMinute)
    }

    @Test fun `when half of a sentence needs another time, that is asked first and the rest waits`() = runBlocking<Unit> {
        evening()
        val rent = task("Pay rent", 15, date.plusDays(20))
        val words = "Pay rent at 9 and packing at quarter to eight"
        plan(args("suggest"), "Plan my evening")
        assertTrue(plan(args("change") { items(item("t$rent") { put("time", "21:00") }, item("t$pack") { put("time", "19:45") }) }, "Plan my evening", words).getString("say").contains("Pay rent would go to 9:30 pm"))
        val r = plan(args("set"), words, "Yes")
        assertEquals(1290 to null, row(rent).plannedMinute to row(pack).plannedMinute)
        assertTrue(r.getString("say"), r.getString("say").contains("Pack at 7:45 pm"))
        plan(args("set"), "Yes", "Yes please")
        assertEquals(1185, row(pack).plannedMinute)
    }

    @Test fun `a task that is due at a time today can go to another day`() = runBlocking<Unit> {
        val bank = repo.saveTask(TaskEntity(title = "Call the bank", dueAt = at(1260), allDay = false, durationMinutes = 30))
        val r = plan(args("change") { items(item("t$bank") { put("day", "2026-12-23"); put("time", "19:00") }) }, "Move call the bank to tomorrow at 7")
        assertTrue(r.toString(), r.getString("say").contains("7 pm"))
        assertEquals(date.plusDays(1).toEpochDay() to 1140, row(bank).let { it.plannedDay to it.plannedMinute })
        assertEquals(at(1260), row(bank).dueAt)
    }

    @Test fun `nothing is called changed when nothing was`() = runBlocking<Unit> {
        val gym = habit("Gym", weekly = 1)
        plan(args("change") { items(item("h$gym") { put("time", "19:45") }) }, "Gym at quarter to eight")
        repo.addEffort(db.habitDao().getById(gym)!!, at(0), 45.0)
        val r = plan(args("change") { items(item("h$gym") { put("day", "2026-12-24"); put("time", "19:45") }) }, "Move gym to Thursday at quarter to eight")
        assertTrue(r.toString(), r.getString("error").contains("Gym"))
        assertNull(put(gym, date.plusDays(2)))
        assertNotNull(put(gym))
    }

    private suspend fun runs(vararg days: Pair<String, String>): Long = habit("Run", 30.0, weekly = 4).also { run ->
        for ((day, name) in days) assertTrue(plan(args("change") { items(item("h$run") { put("day", day); put("time", "20:00") }) }, "Put a run at eight $name").getBoolean("ok"))
    }

    @Test fun `one session can take the place another one leaves`() = runBlocking<Unit> {
        val run = runs("2026-12-23" to "tomorrow", "2026-12-24" to "Thursday")
        val r = plan(args("change") { items(item("h$run") { put("on", "2026-12-24"); put("day", "2026-12-25") }, item("h$run") { put("on", "2026-12-23"); put("day", "2026-12-24") }) }, "Move Thursday's run to Friday and tomorrow's to Thursday")
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertEquals("both keep their time", listOf(null, 1200, 1200), (1L..3L).map { put(run, date.plusDays(it))?.minute })
        voice.call(VoiceContract.UNDO, JSONObject())
        assertEquals(listOf(1200, 1200, null), (1L..3L).map { put(run, date.plusDays(it))?.minute })
    }

    @Test fun `a session isn't put over another one, and the one they name is the one that changes`() = runBlocking<Unit> {
        val run = runs("2026-12-23" to "tomorrow", "2026-12-24" to "Thursday")
        for (on in listOf("2026-12-23", null)) {
            val r = plan(args("change") { items(item("h$run") { on?.let { put("on", it) }; put("day", "2026-12-24"); put("time", "21:00") }) }, if (on == null) "Move my run to Thursday at 9" else "Move tomorrow's run to Thursday at 9")
            assertTrue(r.toString(), r.getString("error").contains("Thursday"))
        }
        assertTrue(plan(args("change") { items(item("h$run") { put("time", "21:00") }) }, "Push Thursday's run an hour later").getBoolean("ok"))
        assertEquals(1200 to 1260, put(run, date.plusDays(1))!!.minute to put(run, date.plusDays(2))!!.minute)
    }

    @Test fun `only longer or shorter keeps the time it has`() = runBlocking<Unit> {
        evening()
        plan(args("change") { items(item("t$pack") { put("day", "2026-12-24"); put("time", "20:00") }) }, "Put packing on Thursday at 8")
        plan(args("change") { items(item("t$pack") { put("day", "2026-12-24"); put("minutes", 60) }) }, "Make Thursday's packing an hour")
        assertEquals(1200 to 60, row(pack).let { it.plannedMinute to it.plannedMinutes })
        plan(args("suggest"), "Plan my evening")
        val r = plan(args("change") { items(item("h$guitar") { put("day", "2026-12-22"); put("minutes", 30) }) }, "Plan my evening", "Make guitar 30 minutes today")
        assertTrue(r.getString("say"), r.getString("say").contains("Guitar at 8 pm for 30 min"))
    }

    @Test fun `in a week, a habit isn't suggested on a day it doesn't have`() = runBlocking<Unit> {
        val swim = repo.saveHabit(HabitEntity(title = "Swim", trackingMode = TrackingMode.MINUTES.ordinal, target = 30.0, planKind = PlanKind.ANYTIME.ordinal, createdAt = at(0, date.minusDays(9)),
            frequencyMode = FrequencyMode.WEEKDAYS.ordinal, weekdays = "1,2,3,4,5"))
        plan(args("suggest"), "Plan my week")
        val r = plan(args("change") { items(item("h$swim") { put("day", "2026-12-26") }) }, "Plan my week", "Move swim to Saturday")
        assertTrue(r.toString(), r.getString("error").contains("Swim"))
        assertTrue("the suggestion is as it was", plan(args("set"), "Set the plan").getBoolean("changed"))
    }

    @Test fun `what is moved out of the suggestion to another day leaves it`() = runBlocking<Unit> {
        val run = habit("Run", 45.0, weekly = 3); val bag = task("Pack", 30)
        plan(args("suggest"), "Plan the rest of my day")
        assertTrue(plan(args("change") { items(item("h$run") { put("day", "2026-12-23") }) }, "Plan the rest of my day", "Move the run to tomorrow evening").getBoolean("ok"))
        plan(args("set"), "Set the plan")
        assertNull(put(run))
        assertNotNull(put(run, date.plusDays(1)))
        assertNotNull(row(bag).plannedDay)
    }

    @Test fun `the part of the day is the one they move it to, not one in its name`() = runBlocking<Unit> {
        val walk = habit("Evening walk", 30.0); val bag = task("Pack", 30)
        val moved = plan(args("change") { items(item("h$walk") { put("day", "2026-12-26") }) }, "Move my evening walk to Saturday morning")
        assertTrue(moved.toString(), moved.optBoolean("ok"))
        assertTrue(moved.toString(), (put(walk, date.plusDays(4))?.minute ?: 999) < 720)
        val both = plan(args("change") { items(item("h$walk") { put("day", "2026-12-22") }, item("t$bag") { put("day", "2026-12-26") }) }, "Walk this evening and packing on Saturday morning")
        assertTrue(both.toString(), (put(walk)?.minute ?: 0) >= 1020 && (row(bag).plannedMinute ?: 999) < 720)
    }

    @Test fun `hours and times are heard the way people say them`() = runBlocking<Unit> {
        for (words in listOf("I work 9 to 5 on weekdays and my day ends at 11", "I work nine to five, and my day ends at eleven")) {
            val r = plan(args("hours") { put("work_start", "09:00"); put("work_end", "17:00"); put("day_ends", "23:00") }, words)
            assertTrue(r.toString(), r.optBoolean("ok"))
        }
        evening()
        assertTrue(plan(args("change") { items(item("h$guitar") { put("time", "19:45") }, item("t$pack") { put("time", "22:00") }) }, "Guitar at 7:45, packing at 10").optBoolean("ok"))
        assertTrue(plan(args("change") { items(item("h$guitar") { put("time", "20:00") }, item("t$pack") { put("time", "22:00") }) }, "Guitar at 8, packing at 10").optBoolean("ok"))
        assertTrue("half past isn't on the hour", plan(args("change") { items(item("t$pack") { put("time", "22:30") }) }, "Packing at 10").has("error"))
    }

    @Test fun `a full week's free time fits in one answer`() = runBlocking<Unit> {
        repeat(12) { habit("A habit with quite a long name, number $it", 15.0) }
        repeat(20) { task("A task with a really long name that goes on and on for a while, number $it", 30, date.plusDays(it % 6L)) }
        plan(args("suggest"), "Plan my week"); plan(args("set"), "Plan my week", "Yes")
        val r = plan(args("free"), "When am I free this week?")
        assertFalse(r.toString(), r.has("error"))
        assertTrue("${r.toString().length}", r.toString().length < 8_000)
        assertTrue((0 until r.getJSONArray("days").length()).all { r.getJSONArray("days").getJSONObject(it).has("free") })
    }

    @Test fun `counting the calendar keeps what they asked for`() = runBlocking<Unit> {
        evening()
        suspend fun count(r: JSONObject) = voice.call(VoiceContract.ANSWER_EVENT, JSONObject().put("id", EventCard.of(r)!!.buttons.first { it.label == "Count my calendar" }.value))
        calendar = PlanCalendar.OFF
        val move = plan(args("change") { items(item("t$pack") { put("time", "19:00") }) }, "Put packing at 7")
        phone.event(9, 1, "Call", at(1185), at(1245))
        calendar = PlanCalendar.READY
        val r = count(move)
        assertTrue(r.toString(), r.getBoolean("needs_answer") && r.toString().contains("9:30 pm") && !r.toString().contains("Guitar at"))
        plan(args("set"), "Put packing at 7", "Yes")
        assertEquals(1290 to null, row(pack).plannedMinute to put(guitar))
        voice.call(VoiceContract.UNDO, JSONObject())

        phone.instances.removeAll { it.toString().contains("Call") }
        calendar = PlanCalendar.OFF
        plan(args("suggest"), "Plan my evening")
        val changed = plan(args("change") { items(item("t$pack") { put("out", true) }, item("h$guitar") { put("time", "22:00") }) }, "Plan my evening", "Leave packing out, and guitar at 10")
        calendar = PlanCalendar.READY
        val again = count(changed)
        assertTrue(again.getString("say"), again.getString("say").contains("Guitar at 10 pm") && !again.getString("say").contains("Pack at"))
    }

    @Test fun `with the switch turned off meanwhile, no calendar is called broken`() = runBlocking<Unit> {
        evening()
        plan(args("suggest"), "Plan my evening")
        calendar = PlanCalendar.OFF
        val r = plan(args("set"), "Plan my evening", "Yes")
        assertTrue(r.getBoolean("needs_answer"))
        assertFalse(r.toString(), r.toString().contains("be read"))
        assertTrue(r.toString().contains("Google Calendar"))
    }

    @Test fun `when the week has too few days for a goal, that is the reason given`() = runBlocking<Unit> {
        habit("Run", 30.0, weekly = 5)
        now = date.plusDays(4).atTime(10, 0)
        val say = plan(args("suggest"), "Plan my week").getString("say")
        assertTrue(say, say.contains("3 more times") && say.contains("no more days"))
        assertFalse(say, say.contains("there is room"))
    }

    @Test fun `other changes to a planned task go through in a sentence about tomorrow`() = runBlocking<Unit> {
        evening()
        plan(args("change") { items(item("t$pack") { put("time", "21:30") }) }, "Packing at 9:30")
        val t = Talk()
        t.say("Add socks to the packing list for tomorrow")
        val r = t.call("update_task", JSONObject().put("task", "t$pack").put("add_checklist", JSONArray(listOf("Socks"))))
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertTrue(row(pack).checklistJson.contains("Socks"))
        val high = voice.call(VoiceContract.UPDATE_TASK, JSONObject().put("task", "t$pack").put("due_date", "2026-12-23").put("priority", "high"), listOf("Move packing to tomorrow and make it high priority"))
        assertTrue(high.toString(), high.optBoolean("ok") && high.toString().contains("plan"))
        assertEquals(at(0) to 2, row(pack).let { it.dueAt to it.priority })
        assertTrue("so it is said, not saved in silence: $high", high.optJSONArray("problems")!!.length() > 0)
    }

    @Test fun `a schedule for good isn't taken for one day`() = runBlocking<Unit> {
        evening()
        assertTrue(voice.call(VoiceContract.UPDATE_HABIT, JSONObject().put("habit", "h$guitar").put("when", "19:00").put("how_often", "Mon, Wed, Fri"), listOf("Put guitar on Monday, Wednesday and Friday at 7 pm")).optBoolean("ok"))
        assertTrue(voice.call(VoiceContract.UPDATE_HABIT, JSONObject().put("habit", "h$guitar").put("when", "20:00"), listOf("Change guitar to 8 pm starting tomorrow")).optBoolean("ok"))
        assertTrue(voice.call(VoiceContract.UPDATE_HABIT, JSONObject().put("habit", "h$guitar").put("when", "20:15"), listOf("From tomorrow guitar starts at quarter past eight")).optBoolean("ok"))
        assertTrue(voice.call(VoiceContract.UPDATE_HABIT, JSONObject().put("habit", "h$guitar").put("when", "21:30"), listOf("My show starts at 8 tonight, move guitar to 9:30")).has("error"))
    }

    @Test fun `two days are named as two`() = runBlocking<Unit> {
        evening()
        fun line(r: JSONObject) = EventCard.of(r)!!.line
        assertEquals("A plan for tomorrow and Thursday", line(plan(args("suggest") { put("from", "2026-12-23"); put("to", "2026-12-24") }, "Plan tomorrow and Thursday")))
        assertEquals("A plan for tomorrow to Friday", line(plan(args("suggest") { put("from", "2026-12-23"); put("to", "2026-12-25") }, "Plan tomorrow to Friday")))
    }

    // ── Finds of the second look ─────────────────────────────────────────

    private suspend fun runAt(day: String, name: String, run: Long, time: String = "20:00") =
        assertTrue(plan(args("change") { items(item("h$run") { put("day", day); put("time", time) }) }, "Put a run at ${time.take(2).toInt() - 12} $name").getBoolean("ok"))

    @Test fun `a mixed sentence also takes the moved session out of the suggestion`() = runBlocking<Unit> {
        val run = habit("Run", 45.0, weekly = 3); val bag = task("Pack", 30)
        val words = "Move the run to Thursday at 8 and packing to quarter to eight"
        plan(args("suggest"), "Plan the rest of my day")
        plan(args("change") { items(item("h$run") { put("day", "2026-12-24"); put("time", "20:00") }, item("t$bag") { put("time", "19:45") }) }, "Plan the rest of my day", words)
        plan(args("set"), words, "Yes")
        assertEquals(listOf(null, 1200, 1185), listOf(put(run)?.minute, put(run, date.plusDays(2))?.minute, row(bag).plannedMinute))
    }

    @Test fun `an offered day can get another time, or become another day`() = runBlocking<Unit> {
        val run = habit("Run", 30.0, weekly = 1)
        runAt("2026-12-23", "tomorrow", run)
        phone.event(9, 1, "Call", at(1260, date.plusDays(3)), at(1290, date.plusDays(3)))
        val move = args("change") { items(item("h$run") { put("on", "2026-12-23"); put("day", "2026-12-25"); put("time", "21:00") }) }
        val words = "Move Wednesday's run to Friday at 9"
        assertTrue(plan(move, words).getBoolean("needs_answer"))
        val r = plan(args("change") { items(item("h$run") { put("time", "22:00") }) }, words, "Make it 10 instead")
        assertTrue(r.toString(), r.optBoolean("needs_answer") && r.getString("say").contains("10 pm"))
        plan(args("set"), "Make it 10 instead", "Yes")
        assertEquals(listOf(null, 1320), listOf(1L, 3L).map { put(run, date.plusDays(it))?.minute })
        voice.call(VoiceContract.UNDO, JSONObject())

        plan(move, words)
        val other = plan(args("change") { items(item("h$run") { put("day", "2026-12-24"); put("time", "21:00") }) }, words, "No, Thursday at 9 instead")
        assertTrue(other.toString(), other.optBoolean("ok"))
        assertEquals("it left Wednesday", listOf(null, 1260, null), (1L..3L).map { put(run, date.plusDays(it))?.minute })
    }

    @Test fun `a session set before isn't replaced by one from the suggestion, and can be taken off by its day`() = runBlocking<Unit> {
        val run = habit("Run", 45.0, weekly = 3)
        runAt("2026-12-24", "Thursday", run, "19:00")
        plan(args("suggest"), "Plan the rest of my day")
        val r = plan(args("change") { items(item("h$run") { put("day", "2026-12-24") }) }, "Plan the rest of my day", "Move the run to Thursday")
        assertTrue(r.toString(), r.getString("error").contains("Thursday"))
        assertEquals(1140, put(run, date.plusDays(2))!!.minute)
        assertTrue(plan(args("change") { items(item("h$run") { put("day", "2026-12-24"); put("out", true) }) }, "Take Thursday's run off").getBoolean("ok"))
        assertNull(put(run, date.plusDays(2)))
        plan(args("set"), "Set the plan")
        assertNotNull("today's stays suggested", put(run))
    }

    @Test fun `a chain of moves works in the order it is said`() = runBlocking<Unit> {
        val run = runs("2026-12-23" to "tomorrow", "2026-12-24" to "Thursday")
        val r = plan(args("change") { items(item("h$run") { put("on", "2026-12-23"); put("day", "2026-12-24") }, item("h$run") { put("on", "2026-12-24"); put("day", "2026-12-25") }) }, "Move tomorrow's run to Thursday and Thursday's to Friday")
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertEquals(listOf(null, 1200, 1200), (1L..3L).map { put(run, date.plusDays(it))?.minute })
    }

    @Test fun `a move never sets anything else`() = runBlocking<Unit> {
        val gym = repo.saveHabit(HabitEntity(title = "Gym", planKind = PlanKind.ANYTIME.ordinal, createdAt = at(0, date.minusDays(9)), frequencyMode = FrequencyMode.WEEKLY.ordinal, timesPerWeek = 3))
        val bank = repo.saveTask(TaskEntity(title = "Call the bank", dueAt = at(1260), allDay = false, durationMinutes = 30))
        val r = plan(args("change") { items(item("t$bank") { put("day", "2026-12-23"); put("time", "19:00") }) }, "Move call the bank to tomorrow at 7")
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertEquals(listOf(null, null), (0L..1L).map { put(gym, date.plusDays(it)) })
    }

    @Test fun `no to another time leaves the suggestion as it was`() = runBlocking<Unit> {
        val run = habit("Run", 45.0, weekly = 3); val bag = task("Pack", 30)
        phone.event(9, 1, "Call", at(1140, date.plusDays(2)), at(1200, date.plusDays(2)))
        val words = "Move the run to Thursday at 7"
        val move = args("change") { items(item("h$run") { put("day", "2026-12-24"); put("time", "19:00") }) }
        plan(args("suggest"), "Plan the rest of my day")
        assertTrue(plan(move, "Plan the rest of my day", words).getBoolean("needs_answer"))
        plan(args("drop"), words, "No")
        plan(args("set"), "Set the plan")
        assertTrue(put(run) != null && put(run, date.plusDays(2)) == null && row(bag).plannedDay != null)
        voice.call(VoiceContract.UNDO, JSONObject())

        plan(args("suggest"), "Plan the rest of my day")
        plan(move, "Plan the rest of my day", words)
        plan(args("set"), words, "Yes")
        plan(args("set"), "Set the plan")
        assertTrue("moved, so not today as well", put(run) == null && put(run, date.plusDays(2)) != null && row(bag).plannedDay != null)
    }

    @Test fun `a part of the day counts beside a length, and only for what it was said about`() = runBlocking<Unit> {
        val run = habit("Run", 45.0, weekly = 3); val bag = task("Pack", 30)
        runAt("2026-12-26", "on Saturday", run)
        plan(args("change") { items(item("h$run") { put("day", "2026-12-26"); put("minutes", 30) }) }, "Do Saturday's run in the morning, for 30 minutes")
        assertTrue(put(run, date.plusDays(4))!!.let { it.minute < 720 && it.durationMinutes == 30 })
        val r = plan(args("change") { items(item("h$run") { put("day", "2026-12-27") }, item("t$bag") { put("day", "2026-12-24") }) }, "Put a run on Sunday morning and packing on Thursday")
        assertTrue(r.toString(), r.optBoolean("ok"))
        for (words in listOf("Do packing tomorrow evening instead of the morning", "Move packing to tomorrow evening and remind me to call mom in the morning", "Packing tomorrow evening, not in the morning")) {
            assertTrue(words, plan(args("change") { items(item("t$bag") { put("day", "2026-12-23") }) }, words).optBoolean("ok"))
            assertTrue(words, row(bag).plannedMinute!! >= 1020)
        }
    }

    @Test fun `a moved session stays near its own time, not its usual one`() = runBlocking<Unit> {
        val run = repo.saveHabit(db.habitDao().getById(habit("Run", 30.0, weekly = 4))!!.copy(createdAt = at(0, date.minusDays(20))))
        for (n in 8L..12L) db.habitDao().insertCompletion(CompletionEntity(habitId = run, day = at(0, date.minusDays(n)), value = 30.0, createdAt = at(1320, date.minusDays(n))))
        runAt("2026-12-24", "Thursday", run)
        plan(args("change") { items(item("h$run") { put("on", "2026-12-24"); put("day", "2026-12-25") }) }, "Move Thursday's run to Friday")
        assertEquals(1200, put(run, date.plusDays(3))?.minute)
    }

    @Test fun `a part of the day said further on is never lost, and Meru asks when it isn't clear`() = runBlocking<Unit> {
        val bag = task("Pack", 30); val run = habit("Run", 45.0, weekly = 3)
        val saturday = item("t$bag") { put("day", "2026-12-26") }
        for (words in listOf("I can't do packing today, move it to Saturday evening", "Move packing to Saturday, preferably in the evening", "Put packing on Saturday and do it in the evening")) {
            val r = plan(args("change") { items(saturday) }, words)
            assertTrue("$words: $r", r.has("error") && r.getString("error").contains("evening") || row(bag).plannedMinute!! >= 1020)
        }
        val both = plan(args("change") { items(item("h$run") { put("day", "2026-12-26") }, item("t$bag") { put("day", "2026-12-27") }) }, "Put a run on Saturday and packing on Sunday, both in the evening")
        assertTrue(both.toString(), both.has("error") || row(bag).plannedMinute!! >= 1020)
        // Told which, it goes there. Told that none was meant, any time will do.
        val clear = plan(args("change") { items(item("h$run") { put("day", "2026-12-26"); put("after", "17:00") }, item("t$bag") { put("day", "2026-12-27"); put("after", "00:00") }) }, "Put a run on Saturday and packing on Sunday, both in the evening")
        assertTrue(clear.toString(), clear.optBoolean("ok") && put(run, date.plusDays(4))!!.minute >= 1020)
    }

    @Test fun `leaving it out of a suggestion doesn't take off what was set`() = runBlocking<Unit> {
        val guitar = habit("Guitar")
        runAt("2026-12-22", "tonight", guitar)
        plan(args("suggest") { put("from", "2026-12-22"); put("to", "2026-12-27") }, "Plan my week")
        val r = plan(args("change") { items(item("h$guitar") { put("out", true) }) }, "Plan my week", "Leave guitar out")
        assertFalse(r.toString(), r.has("error"))
        assertNotNull("tonight's stays", put(guitar))
        plan(args("set"), "Set the plan")
        assertEquals(List(5) { null }, (1L..5L).map { put(guitar, date.plusDays(it)) })
    }

    @Test fun `a daily habit planned for tomorrow stays in today's suggestion`() = runBlocking<Unit> {
        val guitar = habit("Guitar"); task("Pack", 30)
        plan(args("suggest"), "Plan the rest of my day")
        val r = plan(args("change") { items(item("h$guitar") { put("on", "2026-12-22"); put("day", "2026-12-23"); put("time", "20:00") }) }, "Plan the rest of my day", "Move tonight's guitar to tomorrow at 8")
        assertTrue(r.toString(), r.getString("say").contains("stays"))
        plan(args("set"), "Set the plan")
        assertTrue(put(guitar) != null && put(guitar, date.plusDays(1)) != null)
    }

    @Test fun `a new length beside a part of the day counts for the whole week`() = runBlocking<Unit> {
        val guitar = habit("Guitar")
        plan(args("suggest") { put("from", "2026-12-22"); put("to", "2026-12-25") }, "Plan my week")
        plan(args("change") { items(item("h$guitar") { put("minutes", 30) }) }, "Plan my week", "Make guitar 30 minutes every evening")
        plan(args("set"), "Set the plan")
        assertEquals(setOf<Int?>(30), (0L..3L).map { put(guitar, date.plusDays(it))?.durationMinutes }.toSet())
    }
}
