package com.chiraglabs.meru.ui.calendar

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.calendar.CalendarChoices
import com.chiraglabs.meru.calendar.Choice
import com.chiraglabs.meru.calendar.FakeCalendarProvider
import com.chiraglabs.meru.calendar.Feed
import com.chiraglabs.meru.calendar.FeedEvent
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.calendar.Looked
import com.chiraglabs.meru.calendar.millis
import com.chiraglabs.meru.live.FeedLink
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import java.time.LocalDate
import java.time.ZoneId

/** From a link to a calendar in Meru, one step at a time. The names are made up. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FollowTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 22)
    private var now = millis("2026-12-22T12:00", zone)
    private val phone = FakeCalendarProvider()
    private lateinit var choices: CalendarChoices
    private lateinit var google: GoogleCalendar
    private lateinit var follow: Follow
    private val opened = ArrayList<FeedLink>()
    private var answer: suspend () -> Looked = { Looked.Inside(season, "riverside.example") }

    private fun at(s: String) = millis(s, zone)
    private val tempest = FeedEvent("The Tempest", at("2027-01-10T19:30"), at("2027-01-10T22:00"), false)
    private val season = Feed("Riverside Theatre", 22, 4, LocalDate.of(2027, 1, 10), LocalDate.of(2027, 6, 27), listOf(tempest))
    private val step get() = follow.step.value

    @Before fun setUp() {
        phone.install()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        phone.calendar(1, "Personal", account = "name@gmail.com"); phone.calendar(2, "Work", account = "name@company.com")
        choices = CalendarChoices(folder.root.resolve("calendars.json"))
        google = GoogleCalendar(app, choices, zone) { now }
        follow = Follow(google, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined) { opened += it; answer() }
    }

    private fun inside(): FollowStep.Inside { follow.open(); follow.type("webcal://riverside.example/season.ics"); follow.look(); return step as FollowStep.Inside }
    private fun arrive(id: Long, name: String, sync: Boolean = true) = phone.calendar(id, name, account = "name@gmail.com", owner = "x$id@import.calendar.google.com", sync = sync)

    @Test fun aTappedLinkOpensNothingByItself() {
        follow.tapped("webcal://riverside.example/season.ics")
        assertEquals(FollowStep.Link("webcal://riverside.example/season.ics", tapped = true), step)
        assertTrue(opened.isEmpty())
        follow.look()
        assertEquals("riverside.example", opened.single().site)
        assertTrue(step is FollowStep.Inside)
    }

    @Test fun whatDoesNotOpenSaysWhy() {
        follow.open(); follow.type("hello"); follow.look()
        assertEquals(Trouble.NOT_A_LINK, (step as FollowStep.Link).trouble)
        assertTrue(opened.isEmpty())
        follow.type("riverside.example/whats-on")
        assertNull((step as FollowStep.Link).trouble)
        answer = { Looked.WebPage }; follow.look()
        assertEquals(Trouble.WEB_PAGE, (step as FollowStep.Link).trouble)
        answer = { Looked.Failed }; follow.look()
        assertEquals(Trouble.FAILED, (step as FollowStep.Link).trouble)
    }

    @Test fun closingWhileItOpensForgetsIt() {
        val slow = CompletableDeferred<Looked>()
        answer = { slow.await() }
        follow.open(); follow.type("riverside.example/season.ics"); follow.look()
        assertTrue((step as FollowStep.Link).busy)
        follow.close(); slow.complete(Looked.WebPage)
        assertNull(step)
    }

    @Test fun oneYouAlreadyHaveIsSaidFirst() {
        phone.event(9, 1, "The Tempest", tempest.begin, tempest.end)
        follow.open(); follow.type("riverside.example/season.ics"); follow.look()
        assertEquals("Personal", (step as FollowStep.Have).source.name)
        follow.show((step as FollowStep.Have).source, busyOnly = false, takesTime = null)
        assertNull(step)
        assertEquals(listOf("Personal"), choices.state.value.calendars.map { it.name })
    }

    @Test fun backFromGoogleWithNothingYet() {
        follow.returned()
        assertNull("nothing was handed over", step)
        follow.handedOver(inside())
        assertEquals("Riverside Theatre", choices.state.value.expected?.name)
        follow.returned()
        assertEquals(listOf("name@gmail.com", "name@company.com"), (step as FollowStep.Waiting).accounts)
        follow.again(); assertTrue(step is FollowStep.Waiting)
        follow.close()
        assertEquals("closing the sheet doesn't end the wait", "Riverside Theatre", choices.state.value.expected?.name)
        follow.returned(); assertNull("only once", step)
    }

    @Test fun itArrives() {
        follow.handedOver(inside()); arrive(3, "Riverside Theatre"); follow.returned()
        val here = step as FollowStep.Here
        assertFalse(here.source.let { Choice(it.key, it.name, false).takesUp })
        follow.show(here.source, busyOnly = false, takesTime = null)
        assertEquals(listOf("Riverside Theatre"), choices.state.value.calendars.map { it.name })
        assertNull(choices.state.value.expected); assertNull(step)
    }

    @Test fun itArrivesWhileTheSheetIsOpenOrLater() {
        follow.handedOver(inside()); follow.returned(); arrive(3, "Riverside Theatre", sync = false)
        follow.again()
        assertFalse((step as FollowStep.Here).source.syncOn)
        follow.close(); assertEquals("Riverside Theatre", choices.state.value.expected?.name)
        follow.meet(); assertTrue(step is FollowStep.Here)
        follow.notNow()
        assertNull(step); assertNull(choices.state.value.expected)
    }

    @Test fun severalAreNew() {
        follow.handedOver(inside()); arrive(3, "Riverside Theatre"); arrive(4, "Holidays"); follow.returned()
        assertEquals(listOf("Riverside Theatre", "Holidays"), (step as FollowStep.Which).sources.map { it.name })
        follow.pick((step as FollowStep.Which).sources[1])
        assertEquals("Holidays", (step as FollowStep.Here).source.name)
    }

    @Test fun withoutAccessNothingIsClaimed() {
        val i = inside()
        shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
        follow.handedOver(i); follow.returned()
        assertNull(step); assertNull(choices.state.value.expected)
    }

    @Test fun onAComputerItIsWaitedForToo() {
        follow.computer(inside())
        assertEquals("riverside.example", (step as FollowStep.Computer).link.site)
        assertEquals("Riverside Theatre", choices.state.value.expected?.name)
    }

    @Test fun noStepIsWrittenWithItsLink() {
        val i = inside()
        assertFalse(i.toString(), "season.ics" in i.toString())
        follow.handedOver(i)
        assertFalse(folder.root.resolve("calendars.json").readText().contains("season.ics"))
    }

    // ------------------------------------------------------------ the words

    private fun rows(feed: Feed?, is24: Boolean = false) = insideRows(feed, today, is24, zone).map { listOf(it.label, it.value, it.sub) }

    @Test fun aSeasonInWords() = assertEquals(
        listOf(listOf("In it", "22 events", "10 January to 27 June 2027"), listOf("Next", "The Tempest", "Sunday, 10 January, 7:30 pm"),
            listOf("Changes", "Google checks for them", "How often is up to Google"), listOf("After June", "Nothing yet", "A new season may need a new link")), rows(season))

    @Test fun otherCalendarsInWords() {
        val moon = FeedEvent("Full moon", millis("2026-12-24T00:00", java.time.ZoneOffset.UTC), millis("2026-12-25T00:00", java.time.ZoneOffset.UTC), true)
        assertEquals("Sunday, 10 January, 19:30", rows(season, is24 = true)[1][2])
        assertEquals(listOf(listOf("In it", "13 events in the next year", "Goes on without an end"), listOf("Next", "Full moon", "Thursday, 24 December")),
            rows(Feed("Moon phases", 13, 80, today, today.plusYears(1), listOf(moon), endless = true)).take(2))
        assertEquals(3, rows(Feed("Moon phases", 13, 80, today, today.plusYears(1), listOf(moon), endless = true)).size)
        val over = Feed("Summer Festival", 0, 93, LocalDate.of(2020, 9, 4), LocalDate.of(2020, 9, 6), emptyList())
        assertTrue(over.over)
        assertEquals(listOf(listOf("In it", "93 events", "4 to 6 September 2020"), listOf("Next", "Nothing", "Everything in it is over")), rows(over))
        assertEquals(listOf("In it", "Nothing in it yet", ""), rows(Feed(null, 0, 0, null, null, emptyList())).first())
        assertEquals(listOf("In it", "Too big for Meru to look inside", ""), rows(null).first())
        val odd = Feed("Odd", 0, 1, LocalDate.of(2020, 1, 10), LocalDate.of(2020, 1, 10), emptyList(), unsure = true)
        assertFalse(odd.over)
        assertEquals(listOf(listOf("In it", "1 event", "Some of it Meru can’t read"), listOf("Next", "Meru can’t tell", "")), rows(odd).take(2))
        assertEquals("a date without its time", "Sunday, 10 January", rows(season.copy(next = listOf(tempest.copy(timeKnown = false))))[1][2])
        assertEquals("1 event", rows(season.copy(coming = 1))[0][1])
    }

    @Test fun spansOfDays() {
        assertEquals("10 January 2027", spanWords(LocalDate.of(2027, 1, 10), LocalDate.of(2027, 1, 10)))
        assertEquals("28 December 2026 to 3 January 2027", spanWords(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 3)))
    }
}
