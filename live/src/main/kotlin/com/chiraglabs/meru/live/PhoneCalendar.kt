package com.chiraglabs.meru.live

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One event to add, already checked by the desk (dates, times, duplicates, the user's reminder choice). */
data class CalendarAdd(
    val title: String,
    val date: LocalDate,
    val time: LocalTime?,
    val endDate: LocalDate?,
    val yearly: Boolean,
    val note: String,
    val remindBefore: Int?,
)

data class CalendarEvent(val id: Long, val title: String, val start: LocalDateTime, val allDay: Boolean)

/**
 * Where events can go besides Meru: the phone's own calendar (the user's decision, 15 Dec:
 * events can go to both places, and Meru Live reads both). An interface so the rules around it
 * run in laptop tests with a calendar in memory.
 */
interface CalendarStore {
    fun available(): Boolean
    fun upcoming(days: Long, limit: Int): List<CalendarEvent>
    /** The new event's id, or null if the phone refused it. */
    fun add(e: CalendarAdd): Long?
    fun remove(id: Long): Boolean
}

/** The short "what's on the calendar" line for the start of a session. */
internal fun CalendarStore.brief(zone: ZoneId = ZoneId.systemDefault()): String {
    if (!available()) return ""
    val next = runCatching { upcoming(7, 4) }.getOrDefault(emptyList())
    if (next.isEmpty()) return "Phone calendar: nothing in the next 7 days."
    val f = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    return "Phone calendar, next 7 days: " + next.joinToString("; ") { e ->
        e.title + " " + e.start.format(f) + if (e.allDay) "" else " " + e.start.toLocalTime().withSecond(0).withNano(0)
    } + "."
}

/**
 * The phone's calendar through CalendarContract: no account, no sign-in, nothing leaves the phone
 * from here. Writes go to the primary calendar the user can edit. Needs READ_CALENDAR and
 * WRITE_CALENDAR, asked for in Settings; without them it reports itself unavailable.
 */
internal class PhoneCalendar(private val context: Context, private val zone: ZoneId = ZoneId.systemDefault()) : CalendarStore {

    override fun available(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            calendarId() != null

    /** The primary calendar the user can write to, else the first writable visible one. */
    private fun calendarId(): Long? = runCatching {
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY),
            "${CalendarContract.Calendars.VISIBLE} = 1 AND ${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}",
            null, null,
        )?.use { c ->
            var first: Long? = null
            while (c.moveToNext()) {
                val id = c.getLong(0)
                if (c.getInt(1) == 1) return@use id
                if (first == null) first = id
            }
            first
        }
    }.getOrNull()

    override fun upcoming(days: Long, limit: Int): List<CalendarEvent> {
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uri, now)
        ContentUris.appendId(uri, now + days * 86_400_000L)
        val out = mutableListOf<CalendarEvent>()
        runCatching {
            context.contentResolver.query(
                uri.build(),
                arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY),
                null, null, "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val allDay = c.getInt(3) == 1
                    // All-day events are stored at UTC midnight; timed ones in real time.
                    val start = if (allDay) LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(2)), ZoneOffset.UTC)
                    else LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(2)), zone)
                    out += CalendarEvent(c.getLong(0), c.getString(1).orEmpty().ifBlank { "(no title)" }, start, allDay)
                }
            }
        }
        return out
    }

    override fun add(e: CalendarAdd): Long? = runCatching {
        val calendar = calendarId() ?: return null
        val v = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendar)
            put(CalendarContract.Events.TITLE, e.title)
            if (e.note.isNotBlank()) put(CalendarContract.Events.DESCRIPTION, e.note)
            if (e.time == null) {
                // All day: UTC midnight to UTC midnight, as Android's calendar stores them.
                val start = e.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                val last = (e.endDate ?: e.date).plusDays(1)
                put(CalendarContract.Events.ALL_DAY, 1)
                put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
                put(CalendarContract.Events.DTSTART, start)
                if (e.yearly) put(CalendarContract.Events.DURATION, "P1D")
                else put(CalendarContract.Events.DTEND, last.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
            } else {
                // The source gives a start, not a length: an hour holds its place.
                val start = e.date.atTime(e.time).atZone(zone).toInstant().toEpochMilli()
                put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
                put(CalendarContract.Events.DTSTART, start)
                if (e.yearly) put(CalendarContract.Events.DURATION, "PT1H")
                else put(CalendarContract.Events.DTEND, start + 3_600_000L)
            }
            if (e.yearly) put(CalendarContract.Events.RRULE, "FREQ=YEARLY")
        }
        val id = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v)?.let { ContentUris.parseId(it) } ?: return null
        e.remindBefore?.takeIf { e.time != null }?.let { minutes ->
            context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, id)
                put(CalendarContract.Reminders.MINUTES, minutes)
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            })
        }
        id
    }.getOrNull()

    override fun remove(id: Long): Boolean = runCatching {
        context.contentResolver.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), null, null) > 0
    }.getOrDefault(false)
}
