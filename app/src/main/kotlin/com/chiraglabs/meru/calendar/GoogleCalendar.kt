package com.chiraglabs.meru.calendar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Instances
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce
import java.time.Instant
import java.time.ZoneId

/** NONE: no calendar chosen. OFF: some are, but Android's permission is off. */
enum class Access { NONE, OFF, ON }

/**
 * What a stretch of days holds. [missing] names the chosen calendars that couldn't be read;
 * [gone] says at least one of them isn't on this phone any more.
 */
data class CalendarRead(
    val access: Access,
    val events: List<CalEvent> = emptyList(),
    val missing: List<String> = emptyList(),
    val gone: Boolean = false,
    /** These days are still being read, or are left over from the days shown before. */
    val loading: Boolean = false,
    /** Something that takes up the person's time may be missing here. */
    val blind: Boolean = missing.isNotEmpty(),
) {
    /** Nothing that takes up time is missing, so an empty stretch really is free. */
    val complete get() = access != Access.OFF && !blind && !loading
}

/**
 * The person's Google calendars, read from the phone's own copy. Google stores and syncs them;
 * Meru looks at the days on screen and keeps nothing. This class only reads.
 */
class GoogleCalendar(
    private val context: Context,
    val choices: CalendarChoices,
    private val fixedZone: ZoneId? = null,
) {
    private val zone get() = fixedZone ?: ZoneId.systemDefault()

    fun allowed() = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Google's calendars on this phone, chosen or not. Empty when they can't be read. */
    fun sources(): List<CalendarSource> = readSources().orEmpty()

    fun read(from: Long, until: Long): CalendarRead {
        val chosen = choices.state.value.calendars
        if (chosen.isEmpty()) return CalendarRead(Access.NONE)
        if (!allowed()) return CalendarRead(Access.OFF)
        val here = readSources() ?: return CalendarRead(Access.ON, missing = chosen.map { it.name })
        val events = ArrayList<CalEvent>()
        val missing = ArrayList<String>()
        var gone = false
        var blind = false
        for (choice in chosen) {
            val source = here.firstOrNull { it.key == choice.key }
            if (source == null) gone = true
            val found = source?.let { events(it, choice.busyOnly, from, until, choice.takesUp) }
            if (found == null) { missing += choice.name; blind = blind || choice.takesUp } else events += found
        }
        // Permission can go while this runs: then nothing read is shown.
        if (!allowed()) return CalendarRead(Access.OFF)
        return CalendarRead(Access.ON, events.sortedWith(compareBy({ it.begin }, { it.title.lowercase() }, { it.key })), missing, gone, blind = blind)
    }

    /** False once the event is deleted or moved. A read that fails proves neither, so it counts as there. */
    fun stillThere(event: CalEvent): Boolean {
        if (!allowed()) return false
        return events(event.source, event.busyOnly, event.begin, event.end)?.any { it.key == event.key && it.end == event.end } ?: true
    }

    /** Something in the phone's calendar changed. A sync makes many changes at once; they arrive as one. */
    @OptIn(FlowPreview::class)
    val changes: Flow<Unit> = callbackFlow {
        val watcher = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        val watching = runCatching { context.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, watcher) }.isSuccess
        awaitClose { if (watching) context.contentResolver.unregisterContentObserver(watcher) }
    }.debounce(400)

    private fun readSources(): List<CalendarSource>? {
        if (!allowed()) return null
        val columns = arrayOf(
            Calendars._ID, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE, Calendars.OWNER_ACCOUNT, Calendars.CALENDAR_DISPLAY_NAME,
            Calendars.CALENDAR_COLOR, Calendars.CALENDAR_ACCESS_LEVEL, Calendars.SYNC_EVENTS,
        )
        return runCatching {
            context.contentResolver.query(Calendars.CONTENT_URI, columns, null, null, null)?.use { c ->
                c.rows {
                    val account = c.getString(1).orEmpty()
                    val access = c.getInt(6)
                    if (c.getString(2) != GOOGLE) null else CalendarSource(
                        id = c.getLong(0), key = account + "\n" + c.getString(3).orEmpty(), account = account,
                        name = c.getString(4).orEmpty().ifBlank { account }, color = c.getInt(5) or (0xFF shl 24),
                        canEdit = access >= Calendars.CAL_ACCESS_CONTRIBUTOR, syncOn = c.getInt(7) == 1,
                        sharedAsBusy = access <= Calendars.CAL_ACCESS_FREEBUSY,
                    )
                }
            }
        }.getOrNull()
    }

    /** Null when the phone couldn't say. */
    private fun events(source: CalendarSource, onlyBusy: Boolean, from: Long, until: Long, takesUp: Boolean = true): List<CalEvent>? {
        // All-day events sit at midnight UTC, up to a day away from the phone's own midnight.
        val uri = Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, from - DAY); ContentUris.appendId(it, until + DAY) }.build()
        val busyOnly = onlyBusy || source.sharedAsBusy
        val columns = listOf(
            Instances.EVENT_ID, Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.STATUS, Instances.SELF_ATTENDEE_STATUS,
            Instances.AVAILABILITY, Instances.RRULE,
            // "Only Busy" doesn't read the title and hide it: it never asks.
        ) + if (busyOnly) emptyList() else listOf(Instances.TITLE, Instances.EVENT_LOCATION)
        val first = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
        val last = Instant.ofEpochMilli(maxOf(from, until - 1)).atZone(zone).toLocalDate()
        return runCatching {
            context.contentResolver.query(uri, columns.toTypedArray(), "${Instances.CALENDAR_ID} = ?", arrayOf(source.id.toString()), null)?.use { c ->
                c.rows {
                    val event = CalEvent(
                        id = c.getLong(0), begin = c.getLong(1), end = c.getLong(2), allDay = c.getInt(3) == 1,
                        title = if (busyOnly) "Busy" else c.getString(8).orEmpty().ifBlank { "(No title)" },
                        place = if (busyOnly) "" else c.getString(9).orEmpty(), rule = c.getString(7),
                        free = !takesUp || c.getInt(6) == Instances.AVAILABILITY_FREE, source = source, busyOnly = busyOnly,
                    )
                    val cancelled = !c.isNull(4) && c.getInt(4) == Instances.STATUS_CANCELED
                    val declined = c.getInt(5) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED
                    val inside = if (event.allDay) event.firstDate(zone) <= last && event.lastDate(zone) >= first
                    else event.begin < until && (event.end > from || event.begin >= from)
                    event.takeIf { inside && !cancelled && !declined }
                }
            }
        }.getOrNull()
    }

    private inline fun <T : Any> Cursor.rows(row: () -> T?): List<T> = buildList { while (moveToNext()) row()?.let(::add) }

    private companion object {
        const val GOOGLE = "com.google"
        const val DAY = 86_400_000L
    }
}
