package com.chiraglabs.meru.meru

import com.chiraglabs.meru.notifications.ReminderPolicy
import com.chiraglabs.meru.ui.habits.singularUnit

/**
 * The day as the widgets show it (Meru 0.2 and 0.3 plans, DayCard03 board):
 * one pure function reads the day and returns the card's rows, what leads,
 * and its buttons, so every rule here is a unit test (MeruDayCardTest). The
 * notification card, the peeks and the bead that also used it were removed
 * on 17 Dec 2026.
 */
object MeruEngine {

    /** A window counts as near this long before it opens. */
    const val DAWN_MINUTES = 15
    const val LAST_CALL_MINUTES = 10

    /** How long a task, or a habit with no window, leads the card after its time. */
    const val LEADS_MINUTES = 60
    const val TIMES_UP_MINUTES = 30
    const val NOON = 12 * 60
    const val LOOK_BACK_MINUTE = 18 * 60
    private const val DAY_MINUTES = 24 * 60
    private const val MIN = 60_000L

    /** The day card the widgets draw. [leadKeys]: items to put on top; usually empty. */
    fun dayCard(inputs: MeruInputs, memory: MeruMemory, leadKeys: List<String> = emptyList(), habitsOnly: Boolean = false): DayCardFrame {
        val m = rollOver(inputs, memory)
        val day = Day(inputs, m)
        // 5 Nov: with the Tasks page beside it, the Habits page leaves tasks to that page.
        // Day 01's morning summary stays whole: it opens on the overdue task.
        if (!habitsOnly || day.morningCard) return day.dayCard(leadKeys)
        return Day(inputs.copy(items = inputs.items.filterNot { it.isTask }, overdue = emptyList()), m).dayCard(leadKeys)
    }

    /** An hour later, from the day card's rows. */
    const val HOUR_LATER_MINUTES = 60

    private const val STARTS_WITH = " starts with "

    /** The morning summary's card stays the morning card this long after it opened. */
    private const val MORNING_CARD_MS = 3 * 60 * MIN

    // ── What the buttons change in Meru's memory ─────────────────────────

    /** "+1 glass", "+5 pages", "+1 water" (no unit: the habit's name). */
    fun plusLabel(item: MeruItem, n: Int): String {
        val word = when {
            item.unit.isBlank() -> item.title.lowercase()
            n == 1 -> singularUnit(item.unit) ?: item.unit
            else -> item.unit
        }
        return "+$n $word".trimEnd()
    }

    /** How many doses are due by [nowMinute] and not yet in. */
    fun behind(item: MeruItem, nowMinute: Int): Int {
        if (!item.isPaced || item.done) return 0
        var sum = 0.0
        var n = 0
        for ((minute, portion) in item.pace.sortedBy { it.first }) {
            if (minute > nowMinute) break
            sum += portion
            if (sum > item.amount + 1e-9) n++
        }
        return n
    }

    /**
     * A bloom remembered as later than now (the phone's clock was set back, or
     * moved to a new time zone) would read as "just bloomed" until that time
     * and hold blooms back. Forget those times.
     */
    private fun forgetFuture(m: MeruMemory, now: Long): MeruMemory =
        if ((m.lastBloomAt ?: 0L) <= now && (m.lastBudgetedAt ?: 0L) <= now && m.beadSeenAt <= now && m.waitingSince <= now) m
        else m.copy(
            lastBloomAt = m.lastBloomAt?.takeIf { it <= now },
            lastBudgetedAt = m.lastBudgetedAt?.takeIf { it <= now },
            beadSeenAt = m.beadSeenAt.takeIf { it <= now } ?: 0L,
            // A wait that "began" in the future would hold its bloom past 10 minutes.
            waitingSince = m.waitingSince.takeIf { it <= now } ?: 0L,
        )

    /**
     * A new day starts a fresh memory (a tuck may run over midnight). The
     * first run after Meru is turned on ([MeruMemory.day] 0) starts from now:
     * nothing that already passed catches up.
     */
    internal fun rollOver(inputs: MeruInputs, memory: MeruMemory): MeruMemory {
        if (memory.day == inputs.today) return forgetFuture(memory, inputs.now)
        val fresh = MeruMemory(day = inputs.today, tuckedUntil = memory.tuckedUntil)
        if (memory.day != 0L) return fresh
        val min = inputs.nowMinute
        return fresh.copy(
            bloomed = inputs.items.filter { it.nudgeAt != null && it.nudgeAt < min }.map { it.key }.toSet(),
            paceAlerted = inputs.items.filter { behind(it, min) >= 2 }.map { it.key }.toSet(),
            lastCalled = inputs.items.filter { it.windowEnd != null && it.windowEnd - LAST_CALL_MINUTES < min }.map { it.key }.toSet(),
            morningDone = min >= inputs.wakeMinute,
            eveningDone = min >= inputs.eveningMinute,
            lookBackDone = min >= LOOK_BACK_MINUTE,
            timesUpShown = inputs.timesUp?.at ?: 0L,
            allKeptDone = inputs.items.any { it.kind != MeruKind.TOTAL } && inputs.items.filter { it.kind != MeruKind.TOTAL }.all { it.done },
        )
    }

