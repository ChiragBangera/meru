package com.chiraglabs.meru.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * A Google calendar on this phone. [key] says which one it is by its account and address:
 * Android's own row number changes when an account is added again.
 */
data class CalendarSource(
    val id: Long,
    val key: String,
    val account: String,
    val name: String,
    val color: Int,
    val canEdit: Boolean,
    /** Off in Android's settings: the calendar is listed but its events don't arrive. */
    val syncOn: Boolean,
    /** The owner shares only when they're busy, so there are no titles to show. */
    val sharedAsBusy: Boolean = false,
    /** Google has only its link for a name, so [name] is the link's site. */
    val nameless: Boolean = false,
) {
    /** The calendar's own address. */
    val owner get() = key.substringAfter('\n')
    /** Google keeps it up to date from a link, like a football season. */
    val followed get() = followsLink(key)
}

/** Google gives a calendar it follows from a link an address of this kind. */
internal fun followsLink(key: String) = key.endsWith("@import.calendar.google.com")

/** One time an event happens. Held only while it's on screen: Meru never stores it. */
data class CalEvent(
    val id: Long,
    val begin: Long,
    /** The first moment after it. */
    val end: Long,
    val allDay: Boolean,
    val title: String,
    val place: String,
    val rule: String?,
    /** Marked "Free" in Google, or in a calendar that doesn't take up time: shown, but the time is still yours. */
    val free: Boolean,
    val source: CalendarSource,
    val busyOnly: Boolean,
    /** Identical events that aren't shown because this one is. */
    val twins: List<Long> = emptyList(),
) {
    val key get() = "g:${source.id}:$id:$begin"

    // All-day events are dates, which Android stores at midnight UTC.
    private fun zoneFor(zone: ZoneId) = if (allDay) ZoneOffset.UTC else zone
    fun firstDate(zone: ZoneId): LocalDate = Instant.ofEpochMilli(begin).atZone(zoneFor(zone)).toLocalDate()
    fun lastDate(zone: ZoneId): LocalDate = Instant.ofEpochMilli(maxOf(begin, end - 1)).atZone(zoneFor(zone)).toLocalDate()
    fun on(date: LocalDate, zone: ZoneId): Boolean = date >= firstDate(zone) && date <= lastDate(zone)
}
