package com.chiraglabs.meru.calendar

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import com.chiraglabs.meru.data.Lead
import java.time.ZoneId

/** A new event. An all-day one runs from midnight to midnight UTC, as Android stores it. */
data class EventDraft(val title: String, val begin: Long, val end: Long, val allDay: Boolean = false, val place: String = "", val lead: Int = Lead.NONE, val yearly: Boolean = false, val note: String = "")

/** One reminder stored with an event. Meru changes only pop-ups with a time of their own, never emails or the calendar's usual one. */
data class Alert(val id: Long, val minutes: Int, val method: Int) {
    val ours get() = method == Reminders.METHOD_ALERT && minutes >= 0
}

/** Why an event is changed in Google Calendar instead of here. UNREAD: the phone couldn't say, which isn't the same as gone. */
enum class Hold { NONE, REPEATS, GUESTS, OTHERS, SEE_ONLY, BUSY, LONG, UNREAD }

/** What the phone holds about one event at this moment. [guests] doesn't count you or a room. */
data class EventNow(
    val title: String,
    val place: String,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val alerts: List<Alert> = emptyList(),
    val guests: Int = 0,
    val hold: Hold = Hold.NONE,
) {
    /** The reminder the person thinks of as this event's: the first pop-up that will ring. */
    val lead get() = alerts.filter { it.ours }.maxOfOrNull { it.minutes } ?: Lead.NONE

    /** The same event with the same reminders, whatever numbers the phone gives them. */
    fun sameAs(other: EventNow) = copy(alerts = alerts.map { it.copy(id = 0) }) == other.copy(alerts = other.alerts.map { it.copy(id = 0) })
}

/** What to save: [leads] by [Alert.id] for the ones that were tapped, [extra] for an event that had none. */
data class EventEdit(val title: String, val place: String, val begin: Long, val end: Long, val leads: Map<Long, Int> = emptyMap(), val extra: Int = Lead.NONE) {
    /** The same change on top of what the event is [now]: fields the person left as they [was] keep what someone else made of them. */
    fun onto(was: EventNow, now: EventNow): EventEdit {
        val moved = begin != was.begin || end != was.end
        return copy(
            title = if (title == was.title) now.title else title, place = if (place == was.place) now.place else place,
            begin = if (moved) begin else now.begin, end = if (moved) end else now.end,
            leads = leads.filterKeys { id -> now.alerts.any { it.id == id && it.ours } },
        )
    }
}

/** UNCLEAR: it was asked for, and the phone couldn't say what came of it. */
enum class Why { ACCESS, CALENDAR, PHONE, UNCLEAR }

/** Enough to look for an event that may or may not have been added. [before]: the ones just like it that were there already. */
data class Trace(val source: CalendarSource, val draft: EventDraft, val before: Set<Long>)

/** What really happened, read back from the phone. None of these says Google has it yet. */
sealed interface Saved {
    data class Done(val id: Long) : Saved
    /** The event is as asked, its reminder isn't. */
    data class NoReminder(val id: Long) : Saved
    /** The phone gave no clear answer, and looking didn't help. */
    data class Unsure(val trace: Trace) : Saved
    /** Nothing was written. */
    data class Refused(val why: Why) : Saved
    data object Gone : Saved
    /** It changed elsewhere since it was opened, so nothing was written. */
    data class Changed(val now: EventNow) : Saved
    data class Held(val now: EventNow) : Saved
}

/** What Undo came to. NO_ANSWER: the phone couldn't say or refused, so it can be tried again. */
enum class Undone { DONE, GONE, CHANGED, NO_ANSWER }

/**
 * The only place Meru writes to Google's calendars on the phone. It looks again right before a
 * change and right after it, writes only the fields that differ, and says what it found.
 */
class CalendarEditor(private val context: Context, private val google: GoogleCalendar, private val fixedZone: ZoneId? = null) {
    private val zone get() = fixedZone ?: ZoneId.systemDefault()
    private val phone get() = context.contentResolver

    fun allowed() = google.allowed() && context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Shown calendars that can take an event and will pass it on to Google. */
    fun places(): List<CalendarSource> {
        val shown = google.choices.state.value.calendars.map { it.key }
        return google.sources().filter { it.canEdit && it.syncOn && it.key in shown }
    }

    /** Where new events go; null until picked, and again once that calendar can't take them. */
    fun target(): CalendarSource? = google.choices.state.value.target?.let { key -> places().firstOrNull { it.key == key } }

