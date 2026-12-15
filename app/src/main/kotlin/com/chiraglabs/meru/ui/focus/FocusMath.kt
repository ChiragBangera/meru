package com.chiraglabs.meru.ui.focus

import kotlin.math.ceil

// The bead clock (Components board, "Bead clock"; boards TimerRun, TimerOpen,
// TimerLandscape): one bead per minute, or per five minutes past an hour; a
// saffron goal bead sits at the top; the live bead fills over its minute and
// breathes every 10 s. Counting up past the goal starts a new round.

/** The six words the run moves through, by share of the goal done. */
fun phaseWord(fraction: Float, paused: Boolean, done: Boolean): String = when {
    done -> "Complete"
    paused -> "Paused"
    fraction < 0.10f -> "Settle in"
    fraction < 0.25f -> "Warm up"
    fraction < 0.50f -> "Focusing"
    fraction < 0.75f -> "Keep going"
    fraction < 0.90f -> "Almost there"
    else -> "Finish strong"
}

/** "Second round", "Third round"… for open sessions past their goal. */
fun roundWord(round: Int): String = when (round) {
    1 -> "First round"
    2 -> "Second round"
    3 -> "Third round"
    4 -> "Fourth round"
    5 -> "Fifth round"
    else -> "Round $round"
}

data class BeadState(
    /** Bead count around the ring. */
    val count: Int,
    /** Seconds per bead: 60 up to an hour, 300 beyond. */
    val unitSeconds: Int,
    /** Beads already full. */
    val full: Int,
    /** How far the live bead has filled, 0..1. */
    val liveFill: Float,
    /** 1 before the goal, 2 once an open session runs past it, and so on. */
    val round: Int,
    val goalMet: Boolean,
) {
    val legend: String get() = (if (unitSeconds == 60) "EACH BEAD · ONE MINUTE" else "EACH BEAD · FIVE MINUTES") + " · THE TOP BEAD IS THE GOAL"
}

object BeadClock {
    /**
     * Beads for a [goalSeconds] session, [elapsedSeconds] in. Past the goal an
     * [open] session's beads restart as a new round; a timed one ends full.
     */
    fun state(goalSeconds: Int, elapsedSeconds: Long, open: Boolean = true): BeadState {
        val goal = goalSeconds.coerceAtLeast(60)
        val unit = if (goal <= 3600) 60 else 300
        val count = ceil(goal / unit.toDouble()).toInt().coerceAtLeast(1)
        val el = elapsedSeconds.coerceAtLeast(0)
        val met = el >= goal
        if (met && !open) return BeadState(count, unit, count, 0f, 1, true)
        val round = if (el < goal) 1 else 2 + ((el - goal) / (count.toLong() * unit)).toInt()
        val inRound = if (el < goal) el else (el - goal) % (count.toLong() * unit)
        val full = (inRound / unit).toInt().coerceAtMost(count)
        val fill = ((inRound % unit).toFloat() / unit).coerceIn(0f, 1f)
        return BeadState(count, unit, full, fill, round, met)
    }
}

/** "20:00", "1:02:33": the big mono clock. Never negative. */
fun bigClock(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

