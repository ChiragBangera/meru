package com.chiraglabs.meru.timer

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The single source of truth for the running focus session. Written by
 * [SessionTimerService], read by the UI. Survives process death because the
 * service persists its state to DataStore and restores it on restart.
 */
object TimerStateHolder {

    data class TimerState(
        val habitId: Long,
        val habitTitle: String,
        val habitIcon: String,
        /** Countdown limit in seconds; null = open-ended. */
        val limitSeconds: Int?,
        /** Wall clock when the session was first started (for logging). */
        val sessionStartedAt: Long,
        /** Wall clock when the current run segment started. */
        val startedAt: Long,
        /** Elapsed ms accumulated before the current segment. */
        val elapsedBefore: Long,
        val paused: Boolean,
    ) {
        /** Elapsed ms right now (frozen while paused). */
        fun elapsed(now: Long = System.currentTimeMillis()): Long =
            if (paused) elapsedBefore
            else elapsedBefore + (now - startedAt).coerceAtLeast(0)

        fun limitReached(now: Long = System.currentTimeMillis()): Boolean =
            limitSeconds != null && elapsed(now) >= limitSeconds * 1000L
    }

    val state = MutableStateFlow<TimerState?>(null)

    /** The session that just ended and was logged, for the finish screen (TimerDone board). */
    data class Finished(
        val sessionId: Long,
        val habitId: Long,
        val habitTitle: String,
        val startedAt: Long,
        val endedAt: Long,
        val seconds: Long,
        /** The session's goal, when it had one. */
        val limitSeconds: Int?,
        /** True when it ran to its goal and ended on its own (the chime played). */
        val reachedGoal: Boolean,
    )

    val finished = MutableStateFlow<Finished?>(null)

    /** Bumped every second so the UI re-renders elapsed time. */
    val tick = MutableStateFlow(0L)

    /** One-line confirmations like "25 min logged to Meditation". */
    val feedback = MutableSharedFlow<String>(extraBufferCapacity = 4)
}

/** "12:34" or "1:02:33" — plain, no padding tricks. */
fun formatClock(elapsedMs: Long): String {
    val totalSeconds = (elapsedMs / 1000L).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

/** "17m 32s" / "2h 05m" — second-level accuracy for logged effort and goals. */
fun formatMinutesSeconds(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val hours = safe / 3600
    val minutes = (safe % 3600) / 60
    val seconds = safe % 60
    return when {
        hours > 0 && minutes > 0 -> "${hours}h ${minutes}m"
        hours > 0 -> "${hours}h"
        minutes > 0 && seconds > 0 -> "${minutes}m ${seconds}s"
        minutes > 0 -> "${minutes}m"
        else -> "${seconds}s"
    }
}
