package com.chiraglabs.meru.meru

import com.chiraglabs.meru.notifications.ReminderPolicy
import com.chiraglabs.meru.ui.habits.singularUnit

/**
 * Meru's decisions (Meru 0.2 plan, Engine and Gap check boards). One pure
 * function reads the day and returns the card, an optional silent peek and
 * the next time to look. The Android side only posts the frame and arms one
 * alarm, so every rule here is a unit test.
 *
 * Rules, by test name in MeruEngineTest: budgetSpacesBlooms,
 * bundlesCloseItems, quietItemsNeverBloom, firmIgnoresBudget,
 * paceBloomsTwoBehind, stepsStayOnTheCard, chainLeadsAfterKept,
 * morningFoldsIn, eveningBalancedAndUp, lastCallOnTrackOnly,
 * quietHoursNoPeek, laterTwiceQuietsToday, sundayLookBack.
 *
 * 0.3 adds the bead (Meru 0.3 plan, Bead board). Its rules hold only when
 * [MeruInputs.bead] is on; without it the card and peeks are 0.2's exactly.
 * Rules 15 to 23: dawnFifteenBefore, beadBloomNoPeek, bloomWaitsForUnlock,
 * morningAtFirstUnlock, chainBloomsAfterGold, overdueIsACount,
 * nightSkyRules, holdPicksMostBehind, allKeptOnce.
 */
object MeruEngine {

    /** Rule 15: the sky turns dawn this long before a window opens. */
    const val DAWN_MINUTES = 15
    /** Rule 19: gold this long, then the chain. */
    const val GOLD_MS = 1_200L
    /** The chain may still bloom this long after you kept the one before it. */
    const val CHAIN_MINUTES = 10
    /** A pill holds this long, then folds back into the bead. */
    const val PILL_MS = 6_000L
    /** The chain's pill holds as long as its Undo kept (MeruNotifier.UNDO_MS): Beads board, "Undo kept stays 10 s". */
    const val UNDO_HOLD_MS = 10_000L

    const val LATER_MINUTES = 15
    const val TUCK_MINUTES = 60
    const val LAST_CALL_MINUTES = 10

    /** How long a task, or a habit with no window, leads the card after its time. */
    const val LEADS_MINUTES = 60
    const val TIMES_UP_MINUTES = 30
    const val NOON = 12 * 60
    const val LOOK_BACK_MINUTE = 18 * 60
    private const val DAY_MINUTES = 24 * 60
    private const val MIN = 60_000L

    /** 0.4: a bloom waits for a pause this long at most. */
    const val PAUSE_WAIT_MINUTES = 10
    /** A pause this recent still counts for a bloom coming due now (the unlock that woke it). */
    const val PAUSE_GRACE_MS = 60_000L

    /** What waits for a pause: everything that blooms on time but isn't urgent. */
    private val waitsForPause = setOf(BloomReason.DUE, BloomReason.LATER, BloomReason.PACE, BloomReason.EVENING, BloomReason.LOOK_BACK)

    /** An inexact alarm may land this late; a Firm item due inside it makes the alarm exact. */
    const val INEXACT_WINDOW_MS = 5 * MIN

    fun decide(inputs: MeruInputs, memory: MeruMemory): MeruFrame {
        val rolled = rollOver(inputs, memory)
        var (mem, bloom) = Day(inputs, rolled).bloom()
        // Main board, decision 8: "Something comes due while you're mid-scroll: the bead shows dawn and waits."
        var heldForPause = false
        var held: List<String> = emptyList()
        // Rule 17: with the bead, a bloom due while the screen is off waits for the unlock. Firm doesn't wait.
        // State 14: a call or the camera holds it the same way; Firm still peeks in the shade. When it
        // ends, the usual bundling makes one bloom of what came due meanwhile.
        // 0.4: a listed app in front (a video, a game) holds it the same way; leaving it is a pause.
        if (inputs.bead && (!inputs.screenOn || inputs.away || inputs.tuckApp) && bloom != null && bloom.kind != BloomKind.FIRM) {
            // Held for a listed app: something waits, so Meru watches for you leaving it.
            mem = if (inputs.tuckApp) rolled.copy(waitingSince = rolled.waitingSince.takeIf { it > 0L } ?: inputs.now) else rolled
            held = bloom.keys
            bloom = null
        } else if (inputs.bead && bloom != null && bloom.reason in waitsForPause) {
            // 0.4: a bloom waits for a pause, at most 10 minutes. Firm, Time's up, the chain and last call don't wait.
            val since = if (rolled.waitingSince > 0L) rolled.waitingSince else inputs.now
            val paused = inputs.atRest || inputs.lastPauseAt >= since - PAUSE_GRACE_MS
            if (!paused && inputs.now - since < PAUSE_WAIT_MINUTES * MIN) {
                mem = rolled.copy(waitingSince = since)
                held = bloom.keys
                bloom = null
                heldForPause = true
            } else {
                mem = mem.copy(waitingSince = 0L)
            }
        } else if (bloom != null || !inputs.bead) {
            // A Firm, chain or Time's up bloom going out doesn't restart the wait of one still held:
            // its 10 minutes run from when it came due ("Never more than 10 minutes").
            val stillWaiting = inputs.bead && mem.waitingSince > 0L && Day(inputs, mem).anyDue()
            if (!stillWaiting) mem = mem.copy(waitingSince = 0L)
        } else if (mem.waitingSince > 0L && !Day(inputs, mem).anyDue()) {
            // What waited was kept, skipped or moved meanwhile.
            mem = mem.copy(waitingSince = 0L)
        }
        val day = Day(inputs, mem)
        val (wakeAt, exact) = day.nextWake()
        return MeruFrame(
            card = day.card(),
            // Rule 16: with the bead out, a bloom shows on the bead instead of peeking. Firm still peeks.
            peek = bloom?.takeIf { !inputs.bead || it.kind == BloomKind.FIRM }?.let { day.peekCard(it) },
            bloom = bloom,
            nextWakeAt = wakeAt,
            exact = exact,
            memory = mem,
            // Slice 6: a bloom stays out on the bead for its time, across the frames after it.
            bead = if (inputs.bead) day.bead(bloom ?: day.heldBloom(), heldForPause) else null,
            waitingKeys = if (mem.waitingSince > 0L) held else emptyList(),
        )
    }

