package com.chiraglabs.meru.voice

import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarEditor
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.calendar.EventDraft
import com.chiraglabs.meru.calendar.EventEdit
import com.chiraglabs.meru.calendar.EventNow
import com.chiraglabs.meru.calendar.EventReminders
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.calendar.Hold
import com.chiraglabs.meru.calendar.Saved
import com.chiraglabs.meru.calendar.Sleep
import com.chiraglabs.meru.calendar.Undone
import com.chiraglabs.meru.calendar.Why
import com.chiraglabs.meru.data.Lead
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.live.Back
import com.chiraglabs.meru.live.BookDraft
import com.chiraglabs.meru.live.BookEdit
import com.chiraglabs.meru.live.BookEvent
import com.chiraglabs.meru.live.BookHold
import com.chiraglabs.meru.live.BookNow
import com.chiraglabs.meru.live.BookPlace
import com.chiraglabs.meru.live.BookRead
import com.chiraglabs.meru.live.BookState
import com.chiraglabs.meru.live.BookWhy
import com.chiraglabs.meru.live.Booked
import com.chiraglabs.meru.live.EventBook
import com.chiraglabs.meru.live.EventWording
import com.chiraglabs.meru.ui.calendar.CalendarModel
import com.chiraglabs.meru.ui.calendar.dayWords
import com.chiraglabs.meru.ui.calendar.rangeWords
import com.chiraglabs.meru.ui.calendar.repeatWords
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The calendars shown in Meru, for spoken requests: the same reading and the same careful
 * saving the Calendar screens use. It only translates. The rules are VoiceEvents'.
 */
