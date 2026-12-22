package com.chiraglabs.meru.calendar

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Instances
import org.robolectric.shadows.ShadowContentResolver
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Android's calendar, in memory: made-up calendars and events, and a record of what was asked for. */
class FakeCalendarProvider : ContentProvider() {
    val calendars = ArrayList<Map<String, Any?>>()
    val instances = ArrayList<Map<String, Any?>>()
    /** Each query's path and columns. */
    val asked = ArrayList<Pair<String, List<String>>>()
    val failing = HashSet<Long>()
    var writes = 0

    fun install() = apply { ShadowContentResolver.registerProviderInternal("com.android.calendar", this) }

    fun calendar(
        id: Long, name: String, account: String = "sam@example.com", owner: String = "cal$id@example.com",
        type: String = "com.google", access: Int = Calendars.CAL_ACCESS_OWNER, sync: Boolean = true,
    ) {
        calendars += mapOf(
            Calendars._ID to id, Calendars.CALENDAR_DISPLAY_NAME to name, Calendars.ACCOUNT_NAME to account, Calendars.ACCOUNT_TYPE to type,
            Calendars.OWNER_ACCOUNT to owner, Calendars.CALENDAR_COLOR to 0x3366CC, Calendars.CALENDAR_ACCESS_LEVEL to access,
            Calendars.SYNC_EVENTS to if (sync) 1 else 0,
        )
    }

    fun event(
        id: Long, calendar: Long, title: String?, begin: Long, end: Long, allDay: Boolean = false, place: String? = null, rule: String? = null,
        status: Int? = Instances.STATUS_CONFIRMED, attending: Int = 0, availability: Int = Instances.AVAILABILITY_BUSY,
    ) {
        instances += mapOf(
            Instances.EVENT_ID to id, Instances.CALENDAR_ID to calendar, Instances.TITLE to title, Instances.BEGIN to begin, Instances.END to end,
            Instances.ALL_DAY to if (allDay) 1 else 0, Instances.EVENT_LOCATION to place, Instances.RRULE to rule, Instances.STATUS to status,
            Instances.SELF_ATTENDEE_STATUS to attending, Instances.AVAILABILITY to availability,
        )
    }

    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor {
        val columns = requireNotNull(projection).toList()
        asked += uri.path.orEmpty() to columns
        val rows = if (uri.path == "/calendars") calendars else {
            val (from, until) = uri.pathSegments.takeLast(2).map { it.toLong() }
            check(selection == "${Instances.CALENDAR_ID} = ?") { "Events are read one calendar at a time" }
            val calendar = requireNotNull(args)[0].toLong()
            if (calendar in failing) error("provider failed")
            instances.filter { it[Instances.CALENDAR_ID] == calendar && (it[Instances.BEGIN] as Long) <= until && (it[Instances.END] as Long) >= from }
        }
        return MatrixCursor(columns.toTypedArray()).apply { rows.forEach { r -> addRow(columns.map { r[it] }) } }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? { writes++; return null }
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int { writes++; return 0 }
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int { writes++; return 0 }
    override fun getType(uri: Uri): String? = null
}

fun millis(at: String, zone: ZoneId): Long = LocalDateTime.parse(at).atZone(zone).toInstant().toEpochMilli()
fun utcDay(date: String): Long = LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
