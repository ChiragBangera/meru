package com.chiraglabs.meru.voice

import android.Manifest
import android.app.Application
import com.chiraglabs.meru.calendar.CalendarChoices
import com.chiraglabs.meru.calendar.Choice
import com.chiraglabs.meru.live.BookState
import com.chiraglabs.meru.ui.calendar.connectClosed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Meru showing events must never, by itself, let voice see or change them: voice has its own saved yes. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class VoiceCalendarTest {
    private val app = RuntimeEnvironment.getApplication()
    private val both = VoiceCalendar.permissions
    private val work = Choice("a", "Work", false)
    @get:Rule val folder = TemporaryFolder()

    @Test fun theOldYesIsAskedForOnceMore() {
        shadowOf(app).grantPermissions(*both)
        assertEquals(BookState.ASK_AGAIN, VoiceCalendar.state(app))
        assertFalse(VoiceCalendar.on(app))
        VoiceCalendar.set(app, true)
        assertEquals(BookState.READY, VoiceCalendar.state(app))
        VoiceCalendar.set(app, false)
        assertEquals("a no isn't asked about again", BookState.OFF, VoiceCalendar.state(app))
    }

    @Test fun permissionGivenLaterForMerusCalendarTurnsNothingOn() {
        VoiceCalendar.settle(app)
        shadowOf(app).grantPermissions(*both)
        assertEquals(BookState.OFF, VoiceCalendar.state(app))
    }

    @Test fun readingAloneWasNeverAYes() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        VoiceCalendar.settle(app)
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_CALENDAR)
        assertEquals(BookState.OFF, VoiceCalendar.state(app))
    }

    @Test fun aYesSaysNothingAboutAndroidsPermission() {
        VoiceCalendar.set(app, true)
        assertTrue(VoiceCalendar.on(app))
        assertFalse(VoiceCalendar.permitted(app))
    }

    @Test fun closingTheChooserWithNothingPickedTakesTheYesBack() {
        VoiceCalendar.set(app, true)
        assertTrue(connectClosed(app, listOf(work)))
        assertTrue("one is shown, so the yes stands", VoiceCalendar.on(app))
        assertFalse(connectClosed(app, emptyList()))
        assertEquals("a calendar shown later needs a new yes", BookState.OFF, VoiceCalendar.state(app))
    }

    @Test fun removingTheLastCalendarTakesTheYesBack() {
        val choices = CalendarChoices(folder.root.resolve("calendars.json")) { VoiceCalendar.noneShown(app) }
        choices.save(listOf(work, work.copy(key = "b")))
        VoiceCalendar.set(app, true)
        choices.save(listOf(work))
        assertTrue(VoiceCalendar.on(app))
        choices.save(emptyList())
        choices.save(listOf(work))
        assertFalse("chosen only to see it in Meru", VoiceCalendar.on(app))
    }

    @Test fun withNoneShownOnlyAGivenYesIsTakenBack() {
        shadowOf(app).grantPermissions(*both)
        VoiceCalendar.noneShown(app)
        assertEquals("they never answered, so they are still asked", BookState.ASK_AGAIN, VoiceCalendar.state(app))
    }

    @Test fun meruItselfAsksForTheCalendar() {
        val asked = app.packageManager.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList()
        assertTrue(asked.toString(), asked.containsAll(both.toList()))
    }

    @Test fun theChooserSaysWhatVoiceCanSee() {
        assertTrue(com.chiraglabs.meru.ui.calendar.voiceNote(true).startsWith("Voice can use the calendars you show here"))
        assertTrue(com.chiraglabs.meru.ui.calendar.voiceNote(false).contains("doesn’t let it see them"))
    }
}
