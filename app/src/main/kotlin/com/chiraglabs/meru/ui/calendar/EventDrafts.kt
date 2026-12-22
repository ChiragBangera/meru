package com.chiraglabs.meru.ui.calendar

import android.provider.CalendarContract.Reminders
import com.chiraglabs.meru.calendar.Alert
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.calendar.EventDraft
import com.chiraglabs.meru.calendar.EventNow
import com.chiraglabs.meru.calendar.Hold
import com.chiraglabs.meru.data.Lead
import com.chiraglabs.meru.data.clockWords
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Times and words for adding, changing and moving events, worked out without Compose (EventSheetWordsTest). */

/** What the clock reads, [minute] minutes into [day], as a moment. Past midnight is the next day; clocks changing don't shift it. */
fun clockMoment(day: Long, minute: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
    CalendarModel.localDate(day, zone).atStartOfDay().plusMinutes(minute.toLong()).atZone(zone).toInstant().toEpochMilli()

/** An all-day event's first moment: midnight UTC, whatever the phone's zone. */
fun allDayMoment(date: LocalDate): Long = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** Minutes from one time to another; an earlier end is the next day's. Null when they're the same. */
fun lengthTo(start: Int, end: Int): Int? = Math.floorMod(end - start, 24 * 60).takeIf { it > 0 }

/** The event at a new time, as long as it is now. */
fun movedTo(now: EventNow, day: Long, minute: Int, zone: ZoneId = ZoneId.systemDefault()): Pair<Long, Long> =
    clockMoment(day, minute, zone).let { it to it + (now.end - now.begin) }

private fun clock(at: Long, is24: Boolean, zone: ZoneId) = clockWords(CalendarModel.minuteOf(at, at, zone), is24)

/** "Reminder 1:50 pm" or "No reminder". */
fun reminderAt(lead: Int, begin: Long, is24: Boolean, zone: ZoneId): String = Lead.at(lead, begin)?.let { "Reminder " + clock(it, is24, zone) } ?: "No reminder"

/** Under "Prepare slides added to Work": its time and reminder, or that Google hasn't heard yet. */
fun addedWords(draft: EventDraft, today: LocalDate, is24: Boolean, online: Boolean, zone: ZoneId = ZoneId.systemDefault()): String {
    if (!online) return "Saved on this phone. Google gets it once you’re online."
    val whole = CalEvent(0, draft.begin, draft.end, draft.allDay, "", "", null, false, NOWHERE, false).whenWords(today, is24, zone)
    val time = if (draft.allDay) whole else whole.removePrefix("Today, ") + " · " + reminderAt(draft.lead, draft.begin, is24, zone).replaceFirstChar(Char::lowercase).replace("reminder ", "reminder at ")
    return time
}

/**
 * Whether Meru offers to ring for [event] itself: only where neither Meru nor the person can give it
 * a reminder in Google, and Google has none on it. One that's [set] stays, so it can be taken away.
 */
fun meruRings(event: CalEvent, now: EventNow?, set: Boolean, at: Long): Boolean = when {
    event.allDay || event.begin <= at || now == null -> false
    set -> true
    else -> !event.busyOnly && now.hold == Hold.SEE_ONLY && now.alerts.isEmpty()
}

/** The first tap on "No reminder": the usual one, or ten minutes if there's none to go by, or when it starts if that has passed. */
fun firstLead(usual: Int?, start: Long, now: Long): Int = Lead.fit(usual?.takeIf { it >= 0 } ?: Lead.SUGGESTED, start, now)

private val NOWHERE = CalendarSource(0, "", "", "", 0, canEdit = false, syncOn = false)

/** Why some shown calendars aren't offered for new events. */
fun unlistedWords(shown: List<CalendarSource>): String {
    fun names(list: List<CalendarSource>) = list.map { it.name }.let { if (it.size > 1) it.dropLast(1).joinToString(", ") + " and " + it.last() else it.first() }
    val seen = shown.filter { !it.canEdit }
    val off = shown.filter { it.canEdit && !it.syncOn }
    return listOfNotNull(
        seen.takeIf { it.isNotEmpty() }?.let { names(it) + if (it.size == 1) " isn’t listed because it can only be seen." else " aren’t listed because they can only be seen." },
        off.takeIf { it.isNotEmpty() }?.let { names(it) + if (it.size == 1) " isn’t listed because its sync is off on this phone." else " aren’t listed because their sync is off on this phone." },
    ).joinToString(" ")
}

/** A reminder as an event's details show it: how long before, then when and how. */
fun alertWords(alert: Alert, begin: Long, allDay: Boolean, is24: Boolean, zone: ZoneId): Pair<String, String> {
    if (alert.minutes < 0) return "The calendar’s usual one" to "Set in Google"
    // An all-day event starts at midnight on the phone's own clock.
    val start = if (allDay) Instant.ofEpochMilli(begin).atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli() else begin
    val how = when (alert.method) {
        Reminders.METHOD_EMAIL -> "By email"
        Reminders.METHOD_SMS -> "By text"
        else -> "At " + clock(start - alert.minutes * 60_000L, is24, zone) + ", by Google"
    }
    return Lead.words(alert.minutes) to how
}

/** A reminder Meru doesn't change, while editing. */
fun leftAlone(alert: Alert): Pair<String, String> = when {
    alert.minutes < 0 -> "The calendar’s usual reminder"
    else -> Lead.words(alert.minutes)
} to when (alert.method) { Reminders.METHOD_EMAIL -> "By email, set in Google. Meru leaves it."; Reminders.METHOD_SMS -> "By text, set in Google. Meru leaves it."; else -> "Set in Google. Meru leaves it." }

/** Why this event is changed in Google Calendar, and what's better there. Null when Meru can change it. */
fun holdWords(hold: Hold, guests: Int): Pair<String, String>? = when (hold) {
    Hold.NONE -> null
    Hold.REPEATS -> "It repeats, so change it in Google Calendar" to "There you can pick just this day or all of them."
    Hold.GUESTS -> when (guests) {
        0 -> "It’s shared with others or a room"
        1 -> "1 other person is invited"
        else -> "$guests people are invited"
    } to "Google Calendar lets you choose whether to tell them."
    Hold.OTHERS -> "Someone else made this event" to "Change your own copy in Google Calendar."
    Hold.SEE_ONLY -> "You can see this calendar but not change it" to ""
    Hold.BUSY -> "Meru shows only “Busy” for this calendar" to "Open it in Google Calendar to see or change it."
    Hold.LONG -> "It lasts a day or more, so change it in Google Calendar" to ""
    Hold.UNREAD -> "Meru couldn’t read this event just now" to "It’s still in Google Calendar."
}
