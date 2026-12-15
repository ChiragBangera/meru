package com.chiraglabs.meru.widget

import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.meru.MeruAction
import com.chiraglabs.meru.meru.MeruButton
import com.chiraglabs.meru.meru.MeruItem
import com.chiraglabs.meru.meru.MeruKind

/**
 * What the Habits widget shows (widgets canvas, board 2): today's habits, the
 * last seven days beside each, and one tap to keep it: Start, +1 or a ring.
 * Built from the same day Meru shows. Pure, so it's JVM-tested (HabitsCardTest).
 */
data class HabitsCard(
    /** "2 of 8 kept" · "All 8 kept" · "No habits today". */
    val title: String,
    /** "MON · HABITS". */
    val stamp: String,
    /** The seven day letters over the dots, oldest first: "T W T F S S M". */
    val letters: List<String>,
    val rows: List<HabitLine>,
    val kept: Int,
    val total: Int,
    val dark: Boolean = false,
) {
    val empty: Boolean get() = rows.isEmpty()

    /**
     * The widget the instant a button is tapped, before anything is saved: the
     * habit reads kept, one more, or in session. Reading the day again a moment
     * later puts the truth back.
     */
    fun after(action: MeruAction, key: String?, amount: Int): HabitsCard {
        val row = rows.firstOrNull { it.key == key } ?: return this
        val next = when (action) {
            MeruAction.START -> row.copy(sub = "in session", now = true, act = HabitAct.NONE, button = null)
            MeruAction.DONE, MeruAction.ALL_STEPS -> row.kept()
            MeruAction.STEP_DONE -> if (row.stepsLeft <= 1) row.kept() else row.copy(sub = bump(row.sub, 1), stepsLeft = row.stepsLeft - 1)
            MeruAction.PLUS -> {
                val sub = bump(row.sub, amount)
                val reached = row.target > 0 && row.amount + amount.coerceAtLeast(1) >= row.target
                if (reached) row.kept() else row.copy(sub = sub, amount = row.amount + amount.coerceAtLeast(1))
            }
            else -> row
        }
        if (next == row) return this
        val newRows = rows.map { if (it.key == key) next else it }
        val nowKept = if (next.act == HabitAct.DONE && row.act != HabitAct.DONE && row.counted) kept + 1 else kept
        return copy(rows = newRows, kept = nowKept, title = titleOf(nowKept, total))
    }

    companion object {
        /**
         * [items]: today's habits as Meru reads them, in the day's order.
         * [days]: each habit's last seven days by key, oldest first, today last.
         * [weekly]: "3 of 4 this week" for a habit planned so many times a week, by key.
         */
        fun of(
            items: List<MeruItem>,
            days: Map<String, List<DayState>>,
            weekly: Map<String, Pair<Int, Int>>,
            letters: List<String>,
            weekday: String,
            nowKey: String? = null,
            runningKey: String? = null,
            dark: Boolean = false,
        ): HabitsCard {
            // In the day's order, as the board draws it: by when each sits, any-time ones after.
            val habits = items.filter { !it.isTask }.sortedBy { it.placeAt ?: Int.MAX_VALUE }
            val rows = habits.map { line(it, days[it.key].orEmpty(), weekly[it.key], now = it.key == nowKey, running = it.key == runningKey) }
            // A running total has no goal to keep: it's left out of the count, as Meru does.
            val counted = habits.filter { it.kind != MeruKind.TOTAL }
            val kept = counted.count { it.done }
            return HabitsCard(
                title = if (habits.isEmpty()) "No habits today" else titleOf(kept, counted.size),
                stamp = "$weekday · HABITS",
                letters = letters,
                rows = rows,
                kept = kept,
                total = counted.size,
                dark = dark,
            )
        }

        private val COUNT = Regex("""(\d+)( of \d+)""")

        /** "now · 3 of 8 glasses" after +1: "now · 4 of 8 glasses". Other words stay as they are. */
        internal fun bump(sub: String, amount: Int): String =
            COUNT.find(sub)?.let { m -> sub.replaceRange(m.groups[1]!!.range, (m.groupValues[1].toInt() + amount.coerceAtLeast(1)).toString()) } ?: sub

        internal fun titleOf(kept: Int, total: Int): String = when {
            total == 0 -> "Running totals"
            kept >= total -> "All $total kept"
            else -> "$kept of $total kept"
        }

        private fun line(it: MeruItem, days: List<DayState>, weekly: Pair<Int, Int>?, now: Boolean, running: Boolean): HabitLine {
            val stepsLeft = it.steps.count { s -> !s.done }
            val base = when {
                it.kind == MeruKind.TOTAL -> "${num(it.amount)} today"
                weekly != null && !it.done -> "${weekly.first} of ${weekly.second} this week"
                it.kind == MeruKind.COUNT -> listOf("${num(it.amount)} of ${num(it.target)}", it.unit).filter { w -> w.isNotBlank() }.joinToString(" ")
                // Whole minutes, as everywhere in Meru: "2 of 10 min", never "2.1".
                it.kind == MeruKind.TIME && it.amount >= 1 -> "${it.amount.toInt()} of ${num(it.target)} min"
                it.kind == MeruKind.TIME -> "${num(it.target)} min"
                it.steps.isNotEmpty() -> "${it.steps.size - stepsLeft} of ${it.steps.size} steps"
                else -> ""
            }
            val (act, button) = when {
                it.done -> HabitAct.DONE to null
                running -> HabitAct.NONE to null
                it.kind == MeruKind.TIME -> HabitAct.PILL to MeruButton("Start", MeruAction.START, it.key, say = "Start ${it.title}")
                it.kind == MeruKind.COUNT || it.kind == MeruKind.TOTAL ->
                    HabitAct.PILL to MeruButton("+${it.step}", MeruAction.PLUS, it.key, it.step, say = "Add ${it.step} to ${it.title}")
                stepsLeft > 0 -> HabitAct.RING to MeruButton("Done", MeruAction.STEP_DONE, it.key, say = "Tick the next step of ${it.title}")
                else -> HabitAct.RING to MeruButton("Done", MeruAction.DONE, it.key, say = "Mark ${it.title} done")
            }
            val sub = when {
                running -> "in session"
                it.done -> "kept"
                now -> listOf("now", base).filter { w -> w.isNotBlank() }.joinToString(" · ")
                else -> base
            }
            val week = days.takeLast(7).let { d -> List(7 - d.size) { DayState.UNPLANNED } + d }.mapIndexed { i, s ->
                when {
                    s == DayState.KEPT || (i == 6 && it.done) -> WeekDot.KEPT
                    i == 6 -> WeekDot.TODAY
                    else -> WeekDot.OPEN
                }
            }
            return HabitLine(
                key = it.key,
                name = it.title,
                sub = sub,
                now = now || running,
                week = week,
                act = act,
                button = button,
                counted = it.kind != MeruKind.TOTAL,
                amount = it.amount,
                target = if (it.kind == MeruKind.COUNT) it.target else 0.0,
                stepsLeft = stepsLeft,
            )
        }

        private fun num(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else String.format(java.util.Locale.US, "%.1f", v)
    }
}

/** A habit's one button: a pill (Start, +1), a ring to tick, the green kept disc, or nothing. */
enum class HabitAct { PILL, RING, DONE, NONE }

/** One of the last seven days: kept (green), today not kept yet (ink ring), any other (quiet ring). */
enum class WeekDot { KEPT, TODAY, OPEN }

data class HabitLine(
    val key: String,
    val name: String,
    /** "3 of 8 glasses", "now · 20 min", "kept", "3 of 4 this week". */
    val sub: String,
    /** Due now or in session: the line in saffron, a Start pill in saffron. */
    val now: Boolean,
    val week: List<WeekDot>,
    val act: HabitAct,
    val button: MeruButton?,
    /** In "N of M kept": every habit but a running total. */
    val counted: Boolean = true,
    val amount: Double = 0.0,
    val target: Double = 0.0,
    val stepsLeft: Int = 0,
) {
    fun kept(): HabitLine = copy(
        sub = "kept",
        now = false,
        act = HabitAct.DONE,
        button = null,
        week = week.mapIndexed { i, d -> if (i == week.lastIndex) WeekDot.KEPT else d },
    )

    /** TalkBack for the seven dots: "5 of the last 7 days kept". */
    val weekSay: String get() = "${week.count { it == WeekDot.KEPT }} of the last 7 days kept"
}
