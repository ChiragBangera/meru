package com.chiraglabs.meru.ui.tasks

import com.chiraglabs.meru.data.StageEntity
import com.chiraglabs.meru.data.Stages
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.settings.TaskBoardMode
import com.chiraglabs.meru.settings.TaskSortMode
import java.time.LocalDate
import java.time.ZoneId

/**
 * Board and Matrix (TasksBoard, TasksMatrix boards), worked out without
 * Compose: which column or square each task is in, the words on its card, and
 * what a drop changes. The same rows as the list, so List, Board and Matrix
 * always show the same tasks. Pure and JVM-tested.
 */

/** What a drop writes: a day (keeping the task's time of day), no date, or a priority. */
data class TaskPlacement(
    val day: LocalDate? = null,
    val clearDate: Boolean = false,
    val priority: Int? = null,
) {
    val isEmpty: Boolean get() = day == null && !clearDate && priority == null
}

/** Where a Board column puts what lands in it. */
sealed interface BoardTarget {
    data class Stage(val id: Long) : BoardTarget
    data class Due(val bucket: DueBucket) : BoardTarget
    data class Priority(val priority: Int) : BoardTarget
}

/**
 * One Board column. [dot] is a colour role: "ink", "ink2", "ink3",
 * "saffron" (Today only: it marks now) or "danger" (Overdue, High). Overdue takes no drops (nothing can be made
 * late on purpose).
 */
data class BoardColumn(
    val key: String,
    val name: String,
    val dot: String,
    val cards: List<TaskUi>,
    val target: BoardTarget,
    val droppable: Boolean = true,
    /** The stage behind a Your stages column, for its header's Edit stage. */
    val stage: StageEntity? = null,
)

object TaskBoard {
    /** The line under Your stages · By date · By priority. */
    fun modeNote(mode: TaskBoardMode): String = when (mode) {
        TaskBoardMode.STAGES -> "Columns you name. Tap a card to move it on, or hold and drag it anywhere."
        TaskBoardMode.DATE -> "Columns by when it is due. Dragging a card changes its date."
        TaskBoardMode.PRIORITY -> "Columns by priority. Dragging a card changes its priority."
    }