    /**
     * Turns on this phone's sync for one calendar, and nothing else. Android then asks Google by itself.
     * False when the phone didn't keep it.
     */
    fun startSync(source: CalendarSource): Boolean = startSync(source.key)

    fun startSync(key: String): Boolean {
        if (!allowed()) return false
        fun now() = google.sources().firstOrNull { it.key == key }
        val row = now() ?: return false
        if (row.syncOn) return true
        // Said first: a screen that reads in between must not take an empty calendar for a free day.
        google.choices.await(row.key, google.hasEvents(row), google.clock())
        runCatching { phone.update(ContentUris.withAppendedId(Calendars.CONTENT_URI, row.id), ContentValues().apply { put(Calendars.SYNC_EVENTS, 1) }, null, null) }
        return (now()?.syncOn == true).also { if (!it) google.choices.arrived(row.key) }
    }

    fun add(source: CalendarSource, draft: EventDraft): Saved {
        if (!allowed()) return Saved.Refused(Why.ACCESS)
        val place = places().firstOrNull { it.key == source.key } ?: return Saved.Refused(Why.CALENDAR)
        val trace = Trace(place, draft, like(place, draft) ?: return Saved.Refused(Why.PHONE))
        runCatching {
            phone.insert(Events.CONTENT_URI, ContentValues().apply {
                put(Events.CALENDAR_ID, place.id)
                put(Events.TITLE, draft.title)
                if (draft.place.isNotBlank()) put(Events.EVENT_LOCATION, draft.place)
                if (draft.note.isNotBlank()) put(Events.DESCRIPTION, draft.note)
                put(Events.DTSTART, draft.begin)
                // Android keeps a repeating event's length, never its end.
                if (draft.yearly) { put(Events.RRULE, YEARLY); put(Events.DURATION, draft.duration) } else put(Events.DTEND, draft.end)
                put(Events.ALL_DAY, if (draft.allDay) 1 else 0)
                put(Events.EVENT_TIMEZONE, if (draft.allDay) "UTC" else zone.id)
            })
        }
        return look(trace)
    }

    /** Whether the event is there, finishing its reminder if it is. Never adds one. */
    fun look(trace: Trace): Saved {
        val id = ((like(trace.source, trace.draft) ?: return Saved.Unsure(trace)) - trace.before).maxOrNull() ?: return Saved.Refused(Why.PHONE)
        return if (trace.draft.lead == Lead.NONE || remind(id, trace.draft.lead)) Saved.Done(id) else Saved.NoReminder(id)
    }

    /** Adds a reminder unless the same one is there. True once it's stored. */
    fun remind(id: Long, lead: Int): Boolean {
        fun stored() = alerts(id)?.any { it.ours && it.minutes == lead }
        if (stored() ?: return false) return true
        runCatching {
            phone.insert(Reminders.CONTENT_URI, ContentValues().apply {
                put(Reminders.EVENT_ID, id); put(Reminders.MINUTES, lead); put(Reminders.METHOD, Reminders.METHOD_ALERT)
            })
        }
        return stored() == true
    }

    /** The event as the phone has it now; null once it's deleted, or no longer in that calendar. */
    fun open(event: CalEvent): EventNow? {
        val source = google.sources().firstOrNull { it.key == event.source.key } ?: return null
        if (event.busyOnly) return EventNow(event.title, "", event.begin, event.end, event.allDay, hold = Hold.BUSY).takeIf { google.stillThere(event) }
        val found = read(event.id) ?: return EventNow(event.title, event.place, event.begin, event.end, event.allDay, hold = Hold.UNREAD)
        val row = found.firstOrNull()?.takeIf { it.calendar == source.id } ?: return null
        val people = people(event.id, source)
        val hold = when {
            !source.canEdit -> Hold.SEE_ONLY
            row.repeats -> Hold.REPEATS
            people == null || people.any -> Hold.GUESTS
            row.organizer.isNotBlank() && !row.organizer.isOneOf(source) -> Hold.OTHERS
            !row.allDay && row.end - row.begin >= DAY -> Hold.LONG
            else -> Hold.NONE
        }
        // A repeat's row holds its first day; the day that was tapped is what's shown.
        val (begin, end) = if (row.repeats) event.begin to event.end else row.begin to row.end
        return EventNow(row.title, row.place, begin, end, row.allDay, alerts(event.id).orEmpty().sortedWith(compareBy({ it.minutes }, { it.method })), people?.count ?: 0, hold)
    }

