package com.chiraglabs.meru.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.provider.CalendarContract.Calendars
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.calendar.CalendarChoices
import com.chiraglabs.meru.calendar.Choice
import com.chiraglabs.meru.calendar.EventReminder
import com.chiraglabs.meru.calendar.EventReminders
import com.chiraglabs.meru.calendar.FakeCalendarProvider
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.calendar.News
import com.chiraglabs.meru.calendar.millis
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

/** One alarm for the next event that has a reminder, looked at again whenever something may have changed. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class EventRingerTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("America/Los_Angeles")
    private val phone = FakeCalendarProvider()
    private val rung = ArrayList<Pair<String, News>>()
    private lateinit var google: GoogleCalendar
    private lateinit var kept: EventReminders
    private lateinit var ringer: EventRinger
    private var now = 0L
    private fun at(time: String) = millis("2026-12-26T$time", zone)
    private fun alarm() = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.singleOrNull()?.triggerAtMs
    private fun check() = runBlocking { ringer.check() }

    @Before fun setUp() {
        phone.install()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        google = GoogleCalendar(app, CalendarChoices(folder.root.resolve("calendars.json")), zone)
        phone.calendar(1, "Football", access = Calendars.CAL_ACCESS_READ)
        google.choices.save(google.sources().map { Choice(it.key, it.name, false) })
        phone.event(10, 1, "City v Spurs", at("20:00"), at("22:00"))
        phone.event(11, 1, "Reds v Blues", at("15:00"), at("17:00"))
        kept = EventReminders(folder.root.resolve("event_reminders.json"))
        ringer = EventRinger(app, google, kept, { now }) { _, name, news -> rung += name to news }
        now = at("12:00")
    }

    private fun remind(event: Long, start: String) = kept.put(EventReminder(google.sources().single().key, event, at(start), at(start), 10))

    @Test fun theAlarmIsForTheNextOne() {
        remind(10, "20:00"); remind(11, "15:00")
        check()
        assertEquals(at("14:50"), alarm())
        now = at("14:50"); check()
        assertEquals(listOf("Football" to News.Starts("Reds v Blues", at("15:00"), null)), rung)
        assertEquals(at("19:50"), alarm())
        assertEquals(listOf(10L), kept.state.value.map { it.event })
    }

    @Test fun lookingAgainNeverRingsTwice() {
        remind(11, "15:00")
        now = at("14:50"); check(); check()
        assertEquals(1, rung.size)
        assertNull(alarm())
    }

    @Test fun aGameThatMovedTakesTheAlarmAlong() {
        remind(10, "20:00"); check()
        phone.instances.removeAll { it["event_id"] == 10L }
        phone.event(10, 1, "City v Spurs", at("21:00"), at("23:00"))
        check()
        assertEquals(at("20:50"), alarm())
        assertEquals(at("21:00"), kept.state.value.single().seen)
        assertEquals(at("20:00"), kept.state.value.single().set)
    }

    @Test fun withoutRemindersThereIsNoAlarm() {
        remind(10, "20:00"); check()
        kept.keepOnly(emptySet()); check()
        assertNull(alarm())
        assertTrue(rung.isEmpty())
    }

    @Test fun aHiddenCalendarNeverRings() {
        remind(10, "20:00")
        google.choices.save(emptyList())
        now = at("19:50"); check()
        assertTrue(rung.isEmpty())
        assertTrue(kept.state.value.isEmpty())
    }
}
