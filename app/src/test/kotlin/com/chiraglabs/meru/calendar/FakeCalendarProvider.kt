package com.chiraglabs.meru.calendar

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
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
    /** The tables behind the instances, by row number. */
    val events = LinkedHashMap<Long, MutableMap<String, Any?>>()
    val reminders = LinkedHashMap<Long, MutableMap<String, Any?>>()
    val attendees = LinkedHashMap<Long, MutableMap<String, Any?>>()
    /** Each write: "insert events", "update reminders 3", and the columns it named. */
    val written = ArrayList<Pair<String, Set<String>>>()
    /** What goes wrong: the write is refused, or it works and the answer is lost. */
    var refuse: (String) -> Boolean = { false }
    var loseAnswer: (String) -> Boolean = { false }
    /** Reading events, reminders and attendees fails. */
    var blind = false
    private var nextId = 1000L

    /** A phone's sync switch is on unless someone turned it off; Robolectric starts with it off. */
    fun install() = apply { android.content.ContentResolver.setMasterSyncAutomatically(true); ShadowContentResolver.registerProviderInternal("com.android.calendar", this) }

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
        organizer: String = "cal$calendar@example.com", zone: String = "America/Los_Angeles",
        /** When a repeating event first happened. */
        since: Long = begin,
        /** One changed day of this repeating event. */
        original: Long? = null,
    ) {
        events[id] = mutableMapOf(
            Events._ID to id, Events.CALENDAR_ID to calendar, Events.TITLE to title, Events.DTSTART to since, Events.DTEND to end,
            Events.ALL_DAY to if (allDay) 1 else 0, Events.EVENT_LOCATION to place, Events.RRULE to rule, Events.DELETED to 0,
            Events.ORGANIZER to organizer, Events.EVENT_TIMEZONE to zone, Events.DESCRIPTION to "Bring the plan",
        )
        instances += mapOf(
            Instances.EVENT_ID to id, Instances.CALENDAR_ID to calendar, Instances.TITLE to title, Instances.BEGIN to begin, Instances.END to end,
            Instances.ALL_DAY to if (allDay) 1 else 0, Instances.EVENT_LOCATION to place, Instances.RRULE to rule, Instances.STATUS to status,
            Instances.SELF_ATTENDEE_STATUS to attending, Instances.AVAILABILITY to availability, Instances.DTSTART to since, Instances.ORIGINAL_ID to original,
        )
    }

    fun reminder(event: Long, minutes: Int, method: Int = Reminders.METHOD_ALERT): Long = nextId++.also {
        reminders[it] = mutableMapOf(Reminders._ID to it, Reminders.EVENT_ID to event, Reminders.MINUTES to minutes, Reminders.METHOD to method)
    }

    fun guest(event: Long, email: String, type: Int = Attendees.TYPE_REQUIRED) = nextId++.let {
        attendees[it] = mutableMapOf(Attendees._ID to it, Attendees.EVENT_ID to event, Attendees.ATTENDEE_EMAIL to email, Attendees.ATTENDEE_TYPE to type)
    }

    override fun onCreate() = true

    private fun table(name: String) = when (name) { "events" -> events; "reminders" -> reminders; "attendees" -> attendees; else -> error("No $name here") }

    private fun matching(uri: Uri, selection: String?, args: Array<out String>?): List<MutableMap<String, Any?>> {
        val table = table(uri.pathSegments[0])
        uri.pathSegments.getOrNull(1)?.let { id ->
            check(selection == null) { "One row is asked for by its number alone" }
            return listOfNotNull(table[id.toLong()])
        }
        val wanted = selection.orEmpty().split(" AND ").filter { it.isNotBlank() }.map { it.removeSuffix(" = ?").also { c -> check(' ' !in c) } }
        return table.values.filter { row -> wanted.withIndex().all { (i, column) -> row[column]?.toString() == args!![i] } }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor {
        val columns = requireNotNull(projection).toList()
        asked += uri.path.orEmpty() to columns
        val rows: List<Map<String, Any?>> = if (uri.path == "/calendars") calendars else if (uri.pathSegments[0] in setOf("events", "reminders", "attendees")) {
            if (blind) error("provider failed")
            matching(uri, selection, args)
        } else {
            val (from, until) = uri.pathSegments.takeLast(2).map { it.toLong() }
            check(selection == "${Instances.CALENDAR_ID} = ?") { "Events are read one calendar at a time" }
            val calendar = requireNotNull(args)[0].toLong()
            if (calendar in failing) error("provider failed")
            instances.filter { it[Instances.CALENDAR_ID] == calendar && (it[Instances.BEGIN] as Long) <= until && (it[Instances.END] as Long) >= from }
        }
        return MatrixCursor(columns.toTypedArray()).apply { rows.forEach { r -> addRow(columns.map { r[it] }) } }
    }

    /** The write happens unless it's refused; then its answer may still be lost on the way back. */
    private fun <T> write(what: String, columns: Set<String>, act: () -> T): T {
        writes++
        written += what to columns
        if (refuse(what)) error("refused")
        return act().also { if (loseAnswer(what)) error("no answer") }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = write("insert ${uri.pathSegments[0]}", values!!.keySet().toSet()) {
        val id = nextId++
        table(uri.pathSegments[0])[id] = HashMap(mapOf<String, Any?>("_id" to id, Events.DELETED to 0)).apply { values.keySet().forEach { put(it, values[it]) } }
        if (uri.pathSegments[0] == "events") instance(id)
        ContentUris.withAppendedId(uri, id)
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int =
        write("update ${uri.pathSegments.joinToString(" ")}", values!!.keySet().toSet()) {
            if (uri.pathSegments[0] == "calendars") {
                val i = calendars.indexOfFirst { it[Calendars._ID] == ContentUris.parseId(uri) }
                if (i >= 0) calendars[i] = calendars[i] + values.keySet().associateWith { values[it] }
                return@write if (i >= 0) 1 else 0
            }
            matching(uri, selection, args).onEach { row -> values.keySet().forEach { row[it] = values[it] } }.size
                .also { if (uri.pathSegments[0] == "events") instance(ContentUris.parseId(uri)) }
        }

    /** As on a phone, a deleted event stays as a marked row until Google has heard. */
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = write("delete ${uri.pathSegments.joinToString(" ")}", emptySet()) {
        val rows = matching(uri, selection, args)
        if (uri.pathSegments[0] == "events") rows.forEach { it[Events.DELETED] = 1; instances.removeAll { i -> i[Instances.EVENT_ID] == it[Events._ID] } }
        else rows.toList().forEach { table(uri.pathSegments[0]).remove(it["_id"]) }
        rows.size
    }

    private fun instance(id: Long) {
        val e = events.getValue(id)
        instances.removeAll { it[Instances.EVENT_ID] == id }
        instances += mapOf(
            Instances.EVENT_ID to id, Instances.CALENDAR_ID to e[Events.CALENDAR_ID], Instances.TITLE to e[Events.TITLE], Instances.BEGIN to e[Events.DTSTART],
            Instances.END to e[Events.DTEND], Instances.ALL_DAY to (e[Events.ALL_DAY] ?: 0), Instances.EVENT_LOCATION to e[Events.EVENT_LOCATION], Instances.RRULE to null,
            Instances.STATUS to Instances.STATUS_CONFIRMED, Instances.SELF_ATTENDEE_STATUS to 0, Instances.AVAILABILITY to Instances.AVAILABILITY_BUSY,
            Instances.DTSTART to e[Events.DTSTART],
        )
    }

    override fun getType(uri: Uri): String? = null
}

fun millis(at: String, zone: ZoneId): Long = LocalDateTime.parse(at).atZone(zone).toInstant().toEpochMilli()
fun utcDay(date: String): Long = LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
