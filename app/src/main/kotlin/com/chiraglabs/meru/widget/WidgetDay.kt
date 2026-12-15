package com.chiraglabs.meru.widget

import com.chiraglabs.meru.meru.DayCardFrame
import com.chiraglabs.meru.meru.DayRow
import com.chiraglabs.meru.meru.DotState
import com.chiraglabs.meru.meru.MeruAction
import com.chiraglabs.meru.meru.MeruButton
import com.chiraglabs.meru.meru.RowKind

/**
 * The home-screen widget's day (audit canvas, board "Home-screen widget · Meru
 * Today"). Built from the same DayCardFrame the card over other apps shows, cut
 * down to what a widget can hold: a header, what's now or next, and a few rows
 * that each act in one tap. It shows no clock, so it never reads stale.
 */
data class WidgetDay(
    /** "5 left today", "All 9 kept", "Nothing left today", "Nothing planned". */
    val title: String,
    /** "SUN · 4 KEPT". */
    val stamp: String,
    val dots: List<WidgetDot>,
    val now: WidgetNow?,
    val rows: List<WidgetRow>,
    val kept: Int,
    val total: Int,
    val left: Int,
    /** The day is closing: the small widget counts it up. */
    val evening: Boolean,
    val dark: Boolean = false,
    /** "kept", or "done" when everything kept so far is a task (as the stamp says it). */
    val doneWord: String = "kept",
) {
    /** Nothing on today at all: "Nothing planned" and Open Meru. */
    val empty: Boolean get() = total == 0 && now == null && rows.isEmpty()

    /** The scrolling list's quiet last line: "That's all of today · 4 kept". */
    val end: String get() = if (kept > 0) "That's all of today · $kept $doneWord" else "That's all of today"

    /**
     * The widget the instant a button is tapped, before anything is saved: the
     * tapped item changes (kept, one more, in session), and a tick also fills its
     * bead and counts it. Reading the day again a moment later replaces this with
     * the truth.
     */
    fun after(action: MeruAction, key: String?, amount: Int): WidgetDay {
        if (key == null) return this
        val tick = action == MeruAction.DONE || action == MeruAction.TASK_DONE || action == MeruAction.ALL_STEPS
        val n = now?.takeIf { it.key == key }
        val newNow = when {
            n == null -> now
            action == MeruAction.START -> n.copy(label = "IN SESSION", isNow = true, sub = "", button = null, buttonLabel = "Open")
            tick -> n.copy(button = null, buttonLabel = if (action == MeruAction.TASK_DONE) "Done" else "Kept", kept = true)
            action == MeruAction.PLUS -> n.copy(sub = bump(n.sub, amount))
            else -> n
        }
        val newRows = rows.map { r ->
            when {
                r.key != key -> r
                action == MeruAction.START -> r.copy(sub = "in session", mark = WidgetMark.NONE, button = null)
                tick -> r.copy(kept = true, button = null)
                action == MeruAction.PLUS -> r.copy(sub = bump(r.sub, amount))
                else -> r
            }
        }
        // An overdue task was never in "N left today": ticking it leaves the count alone.
        val ticked = tick && (n != null || rows.any { it.key == key && !it.overdue })
        if (!ticked) return copy(now = newNow, rows = newRows)
        val nowLeft = (left - 1).coerceAtLeast(0)
        val nowKept = if (total > 0) minOf(kept + 1, total) else kept + 1
        return copy(
            now = newNow,
            rows = newRows,
            left = nowLeft,
            kept = nowKept,
            stamp = KEPT_COUNT.find(stamp)?.let { m -> stamp.replaceRange(m.groups[1]!!.range, nowKept.toString()) } ?: stamp,
            dots = dots.map { if (it.key == key && it.state != DotState.KEPT) it.copy(state = DotState.KEPT) else it },
            title = when {
                !title.endsWith("left today") -> title
                nowLeft > 0 -> "$nowLeft left today"
                total > 0 && nowKept >= total -> "All $total kept"
                else -> "Nothing left today"
            },
        )
    }

    companion object {
        /** A header's mala holds this many beads; a longer day shows its first ones. */
        const val MAX_DOTS = 14

        private val COUNT = Regex("""^(\d+)( of \d+)""")

        /** The stamp's count: "SUN · 4 KEPT". */
        private val KEPT_COUNT = Regex("""· (\d+) [A-Z]+$""")

        /** "2 of 8 · since 6:15 am" after +1: "3 of 8 · since 6:15 am". Other words stay as they are. */
        internal fun bump(sub: String, amount: Int): String =
            COUNT.find(sub)?.let { m -> sub.replaceRange(m.groups[1]!!.range, (m.groupValues[1].toInt() + amount.coerceAtLeast(1)).toString()) } ?: sub

        /** What one tap on a widget can do with no choices to offer. */
        private val ONE_TAP = setOf(
            MeruAction.START, MeruAction.DONE, MeruAction.PLUS, MeruAction.STEP_DONE,
            MeruAction.ALL_STEPS, MeruAction.TASK_DONE,
        )

        fun from(f: DayCardFrame, dark: Boolean = false): WidgetDay {
            val kept = f.mala.count { it.state == DotState.KEPT }
            val total = f.mala.size
            val doneWord = if (kept > 0 && f.mala.filter { it.state == DotState.KEPT }.all { it.task }) "DONE" else "KEPT"
            val weekday = f.stamp.substringBefore(' ').substringBefore('·').trim()
            // A session under way leads, in saffron: it is what's now. Its button opens the timer.
            val running = (f.later + f.stillCounts).firstOrNull { it.kind == RowKind.RUNNING }
            val panel = f.now?.takeUnless { it.key.startsWith("ci:") || it.key == running?.key }
            val now = if (running != null) {
                WidgetNow(running.key, "IN SESSION", isNow = true, name = running.name, sub = "", button = null, buttonLabel = "Open")
            } else panel?.let { n ->
                val button = n.buttons.firstOrNull()?.takeIf { it.action in ONE_TAP }
                WidgetNow(
                    key = n.key,
                    // "NEXT · 22:00, IN 10 MIN": the minutes would go stale on a home screen.
                    label = n.label.substringBefore(','),
                    isNow = n.label.startsWith("NOW"),
                    name = n.title,
                    sub = n.sub,
                    button = button,
                    buttonLabel = button?.label ?: "Open",
                )
            }
            // While a session runs, what would have led is the first row under it.
            val bumped = panel?.takeIf { running != null }?.let { n ->
                val b = n.buttons.firstOrNull()?.takeIf { it.action in ONE_TAP }
                val mark = when (b?.action) {
                    null -> WidgetMark.NONE
                    MeruAction.START -> WidgetMark.START
                    MeruAction.PLUS -> WidgetMark.PLUS
                    MeruAction.TASK_DONE -> WidgetMark.SQUARE
                    else -> WidgetMark.CHECK
                }
                WidgetRow(
                    key = n.key, time = "next", name = n.title, sub = n.sub, overdue = false, mark = mark, button = b,
                    label = when (mark) { WidgetMark.PLUS -> b?.label ?: "+1"; WidgetMark.START -> "Start"; else -> "" },
                    say = b?.say ?: "${b?.label ?: "Open"} ${n.title}",
                )
            }
            // One overdue task leads the rows; the rest wait under today's own, so a
            // backlog never pushes the day off the widget.
            val ordered = f.overdue.take(1) + f.later + f.stillCounts + f.overdue.drop(1)
            val rows = listOfNotNull(bumped) + ordered.filter { it.key != now?.key && it.key != bumped?.key }.map(::row)
            return WidgetDay(
                title = when {
                    total == 0 && now == null && rows.isEmpty() -> "Nothing planned"
                    f.left > 0 -> "${f.left} left today"
                    total > 0 && kept == total -> "All $total kept"
                    else -> "Nothing left today"
                },
                stamp = if (total == 0) weekday else "$weekday · $kept $doneWord",
                dots = f.mala.take(MAX_DOTS).map { WidgetDot(it.state, it.task, it.key) },
                now = now,
                rows = rows,
                kept = kept,
                total = total,
                left = f.left,
                evening = f.evening,
                dark = dark,
                doneWord = doneWord.lowercase(),
            )
        }

        private fun row(r: DayRow): WidgetRow {
            val start = r.choices.firstOrNull { it.action == MeruAction.START }
            val (mark, button) = when {
                r.kind == RowKind.RUNNING -> WidgetMark.NONE to null
                r.plus != null -> WidgetMark.PLUS to r.plus
                r.kind == RowKind.TIMED && start != null -> WidgetMark.START to start
                r.tick != null && r.tick.action in ONE_TAP ->
                    (if (r.kind == RowKind.TASK || r.kind == RowKind.OVERDUE) WidgetMark.SQUARE else WidgetMark.CHECK) to r.tick
                else -> WidgetMark.NONE to null
            }
            return WidgetRow(
                key = r.key,
                time = r.time,
                name = r.name,
                sub = when {
                    r.kind == RowKind.OVERDUE -> "overdue"
                    // A count always says where it stands: a tap on +1 must show.
                    r.count != null && !r.sub.contains(r.count) -> listOf(r.count, r.sub).filter { it.isNotBlank() }.joinToString(" · ")
                    else -> r.sub.removePrefix("· ").trim()
                },
                overdue = r.kind == RowKind.OVERDUE,
                mark = mark,
                button = button,
                label = when (mark) {
                    WidgetMark.PLUS -> button?.label ?: "+1"
                    WidgetMark.START -> "Start"
                    else -> ""
                },
                say = when (mark) {
                    WidgetMark.PLUS -> button?.say ?: "Add to ${r.name}"
                    WidgetMark.START -> "Start ${r.name}"
                    WidgetMark.CHECK, WidgetMark.SQUARE -> r.tickSay.ifEmpty { "Mark ${r.name} done" }
                    WidgetMark.NONE -> ""
                },
            )
        }
    }
}

data class WidgetDot(val state: DotState, val task: Boolean, val key: String = "")

/** What leads: due now (saffron), or what comes next (quiet). */
data class WidgetNow(
    val key: String,
    val label: String,
    val isNow: Boolean,
    val name: String,
    val sub: String,
    /** Null: the button opens Meru (a running timer, a morning check-in). */
    val button: MeruButton?,
    val buttonLabel: String,
    /** Just ticked from the widget: drawn kept at once, until the day is read again. */
    val kept: Boolean = false,
)

enum class WidgetMark { CHECK, SQUARE, PLUS, START, NONE }

data class WidgetRow(
    val key: String,
    val time: String,
    val name: String,
    val sub: String,
    val overdue: Boolean,
    val mark: WidgetMark,
    val button: MeruButton?,
    val label: String,
    val say: String,
    /** Just ticked from the widget: its mark fills at once, until the day is read again. */
    val kept: Boolean = false,
)

/** Which shape the widget takes at a size, in dp (the board's four shapes). */
object WidgetShape {
    /** Narrower than this: the small widget, Now alone. */
    const val SMALL_BELOW_DP = 250

    fun small(widthDp: Float) = widthDp < SMALL_BELOW_DP
}