    /** Saves [to] if the event is still as it [was]. */
    fun change(event: CalEvent, was: EventNow, to: EventEdit): Saved {
        if (!allowed()) return Saved.Refused(Why.ACCESS)
        val now = open(event) ?: return Saved.Gone
        if (now.hold == Hold.UNREAD) return Saved.Refused(Why.PHONE)
        if (now.hold != Hold.NONE) return Saved.Held(now)
        if (!now.sameAs(was)) return Saved.Changed(now)
        val values = ContentValues().apply {
            if (to.title != now.title) put(Events.TITLE, to.title)
            if (to.place != now.place) put(Events.EVENT_LOCATION, to.place)
            // Both ends together: the phone checks one against the other.
            if (to.begin != now.begin || to.end != now.end) { put(Events.DTSTART, to.begin); put(Events.DTEND, to.end) }
        }
        if (values.size() > 0) {
            runCatching { phone.update(ContentUris.withAppendedId(Events.CONTENT_URI, event.id), values, null, null) }
            val after = (read(event.id) ?: return Saved.Refused(Why.UNCLEAR)).firstOrNull() ?: return Saved.Gone
            if (after.title != to.title || after.place != to.place || after.begin != to.begin || after.end != to.end) return Saved.Refused(Why.PHONE)
        }
        // A sync may have renumbered the reminders; they're the same ones, in the same order.
        val alerts = to.leads.all { (id, lead) -> now.alerts.getOrNull(was.alerts.indexOfFirst { it.id == id })?.takeIf { it.ours }?.let { setLead(event.id, it.id, lead) } == true }
        return if (alerts && (to.extra == Lead.NONE || remind(event.id, to.extra))) Saved.Done(event.id) else Saved.NoReminder(event.id)
    }

    /** Undo for [change]: back to how it [was], unless someone has changed it since it was [saved]. */
    fun putBack(event: CalEvent, was: EventNow, saved: EventNow): Undone {
        if (!allowed()) return Undone.NO_ANSWER
        val now = open(event) ?: return Undone.GONE
        if (now.hold == Hold.UNREAD) return Undone.NO_ANSWER
        fun EventNow.times() = copy(alerts = emptyList())
        // Back already, all but its reminder: an Undo that was cut short is finished.
        val half = was.times() != saved.times() && now.times() == was.times()
        if (!half && !now.sameAs(saved)) return Undone.CHANGED
        val leads = now.alerts.filter { it.ours }.associate { a -> a.id to (was.alerts.firstOrNull { it.id == a.id }?.minutes ?: if (half && was.alerts.any { it.ours && it.minutes == a.minutes }) a.minutes else Lead.NONE) }
        return when (change(event, now, EventEdit(was.title, was.place, was.begin, was.end, leads))) {
            is Saved.Done -> if (was.alerts.filter { it.ours }.all { remind(event.id, it.minutes) }) Undone.DONE else Undone.NO_ANSWER
            Saved.Gone -> Undone.GONE
            is Saved.Changed, is Saved.Held -> Undone.CHANGED
            else -> Undone.NO_ANSWER
        }
    }

    /** Undo for [add]: removes the event unless someone has changed it since, or added guests, notes or a repeat. */
    fun remove(id: Long, draft: EventDraft): Undone {
        val row = (read(id) ?: return Undone.NO_ANSWER).firstOrNull() ?: return Undone.GONE
        if (row.title != draft.title || row.place != draft.place || row.begin != draft.begin || row.end != draft.end || row.repeats != draft.yearly || row.notes.trim() != draft.note.trim()) return Undone.CHANGED
        val source = google.sources().firstOrNull { it.id == row.calendar } ?: return Undone.NO_ANSWER
        if ((people(id, source) ?: return Undone.NO_ANSWER).any) return Undone.CHANGED
        runCatching { phone.delete(ContentUris.withAppendedId(Events.CONTENT_URI, id), null, null) }
        return if (read(id)?.isEmpty() == true) Undone.DONE else Undone.NO_ANSWER
    }

    private fun setLead(event: Long, id: Long, lead: Int): Boolean {
        val uri = ContentUris.withAppendedId(Reminders.CONTENT_URI, id)
        fun stored() = alerts(event)?.let { all -> if (lead == Lead.NONE) all.none { it.id == id } else all.any { it.id == id && it.minutes == lead } }
        if (stored() == true) return true
        runCatching { if (lead == Lead.NONE) phone.delete(uri, null, null) else phone.update(uri, ContentValues().apply { put(Reminders.MINUTES, lead) }, null, null) }
        return stored() == true
    }

