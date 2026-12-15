package com.chiraglabs.meru.data

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The detail line a Logbook entry keeps (Logbook board), written when the task
 * is finished so it reads the same later: "Monthly on the 4th · next on Nov 4",
 * "Checklist 5/5 · Milk, Eggs +3", "#leetcode · added +1 to Problems solved",
 * else the note's first line. When a checklist has more items than the line
 * shows, every name follows on a second line so search can find them.
 */
object LogbookDetail {

    fun line(
        task: TaskEntity,
        tagName: String?,
        linkedHabit: String?,
        next: LocalDate?,
        today: LocalDate,
    ): String? {
        val parts = mutableListOf<String>()
        TaskRepeat.words(task)?.let { words ->
            parts += if (next != null) "$words · next on ${day(next, today)}" else words
        }
        val items = decodeChecklist(task.checklistJson)
        if (items.isNotEmpty()) {
            val (done, total) = checklistProgress(items)
            val names = items.take(2).joinToString(", ") { it.title }
            parts += "Checklist $done/$total · $names" + if (items.size > 2) " +${items.size - 2}" else ""
        }
        if (tagName != null) {
            parts += "#$tagName" + if (linkedHabit != null) " · added +1 to $linkedHabit" else ""
        }
        if (parts.isEmpty()) {
            task.notes.lineSequence().firstOrNull { it.isNotBlank() }?.let { parts += it.trim().take(80) }
        }
        if (parts.isEmpty()) return null
        val shown = parts.joinToString(" · ")
        return if (items.size > 2) shown + "\n" + items.joinToString(", ") { it.title } else shown
    }

    /** The line as shown: everything before the search-only names. */
    fun shown(detail: String?): String? = detail?.substringBefore('\n')?.takeIf { it.isNotBlank() }

    /** "Nov 4", or "Nov 4, 2027" in another year. */
    fun day(date: LocalDate, today: LocalDate): String =
        date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "MMM d" else "MMM d, yyyy", Locale.getDefault()))
}
