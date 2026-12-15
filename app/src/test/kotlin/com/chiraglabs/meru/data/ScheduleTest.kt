package com.chiraglabs.meru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone

class ScheduleTest {

    private fun day(iso: LocalDate): Long =
        iso.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun today(): LocalDate = LocalDate.now()

    private fun habit(
        frequency: FrequencyMode = FrequencyMode.DAILY,
        weekdays: String = "1,2,3,4,5",
        timesPerWeek: Int = 3,
        timesPerMonth: Int = 10,
        intervalDays: Int = 2,
        createdAt: Long = day(LocalDate.now().minusDays(30)),
    ) = HabitEntity(
        title = "t",
        frequencyMode = frequency.ordinal,
        weekdays = weekdays,
        timesPerWeek = timesPerWeek,
        timesPerMonth = timesPerMonth,
        intervalDays = intervalDays,
        createdAt = createdAt,
    )

    private fun completion(habitId: Long, iso: LocalDate) =
        CompletionEntity(habitId = habitId, day = day(iso))

    private fun completion(habitId: Long, iso: LocalDate, value: Double) =
        CompletionEntity(habitId = habitId, day = day(iso), value = value)

    private fun habit(
        tracking: TrackingMode,
        target: Double,
        frequency: FrequencyMode = FrequencyMode.DAILY,
        timesPerWeek: Int = 3,
        timesPerMonth: Int = 10,
    ) = HabitEntity(
        title = "t",
        frequencyMode = frequency.ordinal,
        weekdays = "1,2,3,4,5",
        timesPerWeek = timesPerWeek,
        timesPerMonth = timesPerMonth,
        intervalDays = 2,
        trackingMode = tracking.ordinal,
        target = target,
        createdAt = day(LocalDate.now().minusDays(30)),
    )

    @Test
    fun daily_isDue_whenNoCompletion() {
        val h = habit(FrequencyMode.DAILY)
        assertTrue(Schedule.isDue(h, emptyList(), day(today())))
        assertTrue(Schedule.isComplete(h, listOf(completion(0, today())), day(today())))
        assertFalse(Schedule.isDue(h, listOf(completion(0, today())), day(today())))
    }

    @Test
    fun weekdays_respectsSelectedDays() {
        val h = habit(FrequencyMode.WEEKDAYS, weekdays = "1,3,5") // Mon, Wed, Fri
        val monday = today().with(java.time.DayOfWeek.MONDAY)
        assertTrue(Schedule.isDue(h, emptyList(), day(monday)))
        val tuesday = monday.plusDays(1)
        assertFalse(Schedule.isDue(h, emptyList(), day(tuesday)))
        val saturday = monday.plusDays(5)
        assertFalse(Schedule.isDue(h, emptyList(), day(saturday)))
    }

    @Test
    fun weekly_allowance_countsPerWeek() {
        val h = habit(FrequencyMode.WEEKLY, timesPerWeek = 3)
        val monday = today().with(java.time.DayOfWeek.MONDAY)
        val completions = listOf(
            completion(0, monday),
            completion(0, monday.plusDays(1)),
        )
        // 2 done of 3 → still due today.
        assertTrue(Schedule.isDue(h, completions, day(monday.plusDays(2))))
        // 3 done → complete.
        val done = completions + completion(0, monday.plusDays(2))
        assertFalse(Schedule.isDue(h, done, day(monday.plusDays(3))))
        assertTrue(Schedule.isComplete(h, done, day(monday.plusDays(4))))
    }

    @Test
    fun interval_everyNDays() {
        val start = today().minusDays(10)
        val h = habit(FrequencyMode.INTERVAL, intervalDays = 2, createdAt = day(start))
        // Day 10 after start: 10 % 2 == 0 → due.
        assertTrue(Schedule.isDue(h, emptyList(), day(start.plusDays(10))))
        // Day 11: not due.
        assertFalse(Schedule.isDue(h, emptyList(), day(start.plusDays(11))))
    }

    // ---- Effort-based completion (COUNT / MINUTES tracking) ----

    @Test
    fun daily_count_needsSumToReachTarget() {
        val h = habit(tracking = TrackingMode.COUNT, target = 4.0)
        // 1 + 2 glasses today: only 3 of 4 → still due.
        val completions = listOf(
            completion(0, today(), 1.0),
            completion(0, today(), 2.0),
        )
        assertTrue(Schedule.isDue(h, completions, day(today())))
        // +1 more glass → complete.
        val done = completions + completion(0, today(), 1.0)
        assertTrue(Schedule.isComplete(h, done, day(today())))
        assertFalse(Schedule.isDue(h, done, day(today())))
    }

