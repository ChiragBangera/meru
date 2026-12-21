package com.chiraglabs.meru.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class LiveSettingsTest {
    @Test fun talkBackIsOffByDefaultAndCanBeTurnedOn() {
        val p = RuntimeEnvironment.getApplication().getSharedPreferences("settings-test", 0)
        assertFalse("no talk back by default", LiveSettings.load(p).talkBack)
        LiveSettings(talkBack = true).save(p)
        assertTrue(LiveSettings.load(p).talkBack)
        LiveSettings(talkBack = false).save(p)
        assertFalse(LiveSettings.load(p).talkBack)
    }

    @Test fun theOldInvertedTalkBackPreferenceDoesNotTurnTalkBackOn() {
        val p = RuntimeEnvironment.getApplication().getSharedPreferences("settings-legacy-test", 0)
        // 0.8.3 wrote "talkback=true" when it meant silent saves, and "false" when it spoke.
        p.edit().putBoolean("talkback", true).commit()
        assertFalse("legacy on must not mean speak now", LiveSettings.load(p).talkBack)
        p.edit().putBoolean("talkback", false).commit()
        assertFalse("legacy off must stay quiet", LiveSettings.load(p).talkBack)
    }

    @Test fun meruWaitsTwoAndAHalfSecondsByDefault() {
        val p = RuntimeEnvironment.getApplication().getSharedPreferences("settings-pause-new", 0)
        assertEquals(2500, LiveSettings.load(p).waitMs)
        assertTrue("the default is one of the choices in Settings", LiveSettings().waitMs in Voice.pauses)
    }

    /** Up to 0.9.0 saving a key stored every setting, so 800 was there without anyone choosing it. */
    @Test fun anUntouchedOldPauseMovesToTheNewDefault() {
        val p = RuntimeEnvironment.getApplication().getSharedPreferences("settings-pause-old", 0)
        p.edit().putInt("wait", 800).commit()
        assertEquals(2500, LiveSettings.load(p).waitMs)
    }

    @Test fun aPauseSomeoneChoseIsKept() {
        val p = RuntimeEnvironment.getApplication().getSharedPreferences("settings-pause-chosen", 0)
        for (ms in listOf(1200, 1800, 2500)) {
            p.edit().clear().putInt("wait", ms).commit()
            assertEquals(ms, LiveSettings.load(p).waitMs)
        }
        // Choosing the shortest one from now on is a choice too, whatever the old value was.
        p.edit().clear().putInt("wait", 1200).commit()
        LiveSettings.load(p).copy(waitMs = 800).save(p)
        assertEquals(800, LiveSettings.load(p).waitMs)
        LiveSettings.load(p).copy(talkBack = true).save(p)
        assertEquals(800, LiveSettings.load(p).waitMs)
    }
}
