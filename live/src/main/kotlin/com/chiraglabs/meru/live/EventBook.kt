package com.chiraglabs.meru.live

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** OFF: voice's own switch. ASK_AGAIN: a yes from before voice could change events. NO_ACCESS: Android's. */
enum class BookState { OFF, ASK_AGAIN, NO_ACCESS, NO_CALENDARS, READY }

/** One of the person's calendars. [key] and [account] never reach the model. [followed]: its times come from a link. */
data class BookPlace(val key: String, val name: String, val account: String, val color: Int, val followed: Boolean = false)

/** One time an event happens. An all-day one runs from midnight to midnight UTC. [repeats] is in words: "Every Tuesday". */
data class BookEvent(
    val id: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean, val place: String,
    val calendar: BookPlace, val repeats: String? = null, val busyOnly: Boolean = false, val free: Boolean = false,
    /** Identical events that this one stands for. */
    val twins: List<Long> = emptyList(),
) {
    fun firstDay(zone: ZoneId): LocalDate = Instant.ofEpochMilli(begin).atZone(if (allDay) ZoneOffset.UTC else zone).toLocalDate()
}

/**
 * [unread]: shown calendars that couldn't be read. [asleep]: ones that aren't syncing, so what's here may
 * be old; [stale]: the same, for ones that leave the person's time free. [lost]: access went while reading.
 */
data class BookRead(
    val events: List<BookEvent>, val unread: List<String> = emptyList(), val asleep: List<String> = emptyList(), val stale: List<String> = emptyList(), val lost: Boolean = false,
)

/** [lead]: minutes before it starts, or [NO_REMINDER]. */
data class BookDraft(val title: String, val begin: Long, val end: Long, val allDay: Boolean = false, val place: String = "", val lead: Int = NO_REMINDER, val yearly: Boolean = false, val note: String = "")

const val NO_REMINDER = -1

/** Why an event is changed in Google Calendar and not here. */
enum class BookHold { NONE, REPEATS, GUESTS, OTHERS, SEE_ONLY, BUSY, LONG, UNREAD }

/** The event at this moment. [ours]: when Meru itself rings for it, beside the calendar's own [lead]. [token] is the calendar's own, handed back when it is changed. */
data class BookNow(
    val title: String, val place: String, val begin: Long, val end: Long, val allDay: Boolean, val lead: Int,
    val guests: Int = 0, val hold: BookHold = BookHold.NONE, val token: Any? = null, val ours: Int = NO_REMINDER,
)

/** What it becomes. A null [lead] leaves its reminders alone. */
data class BookEdit(val title: String, val place: String, val begin: Long, val end: Long, val lead: Int? = null)

/** What Undo found. GONE: someone deleted it. NO_ANSWER: it can be tried again. */
enum class Back { DONE, GONE, CHANGED, NO_ANSWER }
/** QUIET: Meru's notifications are off, so a reminder wouldn't be heard. */
enum class BookWhy { ACCESS, CALENDAR, PHONE, UNCLEAR, QUIET }

/** What really happened, read back from the calendar. */
sealed interface Booked {
    class Done(val undo: () -> Back) : Booked
    /** The event is as asked and its reminder isn't. [again] is true once the reminder is there. */
    class NoReminder(val undo: () -> Back, val again: () -> Boolean) : Booked
    /** No clear answer. [look] says what became of it and never adds anything. */
    class Unsure(val look: () -> Booked) : Booked
    data class Refused(val why: BookWhy) : Booked
    data object Gone : Booked
    data class Changed(val now: BookNow) : Booked
    data class Held(val now: BookNow) : Booked
}

/** What the rules for spoken events need from a calendar. It holds no rules of its own. */
interface EventBook {
    fun state(): BookState
    /** The calendars shown in Meru, in their order. */
    fun shown(): List<BookPlace>
    /** Calendars on the phone that Meru isn't showing and nothing can be added to, like ones they follow already. */
    fun hidden(): List<BookPlace>
    /** The ones a new event can go into, and the one picked for them. */
    fun places(): List<BookPlace>
    fun picked(): BookPlace?
    fun pick(place: BookPlace)
    fun read(from: Long, until: Long): BookRead
    /** Null once it's gone. */
    fun look(event: BookEvent): BookNow?
    fun add(place: BookPlace, draft: BookDraft): Booked
    /** Writes only if the event is still as it [was]. */
    fun change(event: BookEvent, was: BookNow, to: BookEdit): Booked
    /** Meru's own reminder for an event that can only be seen. The calendar isn't written to. [NO_REMINDER] takes it away. */
    fun remind(event: BookEvent, lead: Int): Booked
}

/** A task with a time, beside the events. [id] is the one voice knows ("t12"). */
data class BookTask(val id: String, val title: String, val at: Long, val minutes: Int = 0)

/** Meru's own tasks, as the event rules need them. The arguments are those of voice's add_task and update_task. */
interface TaskBook {
    suspend fun timed(from: Long, until: Long): List<BookTask>
    suspend fun add(args: JSONObject, heard: List<String>): Outcome
    suspend fun change(id: String, args: JSONObject, heard: List<String>): Outcome
}

/** An answer, and how to take it back when it changed something. The undo's answer has `again` when it can be tried once more. */
class Outcome(val json: JSONObject, val undo: (suspend () -> JSONObject)? = null)

/** Times the way this phone shows them. */
interface EventWording {
    fun clock(at: Long): String
    /** Without "am" or "pm": "2:30". */
    fun short(at: Long): String
    fun range(begin: Long, end: Long): String
    /** "Today", "Thu 24 Dec", or "Thu 24 December" when [full]. */
    fun day(date: LocalDate, full: Boolean = false): String
}

/** Minutes before [start] that can still ring: a reminder that has passed moves to the start. Meru's tasks and events follow the same rule. */
internal fun ringable(lead: Int, start: Long, now: Long): Int = when {
    lead < 0 || start <= now -> NO_REMINDER
    start - lead * 60_000L <= now -> 0
    else -> lead
}