    /**
     * 0.4: whether something would bloom now over an app (not Firm, which never waits),
     * read as if you were at rest. Only then does Meru read the app in front
     * (Main board: "Meru checks only while it is holding a bloom").
     */
    fun wouldBloom(inputs: MeruInputs, memory: MeruMemory): Boolean {
        val rolled = rollOver(inputs, memory)
        if (rolled.waitingSince > 0L) return true
        val b = Day(inputs, rolled).bloom().second ?: return false
        return b.kind != BloomKind.FIRM
    }

    /** You looked at the bloom (opened the card from it, or tapped it): it doesn't come back out. */
    fun seen(memory: MeruMemory, now: Long): MeruMemory = memory.copy(beadSeenAt = now)

    /**
     * The day card over other apps (0.3 slice 5). [leadKeys]: what a bloom's
     * words asked for, on top; empty for a tap on the bead.
     */
    fun dayCard(inputs: MeruInputs, memory: MeruMemory, leadKeys: List<String> = emptyList(), habitsOnly: Boolean = false): DayCardFrame {
        val m = rollOver(inputs, memory)
        val day = Day(inputs, m)
        // 5 Nov: with the Tasks page beside it, the Habits page leaves tasks to that page.
        // Day 01's morning summary stays whole: it opens on the overdue task.
        if (!habitsOnly || day.morningCard) return day.dayCard(leadKeys)
        return Day(inputs.copy(items = inputs.items.filterNot { it.isTask }, overdue = emptyList()), m).dayCard(leadKeys)
    }

    /**
     * 5 Nov, which page the card opens on (Prototype board), 0 Habits, 1 Tasks: a
     * bloom opens the page of what bloomed (a task, Tasks); the morning card is the
     * habits; back within a minute, the page you left; otherwise Settings › Meru › Opens on.
     */
    fun cardPage(keys: List<String>, morning: Boolean, recent: Boolean, last: Int, opensOnTasks: Boolean): Int = when {
        keys.isNotEmpty() -> if (keys.first().startsWith("t:")) 1 else 0
        morning -> 0
        recent -> last
        else -> if (opensOnTasks) 1 else 0
    }

    /**
     * 5 Nov, Tasks in Meru (Prototype board): the card's Tasks page. [leadKey]: a
     * task that bloomed, on top under Due now while it's open and due.
     */
    fun tasksPage(inputs: MeruInputs, leadKey: String? = null): TasksFrame {
        val all = inputs.tasks
        val lead = leadKey?.let { k -> all.firstOrNull { it.key == k && !it.done && it.day != null && it.day <= 0 } }
        val open = all.filter { !it.done && it.key != lead?.key }
        val order = compareBy<MeruTask>({ it.day ?: Int.MAX_VALUE }, { it.minute ?: Int.MAX_VALUE }, { it.title.lowercase() })
        fun line(t: MeruTask): TaskLine {
            val d = t.day
            val time = when {
                d != null && (d < 0 || d >= 2) -> t.dueWords
                else -> t.minute?.let { meruClock(it, inputs.is24) }.orEmpty()
            }
            return TaskLine(t.key, t.title, t.note, time, overdue = d != null && d < 0, high = t.high, done = t.done)
        }
        fun group(key: String, title: String, pick: (MeruTask) -> Boolean) =
            open.filter(pick).sortedWith(order).takeIf { it.isNotEmpty() }?.let { TaskGroup(key, title, it.map(::line)) }
        val sections = listOfNotNull(
            lead?.let { TaskGroup("now", "Due now", listOf(line(it)), now = true) },
            group("overdue", "Overdue") { it.day != null && it.day < 0 },
            group("today", "Today") { it.day == 0 },
            group("tomorrow", "Tomorrow") { it.day == 1 },
            group("upcoming", "Upcoming") { it.day != null && it.day >= 2 },
            group("someday", "Someday") { it.day == null },
        )
        val left = all.count { !it.done && it.day != null && it.day <= 0 }
        val done = all.filter { it.done }.map { it.title }
        val stamp = listOf(inputs.weekday.uppercase(), meruClock(inputs.nowMinute, inputs.is24)).filter { it.isNotEmpty() }.joinToString(" ") +
            " · ${done.size} DONE"
        return TasksFrame(
            title = when (left) {
                0 -> "Nothing left today"
                1 -> "1 task today"
                else -> "$left tasks today"
            },
            stamp = stamp,
            left = left,
            sections = sections,
            finishedWords = if (done.isEmpty()) "" else "${done.size} done · " + done.take(3).joinToString(", ") + if (done.size > 3) " +${done.size - 3}" else "",
            is24 = inputs.is24,
        )
    }

    /** An hour later, from the day card's rows. */
    const val HOUR_LATER_MINUTES = 60

    private const val STARTS_WITH = " starts with "

    /** The morning summary's card stays the morning card this long after it opened. */
    private const val MORNING_CARD_MS = 3 * 60 * MIN

    /** After an action: "Kept on plan · strength 87", then what's next, with Undo kept. */
    fun keptCard(inputs: MeruInputs, memory: MeruMemory, keptKey: String, onPlan: Boolean): MeruCard =
        Day(inputs, rollOver(inputs, memory)).keptCard(keptKey, onPlan)

    // ── What the buttons change in Meru's memory ─────────────────────────

    /** Later: back in 15 min (or [minutes]: An hour later). Later twice: quiet on it for today. */
    fun later(memory: MeruMemory, key: String, now: Long, minutes: Int = LATER_MINUTES): MeruMemory = memory.copy(
        later = memory.later + (key to now + minutes * MIN),
        laterCount = memory.laterCount + (key to (memory.laterCount[key] ?: 0) + 1),
        bloomed = memory.bloomed - key,
    )

    /** Not today: no more blooms for it today. It still counts as missed. */
    fun notToday(memory: MeruMemory, key: String): MeruMemory =
        memory.copy(notToday = memory.notToday + key, later = memory.later - key)

    fun tuck(memory: MeruMemory, now: Long): MeruMemory = memory.copy(tuckedUntil = now + TUCK_MINUTES * MIN)

    /** Tuck till tomorrow (drag down onto the moon): night until Waking up tomorrow. */
    fun tuckTill(memory: MeruMemory, until: Long): MeruMemory = memory.copy(tuckedUntil = until)

    /** Tomorrow at Waking up: when Tuck till tomorrow ends. */
    fun tomorrowMorning(inputs: MeruInputs): Long = inputs.nextMidnight + inputs.wakeMinute * MIN

    fun wake(memory: MeruMemory): MeruMemory = memory.copy(tuckedUntil = 0L)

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

        /** Something could bloom now, before budgets and pauses. */
        fun anyDue(): Boolean = i.items.any(::bloomable) || i.items.any { open(it) && it.isPaced && !missed(it) && behind(it, min) >= 2 }

