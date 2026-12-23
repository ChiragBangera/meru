package com.chiraglabs.meru.calendar

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import com.chiraglabs.meru.live.FeedLink
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce

/** NONE: no calendar chosen. OFF: some are, but Android's permission is off. */
enum class Access { NONE, OFF, ON }

/**
 * Why a shown calendar may be out of date. PHONE: sync is off for the whole phone. OFF: for this calendar.
 * COMING: Meru turned it on a moment ago. NOTHING: a while ago, and still no event of it is here.
 */
enum class Sleep { PHONE, OFF, COMING, NOTHING }

/** A shown calendar that isn't up to date. [takesUp]: its events count as busy, so free time can't be told. */
data class Asleep(val key: String, val name: String, val state: Sleep, val takesUp: Boolean)

/** How far ahead a calendar has events, within the next year. */
sealed interface Coverage {
    data class Until(val last: LocalDate) : Coverage
    data object Nothing : Coverage
}

/**
 * What a stretch of days holds. [missing] names the chosen calendars that couldn't be read;
 * [gone] says at least one of them isn't on this phone any more. [asleep] are the ones that were
 * read but aren't being kept up to date.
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
    val asleep: List<Asleep> = emptyList(),
    /** When to look again without anything having changed: a wait is over then. */
    val again: Long? = null,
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
    internal val clock: () -> Long = System::currentTimeMillis,
) {
    private val zone get() = fixedZone ?: ZoneId.systemDefault()

    fun allowed() = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Google's calendars on this phone, chosen or not. Empty when they can't be read. */
    fun sources(): List<CalendarSource> = readSources().orEmpty()

    /** [without]: an event to leave out, like the one being moved. */
    fun read(from: Long, until: Long, without: CalEvent? = null): CalendarRead {
        val chosen = choices.state.value.calendars
        if (chosen.isEmpty()) return CalendarRead(Access.NONE)
        if (!allowed()) return CalendarRead(Access.OFF)
        val here = readSources() ?: return CalendarRead(Access.ON, missing = chosen.map { it.name })
        val events = ArrayList<CalEvent>()
        val missing = ArrayList<String>()
        val asleep = ArrayList<Asleep>()
        val syncing = phoneSyncs()
        var gone = false
        var blind = false
        for (choice in chosen) {
            val source = here.firstOrNull { it.key == choice.key }
            if (source == null) gone = true
            val found = source?.let { events(it, choice.busyOnly, from, until, choice.takesUp, once = true, without?.id?.takeIf { without.source.key == choice.key }) }
            if (found == null) { missing += choice.name; blind = blind || choice.takesUp } else {
                events += found
                sleep(source, syncing)?.let { asleep += Asleep(choice.key, choice.name, it, choice.takesUp) }
            }
        }
        // Permission can go while this runs: then nothing read is shown.
        if (!allowed()) return CalendarRead(Access.OFF)
        return CalendarRead(Access.ON, events.sortedWith(compareBy({ it.begin }, { it.title.lowercase() }, { it.key })), missing, gone,
            blind = blind || asleep.any { it.takesUp }, asleep = asleep,
            again = asleep.filter { it.state == Sleep.COMING }.mapNotNull { choices.state.value.waiting[it.key]?.since }.minOrNull()?.plus(WAIT),
        )
    }

    /** Calendars that reached this phone since the person went to add one in Google. Meru shows none of them by itself. */
    fun news(now: Long = clock()): List<CalendarSource> {
        val expected = choices.expected(now) ?: return emptyList()
        val shown = choices.state.value.calendars.map { it.key }
        return sources().filter { it.key !in expected.before && it.key !in shown }
    }

    /**
     * The one calendar on this phone that holds all of [next], a link's coming events. It looks in the ones that
     * aren't shown too, and keeps nothing. Where only "Busy" is shown it doesn't look: Meru never asks for those names.
     */
    fun having(next: List<FeedEvent>): CalendarSource? {
        if (next.isEmpty()) return null
        val busy = choices.state.value.calendars.filter { it.busyOnly }.map { it.key }
        fun plain(title: String) = plainWords(title).removeSuffix("…").take(70)
        fun CalEvent.same(e: FeedEvent) = plain(title) == plain(e.title) && if (e.allDay || !e.timeKnown) {
            firstDate(zone) == Instant.ofEpochMilli(e.begin).atZone(ZoneOffset.UTC).toLocalDate()
        } else !allDay && begin == e.begin
        return sources().firstOrNull { s ->
            s.key !in busy && !s.sharedAsBusy && next.all { e ->
                // A date alone is at midnight UTC: the whole of that day here is looked at.
                val from = if (e.allDay || !e.timeKnown) Instant.ofEpochMilli(e.begin).atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli() else e.begin
                events(s, onlyBusy = false, from, if (e.allDay || !e.timeKnown) from + DAY else from + 1).orEmpty().any { it.same(e) }
            }
        }
    }

    /** Null when it can't be told: the calendar can't be read, or isn't up to date. Never asks for a name. */
    fun coverage(source: CalendarSource): Coverage? {
        if (!allowed() || !phoneSyncs() || !source.syncOn || source.key in choices.state.value.waiting) return null
        val now = clock()
        val ahead = events(source, onlyBusy = true, now, now + YEAR) ?: return null
        return ahead.maxOfOrNull { it.lastDate(zone) }?.let(Coverage::Until) ?: Coverage.Nothing
    }

    /** Android's own switch for the whole phone. The one for a single account isn't told to apps like Meru. */
    fun phoneSyncs() = runCatching { ContentResolver.getMasterSyncAutomatically() }.getOrDefault(true)

    /** Null while the calendar is being kept up to date, as far as the phone can tell. */
    private fun sleep(source: CalendarSource, phoneSyncs: Boolean): Sleep? {
        if (!phoneSyncs) return Sleep.PHONE
        if (!source.syncOn) return Sleep.OFF
        val waiting = choices.state.value.waiting[source.key] ?: return null
        val here = !waiting.had && hasEvents(source)
        if (!here && clock() - waiting.since in 0 until WAIT) return Sleep.COMING
        // With older events there from the start, a new one can't be told from them: the wait just ends.
        if (!here && !waiting.had) return Sleep.NOTHING
        choices.arrived(source.key)
        return null
    }

    /** Whether any event of this calendar is on the phone, on whichever day. */
    internal fun hasEvents(source: CalendarSource): Boolean = runCatching {
        context.contentResolver.query(
            Events.CONTENT_URI, arrayOf(Events._ID), "${Events.CALENDAR_ID} = ? AND ${Events.DELETED} = ?", arrayOf(source.id.toString(), "0"), null,
        )?.use { it.moveToFirst() }
    }.getOrNull() == true

    /**
     * Where a reminder's event is now. One day of a repeating event that was moved is an event of its
     * own to Android, tied to the day it replaces. One that Google gave a new number is the only
     * event of its calendar at the start it had.
     */
    fun find(r: EventReminder): Found {
        if (!allowed()) return Found.Unread
        val choice = choices.state.value.calendars.firstOrNull { it.key == r.calendar } ?: return Found.Unread
        val source = readSources()?.firstOrNull { it.key == r.calendar } ?: return Found.Unread
        val busy = choice.busyOnly || source.sharedAsBusy
        fun instances(from: Long, once: Boolean = false) = events(source, busy, from, from + 1, once = once)?.filter { it.begin == from && !it.allDay }
        fun CalEvent.found() = Found.At(id, begin, end, title.takeIf { !busy })
        val own = rows(source, busy, ContentUris.withAppendedId(Events.CONTENT_URI, r.event)) ?: return Found.Unread
        own.firstOrNull()?.let { row ->
            if (row.cancelled) return Found.Gone
            if (!row.repeats) return row.at
            val changed = rows(source, busy, Events.CONTENT_URI, "${Events.ORIGINAL_ID} = ? AND ${Events.ORIGINAL_INSTANCE_TIME} = ?", arrayOf(r.event.toString(), r.set.toString()))
                ?: return Found.Unread
            changed.firstOrNull()?.let { return if (it.cancelled) Found.Gone else it.at }
            (instances(r.set) ?: return Found.Unread).firstOrNull { it.id == r.event }?.let { return it.found() }
        }
        (instances(r.seen, once = true) ?: return Found.Unread).singleOrNull()?.let { return it.found() }
        // Android drops a calendar's events when its sync is turned off, and gets them again later.
        return if (!source.syncOn || source.key in choices.state.value.waiting) Found.Unread else Found.Gone
    }

    private class EventRow(val at: Found.At, val repeats: Boolean, val cancelled: Boolean)

    /** Event rows of [source] that aren't deleted. Null when the phone couldn't say. */
    private fun rows(source: CalendarSource, busy: Boolean, uri: Uri, where: String? = null, args: Array<String>? = null): List<EventRow>? {
        val columns = listOf(Events._ID, Events.CALENDAR_ID, Events.DTSTART, Events.DTEND, Events.ALL_DAY, Events.RRULE, Events.RDATE, Events.STATUS, Events.DELETED) +
            if (busy) emptyList() else listOf(Events.TITLE)
        return runCatching {
            context.contentResolver.query(uri, columns.toTypedArray(), where, args, null)?.use { c ->
                c.rows {
                    val allDay = c.getInt(4) == 1
                    // An all-day event is a date: its midnight here, not in UTC.
                    fun local(at: Long) = if (allDay) Instant.ofEpochMilli(at).atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli() else at
                    val begin = local(c.getLong(2))
                    EventRow(
                        Found.At(c.getLong(0), begin, if (c.isNull(3)) begin else local(c.getLong(3)), if (busy) null else c.getString(9).orEmpty().ifBlank { NO_TITLE }),
                        repeats = !c.getString(5).isNullOrBlank() || !c.getString(6).isNullOrBlank(),
                        cancelled = !c.isNull(7) && c.getInt(7) == Events.STATUS_CANCELED,
                    ).takeIf { c.getLong(1) == source.id && c.getInt(8) == 0 }
                }
            }
        }.getOrNull()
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
                    val called = c.getString(4).orEmpty().ifBlank { account }
                    val name = FeedLink.safeName(called)
                    if (c.getString(2) != GOOGLE) null else CalendarSource(
                        id = c.getLong(0), key = account + "\n" + c.getString(3).orEmpty(), account = account,
                        name = name, color = c.getInt(5) or (0xFF shl 24),
                        canEdit = access >= Calendars.CAL_ACCESS_CONTRIBUTOR, syncOn = c.getInt(7) == 1,
                        sharedAsBusy = access <= Calendars.CAL_ACCESS_FREEBUSY, nameless = name != called,
                    )
                }
            }
        }.getOrNull()
    }

    /** Null when the phone couldn't say. [once]: identical events count as one, as [onlyOnce] says. [without]: an event to leave out. */
    private fun events(
        source: CalendarSource, onlyBusy: Boolean, from: Long, until: Long, takesUp: Boolean = true, once: Boolean = false, without: Long? = null,
    ): List<CalEvent>? {
        // All-day events sit at midnight UTC, up to a day away from the phone's own midnight.
        val uri = Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, from - DAY); ContentUris.appendId(it, until + DAY) }.build()
        val busyOnly = onlyBusy || source.sharedAsBusy
        val columns = listOf(
            Instances.EVENT_ID, Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.STATUS, Instances.SELF_ATTENDEE_STATUS,
            Instances.AVAILABILITY, Instances.RRULE, Instances.RDATE, Instances.DTSTART, Instances.ORIGINAL_ID,
            // "Only Busy" doesn't read the title and hide it: it never asks.
        ) + if (busyOnly) emptyList() else listOf(Instances.TITLE, Instances.EVENT_LOCATION)
        val first = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
        val last = Instant.ofEpochMilli(maxOf(from, until - 1)).atZone(zone).toLocalDate()
        return runCatching {
            context.contentResolver.query(uri, columns.toTypedArray(), "${Instances.CALENDAR_ID} = ?", arrayOf(source.id.toString()), null)?.use { c ->
                c.rows {
                    val event = CalEvent(
                        id = c.getLong(0), begin = c.getLong(1), end = c.getLong(2), allDay = c.getInt(3) == 1,
                        title = if (busyOnly) "Busy" else c.getString(11).orEmpty().ifBlank { NO_TITLE },
                        place = if (busyOnly) "" else c.getString(12).orEmpty(),
                        // Some repeat on dates listed one by one, without a rule.
                        rule = c.getString(7)?.ifBlank { null } ?: "RDATE".takeIf { !c.getString(8).isNullOrBlank() },
                        free = !takesUp || c.getInt(6) == Instances.AVAILABILITY_FREE, source = source, busyOnly = busyOnly,
                    )
                    val cancelled = !c.isNull(4) && c.getInt(4) == Instances.STATUS_CANCELED
                    val declined = c.getInt(5) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED
                    val inside = if (event.allDay) event.firstDate(zone) <= last && event.lastDate(zone) >= first
                    else event.begin < until && (event.end > from || event.begin >= from)
                    Row(event, since = c.getLong(9), series = if (c.isNull(10)) null else c.getLong(10)).takeIf { inside && !cancelled && !declined && event.id != without }
                }
            }?.let { rows -> if (once) onlyOnce(source, rows) else rows.map { it.event } }
        }.getOrNull()
    }

    /** [since]: when the event, or the first of a repeating one, begins. [series]: the repeating event this is a changed day of. */
    private class Row(val event: CalEvent, val since: Long, val series: Long?)

    /**
     * Google can send an old repeating meeting that its own app no longer shows, next to the one that took its
     * place. Two events of one calendar with the same name, place and times are read as one: the one that takes
     * up the time, else the one set up last. Without a name there's nothing to tell them by, so those all stay.
     */
    private fun onlyOnce(source: CalendarSource, rows: List<Row>): List<CalEvent> = rows
        .groupBy { row ->
            val e = row.event
            if (e.busyOnly || e.title == NO_TITLE) e.key else listOf(plainWords(e.title), plainWords(e.place), e.begin, e.end, e.allDay)
        }
        .values.map { same ->
            if (same.size == 1) return@map same.single().event
            val since = same.associateWith { row -> row.series?.let { rows(source, true, ContentUris.withAppendedId(Events.CONTENT_URI, it))?.firstOrNull()?.at?.begin } ?: row.since }
            val shown = same.maxWith(compareBy({ !it.event.free }, { since.getValue(it) }, { it.event.id })).event
            shown.copy(twins = same.map { it.event.id }.filter { it != shown.id })
        }

    private fun plainWords(text: String) = text.trim().lowercase().split(SPACES).joinToString(" ")

    private inline fun <T : Any> Cursor.rows(row: () -> T?): List<T> = buildList { while (moveToNext()) row()?.let(::add) }

    private companion object {
        const val GOOGLE = "com.google"
        const val NO_TITLE = "(No title)"
        val SPACES = Regex("\\s+")
        const val DAY = 86_400_000L
        const val YEAR = 365 * DAY
        /** How long to wait for a calendar's first event before saying that nothing came. */
        const val WAIT = 120_000L
    }
}