    private class Day(val i: MeruInputs, val m: MeruMemory) {
        val now = i.now
        val min = i.nowMinute
        val level = i.level
        val quiet = i.quietOn && ReminderPolicy.inQuiet(min, i.wakeMinute, i.bedMinute)
        val tucked = m.tuckedUntil > now
        val byKey = i.items.associateBy { it.key }

        // ── Facts about one item ──────────────────────────────────────

        fun open(it: MeruItem) = !it.done && it.key !in m.notToday
        fun laterHeld(it: MeruItem) = (m.later[it.key] ?: 0L) > now
        fun laterMinute(it: MeruItem): Int? = m.later[it.key]?.let { at -> ((at - i.today) / MIN).toInt() }
        fun quietedToday(it: MeruItem) = (m.laterCount[it.key] ?: 0) >= 2

        /** In a chain whose first link is on today's plan: it follows that, never blooms alone. */
        fun chained(it: MeruItem) = it.after != null && byKey.containsKey(it.after)
        fun anchorKept(it: MeruItem) = it.after?.let { a -> byKey[a]?.done } == true

        /** Due from its nudge, or from when Later brings it back. */
        fun since(it: MeruItem): Int? {
            val n = it.nudgeAt ?: return null
            val l = laterMinute(it)
            return if (l != null && l > n) l else n
        }

        fun leadsUntil(it: MeruItem): Int = when {
            it.nudge == Nudge.FIRM -> DAY_MINUTES
            it.isTask || it.windowEnd == null -> (since(it) ?: 0) + LEADS_MINUTES
            else -> it.windowEnd
        }

        /** Where a habit's day ends: its window, or for a paced count with none, its last dose (Water 8–20 ends at 20:00). */
        fun endOf(it: MeruItem): Int? = it.windowEnd ?: if (it.isPaced) it.pace.maxOfOrNull { p -> p.first } else null

        fun missed(it: MeruItem) =
            !it.done && (it.key in m.notToday || (!it.isTask && it.nudge != Nudge.FIRM && endOf(it)?.let { e -> min > e } == true))

        fun dueNow(it: MeruItem): Boolean {
            val s = since(it) ?: return false
            return open(it) && !it.isPaced && !chained(it) && !laterHeld(it) && it.key != i.runningKey &&
                s <= min && min <= leadsUntil(it)
        }

        fun nextDose(it: MeruItem): Int? {
            var sum = 0.0
            for ((minute, portion) in it.pace.sortedBy { p -> p.first }) {
                sum += portion
                if (sum > it.amount + 1e-9) return minute
            }
            return null
        }

        // ── Rules 1–13: whether to peek now ─────────────────────────────

        fun lastCall(it: MeruItem): Boolean {
            val end = it.windowEnd ?: return false
            return open(it) && it.nudge != Nudge.QUIET && !it.isTask && !it.isPaced && !chained(it) && !laterHeld(it) &&
                !quietedToday(it) && it.key != i.runningKey && it.amount <= 0.0 &&
                min >= end - LAST_CALL_MINUTES && min <= end
        }

        // ── What the card leads with ───────────────────────────────────

        /** Running totals have no goal: they show on the card but don't count as kept or left. */
        val counted = i.items.filter { it.kind != MeruKind.TOTAL }
        val kept = counted.count { it.done }
        val total = counted.size
        /** 0.4 decision 7: past its window, not kept, not skipped: it still counts today. */
        fun stillCounts(it: MeruItem) = open(it) && missed(it)
        val left = counted.count { open(it) }
        val allKept: Boolean get() = total > 0 && kept == total

        /** Last night's questions not yet answered on the card ("No" is remembered for today). */
        val checkIns = i.checkIns.filter { it.key !in m.notToday }

        fun chainNextAfter(key: String): MeruItem? =
            i.items.filter { open(it) && it.after == key && it.key != i.runningKey }.minByOrNull { it.placeAt ?: DAY_MINUTES }

        /** Where it sits in the day: a chain's link just after its anchor, else its window or nudge. */
        fun place(it: MeruItem): Int = if (chained(it)) (byKey[it.after]?.placeAt ?: DAY_MINUTES) + 1 else it.placeAt ?: DAY_MINUTES

        /** What's next: the next link of a chain first, then the day in order, then what's still open from earlier. */
        fun nextItem(): MeruItem? {
            return i.items.filter { open(it) && !missed(it) && !it.isPaced && it.kind != MeruKind.TOTAL && it.key != i.runningKey }
                .sortedWith(
                    compareBy<MeruItem>(
                        { if (chained(it) && anchorKept(it)) 0 else 1 },
                        // Still ahead or inside its window comes before what's left over from earlier.
                        { if (dueNow(it) || (it.windowEnd ?: place(it)) >= min) 0 else 1 },
                        { place(it) },
                    ),
                ).firstOrNull()
        }