        fun bloomable(it: MeruItem) =
            dueNow(it) && it.nudge != Nudge.QUIET && it.key !in m.bloomed && !quietedToday(it)

        /**
         * Slice 6 (Motion board: "holds 6 s, folds back"): the bead's last bloom,
         * still out for its time on the frames after it, where nothing new
         * blooms. Time's up stays until you look, within its half hour. It
         * folds at once when you act on it, push it to Later, say Not today,
         * start its timer, open the card from it, or the night comes.
         */
        fun heldBloom(): MeruBloom? {
            val at = m.lastBloomAt ?: return null
            val reason = m.lastReason ?: return null
            if (!i.bead || at > now || m.beadSeenAt >= at || quiet || tucked || i.dnd || i.away) return null
            val holdMs = when (reason) {
                BloomReason.MORNING, BloomReason.FIRM -> return null
                BloomReason.TIMES_UP -> TIMES_UP_MINUTES * MIN
                BloomReason.CHAIN -> UNDO_HOLD_MS
                else -> PILL_MS
            }
            if (now - at >= holdMs) return null
            val keys = m.lastKeys
            val live = when (reason) {
                BloomReason.PACE -> keys.filter { k -> byKey[k]?.let { open(it) && !laterHeld(it) && behind(it, min) >= 2 } == true }
                BloomReason.TIMES_UP, BloomReason.ALL_KEPT, BloomReason.LOOK_BACK -> keys
                else -> keys.filter { k -> byKey[k]?.let { open(it) && !laterHeld(it) && it.key != i.runningKey } == true }
            }
            if (keys.isNotEmpty() && live.isEmpty()) return null
            if (reason == BloomReason.TIMES_UP && i.timesUp == null) return null
            return MeruBloom(BloomKind.PEEK, reason, live)
        }

        /** The minute of the first dose not yet in. */
        fun nextDose(it: MeruItem): Int? {
            var sum = 0.0
            for ((minute, portion) in it.pace.sortedBy { p -> p.first }) {
                sum += portion
                if (sum > it.amount + 1e-9) return minute
            }
            return null
        }

        /** Other things due within the bundle window come along, the earliest leading (rule 2). */
        fun joins(lead: MeruItem): List<String> {
            val until = min + level.bundleMinutes
            return i.items.filter { o ->
                o.key != lead.key && open(o) && !chained(o) && !laterHeld(o) && o.key != i.runningKey &&
                    o.nudge == Nudge.NORMAL && !quietedToday(o) && when {
                        // A paced count joins only when one of its doses is due and not yet in.
                        o.isPaced -> !missed(o) && nextDose(o)?.let { d -> d <= min } == true && o.amount < o.target
                        o.key in m.bloomed -> false
                        else -> o.placeAt?.let { p -> p <= until && min <= leadsUntil(o) } == true
                    }
            }.sortedBy { it.placeAt ?: DAY_MINUTES }.map { it.key }
        }

        // ── Rules 1–13: whether to peek now ─────────────────────────────

        fun bloom(): Pair<MeruMemory, MeruBloom?> {
            val mem = m.copy(paceAlerted = m.paceAlerted.filter { k -> byKey[k]?.let { behind(it, min) >= 2 } == true }.toSet())
            val due = i.items.filter(::bloomable).sortedBy { since(it) }

            // Rule 11: at night nothing peeks; what comes due waits on the card instead of bursting at morning.
            if (quiet) return mem.copy(bloomed = mem.bloomed + due.map { it.key }) to null

            fun record(reason: BloomReason, keys: List<String>, budgeted: Boolean, kind: BloomKind = BloomKind.PEEK, more: MeruMemory.() -> MeruMemory = { this }): Pair<MeruMemory, MeruBloom> {
                var n = mem.more().copy(lastBloomAt = now, lastReason = reason, lastKeys = keys, bloomsToday = mem.bloomsToday + 1)
                if (budgeted) n = n.copy(lastBudgetedAt = now)
                return n to MeruBloom(kind, reason, keys)
            }

            // Rule 4: Firm peeks over the budget (and through a tuck: it's the one you must not miss).
            val firm = due.filter { it.nudge == Nudge.FIRM }.map { it.key }
            if (firm.isNotEmpty()) return record(BloomReason.FIRM, firm, budgeted = false, kind = BloomKind.FIRM) { copy(bloomed = bloomed + firm) }

            // Rule 12: Tuck 1 h stops peeks; the card stays. Rule 21: with the bead, Do Not Disturb is night too.
            if (tucked || (i.bead && i.dnd)) return mem to null

            // Rule 14: a timer reaching its goal doesn't count against the budget.
            val tu = i.timesUp
            if (tu != null && tu.at > mem.timesUpShown && now - tu.at <= TIMES_UP_MINUTES * MIN) {
                return record(BloomReason.TIMES_UP, listOf(tu.key), budgeted = false) { copy(timesUpShown = tu.at) }
            }

            // Rule 19: with the bead, what you kept turns gold first; nothing else blooms over it.
            val k = i.kept
            if (i.bead && k != null && now >= k.at && now < k.at + GOLD_MS) return mem to null

            // Rule 23: with the bead, one full gold bloom once everything is kept, once a day.
            if (i.bead && allKept && !mem.allKeptDone) {
                return record(BloomReason.ALL_KEPT, emptyList(), budgeted = false) { copy(allKeptDone = true) }
            }

            // Rule 19: then the habit planned after it blooms, outside the budget: you just acted.
            if (i.bead && k != null) {
                val next = chainFor(k)?.takeIf { it.key !in mem.bloomed }
                if (next != null) return record(BloomReason.CHAIN, listOf(next.key), budgeted = false) { copy(bloomed = bloomed + next.key) }
            }

            // Later brings an item back on time, outside the budget.
            val back = due.firstOrNull { it.key in mem.later }
            if (back != null) {
                val keys = listOf(back.key) + joins(back)
                return record(BloomReason.LATER, keys, budgeted = false) { copy(bloomed = bloomed + keys) }
            }

            // Rule 1: at most one bloom per budget. A last bloom "in the future" (the clock went back) doesn't count.
            val last = mem.lastBudgetedAt?.takeIf { it <= now }
            if (last != null && now - last < level.budgetMinutes * MIN) return mem to null

            // Rule 8: the morning, at Waking up.
            if (i.morningOn && !mem.morningDone && min >= i.wakeMinute && min < NOON) {
                return record(BloomReason.MORNING, emptyList(), budgeted = true) { copy(morningDone = true) }
            }

            // Rules 2 and 3: a window opens or a task is due.
            val lead = due.firstOrNull()
            if (lead != null) {
                val keys = listOf(lead.key) + joins(lead)
                return record(BloomReason.DUE, keys, budgeted = true) { copy(bloomed = bloomed + keys) }
            }

            // Rule 10: Keep me on track's last call, 10 min before a window closes.
            if (level == MeruLevel.ON_TRACK) {
                val call = i.items.firstOrNull { lastCall(it) && it.key !in mem.lastCalled }
                if (call != null) return record(BloomReason.LAST_CALL, listOf(call.key), budgeted = true) { copy(lastCalled = lastCalled + call.key) }
            }

            // Rule 5: paced counts peek only when 2 or more behind.
            val slow = i.items.firstOrNull {
                open(it) && it.isPaced && !missed(it) && it.nudge != Nudge.QUIET && !laterHeld(it) && !quietedToday(it) &&
                    it.key != i.runningKey && it.key !in mem.paceAlerted && behind(it, min) >= 2
            }
            if (slow != null) return record(BloomReason.PACE, listOf(slow.key), budgeted = true) { copy(paceAlerted = paceAlerted + slow.key) }

            // Rule 9: close the day, Balanced and up. What's planned inside the bundle window joins it.
            if (i.eveningOn && level != MeruLevel.LIGHT && !mem.eveningDone && min >= i.eveningMinute) {
                val until = min + level.bundleMinutes
                val keys = i.items.filter { o ->
                    open(o) && !o.isPaced && o.nudge == Nudge.NORMAL && o.key !in mem.bloomed && o.key != i.runningKey &&
                        o.placeAt?.let { p -> p in min..until && !missed(o) } == true
                }.map { it.key }
                return record(BloomReason.EVENING, keys, budgeted = true) { copy(eveningDone = true, bloomed = bloomed + keys) }
            }

            // Rule 13: Sunday's look-back at 18:00.
            if (i.isSunday && i.lookBackOn && i.lookBack != null && !mem.lookBackDone && min >= LOOK_BACK_MINUTE) {
                return record(BloomReason.LOOK_BACK, emptyList(), budgeted = true) { copy(lookBackDone = true) }
            }
            return mem to null
        }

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

