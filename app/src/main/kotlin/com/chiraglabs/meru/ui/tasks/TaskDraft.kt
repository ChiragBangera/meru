package com.chiraglabs.meru.ui.tasks

import com.chiraglabs.meru.data.CHECKLIST_ENABLED_EMPTY
import com.chiraglabs.meru.data.ChecklistItem
import com.chiraglabs.meru.data.Lead
import com.chiraglabs.meru.data.MAX_CHECKLIST_ITEMS
import com.chiraglabs.meru.data.QuickAddParser
import com.chiraglabs.meru.data.RepeatParser
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TaskRepeat
import com.chiraglabs.meru.data.TaskTemplate
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.data.decodeChecklist
import com.chiraglabs.meru.data.encodeChecklist
import com.chiraglabs.meru.data.hasChecklistFeature
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Everything Quick add, Edit task and Repeat change before Save, worked out
 * without Compose. Pure and JVM-tested (TaskDraftTest).
 */
data class TaskDraft(
    val title: String = "",
    val notes: String = "",
    /** The day it's due; null = No date. */
    val day: LocalDate? = null,
    /** Minutes from midnight; null = All day. */
    val minute: Int? = null,
    val priority: Int = 1,
    val pinned: Boolean = false,
    val remind: Boolean = false,
    /** Minutes before its time that it rings, kept while [remind] is off. A task without a time rings at 9 am. */
    val before: Int = Lead.AT_START,
    val checklist: List<ChecklistItem> = emptyList(),
    /** The checklist shows on the card even with nothing in it yet. */
    val checklistOn: Boolean = false,
    val tagIds: Set<Long> = emptySet(),
    val repeat: TaskRepeat? = null,
    /** When it's done › Never ends. Never set together with [repeat]. */
    val neverEnds: Boolean = false,
    /** Its planned time was cleared. */
    val unplanned: Boolean = false,
) {
    val allDay: Boolean get() = day != null && minute == null

    val lead: Int get() = if (remind) before else Lead.NONE

    fun withLead(lead: Int): TaskDraft = if (lead == Lead.NONE) copy(remind = false) else copy(remind = true, before = lead)

    /** The usual reminder for a new task with a time; [usual] is null while the person hasn't been asked. */
    fun withUsual(usual: Int?): TaskDraft = if (day == null || minute == null) copy(remind = false) else withLead(usual ?: Lead.AT_START)

    /** When it's due, or null for No date. All day is that day's midnight. */
    fun due(zone: ZoneId = ZoneId.systemDefault()): Long? =
        day?.let { d -> (if (minute == null) d.atStartOfDay(zone) else d.atTime(minute / 60, minute % 60).atZone(zone)).toInstant().toEpochMilli() }

    /** Which of When it's done's three is on: a repeat is Comes back. */
    val whenDone: WhenDone get() = when {
        neverEnds -> WhenDone.NEVER
        repeat != null -> WhenDone.BACK
        else -> WhenDone.GONE
    }

    fun toTask(base: TaskEntity?, zone: ZoneId = ZoneId.systemDefault(), now: Long = System.currentTimeMillis()): TaskEntity {
        val due = due(zone)
        // A lead that has passed becomes the start, unless nothing about the reminder changed: then it has rung already.
        val same = base != null && base.dueAt == due && base.reminderEnabled == remind && (base.remindBefore ?: 0) == before
        val rings = if (same || !remind || due == null || minute == null) before else Lead.fit(before, due, now).let { if (it == Lead.NONE) before else it }
        val json = when {
            checklist.isNotEmpty() -> encodeChecklist(checklist.take(MAX_CHECKLIST_ITEMS))
            checklistOn -> CHECKLIST_ENABLED_EMPTY
            else -> "[]"
        }
        val t = (base ?: TaskEntity(title = "")).copy(
            title = title.trim(),
            notes = notes.trim(),
            dueAt = due,
            allDay = allDay,
            priority = priority,
            isPinned = pinned,
            reminderEnabled = remind && day != null,
            remindBefore = if (base != null && (base.remindBefore ?: 0) == rings) base.remindBefore else rings,
            checklistJson = json,
            neverEnds = neverEnds && repeat == null,
        ).let { if (unplanned) it.copy(plannedDay = null, plannedMinute = null, plannedMinutes = null, plannedRemind = false) else it }
        return repeat?.applyTo(t) ?: t.copy(recurrence = null, recurAfterDays = null)
    }

    /** "the date and the time": what Save would write, for "Save your changes?". */
    fun changesFrom(o: TaskDraft): List<String> = buildList {
        if (title.trim() != o.title.trim()) add("the title")
        if (notes.trim() != o.notes.trim()) add("the notes")
        if (checklist != o.checklist || checklistOn != o.checklistOn) add("the checklist")
        if (day != o.day) add("the date")
        if (minute != o.minute) add("the time")
        if (unplanned != o.unplanned) add("the planned time")
        if (repeat != o.repeat || neverEnds != o.neverEnds) add("when it's done")
        if (lead != o.lead) add("the reminder")
        if (priority != o.priority) add("the priority")
        if (tagIds != o.tagIds) add("the tags")
        if (pinned != o.pinned) add("pinning")
    }

    companion object {
        fun of(task: TaskEntity, tagIds: Set<Long>, zone: ZoneId = ZoneId.systemDefault()): TaskDraft {
            val due = task.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone) }
            return TaskDraft(
                title = task.title,
                notes = task.notes,
                day = due?.toLocalDate(),
                minute = if (due == null || task.allDay) null else due.hour * 60 + due.minute,
                priority = task.priority,
                pinned = task.isPinned,
                remind = task.reminderEnabled,
                before = task.remindBefore ?: Lead.AT_START,
                checklist = decodeChecklist(task.checklistJson),
                checklistOn = hasChecklistFeature(task.checklistJson),
                tagIds = tagIds,
                repeat = TaskRepeat.of(task),
                neverEnds = task.neverEnds,
            )
        }
    }
}

