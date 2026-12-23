package com.chiraglabs.meru.ui.calendar

import android.app.Application
import com.chiraglabs.meru.BuildConfig
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.R
import com.chiraglabs.meru.live.MeruPlace
import com.chiraglabs.meru.ui.settings.VoiceCalendarRow
import com.chiraglabs.meru.ui.settings.calendarValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The way to a connected Google Calendar: found, honest at each step, and never stuck. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CalendarConnectTest {
    @Test fun aDayWithANoticeOpensAtTheTop() {
        assertEquals("nothing to say: at now, as ever", 900, dayOpensAt(notice = false, was = null, moved = false, now = 900))
        assertEquals(0, dayOpensAt(notice = true, was = null, moved = false, now = 900))
        assertEquals("it came just after", 0, dayOpensAt(notice = true, was = false, moved = false, now = 900))
    }

    @Test fun aPageInUseStaysWhereItIs() {
        assertNull("they scrolled already", dayOpensAt(notice = true, was = false, moved = true, now = 900))
        assertNull(dayOpensAt(notice = false, was = false, moved = true, now = 900))
        assertNull("they closed the notice", dayOpensAt(notice = false, was = true, moved = false, now = 900))
    }

    @Test fun settingsTellsPermissionWithoutACalendarFromOff() {
        assertEquals("Off", calendarValue(access = false, shown = 0))
        assertEquals("Off", calendarValue(access = false, shown = 2))
        assertEquals("Choose", calendarValue(access = true, shown = 0))
        assertEquals("2 shown", calendarValue(access = true, shown = 2))
    }

    @Test fun voicesRowIsOnOnlyWhenItWorks() {
        fun row(yes: Boolean = true, permitted: Boolean = true, shown: Int = 1) = VoiceCalendarRow.of(yes, permitted, shown)
        assertEquals(VoiceCalendarRow.ON, row())
        assertEquals(VoiceCalendarRow.CHOOSE, row(shown = 0))
        assertEquals(VoiceCalendarRow.OFF, row(yes = false))
        assertEquals(VoiceCalendarRow.OFF, row(yes = false, shown = 0))
        assertEquals(VoiceCalendarRow.OFF, row(permitted = false, shown = 0))
        assertTrue(VoiceCalendarRow.ON.line.startsWith("Finds, adds"))
        assertFalse(VoiceCalendarRow.CHOOSE.on || VoiceCalendarRow.CHOOSE.line.contains("Finds"))
    }

    @Test fun onlyARefusalWithoutAnyQuestionIsForGood() {
        assertFalse("just refused: Android asks once more", refusedForGood(before = false, after = true))
        assertFalse("refused again a moment ago", refusedForGood(before = true, after = false))
        assertTrue("Android didn't ask", refusedForGood(before = false, after = false))
    }

    @Test fun theSeparateAppAndMeruCallAPlaceTheSame() {
        assertEquals(MainActivity.EXTRA_OPEN_TAB to MainActivity.EXTRA_CALENDAR_ITEM, MeruPlace.TAB to MeruPlace.ITEM)
    }

    @Test fun theTestBuildHasItsOwnNameOnThePhone() {
        val app = RuntimeEnvironment.getApplication()
        assertEquals(if (BuildConfig.DEBUG) "Meru test" else "Meru", app.packageManager.getApplicationLabel(app.applicationInfo).toString())
        assertEquals("inside, it is Meru", "Meru", app.getString(R.string.app_name))
    }
}
