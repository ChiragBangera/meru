package com.chiraglabs.meru.live

import android.content.pm.PackageManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Voice asks Meru about events. Neither this library nor the separate app may ask for the phone's calendar itself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CalendarPermissionTest {
    @Test fun voiceItselfNeverAsksForTheCalendar() {
        val app = RuntimeEnvironment.getApplication()
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toList()
        assertTrue("this read the real manifest", "android.permission.RECORD_AUDIO" in asked)
        assertFalse(asked.toString(), asked.any { it.endsWith("_CALENDAR") })
    }

    @Test fun neitherDoesTheSeparateApp() {
        val manifest = File("../live-app/src/main/AndroidManifest.xml").readText()
        assertTrue("REQUEST_INSTALL_PACKAGES" in manifest)
        assertFalse("_CALENDAR" in manifest)
    }
}
