package com.chiraglabs.meru.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.Lead
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RemindBeforeTest {
    @Test fun notAnsweredIsNotTheSameAsNoReminder() = runBlocking {
        val settings = SettingsStore(ApplicationProvider.getApplicationContext())
        assertNull(settings.remindBefore.first())
        settings.setRemindBefore(Lead.NONE)
        assertEquals(Lead.NONE, settings.remindBefore.first())
        settings.setRemindBefore(15)
        assertEquals(15, settings.remindBefore.first())
    }
}