    private class Row(val calendar: Long, val title: String, val place: String, val begin: Long, val end: Long, val allDay: Boolean, val repeats: Boolean, val organizer: String, val notes: String)

    /** Empty once it's deleted; null when the phone couldn't say. */
    private fun read(id: Long): List<Row>? = rows(
        ContentUris.withAppendedId(Events.CONTENT_URI, id),
        listOf(
            Events.CALENDAR_ID, Events.TITLE, Events.EVENT_LOCATION, Events.DTSTART, Events.DTEND, Events.ALL_DAY, Events.DELETED,
            Events.RRULE, Events.RDATE, Events.ORIGINAL_ID, Events.ORIGINAL_SYNC_ID, Events.ORGANIZER,
            Events.DURATION, Events.DESCRIPTION,
        ),
    ) { c ->
        if (c.getInt(6) == 1) null else Row(
            c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getLong(3), if (c.isNull(4)) c.getLong(3) + (length(c.getString(12)) ?: 0) else c.getLong(4), c.getInt(5) == 1,
            repeats = (7..10).any { !c.getString(it).isNullOrBlank() }, organizer = c.getString(11).orEmpty(), notes = c.getString(13).orEmpty(),
        )
    }

    /** Events in the same calendar with the same name and time. Null when the phone couldn't say. */
    private fun like(source: CalendarSource, draft: EventDraft): Set<Long>? = rows(
        Events.CONTENT_URI, listOf(Events._ID, Events.DELETED),
        listOf(Events.CALENDAR_ID, Events.TITLE, Events.DTSTART) + if (draft.yearly) listOf(Events.RRULE, Events.DURATION) else listOf(Events.DTEND),
        listOf(source.id.toString(), draft.title, draft.begin.toString()) + if (draft.yearly) listOf(YEARLY, draft.duration) else listOf(draft.end.toString()),
    ) { c -> c.getLong(0).takeIf { c.getInt(1) == 0 } }?.toSet()

    private fun alerts(id: Long): List<Alert>? =
        rows(Reminders.CONTENT_URI, listOf(Reminders._ID, Reminders.MINUTES, Reminders.METHOD), listOf(Reminders.EVENT_ID), listOf(id.toString())) { c -> Alert(c.getLong(0), c.getInt(1), c.getInt(2)) }

    private class People(val any: Boolean, val count: Int)

    private fun people(id: Long, source: CalendarSource): People? =
        rows(Attendees.CONTENT_URI, listOf(Attendees.ATTENDEE_EMAIL, Attendees.ATTENDEE_TYPE), listOf(Attendees.EVENT_ID), listOf(id.toString())) { c ->
            if (c.getString(0).orEmpty().isOneOf(source)) null else c.getInt(1) != Attendees.TYPE_RESOURCE
        }?.let { others -> People(others.isNotEmpty(), others.count { it }) }

    /** The person themselves, by their account or this calendar's address. */
    private fun String.isOneOf(source: CalendarSource) = equals(source.owner, ignoreCase = true) || equals(source.account, ignoreCase = true)

    private fun <T : Any> rows(uri: Uri, columns: List<String>, where: List<String> = emptyList(), args: List<String> = emptyList(), read: (Cursor) -> T?): List<T>? = runCatching {
        val selection = where.joinToString(" AND ") { "$it = ?" }.ifEmpty { null }
        phone.query(uri, columns.toTypedArray(), selection, args.toTypedArray().takeIf { selection != null }, null)?.use { c -> buildList { while (c.moveToNext()) read(c)?.let(::add) } }
    }.getOrNull()

    private companion object {
        const val DAY = 86_400_000L
        const val YEARLY = "FREQ=YEARLY"

        val EventDraft.duration get() = if (allDay) "P${(end - begin) / DAY}D" else "P${(end - begin) / 1000}S"

        /** "P1D", "P1800S", "PT1H30M" as milliseconds. */
        fun length(duration: String?): Long? = duration?.let { d ->
            Regex("""(\d+)([WDHMS])""").findAll(d).sumOf { m -> m.groupValues[1].toLong() * when (m.groupValues[2]) { "W" -> 7 * DAY; "D" -> DAY; "H" -> 3_600_000L; "M" -> 60_000L; else -> 1000L } }
        }
    }
}
