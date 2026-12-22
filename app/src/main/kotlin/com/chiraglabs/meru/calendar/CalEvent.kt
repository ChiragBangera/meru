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
) {
    /** The calendar's own address. */
    val owner get() = key.substringAfter('\n')
}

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
    /** Marked "Free" in Google: shown, but the time is still yours. */
    val free: Boolean,
    val source: CalendarSource,
    val busyOnly: Boolean,
) {
    val key get() = "g:${source.id}:$id:$begin"

    // All-day events are dates, which Android stores at midnight UTC.
    private fun zoneFor(zone: ZoneId) = if (allDay) ZoneOffset.UTC else zone
    fun firstDate(zone: ZoneId): LocalDate = Instant.ofEpochMilli(begin).atZone(zoneFor(zone)).toLocalDate()
    fun lastDate(zone: ZoneId): LocalDate = Instant.ofEpochMilli(maxOf(begin, end - 1)).atZone(zoneFor(zone)).toLocalDate()
    fun on(date: LocalDate, zone: ZoneId): Boolean = date >= firstDate(zone) && date <= lastDate(zone)
}