/**
 * Edit task › When it's done (widgets canvas, board 4), in place of Repeat:
 * [sub] under each choice, [home] under Add to home screen.
 */
enum class WhenDone(val label: String, val sub: String, val home: String) {
    GONE("Gone", "Leaves your list once it's done", "Until it's done"),
    NEVER("Never ends", "Tick the items, not the task. It stays.", "Stays there for good"),
    BACK("Comes back", "On a schedule, like rent on the 1st", "Moves on to the next one"),
}

/** Edit task › WHEN, top row. */
enum class DateChoice(val label: String) {
    TODAY("Today"), TOMORROW("Tomorrow"), WEEKEND("Weekend"), NEXT_MON("Next Mon"), CUSTOM("Custom…"), NONE("No date");

    /** The day this chip puts the task on; null for No date and Custom. */
    fun day(today: LocalDate): LocalDate? = when (this) {
        TODAY -> today
        TOMORROW -> today.plusDays(1)
        // The coming Saturday; on a weekend, today.
        WEEKEND -> if (today.dayOfWeek >= DayOfWeek.SATURDAY) today else today.with(TemporalAdjusters.next(DayOfWeek.SATURDAY))
        NEXT_MON -> today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        CUSTOM, NONE -> null
    }

    companion object {
        /** Which chip is lit for [day]; a day no chip names lights Custom. */
        fun of(day: LocalDate?, today: LocalDate): DateChoice =
            if (day == null) NONE else listOf(TODAY, TOMORROW, WEEKEND, NEXT_MON).firstOrNull { it.day(today) == day } ?: CUSTOM
    }
}

object TaskWords {
    /** WHEN's four times; the fifth chip is All day, the sixth any other time. */
    val TIMES = listOf(9 * 60, 13 * 60, 18 * 60, 21 * 60)

    private val SHORT_DATE = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
    private val MONTH_DAY = DateTimeFormatter.ofPattern("MMM d", Locale.US)

    /** "9 am" · "1 pm" · "6:30 pm" (18:30 on a 24-hour phone). */
    fun clock(minute: Int, is24: Boolean): String = clockWords(minute, is24)

    /** "6:00 pm": Quick add's read line always shows the minutes. */
    fun clockFull(minute: Int, is24: Boolean): String {
        if (is24) return clockWords(minute, true)
        val h = minute / 60
        val mm = (minute % 60).toString().padStart(2, '0')
        return "${if (h % 12 == 0) 12 else h % 12}:$mm ${if (h < 12) "am" else "pm"}"
    }