        /** Rule 19: the chain's next link, once the gold is over and while what you kept is fresh. */
        fun chainFor(k: KeptMoment): MeruItem? {
            if (now < k.at + GOLD_MS || now - k.at > CHAIN_MINUTES * MIN) return null
            return chainNextAfter(k.key)?.takeIf { it.nudge != Nudge.QUIET && !laterHeld(it) && !quietedToday(it) }
        }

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

        fun paceWords(): String? {
            val p = i.items.firstOrNull { it.isPaced && open(it) } ?: return null
            val b = behind(p, min)
            val state = if (b == 0) "on pace" else "$b behind"
            return "${p.title} ${num(p.amount)} of ${num(p.target)}, $state"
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

        fun nextTitle(next: MeruItem): String {
            val w = whenWords(next)
            return "$left left · next: ${next.title}" + if (w.isNotEmpty()) ", $w" else ""
        }

        fun nextBody(): String = listOfNotNull("$kept of $total kept today", paceWords()).joinToString(" · ")

        fun nowTitle(it: MeruItem): String {
            val parts = listOfNotNull(whenWords(it).ifEmpty { null }, it.windowEnd?.let { e -> "until ${clock(e)}" })
            return it.title + if (parts.isNotEmpty()) " · " + parts.joinToString(", ") else ""
        }

        fun nowBody(it: MeruItem): String = listOf(amountWords(it), "$left left today").filter { s -> s.isNotEmpty() }.joinToString(" · ")

        fun shortWords(it: MeruItem): String = when {
            it.isPaced -> "${it.title} ${num(it.amount)} of ${num(it.target)}"
            it.kind == MeruKind.TIME -> "${it.title} ${num(it.target)} min" + (it.windowEnd?.let { e -> ", until ${clock(e)}" } ?: "")
            it.isTask -> "${it.title}, due ${clock(it.nudgeAt ?: 0)}"
            else -> it.title + (it.windowEnd?.let { e -> ", until ${clock(e)}" } ?: "")
        }

        fun stepsTitle(it: MeruItem): String {
            val n = it.steps.indexOfFirst { s -> !s.done }.let { idx -> if (idx < 0) it.steps.size else idx + 1 }
            return "${it.title} · $n of ${it.steps.size} steps"
        }

        fun nextStepWords(it: MeruItem): String = it.steps.firstOrNull { s -> !s.done }?.let { s -> "Next: ${s.title}" } ?: "All steps done"

        // ── The card in each state ──────────────────────────────────────

        fun card(): MeruCard {
            val v = view()
            val c = render(v, peek = false)
            if (!tucked || v.state == CardState.FIRM || v.state == CardState.NIGHT) return c
            val untilMinute = ((m.tuckedUntil - i.today) / MIN).toInt()
            return c.copy(
                state = CardState.TUCKED,
                body = "Tucked until ${clock(untilMinute)} · no peeks",
                alert = null,
                buttons = listOf(MeruButton("Wake now", MeruAction.WAKE)),
            )
        }

        fun peekCard(b: MeruBloom): MeruCard {
            val items = b.keys.mapNotNull { byKey[it] }
            val v = when (b.reason) {
                BloomReason.MORNING -> view().takeIf { it.state == CardState.MORNING || it.state == CardState.OVERDUE } ?: View(CardState.MORNING)
                BloomReason.EVENING -> View(CardState.CLOSE_DAY, listOfNotNull(nextItem()))
                BloomReason.PACE -> View(CardState.BEHIND, items)
                BloomReason.LAST_CALL -> View(CardState.LAST_CALL, items)
                BloomReason.TIMES_UP -> View(CardState.TIMES_UP)
                BloomReason.LOOK_BACK -> View(CardState.LOOK_BACK)
                BloomReason.FIRM -> View(CardState.FIRM, items.take(1))
                BloomReason.ALL_KEPT -> View(CardState.ALL_KEPT)
                BloomReason.DUE, BloomReason.LATER, BloomReason.CHAIN -> when {
                    items.size >= 2 -> View(CardState.TWO_AT_ONCE, items.take(2))
                    items.firstOrNull()?.isTask == true -> View(CardState.TASK_DUE, items)
                    items.firstOrNull()?.steps?.isNotEmpty() == true -> View(CardState.STEPS, items)
                    else -> View(CardState.NOW, items)
                }
            }
            return render(v, peek = true, morningPeek = b.reason == BloomReason.MORNING)
        }

        fun render(v: View, peek: Boolean, morningPeek: Boolean = false): MeruCard {
            val lead = v.lead.firstOrNull()
            return when (v.state) {
                CardState.MORNING -> morning(morningPeek)
                CardState.OVERDUE -> overdue()
                CardState.NOW -> {
                    val it = lead!!
                    val buttons = if (peek) {
                        listOf(primary(it), later(it), notTodayButton(it))
                    } else {
                        listOfNotNull(primary(it), second(it, dueNow = true), tuck)
                    }
                    base(CardState.NOW, nowTitle(it), nowBody(it), buttons, it)
                }
                CardState.TWO_AT_ONCE -> {
                    val (a, b) = v.lead
                    val first = if (a.kind == MeruKind.TIME) MeruButton("Start ${num(a.target)} min", MeruAction.START, a.key) else primary(a)
                    val buttons = if (peek) listOf(first, primary(b), later(a)) else listOf(first, primary(b), tuck)
                    base(CardState.TWO_AT_ONCE, "${v.lead.size} now · ${a.title}, ${b.title}", "${shortWords(a)} · ${shortWords(b)}", buttons, a)
                }
                CardState.TASK_DUE -> {
                    val it = lead!!
                    val due = it.nudgeAt ?: min
                    val title = it.title + if (min - due <= 5) " · due now" else " · due ${clock(due)}"
                    val buttons = if (peek) {
                        listOf(MeruButton("Done", MeruAction.TASK_DONE, it.key), MeruButton("Tomorrow", MeruAction.TASK_TOMORROW, it.key))
                    } else {
                        listOfNotNull(MeruButton("Done", MeruAction.TASK_DONE, it.key), second(it, dueNow = true), tuck)
                    }
                    base(CardState.TASK_DUE, title, it.note.ifEmpty { "$left left today" }, buttons, it)
                }
                CardState.FIRM -> {
                    val it = lead!!
                    val due = since(it) ?: min
                    val title = it.title + if (min - due <= 5) " · due now" else " · due ${clock(due)}"
                    val buttons = listOfNotNull(primary(it), later(it), if (peek) null else tuck)
                    base(CardState.FIRM, title, "Firm · stays first until you act", buttons, it)
                }
                CardState.LAST_CALL -> {
                    val it = lead!!
                    val end = it.windowEnd ?: min
                    val buttons = listOfNotNull(primary(it, short = true), notTodayButton(it), if (peek) null else tuck)
                    base(CardState.LAST_CALL, "Last ${maxOf(1, end - min)} min · ${it.title}", "On plan until ${clock(end)}", buttons, it)
                }
                CardState.STEPS -> {
                    val it = lead!!
                    val buttons = listOf(
                        MeruButton("Done", MeruAction.STEP_DONE, it.key),
                        MeruButton("All done", MeruAction.ALL_STEPS, it.key),
                        later(it),
                    )
                    base(CardState.STEPS, stepsTitle(it), nextStepWords(it), buttons, it)
                }
                CardState.BEHIND -> {
                    val it = lead!!
                    val plus = MeruButton("+${it.step}", MeruAction.PLUS, it.key, it.step)
                    val buttons = listOfNotNull(plus, later(it), if (peek) null else tuck)
                    base(CardState.BEHIND, "${it.title} · ${num(it.amount)} of ${num(it.target)}", "${behind(it, min)} behind your pace", buttons, it)
                }
                CardState.TIMES_UP -> {
                    val tu = i.timesUp!!
                    val next = chainNextAfter(tu.key) ?: nextItem()
                    val body = next?.let { n -> "Next: ${n.title}" + whenWords(n).let { w -> if (w.isNotEmpty()) ", $w" else "" } } ?: "$left left today"
                    val undo = MeruButton("Undo", MeruAction.UNDO, tu.key)
                    val buttons = listOfNotNull(next?.let { primary(it) }, undo, if (peek) null else tuck)
                    base(CardState.TIMES_UP, "${tu.title} · ${tu.minutes} min, kept", body, buttons, next)
                }
                CardState.CLOSE_DAY -> closeDay(lead)
                CardState.ALL_KEPT -> base(CardState.ALL_KEPT, "All $total kept today", i.tomorrowWords, emptyList())
                CardState.NIGHT -> base(CardState.NIGHT, "Quiet until morning", i.nightWords, emptyList(), alert = null, mala = false)
                CardState.LOOK_BACK -> {
                    val lb = i.lookBack!!
                    base(CardState.LOOK_BACK, lb.title, lb.body, listOf(MeruButton("Look back", MeruAction.LOOK_BACK)), alert = null)
                }
                CardState.NEXT, CardState.TUCKED, CardState.KEPT_NEXT -> {
                    if (lead == null) {
                        base(CardState.NEXT, if (left == 0) "Nothing left today" else "$left left today", nextBody(), listOf(tuck))
                    } else {
                        val due = dueNow(lead)
                        base(CardState.NEXT, nextTitle(lead), nextBody(), listOfNotNull(primary(lead), second(lead, due), tuck), lead)
                    }
                }
            }
        }

        /** Rule 8 and Day 01: last night's question first, then the overdue task, then the day. */
        fun morning(peek: Boolean): MeruCard {
            val title = "Good morning · $total today"
            val q = checkIns
            return when {
                q.size == 1 -> base(
                    CardState.MORNING, title, "Did you keep ${q[0].title.lowercase()}?",
                    listOf(MeruButton("Yes, kept it", MeruAction.CHECKIN_YES, q[0].key), MeruButton("No", MeruAction.CHECKIN_NO, q[0].key)),
                )
                q.size > 1 -> base(
                    CardState.MORNING, title, "${q.size} from last night to answer",
                    listOf(MeruButton("All kept", MeruAction.CHECKIN_ALL_KEPT), MeruButton("Go through", MeruAction.CHECKIN_GO_THROUGH)),
                )
                i.overdue.isNotEmpty() && peek -> overdue().copy(state = CardState.MORNING)
                else -> {
                    val first = nextItem()
                    val body = first?.let { f -> "First: ${f.title}" + whenWords(f).let { w -> if (w.isNotEmpty()) ", $w" else "" } } ?: nextBody()
                    base(CardState.MORNING, title, body, if (peek) emptyList() else listOf(tuck), first)
                }
            }
        }

        fun overdue(): MeruCard {
            val o = i.overdue
            if (o.size == 1) {
                val t = o[0]
                val buttons = listOfNotNull(
                    MeruButton("Done", MeruAction.TASK_DONE, t.key),
                    i.freeSlotMinute?.let { s -> MeruButton("Today, ${clock(s)}", MeruAction.TASK_TODAY, t.key, s) },
                    MeruButton("Tomorrow", MeruAction.TASK_TOMORROW, t.key),
                )
                return base(CardState.OVERDUE, "${t.title} · due ${t.dueWords}", "", buttons)
            }
            val oldest = o.first()
            return base(
                CardState.OVERDUE, "${o.size} overdue", "${oldest.title}, due ${oldest.dueWords}, and ${o.size - 1} more",
                listOf(MeruButton("All to today", MeruAction.ALL_TO_TODAY), MeruButton("Open Tasks", MeruAction.OPEN_TASKS)),
                alert = null,
            )
        }

        /** Rule 9 and Day 13: what's next tonight, what's still open, and one look at tomorrow. */
        fun closeDay(next: MeruItem?): MeruCard {
            val shape = MeruButton("Shape it", MeruAction.SHAPE_TOMORROW)
            if (next == null || left == 0) {
                return base(CardState.CLOSE_DAY, "All $kept kept today".takeIf { kept == total } ?: "$kept of $total kept today", i.tomorrowWords, listOf(shape))
            }
            val others = i.items.filter { open(it) && !missed(it) && it.key != next.key && !it.isPaced }.map { it.title }
            val at = next.placeAt?.takeIf { p -> p >= min && (next.windowStart != null || (next.isTask && !next.allDay)) }
            val nextWords = (at?.let { p -> "Next ${clock(p)}: " } ?: "Next: ") + next.title
            val body = nextWords + when (others.size) {
                0 -> ""
                1 -> " · ${others[0]} still open"
                else -> " · ${others.size} more still open"
            }
            val act = when (next.kind) {
                MeruKind.TIME, MeruKind.CHECK -> primary(next).copy(label = "Start now")
                else -> primary(next)
            }
            return base(CardState.CLOSE_DAY, "$left left today · $kept kept", body, listOf(act, notTodayButton(next), shape), next)
        }

        fun keptTitle(keptKey: String, onPlan: Boolean): String =
            (if (onPlan) "Kept on plan" else "Kept") + (i.strength[keptKey]?.let { " · strength $it" } ?: "")

        fun keptCard(keptKey: String, onPlan: Boolean): MeruCard {
            val title = keptTitle(keptKey, onPlan)
            val next = chainNextAfter(keptKey) ?: nextItem()
            val body = next?.let { n -> "Next: ${n.title}" + whenWords(n).let { w -> if (w.isNotEmpty()) ", $w" else "" } } ?: "$left left today"
            val buttons = listOfNotNull(MeruButton("Undo kept", MeruAction.UNDO, keptKey), next?.let { primary(it) })
            return base(CardState.KEPT_NEXT, title, body, buttons, next)
        }

        // ── The day card over other apps (0.3 slice 5) ──────────────────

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
            note = if (morningCard) "Done clears the red count on the bead." else null,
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
                val sub = listOfNotNull(head.ifEmpty { null }, "the bead turns to night".takeIf { _ -> i.bead && runsIntoQuiet(it) }).joinToString(" · ")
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

        /** Its window runs into quiet hours: with the bead on, Meru turns to night inside it (Day 13). */
        fun runsIntoQuiet(it: MeruItem): Boolean {
            if (!i.quietOn) return false
            val s = it.windowStart ?: return false
            val e = it.windowEnd ?: return false
            return ReminderPolicy.inQuiet(Math.floorMod(e - 1, DAY_MINUTES), i.wakeMinute, i.bedMinute) || (s < i.bedMinute && e > i.bedMinute)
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
            val changes = if (morningCard && checkIns.isEmpty() && asked.isEmpty()) i.coach.map(::changeRow) else emptyList()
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

        fun changeRow(c: CoachChange): ChangeRow {
            val (title, line) = MeruCoach.words(c, i.is24)
            return when (c) {
                is CoachChange.StepBack -> ChangeRow(
                    c.key, c.title, title, line,
                    MeruButton("Sounds good", MeruAction.COACH_STEP_BACK, c.key, say = "Stop blooming for ${c.title}"),
                    MeruButton("Keep blooming", MeruAction.COACH_KEEP, c.key, say = "Keep blooming for ${c.title}"),
                    strength = c.strength,
                )
                is CoachChange.BetterTime -> ChangeRow(
                    c.key, c.title, title, line,
                    MeruButton("Move to ${cardClock(c.to)}", MeruAction.COACH_MOVE, c.key, c.to, say = "Move ${c.title} to ${cardClock(c.to)}"),
                    MeruButton("Leave it", MeruAction.COACH_LEAVE, c.key, say = "Leave ${c.title} where it is"),
                )
            }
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

        // ── The bead (0.3) ──────────────────────────────────────────────

        /** Rule 15: a Normal or Firm habit or task that blooms on its own and hasn't yet today. */
        fun dawnable(it: MeruItem) =
            open(it) && it.nudgeAt != null && !it.isPaced && !chained(it) && it.nudge != Nudge.QUIET &&
                !quietedToday(it) && it.key != i.runningKey && it.key !in m.bloomed

        /** Rule 15: dawn from 15 min before its window opens until it's due. */
        fun dawnFor(): MeruItem? = i.items.filter { o ->
            val due = since(o)
            dawnable(o) && !laterHeld(o) && due != null && (o.placeAt ?: due) - DAWN_MINUTES <= min && min < due
        }.minByOrNull { since(it) ?: DAY_MINUTES }

        /** Today's open beads for the tail: the next one first, then the day in order. */
        fun tail(): List<Bead> {
            val next = nextItem()?.key
            return counted.filter { open(it) && !missed(it) && it.key != i.runningKey }
                .sortedWith(compareBy<MeruItem>({ if (it.key == next) 0 else 1 }, { place(it) }))
                .map { Bead(BeadState.OPEN, it.hue, it.isTask, it.key) }
        }

        /** Rule 22: +1 goes to the paced count furthest behind; with none paced, the count leading the card. */
        fun hold(v: View): MeruButton? {
            val paced = i.items.filter { it.kind == MeruKind.COUNT && it.isPaced && open(it) && it.amount < it.target }
            val pick = paced.maxWithOrNull(compareBy<MeruItem> { behind(it, min) }.thenByDescending { nextDose(it) ?: DAY_MINUTES })
                ?: v.lead.firstOrNull { open(it) && (it.kind == MeruKind.COUNT || it.kind == MeruKind.TOTAL) }
                ?: return null
            return MeruButton("+${pick.step} ${pick.title}", MeruAction.PLUS, pick.key, pick.step, say = addWords(pick))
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

        /** TalkBack for the bloom's first action: "Start Meditate", "Mark Read done". */
        fun sayFor(it: MeruItem, b: MeruButton): MeruButton = b.copy(
            say = when (b.action) {
                MeruAction.START -> "Start ${it.title}"
                MeruAction.PLUS -> addWords(it)
                MeruAction.STEP_DONE -> "Tick the next step of ${it.title}"
                else -> "Mark ${it.title} done"
            },
        )

        fun bloomAction(it: MeruItem): MeruButton = sayFor(it, primary(it, short = true))

        /** The pill's second line: "20 min · until 07:10"; a task's "due 18:00". */
        fun pillWords(it: MeruItem): String = when {
            it.isTask -> if (it.allDay || it.nudgeAt == null) "" else "due ${clock(it.nudgeAt)}"
            // Day 03: "20 min · on plan until 7:10".
            else -> listOf(amountWords(it), it.windowEnd?.let { e -> "on plan until ${clock(e)}" } ?: "").filter { s -> s.isNotEmpty() }.joinToString(" · ")
        }

        fun pill(bloom: MeruBloom?, v: View, gold: KeptMoment?): BeadPill? {
            // Firm stays out until you act, through a tuck and Do Not Disturb; quiet hours hold it, as in 0.2.
            if (v.state == CardState.FIRM && !quiet) {
                val it = v.lead.first()
                val due = since(it) ?: min
                val title = it.title + if (min - due <= 5) " · due now" else " · due ${clock(due)}"
                return BeadPill(PillKind.FIRM, title, "Firm · stays until you act", bloomAction(it), keys = listOf(it.key), holdMs = null)
            }
            if (gold != null) return BeadPill(PillKind.KEPT, keptTitle(gold.key, gold.onPlan), keys = listOf(gold.key), holdMs = GOLD_MS)
            // Day 05: the timer you just started (or resumed), with Pause and Finish, for 6 s; then just the bead.
            val since = i.runningSince
            val run = i.runningKey?.let { byKey[it] }
            if (bloom == null && run != null && since != null && now >= since && now - since < PILL_MS) {
                return BeadPill(
                    PillKind.RUNNING, run.title, "${runningWords()} · focusing",
                    more = listOf(
                        MeruButton("Pause", MeruAction.TIMER_PAUSE, run.key, say = "Pause ${run.title}"),
                        MeruButton("Finish", MeruAction.TIMER_FINISH, run.key, say = "Finish ${run.title} and log it"),
                    ),
                    keys = listOf(run.key),
                    holdMs = PILL_MS - (now - since),
                )
            }
            val b = bloom ?: return null
            val items = b.keys.mapNotNull { byKey[it] }
            val first = items.firstOrNull()
            return when (b.reason) {
                BloomReason.MORNING, BloomReason.FIRM -> null
                BloomReason.DUE, BloomReason.LATER -> when {
                    items.size >= 2 -> BeadPill(PillKind.BUNDLE, "${items.size} now", items.joinToString(" · ") { it.title }, keys = b.keys)
                    // Day 09: "Pay rent · due now", what repeats it below, Tomorrow beside, the check on the go button.
                    first != null && first.isTask -> {
                        val due = first.nudgeAt
                        val title = first.title + when {
                            first.allDay || due == null -> ""
                            min - due <= 5 -> " · due now"
                            else -> " · due ${clock(due)}"
                        }
                        // Beads board, Task due: "monthly on the 6th", lower case under the title.
                        BeadPill(PillKind.NOW, title, first.note.replaceFirstChar { c -> c.lowercase() }, bloomAction(first), more = listOf(MeruButton("Tomorrow", MeruAction.TASK_TOMORROW, first.key, say = "Move ${first.title} to tomorrow")), keys = b.keys)
                    }
                    first != null -> BeadPill(PillKind.NOW, first.title, pillWords(first), bloomAction(first), keys = b.keys)
                    else -> null
                }
                BloomReason.CHAIN -> first?.let { n ->
                    val undo = i.kept?.let { k -> MeruButton("Undo kept", MeruAction.UNDO_ITEM, k.key, say = "Undo kept ${byKey[k.key]?.title ?: ""}".trim()) }
                    BeadPill(PillKind.CHAIN, "Next: ${n.title}", whenWords(n), more = listOfNotNull(undo), keys = b.keys, holdMs = if (undo != null) UNDO_HOLD_MS else PILL_MS)
                }
                BloomReason.LAST_CALL -> first?.let { n ->
                    BeadPill(PillKind.LAST_CALL, "Last ${maxOf(1, (n.windowEnd ?: min) - min)} min", "${n.title}, on plan", bloomAction(n), keys = b.keys)
                }
                BloomReason.PACE -> first?.let { n ->
                    BeadPill(PillKind.PACE, "${n.title} · ${behind(n, min)} behind", "${num(n.amount)} of ${num(n.target)}", MeruButton("+${n.step}", MeruAction.PLUS, n.key, n.step, say = addWords(n)), keys = b.keys)
                }
                BloomReason.TIMES_UP -> i.timesUp?.let { t ->
                    val next = chainNextAfter(t.key) ?: nextItem()
                    BeadPill(PillKind.TIMES_UP, "${t.title} · ${t.minutes} min, kept", next?.let { n -> "Next: ${n.title}" } ?: "$left left today", keys = listOf(t.key), holdMs = null)
                }
                BloomReason.EVENING -> BeadPill(PillKind.EVENING, "Close the day", if (left == 0) "$kept kept today" else "$left left · $kept kept", keys = b.keys)
                BloomReason.LOOK_BACK -> i.lookBack?.let { lb -> BeadPill(PillKind.LOOK_BACK, lb.title, lb.body) }
                BloomReason.ALL_KEPT -> BeadPill(PillKind.ALL_KEPT, "All $total kept", i.tomorrowWords)
            }
        }

        /** [heldForPause]: a bloom came due mid-scroll and waits for a pause (decision 8): dawn, not sunrise. */
        fun bead(bloom: MeruBloom?, heldForPause: Boolean = false): BeadFrame {
            val v = view()
            val gold = i.kept?.takeIf { now >= it.at && now < it.at + GOLD_MS }
            val pill = pill(bloom, v, gold)
            val reason = bloom?.reason
            val blooming = reason == BloomReason.DUE || reason == BloomReason.LATER || reason == BloomReason.CHAIN ||
                reason == BloomReason.LAST_CALL || reason == BloomReason.FIRM
            val dawn = dawnFor()
            val sky = when {
                gold != null || reason == BloomReason.TIMES_UP || reason == BloomReason.ALL_KEPT -> BeadSky.GOLD
                v.state == CardState.FIRM && !quiet -> BeadSky.SUNRISE
                // Rule 21: quiet hours, Do Not Disturb or a tuck you chose.
                quiet || tucked || i.dnd -> BeadSky.NIGHT
                i.runningKey != null -> BeadSky.DAYLIGHT
                heldForPause && bloom == null -> BeadSky.DAWN
                blooming || v.state == CardState.LAST_CALL || i.items.any { dueNow(it) && it.nudge != Nudge.QUIET } -> BeadSky.SUNRISE
                min >= i.eveningMinute -> BeadSky.EVENING
                dawn != null -> BeadSky.DAWN
                else -> BeadSky.DUSK
            }
            val light = when (sky) {
                BeadSky.DUSK -> BeadLight.CORE
                BeadSky.DAWN -> BeadLight.SOON
                BeadSky.SUNRISE -> BeadLight.NOW
                BeadSky.GOLD -> if (reason == BloomReason.ALL_KEPT) BeadLight.SUN else BeadLight.CHECK
                BeadSky.DAYLIGHT -> BeadLight.TIMER
                BeadSky.EVENING -> BeadLight.MOON
                BeadSky.NIGHT -> BeadLight.STAR
            }
            val night = sky == BeadSky.NIGHT
            // 0.4 Beads board: the evening's moon and the red count rest fully out (tiles 09, 12); the
            // bead's window tucks them half into the edge after 8 s untouched (tile 01). Plain dusk rests tucked.
            val pose = when {
                night -> BeadPose.NIGHT
                pill != null || sky == BeadSky.DAWN || sky == BeadSky.SUNRISE || sky == BeadSky.GOLD || sky == BeadSky.DAYLIGHT -> BeadPose.OUT
                sky == BeadSky.EVENING || i.overdue.isNotEmpty() -> BeadPose.OUT
                else -> BeadPose.TUCKED
            }
            val glow = when {
                reason == BloomReason.CHAIN -> bloom?.keys?.firstOrNull()
                sky == BeadSky.DAWN -> dawn?.key ?: if (heldForPause) i.items.firstOrNull(::bloomable)?.key else null
                else -> null
            }
            // 5 Nov Beads board 10: Next isn't now, so the chain opens no lotus.
            val lotusKinds = setOf(PillKind.NOW, PillKind.BUNDLE, PillKind.LAST_CALL, PillKind.FIRM, PillKind.ALL_KEPT)
            return BeadFrame(
                sky = sky,
                light = light,
                pose = pose,
                // Rule 20: overdue is a count on the bead, never a bloom; not at night.
                owed = if (night) 0 else i.overdue.size,
                tail = if (night || allKept) emptyList() else tail(),
                glowKey = glow,
                behindKey = if (night) null else i.items.firstOrNull { open(it) && it.isPaced && !missed(it) && it.nudge != Nudge.QUIET && behind(it, min) >= 2 }?.key,
                lotus = pill != null && pill.kind in lotusKinds,
                pill = pill,
                hold = hold(v),
                holdWords = hold(v)?.let { h -> byKey[h.key]?.let { c -> "+${c.step} ${c.title} · ${num(c.amount + c.step)} of ${num(c.target)}" } },
                opensCard = reason == BloomReason.MORNING,
                runningKey = i.runningKey,
                tuckedByYou = tucked,
                // 0.4 decision 3: a video or game app in front tucks it to the crescent, as a call does.
                shy = i.away || (i.tuckApp && pill == null),
            )
        }

        // ── When to look again ──────────────────────────────────────────

        fun nextWake(): Pair<Long, Boolean> {
            val at = ArrayList<Pair<Long, Boolean>>()
            fun minute(mm: Int, exact: Boolean = false) {
                if (mm > min && mm < DAY_MINUTES) at += (i.today + mm * MIN) to exact
            }
            for (it in i.items) {
                if (it.done) continue
                it.nudgeAt?.let { n -> minute(n, exact = it.nudge == Nudge.FIRM) }
                it.windowStart?.let { s -> minute(s) }
                it.windowEnd?.let { e ->
                    minute(e + 1)
                    if (level == MeruLevel.ON_TRACK) minute(e - LAST_CALL_MINUTES)
                }
                since(it)?.let { s -> minute(s + LEADS_MINUTES + 1) }
                for ((d, _) in it.pace) minute(d)
            }
            for ((k, t) in m.later) if (t > now) at += t to (byKey[k]?.nudge == Nudge.FIRM)
            // 0.4: a bloom waiting for a pause shows by its deadline anyway.
            // Exact: "Never more than 10 minutes" (an inexact alarm could land 5 minutes late).
            if (m.waitingSince > 0L) (m.waitingSince + PAUSE_WAIT_MINUTES * MIN).takeIf { it > now }?.let { at += it to true }
            if (m.tuckedUntil > now) at += m.tuckedUntil to false
            m.lastBudgetedAt?.let { t -> (t + level.budgetMinutes * MIN).takeIf { it > now }?.let { at += it to false } }
            m.lastBloomAt?.let { t -> (t + level.bundleMinutes * MIN + 1).takeIf { it > now }?.let { at += it to false } }
            minute(i.wakeMinute)
            minute(NOON)
            minute(i.eveningMinute)
            minute(i.bedMinute)
            if (i.isSunday) minute(LOOK_BACK_MINUTE)
            i.timesUp?.let { t -> (t.at + TIMES_UP_MINUTES * MIN + 1).takeIf { it > now }?.let { at += it to false } }
            if (i.bead) {
                // Rule 15: wake when dawn should rise.
                for (it in i.items) {
                    if (dawnable(it)) it.placeAt?.let { p -> minute(p - DAWN_MINUTES) }
                }
                // Rule 19: the gold ends and the chain blooms.
                i.kept?.let { k -> (k.at + GOLD_MS).takeIf { it > now }?.let { at += it to false } }
            }
            at += i.nextMidnight to false
            val first = at.minBy { it.first }.first
            val exact = at.any { it.second && it.first - first <= INEXACT_WINDOW_MS }
            return first to exact
        }
    }
}
