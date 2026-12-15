package com.chiraglabs.meru.timer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerStateHolderTest {

    @Test
    fun limitReached_openEndedTimer_neverReachesLimit() {
        val openState = TimerStateHolder.TimerState(
            habitId = 1L,
            habitTitle = "Meditation",
            habitIcon = "meditation",
            limitSeconds = null,
            sessionStartedAt = 1000L,
            startedAt = 1000L,
            elapsedBefore = 0L,
            paused = false,
        )

        assertFalse(openState.limitReached(now = 1000L))
        assertFalse(openState.limitReached(now = 1000L + 100_000_000L))
    }

    @Test
    fun limitReached_countdownTimer_detectsLimitTransition() {
        val limitSec = 15 * 60 // 15 minutes = 900 seconds = 900,000 ms
        val countdownState = TimerStateHolder.TimerState(
            habitId = 2L,
            habitTitle = "Focus",
            habitIcon = "learning",
            limitSeconds = limitSec,
            sessionStartedAt = 10_000L,
            startedAt = 10_000L,
            elapsedBefore = 0L,
            paused = false,
        )

        // Before limit
        assertFalse(countdownState.limitReached(now = 10_000L + 899_000L))

        // Exactly at limit
        assertTrue(countdownState.limitReached(now = 10_000L + 900_000L))

        // Past limit
        assertTrue(countdownState.limitReached(now = 10_000L + 905_000L))
    }

    @Test
    fun elapsed_whenRunning_advancesWithWallClock() {
        val runningState = TimerStateHolder.TimerState(
            habitId = 3L,
            habitTitle = "Reading",
            habitIcon = "reading",
            limitSeconds = 1200,
            sessionStartedAt = 5000L,
            startedAt = 10_000L,
            elapsedBefore = 3000L,
            paused = false,
        )

        assertEquals(3000L, runningState.elapsed(now = 10_000L))
        assertEquals(8000L, runningState.elapsed(now = 15_000L))
    }

    @Test
    fun elapsed_whenPaused_staysFrozenRegardlessOfWallClock() {
        val pausedState = TimerStateHolder.TimerState(
            habitId = 3L,
            habitTitle = "Reading",
            habitIcon = "reading",
            limitSeconds = 1200,
            sessionStartedAt = 5000L,
            startedAt = 10_000L,
            elapsedBefore = 3000L,
            paused = true,
        )

        assertEquals(3000L, pausedState.elapsed(now = 10_000L))
        assertEquals(3000L, pausedState.elapsed(now = 50_000L))
        assertEquals(3000L, pausedState.elapsed(now = 1_000_000L))
    }

    @Test
    fun formatClock_formatsZeroAndMinutesSeconds() {
        assertEquals("00:00", formatClock(0L))
        assertEquals("00:05", formatClock(5000L))
        assertEquals("05:30", formatClock(330_000L))
        assertEquals("59:59", formatClock(3599_000L))
    }

    @Test
    fun formatClock_formatsHoursMinutesSeconds() {
        assertEquals("1:00:00", formatClock(3600_000L))
        assertEquals("1:02:03", formatClock(3723_000L))
        assertEquals("12:34:56", formatClock((12 * 3600 + 34 * 60 + 56) * 1000L))
    }

    @Test
    fun formatMinutesSeconds_formatsProperLabels() {
        assertEquals("0s", formatMinutesSeconds(0))
        assertEquals("45s", formatMinutesSeconds(45))
        assertEquals("15m", formatMinutesSeconds(15 * 60))
        assertEquals("17m 32s", formatMinutesSeconds(17 * 60 + 32))
        assertEquals("2h", formatMinutesSeconds(2 * 3600))
        assertEquals("2h 5m", formatMinutesSeconds(2 * 3600 + 5 * 60))
    }
}
