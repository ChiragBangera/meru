package com.chiraglabs.meru.ui.tasks

import com.chiraglabs.meru.data.LogbookDetail
import com.chiraglabs.meru.data.clockWords
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One day of the Logbook: "YESTERDAY ······ 4 DONE". */
data class LogbookDay(val label: String, val count: String, val rows: List<LogbookRow>)

data class LogbookRow(val id: Long, val title: String, val detail: String?, val time: String)

/** The Logbook page's words and days (Logbook board). Pure. */
object Logbook {

    /** Tidy's "Older than 30 days". */
    const val TIDY_DAYS = 30

    const val GONE = "Task removed later · kept here"

    /**
     * Entries (newest first) grouped by the day they were finished: TODAY,
     * YESTERDAY, "SAT, OCT 3", another year "TUE, DEC 30, 2025". [query]
     * matches the title and the whole detail, checklist names too.
     */
    fun days(
        entries: List<LogbookEntry>,
        today: LocalDate,
        is24: Boolean,
        query: String = "",
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<LogbookDay> {
        val needle = query.trim().lowercase(Locale.getDefault())
        return entries
            .filter { e -> needle.isEmpty() || e.title.lowercase().contains(needle) || e.detail.orEmpty().lowercase().contains(needle) }
            .groupBy { TaskList.localDate(it.completedAt, zone) }
            .toList()
            .sortedByDescending { it.first }
            .map { (day, list) ->
                LogbookDay(
                    label = dayLabel(day, today),
                    count = "${list.size} DONE",
                    rows = list.sortedByDescending { it.completedAt }.map { row(it, is24, zone) },
                )
            }
    }

    fun row(e: LogbookEntry, is24: Boolean, zone: ZoneId = ZoneId.systemDefault()): LogbookRow {
        val at = Instant.ofEpochMilli(e.completedAt).atZone(zone)
        val shown = LogbookDetail.shown(e.detail)
        val detail = if (e.taskId == null) listOfNotNull(shown, GONE).joinToString(" · ") else shown
        return LogbookRow(e.id, e.title, detail, clockWords(at.hour * 60 + at.minute, is24))
    }

    fun dayLabel(day: LocalDate, today: LocalDate): String = when (day) {
        today -> "TODAY"
        today.minusDays(1) -> "YESTERDAY"
        else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "EEE, MMM d" else "EEE, MMM d, yyyy", Locale.getDefault()))
            .uppercase(Locale.getDefault())
    }

    /** "Everything you finish is kept here, even after the task is deleted." + " N so far." */
    const val LEAD = "Everything you finish is kept here, even after the task is deleted."

    /** Tidy's row note: "41 finished tasks", "Nothing to remove". */
    fun finishedWords(n: Int): String = when (n) {
        0 -> "Nothing to remove"
        1 -> "1 finished task"
        else -> "$n finished tasks"
    }

    fun removedWords(n: Int): String = if (n == 1) "Removed 1 finished task" else "Removed $n finished tasks"

    /** Settings › Logbook history, as the menu's last line says it. */
    fun keepWords(days: Int): String = when {
        days <= 0 -> "forever"
        days % 365 == 0 -> if (days == 365) "1 year" else "${days / 365} years"
        else -> "$days days"
    }
}