class GoogleEventBook(
    private val google: GoogleCalendar,
    private val editor: CalendarEditor,
    /** Meru's own, for events that can only be seen. */
    private val reminders: EventReminders,
    /** Whether a reminder would be heard. */
    private val mayRing: () -> Boolean,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    /** Voice's own switch: [BookState.OFF], [BookState.ASK_AGAIN], or on. */
    private val voice: () -> BookState,
) : EventBook {
    override fun state(): BookState = voice().takeIf { it != BookState.READY } ?: when {
        !editor.allowed() -> BookState.NO_ACCESS
        google.choices.state.value.calendars.isEmpty() -> BookState.NO_CALENDARS
        else -> BookState.READY
    }

    private fun place(s: CalendarSource) = BookPlace(s.key, s.name, s.account, s.color, s.followed)

    override fun shown(): List<BookPlace> {
        val here = google.sources()
        return google.choices.state.value.calendars.mapNotNull { c -> here.firstOrNull { it.key == c.key }?.let(::place) }
    }

    override fun hidden(): List<BookPlace> {
        val shown = google.choices.state.value.calendars.map { it.key }.toSet()
        return google.sources().filter { it.key !in shown && (!it.canEdit || it.followed) }.map(::place)
    }

    override fun places() = editor.places().map(::place)
    override fun picked() = editor.target()?.let(::place)
    override fun pick(place: BookPlace) = google.choices.aim(place.key)

    override fun read(from: Long, until: Long): BookRead {
        val read = google.read(from, until)
        return BookRead(
            read.events.map { e -> BookEvent(e.id, e.title, e.begin, e.end, e.allDay, e.place, place(e.source), repeatWords(e.rule, e.firstDate(zone())), e.busyOnly, e.free, e.twins) },
            read.missing, read.asleep.filter { it.takesUp }.map { it.name }, read.asleep.filter { !it.takesUp && it.state != Sleep.NOTHING }.map { it.name }, lost = read.access == Access.OFF,
        )
    }

    /** The event for the editor, in a calendar that is still shown, and only "Busy" if that's what is shown now. */
    private fun event(e: BookEvent): CalEvent? {
        val choice = google.choices.state.value.calendars.firstOrNull { it.key == e.calendar.key } ?: return null
        val source = google.sources().firstOrNull { it.key == choice.key } ?: return null
        return CalEvent(e.id, e.begin, e.end, e.allDay, e.title, e.place, e.repeats, e.free, source, choice.busyOnly || source.sharedAsBusy, e.twins)
    }

    private fun now(e: CalEvent, n: EventNow) = BookNow(
        n.title.ifBlank { UNTITLED }, n.place, n.begin, n.end, n.allDay, n.lead, n.guests,
        when (n.hold) {
            Hold.NONE -> BookHold.NONE; Hold.REPEATS -> BookHold.REPEATS; Hold.GUESTS -> BookHold.GUESTS; Hold.OTHERS -> BookHold.OTHERS
            Hold.SEE_ONLY -> BookHold.SEE_ONLY; Hold.BUSY -> BookHold.BUSY; Hold.LONG -> BookHold.LONG; Hold.UNREAD -> BookHold.UNREAD
        }, token = n, ours = reminders.of(e.copy(begin = n.begin))?.lead ?: Lead.NONE,
    )

    override fun look(event: BookEvent): BookNow? {
        // Hidden since it was looked up: it isn't voice's to read any more, and that isn't "deleted".
        val e = event(event) ?: return BookNow(event.title, event.place, event.begin, event.end, event.allDay, Lead.NONE, hold = BookHold.UNREAD)
        return editor.open(e)?.let { now(e, it) }
    }

    override fun add(place: BookPlace, draft: BookDraft): Booked {
        val source = editor.places().firstOrNull { it.key == place.key } ?: return Booked.Refused(if (editor.allowed()) BookWhy.CALENDAR else BookWhy.ACCESS)
        val d = EventDraft(draft.title, draft.begin, draft.end, draft.allDay, draft.place, draft.lead, draft.yearly, draft.note)
        return added(editor.add(source, d), d)
    }

    private fun added(saved: Saved, d: EventDraft): Booked = when (saved) {
        is Saved.Done -> Booked.Done { back(editor.remove(saved.id, d)) }
        is Saved.NoReminder -> Booked.NoReminder({ back(editor.remove(saved.id, d)) }) { editor.remind(saved.id, d.lead) }
        is Saved.Unsure -> Booked.Unsure { added(editor.look(saved.trace), d) }
        is Saved.Refused -> Booked.Refused(why(saved.why))
        else -> Booked.Refused(BookWhy.PHONE)
    }

    override fun change(event: BookEvent, was: BookNow, to: BookEdit): Booked {
        val e = event(event) ?: return Booked.Refused(BookWhy.CALENDAR)
        val before = was.token as? EventNow ?: return Booked.Refused(BookWhy.PHONE)
        val title = if (to.title == UNTITLED && before.title.isBlank()) before.title else to.title
        fun edit(now: EventNow): EventEdit {
            val ours = now.alerts.filter { it.ours }
            // "No reminder" takes every pop-up away; another time changes the one that rings first.
            val leads = when {
                to.lead == null -> emptyMap()
                to.lead == Lead.NONE -> ours.associate { it.id to Lead.NONE }
                else -> ours.maxByOrNull { it.minutes }?.let { mapOf(it.id to to.lead!!) }.orEmpty()
            }
            return EventEdit(title, to.place, to.begin, to.end, leads, extra = to.lead?.takeIf { ours.isEmpty() } ?: Lead.NONE)
        }
        val saved = editor.change(e, before, edit(before))
        // Undo compares with the event as it is right after this save.
        var after = if (saved is Saved.Done || saved is Saved.NoReminder) editor.open(e) else null
        val undo = { after?.let { back(editor.putBack(e, before, it)) } ?: Back.NO_ANSWER }
        return when (saved) {
            is Saved.Done -> Booked.Done(undo)
            is Saved.NoReminder -> Booked.NoReminder(undo) {
                val now = editor.open(e)
                (now != null && editor.change(e, now, edit(now)) is Saved.Done).also { if (it) after = editor.open(e) }
            }
            is Saved.Changed -> Booked.Changed(now(e, saved.now))
            is Saved.Held -> Booked.Held(now(e, saved.now))
            Saved.Gone -> Booked.Gone
            is Saved.Refused -> Booked.Refused(why(saved.why))
            is Saved.Unsure -> Booked.Refused(BookWhy.UNCLEAR)
        }
    }

    override fun remind(event: BookEvent, lead: Int): Booked {
        val e = event(event) ?: return Booked.Refused(BookWhy.CALENDAR)
        if (lead >= 0 && !mayRing()) return Booked.Refused(BookWhy.QUIET)
        val before = reminders.of(e)?.lead ?: Lead.NONE
        reminders.set(e, lead)
        return Booked.Done { reminders.set(e, before); Back.DONE }
    }

    private fun back(u: Undone) = when (u) { Undone.DONE -> Back.DONE; Undone.GONE -> Back.GONE; Undone.CHANGED -> Back.CHANGED; Undone.NO_ANSWER -> Back.NO_ANSWER }
    private fun why(w: Why) = when (w) { Why.ACCESS -> BookWhy.ACCESS; Why.CALENDAR -> BookWhy.CALENDAR; Why.PHONE -> BookWhy.PHONE; Why.UNCLEAR -> BookWhy.UNCLEAR }

    private companion object { const val UNTITLED = "(No title)" }
}

/** Times the way Meru's own calendar writes them, on this phone's clock. */
class PhoneWording(private val now: () -> Long, private val zone: () -> ZoneId, private val is24: () -> Boolean) : EventWording {
    override fun clock(at: Long) = clockWords(CalendarModel.minuteOf(at, at, zone()), is24())
    override fun short(at: Long) = clock(at).removeSuffix(" am").removeSuffix(" pm")
    override fun range(begin: Long, end: Long) = rangeWords(begin, end, is24(), zone())
    override fun day(date: LocalDate, full: Boolean): String {
        val today = java.time.Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate()
        val words = dayWords(date, today)
        return if (!full || date == today || date == today.plusDays(1)) words else date.format(DateTimeFormatter.ofPattern("EEE d MMMM", Locale.getDefault()))
    }
}
