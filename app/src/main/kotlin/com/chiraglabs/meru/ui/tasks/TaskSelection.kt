package com.chiraglabs.meru.ui.tasks

import com.chiraglabs.meru.data.TaskEntity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Edit N tasks › DUE DATE (TaskBatch board). */
enum class BatchDate(val label: String) {
    NO_CHANGE("No change"),
    TODAY("Today"),
    TOMORROW("Tomorrow"),
    NEXT_WEEK("Next week"),
    PICK("Pick a date…"),
    CLEAR("Clear date"),
}

/** What the Edit N tasks sheet will do; "No change" everywhere does nothing. */
data class BatchEdit(
    val date: BatchDate = BatchDate.NO_CHANGE,
    /** The day Pick a date… chose. */
    val picked: LocalDate? = null,
    /** 0 Low, 1 Medium, 2 High; null = No change. */
    val priority: Int? = null,
    val addTag: Long? = null,
    val removeTag: Long? = null,
) {
    /** The day the tasks move to; null for No change and Clear date. */
    fun day(today: LocalDate): LocalDate? = when (date) {
        BatchDate.NO_CHANGE, BatchDate.CLEAR -> null
        BatchDate.TODAY -> today
        BatchDate.TOMORROW -> today.plusDays(1)
        BatchDate.NEXT_WEEK -> today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        BatchDate.PICK -> picked
    }

    val isEmpty: Boolean
        get() = (date == BatchDate.NO_CHANGE || (date == BatchDate.PICK && picked == null)) &&
            priority == null && addTag == null && removeTag == null
}

/** What Apply changed, for Undo. */
data class BatchUndo(
    val placed: List<TaskEntity> = emptyList(),
    val addTag: Long? = null,
    val added: Set<Long> = emptySet(),
    val removeTag: Long? = null,
    val removed: Set<Long> = emptySet(),
)

/** Selection and the batch words (TaskBatch board). */
object TaskSelection {

    val PRIORITIES = listOf(null to "No change", 0 to "Low", 1 to "Medium", 2 to "High")

    /** Open tasks can be picked; Done today rows can't. */
    fun canPick(row: TaskUi): Boolean = !row.task.done

    fun toggle(picked: Set<Long>, id: Long): Set<Long> = if (id in picked) picked - id else picked + id

    /** Select all picks every open task shown; Select none once they all are. */
    fun allPicked(picked: Set<Long>, shown: List<TaskUi>): Boolean {
        val ids = shown.filter(::canPick).map { it.task.id }
        return ids.isNotEmpty() && picked.containsAll(ids)
    }

    fun selectAll(picked: Set<Long>, shown: List<TaskUi>): Set<Long> =
        if (allPicked(picked, shown)) emptySet() else shown.filter(::canPick).map { it.task.id }.toSet()

    /** Only what's still on the list stays picked. */
    fun prune(picked: Set<Long>, rows: List<TaskUi>): Set<Long> {
        val open = rows.filter(::canPick).map { it.task.id }.toSet()
        return picked intersect open
    }

    fun tasks(n: Int): String = if (n == 1) "1 task" else "$n tasks"

    /** "Fri, Oct 23" for a picked day, the board's label otherwise. */
    fun dateLabel(date: BatchDate, picked: LocalDate?): String =
        if (date == BatchDate.PICK && picked != null) picked.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())) else date.label

    fun doneWords(n: Int): String = tasks(n) + " done"

    fun deletedWords(n: Int): String = "Deleted " + tasks(n)

    /**
     * Apply's snackbar: "Moved 3 tasks to tomorrow", "3 tasks set to High",
     * "Tagged 3 tasks #home", "Took #home off 2 tasks"; "Changed 3 tasks" when
     * more than one thing changed.
     */
    fun appliedWords(n: Int, edit: BatchEdit, today: LocalDate, tagName: (Long) -> String?): String {
        val parts = mutableListOf<String>()
        val day = edit.day(today)
        if (edit.date == BatchDate.CLEAR) parts += "Cleared the date on " + tasks(n)
        else if (day != null) parts += "Moved " + tasks(n) + " to " + dayWords(edit.date, day, today)
        edit.priority?.let { p -> parts += tasks(n) + " set to " + PRIORITIES.first { it.first == p }.second }
        edit.addTag?.let { parts += "Tagged " + tasks(n) + " #" + (tagName(it) ?: "tag") }
        edit.removeTag?.let { parts += "Took #" + (tagName(it) ?: "tag") + " off " + tasks(n) }
        return if (parts.size == 1) parts.single() else "Changed " + tasks(n)
    }

    private fun dayWords(date: BatchDate, day: LocalDate, today: LocalDate): String = when {
        day == today -> "today"
        day == today.plusDays(1) -> "tomorrow"
        date == BatchDate.NEXT_WEEK -> "next week"
        else -> day.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
    }
}
