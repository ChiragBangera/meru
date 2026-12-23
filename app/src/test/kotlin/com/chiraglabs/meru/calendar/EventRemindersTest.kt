package com.chiraglabs.meru.calendar

import android.Manifest
import android.app.Application
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import androidx.test.core.app.ApplicationProvider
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
import com.chiraglabs.meru.data.Lead
import java.time.ZoneId

/** A reminder Meru keeps for an event it can only see: which event, never what it's called, and it goes where the event goes. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class EventRemindersTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("America/Los_Angeles")
    private val phone = FakeCalendarProvider()
    private lateinit var google: GoogleCalendar
    private val file get() = folder.root.resolve("event_reminders.json")
    private fun at(time: String) = millis("2026-12-26T$time", zone)
    private val eight = millis("2026-12-26T20:00", zone)
    private val r by lazy { EventReminder(google.sources().single().key, 10, eight, eight, 10) }

    @Before fun setUp() {
        phone.install()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        google = GoogleCalendar(app, CalendarChoices(folder.root.resolve("calendars.json")), zone)
        phone.calendar(1, "Football", owner = "abc@import.calendar.google.com", access = Calendars.CAL_ACCESS_READ)
        show()
        game()
    }

    private fun show(busyOnly: Boolean = false) = google.choices.save(google.sources().map { Choice(it.key, it.name, busyOnly) })
    private fun game(from: String = "20:00", to: String = "22:00", id: Long = 10, title: String = "City v Spurs", rule: String? = null) = phone.event(id, 1, title, at(from), at(to), rule = rule)
    private fun remove(id: Long) { phone.events.remove(id); phone.instances.removeAll { it[Instances.EVENT_ID] == id } }
    private fun found() = google.find(r)
    private fun next(now: String, reminder: EventReminder = r) = next(reminder, google.find(reminder), at(now))

    /** Only one of two identical events is shown, so it answers for a reminder that is on the other. */
    @Test fun aReminderOnTheOneLeftOutIsSeenAndTakenAwayOnTheOneShown() {
        val kept = EventReminders(file)
        fun shown() = google.read(eight, eight + 1).events.single()
        kept.set(shown(), 10)
        game(id = 11)
        assertEquals(11L, shown().id)
        assertEquals(10, kept.of(shown())?.lead)
        kept.set(shown(), 30)
        assertEquals("one, not two", listOf(30), kept.state.value.map { it.lead })
        assertEquals("it goes on with the one shown", 11L, kept.state.value.single().event)
        kept.set(shown(), Lead.NONE)
        assertTrue(kept.state.value.isEmpty())
    }

    /** After the phone's calendar was cleared every event has a new number. */
    @Test fun twoIdenticalEventsWithNewNumbersAreNotTakenForDeleted() {
        remove(10); game(id = 20); game(id = 21)
        assertEquals(21L, (found() as Found.At).event)
    }

    // What to do at a moment

    @Test fun itWaitsAndRingsAtItsTime() {
        assertEquals(Step.Wait(r, at("19:50")), next("12:00"))
        assertEquals(Step.Ring(News.Starts("City v Spurs", eight, null)), next("19:50"))
        assertEquals("a little late is still on time", Step.Ring(News.Starts("City v Spurs", eight, null)), next(r.copy(lead = 0), found(), eight + 20_000))
    }

    @Test fun itMovesWithTheGame() {
        remove(10); game("21:00", "23:00")
        assertEquals(Step.Wait(r.copy(seen = at("21:00")), at("20:50")), next("19:50"))
        assertEquals(Step.Ring(News.Starts("City v Spurs", at("21:00"), was = eight)), next("20:50"))
    }

    @Test fun movedCloserThanTheReminderItRingsAtOnce() {
        remove(10); game("18:05", "20:05")
        assertEquals(Step.Ring(News.Starts("City v Spurs", at("18:05"), was = eight)), next("18:00"))
    }

    @Test fun movedAndAlreadyStartedItSaysSo() {
        remove(10); game("19:30", "21:30")
        assertEquals(Step.Ring(News.Started("City v Spurs", at("19:30"), was = eight)), next("19:40"))
        remove(10); game("13:00", "15:00")
        assertEquals("over, but nobody told them", Step.Ring(News.Started("City v Spurs", at("13:00"), was = eight)), next("19:00"))
        assertEquals(Step.Drop, next("20:01"))
    }

    @Test fun afterThePhoneWasOffItRingsLateOnlyWhileTheGameIsOn() {
        assertEquals(Step.Ring(News.Started("City v Spurs", eight, null)), next("21:00"))
        assertEquals(Step.Drop, next("22:00"))
    }

    @Test fun aGameThatsGoneIsSaidWhenItWouldHaveRung() {
        remove(10)
        assertEquals(Step.Wait(r, at("19:50")), next("12:00"))
        assertEquals(Step.Ring(News.Gone(eight)), next("19:50"))
        assertEquals(Step.Drop, next("21:00"))
    }

    @Test fun cancelledIsGoneEvenWithAnotherGameAtThatTime() {
        phone.events.getValue(10)[Events.STATUS] = Events.STATUS_CANCELED
        phone.instances.clear()
        game(id = 77, title = "Another game")
        assertEquals(Found.Gone, found())
    }

    @Test fun anEventGoogleRenumberedIsFoundByItsStart() {
        remove(10); game(id = 77)
        assertEquals(Step.Wait(r.copy(event = 77), at("19:50")), next("12:00"))
        game(id = 78, title = "Another game")
        assertEquals("which of two it is can't be told", Found.Gone, found())
    }

    @Test fun whenThePhoneCantSayItStillRingsWithoutAName() {
        phone.blind = true; phone.failing += 1
        assertEquals(Step.Wait(r, at("19:50")), next("12:00"))
        assertEquals(Step.Ring(News.Starts(null, eight, null)), next("19:50"))
        phone.blind = false; phone.failing.clear()
        shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
        assertEquals(Step.Ring(News.Starts(null, eight, null)), next(r, google.find(r), at("19:50")))
        assertEquals(Step.Ring(News.Started(null, eight, null)), next(r, google.find(r), at("20:30")))
        assertEquals(Step.Drop, next(r, google.find(r), at("21:00")))
    }

    @Test fun withSyncOffAMissingGameIsntCalledGone() {
        // Android drops a calendar's events when its sync is turned off, and brings them back later.
        remove(10)
        phone.calendars.replaceAll { it + (Calendars.SYNC_EVENTS to 0) }
        assertEquals(Found.Unread, found())
        phone.calendars.replaceAll { it + (Calendars.SYNC_EVENTS to 1) }
        google.choices.await(r.calendar, had = false, now = System.currentTimeMillis())
        assertEquals("on its way", Found.Unread, found())
        google.choices.arrived(r.calendar)
        assertEquals(Found.Gone, found())
    }

    @Test fun aCalendarShownAsBusyGivesNoNameAndIsntAskedForOne() {
        show(busyOnly = true)
        phone.asked.clear()
        assertEquals(Step.Ring(News.Starts(null, eight, null)), next("19:50"))
        assertFalse(phone.asked.any { Events.TITLE in it.second })
    }

    // One of a repeating session

    private val nextWeek = millis("2027-01-02T20:00", zone)
    private fun weekly() {
        remove(10)
        phone.event(10, 1, "Training", eight, eight + 3_600_000, rule = "FREQ=WEEKLY")
        phone.instances += phone.instances.single() + (Instances.BEGIN to nextWeek) + (Instances.END to nextWeek + 3_600_000)
    }

    @Test fun aRepeatingEventIsTheDayItWasSetFor() {
        weekly()
        val second = r.copy(set = nextWeek, seen = nextWeek)
        assertEquals(Found.At(10, nextWeek, nextWeek + 3_600_000, "Training"), google.find(second))
    }

    @Test fun onlyTheDayThatMovedMoves() {
        weekly()
        val later = nextWeek + 2 * 3_600_000
        phone.instances.removeAll { it[Instances.BEGIN] == nextWeek }
        phone.event(55, 1, "Training", later, later + 3_600_000)
        phone.events.getValue(55).putAll(mapOf(Events.ORIGINAL_ID to 10L, Events.ORIGINAL_INSTANCE_TIME to nextWeek))
        assertEquals(Found.At(55, later, later + 3_600_000, "Training"), google.find(r.copy(set = nextWeek, seen = nextWeek)))
        assertEquals(Found.At(10, eight, eight + 3_600_000, "Training"), google.find(r))
    }

    @Test fun onlyTheDayThatWasCancelledIsGone() {
        weekly()
        phone.instances.removeAll { it[Instances.BEGIN] == nextWeek }
        phone.events[55] = mutableMapOf(
            Events._ID to 55L, Events.CALENDAR_ID to 1L, Events.DELETED to 0, Events.DTSTART to nextWeek, Events.STATUS to Events.STATUS_CANCELED,
            Events.ORIGINAL_ID to 10L, Events.ORIGINAL_INSTANCE_TIME to nextWeek,
        )
        assertEquals(Found.Gone, google.find(r.copy(set = nextWeek, seen = nextWeek)))
        assertEquals(Found.At(10, eight, eight + 3_600_000, "Training"), google.find(r))
    }

    // What's kept

    @Test fun onlyWhichEventAndWhenIsKept() {
        EventReminders(file).put(r)
        assertEquals(listOf(r), EventReminders(file).state.value)
        assertFalse(file.readText().contains("City"))
    }

    @Test fun anEventHasOneReminder() {
        val kept = EventReminders(file)
        val event = google.read(at("00:00"), at("23:59")).events.single()
        assertNull(kept.of(event))
        kept.set(event, 10); kept.set(event, 30)
        assertEquals(30, kept.of(event)?.lead)
        assertEquals(1, kept.state.value.size)
        kept.set(event, com.chiraglabs.meru.data.Lead.NONE)
        assertTrue(kept.state.value.isEmpty())
    }

    @Test fun eachDayOfARepeatingEventHasItsOwn() {
        weekly()
        val kept = EventReminders(file)
        val (first, second) = google.read(at("00:00"), nextWeek + 1).events
        kept.set(first, 10)
        assertNull(kept.of(second))
        kept.set(second, 5)
        assertEquals(listOf(10, 5), listOf(first, second).map { kept.of(it)?.lead })
    }

    @Test fun soDoesEachDayOfOneRepeatedOnListedDates() {
        weekly()
        phone.instances.replaceAll { it + (Instances.RRULE to null) + (Instances.RDATE to "20270103T040000Z") }
        val kept = EventReminders(file)
        val (first, second) = google.read(at("00:00"), nextWeek + 1).events
        kept.set(first, 10)
        assertNull(kept.of(second))
    }

    @Test fun changingHowLongBeforeKeepsTheTimeItWasSetFor() {
        val kept = EventReminders(file)
        kept.put(r.copy(set = at("19:00")))
        kept.set(google.read(at("00:00"), at("23:59")).events.single(), 30)
        assertEquals(r.copy(set = at("19:00"), lead = 30), kept.state.value.single())
    }

    @Test fun hidingACalendarEndsItsReminders() {
        val kept = EventReminders(file)
        kept.put(r); kept.put(r.copy(calendar = "other", event = 3))
        assertEquals(mapOf(r.calendar to 1, "other" to 1), kept.counts())
        kept.keepOnly(setOf("other"))
        assertEquals(listOf("other"), kept.state.value.map { it.calendar })
    }

    @Test fun aDamagedFileMeansNoReminders() {
        file.writeText("[{\"calendar\":")
        assertTrue(EventReminders(file).state.value.isEmpty())
    }
}
