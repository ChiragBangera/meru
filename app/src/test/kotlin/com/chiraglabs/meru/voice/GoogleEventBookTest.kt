package com.chiraglabs.meru.voice

import android.Manifest
import android.app.Application
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.calendar.CalendarChoices
import com.chiraglabs.meru.calendar.CalendarEditor
import com.chiraglabs.meru.calendar.Choice
import com.chiraglabs.meru.calendar.EventReminders
import com.chiraglabs.meru.calendar.FakeCalendarProvider
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.calendar.millis
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.live.BookState
import com.chiraglabs.meru.live.DatesDesk
import com.chiraglabs.meru.live.EventCard
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/** Spoken changes on Android's own calendar: the hard cases where the phone or someone else gets in the way. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class GoogleEventBookTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("America/Los_Angeles")
    private val phone = FakeCalendarProvider()
    private lateinit var db: AppDatabase
    private lateinit var google: GoogleCalendar
    private lateinit var voice: VoiceActions
    private val desk = DatesDesk()
    private val kept by lazy { EventReminders(folder.root.resolve("event_reminders.json")) }
    private var mayRing = true
    private var switch = BookState.READY
    private val now = at("10:00")

    private fun at(time: String, day: String = "2026-12-22") = millis("${day}T$time", zone)

    @Before fun setUp() {
        phone.install()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        phone.calendar(1, "Work"); phone.calendar(2, "Personal"); phone.calendar(3, "Hidden")
        google = GoogleCalendar(app, CalendarChoices(folder.root.resolve("calendars.json")), zone)
        google.choices.save(google.sources().filter { it.name != "Hidden" }.map { Choice(it.key, it.name, false) })
        google.choices.aim(google.sources().first { it.name == "Work" }.key)
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val editor = CalendarEditor(app, google, zone)
        voice = VoiceActions(Repository(db), db, now = { now }, zone = zone, book = GoogleEventBook(google, editor, kept, { mayRing }, { zone }) { switch }, desk = desk)
    }

    @After fun tearDown() = db.close()

    private fun call(name: String, heard: String, vararg args: Pair<String, Any>) =
        runBlocking { voice.call(name, JSONObject().apply { args.forEach { (k, v) -> put(k, v) } }, listOf(heard)) }
    private fun add(heard: String, vararg rows: JSONObject, listed: Boolean = false) = call("add_events", heard, "events" to JSONArray(rows.toList()), "listed" to listed)
    private fun row(title: String, start: String, date: String = "2026-12-22") = JSONObject().put("title", title).put("date", date).put("start_time", start)
    private fun clientCall() = phone.event(10, 1, "Client call", at("14:00"), at("14:45"))
    private fun ref(words: String) = call("find_events", "", "words" to words).getJSONArray("events").getJSONObject(0).getString("event")
    private fun move(e: String) = call("update_event", "move client call to three thirty", "event" to e, "start_time" to "15:30")
    private val JSONObject.card get() = EventCard.of(this) ?: error("no card in $this")
    private fun tap(card: EventCard, label: String) = call("answer_event", "", "id" to card.buttons.single { it.label == label }.value)
    private fun undo() = call("undo", "undo")
    private fun start(id: Long) = Instant.ofEpochMilli(phone.events.getValue(id)[Events.DTSTART] as Long).atZone(zone).toLocalTime().toString()
    private fun live() = phone.events.values.filter { it[Events.DELETED] != 1 }

    @Test fun aMoveInTwelveHourWords() {
        clientCall(); val alert = phone.reminder(10, 10)
        phone.event(11, 2, "Pickup", at("16:00"), at("17:00"))
        val r = move(ref("client"))
        assertEquals("Client call, today 3:30–4:15 pm", r.card.line)
        assertEquals(listOf("2–2:45 pm", "Work · reminder at 3:20 pm", "Overlaps Pickup, 4–5 pm"), r.card.subs.map { it.text })
        assertEquals(10, phone.reminders.getValue(alert)["minutes"])
        assertEquals("Undone. Client call is back at 2 pm", undo().card.line)
        assertEquals("14:00", start(10))
    }

    @Test fun onlyCalendarsShownInMeruAreRead() {
        phone.event(10, 3, "Secret plan", at("14:00"), at("15:00"))
        assertEquals(0, call("find_events", "", "from" to "2026-12-22").getJSONArray("events").length())
        google.choices.save(google.sources().filter { it.name == "Work" }.map { Choice(it.key, it.name, true) })
        phone.event(11, 1, "Salary review", at("14:00"), at("15:00"))
        val found = call("find_events", "", "from" to "2026-12-22").toString()
        assertTrue(found.contains("Busy")); assertFalse(found.contains("Salary"))
    }

    /** Meru Live reads out what the calendar shows: an identical event isn't said twice, and isn't asked about. */
    @Test fun anIdenticalEventIsSaidAndMovedAsOne() {
        clientCall()
        phone.event(11, 1, "Client call", at("14:00"), at("14:45"))
        val r = call("find_events", "", "from" to "2026-12-22")
        assertEquals(1, r.getJSONArray("events").length())
        assertEquals("Client call, today 3:30–4:15 pm", move(r.getJSONArray("events").getJSONObject(0).getString("event")).card.line)
        assertEquals(listOf("14:00", "15:30"), listOf(start(10), start(11)))
    }

    @Test fun aReminderOnTheIdenticalEventIsTakenAwayByVoice() {
        phone.calendar(4, "Football", owner = "abc@import.calendar.google.com", access = CalendarContract.Calendars.CAL_ACCESS_READ)
        google.choices.save(google.sources().filter { it.name == "Football" }.map { Choice(it.key, it.name, false) })
        phone.event(10, 4, "City v Spurs", at("20:00"), at("22:00"))
        kept.set(google.read(at("20:00"), at("21:00")).events.single(), 10)
        phone.event(11, 4, "City v Spurs", at("20:00"), at("22:00"))
        val r = call("update_event", "no reminder for city v spurs", "event" to ref("city"), "remind_before" to -1)
        assertTrue("$r", kept.state.value.isEmpty())
    }

    /** 22 Dec 2026, on screen: sync was on and nothing had come, but the answer said it wasn't syncing, every time. */
    @Test fun anEmptyCalendarThatLeavesTimeFreeIsntCalledOutOfSync() {
        phone.calendar(4, "Football", owner = "abc@import.calendar.google.com")
        val football = google.sources().first { it.name == "Football" }
        google.choices.save(listOf(Choice(football.key, football.name, false, takesTime = false)))
        google.choices.await(football.key, had = false, now = System.currentTimeMillis())
        assertTrue("on its way", call("find_events", "", "from" to "2026-12-22").has("not_syncing"))
        google.choices.await(football.key, had = false, now = System.currentTimeMillis() - 600_000)
        assertFalse("sync is on, there's just nothing in it", call("find_events", "", "from" to "2026-12-22").has("not_syncing"))
    }

    /** "Hidden" can be added to, so it's their own: voice says nothing about it. */
    @Test fun aFollowedCalendarThatIsNotShownIsPointedOut() {
        phone.calendar(4, "Riverside Theatre", owner = "abc@import.calendar.google.com", access = CalendarContract.Calendars.CAL_ACCESS_READ)
        val r = call("follow_calendar", "follow the riverside theatre season", "want" to "riverside theatre")
        assertEquals("You already follow Riverside Theatre", r.card.line)
        assertEquals(google.sources().single { it.name == "Riverside Theatre" }.key, r.card.buttons.single().value)
        assertTrue(call("follow_calendar", "follow my hidden calendar", "want" to "hidden").has("next"))
        assertEquals(0, phone.writes)
    }

    @Test fun datesAreAddedFromTheSheetWithoutAVoiceSession() {
        val rows = (1..6).map { row("Class $it", "18:00", "2027-01-0$it") }.toTypedArray()
        val r = add("add these to my calendar", *rows, listed = true)
        assertEquals("nothing is saved before it was looked at", 0, live().size)
        assertTrue(r.getBoolean("dates"))
        desk.tick(1); desk.lead(60)
        val added = runBlocking { desk.act!!("answer_event", JSONObject().put("id", DatesDesk.ADD)) }
        assertEquals("5 dates are in Work", added.card.line)
        assertEquals(5, live().size)
        assertFalse(live().any { it[Events.TITLE] == "Class 2" })
        assertEquals(setOf(60), phone.reminders.values.map { it[CalendarContract.Reminders.MINUTES] }.toSet())
        runBlocking { desk.act!!("undo", JSONObject()) }
        assertEquals(0, live().size)
    }

    @Test fun someoneMovesItBeforeTheSave() {
        clientCall(); val e = ref("client")
        phone.events.getValue(10).let { it[Events.DTSTART] = at("14:30"); it[Events.DTEND] = at("15:15") }
        phone.instances.clear(); phone.event(10, 1, "Client call", at("14:30"), at("15:15"))
        val asked = move(e)
        assertEquals("Client call is now at 2:30. Still move it to 3:30?", asked.card.line)
        assertEquals("14:30", start(10))
        assertEquals("Client call, today 3:30–4:15 pm", tap(asked.card, "Move to 3:30 pm").card.line)
        assertEquals("15:30", start(10))
    }

    @Test fun someoneDeletesIt() {
        clientCall(); val e = ref("client")
        phone.events.getValue(10)[Events.DELETED] = 1; phone.instances.clear()
        assertEquals("Client call was deleted, so there’s nothing to move", move(e).card.line)
        assertEquals(0, phone.writes)
    }

    @Test fun someoneAddsAGuest() {
        clientCall(); val e = ref("client")
        phone.guest(10, "asha@example.com")
        assertEquals("1 other person is invited to Client call", move(e).card.line)
        assertEquals(0, phone.writes)
    }

    @Test fun aLostAnswerIsReadBack() {
        phone.loseAnswer = { it == "insert events" }
        assertEquals("DONE", add("add a call to my calendar at three", row("Call", "15:00")).card.kicker)
        assertEquals(1, live().size)
    }

    @Test fun whenItCantBeReadBackAskingAgainLooksFirst() {
        phone.loseAnswer = { if (it == "insert events") phone.blind = true; it == "insert events" }
        val r = add("add a call to my calendar at three", row("Call", "15:00"))
        assertEquals("NOT SURE", r.card.kicker)
        phone.blind = false; phone.loseAnswer = { false }
        assertEquals("DONE", add("add a call to my calendar at three", row("Call", "15:00")).card.kicker)
        assertEquals("found, not added twice", 1, live().size)
    }

    @Test fun theReminderIsRefusedOnItsOwn() {
        phone.refuse = { it == "insert reminders" }
        val r = add("add a call to my calendar at three", row("Call", "15:00"))
        assertEquals("In Work, but without its 2:50 pm reminder", r.card.subs.first().text)
        phone.refuse = { false }
        assertEquals("DONE", tap(r.card, "Try the reminder again").card.kicker)
        assertEquals(1, live().size); assertEquals(1, phone.reminders.size)
        undo(); assertEquals(0, live().size)
    }

    @Test fun aChangedReminderTriedAgainCanStillBeUndone() {
        clientCall(); val e = ref("client")
        phone.refuse = { it == "insert reminders" }
        val r = call("update_event", "move client call to three thirty and remind me an hour before", "event" to e, "start_time" to "15:30", "remind_before" to 60)
        phone.refuse = { false }
        assertEquals("DONE", tap(r.card, "Try the reminder again").card.kicker)
        assertTrue(undo().getBoolean("ok"))
        assertEquals("14:00", start(10)); assertTrue(phone.reminders.isEmpty())
    }

    @Test fun threeOfFourAndUndoLeavesTheOneSomeoneChanged() {
        var n = 0
        phone.refuse = { it == "insert events" && ++n == 4 }
        val r = add("add all of them to my calendar", *(1..4).map { row("Stage $it", "14:00", "2026-12-2${it + 3}") }.toTypedArray(), listed = true)
        assertEquals("3 OF 4 ADDED", r.card.kicker)
        assertEquals("Stage 1 to Stage 3 are in Work", r.card.line)
        assertEquals("Stage 4 wasn’t added: your phone’s calendar didn’t take it.", r.card.subs[1].text)
        live()[1][Events.EVENT_LOCATION] = "Hall"
        val u = undo()
        assertEquals("2 OF 3 REMOVED", u.card.kicker)
        assertEquals("Stage 2 was changed since, so it’s still in Work", u.card.line)
        assertEquals("Stage 2", live().single()[Events.TITLE])
    }

    @Test fun accessTurnedOffInTheMiddle() {
        clientCall(); val e = ref("client")
        shadowOf(app).denyPermissions(Manifest.permission.WRITE_CALENDAR)
        val reads = phone.asked.size
        assertEquals(EventCard.Act.ANDROID_SETTINGS, move(e).card.buttons.single().act)
        assertEquals(reads, phone.asked.size); assertEquals(0, phone.writes)
    }

    @Test fun oneCalendarCantBeRead() {
        phone.failing += 2
        assertEquals("Personal", call("find_events", "", "from" to "2026-12-22").getJSONArray("couldnt_read").getString(0))
    }

    @Test fun theSwitchTakesEffectOnTheNextRequest() {
        clientCall(); val e = ref("client")
        switch = BookState.OFF
        val reads = phone.asked.size
        assertTrue(call("find_events", "what's on", "words" to "client").getString("error").contains("isn't allowed"))
        assertTrue(move(e).getString("error").isNotEmpty())
        assertEquals(reads, phone.asked.size)
    }

    @Test fun anEventWithNoNameCanBeMoved() {
        phone.event(10, 1, null, at("14:00"), at("14:45"))
        val e = call("find_events", "", "from" to "2026-12-22").getJSONArray("events").getJSONObject(0).getString("event")
        assertEquals("(No title), today 3:30–4:15 pm", call("update_event", "move my 2 o'clock to three thirty", "event" to e, "start_time" to "15:30").card.line)
        assertEquals(null, phone.events.getValue(10)[Events.TITLE])
    }

    // One Undo list, and tasks beside events

    @Test fun undoGoesBackThroughEventsAndTasks() {
        call("add_task", "buy milk", "title" to "Buy milk")
        add("add a call to my calendar at three", row("Call", "15:00"))
        assertEquals("Undone. Call is out of Work", undo().card.line)
        assertTrue(undo().getString("say").contains("Buy milk"))
        assertTrue(runBlocking { db.taskDao().observeAll().first() }.isEmpty())
        assertEquals("nothing to undo", undo().getString("error"))
    }

    @Test fun anUndoWithoutAnAnswerStaysOnTheList() {
        add("add a call to my calendar at three", row("Call", "15:00"))
        phone.refuse = { it.startsWith("delete") }
        assertTrue(undo().getBoolean("again"))
        phone.refuse = { false }
        assertEquals("Undone. Call is out of Work", undo().card.line)
    }

    @Test fun aTaskWithTheSameNameIsAskedAboutAndMoved() {
        clientCall()
        val id = runBlocking { Repository(db).saveTask(TaskEntity(title = "Client call", dueAt = at("09:00", "2026-12-23"), reminderEnabled = true, remindBefore = 10)) }
        val asked = move(ref("client"))
        assertEquals(listOf("Today, 2–2:45 pm · Work", "Tomorrow, 9 am · Task in Meru"), asked.card.choices.map { it.sub })
        val done = call("answer_event", "", "id" to asked.card.choices.last().id)
        assertTrue(done.toString(), done.getBoolean("ok"))
        assertEquals(at("15:30", "2026-12-23"), runBlocking { db.taskDao().getById(id) }!!.dueAt)
        assertEquals("14:00", start(10))
        assertTrue(undo().getBoolean("ok"))
        assertEquals(at("09:00", "2026-12-23"), runBlocking { db.taskDao().getById(id) }!!.dueAt)
    }

    @Test fun savingSomethingElseClosesTheQuestion() {
        clientCall(); runBlocking { Repository(db).saveTask(TaskEntity(title = "Client call", dueAt = at("09:00", "2026-12-23"))) }
        val e = ref("client"); move(e)
        call("add_task", "buy milk", "title" to "Buy milk")
        call("update_event", "the task", "event" to e, "start_time" to "15:30")
        assertEquals(1, runBlocking { db.taskDao().observeAll().first() }.count { it.dueAt == at("09:00", "2026-12-23") })
    }

    @Test fun nothingOfAnEventIsKeptInMerusOwnData() {
        clientCall(); move(ref("client"))
        assertTrue(runBlocking { db.taskDao().observeAll().first() }.isEmpty())
        assertFalse(folder.root.walk().filter { it.isFile }.any { "Client call" in it.readText() })
        for (action in listOf("get_today", "brief", "find")) assertFalse(action, call(action, "", "query" to "client").toString().contains("Client call"))
    }

    private fun follow(takesTime: Boolean? = null) {
        phone.calendar(4, "Football", owner = "abc@import.calendar.google.com", access = CalendarContract.Calendars.CAL_ACCESS_READ)
        google.choices.save(google.sources().filter { it.name != "Hidden" }.map { Choice(it.key, it.name, false, takesTime) })
        phone.event(20, 4, "City v Spurs", at("20:00"), at("22:00"))
    }
    private fun remind(lead: Int = 10) = call("update_event", "remind me ten minutes before city v spurs", "event" to ref("spurs"), "remind_before" to lead)

    @Test fun aReminderForAFollowedGameIsKeptByMeru() {
        follow()
        val r = remind()
        assertEquals("City v Spurs, today 8 pm", r.card.line)
        assertEquals("Football · 10 min before, at 7:50 pm", r.card.subs.first().text)
        assertEquals(listOf(20L to 10), kept.state.value.map { it.event to it.lead })
        assertEquals("the phone's calendar isn't written to", 0, phone.writes)
        assertEquals("Undone. No reminder for City v Spurs", undo().card.line)
        assertTrue(kept.state.value.isEmpty())
    }

    @Test fun eachDayOfAFollowedRepeatIsItsOwn() {
        follow()
        phone.event(21, 4, "Training", at("18:00"), at("19:00"), rule = "FREQ=DAILY")
        phone.instances += phone.instances.last() + ("begin" to at("18:00", "2026-12-23")) + ("end" to at("19:00", "2026-12-23"))
        call("update_event", "remind me ten minutes before training", "event" to ref("training"), "remind_before" to 10)
        val days = google.read(at("00:00"), at("23:00", "2026-12-23")).events.filter { it.id == 21L }
        assertEquals(listOf(10, null), days.map { kept.of(it)?.lead })
    }

    @Test fun nothingIsSetWhileNotificationsAreOff() {
        follow(); mayRing = false
        assertEquals("NOT CHANGED", remind().card.kicker)
        assertTrue(kept.state.value.isEmpty())
    }

    @Test fun aFollowedGameLeavesTheTimeFree() {
        follow(takesTime = false)
        val game = call("find_events", "", "words" to "spurs").getJSONArray("events").getJSONObject(0)
        assertFalse(game.getBoolean("takes_up_time")); assertTrue(game.getBoolean("can_remind"))
    }

    @Test fun aCalendarWithSyncOffIsntVouchedFor() {
        phone.calendars.replaceAll { if (it[CalendarContract.Calendars.CALENDAR_DISPLAY_NAME] == "Personal") it + (CalendarContract.Calendars.SYNC_EVENTS to 0) else it }
        val r = call("find_events", "am i free tonight", "from" to "2026-12-22")
        assertEquals("I can’t say for sure. Personal isn’t syncing on this phone.", r.card.line)
        assertFalse(r.toString().contains("example.com"))
    }
}
