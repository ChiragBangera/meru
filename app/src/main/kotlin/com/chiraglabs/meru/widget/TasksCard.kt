package com.chiraglabs.meru.widget

import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.decodeChecklist
import com.chiraglabs.meru.ui.tasks.DueBucket
import com.chiraglabs.meru.ui.tasks.TaskList
import com.chiraglabs.meru.settings.TaskSortMode
import com.chiraglabs.meru.ui.tasks.TaskUi
import com.chiraglabs.meru.ui.tasks.TaskWords
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One row of the Tasks widget: a task with its tick, or a list that never ends with its chevron. */
data class TasksRow(
    val id: Long,
    val name: String,
    val sub: String,
    /** A list that never ends: a chevron, not a tick (board 2). */
    val list: Boolean,
    val done: Boolean,
    /** Added from the widget a moment ago: "just added" on a sunken row (board 3). */
    val fresh: Boolean = false,
)

data class TasksSection(val key: String, val label: String, val red: Boolean, val rows: List<TasksRow>)

/**
 * What the Tasks widget shows (widgets canvas, board 2): overdue, today, then
 * the rest, each group under its own label, the lists that never end after
 * them and what was done today last. Pure, so it's JVM-tested (TasksCardTest).
 */
data class TasksCard(
    /** "5 tasks today" · "1 overdue" · "All done today" · "Nothing due today". */
    val title: String,
    /** "MON · 1 OVERDUE" · "MON". */
    val stamp: String,
    val sections: List<TasksSection>,
    val dark: Boolean,
    val titleOverdue: Boolean,
) {
    val empty: Boolean get() = sections.isEmpty()

    /** [id] ticked or unticked where it is; the list sorts itself a beat later. */
    fun toggled(id: Long): TasksCard = copy(
        sections = sections.map { s -> s.copy(rows = s.rows.map { if (it.id == id && !it.list) it.copy(done = !it.done) else it }) },
    )

    companion object {
        private val DAY = DateTimeFormatter.ofPattern("EEE", Locale.US)
        private val MONTH_DAY = DateTimeFormatter.ofPattern("MMM d", Locale.US)

        fun of(
            tasks: List<TaskEntity>,
            today: LocalDate,
            is24: Boolean,
            dark: Boolean,
            fresh: Long? = null,
            zone: ZoneId = ZoneId.systemDefault(),
        ): TasksCard {
            val byDue = TaskList.comparator(TaskSortMode.DUE_DATE)
            fun ui(t: TaskEntity) = TaskUi(t, overdue = TaskList.isOverdue(t, today, zone), dueToday = TaskList.bucket(t, today, zone) == DueBucket.TODAY)
            fun date(t: TaskEntity) = t.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone) }
            fun time(t: TaskEntity) = date(t)?.takeIf { !t.allDay }?.let { TaskWords.clockFull(it.hour * 60 + it.minute, is24) }

            val open = tasks.filter { !it.done && !it.neverEnds }.map(::ui).sortedWith(byDue).map { it.task }
            fun row(t: TaskEntity, sub: String) = TasksRow(t.id, t.title, if (t.id == fresh) "just added" else sub, list = false, done = t.done, fresh = t.id == fresh)

            val overdue = open.filter { TaskList.bucket(it, today, zone) == DueBucket.OVERDUE }
            val dueToday = open.filter { TaskList.bucket(it, today, zone) == DueBucket.TODAY }
            val tomorrow = open.filter { date(it)?.toLocalDate() == today.plusDays(1) }
            val upcoming = open.filter { TaskList.bucket(it, today, zone) == DueBucket.UPCOMING && date(it)?.toLocalDate() != today.plusDays(1) }
            val someday = open.filter { TaskList.bucket(it, today, zone) == DueBucket.NO_DATE }
            val lists = tasks.filter { !it.done && it.neverEnds }.sortedWith(compareBy({ it.sortOrder }, { it.title.lowercase() }))
            val doneToday = tasks.filter { TaskList.doneOn(it, today, zone) }.sortedByDescending { it.completedAt ?: it.updatedAt }

            val sections = buildList {
                if (overdue.isNotEmpty()) add(TasksSection("overdue", "OVERDUE", red = true, rows = overdue.map { row(it, past(date(it)!!.toLocalDate(), today)) }))
                if (dueToday.isNotEmpty()) add(TasksSection("today", "TODAY", red = false, rows = dueToday.map { row(it, time(it).orEmpty()) }))
                if (tomorrow.isNotEmpty()) add(TasksSection("tomorrow", "TOMORROW", red = false, rows = tomorrow.map { row(it, time(it).orEmpty()) }))
                if (upcoming.isNotEmpty()) {
                    add(
                        TasksSection("upcoming", "UPCOMING", red = false, rows = upcoming.map { t ->
                            row(t, TaskWords.day(date(t)!!.toLocalDate(), today) + (time(t)?.let { ", $it" } ?: ""))
                        }),
                    )
                }
                if (someday.isNotEmpty()) add(TasksSection("someday", "SOMEDAY", red = false, rows = someday.map { row(it, "") }))
                if (lists.isNotEmpty()) add(TasksSection("lists", "NEVER ENDS", red = false, rows = lists.map { TasksRow(it.id, it.title, left(it), list = true, done = false) }))
                if (doneToday.isNotEmpty()) add(TasksSection("done", "DONE TODAY", red = false, rows = doneToday.map { row(it, "") }))
            }
            val n = dueToday.size
            val titleOverdue = n == 0 && overdue.isNotEmpty()
            // Today's were all ticked (and nothing's overdue): say so, like the Today widget's "All kept".
            val allDone = n == 0 && overdue.isEmpty() && doneToday.any { d -> date(d)?.toLocalDate()?.isAfter(today) == false }
            return TasksCard(
                title = when {
                    titleOverdue -> "${overdue.size} overdue"
                    allDone -> "All done today"
                    n == 0 -> "Nothing due today"
                    n == 1 -> "1 task today"
                    else -> "$n tasks today"
                },
                stamp = today.format(DAY).uppercase() + if (n > 0 && overdue.isNotEmpty()) " · ${overdue.size} OVERDUE" else "",
                sections = sections,
                dark = dark,
                titleOverdue = titleOverdue,
            )
        }

        /** An overdue day: "Sat" within the week gone, else "Nov 8". */
        internal fun past(d: LocalDate, today: LocalDate): String =
            if (!d.isBefore(today.minusDays(6))) d.format(DAY) else d.format(MONTH_DAY)

        /** "4 left" · "Nothing left" · "Empty so far": a list that never ends. */
        fun left(t: TaskEntity): String {
            val items = decodeChecklist(t.checklistJson)
            val left = items.count { !it.done }
            return when {
                items.isEmpty() -> "Empty so far"
                left == 0 -> "Nothing left"
                else -> "$left left"
            }
        }
    }
}
