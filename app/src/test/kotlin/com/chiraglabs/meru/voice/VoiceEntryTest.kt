package com.chiraglabs.meru.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.VoiceEntry
import com.chiraglabs.meru.live.LiveWidget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Opening Meru to talk turns the microphone on, so only Meru's own widget and notification can ask for it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceEntryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test fun theWidgetOpensMeruToTalk() {
        assertTrue(VoiceEntry.asksToTalk(VoiceEntry.intent(context, LiveWidget.TALK)))
    }

    @Test fun theNotificationOnlyOpensMeru() {
        val open = VoiceEntry.intent(context, null)
        assertFalse(VoiceEntry.asksToTalk(open))
        assertFalse("each has its own place, or one would overwrite the other", open.filterEquals(VoiceEntry.intent(context, LiveWidget.TALK)))
    }

    @Test fun anotherAppCantTurnTheMicOn() {
        assertFalse(VoiceEntry.asksToTalk(Intent(LiveWidget.TALK).setComponent(ComponentName(context, MainActivity::class.java))))
        val entry = context.packageManager.getActivityInfo(VoiceEntry.intent(context, LiveWidget.TALK).component!!, 0)
        assertFalse("the way in is open to other apps", entry.exported)
    }

    @Test fun comingBackFromRecentsDoesNotStartTheMic() {
        assertFalse(VoiceEntry.asksToTalk(VoiceEntry.intent(context, LiveWidget.TALK).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
    }

    @Test fun theEveningReminderAsksToPlanTheDayItNamed() {
        val tuesday = java.time.LocalDate.of(2026, 12, 22)
        val open = VoiceEntry.plan(context, tuesday.plusDays(1))
        assertTrue(VoiceEntry.asksToTalk(open))
        assertEquals("Plan tomorrow.", VoiceEntry.asked(open, tuesday))
        // Tapped after midnight, tomorrow is today.
        assertEquals("Plan the rest of today.", VoiceEntry.asked(open, tuesday.plusDays(1)))
        assertEquals("Plan the rest of today.", VoiceEntry.asked(open, tuesday.plusDays(3)))
        assertFalse("it would overwrite the widget's", open.filterEquals(VoiceEntry.intent(context, LiveWidget.TALK)))
        assertEquals(null, VoiceEntry.asked(VoiceEntry.intent(context, LiveWidget.TALK), tuesday))
    }

    @Test fun theEveningReminderOpensCalendarWithoutVoice() {
        val wednesday = java.time.LocalDate.of(2026, 12, 23)
        val calendar = com.chiraglabs.meru.notifications.HabitNotifier.eveningOpens(context, wednesday, voice = false)
        assertFalse(VoiceEntry.asksToTalk(calendar))
        assertEquals("calendar", calendar.getStringExtra(MainActivity.EXTRA_OPEN_TAB))
        assertEquals(wednesday.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), calendar.getLongExtra(MainActivity.EXTRA_CALENDAR_DAY, 0))
        assertTrue(VoiceEntry.asksToTalk(com.chiraglabs.meru.notifications.HabitNotifier.eveningOpens(context, wednesday, voice = true)))
    }

    @Test fun theOldVoiceScreenIsGoneFromMeru() {
        val names = context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_ACTIVITIES).activities!!.map { it.name }
        assertFalse(names.toString(), names.any { it.startsWith("com.chiraglabs.meru.live.") && it.endsWith("MainActivity") })
    }

    /** 20 Dec 2026, on screen: Meru left with Back and opened again. The old screen stopped late and ended the new session. */
    @Test fun aScreenThatStopsLateDoesNotEndTheNewOnesSession() {
        val voice = com.chiraglabs.meru.live.Voice.of(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        val awake = mutableListOf<String>()
        val old = { on: Boolean -> awake += "old $on"; Unit }
        val new = { on: Boolean -> awake += "new $on"; Unit }
        voice.shownOn(old)
        voice.shownOn(new)
        assertFalse("the new screen shows it", voice.leftBy(old))
        assertTrue(voice.leftBy(new))
        assertFalse("nothing shows it any more", voice.leftBy(new))
        assertEquals(listOf("old false", "new false"), awake)
    }
}