        data class View(val state: CardState, val lead: List<MeruItem> = emptyList())

        fun view(): View {
            val tu = i.timesUp
            if (tu != null && now - tu.at <= TIMES_UP_MINUTES * MIN && now >= tu.at) return View(CardState.TIMES_UP)
            val firm = i.items.filter {
                open(it) && it.nudge == Nudge.FIRM && !laterHeld(it) && it.key != i.runningKey && (since(it)?.let { s -> s <= min } == true)
            }.sortedBy { since(it) }
            if (firm.isNotEmpty()) return View(CardState.FIRM, firm.take(1))
            if (quiet) return View(CardState.NIGHT)
            if (m.lastReason == BloomReason.MORNING && min < NOON) {
                if (checkIns.isNotEmpty()) return View(CardState.MORNING)
                if (i.overdue.isNotEmpty()) return View(CardState.OVERDUE)
            }
            if (m.lastReason == BloomReason.LOOK_BACK && i.lookBack != null && m.lastBloomAt?.let { now - it <= LEADS_MINUTES * MIN } == true) {
                return View(CardState.LOOK_BACK)
            }
            if (level == MeruLevel.ON_TRACK) {
                i.items.firstOrNull(::lastCall)?.let { return View(CardState.LAST_CALL, listOf(it)) }
            }
            val dueNow = i.items.filter(::dueNow).sortedBy { since(it) }
            // A paced count that peeked along with the lead shares the card for the bundle window.
            val along = if (m.lastReason == BloomReason.DUE || m.lastReason == BloomReason.LATER) {
                val recent = m.lastBloomAt?.let { now - it <= level.bundleMinutes * MIN } == true
                if (recent) i.items.filter { it.isPaced && open(it) && it.key in m.lastKeys && it.amount < it.target } else emptyList()
            } else emptyList()
            val nowItems = (dueNow + along).distinctBy { it.key }
            if (nowItems.size >= 2) return View(CardState.TWO_AT_ONCE, nowItems.take(2))
            if (nowItems.size == 1) {
                val it = nowItems.single()
                return View(
                    when {
                        it.isTask -> CardState.TASK_DUE
                        it.steps.isNotEmpty() -> CardState.STEPS
                        else -> CardState.NOW
                    },
                    nowItems,
                )
            }
            if (m.eveningDone && min >= i.eveningMinute) return View(CardState.CLOSE_DAY, listOfNotNull(nextItem()))
            // Decision 7: past its window it sits under "Still counts today", never behind.
            i.items.firstOrNull { open(it) && it.isPaced && !missed(it) && behind(it, min) >= 2 }?.let { return View(CardState.BEHIND, listOf(it)) }
            val next = nextItem()
            if (next == null) return View(if (total > 0 && kept == total) CardState.ALL_KEPT else CardState.NEXT)
            if (next.steps.isNotEmpty() && next.steps.any { it.done }) return View(CardState.STEPS, listOf(next))
            return View(CardState.NEXT, listOf(next))
        }

        // ── Words ───────────────────────────────────────────────────────

        // As the boards write them ("on plan until 7:10"), so the bead's words match the card's.
        fun clock(minute: Int) = meruClock(minute, i.is24)

        /** "after lunch", "9:30", or nothing for any time and all-day tasks. */
        fun whenWords(it: MeruItem): String = when {
            it.anchor.isNotEmpty() -> it.anchor
            it.isTask -> if (it.allDay || it.nudgeAt == null) "" else clock(it.nudgeAt)
            it.windowStart != null -> clock(it.windowStart)
            else -> ""
        }