    @Test
    fun daily_minutes_partialEffortNotComplete() {
        val h = habit(tracking = TrackingMode.MINUTES, target = 30.0)
        val partial = listOf(completion(0, today(), 25.0))
        assertTrue(Schedule.isDue(h, partial, day(today())))
        // Adding another session that day reaches the target.
        val done = partial + completion(0, today(), 5.0)
        assertTrue(Schedule.isComplete(h, done, day(today())))
    }

    @Test
    fun daily_minutes_yesterdayDoesNotCountTowardToday() {
        val h = habit(tracking = TrackingMode.MINUTES, target = 30.0)
        val completions = listOf(completion(0, today().minusDays(1), 60.0))
        assertTrue(Schedule.isDue(h, completions, day(today())))
    }

    @Test
    fun weekly_minutes_sumsEffortAcrossWeek() {
        val h = habit(
            tracking = TrackingMode.MINUTES,
            target = 30.0,
            frequency = FrequencyMode.WEEKLY,
            timesPerWeek = 3,
        )
        val monday = today().with(java.time.DayOfWeek.MONDAY)
        // 2 × 30 min this week → 60 of 90, still due.
        val partial = listOf(
            completion(0, monday, 30.0),
            completion(0, monday.plusDays(1), 30.0),
        )
        assertTrue(Schedule.isDue(h, partial, day(monday.plusDays(2))))
        // +30 min → 90 of 90, complete.
        val done = partial + completion(0, monday.plusDays(2), 30.0)
        assertTrue(Schedule.isComplete(h, done, day(monday.plusDays(3))))
        // Effort in the previous week doesn't count toward this one.
        val previousWeek = listOf(completion(0, monday.minusDays(2), 200.0))
        assertTrue(Schedule.isDue(h, previousWeek, day(monday)))
    }

    @Test
    fun monthly_minutes_sumsEffortAcrossMonth() {
        val h = habit(
            tracking = TrackingMode.MINUTES,
            target = 20.0,
            frequency = FrequencyMode.MONTHLY,
            timesPerMonth = 4,
        )
        val first = today().withDayOfMonth(1)
        val completions = listOf(
            completion(0, first, 20.0),
            completion(0, first.plusDays(1), 20.0),
            completion(0, first.plusDays(2), 20.0),
            completion(0, first.plusDays(3), 20.0),
        )
        assertTrue(Schedule.isComplete(h, completions, day(first.plusDays(4))))
        // 3 sessions = 60 of 80 → not complete.
        assertTrue(
            Schedule.isDue(h, completions.dropLast(1), day(first.plusDays(4))),
        )
    }

    @Test
    fun done_tracking_stillCompletesOnAnyCheckIn() {
        val h = habit(tracking = TrackingMode.DONE, target = 1.0)
        assertTrue(
            Schedule.isComplete(h, listOf(completion(0, today())), day(today())),
        )
    }

    // ---- Streak credit: at least half of the target counts ----

    // ---- Best (longest) streak ----

    // ---- Termination regressions (previous walks could loop forever) ----

    @Test
    fun interval_schedule_staysAlignedAcrossDstTransition() {
        val original = TimeZone.getDefault()
        try {
            // US DST began 2025-03-09 at 02:00 local: that day is 23h long.
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            val start = LocalDate.of(2025, 3, 7)
            val h = habit(FrequencyMode.INTERVAL, intervalDays = 2, createdAt = day(start))
            // Raw 86_400_000L arithmetic lands 1h short across the transition
            // and would mark 03-11 as unscheduled; calendar-day math must not.
            assertTrue(Schedule.isScheduledOn(h, day(LocalDate.of(2025, 3, 11))))
            assertFalse(Schedule.isScheduledOn(h, day(LocalDate.of(2025, 3, 12))))
            assertTrue(Schedule.isScheduledOn(h, day(LocalDate.of(2025, 3, 13))))
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun monthly_periodRange_spansExactCalendarMonth() {
        // February in a non-leap year (2025 has 28 days)
        val febStart = day(LocalDate.of(2025, 2, 1))
        val febHabit = habit(FrequencyMode.MONTHLY, timesPerMonth = 5)
        val febRange = Schedule.periodRange(febHabit, febStart)
        val expectedFebEnd = day(LocalDate.of(2025, 3, 1)) - 1
        assertEquals(febStart, febRange.first)
        assertEquals(expectedFebEnd, febRange.last)

        // March (has 31 days)
        val marStart = day(LocalDate.of(2025, 3, 1))
        val marRange = Schedule.periodRange(febHabit, marStart)
        val expectedMarEnd = day(LocalDate.of(2025, 4, 1)) - 1
        assertEquals(marStart, marRange.first)
        assertEquals(expectedMarEnd, marRange.last)
    }
}

