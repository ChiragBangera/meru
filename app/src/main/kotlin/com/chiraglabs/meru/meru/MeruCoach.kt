package com.chiraglabs.meru.meru

import com.chiraglabs.meru.data.clockWords

/*
 * Meru 0.4 decisions 5 and 6 (plan canvas, Main and Build boards; Cards board
 * Day 14): two small changes, read from the last weeks, offered on the morning
 * card and never made without your yes.
 *
 * Step back: a habit on plan 18 of its last 21 planned days no longer needs
 * Meru to bloom for it (never on Keep me on track, never for Firm or Quiet).
 * It comes back by itself once it slips below 12 of 21.
 *
 * Better time: a habit started after its window closed 11 of its last 15
 * starts gets a later time, the half hour its late starts usually begin in.
 *
 * Each habit is offered at most once a week. Pure: MeruSource reads the scores.
 */

/** One start of a habit on a past day: the minute it began, and the window planned that day. */
data class CoachStart(val minute: Int, val windowStart: Int, val windowEnd: Int)

/** One habit as the coach reads it. */
data class CoachHabit(
    val key: String,
    val title: String,
    val nudge: Nudge,
    /** 0 to 100. */
    val strength: Int,
    /** Decided planned days before today, oldest first: kept on plan or not. */
    val onPlan: List<Boolean>,
    /** Starts on planned days before today, oldest first, with that day's window. */
    val starts: List<CoachStart>,
    /** Today's planned window start, when it has one. */
    val windowStart: Int?,
)

sealed interface CoachChange {
    val key: String
    val title: String

    /** "Meditate has become a habit": stop blooming for it. */
    data class StepBack(override val key: String, override val title: String, val onPlan: Int, val days: Int, val strength: Int) : CoachChange

    /** "Read usually starts around 14:10": move its window to [to]. */
    data class BetterTime(override val key: String, override val title: String, val usual: Int, val planned: Int, val late: Int, val of: Int, val to: Int) : CoachChange
}

object MeruCoach {
    const val STEP_BACK_DAYS = 21
    const val STEP_BACK_AT = 18
    /** A stepped-back habit comes back below this many of 21. */
    const val STEP_BACK_UNTIL = 12
    const val BETTER_STARTS = 15
    const val BETTER_LATE = 11
    /** After showing, not again for a week; after Leave it or Keep blooming, four weeks (Main board, decision 6). */
    const val OFFER_GAP_MS = 7L * 24 * 60 * 60_000L
    const val DECLINED_GAP_MS = 28L * 24 * 60 * 60_000L
    /** At most this many on one morning (the board's "two small changes"). */
    const val MAX_CHANGES = 2

    fun changes(
        habits: List<CoachHabit>,
        level: MeruLevel,
        steppedBack: Set<String>,
        /** When each habit may be offered again (a week after showing, four weeks after Leave it). */
        notBefore: Map<String, Long>,
        now: Long,
    ): List<CoachChange> {
        val fresh = habits.filter { h -> (notBefore[h.key] ?: notBefore[ANY] ?: 0L) <= now }
        val steps = if (level == MeruLevel.ON_TRACK) emptyList() else fresh.mapNotNull { h -> stepBack(h, steppedBack) }
        val times = fresh.filter { h -> steps.none { it.key == h.key } }.mapNotNull(::betterTime)
        return (steps + times).take(MAX_CHANGES)
    }

    /** Decision 5: stepped-back habits stay quiet only on Light touch and Balanced, with the switch on. */
    fun activeSteppedBack(stored: Set<String>, level: MeruLevel, stepBackOn: Boolean): Set<String> =
        if (level == MeruLevel.ON_TRACK || !stepBackOn) emptySet() else stored

    /**
     * The not-before times the offer reads: a change shown on today's card
     * ([shownUntil] still ahead) stays offered until answered, so the open card,
     * and every refresh of it, keeps both changes (Cards04, Day 14).
     */
    fun offerNotBefore(notBefore: Map<String, Long>, shownUntil: Map<String, Long>, now: Long): Map<String, Long> {
        val today = shownUntil.filterValues { it > now }
        if (today.isEmpty()) return notBefore
        // Answering one doesn't bring a third in for the rest of today: only today's rows stay.
        // An answered row leaves an [ANY] entry behind ([MeruPrefs.answerCoach]), so answering
        // both still holds the rest of today.
        val dayEnd = today.values.max()
        val rows = today.keys - ANY
        return notBefore.mapValues { (k, at) -> if (k in rows) 0L else maxOf(at, dayEnd) } +
            rows.associateWith { 0L } + (ANY to dayEnd)
    }

    /**
     * The shown-until map after [key] is answered: its row leaves, but its day end stays
     * under [ANY], so no third change comes in today even once both are answered.
     */
    fun afterAnswer(shownUntil: Map<String, Long>, key: String): Map<String, Long> {
        val until = shownUntil[key] ?: return shownUntil
        return shownUntil - key + (ANY to maxOf(until, shownUntil[ANY] ?: 0L))
    }

    /** In a not-before map: the time for every habit not named in it. */
    const val ANY = "*"

    fun stepBack(h: CoachHabit, steppedBack: Set<String>): CoachChange.StepBack? {
        if (h.key in steppedBack || h.nudge != Nudge.NORMAL) return null
        val last = h.onPlan.takeLast(STEP_BACK_DAYS)
        if (last.size < STEP_BACK_DAYS) return null
        val on = last.count { it }
        return if (on >= STEP_BACK_AT) CoachChange.StepBack(h.key, h.title, on, STEP_BACK_DAYS, h.strength) else null
    }

    /** Stepped-back habits that slipped below 12 of their last 21: Meru blooms for them again. */
    fun comesBack(habits: List<CoachHabit>, steppedBack: Set<String>): Set<String> =
        habits.filter { h -> h.key in steppedBack && h.onPlan.takeLast(STEP_BACK_DAYS).let { d -> d.size >= STEP_BACK_DAYS && d.count { it } < STEP_BACK_UNTIL } }
            .map { it.key }.toSet()

    fun betterTime(h: CoachHabit): CoachChange.BetterTime? {
        val planned = h.windowStart ?: return null
        val last = h.starts.takeLast(BETTER_STARTS)
        if (last.size < BETTER_STARTS) return null
        val late = last.filter { it.minute > it.windowEnd }
        if (late.size < BETTER_LATE) return null
        val usual = late.map { it.minute }.sorted().let { m -> m[m.size / 2] }
        val to = usual / 30 * 30
        if (to <= planned) return null
        return CoachChange.BetterTime(h.key, h.title, usual, planned, late.size, last.size, to)
    }

    /** The card's words for one change: title, then the line under it. */
    fun words(c: CoachChange, is24: Boolean): Pair<String, String> = when (c) {
        is CoachChange.StepBack -> "${c.title} has become a habit" to
            "On plan ${c.onPlan} of the last ${c.days} days, strength ${c.strength}. Meru will stop blooming for it. Its bead stays."
        is CoachChange.BetterTime -> "${c.title} usually starts around ${clockWords(c.usual, is24)}" to
            "Planned for ${clockWords(c.planned, is24)}, it was late ${c.late} of ${c.of} times. Move it to ${clockWords(c.to, is24)} so it counts as on plan?"
    }
}
