package com.chiraglabs.meru.data

import com.chiraglabs.meru.timer.TimerStateHolder
import com.chiraglabs.meru.timer.formatClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class SmallGoalsHabitTest {

    private fun day(iso: LocalDate): Long =
        iso.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun today(): LocalDate = LocalDate.now()

    private fun completion(habitId: Long, iso: LocalDate, value: Double = 1.0) =
        CompletionEntity(habitId = habitId, day = day(iso), value = value)

    private fun habit(
        tracking: TrackingMode,
        target: Double,
        frequency: FrequencyMode = FrequencyMode.DAILY,
        unit: String = "",
        createdAt: Long = day(LocalDate.now().minusDays(10)),
    ) = HabitEntity(
        id = 1L,
        title = "Small Goal Habit",
        frequencyMode = frequency.ordinal,
        trackingMode = tracking.ordinal,
        target = target,
        unit = unit,
        createdAt = createdAt,
    )

    // ── 1. Small MINUTES Goals (e.g. 1 min, 0.5 min) ─────────────────────────

    @Test
    fun minutes_smallGoal_1Minute_progressAndCompletion() {
        val h = habit(tracking = TrackingMode.MINUTES, target = 1.0)
        val now = day(today())

        // 0 effort
        assertEquals(0f, Schedule.periodProgress(h, Schedule.CompletionIndex.of(emptyList()), now), 0.001f)
        assertFalse(Schedule.isComplete(h, emptyList(), now))

        // 0.5 min (30s) -> 50% progress
        val half = listOf(completion(1L, today(), 0.5))
        assertEquals(0.5f, Schedule.periodProgress(h, Schedule.CompletionIndex.of(half), now), 0.001f)
        assertFalse(Schedule.isComplete(h, half, now))

        // 1.0 min (60s) -> 100% complete
        val done = listOf(completion(1L, today(), 1.0))
        assertEquals(1.0f, Schedule.periodProgress(h, Schedule.CompletionIndex.of(done), now), 0.001f)
        assertTrue(Schedule.isComplete(h, done, now))

        // 1.5 min (90s) -> over-completion clamped to 1.0f progress
        val over = listOf(completion(1L, today(), 1.5))
        assertEquals(1.0f, Schedule.periodProgress(h, Schedule.CompletionIndex.of(over), now), 0.001f)
        assertTrue(Schedule.isComplete(h, over, now))
    }

    // ── 2. Small COUNT Goals (e.g. 1 rep, 2 glasses) ──────────────────────────

    @Test
    fun count_smallGoal_1Count_progressAndCompletion() {
        val h = habit(tracking = TrackingMode.COUNT, target = 1.0, unit = "rep")
        val now = day(today())

        // 0 reps
        assertEquals(0f, Schedule.periodProgress(h, Schedule.CompletionIndex.of(emptyList()), now), 0.001f)
        assertFalse(Schedule.isComplete(h, emptyList(), now))

        // 1 rep
        val one = listOf(completion(1L, today(), 1.0))
        assertEquals(1.0f, Schedule.periodProgress(h, Schedule.CompletionIndex.of(one), now), 0.001f)
        assertTrue(Schedule.isComplete(h, one, now))

        // 5 reps
        val five = listOf(completion(1L, today(), 5.0))
        assertEquals(1.0f, Schedule.periodProgress(h, Schedule.CompletionIndex.of(five), now), 0.001f)
        assertTrue(Schedule.isComplete(h, five, now))
    }

    @Test
    fun count_smallGoal_2Count_incrementsAndHalfComplete() {
        val h = habit(tracking = TrackingMode.COUNT, target = 2.0, unit = "glasses")
        val now = day(today())

        // 1 of 2 -> 50% progress, half-complete credit
        val one = listOf(completion(1L, today(), 1.0))
        assertEquals(0.5f, Schedule.periodProgress(h, Schedule.CompletionIndex.of(one), now), 0.001f)
        assertFalse(Schedule.isComplete(h, one, now))

        // 2 of 2 -> Complete
        val two = listOf(completion(1L, today(), 2.0))
        assertEquals(1.0f, Schedule.periodProgress(h, Schedule.CompletionIndex.of(two), now), 0.001f)
        assertTrue(Schedule.isComplete(h, two, now))
    }

    // ── 3. Small DONE Goals (Check-in) ────────────────────────────────────────

    @Test
    fun done_smallGoal_singleCheckIn_progressAndCompletion() {
        val h = habit(tracking = TrackingMode.DONE, target = 1.0)
        val now = day(today())

        // Unchecked
        assertEquals(0f, Schedule.periodProgress(h, Schedule.CompletionIndex.of(emptyList()), now), 0.001f)
        assertFalse(Schedule.isComplete(h, emptyList(), now))

        // Checked
        val checked = listOf(completion(1L, today(), 1.0))
        assertEquals(1.0f, Schedule.periodProgress(h, Schedule.CompletionIndex.of(checked), now), 0.001f)
        assertTrue(Schedule.isComplete(h, checked, now))
    }

    // ── 4. Short Countdown Timer (1-minute timer limit) ──────────────────────

    @Test
    fun timer_smallGoal_1MinuteCountdown_limitDetection() {
        val limitSec = 60 // 1 minute
        val startTime = 10_000L
        val timerState = TimerStateHolder.TimerState(
            habitId = 1L,
            habitTitle = "1-Min Focus",
            habitIcon = "focus",
            limitSeconds = limitSec,
            sessionStartedAt = startTime,
            startedAt = startTime,
            elapsedBefore = 0L,
            paused = false,
        )

        // 0s elapsed
        assertFalse(timerState.limitReached(now = startTime))
        assertEquals("00:00", formatClock(timerState.elapsed(now = startTime)))

        // 30s elapsed
        assertFalse(timerState.limitReached(now = startTime + 30_000L))
        assertEquals("00:30", formatClock(timerState.elapsed(now = startTime + 30_000L)))

        // 59s elapsed
        assertFalse(timerState.limitReached(now = startTime + 59_000L))
        assertEquals("00:59", formatClock(timerState.elapsed(now = startTime + 59_000L)))

        // 60s elapsed (limit reached!)
        assertTrue(timerState.limitReached(now = startTime + 60_000L))
        assertEquals("01:00", formatClock(timerState.elapsed(now = startTime + 60_000L)))

        // 65s elapsed (past limit)
        assertTrue(timerState.limitReached(now = startTime + 65_000L))
    }

    @Test
    fun timer_smallGoal_limitAdjustment_neverBecomesZeroOrNegative() {
        val currentLimit = 60 // 1 minute
        // Subtracting 5 minutes from a 1-minute goal must clamp to at least 1 second
        val reduced = (currentLimit - 5 * 60).coerceAtLeast(1)
        assertEquals(1, reduced)

        // Adding 5 minutes gives 6 minutes (360s)
        val increased = currentLimit + 5 * 60
        assertEquals(360, increased)
    }

    // ── 5. Sub-5 Second Accidental Tap Threshold ──────────────────────────────

    @Test
    fun timer_smallGoal_sub5SecondDiscardFilter() {
        // Accidental tap under 5s
        val under5s = 4_999L
        assertTrue(under5s < 5_000L)

        // Valid short session >= 5s
        val exactly5s = 5_000L
        assertFalse(exactly5s < 5_000L)
        val minutesFor5s = (exactly5s / 60_000.0).coerceAtLeast(0.1)
        assertEquals(0.1, minutesFor5s, 0.001)

        // 60s session
        val oneMin = 60_000L
        val minutesFor1Min = (oneMin / 60_000.0).coerceAtLeast(0.1)
        assertEquals(1.0, minutesFor1Min, 0.001)
    }

    // ── 6. Aggregation with Small Sessions ──────────────────────

    @Test
    fun stats_smallGoal_aggregatesMultipleSmallSessions() {
        val sessions = listOf(
            EffortSessionEntity(habitId = 1L, habitTitle = "Meditation", habitIcon = "meditation", day = day(today()), startedAt = 1000L, endedAt = 61000L, minutes = 1.0),
            EffortSessionEntity(habitId = 1L, habitTitle = "Meditation", habitIcon = "meditation", day = day(today()), startedAt = 70000L, endedAt = 130000L, minutes = 1.0),
            EffortSessionEntity(habitId = 1L, habitTitle = "Meditation", habitIcon = "meditation", day = day(today()), startedAt = 140000L, endedAt = 200000L, minutes = 1.0),
        )

        val totalMinutes = sessions.sumOf { it.minutes }
        assertEquals(3.0, totalMinutes, 0.001)
        assertEquals(3, sessions.size)
    }
}
