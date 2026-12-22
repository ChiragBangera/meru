package com.chiraglabs.meru.calendar

import android.Manifest
import android.app.Application
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.Lead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.time.ZoneId

/** Writing to Google's calendars on the phone: only where it's allowed, only what changed, and never a guess about what happened. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CalendarEditorTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("America/Los_Angeles")
    private val phone = FakeCalendarProvider()
    private lateinit var google: GoogleCalendar
    private lateinit var editor: CalendarEditor

    @Before fun setUp() {
        phone.install()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        google = GoogleCalendar(app, CalendarChoices(folder.root.resolve("calendars.json")), zone)
        editor = CalendarEditor(app, google, zone)
        phone.calendar(1, "Work")
        phone.calendar(2, "Football", access = Calendars.CAL_ACCESS_READ)
        phone.calendar(3, "Personal")
        show("Work", "Football", "Personal")
    }

    private fun show(vararg names: String, busyOnly: Boolean = false) =
        google.choices.save(google.sources().filter { it.name in names }.map { Choice(it.key, it.name, busyOnly) })
    private fun at(time: String) = millis("2026-12-22T$time", zone)
    private fun source(name: String) = google.sources().first { it.name == name }
    private val slides = EventDraft("Prepare slides", at("17:00"), at("17:30"), lead = 10)
    private fun row(saved: Saved) = phone.events.getValue((saved as Saved.Done).id)
    private fun call(): CalEvent = google.read(at("00:00"), at("23:59")).events.first { it.id == 10L }
    private fun clientCall(place: String? = "Room 4") = phone.event(10, 1, "Client call", at("14:00"), at("14:45"), place = place)
    private fun edit(now: EventNow) = EventEdit(now.title, now.place, now.begin, now.end)

    // Where events can go

    @Test fun onlyShownCalendarsThatCanBeChangedTakeEvents() {
        phone.calendar(4, "Hidden"); phone.calendar(5, "Old team", sync = false)
        show("Work", "Football", "Personal", "Old team")
        assertEquals(listOf("Work", "Personal"), editor.places().map { it.name })
    }

    @Test fun noCalendarIsChosenForThePerson() {
        assertNull(editor.target())
        google.choices.aim(source("Personal").key)
        assertEquals("Personal", editor.target()?.name)
        phone.calendars.replaceAll { if (it[Calendars._ID] == 3L) it + (Calendars.CALENDAR_ACCESS_LEVEL to Calendars.CAL_ACCESS_READ) else it }
        assertNull("it can't be changed any more, and another isn't used instead", editor.target())
    }

    // Adding

    @Test fun anEventIsSavedWhereItWasAskedToBe() {
        val row = row(editor.add(source("Personal"), slides))
        assertEquals(3L, row[Events.CALENDAR_ID])
        assertEquals("Prepare slides", row[Events.TITLE])
        assertEquals(at("17:00") to at("17:30"), row[Events.DTSTART] to row[Events.DTEND])
        assertEquals("America/Los_Angeles", row[Events.EVENT_TIMEZONE])
        assertEquals(listOf(10 to Reminders.METHOD_ALERT), phone.reminders.values.map { it[Reminders.MINUTES] to it[Reminders.METHOD] })
    }

    @Test fun anAllDayEventKeepsItsDate() {
        val row = row(editor.add(source("Work"), EventDraft("Winter holidays", utcDay("2026-12-24"), utcDay("2026-12-25"), allDay = true)))
        assertEquals(utcDay("2026-12-24") to utcDay("2026-12-25"), row[Events.DTSTART] to row[Events.DTEND])
        assertEquals("UTC", row[Events.EVENT_TIMEZONE])
        assertEquals(1, row[Events.ALL_DAY])
        assertTrue(phone.reminders.isEmpty())
    }

    @Test fun nothingIsWrittenWithoutTheRightToIt() {
        assertEquals(Saved.Refused(Why.CALENDAR), editor.add(source("Football"), slides))
        shadowOf(app).denyPermissions(Manifest.permission.WRITE_CALENDAR)
        assertEquals(Saved.Refused(Why.ACCESS), editor.add(source("Work"), slides))
        assertEquals(0, phone.writes)
    }

    @Test fun aReminderThatWasntSavedIsSaidAndTriedAgainOnItsOwn() {
        phone.refuse = { it == "insert reminders" }
        val saved = editor.add(source("Work"), slides) as Saved.NoReminder
        phone.refuse = { false }
        assertTrue(editor.remind(saved.id, 10))
        assertTrue("trying twice doesn't ring twice", editor.remind(saved.id, 10))
        assertEquals(1, phone.reminders.size)
        assertEquals(1, phone.events.size)
    }

    @Test fun aLostAnswerIsFoundByLooking() {
        phone.loseAnswer = { it == "insert events" }
        assertTrue(editor.add(source("Work"), slides) is Saved.Done)
        assertEquals(1, phone.events.size)
        assertEquals(1, phone.reminders.size)
    }

    @Test fun whenLookingFailsTooItStaysUnsureUntilItCanLook() {
        phone.loseAnswer = { if (it == "insert events") { phone.blind = true; true } else false }
        val unsure = editor.add(source("Work"), slides) as Saved.Unsure
        assertTrue(editor.look(unsure.trace) is Saved.Unsure)
        phone.blind = false
        assertTrue(editor.look(unsure.trace) is Saved.Done)
        assertEquals("looking never adds", 1, phone.events.size)
        assertEquals(1, phone.reminders.size)
    }

    @Test fun aRefusedEventIsntMistakenForOneJustLikeIt() {
        phone.event(10, 1, "Prepare slides", at("17:00"), at("17:30"))
        phone.refuse = { it == "insert events" }
        assertEquals(Saved.Refused(Why.PHONE), editor.add(source("Work"), slides))
        assertTrue(phone.reminders.isEmpty())
    }

    @Test fun undoRemovesWhatWasAdded() {
        val id = (editor.add(source("Work"), slides) as Saved.Done).id
        assertEquals(Undone.DONE, editor.remove(id, slides))
        assertEquals(1, phone.events.getValue(id)[Events.DELETED])
    }

    @Test fun undoLeavesAnEventSomeoneHasChangedSince() {
        val id = (editor.add(source("Work"), slides) as Saved.Done).id
        phone.events.getValue(id)[Events.DTSTART] = at("16:00")
        assertEquals(Undone.CHANGED, editor.remove(id, slides))
        assertEquals(0, phone.events.getValue(id)[Events.DELETED])
    }

    // Opening

    @Test fun anEventMadeElsewhereCanBeChanged() {
        clientCall()
        val popUp = phone.reminder(10, 10); phone.reminder(10, 1440, Reminders.METHOD_EMAIL)
        val now = editor.open(call())!!
        assertEquals(Hold.NONE, now.hold)
        assertEquals("Room 4", now.place)
        assertEquals(listOf(popUp to true), now.alerts.filter { it.ours }.map { it.id to it.ours })
        assertEquals(2, now.alerts.size)
    }

    @Test fun someEventsAreLeftToGoogleCalendar() {
        fun hold(change: () -> Unit): Hold { phone.events.clear(); phone.instances.clear(); phone.attendees.clear(); clientCall(); change(); return editor.open(call())!!.hold }
        assertEquals(Hold.REPEATS, hold { phone.events.getValue(10)[Events.RRULE] = "FREQ=DAILY" })
        assertEquals("one changed day of a repeat", Hold.REPEATS, hold { phone.events.getValue(10)[Events.ORIGINAL_ID] = 7L })
        assertEquals(Hold.GUESTS, hold { phone.guest(10, "asha@example.com") })
        assertEquals("only you", Hold.NONE, hold { phone.guest(10, "CAL1@example.com") })
        assertEquals(Hold.OTHERS, hold { phone.events.getValue(10)[Events.ORGANIZER] = "boss@example.com" })
        assertEquals(Hold.LONG, hold { phone.instances.clear(); phone.event(10, 1, "Trip", at("08:00"), at("08:00") + 2 * 86_400_000L) })
        assertEquals(Hold.SEE_ONLY, hold { phone.instances.clear(); phone.event(10, 2, "City v Spurs", at("20:00"), at("22:00")) })
    }

    @Test fun peopleAreCountedWithoutYouOrTheRoom() {
        clientCall()
        phone.guest(10, "cal1@example.com"); phone.guest(10, "asha@example.com"); phone.guest(10, "lee@example.com"); phone.guest(10, "room4@example.com", Attendees.TYPE_RESOURCE)
        assertEquals(2, editor.open(call())!!.guests)
    }

    @Test fun aBusyOnlyCalendarIsNeverAskedForMore() {
        clientCall(); show("Work", busyOnly = true)
        phone.asked.clear()
        val now = editor.open(call())!!
        assertEquals(Hold.BUSY, now.hold)
        assertEquals("Busy", now.title)
        assertTrue(phone.asked.none { (_, columns) -> Events.TITLE in columns || Events.EVENT_LOCATION in columns })
    }

    // Changing

    @Test fun onlyWhatChangedIsWritten() {
        clientCall(); val event = call(); val was = editor.open(event)!!
        assertEquals(Saved.Done(10), editor.change(event, was, edit(was).copy(begin = at("15:30"), end = at("16:15"))))
        assertEquals(listOf("update events 10" to setOf(Events.DTSTART, Events.DTEND)), phone.written)
        val row = phone.events.getValue(10)
        assertEquals("Bring the plan", row[Events.DESCRIPTION])
        assertEquals("America/Los_Angeles", row[Events.EVENT_TIMEZONE])
    }

    @Test fun nothingChangedWritesNothing() {
        clientCall(); val event = call(); val was = editor.open(event)!!
        assertEquals(Saved.Done(10), editor.change(event, was, edit(was)))
        assertEquals(0, phone.writes)
    }

    @Test fun onlyTheTappedAlertChanges() {
        clientCall()
        val ten = phone.reminder(10, 10); val thirty = phone.reminder(10, 30); val mail = phone.reminder(10, 1440, Reminders.METHOD_EMAIL)
        val event = call(); val was = editor.open(event)!!
        editor.change(event, was, edit(was).copy(leads = mapOf(ten to 5)))
        assertEquals(mapOf(ten to 5, thirty to 30, mail to 1440), phone.reminders.mapValues { it.value[Reminders.MINUTES] })
        editor.change(event, editor.open(event)!!, edit(was).copy(leads = mapOf(ten to Lead.NONE)))
        assertEquals(setOf(thirty, mail), phone.reminders.keys)
    }

    @Test fun aReminderCanBeAddedToAnEventWithout() {
        clientCall(); val event = call(); val was = editor.open(event)!!
        assertEquals(Saved.Done(10), editor.change(event, was, edit(was).copy(extra = 15)))
        assertEquals(listOf(15), phone.reminders.values.map { it[Reminders.MINUTES] })
        phone.refuse = { it.contains("reminders") }
        val now = editor.open(event)!!
        assertEquals(Saved.NoReminder(10), editor.change(event, now, edit(now).copy(leads = mapOf(now.alerts.single().id to 5))))
    }

    @Test fun aChangeMadeElsewhereComesBackInsteadOfBeingOverwritten() {
        clientCall(); val event = call(); val was = editor.open(event)!!
        phone.events.getValue(10).putAll(mapOf(Events.DTSTART to at("14:30"), Events.DTEND to at("15:30")))
        val changed = editor.change(event, was, edit(was).copy(begin = at("15:30"), end = at("16:15"))) as Saved.Changed
        assertEquals(at("14:30") to at("15:30"), changed.now.begin to changed.now.end)
        assertEquals(0, phone.writes)
        assertEquals("then the person chose theirs", Saved.Done(10), editor.change(event, changed.now, edit(was).copy(begin = at("15:30"), end = at("16:15"))))
    }

    @Test fun aDeletedEventIsntMadeAgain() {
        clientCall(); val event = call(); val was = editor.open(event)!!
        phone.events.getValue(10)[Events.DELETED] = 1
        assertEquals(Saved.Gone, editor.change(event, was, edit(was).copy(title = "Call")))
        assertNull(editor.open(event))
        assertEquals(0, phone.writes)
    }

    @Test fun rightsLostWhileEditingStopTheSave() {
        clientCall(); val event = call(); val was = editor.open(event)!!
        phone.guest(10, "asha@example.com")
        assertEquals(Hold.GUESTS, (editor.change(event, was, edit(was).copy(title = "Call")) as Saved.Held).now.hold)
        assertEquals(0, phone.writes)
    }

    @Test fun aRefusedChangeSaysSo() {
        clientCall(); val event = call(); val was = editor.open(event)!!
        phone.refuse = { true }
        assertEquals(Saved.Refused(Why.PHONE), editor.change(event, was, edit(was).copy(title = "Call")))
        phone.refuse = { false }; phone.loseAnswer = { true }
        assertEquals("it did work, only the answer was lost", Saved.Done(10), editor.change(event, was, edit(was).copy(title = "Call")))
    }

    @Test fun notBeingAbleToLookIsntTheSameAsGone() {
        clientCall(); val event = call(); val was = editor.open(event)!!
        phone.blind = true
        assertEquals(Hold.UNREAD, editor.open(event)?.hold)
        assertEquals(Saved.Refused(Why.PHONE), editor.change(event, was, edit(was).copy(title = "Call")))
        assertEquals(Undone.NO_ANSWER, editor.remove(10, slides))
        assertEquals(0, phone.writes)
    }

    @Test fun myChangeKeepsWhatWasChangedElsewhere() {
        val was = EventNow("Client call", "Room 4", 100, 200, false, listOf(Alert(1, 10, Reminders.METHOD_ALERT), Alert(2, 30, Reminders.METHOD_ALERT)))
        val now = was.copy(title = "Call with Lee", begin = 150, end = 250, alerts = was.alerts.take(1))
        assertEquals("only the place is mine", EventEdit("Call with Lee", "Room 5", 150, 250), EventEdit("Client call", "Room 5", 100, 200).onto(was, now))
        assertEquals("my time wins", 300L to 400L, EventEdit("Client call", "Room 4", 300, 400).onto(was, now).let { it.begin to it.end })
        assertEquals("a reminder that's gone isn't changed", mapOf(1L to 5), EventEdit("Client call", "Room 4", 100, 200, mapOf(1L to 5, 2L to 5)).onto(was, now).leads)
    }

    @Test fun undoPutsAChangeBack() {
        clientCall(); phone.reminder(10, 10); phone.reminder(10, 30)
        val event = call(); val was = editor.open(event)!!
        val (ten, thirty) = was.alerts
        editor.change(event, was, edit(was).copy(title = "Call", begin = at("15:30"), end = at("16:15"), leads = mapOf(ten.id to 5, thirty.id to Lead.NONE)))
        assertEquals(Undone.DONE, editor.putBack(event, was, editor.open(event)!!))
        val back = editor.open(event)!!
        assertEquals(was.copy(alerts = emptyList()), back.copy(alerts = emptyList()))
        assertEquals(listOf(10, 30), back.alerts.map { it.minutes })
    }

    @Test fun undoRemovesAReminderThatWasAdded() {
        clientCall(); val event = call(); val was = editor.open(event)!!
        editor.change(event, was, edit(was).copy(extra = 15))
        assertEquals(Undone.DONE, editor.putBack(event, was, editor.open(event)!!))
        assertTrue(phone.reminders.isEmpty())
    }

    @Test fun undoLeavesWhatSomeoneElseChangedAfterwards() {
        clientCall(); val event = call(); val was = editor.open(event)!!
        editor.change(event, was, edit(was).copy(title = "Call"))
        val saved = editor.open(event)!!
        phone.events.getValue(10)[Events.TITLE] = "Call, moved online"
        assertEquals(Undone.CHANGED, editor.putBack(event, was, saved))
        assertEquals("Call, moved online", phone.events.getValue(10)[Events.TITLE])
    }

    @Test fun aSaveThatCantBeReadBackIsNotCalledUnsaved() {
        clientCall(); val event = call(); val was = editor.open(event)!!
        phone.loseAnswer = { phone.blind = true; false }
        assertEquals(Saved.Refused(Why.UNCLEAR), editor.change(event, was, edit(was).copy(title = "Call")))
    }

    // Three different answers to Undo

    @Test fun guestsNotesOrARepeatAddedSinceKeepAnEventFromUndo() {
        for (change in listOf<(Long) -> Unit>(
            { phone.guest(it, "asha@example.com") }, { phone.events.getValue(it)[Events.DESCRIPTION] = "Bring the plan" }, { phone.events.getValue(it)[Events.RRULE] = "FREQ=WEEKLY" },
        )) {
            val id = (editor.add(source("Work"), slides) as Saved.Done).id
            change(id)
            assertEquals(Undone.CHANGED, editor.remove(id, slides))
            assertEquals(0, phone.events.getValue(id)[Events.DELETED])
            phone.events.remove(id)
        }
    }

    @Test fun anUndoThePhoneDidntAnswerCanBeTriedAgain() {
        val id = (editor.add(source("Work"), slides) as Saved.Done).id
        phone.refuse = { it.startsWith("delete") }
        assertEquals(Undone.NO_ANSWER, editor.remove(id, slides))
        phone.refuse = { false }
        assertEquals(Undone.DONE, editor.remove(id, slides))
        assertEquals("already gone", Undone.GONE, editor.remove(id, slides))
    }

    @Test fun puttingAChangeBackSaysWhatHappened() {
        clientCall()
        val event = call()
        val was = editor.open(event)!!
        assertEquals(Saved.Done(10), editor.change(event, was, edit(was).copy(begin = at("15:30"), end = at("16:15"))))
        val saved = editor.open(event)!!
        phone.blind = true
        assertEquals(Undone.NO_ANSWER, editor.putBack(event, was, saved))
        phone.blind = false
        phone.refuse = { it.startsWith("update") }
        assertEquals(Undone.NO_ANSWER, editor.putBack(event, was, saved))
        phone.refuse = { false }
        phone.events.getValue(10)[Events.DELETED] = 1
        assertEquals(Undone.GONE, editor.putBack(event, was, saved))
    }

    @Test fun aReminderThatDidntComeBackIsFinishedByTheNextUndo() {
        clientCall(); phone.reminder(10, 30)
        val event = call()
        val was = editor.open(event)!!
        editor.change(event, was, edit(was).copy(begin = at("15:30"), end = at("16:15"), leads = mapOf(was.alerts.single().id to Lead.NONE)))
        val saved = editor.open(event)!!
        phone.refuse = { it.startsWith("insert reminders") }
        assertEquals(Undone.NO_ANSWER, editor.putBack(event, was, saved))
        phone.refuse = { false }
        assertEquals(Undone.DONE, editor.putBack(event, was, saved))
        assertEquals(30, editor.open(event)!!.lead)
    }

    // Every year

    @Test fun aYearlyEventIsStoredWithALengthAndNoEnd() {
        val birthday = EventDraft("Sam’s birthday", utcDay("2027-03-03"), utcDay("2027-03-04"), allDay = true, yearly = true)
        val saved = editor.add(source("Personal"), birthday)
        val row = row(saved)
        assertEquals(listOf<Any?>("FREQ=YEARLY", "P1D", null), listOf(row[Events.RRULE], row[Events.DURATION], row[Events.DTEND]))
        assertEquals("found again, not added twice", saved, editor.look(Trace(source("Personal"), birthday, emptySet())))
        assertEquals(Undone.DONE, editor.remove((saved as Saved.Done).id, birthday))
        val call = EventDraft("Yearly call", at("17:00"), at("17:30"), yearly = true)
        assertEquals("P1800S", row(editor.add(source("Work"), call))[Events.DURATION])
    }

    // Turning sync on

    @Test fun turningSyncOnChangesThatOneSettingOfThatOneCalendar() {
        phone.calendar(4, "Family", sync = false); phone.calendar(5, "Other", sync = false); show("Family", "Other")
        assertTrue(editor.startSync(source("Family")))
        assertEquals(listOf("update calendars 4" to setOf(Calendars.SYNC_EVENTS)), phone.written)
        assertTrue(source("Family").syncOn)
        assertFalse(source("Other").syncOn)
        assertEquals(setOf(source("Family").key), google.choices.state.value.waiting.keys)
    }

    @Test fun meruSaysSoWhenThePhoneDidntTurnItOn() {
        phone.calendar(4, "Family", sync = false); show("Family")
        phone.refuse = { true }
        assertFalse(editor.startSync(source("Family")))
        assertTrue(google.choices.state.value.waiting.isEmpty())
    }

    @Test fun syncThatsAlreadyOnIsLeftAlone() {
        assertTrue(editor.startSync(source("Work")))
        assertEquals(0, phone.writes)
        assertTrue(google.choices.state.value.waiting.isEmpty())
    }

    @Test fun turningItOnRemembersThatOldEventsWereThere() {
        phone.calendar(4, "Family", sync = false); show("Family")
        phone.event(20, 4, "Old", at("09:00"), at("10:00"))
        editor.startSync(source("Family"))
        assertTrue(google.choices.state.value.waiting.values.single().had)
    }

    @Test fun withoutTheRightToWriteSyncIsNotTouched() {
        phone.calendar(4, "Family", sync = false); show("Family")
        shadowOf(app).denyPermissions(Manifest.permission.WRITE_CALENDAR)
        assertFalse(editor.startSync(source("Family")))
        assertEquals(0, phone.writes)
    }
}
