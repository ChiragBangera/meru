package com.chiraglabs.meru.live

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A calendar in memory, for the pretend Meru and the tests. What can go wrong on a phone can be switched on here. */
class PretendEventBook(private val zone: ZoneId, private val onChange: () -> Unit = {}) : EventBook {
    class Row(var event: BookEvent, var lead: Int = NO_REMINDER, var guests: Int = 0, var hold: BookHold = BookHold.NONE, val yearly: Boolean = false, var ours: Int = NO_REMINDER)

    var state = BookState.READY
    val calendars = mutableListOf(BookPlace("sam@example.com\nwork", "Work", "sam@example.com", 0xFF3366CC.toInt()))
    /** Seen in Meru, but nothing can be put in them. */
    val seeOnly = mutableSetOf<String>()
    /** On the phone, and not shown in Meru. */
    val hiddenOnes = mutableListOf<BookPlace>()
    var picked: BookPlace? = calendars.first()
    val rows = mutableListOf<Row>()
    /** Names of calendars that can't be read. */
    val unread = mutableSetOf<String>()
    /** Names of calendars that aren't syncing; [stale] ones leave the time free. */
    val asleep = mutableSetOf<String>()
    val stale = mutableSetOf<String>()
    /** Notifications are off. */
    var quiet = false
    var refuseAdd: (BookDraft) -> Boolean = { false }
    /** The save works and its answer is lost: looking says so [blind] times. */
    var loseAnswer = false
    var blind = false
    var refuseReminder = false
    /** The phone doesn't answer an Undo. */
    var deaf = false
    /** Something someone else does between the look and the save. */
    var meanwhile: (() -> Unit)? = null
    private var next = 100L
    var writes = 0
        private set
    /** Each stretch that was looked at. */
    val looked = mutableListOf<LongRange>()

    fun calendar(name: String, account: String = "sam@example.com") = BookPlace("$account\n$name", name, account, 0xFF117755.toInt()).also { calendars += it }

    fun event(title: String, begin: Long, end: Long, calendar: BookPlace = calendars.first(), allDay: Boolean = false, place: String = "", repeats: String? = null,
        busyOnly: Boolean = false, hold: BookHold = if (repeats != null) BookHold.REPEATS else if (busyOnly) BookHold.BUSY else BookHold.NONE, lead: Int = NO_REMINDER): Row =
        Row(BookEvent(next++, title, begin, end, allDay, place, calendar, repeats, busyOnly), lead, hold = hold).also { rows += it }

    fun at(day: LocalDate, hour: Int, minute: Int = 0): Long = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    override fun state() = state
    override fun shown() = calendars.toList()
    override fun hidden() = hiddenOnes.toList()
    override fun places() = calendars.filter { it.key !in seeOnly }
    override fun picked() = picked?.takeIf { it in places() }
    override fun pick(place: BookPlace) { picked = place }

    override fun read(from: Long, until: Long): BookRead {
        looked += from..until
        if (state != BookState.READY) return BookRead(emptyList(), lost = true)
        return BookRead(rows.map { it.event }.filter { it.begin < until && it.end > from && it.calendar.name !in unread && it.calendar in calendars }.sortedBy { it.begin }, unread.toList(), asleep.toList(), stale.toList())
    }

    private fun row(id: Long) = rows.firstOrNull { it.event.id == id }
    private fun now(r: Row) = r.event.let { BookNow(it.title, it.place, it.begin, it.end, it.allDay, r.lead, r.guests, if (r.guests > 0) BookHold.GUESTS else r.hold, ours = r.ours) }
    override fun look(event: BookEvent) = row(event.id)?.let(::now)

    override fun add(place: BookPlace, draft: BookDraft): Booked {
        if (state != BookState.READY) return Booked.Refused(BookWhy.ACCESS)
        if (refuseAdd(draft)) return Booked.Refused(BookWhy.PHONE)
        val row = Row(BookEvent(next++, draft.title, draft.begin, draft.end, draft.allDay, draft.place, place, if (draft.yearly) "Every year" else null), yearly = draft.yearly)
        rows += row; writes++; onChange()
        return if (loseAnswer) unsure(row, draft) else saved(row, draft)
    }

    private fun unsure(row: Row, draft: BookDraft): Booked = Booked.Unsure {
        when { blind -> unsure(row, draft); row !in rows -> Booked.Refused(BookWhy.PHONE); else -> saved(row, draft) }
    }

    private fun saved(row: Row, draft: BookDraft): Booked {
        val then = now(row)
        val undo = { undo(row, then) { rows -= row } }
        if (draft.lead == NO_REMINDER) return Booked.Done(undo)
        if (refuseReminder) return Booked.NoReminder(undo) { (!refuseReminder).also { if (it) row.lead = draft.lead } }
        row.lead = draft.lead
        return Booked.Done(undo)
    }

    private fun undo(row: Row, saved: BookNow, back: () -> Unit): Back = when {
        deaf -> Back.NO_ANSWER
        row !in rows -> Back.GONE
        now(row).copy(lead = 0) != saved.copy(lead = 0) -> Back.CHANGED
        else -> { back(); onChange(); Back.DONE }
    }

    override fun remind(event: BookEvent, lead: Int): Booked {
        val row = row(event.id) ?: return Booked.Gone
        if (quiet && lead != NO_REMINDER) return Booked.Refused(BookWhy.QUIET)
        val before = row.ours
        row.ours = lead; onChange()
        return Booked.Done { row.ours = before; onChange(); Back.DONE }
    }

    override fun change(event: BookEvent, was: BookNow, to: BookEdit): Booked {
        meanwhile?.let { meanwhile = null; it() }
        if (state != BookState.READY) return Booked.Refused(BookWhy.ACCESS)
        val row = row(event.id) ?: return Booked.Gone
        val here = now(row)
        if (here.hold != BookHold.NONE) return Booked.Held(here)
        if (here != was) return Booked.Changed(here)
        val old = row.event to row.lead
        row.event = row.event.copy(title = to.title, place = to.place, begin = to.begin, end = to.end)
        writes++; onChange()
        val undo = { undo(row, BookNow(to.title, to.place, to.begin, to.end, here.allDay, 0)) { row.event = old.first; row.lead = old.second } }
        if (to.lead != null) {
            if (refuseReminder) return Booked.NoReminder(undo) { (!refuseReminder).also { if (it) row.lead = to.lead } }
            row.lead = to.lead
        }
        return Booked.Done(undo)
    }
}

/** A 24-hour phone, in English. */
class PlainWording(private val today: () -> LocalDate, private val zone: ZoneId) : EventWording {
    private fun time(at: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(at), zone).format(DateTimeFormatter.ofPattern("HH:mm"))
    override fun clock(at: Long) = time(at)
    override fun short(at: Long) = time(at)
    override fun range(begin: Long, end: Long) = if (end <= begin) time(begin) else time(begin) + "–" + time(end)
    override fun day(date: LocalDate, full: Boolean) = when (date) {
        today() -> "Today"
        today().plusDays(1) -> "Tomorrow"
        else -> date.format(DateTimeFormatter.ofPattern(if (full) "EEE d MMMM" else "EEE d MMM", Locale.ENGLISH))
    }
}
