package com.chiraglabs.meru.ui.tasks

import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TaskRepeat
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.data.plannedFor
import com.chiraglabs.meru.data.timeOn
import com.chiraglabs.meru.settings.TaskGroupBy
import com.chiraglabs.meru.settings.TaskPinPlacement
import com.chiraglabs.meru.settings.TaskSortMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * The Tasks list (Tasks board), worked out without Compose: which rows go in
 * which group, in what order, and the words on each row. Pure and JVM-tested.
 *
 * Overdue (Build plan §6): open and due before today. A task due at 6 pm today
 * stays in Today after 6 pm.
 */
data class TaskUi(
    val task: TaskEntity,
    val overdue: Boolean,
    val dueToday: Boolean,
    val tags: List<TagEntity> = emptyList(),
    /** Checklist counters for the card's "2/5" pill; 0/0 when absent. */
    val checklistDone: Int = 0,
    val checklistTotal: Int = 0,
    /** Feature present even with zero items. */
    val hasChecklist: Boolean = false,
    /** A running-total habit this task's tag feeds ("+1 Problems solved"). */
    val linkedHabitId: Long? = null,
    val linkedHabitTitle: String? = null,
    val linkedHabitColorKey: String? = null,
) {
    val repeats: Boolean get() = task.recurrence != null || task.recurAfterDays != null
}

/** Chips under the search field. */
enum class TaskChip(val label: String) { ALL("All"), TODAY("Today"), UPCOMING("Upcoming"), REPEATING("Repeating") }

/** Where a task falls by date; also the View sheet's Due filter. */
enum class DueBucket(val label: String) { OVERDUE("Overdue"), TODAY("Today"), UPCOMING("Upcoming"), NO_DATE("No date") }

/** View and filter › FILTER. Empty sets mean "any". */
data class TaskListFilter(
    val due: Set<DueBucket> = emptySet(),
    val priorities: Set<Int> = emptySet(),
    val tagIds: Set<Long> = emptySet(),
) {
    val active: Int get() = due.size + priorities.size + tagIds.size

    fun matches(row: TaskUi, today: LocalDate, zone: ZoneId): Boolean =
        (due.isEmpty() || TaskList.dueBucket(row.task, today, zone) in due) &&
            (priorities.isEmpty() || row.task.priority in priorities) &&
            (tagIds.isEmpty() || row.tags.any { it.id in tagIds })
}

data class TaskListOptions(
    val groupBy: TaskGroupBy = TaskGroupBy.SECTIONS,
    val sort: TaskSortMode = TaskSortMode.DUE_DATE,
    val pins: TaskPinPlacement = TaskPinPlacement.TOP_OF_SCREEN,
    val chip: TaskChip = TaskChip.ALL,
    val filter: TaskListFilter = TaskListFilter(),
)

/** One group on the list: "OVERDUE · 1", "HIGH · 1 OF 3 DONE". */
data class TaskSection(
    val key: String,
    val label: String,
    val note: String,
    val rows: List<TaskUi>,
    val danger: Boolean = false,
    /** OVERDUE's "Move to today" footer. */
    val moveToToday: Boolean = false,
    /** Tag groups fold away. */
    val foldable: Boolean = false,
    /** The tag's dot, for tag groups. */
    val tag: TagEntity? = null,
)

object TaskList {
    /** A link shared into the task (Share to Meru puts it on the notes' first line). */
    fun linkOf(t: TaskEntity): String? =
        t.notes.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
            ?.takeIf { (it.startsWith("https://", true) || it.startsWith("http://", true)) && ' ' !in it }

    private const val DAY_MS = 86_400_000L