        fun num(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else String.format(java.util.Locale.US, "%.1f", v)

        /** "20 min", "20 pages", "5 of 20 pages". */
        fun amountWords(it: MeruItem): String = when (it.kind) {
            // Whole minutes: a 1:22 sit reads "1 of 10 min", never "1.4 of 10 min".
            MeruKind.TIME -> Math.round(it.amount).let { m -> if (m > 0) "$m of ${num(it.target)} min" else "${num(it.target)} min" }
            MeruKind.COUNT -> {
                val unit = it.unit.ifBlank { "" }
                (if (it.amount > 0) "${num(it.amount)} of ${num(it.target)}" else num(it.target)) + if (unit.isNotEmpty()) " $unit" else ""
            }
            else -> ""
        }

        fun plusLabel(it: MeruItem): String = MeruEngine.plusLabel(it, it.step)

        fun primary(it: MeruItem, short: Boolean = false): MeruButton = when (it.kind) {
            MeruKind.TIME -> MeruButton(if (short) "Start" else "Start ${it.title}", MeruAction.START, it.key)
            MeruKind.COUNT -> MeruButton(plusLabel(it), MeruAction.PLUS, it.key, it.step)
            MeruKind.TOTAL -> MeruButton("+${it.step}", MeruAction.PLUS, it.key, it.step)
            MeruKind.CHECK -> if (it.steps.any { s -> !s.done }) MeruButton("Done", MeruAction.STEP_DONE, it.key) else MeruButton("Done", MeruAction.DONE, it.key)
            MeruKind.TASK -> MeruButton("Done", MeruAction.TASK_DONE, it.key)
        }

        fun later(it: MeruItem) = MeruButton("Later", MeruAction.LATER, it.key)
        fun notTodayButton(it: MeruItem) = MeruButton("Not today", MeruAction.NOT_TODAY, it.key)
        val tuck = MeruButton("Tuck 1 h", MeruAction.TUCK)

        /** The shade's second button: +1 for a paced count still open, otherwise Later on what's due. */
        fun second(lead: MeruItem?, dueNow: Boolean): MeruButton? {
            val paced = i.items.firstOrNull { it.isPaced && open(it) && it.amount < it.target && it.key != lead?.key && it.key != i.runningKey }
            return when {
                paced != null -> MeruButton(plusLabel(paced), MeruAction.PLUS, paced.key, paced.step)
                lead != null && dueNow && lead.nudge != Nudge.QUIET -> later(lead)
                else -> null
            }
        }

        val overdueAlert: String? = i.overdue.takeIf { it.isNotEmpty() }?.let { "${it.size} overdue" }

        /** Counted like a mala: kept beads first, then missed, then what's open in the day's order (any time first). */
        fun mala(): List<Bead> = counted.sortedWith(
            compareBy<MeruItem>({ if (it.done) 0 else if (missed(it)) 1 else 2 }, { it.placeAt ?: -1 }),
        ).map {
            Bead(
                state = when {
                    it.done -> BeadState.KEPT
                    missed(it) -> BeadState.MISSED
                    else -> BeadState.OPEN
                },
                hue = it.hue,
                task = it.isTask,
                key = it.key,
            )
        }

        fun base(state: CardState, title: String, body: String, buttons: List<MeruButton>, lead: MeruItem? = null, alert: String? = overdueAlert, mala: Boolean = true) =
            MeruCard(state, title, body, alert, buttons.take(3), if (mala) mala() else null, kept, total, lead?.key)

        // ── The card in each state ──────────────────────────────────────

        // ── The day card ───────────────────────────────────────────────

        /**
         * The card's clock (Cards04): "6:16" and "22:00" on a 24-hour phone, "7:10 am" on a 12-hour one.
         * The header, the hero, the rows and the time column all use it, so one card reads one way.
         */
        fun cardClock(minute: Int) = meruClock(minute, i.is24)

        /** The time column: the card's clock, "then" for a chain, "8–20" ("8am–8pm" on 12 h) for a paced count. */
        fun railTime(it: MeruItem): String = when {
            chained(it) -> "then"
            it.isPaced -> paceHours(it.pace.minOf { p -> p.first }, it.pace.maxOf { p -> p.first }, i.is24)
            it.isTask -> if (it.allDay || it.nudgeAt == null) "" else rail(it.nudgeAt)
            it.windowStart != null -> rail(it.windowStart)
            else -> "any"
        }

        fun rail(minute: Int) = cardClock(minute)

        /** Where a row sits on the card: a paced count at its first dose, the rest as [place]. */
        fun cardPlace(it: MeruItem): Int = if (it.isPaced) it.pace.minOf { p -> p.first } else place(it)

        /** Its window is open, or opens within dawn's 15 min: the card says NOW. */
        fun nowish(it: MeruItem): Boolean {
            val s = it.windowStart ?: return false
            return min >= s - DAWN_MINUTES && min <= (it.windowEnd ?: s)
        }

        /** Before its window or time: keeping it now is early. */
        fun early(it: MeruItem): Boolean = (it.windowStart ?: it.nudgeAt)?.let { s -> min < s } == true

        fun countWords(it: MeruItem): String {
            // A running total has no goal: "3 today", as Today says it, never "3 of 1".
            if (it.kind == MeruKind.TOTAL) return "${num(it.amount)} today"
            val base = "${num(it.amount)} of ${num(it.target)}"
            return when {
                it.isPaced -> base + ", " + behind(it, min).let { b -> if (it.amount <= 0 && b == 0) "paced" else if (b == 0) "on pace" else "$b behind" }
                it.unit.isNotBlank() -> "$base ${it.unit}"
                else -> base
            }
        }

        /** The quieter words after a row's name. */
        fun rowSub(it: MeruItem): String = when {
            it.steps.isNotEmpty() -> "${it.steps.count { s -> s.done }} of ${it.steps.size} steps"
            it.kind == MeruKind.COUNT || it.kind == MeruKind.TOTAL -> countWords(it)
            it.isTask -> it.note
            else -> listOf(amountWords(it), it.anchor).filter { s -> s.isNotEmpty() }.joinToString(", ")
        }

        fun rowKind(it: MeruItem): RowKind = when {
            it.key == i.runningKey -> RowKind.RUNNING
            it.isTask -> RowKind.TASK
            it.steps.isNotEmpty() -> RowKind.STEPS
            it.kind == MeruKind.COUNT || it.kind == MeruKind.TOTAL -> RowKind.COUNT
            it.kind == MeruKind.TIME -> RowKind.TIMED
            else -> RowKind.CHECK
        }

        val hourLater = { it: MeruItem -> MeruButton("An hour later", MeruAction.LATER, it.key, HOUR_LATER_MINUTES) }

        fun tickFor(it: MeruItem): MeruButton? = when (rowKind(it)) {
            RowKind.TASK -> MeruButton("Done", MeruAction.TASK_DONE, it.key)
            RowKind.STEPS -> MeruButton("All done", MeruAction.ALL_STEPS, it.key)
            RowKind.COUNT, RowKind.RUNNING -> null
            else -> MeruButton("Done", MeruAction.DONE, it.key)
        }

        fun runningChoices(it: MeruItem) = listOf(
            if (i.runningPaused) MeruButton("Resume", MeruAction.TIMER_RESUME, it.key) else MeruButton("Pause", MeruAction.TIMER_PAUSE, it.key),
            MeruButton("Finish and log", MeruAction.TIMER_FINISH, it.key),
            MeruButton("Stop, don't log", MeruAction.TIMER_CANCEL, it.key),
        )

        /** What each row type opens to (Flows board). */
        fun choices(it: MeruItem): List<MeruButton> = when (rowKind(it)) {
            RowKind.TIMED -> listOf(MeruButton("Start", MeruAction.START, it.key), MeruButton(if (early(it)) "Done now" else "Done", MeruAction.DONE, it.key), hourLater(it), notTodayButton(it))
            RowKind.CHECK -> listOf(MeruButton(if (early(it)) "Done now" else "Done", MeruAction.DONE, it.key), hourLater(it), notTodayButton(it))
            RowKind.STEPS -> listOf(MeruButton("All done", MeruAction.ALL_STEPS, it.key), notTodayButton(it))
            RowKind.COUNT -> listOf(MeruButton("−${it.step}", MeruAction.MINUS, it.key, it.step), MeruButton("+${it.step}", MeruAction.PLUS, it.key, it.step), notTodayButton(it))
            RowKind.TASK -> listOf(MeruButton("Done", MeruAction.TASK_DONE, it.key), MeruButton("Tomorrow", MeruAction.TASK_TOMORROW, it.key), MeruButton("Open in the app", MeruAction.OPEN_ITEM, it.key))
            RowKind.RUNNING -> runningChoices(it)
            else -> emptyList()
        }

        fun row(it: MeruItem): DayRow {
            val kind = rowKind(it)
            val counted = kind == RowKind.COUNT && it.target > 0
            return DayRow(
                key = it.key,
                kind = kind,
                time = if (kind == RowKind.RUNNING) "now" else railTime(it),
                name = it.title,
                sub = when {
                    kind == RowKind.RUNNING -> runningWords()
                    // Day 13: what's still open after its time says how long.
                    closingDay && timed(it) && it.placeAt?.let { p -> p < min } == true && !it.isPaced -> "since ${cardClock(it.placeAt!!)}"
                    // Day 14: waved off twice, Meru stopped blooming for it today.
                    quietedToday(it) -> quietWords(it)
                    else -> rowSub(it)
                },
                tick = tickFor(it),
                tickSay = "Mark ${it.title} done" + when {
                    kind == RowKind.STEPS -> ", all steps"
                    early(it) -> ", early"
                    else -> ""
                },
                progress = if (counted) (it.amount / it.target).toFloat().coerceIn(0f, 1f) else null,
                count = if (counted && it.kind != MeruKind.TOTAL) "${num(it.amount)} of ${num(it.target)}" else null,
                plus = if (kind == RowKind.COUNT) MeruButton("+${it.step}", MeruAction.PLUS, it.key, it.step, say = addWords(it)) else null,
                choices = choices(it),
                note = if ((kind == RowKind.CHECK || kind == RowKind.TIMED || kind == RowKind.TASK) && early(it)) "Early still counts, and Meru will not bloom for it today." else null,
                steps = it.steps,
            )
        }

        /** "quiet after 8:40, waved off twice". */
        fun quietWords(it: MeruItem): String {
            val n = m.laterCount[it.key] ?: 0
            val times = when (n) {
                2 -> "twice"
                else -> "$n times"
            }
            return (it.windowEnd?.let { e -> "quiet after ${cardClock(e)}, " } ?: "quiet today, ") + "waved off $times"
        }

        fun runningWords(): String = when {
            i.runningPaused -> "paused"
            i.runningHasGoal -> "${i.runningMinutes} min left"
            else -> "${i.runningMinutes} min so far"
        }

        fun overdueRow(t: OverdueTask) = DayRow(
            key = t.key,
            kind = RowKind.OVERDUE,
            time = t.dueWords,
            name = t.title,
            sub = "· due ${t.dueWords}",
            tick = MeruButton("Done", MeruAction.TASK_DONE, t.key),
            tickSay = "Mark ${t.title} done",
            choices = listOfNotNull(
                MeruButton("Done", MeruAction.TASK_DONE, t.key),
                i.freeSlotMinute?.let { s -> MeruButton("Today, ${cardClock(s)}", MeruAction.TASK_TODAY, t.key, s) },
                MeruButton("Tomorrow", MeruAction.TASK_TOMORROW, t.key),
            ),
            note = null,
        )

        fun finishedRow(it: MeruItem) = DayRow(
            key = it.key,
            kind = RowKind.FINISHED,
            time = railTime(it).takeIf { t -> t != "any" && t != "then" }.orEmpty(),
            name = it.title,
            sub = when {
                !it.done -> "not today"
                it.isTask -> "done"
                else -> "kept"
            },
            choices = listOf(MeruButton("Undo", MeruAction.UNDO_ITEM, it.key)),
        )

        /** Has a time of its own today: a window, or a task due at a time (not "any time today"). */
        fun timed(it: MeruItem) = it.windowStart != null || (it.isTask && !it.allDay && it.nudgeAt != null)

        /** Day 13: after the evening bloom, until midnight. */
        val closingDay: Boolean get() = m.eveningDone && min >= i.eveningMinute

        fun nowPanel(it: MeruItem, isNow: Boolean): NowPanel {
            val kind = rowKind(it)
            // Day 13: "NEXT · 22:00, IN 10 MIN", then just Start now and Not today.
            val soon = it.placeAt?.takeIf { p -> closingDay && p > min && p - min <= 60 }
            if (soon != null) {
                val act = when (it.kind) {
                    MeruKind.TIME, MeruKind.CHECK -> primary(it).copy(label = "Start now")
                    else -> primary(it)
                }
                // Day 13: "Screens off until 6:00 · Meru turns to night": its own words, then until when.
                // A check has no amount: its moment leads ("Before bedtime, until 6:00").
                val amount = amountWords(it)
                val until = it.windowEnd?.let { e -> "until ${cardClock(e)}" }
                val head = when {
                    amount.isNotEmpty() -> listOfNotNull(amount, until).joinToString(" · ")
                    it.anchor.isNotEmpty() -> it.anchor.replaceFirstChar { c -> c.uppercase() } + (until?.let { u -> ", $u" } ?: "")
                    else -> until?.replaceFirstChar { c -> c.uppercase() } ?: ""
                }
                val sub = head
                return NowPanel(it.key, "NEXT · ${cardClock(soon)}, IN ${soon - min} MIN", it.title, sub, kind, listOf(act, notTodayButton(it)), emptyList(), it.steps, null)
            }
            val where = when {
                it.anchor.isNotEmpty() -> it.anchor.uppercase()
                !isNow -> railTime(it).takeIf { t -> t != "any" }?.uppercase()
                else -> null
            }
            val label = (if (isNow) "NOW" else "NEXT") + (where?.let { w -> " · $w" } ?: "")
            val sub = when (kind) {
                RowKind.STEPS -> rowSub(it)
                RowKind.COUNT -> countWords(it)
                RowKind.TASK -> listOf(it.note, if (it.allDay || it.nudgeAt == null) "" else "due ${cardClock(it.nudgeAt)}").filter { s -> s.isNotEmpty() }.joinToString(" · ")
                else -> listOfNotNull(
                    amountWords(it).ifEmpty { null },
                    it.windowEnd?.let { e -> "on plan until ${cardClock(e)}" },
                    // Day 04: "12-day run", from two days on.
                    i.run[it.key]?.takeIf { n -> n >= 2 }?.let { n -> "$n-day run" },
                ).joinToString(" · ")
            }
            val later = later(it)
            val buttons = when (kind) {
                RowKind.TIMED -> listOf(MeruButton("Start ${num(it.target)} min", MeruAction.START, it.key, say = "Start ${it.title}"), MeruButton("Done", MeruAction.DONE, it.key, say = "Mark ${it.title} done without a timer"), later)
                RowKind.STEPS -> listOf(MeruButton("All done", MeruAction.ALL_STEPS, it.key), later)
                RowKind.COUNT -> listOf(MeruButton(plusLabel(it), MeruAction.PLUS, it.key, it.step, say = addWords(it)), later)
                RowKind.TASK -> listOf(MeruButton("Done", MeruAction.TASK_DONE, it.key), later)
                else -> listOf(MeruButton("Done", MeruAction.DONE, it.key), later)
            }
            val links = when (kind) {
                RowKind.TASK -> listOf(MeruButton("Tomorrow", MeruAction.TASK_TOMORROW, it.key))
                RowKind.STEPS -> listOf(notTodayButton(it))
                else -> listOf(hourLater(it), notTodayButton(it))
            }
            val then = chainNextAfter(it.key)?.let { n ->
                val words = listOf(if (n.steps.isNotEmpty()) "${n.steps.size} steps" else amountWords(n), n.anchor).filter { w -> w.isNotEmpty() }
                ThenLine(n.key, n.title, words.joinToString("") { w -> ", $w" })
            }
            return NowPanel(it.key, label, it.title, sub, kind, buttons, links, it.steps, then)
        }

        /** "0 of 8 · first by 9:00": a paced count's next dose and the hour it's on pace until. */
        fun alsoWords(it: MeruItem): String = when {
            it.isPaced -> {
                var sum = 0.0
                val next = it.pace.sortedBy { p -> p.first }.firstOrNull { (_, portion) -> sum += portion; sum > it.amount + 1e-9 }
                "${num(it.amount)} of ${num(it.target)}" + (next?.let { (at, _) -> " · ${if (it.amount <= 0) "first" else "next"} by ${cardClock(at + HOUR_LATER_MINUTES)}" } ?: "")
            }
            else -> rowSub(it)
        }

        /** Day 07: the second of two due together, a line on the same glass under the first. */
        fun alsoLine(it: MeruItem): AlsoLine {
            val button = when (rowKind(it)) {
                RowKind.COUNT -> MeruButton(plusLabel(it).substringBefore(' '), MeruAction.PLUS, it.key, it.step, say = addWords(it))
                RowKind.TASK -> MeruButton("Done", MeruAction.TASK_DONE, it.key, say = "Mark ${it.title} done")
                RowKind.STEPS -> MeruButton("All done", MeruAction.ALL_STEPS, it.key, say = "Mark ${it.title} done, all steps")
                else -> MeruButton("Done", MeruAction.DONE, it.key, say = "Mark ${it.title} done")
            }
            return AlsoLine(it.key, it.title, alsoWords(it), button)
        }

        /** Day 01: the morning summary's card, from the morning bloom until noon. */
        val morningCard: Boolean get() = m.lastReason == BloomReason.MORNING && min < NOON && m.lastBloomAt?.let { at -> now - at < MORNING_CARD_MS } == true

        /** Day 01: "LAST NIGHT · ONE TAP · Did you keep digital sunset?", then what's next. */
        fun checkInPanel(q: List<CheckIn>, next: MeruItem?): NowPanel {
            val nextLine = next?.let { n ->
                val words = listOf(n.placeAt?.let { p -> cardClock(p) } ?: "", n.anchor).filter { w -> w.isNotEmpty() }.joinToString(" ")
                ThenLine(n.key, n.title, if (words.isEmpty()) "" else ", $words", lead = "Next")
            }
            // Day 01: "22:00 to 6:00 · logged for Monday".
            val window = q[0].takeIf { q.size == 1 }?.let { c ->
                val s = c.windowStart ?: return@let null
                val e = c.windowEnd ?: return@let null
                "${cardClock(s)} to ${cardClock(e)}"
            }
            val logged = listOfNotNull(window, i.yesterday.takeIf { y -> y.isNotEmpty() }?.let { y -> "logged for $y" }).joinToString(" · ")
            return if (q.size == 1) NowPanel(
                q[0].key, "LAST NIGHT · ONE TAP", "Did you keep ${q[0].title.lowercase()}?", logged, RowKind.CHECK,
                listOf(MeruButton("Yes, kept it", MeruAction.CHECKIN_YES, q[0].key), MeruButton("No", MeruAction.CHECKIN_NO, q[0].key)),
                emptyList(), then = nextLine,
            ) else NowPanel(
                q[0].key, "LAST NIGHT · ${q.size} TO ANSWER", q.joinToString(", ") { it.title }, logged, RowKind.CHECK,
                listOf(MeruButton("All kept", MeruAction.CHECKIN_ALL_KEPT), MeruButton("Go through", MeruAction.CHECKIN_GO_THROUGH)),
                emptyList(), then = nextLine,
            )
        }

        fun dayCard(leadKeys: List<String>): DayCardFrame {
            val v = view()
            val asked = leadKeys.mapNotNull { byKey[it] }.filter { open(it) && it.key != i.runningKey }
            // NEXT (and Close the day) name what comes next, which isn't due: taken as the due
            // lead, a 22:00 habit opened the card at 14:17 as "NOW", in saffron (phone, 2 Nov).
            val dueLead = v.lead.takeUnless { v.state == CardState.NEXT || v.state == CardState.CLOSE_DAY }
                ?.firstOrNull { open(it) && it.key != i.runningKey && !missed(it) }
            // 0.4, Day 14: on the morning card, two small changes take the now panel's place.
            val changes = emptyList<ChangeRow>()
            val lead = if (changes.isNotEmpty()) null else asked.firstOrNull() ?: dueLead ?: nextItem()
            // Day 01: last night's question leads the morning card; what's next is only its "Next" line.
            val checkInHero = morningCard && checkIns.isNotEmpty()
            val leadIsNow = !checkInHero && lead != null && (dueNow(lead) || nowish(lead) || lead.key == dueLead?.key || asked.any { a -> a.key == lead.key })
            val running = i.runningKey?.let { byKey[it] }
            // Day 07: two due together (or a bundle) share the hero: the second is its "Also now" line.
            val second = when {
                checkInHero || lead == null || !leadIsNow -> null
                asked.size >= 2 -> asked[1]
                asked.isEmpty() && v.state == CardState.TWO_AT_ONCE -> v.lead.getOrNull(1)
                else -> null
            }?.takeIf { s -> s.key != lead?.key && open(s) && s.key != i.runningKey && !missed(s) }
            // What leads the hero (and its Also now line) is not repeated below it.
            val heroKeys = setOfNotNull(lead?.key.takeUnless { checkInHero }, second?.key)
            // A bundle of three: what the bloom asked for after the hero comes first below it.
            val askedNext = asked.map { it.key } - heroKeys
            val open = counted.filter { open(it) && !missed(it) && it.key !in heroKeys && it.key != i.runningKey } +
                i.items.filter { it.kind == MeruKind.TOTAL && it.key !in heroKeys && it.key != i.runningKey }
            val laterRows = listOfNotNull(running?.let(::row)) +
                open.sortedWith(compareBy<MeruItem>({ if (it.key in askedNext) 0 else 1 }, { cardPlace(it) })).map(::row)
            val finishedItems = counted.filter { it.done || it.key in m.notToday }.sortedBy { cardPlace(it) }
            val keptN = finishedItems.count { it.done }
            val skipped = finishedItems.size - keptN
            val names = finishedItems.map { it.title }
            val finishedWords = if (finishedItems.isEmpty()) "" else {
                val counts = listOfNotNull(
                    keptN.takeIf { n -> n > 0 }?.let { n -> if (finishedItems.filter { f -> f.done }.all { f -> f.isTask }) "$n done" else "$n kept" },
                    skipped.takeIf { n -> n > 0 }?.let { n -> "$n not today" },
                ).joinToString(", ")
                counts + " · " + names.take(3).joinToString(", ") + if (names.size > 3) " +${names.size - 3}" else ""
            }
            val doneWord = if (counted.filter { it.done }.let { d -> d.isNotEmpty() && d.all { it.isTask } }) "DONE" else "KEPT"
            val stamp = listOf(i.weekday.uppercase(), cardClock(min)).filter { it.isNotEmpty() }.joinToString(" ") +
                if (morningCard) " · $total TODAY" else " · $kept $doneWord"
            val title = when {
                morningCard -> "Good morning"
                left > 0 -> "$left left today"
                allKept -> "All $total kept"
                else -> "Nothing left today"
            }
            val mala = counted.sortedBy { cardPlace(it) }.map {
                MalaDot(
                    it.key, it.hue, it.isTask,
                    when {
                        it.done -> DotState.KEPT
                        (it.key == lead?.key && leadIsNow) || it.key == second?.key -> DotState.NOW
                        missed(it) -> DotState.MISSED
                        else -> DotState.OPEN
                    },
                )
            }
            return DayCardFrame(
                title = title,
                stamp = stamp,
                mala = mala,
                now = if (checkInHero) checkInPanel(checkIns, lead) else lead?.let { nowPanel(it, leadIsNow).copy(also = second?.let(::alsoLine)) },
                changes = changes,
                overdue = i.overdue.map(::overdueRow),
                later = laterRows,
                stillCounts = counted.filter { stillCounts(it) && it.key !in heroKeys && it.key != i.runningKey }.sortedBy { cardPlace(it) }.map(::row),
                finished = finishedItems.map(::finishedRow),
                finishedWords = finishedWords,
                tuck = when {
                    tucked -> MeruButton("Wake now", MeruAction.WAKE)
                    closingDay -> MeruButton("Quiet until morning", MeruAction.TUCK_TOMORROW)
                    else -> MeruButton("Tuck away for 1 hour", MeruAction.TUCK)
                },
                evening = closingDay,
                morning = morningCard,
                tomorrow = if (closingDay) tomorrowLine() else null,
                is24 = i.is24,
                left = left,
            )
        }

        /** "Wednesday starts with [Meditate] after coffee, 6:30. 8 planned." */
        fun tomorrowLine(): TomorrowLine? {
            val w = i.tomorrowWords.ifEmpty { return null }
            val planned = i.nightWords.substringAfter(" · ", "").let { n -> if (n.isEmpty()) "" else " " + n.replaceFirstChar { c -> c.uppercase() } + "." }
            val shape = MeruButton("Shape it", MeruAction.SHAPE_TOMORROW)
            val at = w.indexOf(STARTS_WITH)
            if (at < 0) return TomorrowLine("$w.$planned", "", "", shape)
            val rest = w.substring(at + STARTS_WITH.length)
            val end = listOf(" after ", " before ", ",").map { rest.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: rest.length
            return TomorrowLine(w.substring(0, at + STARTS_WITH.length), rest.substring(0, end), rest.substring(end) + "." + planned, shape)
        }

        /** TalkBack: "Add 1 glass to Water", "Add 1 to Pushups". */
        fun addWords(it: MeruItem): String {
            val unit = when {
                it.unit.isBlank() -> ""
                it.step == 1 -> singularUnit(it.unit) ?: it.unit
                else -> it.unit
            }
            return "Add ${it.step}${if (unit.isEmpty()) "" else " $unit"} to ${it.title}"
        }
    }
}
