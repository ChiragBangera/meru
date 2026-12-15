package com.chiraglabs.meru.ui.tasks

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Search (Search board), worked out without Compose: titles, notes, checklist
 * items and the Logbook. Hits whose title (or, failing that, note) has a word
 * starting with the query are MATCHES; the rest only contain it.
 */
object TaskSearch {

    enum class Show(val label: String) { ALL("All"), OPEN("Open"), DONE("Done") }

    /** Text split around the match: before, match, after. */
    data class Marked(val before: String, val match: String, val after: String)

    data class Hit(
        /** Open or done today: opens in the editor. Null for a Logbook-only entry. */
        val taskId: Long?,
        val title: Marked,
        /** The note or checklist item that matched, when the title didn't. */
        val note: Marked?,
        val meta: String,
        val done: Boolean,
        val overdue: Boolean,
        val best: Boolean,
    )

    /** A finished entry from the Logbook (its task may be gone). */
    data class Done(val taskId: Long?, val title: String, val detail: String?, val completedAt: Long)

    private val DAY = DateTimeFormatter.ofPattern("MMM d", Locale.US)

    fun mark(text: String, needle: String): Marked? {
        val i = text.lowercase(Locale.US).indexOf(needle)
        if (i < 0) return null
        return Marked(text.substring(0, i), text.substring(i, i + needle.length), text.substring(i + needle.length))
    }

    private fun wordStart(text: String, needle: String) =
        text.lowercase(Locale.US).split(Regex("[^\\p{L}\\p{N}]+")).any { it.isNotEmpty() && it.startsWith(needle) }

    fun search(
        query: String,
        show: Show,
        rows: List<TaskUi>,
        logbook: List<Done>,
        today: LocalDate,
        is24: Boolean,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Hit> {
        val needle = query.trim().lowercase(Locale.US)
        if (needle.isEmpty()) return emptyList()
        val hits = mutableListOf<Hit>()
        val shownIds = mutableSetOf<Long>()
        if (show != Show.DONE) {
            rows.filter { !it.task.done }.forEach { r ->
                hitFor(r.task.title, r.task.notes, checklistTitles(r), needle)?.let { (title, note, best) ->
                    shownIds += r.task.id
                    val due = r.task.dueAt?.let { TaskList.localDate(it, zone) }
                    val words = TaskList.dueWords(r.task, today, is24, zone).let {
                        if (due == today && !r.task.allDay) "Today $it" else it
                    }
                    val meta = listOfNotNull(
                        if (r.overdue) "Overdue · " + words.substringBefore(" · ") else words,
                        TaskList.repeatWords(r.task),
                    ).joinToString(" · ")
                    hits += Hit(r.task.id, title, note, meta, done = false, overdue = r.overdue, best = best)
                }
            }
        }
        if (show != Show.OPEN) {
            // Done today: still a task row, with its completion time.
            rows.filter { it.task.done }.forEach { r ->
                hitFor(r.task.title, r.task.notes, checklistTitles(r), needle)?.let { (title, note, best) ->
                    shownIds += r.task.id
                    hits += Hit(r.task.id, title, note, "Done today", done = true, overdue = false, best = best)
                }
            }
            logbook.filter { it.taskId == null || it.taskId !in shownIds }.forEach { d ->
                hitFor(d.title, "", logbookLines(d.detail), needle)?.let { (title, note, best) ->
                    val day = TaskList.localDate(d.completedAt, zone).format(DAY)
                    hits += Hit(null, title, note, "Done $day · Logbook", done = true, overdue = false, best = best)
                }
            }
        }
        return hits
    }

    /** The shown detail line, then each checklist name kept for search. */
    private fun logbookLines(detail: String?): List<String> {
        if (detail == null) return emptyList()
        val shown = detail.substringBefore('\n')
        val names = detail.substringAfter('\n', "").split(", ").filter { it.isNotBlank() }
        return listOf(shown) + names
    }

    private fun checklistTitles(r: TaskUi): List<String> =
        com.chiraglabs.meru.data.decodeChecklist(r.task.checklistJson).map { it.title }

    private fun hitFor(title: String, note: String, items: List<String>, needle: String): Triple<Marked, Marked?, Boolean>? {
        val inTitle = mark(title, needle)
        if (inTitle != null) return Triple(inTitle, null, wordStart(title, needle))
        val noteLine = note.lineSequence().firstOrNull { it.lowercase(Locale.US).contains(needle) }
        val other = noteLine ?: items.firstOrNull { it.lowercase(Locale.US).contains(needle) } ?: return null
        val marked = mark(other, needle) ?: return null
        return Triple(Marked(title, "", ""), marked, wordStart(other, needle))
    }

    /** "MATCHES · 1", "ALSO CONTAINS “RENT” · 2". */
    fun groups(query: String, hits: List<Hit>): List<Pair<String, List<Hit>>> {
        val (best, also) = hits.partition { it.best }
        return listOfNotNull(
            if (best.isNotEmpty()) "MATCHES · ${best.size}" to best else null,
            if (also.isNotEmpty()) "ALSO CONTAINS “${query.trim().uppercase(Locale.US)}” · ${also.size}" to also else null,
        )
    }

    /** Recent searches, newest first, three kept. */
    fun remember(recent: List<String>, query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return recent
        return (listOf(q) + recent.filter { !it.equals(q, ignoreCase = true) }).take(3)
    }
}
