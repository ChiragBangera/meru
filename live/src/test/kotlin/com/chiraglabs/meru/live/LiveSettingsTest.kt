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
    @Test fun talkBackIsOnByDefaultAndCanBeTurnedOff() {
        val p = RuntimeEnvironment.getApplication().getSharedPreferences("settings-test", 0)
        assertTrue(LiveSettings.load(p).talkBack)
        LiveSettings(talkBack = false).save(p)
        assertFalse(LiveSettings.load(p).talkBack)
    }
}
