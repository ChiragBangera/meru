package com.chiraglabs.meru.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How long before something starts its reminder rings, in minutes. Tasks and Google events share these rules. */
object Lead {
    const val NONE = -1
    const val AT_START = 0
    /** Offered first when nothing has been chosen yet. */
    const val SUGGESTED = 10

    /** What tapping the button goes through, in order; then back to the first. */
    val steps = listOf(30, 15, 10, 5, AT_START, NONE)

    /** A lead of another size (set in Google, or by voice) joins the steps at the next shorter one. */
    fun next(lead: Int): Int = if (lead == NONE) steps.first() else steps.first { it < lead }

    fun words(lead: Int): String = when {
        lead < 0 -> "No reminder"
        lead == AT_START -> "When it starts"
        lead % DAY == 0 -> (lead / DAY).let { if (it == 1) "1 day before" else "$it days before" }
        lead < 60 -> "$lead min before"
        lead % 60 == 0 -> "${lead / 60} h before"
        else -> "${lead / 60} h ${lead % 60} m before"
    }

    /** What can still ring: a lead that has passed becomes the start, and a start that has passed never rings. */
    fun fit(lead: Int, start: Long, now: Long): Int = when {
        lead < 0 || start <= now -> NONE
        start - lead * 60_000L <= now -> AT_START
        else -> lead
    }

    /** One tap on the button from what it shows now, past the leads that can't ring any more. */
    fun step(lead: Int, start: Long, now: Long): Int = generateSequence(next(fit(lead, start, now)), ::next).first { it == NONE || fit(it, start, now) == it }

    fun at(lead: Int, start: Long): Long? = if (lead < 0) null else start - lead * 60_000L

    private const val DAY = 24 * 60
}

/** The task at a new time, with the reminder it can still have. */
fun TaskEntity.movedTo(due: Long, now: Long): TaskEntity {
    val before = (remindBefore ?: 0).takeIf { it <= 0 || Lead.fit(it, due, now) != Lead.AT_START } ?: Lead.AT_START
    return copy(dueAt = due, remindBefore = if (before == (remindBefore ?: 0)) remindBefore else before)
}

/** The line under "Remind me": when it rings and who rings it, or why it can't be what was [asked]. */
fun leadLine(asked: Int, start: Long, now: Long, is24: Boolean, by: String, zone: ZoneId = ZoneId.systemDefault()): String {
    val lead = Lead.fit(asked, start, now)
    val at = Lead.at(lead, start) ?: return if (asked < 0) "Nothing will ring" else "It has already started, so nothing will ring"
    val rings = Instant.ofEpochMilli(at).atZone(zone)
    val clock = clockWords(rings.hour * 60 + rings.minute, is24)
    if (lead != asked) return "${Lead.words(asked)} has passed, so at $clock"
    val first = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
    val day = when (rings.toLocalDate()) {
        first -> ""
        first.minusDays(1) -> " the day before"
        else -> " on " + rings.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
    }
    return "At $clock$day, by $by"
}