    fun columns(
        rows: List<TaskUi>,
        stages: List<StageEntity>,
        mode: TaskBoardMode,
        filter: TaskListFilter,
        sort: TaskSortMode,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<BoardColumn> {
        val shown = rows.filter { filter.matches(it, today, zone) }
        val cmp = TaskList.comparator(sort)
        fun ordered(list: List<TaskUi>): List<TaskUi> {
            val (done, open) = list.partition { it.task.done }
            return open.sortedWith(cmp) + done.sortedByDescending { it.task.completedAt ?: it.task.updatedAt }
        }
        return when (mode) {
            TaskBoardMode.STAGES -> Stages.ordered(stages).map { st ->
                BoardColumn(
                    key = "stage_${st.id}",
                    name = st.name,
                    dot = Stages.dot(st),
                    cards = ordered(shown.filter { Stages.of(it.task, stages) == st.id }),
                    target = BoardTarget.Stage(st.id),
                    stage = st,
                )
            }
            TaskBoardMode.DATE -> listOf(
                Triple(DueBucket.OVERDUE, "Overdue", "danger"),
                Triple(DueBucket.TODAY, "Today", "saffron"),
                Triple(DueBucket.UPCOMING, "Upcoming", "ink2"),
                Triple(DueBucket.NO_DATE, "Someday", "ink3"),
            ).map { (bucket, name, dot) ->
                BoardColumn(
                    key = "due_${bucket.name}",
                    name = name,
                    dot = dot,
                    cards = ordered(shown.filter { dateColumn(it, today, zone) == bucket }),
                    target = BoardTarget.Due(bucket),
                    droppable = bucket != DueBucket.OVERDUE,
                )
            }
            TaskBoardMode.PRIORITY -> listOf(Triple(2, "High", "danger"), Triple(1, "Medium", "ink2"), Triple(0, "Low", "ink3")).map { (p, name, dot) ->
                BoardColumn(
                    key = "p$p",
                    name = name,
                    dot = dot,
                    cards = ordered(shown.filter { it.task.priority.coerceIn(0, 2) == p }),
                    target = BoardTarget.Priority(p),
                )
            }
        }
    }

    /** By date: a task finished today sits in Today, whatever its date was. */
    private fun dateColumn(row: TaskUi, today: LocalDate, zone: ZoneId): DueBucket =
        if (row.task.done) DueBucket.TODAY else TaskList.bucket(row.task, today, zone)

    /** Tap a card on Your stages: on to the next column; Done goes back to the first. */
    fun nextStage(row: TaskUi, stages: List<StageEntity>): Long {
        val order = Stages.ordered(stages)
        val i = order.indexOfFirst { it.id == Stages.of(row.task, stages) }
        return order[(i + 1).mod(order.size)].id
    }

    /** True when dropping [row] on [column] would change nothing. */
    fun sameColumn(row: TaskUi, column: BoardColumn, stages: List<StageEntity>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Boolean =
        when (val t = column.target) {
            is BoardTarget.Stage -> Stages.of(row.task, stages) == t.id
            is BoardTarget.Due -> dateColumn(row, today, zone) == t.bucket
            is BoardTarget.Priority -> row.task.priority.coerceIn(0, 2) == t.priority
        }

    /** What a drop on a By date or By priority column writes. */
    fun placementFor(target: BoardTarget, today: LocalDate): TaskPlacement = when (target) {
        is BoardTarget.Due -> when (target.bucket) {
            DueBucket.TODAY -> TaskPlacement(day = today)
            DueBucket.UPCOMING -> TaskPlacement(day = today.plusDays(1))
            DueBucket.NO_DATE -> TaskPlacement(clearDate = true)
            DueBucket.OVERDUE -> TaskPlacement()
        }
        is BoardTarget.Priority -> TaskPlacement(priority = target.priority)
        is BoardTarget.Stage -> TaskPlacement()
    }

    /**
     * The due words on a card: "Fri, Oct 2" (late, in red), "Today 6 pm",
     * "Today", "Fri", "Wed, Oct 14", "Someday", "Done today". A Waiting card
     * with a note shows the note instead (what it waits on).
     */
    fun cardDue(row: TaskUi, today: LocalDate, is24: Boolean, waitingNote: Boolean, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = row.task
        if (t.done) return "Done today"
        if (waitingNote) t.notes.lineSequence().firstOrNull { it.isNotBlank() }?.let { return it.trim() }
        val due = t.dueAt ?: return "Someday"
        val d = TaskList.localDate(due, zone)
        return when {
            d.isBefore(today) -> d.format(TaskList.SHORT_DATE)
            d == today -> "Today" + if (t.allDay) "" else " " + clockWords(TaskList.minuteOf(due, zone), is24)
            else -> TaskList.dueWords(t, today, is24, zone)
        }
    }

    /** Waiting (the seeded stage 2) shows its note in place of the date. */
    fun showsWaitingNote(mode: TaskBoardMode, row: TaskUi, stages: List<StageEntity>): Boolean =
        mode == TaskBoardMode.STAGES && Stages.of(row.task, stages) == 2L && row.task.notes.isNotBlank()

}

/** The four squares, in reading order. */
enum class Quadrant(val title: String, val sub: String, val empty: String, val important: Boolean, val urgent: Boolean) {
    DO_NOW("Do now", "Today, before anything else", "Nothing urgent and important. A rare, good day.", true, true),
    PLAN_IT("Plan it", "Give it a time on the calendar", "Nothing to plan ahead.", true, false),
    SQUEEZE_IN("Squeeze in", "Quick, or hand it to someone", "Nothing small and pressing.", false, true),
    LET_GO("Let go", "Someday, or drop it", "Nothing to let go of.", false, false),
}

object TaskMatrix {

    /** "Fri, Nov 6" held together by no-break spaces: a narrow square puts the whole date on the second line. */
    private val MATRIX_LATE_DATE = java.time.format.DateTimeFormatter.ofPattern("EEE,\u00A0MMM\u00A0d", java.util.Locale.US)
    /** Important = High or Medium priority. */
    fun important(row: TaskUi): Boolean = row.task.priority >= 1

    /** Urgent = overdue or due by tomorrow. */
    fun urgent(row: TaskUi, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val due = row.task.dueAt ?: return false
        return !TaskList.localDate(due, zone).isAfter(today.plusDays(1))
    }

    fun quadrantOf(row: TaskUi, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Quadrant {
        val i = important(row)
        val u = urgent(row, today, zone)
        return Quadrant.entries.first { it.important == i && it.urgent == u }
    }

    /** Open tasks only: a ticked one leaves its square (with Undo). */
    fun squares(
        rows: List<TaskUi>,
        filter: TaskListFilter,
        sort: TaskSortMode,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Map<Quadrant, List<TaskUi>> {
        val open = rows.filter { !it.task.done && filter.matches(it, today, zone) }.sortedWith(TaskList.comparator(sort))
        val by = open.groupBy { quadrantOf(it, today, zone) }
        return Quadrant.entries.associateWith { by[it].orEmpty() }
    }

    /**
     * A drop from [from] to [to] changes only the axis it crosses. Up into
     * important: Low becomes Medium; down: Low. Into urgent: today (at its own
     * time); out of it: the day after tomorrow, the first day that isn't.
     */
    fun placementFor(row: TaskUi, from: Quadrant, to: Quadrant, today: LocalDate): TaskPlacement {
        val priority = when {
            to.important && !from.important -> maxOf(1, row.task.priority)
            !to.important && from.important -> 0
            else -> null
        }
        val day = when {
            to.urgent && !from.urgent -> today
            !to.urgent && from.urgent -> today.plusDays(2)
            else -> null
        }
        return TaskPlacement(day = day, priority = priority)
    }

    /** "Overdue · Fri, Oct 2" (the date never splits), "Today 6 pm", "Today · 2 of 5", "Thu", "Someday". */
    fun dueWords(row: TaskUi, today: LocalDate, is24: Boolean, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = row.task
        val list = if (row.checklistTotal > 0) " · ${row.checklistDone} of ${row.checklistTotal}" else ""
        val due = t.dueAt ?: return "Someday$list"
        val d = TaskList.localDate(due, zone)
        return when {
            // A square is about 120 dp of text: the date used to break after the month and
            // leave the day alone. It now moves to the second line whole, weekday kept.
            d.isBefore(today) -> "Overdue · " + d.format(MATRIX_LATE_DATE)
            d == today -> "Today" + (if (t.allDay) "" else " " + clockWords(TaskList.minuteOf(due, zone), is24)) + list
            else -> TaskList.dueWords(t, today, is24, zone) + list
        }
    }
}