    /** "Today" · "Tomorrow" · "Sat" (this week) · "Tue, Oct 27". */
    fun day(d: LocalDate, today: LocalDate): String = when {
        d == today -> "Today"
        d == today.plusDays(1) -> "Tomorrow"
        d.isAfter(today) && d.isBefore(today.plusDays(7)) -> d.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }.take(3)
        else -> d.format(SHORT_DATE)
    }

    /** Quick add's date chip and read line: "Tomorrow, 6:00 pm" · "Fri" · "Date". */
    fun chip(draft: TaskDraft, today: LocalDate, is24: Boolean): String {
        val d = draft.day ?: return "Date"
        return day(d, today) + (draft.minute?.let { ", " + clockFull(it, is24) } ?: "")
    }

    /**
     * The line under WHEN: "Today at 6 pm · lands in the evening part of Today
     * and on the calendar" · "Saturday, all day · shows at the top of the day".
     */
    fun lands(draft: TaskDraft, today: LocalDate, is24: Boolean): String {
        val d = draft.day ?: return ""
        val name = day(d, today).let { if (it.length == 3) d.dayOfWeek.name.lowercase().replaceFirstChar { c -> c.uppercase() } else it }
        val m = draft.minute ?: return "$name, all day · shows at the top of the day"
        val part = when {
            m < 12 * 60 -> "morning"
            m < 17 * 60 -> "afternoon"
            else -> "evening"
        }
        return "$name at ${clock(m, is24)} · lands in the $part part of Today and on the calendar"
    }

    /** Remind me's line for a task without a time: "At 9 am on the day" · "No reminder". With one, see [leadLine][com.chiraglabs.meru.data.leadLine]. */
    fun remind(draft: TaskDraft, is24: Boolean): String =
        if (!draft.remind || draft.day == null) "No reminder" else "At ${clock(9 * 60, is24)} on the day"

    /** Repeat's line: "Weekly on Saturday · next one appears when this is done" · "Doesn't repeat". */
    fun repeatRow(repeat: TaskRepeat?): String =
        repeat?.let { it.rowWords() + " · next one appears when this is done" } ?: "Doesn't repeat"

    /** "monthly on the 6th, 6 pm": what Repeat understood from the typed line. */
    fun understood(repeat: TaskRepeat, minute: Int?, is24: Boolean): String =
        repeat.words().replaceFirstChar { it.lowercase() } + (minute?.let { ", " + clock(it, is24) } ?: "")

    /** "Nov 6 · Dec 6 · Jan 6". */
    fun nextThree(days: List<LocalDate>): String = days.joinToString(" · ") { it.format(MONTH_DAY) }

    /** "the date and the time" · "the date, the time and pinning". */
    fun joinChanges(changes: List<String>): String = when (changes.size) {
        0 -> "nothing"
        1 -> changes.first()
        else -> changes.dropLast(1).joinToString(", ") + " and " + changes.last()
    }
}

/** What Quick add read from the typed line: a date ("tomorrow 6pm") or a repeat ("every month on the 6th"). */
data class QuickRead(
    val title: String,
    val phrase: String,
    val day: LocalDate? = null,
    val minute: Int? = null,
    val repeat: TaskRepeat? = null,
) {
    companion object {
        fun of(text: String, now: LocalDateTime = LocalDateTime.now(), zone: ZoneId = ZoneId.systemDefault()): QuickRead? {
            RepeatParser.parse(text)?.let { r ->
                val first = firstDue(r.repeat, r.minute, now)
                return QuickRead(r.title, r.phrase, first, r.minute, r.repeat)
            }
            QuickAddParser.parse(text, now, zone)?.let { r ->
                val at = Instant.ofEpochMilli(r.dueAt).atZone(zone)
                return QuickRead(r.title, r.phrase, at.toLocalDate(), at.hour * 60 + at.minute)
            }
            return null
        }

        /** A new repeat's first one: the schedule's first day from today whose time hasn't passed. */
        fun firstDue(repeat: TaskRepeat, minute: Int?, now: LocalDateTime): LocalDate {
            val today = now.toLocalDate()
            if (repeat.freq == TaskRepeat.Freq.AFTER) return today
            val days = repeat.upcoming(today, today, 2)
            val first = days.firstOrNull() ?: return today
            val passed = first == today && minute != null && minute < now.hour * 60 + now.minute
            return if (passed) days.getOrNull(1) ?: first else first
        }
    }
}

/** Quick add's START FROM: the board's line under each, word for word. */
val TaskTemplate.note: String
    get() = when (id) {
        "shopping" -> "Shopping list · ${items.size} items: " + items.take(3).joinToString(", ") { it.lowercase() } + if (items.size > 3) " +${items.size - 3}. Tick them off on the card." else ". Tick them off on the card."
        "packing" -> "Packing list · passport & ID, wallet, charger, clothes, toiletries, medicines, tickets."
        "chores" -> "Weekend reset · laundry, dishes, vacuum, trash, water plants."
        "work" -> "Meeting prep · agenda, invite, notes, follow-ups."
        "movies" -> "Watchlist · an empty checklist for films and shows."
        "reading" -> "Reading list · an empty checklist for books and articles."
        else -> subtitle
    }
