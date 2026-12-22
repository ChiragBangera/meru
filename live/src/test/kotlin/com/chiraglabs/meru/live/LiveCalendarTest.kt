package com.chiraglabs.meru.live

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

/** Meru showing events must never, by itself, let Live see them: Live has its own saved yes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class LiveCalendarTest {
    private val app = RuntimeEnvironment.getApplication()
    private val both = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
    private var reads = 0

    @Before fun aPhoneWithOneMeeting() {
        ShadowContentResolver.registerProviderInternal("com.android.calendar", object : ContentProvider() {
            override fun onCreate() = true
            override fun query(uri: Uri, columns: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor {
                reads++
                val soon = System.currentTimeMillis() + 3_600_000L
                val row = mapOf<String, Any>(
                    CalendarContract.Calendars._ID to 1L, CalendarContract.Calendars.IS_PRIMARY to 1, CalendarContract.Instances.EVENT_ID to 5L,
                    CalendarContract.Instances.TITLE to "Salary review", CalendarContract.Instances.BEGIN to soon, CalendarContract.Instances.ALL_DAY to 0,
                )
                return MatrixCursor(columns!!).apply { addRow(columns.map { row[it] }) }
            }
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0
            override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
            override fun getType(uri: Uri): String? = null
        })
    }

    @Test fun someoneWhoHadAlreadyLetLiveInKeepsIt() {
        shadowOf(app).grantPermissions(*both)
        LiveCalendar.settle(app)
        assertTrue(LiveCalendar.on(app))
        assertTrue("Salary review" in PhoneCalendar(app).brief())
    }

    @Test fun permissionGivenLaterForMerusCalendarDoesNotLetLiveIn() {
        LiveCalendar.settle(app)
        shadowOf(app).grantPermissions(*both)
        assertFalse(LiveCalendar.on(app))
        assertEquals("", PhoneCalendar(app).brief())
        assertFalse(PhoneCalendar(app).available())
        assertEquals("Live didn't even look", 0, reads)
    }

    @Test fun readingAloneNeverLetsLiveIn() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        LiveCalendar.settle(app)
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_CALENDAR)
        assertFalse(LiveCalendar.on(app))
    }

    @Test fun theSwitchTurnsItOnAndOff() {
        LiveCalendar.settle(app)
        shadowOf(app).grantPermissions(*both)
        LiveCalendar.set(app, true)
        assertTrue(LiveCalendar.on(app))
        LiveCalendar.set(app, false)
        assertFalse(LiveCalendar.on(app))
        assertEquals("", PhoneCalendar(app).brief())
    }

    @Test fun aYesWithoutPermissionIsNotOn() {
        LiveCalendar.set(app, true)
        assertFalse(LiveCalendar.on(app))
    }
}
