package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.planVersionOf
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class HabitGroupsTest {

    private val zone = ZoneOffset.UTC
    private val monday = LocalDate.of(2026, 10, 12)
    private fun day(n: Long) = monday.plusDays(n).atStartOfDay(zone).toInstant().toEpochMilli()
    private val coffee = MomentEntity(id = 2, name = "Coffee", minuteOfDay = 6 * 60 + 30)

    private fun habit(id: Long, kind: PlanKind, minute: Int? = null, after: Long? = null, freq: FrequencyMode = FrequencyMode.DAILY, tracking: TrackingMode = TrackingMode.DONE) =
        HabitEntity(
            id = id, title = "h$id", createdAt = day(-10), planKind = kind.ordinal,
            momentId = if (kind == PlanKind.MOMENT) coffee.id else null, planMinute = minute, afterHabitId = after,
            frequencyMode = freq.ordinal, trackingMode = tracking.ordinal, target = if (tracking == TrackingMode.MINUTES) 20.0 else 1.0,
        )

    private fun build(habits: List<HabitEntity>, completions: List<CompletionEntity> = emptyList(), sessions: List<EffortSessionEntity> = emptyList(), nowMinute: Int = 12 * 60) =
        HabitGroups.build(
            habits,
            PlanBook(listOf(coffee), habits.map { planVersionOf(it, day(-10)) }, emptyList(), emptyList(), habits, zone),
            listOf(coffee), completions, sessions, emptyList(), day(0), day(0) + nowMinute * 60_000L, zone,
        )

    @Test
    fun `habits fall into the week's groups by when they start`() {
        val hs = listOf(
            habit(1, PlanKind.MOMENT),
            habit(2, PlanKind.CLOCK, 10 * 60),
            habit(3, PlanKind.CLOCK, 15 * 60),
            habit(4, PlanKind.CLOCK, 22 * 60),
            habit(5, PlanKind.ANYTIME),
            habit(6, PlanKind.CLOCK, 7 * 60, freq = FrequencyMode.WEEKLY),
        )
        val g = build(hs).mapValues { it.value.group }
        assertEquals(HabitGroup.MORNING, g[1])
        assertEquals(HabitGroup.WORKDAY, g[2])
        assertEquals(HabitGroup.AFTERNOON, g[3])
        assertEquals(HabitGroup.NIGHT, g[4])
        assertEquals(HabitGroup.ALL_DAY, g[5])
        assertEquals(HabitGroup.THIS_WEEK, g[6])
    }

    @Test
    fun `a chain reads top to bottom`() {
        val meditate = habit(1, PlanKind.MOMENT, tracking = TrackingMode.MINUTES)
        val journal = habit(2, PlanKind.AFTER_HABIT, after = 1)
        val stretch = habit(3, PlanKind.CLOCK, 6 * 60 + 40)
        val info = build(listOf(meditate, journal, stretch))
        val ordered = HabitGroups.order(listOf(journal, stretch, meditate).map { it to info.getValue(it.id) })
        assertEquals(listOf(1L, 2L, 3L), ordered.map { it.first.id })
        assertEquals("h1", info.getValue(2).anchor)
    }

    @Test
    fun `an open window with nothing logged is now`() {
        val h = habit(1, PlanKind.MOMENT)
        assertEquals(DialKind.NOW, build(listOf(h), nowMinute = 6 * 60 + 45).getValue(1).dial)
        assertEquals(DialKind.RING, build(listOf(h), nowMinute = 8 * 60).getValue(1).dial)
    }

    @Test
    fun `this week counts the last 7 days`() {
        val h = habit(1, PlanKind.MOMENT, tracking = TrackingMode.MINUTES)
        val logs = listOf(
            CompletionEntity(habitId = 1, day = day(-7), value = 30.0),
            CompletionEntity(habitId = 1, day = day(-6), value = 20.0),
            CompletionEntity(habitId = 1, day = day(0), value = 25.0),
        )
        assertEquals(45.0, build(listOf(h), logs).getValue(1).weekAmount, 0.0)
    }

    @Test
    fun `a running total's usual day is the mean of days with entries, today left out`() {
        val today = 100L * 86_400_000L
        fun ev(daysAgo: Int, n: Double) = com.chiraglabs.meru.data.CountEventEntity(habitId = 1, day = today - daysAgo * 86_400_000L, amount = n)
        val events = listOf(ev(1, 2.0), ev(1, 1.0), ev(3, 1.0), ev(40, 50.0), ev(0, 9.0))
        org.junit.Assert.assertEquals(2.0, HabitGroups.usualDay(events, today), 0.0)
        org.junit.Assert.assertEquals(1.0, HabitGroups.usualDay(emptyList(), today), 0.0)
    }
}
