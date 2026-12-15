package com.chiraglabs.meru.data

import com.chiraglabs.meru.ui.habits.HabitGroups
import com.chiraglabs.meru.ui.today.TodayModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Slice 1 of Meru 0.2: Today and the Meru card count from the same rows. */
class DayRowsTest {

    // Schedule counts days in the phone's zone, so the fixture does too.
    private val zone = ZoneId.systemDefault()
    private val tuesday = LocalDate.of(2026, 10, 6)
    private fun day(n: Long) = tuesday.plusDays(n).atStartOfDay(zone).toInstant().toEpochMilli()
    private val today = day(0)
    private fun at(minute: Int) = today + minute * 60_000L

    private val waking = MomentEntity(id = 1, name = "Waking up", minuteOfDay = 6 * 60 + 15)
    private val coffee = MomentEntity(id = 2, name = "Coffee", minuteOfDay = 6 * 60 + 30)
    private val lunch = MomentEntity(id = 4, name = "Lunch", minuteOfDay = 13 * 60)
    private val bedtime = MomentEntity(id = 7, name = "Bedtime", minuteOfDay = 22 * 60 + 30)
    private val moments = listOf(waking, coffee, lunch, bedtime)

    private fun habit(
        id: Long,
        title: String,
        kind: PlanKind,
        minute: Int? = null,
        moment: MomentEntity? = null,
        tracking: TrackingMode = TrackingMode.DONE,
        target: Double = 1.0,
        steps: List<HabitStep> = emptyList(),
    ) = HabitEntity(
        id = id, title = title, createdAt = day(-10), planKind = kind.ordinal, momentId = moment?.id, planMinute = minute,
        trackingMode = tracking.ordinal, target = target, frequencyMode = FrequencyMode.DAILY.ordinal,
        stepsJson = encodeSteps(steps),
    )

    private val meditate = habit(1, "Meditate", PlanKind.MOMENT, 0, coffee, TrackingMode.MINUTES, 20.0)
    private val stretch = habit(2, "Stretch", PlanKind.CLOCK, 7 * 60 + 30, tracking = TrackingMode.MINUTES, target = 10.0)
    private val read = habit(3, "Read", PlanKind.MOMENT, 20, lunch, TrackingMode.COUNT, 20.0)
    private val water = habit(4, "Water", PlanKind.ANYTIME, tracking = TrackingMode.COUNT, target = 8.0)
    private val sunset = habit(5, "Digital sunset", PlanKind.MOMENT, -30, bedtime)
    private val journal = habit(
        6, "Journal", PlanKind.AFTER_HABIT,
        steps = listOf(HabitStep("Today’s top priority", done = true, lastDoneDay = today), HabitStep("Three lines"), HabitStep("Gratitude")),
    ).copy(afterHabitId = 1)
    private val habits = listOf(meditate, stretch, read, water, sunset, journal)

    private val completions = listOf(
        CompletionEntity(habitId = 1, day = today, value = 20.0, createdAt = at(6 * 60 + 42)),
        CompletionEntity(habitId = 2, day = today, value = 5.0, createdAt = at(7 * 60 + 40)),
        CompletionEntity(habitId = 3, day = today, value = 5.0, createdAt = at(13 * 60 + 25)),
        CompletionEntity(habitId = 4, day = today, value = 3.0, createdAt = at(11 * 60)),
        // Yesterday's water doesn't count today.
        CompletionEntity(habitId = 4, day = day(-1), value = 8.0, createdAt = day(-1) + 60_000L),
    )

    /** Stretch was cut to 5 min for today on the timer. */
    private val dailyTargets = mapOf(2L to 5.0)

    private val rows = DayRows.build(today, habits, completions, emptyList(), dailyTargets)
    private fun row(h: HabitEntity) = rows.single { it.habit.id == h.id }

    @Test
    fun `each row reads the day as Today does`() {
        assertTrue(row(meditate).doneToday)
        assertEquals(1f, row(meditate).progress)

        assertTrue("today's own goal counts", row(stretch).doneToday)
        assertEquals(5.0, row(stretch).effectiveTarget, 0.0)

        assertFalse(row(read).doneToday)
        assertEquals(5.0, row(read).todayEffort, 0.0)
        assertEquals(0.25f, row(read).progress)

        assertEquals(3.0, row(water).todayEffort, 0.0)
        assertFalse(row(water).doneToday)

        assertFalse("1 of 3 steps isn't kept", row(journal).doneToday)
        assertEquals(1f / 3, row(journal).progress)
        assertEquals(listOf(true, false, false), row(journal).steps.map { it.done })

        assertFalse(row(sunset).doneToday)
    }

    @Test
    fun `rows come sorted by title, as the Habits list wants them`() {
        assertEquals(listOf("Digital sunset", "Journal", "Meditate", "Read", "Stretch", "Water"), rows.map { it.habit.title })
    }

    @Test
    fun `Today counts the same kept and planned from these rows`() {
        val now = at(13 * 60 + 30)
        val plans = HabitGroups.atMinute(
            HabitGroups.build(
                habits, PlanBook(moments, habits.map { planVersionOf(it, day(-10)) }, emptyList(), emptyList(), habits, zone),
                moments, completions, emptyList(), emptyList(), today, now, zone,
            ),
            13 * 60 + 30,
        )
        val ui = TodayModel.build(rows, plans, moments, emptyList(), today, now, is24 = true, zone = zone)
        assertEquals(rows.count { it.doneToday }, ui.dayBar.kept)
        assertEquals("2/6", "${ui.dayBar.kept}/${ui.dayBar.planned}")
    }
}