    fun localDate(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    /**
     * By date only; a done task keeps the bucket of its date. One with a planned day goes there,
     * unless its due date is over: planning it doesn't stop it being late.
     */
    fun bucket(t: TaskEntity, today: LocalDate, zone: ZoneId): DueBucket = bucketOf(dayOf(t, today, zone), today)

    /** By its due date alone: for what is late, for the Due filter, and for the Board, where a drop changes that date. */
    fun dueBucket(t: TaskEntity, today: LocalDate, zone: ZoneId): DueBucket = bucketOf(t.dueAt?.let { localDate(it, zone) }, today)

    private fun bucketOf(day: LocalDate?, today: LocalDate): DueBucket = when {
        day == null -> DueBucket.NO_DATE
        day.isBefore(today) -> DueBucket.OVERDUE
        day == today -> DueBucket.TODAY
        else -> DueBucket.UPCOMING
    }

    /** The day it's listed under. */
    fun dayOf(t: TaskEntity, today: LocalDate, zone: ZoneId): LocalDate? {
        val due = t.dueAt?.let { localDate(it, zone) }
        return if (due != null && due.isBefore(today)) due else t.plannedFor(today) ?: due
    }

    fun isOverdue(t: TaskEntity, today: LocalDate, zone: ZoneId): Boolean =
        !t.done && dueBucket(t, today, zone) == DueBucket.OVERDUE

    /** The dock's red count: open tasks due before today. */
    fun overdueCount(tasks: List<TaskEntity>, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        val today = localDate(nowMillis, zone)
        return tasks.count { isOverdue(it, today, zone) }
    }

    fun doneOn(t: TaskEntity, day: LocalDate, zone: ZoneId): Boolean =
        t.done && localDate(t.completedAt ?: t.updatedAt, zone) == day

    internal fun comparator(sort: TaskSortMode, today: LocalDate, zone: ZoneId): Comparator<TaskUi> {
        // An all-day task sorts after the timed ones on its day (Tasks board: 6 pm, 7:30 pm, then Today).
        val byDue = compareBy<TaskUi> { r ->
            val day = dayOf(r.task, today, zone)
            val planned = day?.let { r.task.timeOn(it, today, zone) }?.takeIf { it.planned }?.minute
            if (planned != null) day.atStartOfDay(zone).toInstant().toEpochMilli() + planned * 60_000L
            else r.task.dueAt?.let { if (r.task.allDay) it + DAY_MS - 1 else it } ?: Long.MAX_VALUE
        }
        return when (sort) {
            TaskSortMode.DUE_DATE -> byDue.thenByDescending { it.task.priority }.thenBy { it.task.title.lowercase() }
            TaskSortMode.PRIORITY -> compareByDescending<TaskUi> { it.task.priority }.then(byDue).thenBy { it.task.title.lowercase() }
            TaskSortMode.NAME -> compareBy<TaskUi> { it.task.title.lowercase() }.then(byDue)
        }
    }

    /**
     * The groups the list shows. [rows] holds every open task plus today's done
     * ones; a done row is drawn in its group only when [stayIds] holds it (ticked
     * on this visit, so it settles in place instead of jumping away). Other done
     * rows live in the Done today fold, not here.
     */
    fun sections(
        rows: List<TaskUi>,
        options: TaskListOptions,
        today: LocalDate,
        stayIds: Set<Long> = emptySet(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<TaskSection> {
        val shown = rows.filter { r ->
            (!r.task.done || r.task.id in stayIds) && options.filter.matches(r, today, zone) && when (options.chip) {
                TaskChip.ALL -> true
                TaskChip.TODAY -> bucket(r.task, today, zone).let { it == DueBucket.OVERDUE || it == DueBucket.TODAY }
                TaskChip.UPCOMING -> bucket(r.task, today, zone) == DueBucket.UPCOMING
                TaskChip.REPEATING -> r.repeats
            }
        }
        val pinsOnTop = options.pins == TaskPinPlacement.TOP_OF_SCREEN
        val cmp = comparator(options.sort, today, zone)
        val inGroup: Comparator<TaskUi> = if (pinsOnTop) cmp else compareByDescending<TaskUi> { it.task.isPinned }.then(cmp)
        fun sorted(list: List<TaskUi>) = list.sortedWith(inGroup)
        fun open(list: List<TaskUi>) = list.count { !it.task.done }

        val (pinned, rest) = if (pinsOnTop) shown.partition { it.task.isPinned } else emptyList<TaskUi>() to shown
        val out = mutableListOf<TaskSection>()
        if (pinned.isNotEmpty()) out += TaskSection("pinned", "Pinned", "${open(pinned)}", sorted(pinned))

        if (options.chip == TaskChip.REPEATING) {
            if (rest.isNotEmpty()) out += TaskSection("repeating", "Repeating", "${open(rest)}", sorted(rest))
            return out
        }
        when (options.groupBy) {
            TaskGroupBy.SECTIONS -> {
                val by = rest.groupBy { bucket(it.task, today, zone) }
                by[DueBucket.OVERDUE]?.let {
                    out += TaskSection("overdue", "Overdue", "${open(it)}", sorted(it), danger = true, moveToToday = open(it) > 0)
                }
                by[DueBucket.TODAY]?.let { out += TaskSection("today", "Today", "${open(it)}", sorted(it)) }
                by[DueBucket.UPCOMING]?.let { out += TaskSection("upcoming", "Upcoming", "${open(it)}", sorted(it)) }
                by[DueBucket.NO_DATE]?.let { out += TaskSection("someday", "Someday", "${open(it)}", sorted(it)) }
            }
            TaskGroupBy.PRIORITY -> {
                // "High, Medium, Low, each with its progress": today's done ones count.
                val doneToday = rows.filter { doneOn(it.task, today, zone) && options.filter.matches(it, today, zone) }
                listOf(2 to "High", 1 to "Medium", 0 to "Low").forEach { (p, name) ->
                    val body = rest.filter { it.task.priority == p }
                    val done = doneToday.count { it.task.priority == p && it.task.id !in stayIds }
                    val total = body.size + done
                    if (body.isNotEmpty()) {
                        out += TaskSection("p$p", name, "${done + body.count { it.task.done }} OF $total DONE", sorted(body), danger = p == 2)
                    }
                }
            }
            TaskGroupBy.TAGS -> {
                val tags = rest.flatMap { it.tags }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
                tags.forEach { tag ->
                    val body = rest.filter { r -> r.tags.any { it.id == tag.id } }
                    out += TaskSection("tag_${tag.id}", tag.name, "${open(body)}", sorted(body), foldable = true, tag = tag)
                }
                val untagged = rest.filter { it.tags.isEmpty() }
                if (untagged.isNotEmpty()) out += TaskSection("untagged", "No tag", "${open(untagged)}", sorted(untagged), foldable = true)
            }
            TaskGroupBy.NONE -> if (rest.isNotEmpty()) out += TaskSection("all", "All tasks", "${open(rest)}", sorted(rest))
        }
        return out
    }

    /** How many tasks the list would show with [filter], for "Show N tasks". */
    fun countFor(rows: List<TaskUi>, filter: TaskListFilter, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Int =
        rows.count { !it.task.done && filter.matches(it, today, zone) }

    // ── Words ─────────────────────────────────────────────────────────────

    private val WEEKDAY = DateTimeFormatter.ofPattern("EEE", Locale.US)
    internal val SHORT_DATE = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

    internal fun minuteOf(millis: Long, zone: ZoneId): Int =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalTime().let { it.hour * 60 + it.minute }

    /**
     * The due words on a row: "Fri, Oct 2 · 4 days late", "6 pm", "Today",
     * "Wed", "Thu 6 pm", "Wed, Oct 14", "No date".
     */
    fun dueWords(t: TaskEntity, today: LocalDate, is24: Boolean, zone: ZoneId = ZoneId.systemDefault()): String {
        val due = t.dueAt ?: return "No date"
        val d = localDate(due, zone)
        val time = if (t.allDay) null else clockWords(minuteOf(due, zone), is24)
        val days = ChronoUnit.DAYS.between(d, today)
        return when {
            days > 0 && !t.done -> d.format(SHORT_DATE) + " · " + if (days == 1L) "1 day late" else "$days days late"
            d == today -> time ?: "Today"
            days < 0 && days >= -6 -> d.format(WEEKDAY) + (time?.let { " $it" } ?: "")
            else -> d.format(SHORT_DATE) + (time?.let { " $it" } ?: "")
        }
    }

    /** "Planned 10:15 pm" · "Planned Wed 7 pm", and until midnight "Was planned for 10:15 pm". Null when it isn't planned. */
    fun plannedWords(t: TaskEntity, now: LocalDateTime, is24: Boolean): String? {
        val today = now.toLocalDate()
        val day = t.plannedFor(today) ?: return null
        val minute = t.plannedMinute ?: return null
        val at = clockWords(minute, is24)
        val over = day == today && now.hour * 60 + now.minute >= minute + (t.plannedMinutes ?: 0)
        return when {
            over -> "Was planned for $at"
            day == today -> "Planned $at"
            else -> "Planned " + day.format(if (ChronoUnit.DAYS.between(today, day) <= 6) WEEKDAY else SHORT_DATE) + " $at"
        }
    }

    /** On its own page: when it's planned for, and that this isn't when it's due. */
    fun plannedRow(t: TaskEntity, now: LocalDateTime, is24: Boolean): Pair<String, String>? {
        val today = now.toLocalDate()
        val day = t.plannedFor(today) ?: return null
        val minute = t.plannedMinute ?: return null
        val over = day == today && now.hour * 60 + now.minute >= minute + (t.plannedMinutes ?: 0)
        val on = if (day == today) "today" else com.chiraglabs.meru.plan.PlanWords.name(day, today)
        val length = t.plannedMinutes?.let { com.chiraglabs.meru.ui.calendar.lengthWords(it) }
        return (if (over) "Was planned" else "Planned") + " for $on, ${clockWords(minute, is24)}" to
            if (t.dueAt == null) length.orEmpty() else listOfNotNull(length?.let { "$it." }, "Doesn’t change when it’s due.").joinToString(" ")
    }

    /** When it's due, beside its planned time: "Due Wed", "Due 6 pm", "Fri, Oct 2 · 4 days late". Null without a date. */
    fun dueBesidePlan(t: TaskEntity, today: LocalDate, is24: Boolean, zone: ZoneId = ZoneId.systemDefault()): String? {
        if (t.dueAt == null) return null
        val words = dueWords(t, today, is24, zone)
        return if (isOverdue(t, today, zone)) words else "Due " + if (words == "Today") "today" else words
    }

    /** The kicker: "TUE, OCT 6 · 10 OPEN". */
    fun kicker(today: LocalDate, openCount: Int): String = today.format(SHORT_DATE).uppercase(Locale.US) + " · $openCount OPEN"

    /** "2 · Paid electricity bill, booked the cab". */
    fun doneTodayWords(titles: List<String>): String {
        if (titles.isEmpty()) return "0"
        val names = titles.take(2)
        val more = titles.size - names.size
        return "${titles.size} · " + names.joinToString(", ") + if (more > 0) " +$more" else ""
    }

    /** "yesterday 4 done · 128 in all". */
    fun logbookWords(yesterday: Int, all: Int): String =
        listOfNotNull(if (yesterday > 0) "yesterday $yesterday done" else null, "$all in all").joinToString(" · ")

    fun repeatWords(t: TaskEntity): String? = TaskRepeat.words(t)
}
