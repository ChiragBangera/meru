package com.chiraglabs.meru.calendar

import android.Manifest
import android.app.Application
import android.provider.CalendarContract
import androidx.test.core.app.ApplicationProvider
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
import java.time.LocalDate
import java.time.ZoneId

/** Reading Google's calendars from the phone: which ones, what comes back, and what is said when it can't. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class GoogleCalendarTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("America/Los_Angeles")
    private val phone = FakeCalendarProvider()
    private lateinit var choices: CalendarChoices
    private lateinit var google: GoogleCalendar

    @Before fun setUp() {
        phone.install()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        choices = CalendarChoices(folder.root.resolve("calendars.json"))
        google = GoogleCalendar(app, choices, zone)
    }

    private fun choose(vararg names: String, busyOnly: Boolean = false) =
        choices.save(google.sources().filter { it.name in names }.map { Choice(it.key, it.name, busyOnly) })

    private fun read(date: String) = LocalDate.parse(date).let { d ->
        google.read(d.atStartOfDay(zone).toInstant().toEpochMilli(), d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
    }

    @Test fun onlyGoogleCalendarsAreOffered() {
        phone.calendar(1, "Phone only", type = "LOCAL")
        phone.calendar(2, "Company", type = "com.microsoft.exchange")
        phone.calendar(3, "Personal")
        assertEquals(listOf("Personal"), google.sources().map { it.name })
    }

    @Test fun twoCalendarsWithOneNameStayApart() {
        phone.calendar(1, "Personal", account = "sam@example.com", owner = "sam@example.com")
        phone.calendar(2, "Personal", account = "work@example.com", owner = "work@example.com")
        val (first, second) = google.sources()
        assertFalse(first.key == second.key)
        choices.save(listOf(Choice(second.key, second.name, false)))
        phone.event(10, 1, "Mine", millis("2026-12-22T09:00", zone), millis("2026-12-22T10:00", zone))
        phone.event(11, 2, "Theirs", millis("2026-12-22T09:00", zone), millis("2026-12-22T10:00", zone))
        assertEquals(listOf("Theirs"), read("2026-12-22").events.map { it.title })
    }

    @Test fun readOnlyAndNotSyncedAreSaid() {
        phone.calendar(1, "Race", access = CalendarContract.Calendars.CAL_ACCESS_READ)
        phone.calendar(2, "Team", access = CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR, sync = false)
        val (race, team) = google.sources()
        assertFalse(race.canEdit); assertTrue(race.syncOn)
        assertTrue(team.canEdit); assertFalse(team.syncOn)
    }

    @Test fun aChoiceStillMeansTheSameCalendarWhenAndroidRenumbersIt() {
        phone.calendar(1, "Personal", owner = "sam@example.com")
        choose("Personal")
        phone.calendars.clear()
        phone.calendar(1, "Holidays", owner = "holidays@example.com")
        phone.calendar(9, "Personal", owner = "sam@example.com")
        phone.event(10, 9, "Dentist", millis("2026-12-22T09:00", zone), millis("2026-12-22T10:00", zone))
        phone.event(11, 1, "Boxing Day", millis("2026-12-22T09:00", zone), millis("2026-12-22T10:00", zone))
        assertEquals(listOf("Dentist"), read("2026-12-22").events.map { it.title })
    }

    @Test fun nothingIsReadBeforeACalendarIsChosen() {
        phone.calendar(1, "Personal")
        val read = read("2026-12-22")
        assertEquals(Access.NONE, read.access)
        assertTrue(phone.asked.isEmpty())
    }

    @Test fun nothingIsReadWithoutAndroidsPermission() {
        phone.calendar(1, "Personal")
        choose("Personal")
        phone.asked.clear()
        shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
        val read = read("2026-12-22")
        assertEquals(Access.OFF, read.access)
        assertFalse(read.complete)
        assertTrue(read.events.isEmpty())
        assertTrue(google.sources().isEmpty())
        assertTrue(phone.asked.isEmpty())
    }

    @Test fun anEventAlreadyRunningIsRead() {
        phone.calendar(1, "Personal"); choose("Personal")
        phone.event(10, 1, "Night train", millis("2026-12-21T22:00", zone), millis("2026-12-22T06:00", zone))
        assertEquals(listOf("Night train"), read("2026-12-22").events.map { it.title })
    }

    @Test fun theEndIsNotPartOfTheEvent() {
        phone.calendar(1, "Personal"); choose("Personal")
        phone.event(10, 1, "Late call", millis("2026-12-21T23:00", zone), millis("2026-12-22T00:00", zone))
        phone.event(11, 1, "Tomorrow", millis("2026-12-23T00:00", zone), millis("2026-12-23T01:00", zone))
        assertTrue(read("2026-12-22").events.isEmpty())
    }

    @Test fun anAllDayEventKeepsItsOwnDatesBehindUtc() {
        phone.calendar(1, "Personal"); choose("Personal")
        phone.event(10, 1, "Trip", utcDay("2026-12-22"), utcDay("2026-12-24"), allDay = true)
        assertTrue(read("2026-12-21").events.isEmpty())
        val trip = read("2026-12-22").events.single()
        assertEquals(LocalDate.parse("2026-12-22"), trip.firstDate(zone))
        assertEquals(LocalDate.parse("2026-12-23"), trip.lastDate(zone))
        assertEquals(1, read("2026-12-23").events.size)
        assertTrue(read("2026-12-24").events.isEmpty())
    }

    @Test fun anAllDayEventKeepsItsOwnDatesAheadOfUtc() {
        val india = ZoneId.of("Asia/Kolkata")
        google = GoogleCalendar(app, choices, india)
        phone.calendar(1, "Personal"); choose("Personal")
        phone.event(10, 1, "Trip", utcDay("2026-12-22"), utcDay("2026-12-23"), allDay = true)
        fun on(date: String) = LocalDate.parse(date).let {
            google.read(it.atStartOfDay(india).toInstant().toEpochMilli(), it.plusDays(1).atStartOfDay(india).toInstant().toEpochMilli()).events.size
        }
        assertEquals(listOf(0, 1, 0), listOf("2026-12-21", "2026-12-22", "2026-12-23").map(::on))
    }

    @Test fun cancelledAndDeclinedOccurrencesAreLeftOut() {
        phone.calendar(1, "Work"); choose("Work")
        val nine = millis("2026-12-22T09:00", zone); val ten = millis("2026-12-22T10:00", zone)
        phone.event(10, 1, "Off", nine, ten, status = CalendarContract.Instances.STATUS_CANCELED)
        phone.event(11, 1, "Not going", nine, ten, attending = CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED)
        phone.event(12, 1, "Going", nine, ten, attending = CalendarContract.Attendees.ATTENDEE_STATUS_ACCEPTED)
        phone.event(13, 1, "No status", nine, ten, status = null)
        assertEquals(listOf("Going", "No status"), read("2026-12-22").events.map { it.title })
    }

    /**
     * 23 Dec 2026, on a phone: Google still sent an old repeating meeting its own app no longer showed, so
     * each day had it twice. The one set up last is kept: that is the one Google shows.
     */
    @Test fun twoIdenticalEventsOfOneCalendarAreReadOnce() {
        phone.calendar(1, "Work"); choose("Work")
        val nine = millis("2026-12-22T09:00", zone); val ten = millis("2026-12-22T10:00", zone)
        phone.event(10, 1, "Stand-up", nine, ten, rule = "FREQ=DAILY", since = millis("2026-09-01T09:00", zone))
        phone.event(11, 1, " stand-UP ", nine, ten, rule = "FREQ=WEEKLY", since = millis("2024-09-01T09:00", zone))
        assertEquals(listOf(10L), read("2026-12-22").events.map { it.id })
    }

    @Test fun anIdenticalEventAddedLaterIsTheOneKept() {
        phone.calendar(1, "Work"); choose("Work")
        val nine = millis("2026-12-22T09:00", zone); val ten = millis("2026-12-22T10:00", zone)
        phone.event(9, 1, "Gym", nine, ten)
        phone.event(10, 1, "Gym", nine, ten)
        assertEquals(listOf(10L), read("2026-12-22").events.map { it.id })
    }

    @Test fun anIdenticalDayIsReadOnceToo() {
        phone.calendar(1, "Work"); choose("Work")
        phone.event(10, 1, "Trip", utcDay("2026-12-22"), utcDay("2026-12-24"), allDay = true)
        phone.event(11, 1, "Trip", utcDay("2026-12-22"), utcDay("2026-12-24"), allDay = true)
        assertEquals(1, read("2026-12-23").events.size)
    }

    @Test fun eventsThatDifferInAnyWayAllStay() {
        phone.calendar(1, "Work"); phone.calendar(2, "Personal"); choose("Work", "Personal")
        val nine = millis("2026-12-22T09:00", zone); val ten = millis("2026-12-22T10:00", zone); val half = 1_800_000L
        phone.event(10, 1, "Practice", nine, ten, place = "Pitch 1")
        phone.event(11, 1, "Practice", nine, ten, place = "Pitch 2")
        phone.event(12, 1, "Practice", nine, ten + half, place = "Pitch 1")
        phone.event(13, 1, "Practice", nine - half, ten, place = "Pitch 1")
        phone.event(14, 1, "Practice 2", nine, ten, place = "Pitch 1")
        phone.event(15, 2, "Practice", nine, ten, place = "Pitch 1")
        phone.event(16, 1, null, nine, ten)
        phone.event(17, 1, " ", nine, ten)
        assertEquals((10L..17L).toList(), read("2026-12-22").events.map { it.id }.sorted())
    }

    @Test fun whereOnlyBusyIsReadNothingIsTakenForTheSame() {
        phone.calendar(1, "Work"); choose("Work", busyOnly = true)
        val nine = millis("2026-12-22T09:00", zone); val ten = millis("2026-12-22T10:00", zone)
        phone.event(10, 1, "Review", nine, ten); phone.event(11, 1, "Lunch", nine, ten)
        assertEquals(2, read("2026-12-22").events.size)
    }

    @Test fun ofTwoIdenticalEventsTheOneThatTakesTheTimeIsKept() {
        phone.calendar(1, "Work"); choose("Work")
        val nine = millis("2026-12-22T09:00", zone); val ten = millis("2026-12-22T10:00", zone)
        phone.event(10, 1, "Review", nine, ten)
        phone.event(11, 1, "Review", nine, ten, availability = CalendarContract.Instances.AVAILABILITY_FREE)
        assertEquals(listOf(false), read("2026-12-22").events.map { it.free })
    }

    /** A changed day is an event of its own to Android, and begins that very day. What counts is the series it's from. */
    @Test fun aChangedDayOfTheOlderOneIsNotTakenForNewer() {
        phone.calendar(1, "Work"); choose("Work")
        val nine = millis("2026-12-22T09:00", zone); val ten = millis("2026-12-22T10:00", zone); val day = 86_400_000L
        phone.event(10, 1, "Stand-up", nine, ten, rule = "FREQ=DAILY", since = millis("2026-09-01T09:00", zone))
        phone.event(11, 1, "Stand-up", nine - day, ten - day, rule = "FREQ=DAILY", since = millis("2024-09-01T09:00", zone))
        phone.event(12, 1, "Stand-up", nine, ten, original = 11)
        assertEquals(listOf(10L), read("2026-12-22").events.map { it.id })
    }

    /** Moving one of two: the other stays behind, so it counts for what the new time overlaps. */
    @Test fun withoutTheOneThatMovesItsTwinIsThere() {
        phone.calendar(1, "Work"); choose("Work")
        val nine = millis("2026-12-22T09:00", zone); val ten = millis("2026-12-22T10:00", zone)
        phone.event(10, 1, "Gym", nine, ten); phone.event(11, 1, "Gym", nine, ten)
        val shown = read("2026-12-22").events.single()
        assertEquals(listOf(10L), google.read(nine, ten, without = shown).events.map { it.id })
    }

    /** The one left out can still be told from a deleted one. */
    @Test fun theOneLeftOutIsStillFoundByItsNumber() {
        phone.calendar(1, "Work"); choose("Work")
        val nine = millis("2026-12-22T09:00", zone); val ten = millis("2026-12-22T10:00", zone)
        phone.event(9, 1, "Gym", nine, ten)
        val first = read("2026-12-22").events.single()
        phone.event(10, 1, "Gym", nine, ten)
        assertEquals(listOf(10L), read("2026-12-22").events.map { it.id })
        assertTrue(google.stillThere(first))
    }

    @Test fun oneRepeatingEventHasAKeyForEachTimeItHappens() {
        phone.calendar(1, "Work"); phone.calendar(2, "Personal"); choose("Work", "Personal")
        val nine = millis("2026-12-22T09:00", zone); val two = millis("2026-12-22T14:00", zone); val hour = 3_600_000L
        phone.event(10, 1, "Round", nine, nine + hour)
        phone.event(10, 1, "Round", two, two + hour)
        phone.event(11, 2, "Round", nine, nine + hour)
        assertEquals(3, read("2026-12-22").events.map { it.key }.toSet().size)
    }

    @Test fun onlyBusyNeverAsksForTheTitleOrThePlace() {
        phone.calendar(1, "Work"); choose("Work", busyOnly = true)
        phone.event(10, 1, "Salary review", millis("2026-12-22T09:00", zone), millis("2026-12-22T10:00", zone), place = "Room 4")
        phone.asked.clear()
        val event = read("2026-12-22").events.single()
        assertEquals("Busy", event.title)
        assertEquals("", event.place)
        val columns = phone.asked.filter { it.first.startsWith("/instances") }.flatMap { it.second }
        assertFalse(CalendarContract.Instances.TITLE in columns)
        assertFalse(CalendarContract.Instances.EVENT_LOCATION in columns)
    }

    @Test fun anEventWithoutATitleSaysSo() {
        phone.calendar(1, "Work"); choose("Work")
        phone.event(10, 1, null, millis("2026-12-22T09:00", zone), millis("2026-12-22T10:00", zone))
        assertEquals("(No title)", read("2026-12-22").events.single().title)
    }

    @Test fun aCalendarSharedAsBusyOnlySaysBusy() {
        phone.calendar(1, "Boss", access = CalendarContract.Calendars.CAL_ACCESS_FREEBUSY); choose("Boss")
        phone.event(10, 1, null, millis("2026-12-22T09:00", zone), millis("2026-12-22T10:00", zone))
        assertEquals("Busy", read("2026-12-22").events.single().title)
    }

    @Test fun anEventMarkedFreeDoesNotTakeTheTime() {
        phone.calendar(1, "Work"); choose("Work")
        phone.event(10, 1, "FYI", millis("2026-12-22T09:00", zone), millis("2026-12-22T10:00", zone), availability = CalendarContract.Instances.AVAILABILITY_FREE)
        assertTrue(read("2026-12-22").events.single().free)
    }

    @Test fun oneCalendarFailingIsNamedAndTheRestStillShow() {
        phone.calendar(1, "Work"); phone.calendar(2, "Personal"); choose("Work", "Personal")
        phone.failing += 1
        phone.event(10, 2, "Dentist", millis("2026-12-22T09:00", zone), millis("2026-12-22T10:00", zone))
        val read = read("2026-12-22")
        assertEquals(listOf("Dentist"), read.events.map { it.title })
        assertEquals(listOf("Work"), read.missing)
        assertFalse(read.gone)
        assertFalse(read.complete)
    }

    @Test fun aChosenCalendarNoLongerOnThePhoneIsNamedToo() {
        phone.calendar(1, "Work"); phone.calendar(2, "Personal"); choose("Work", "Personal")
        phone.calendars.removeAt(0)
        val read = read("2026-12-22")
        assertEquals(listOf("Work"), read.missing)
        assertTrue(read.gone)
    }

    @Test fun anEventIsLookedUpAgainBeforeItOpens() {
        phone.calendar(1, "Work"); choose("Work")
        phone.event(10, 1, "Review", millis("2026-12-22T09:00", zone), millis("2026-12-22T10:00", zone))
        val event = read("2026-12-22").events.single()
        assertTrue(google.stillThere(event))
        phone.instances.clear()
        assertFalse(google.stillThere(event))
    }

    @Test fun readingNeverWrites() {
        phone.calendar(1, "Work"); choose("Work")
        phone.event(10, 1, "Review", millis("2026-12-22T09:00", zone), millis("2026-12-22T10:00", zone))
        google.stillThere(read("2026-12-22").events.single())
        assertEquals(0, phone.writes)
    }

    private fun chooseRaces(takesTime: Boolean? = null, busyOnly: Boolean = false) =
        choices.save(google.sources().map { Choice(it.key, it.name, busyOnly, takesTime.takeIf { _ -> it.followed }) })

    @Test fun aCalendarThatFollowsALinkIsKnownByItsAddress() {
        phone.calendar(1, "Football", owner = "abc@import.calendar.google.com", access = CalendarContract.Calendars.CAL_ACCESS_READ)
        phone.calendar(2, "Holidays", owner = "en.usa#holiday@group.v.calendar.google.com", access = CalendarContract.Calendars.CAL_ACCESS_READ)
        phone.calendar(3, "Odd", owner = "import.calendar.google.com@example.com")
        assertEquals(listOf(true, false, false), google.sources().map { it.followed })
    }

    @Test fun aRaceLeavesTheTimeFreeUnlessYouSayItTakesIt() {
        phone.calendar(1, "Football", owner = "abc@import.calendar.google.com"); phone.calendar(2, "Work")
        phone.event(10, 1, "City v Spurs", millis("2026-12-22T20:00", zone), millis("2026-12-22T22:00", zone))
        phone.event(11, 2, "Call", millis("2026-12-22T21:00", zone), millis("2026-12-22T22:00", zone))
        chooseRaces()
        assertEquals(listOf(true, false), read("2026-12-22").events.map { it.free })
        chooseRaces(takesTime = true)
        assertEquals(listOf(false, false), read("2026-12-22").events.map { it.free })
    }

    @Test fun anyCalendarCanLeaveTheTimeFree() {
        phone.calendar(1, "Work")
        choices.save(google.sources().map { Choice(it.key, it.name, false, takesTime = false) })
        phone.event(10, 1, "Call", millis("2026-12-22T21:00", zone), millis("2026-12-22T22:00", zone))
        assertTrue(read("2026-12-22").events.single().free)
    }

    @Test fun onlyAnUnreadCalendarThatTakesTimeMakesFreeTimeAGuess() {
        phone.calendar(1, "Football", owner = "abc@import.calendar.google.com"); phone.calendar(2, "Work")
        chooseRaces()
        phone.failing += 1
        assertEquals(listOf("Football"), read("2026-12-22").missing)
        assertTrue(read("2026-12-22").complete)
        phone.failing += 2
        assertFalse(read("2026-12-22").complete)
    }

    // Whether what's on the phone is up to date

    private var clock = 1_000_000L
    private fun waiting(name: String, had: Boolean = false) {
        google = GoogleCalendar(app, choices, zone) { clock }
        choices.await(google.sources().first { it.name == name }.key, had, clock)
    }
    private fun asleep() = read("2026-12-22").asleep.map { it.name to it.state }

    @Test fun aCalendarThatIsntSyncingIsNeverTakenForReadInFull() {
        phone.calendar(1, "Family", sync = false); phone.calendar(2, "Work"); choose("Family", "Work")
        phone.event(10, 1, "Left over", millis("2026-12-22T09:00", zone), millis("2026-12-22T10:00", zone))
        val read = read("2026-12-22")
        assertEquals(listOf("Family" to Sleep.OFF), asleep())
        assertEquals("what's still there shows", listOf("Left over"), read.events.map { it.title })
        assertTrue(read.missing.isEmpty())
        assertFalse(read.complete)
    }

    @Test fun oneThatLeavesTheTimeFreeDoesntHideFreeTime() {
        phone.calendar(1, "Football", owner = "abc@import.calendar.google.com", sync = false); choose("Football")
        assertEquals(listOf("Football" to Sleep.OFF), asleep())
        assertTrue(read("2026-12-22").complete)
    }

    @Test fun thePhonesOwnSwitchHoldsForEveryCalendar() {
        phone.calendar(1, "Family", sync = false); phone.calendar(2, "Work"); choose("Family", "Work")
        android.content.ContentResolver.setMasterSyncAutomatically(false)
        try { assertEquals(listOf("Family" to Sleep.PHONE, "Work" to Sleep.PHONE), asleep()) } finally { android.content.ContentResolver.setMasterSyncAutomatically(true) }
        assertEquals(listOf("Family" to Sleep.OFF), asleep())
    }

    @Test fun afterTurningItOnMeruWaitsForTheFirstEvent() {
        phone.calendar(1, "Family"); choose("Family"); waiting("Family")
        assertEquals(listOf("Family" to Sleep.COMING), asleep())
        assertFalse(read("2026-12-22").complete)
        assertEquals("looks again when it's been long enough", clock + 120_000, read("2026-12-22").again)
        // A restart in between forgets nothing.
        choices = CalendarChoices(folder.root.resolve("calendars.json")); google = GoogleCalendar(app, choices, zone) { clock }
        clock += 119_000
        assertEquals(listOf("Family" to Sleep.COMING), asleep())
        clock += 1_000
        assertEquals(listOf("Family" to Sleep.NOTHING), asleep())
        assertEquals(null, read("2026-12-22").again)
        // On any day, not only the one that's shown.
        phone.event(10, 1, "Dinner", millis("2027-03-01T09:00", zone), millis("2027-03-01T10:00", zone))
        assertTrue(asleep().isEmpty())
        assertTrue(choices.state.value.waiting.isEmpty())
        assertTrue(read("2026-12-22").complete)
    }

    @Test fun eventsFromBeforeSayNothingAboutTheNewOnes() {
        phone.calendar(1, "Family"); choose("Family")
        phone.event(10, 1, "Old", millis("2026-11-01T09:00", zone), millis("2026-11-01T10:00", zone))
        waiting("Family", had = true)
        assertEquals(listOf("Family" to Sleep.COMING), asleep())
        clock += 120_000
        assertTrue("then there's nothing more to go by", asleep().isEmpty())
    }

    @Test fun closingTheNoticeEndsTheWait() {
        phone.calendar(1, "Family"); choose("Family"); waiting("Family")
        clock += 500_000
        choices.arrived(google.sources().single().key)
        assertTrue(asleep().isEmpty())
    }

    @Test fun howFarACalendarGoesIsItsLastEventInTheNextYear() {
        clock = millis("2026-12-22T09:00", zone); google = GoogleCalendar(app, choices, zone) { clock }
        phone.calendar(1, "Football")
        val football = google.sources().single()
        assertEquals(Coverage.Nothing, google.coverage(football))
        phone.event(9, 1, "Last season", millis("2026-05-20T15:00", zone), millis("2026-05-20T17:00", zone))
        assertEquals(Coverage.Nothing, google.coverage(football))
        phone.event(10, 1, "City v Spurs", millis("2026-12-26T20:00", zone), millis("2026-12-26T22:00", zone))
        phone.event(11, 1, "Final", millis("2027-05-24T15:00", zone), millis("2027-05-24T17:00", zone))
        phone.asked.clear()
        assertEquals(Coverage.Until(LocalDate.parse("2027-05-24")), google.coverage(football))
        assertFalse("no names are read for it", phone.asked.any { CalendarContract.Instances.TITLE in it.second })
        phone.failing += 1
        assertEquals(null, google.coverage(football))
    }

    @Test fun aCalendarThatIsntUpToDateSaysNothingAboutHowFarItGoes() {
        phone.calendar(1, "Football", sync = false); choose("Football")
        assertEquals(null, google.coverage(google.sources().single()))
        phone.calendars.clear(); phone.calendar(1, "Football"); waiting("Football")
        assertEquals(null, google.coverage(google.sources().single()))
    }

    // ------------------------------------------------------------ a new calendar

    @Test fun onlyWhatWasNotHereBeforeIsNew() {
        phone.calendar(1, "Work"); phone.calendar(2, "Moon phases")
        assertEquals(emptyList<String>(), google.news(0).map { it.name })
        choices.expect("Tides", google.sources().map { it.key }.toSet(), 0)
        assertTrue(google.news(1).isEmpty())
        phone.calendar(3, "Tides"); phone.calendar(4, "Holidays")
        assertEquals(listOf("Tides", "Holidays"), google.news(1).map { it.name })
        assertTrue("a week later nobody is waiting", google.news(8 * 86_400_000L).isEmpty())
        choose("Tides")
        assertTrue(google.news(1).isEmpty())
    }

    @Test fun aCalendarNamedByItsLinkShowsItsSite() {
        phone.calendar(1, "https://council.example/feeds/9f8b7c6d5e4f3a2b1c0d.ics"); phone.calendar(2, "Work")
        val (council, work) = google.sources()
        assertEquals("council.example", council.name)
        assertTrue(council.nameless); assertFalse(work.nameless)
    }

    private fun soon(title: String, at: String, allDay: Boolean = false) =
        FeedEvent(title, millis(at, if (allDay) java.time.ZoneOffset.UTC else zone), millis(at, if (allDay) java.time.ZoneOffset.UTC else zone) + 3_600_000, allDay)

    @Test fun oneYouAlreadyHaveIsRecognised() {
        phone.calendar(1, "Work"); phone.calendar(2, "Moon phases"); phone.calendar(3, "Kept to myself")
        val next = listOf(soon("Full moon", "2027-01-22T04:00"), soon("New moon", "2027-02-06T07:00"), soon("Holiday", "2027-02-15T00:00", allDay = true))
        assertEquals(null, google.having(next))
        phone.event(10, 2, "Full  Moon", next[0].begin, next[0].end); phone.event(11, 2, "New moon", next[1].begin, next[1].end)
        assertEquals("two of three isn't it", null, google.having(next))
        phone.event(12, 1, "Holiday", next[2].begin, next[2].end + 82_800_000, allDay = true)
        assertEquals("not when they're in different calendars", null, google.having(next))
        phone.event(13, 2, "Holiday", next[2].begin, next[2].end + 82_800_000, allDay = true)
        assertEquals("Moon phases", google.having(next)?.name)
        choose("Moon phases", busyOnly = true)
        assertEquals("only Busy: its names aren't read, also not for this", null, google.having(next))
        assertEquals(null, google.having(emptyList()))
    }
}
