package com.chiraglabs.meru.live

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
}
