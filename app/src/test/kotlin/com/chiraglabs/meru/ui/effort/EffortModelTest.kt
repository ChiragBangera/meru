package com.chiraglabs.meru.ui.effort

import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.CountBehavior
import com.chiraglabs.meru.data.CountEventEntity
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.planVersionOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class EffortModelTest {

    private val zone = ZoneOffset.UTC
    private val start = LocalDate.of(2026, 9, 1) // a Tuesday

    private fun day(n: Long): Long = start.plusDays(n).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun at(n: Long, minute: Int): Long = day(n) + minute * 60_000L

    private val coffee = MomentEntity(id = 2, name = "Coffee", minuteOfDay = 6 * 60 + 30)
    private val lunch = MomentEntity(id = 4, name = "Lunch", minuteOfDay = 13 * 60)

    private fun habit(
        id: Long,
        title: String = "h$id",
        tracking: TrackingMode = TrackingMode.DONE,
        target: Double = 1.0,
        momentId: Long? = coffee.id,
        frequency: FrequencyMode = FrequencyMode.DAILY,
        timesPerWeek: Int = 3,
        accumulating: Boolean = false,
        unit: String = "",
        deleted: Boolean = false,
    ) = HabitEntity(
        id = id, title = title, createdAt = day(0), trackingMode = tracking.ordinal, target = target,
        planKind = PlanKind.MOMENT.ordinal, momentId = momentId, frequencyMode = frequency.ordinal,
        timesPerWeek = timesPerWeek, unit = unit, deleted = deleted, sortOrder = id.toInt(),
        countBehavior = if (accumulating) CountBehavior.ACCUMULATING.ordinal else CountBehavior.TARGETED.ordinal,
    )

    private class Logs {
        val c = mutableListOf<CompletionEntity>()
        val s = mutableListOf<EffortSessionEntity>()
    }

    private fun Logs.log(h: HabitEntity, n: Long, minute: Int, value: Double = 1.0, startedAt: Long) {
        c += CompletionEntity(habitId = h.id, day = startedAt - minute * 60_000L, value = value, createdAt = startedAt)
        s += EffortSessionEntity(habitId = h.id, habitTitle = h.title, habitIcon = "", day = startedAt - minute * 60_000L, startedAt = startedAt, endedAt = startedAt, minutes = if (h.trackingMode == TrackingMode.MINUTES.ordinal) value else 0.0)
    }

    private fun Logs.done(h: HabitEntity, n: Long, minute: Int, value: Double = 1.0) = log(h, n, minute, value, at(n, minute))

    private fun build(
        habits: List<HabitEntity>,
        logs: Logs,
        today: Long,
        span: EffortSpan = EffortSpan.WEEK,
        now: Long = at(today, 12 * 60),
        focusThis: String = "",
        focusLast: String = "",
        focusNext: String = "",
        kept: Set<Long> = emptySet(),
        events: List<CountEventEntity> = emptyList(),
    ): EffortUi {
        val book = PlanBook(listOf(coffee, lunch), habits.map { planVersionOf(it, day(0)) }, emptyList(), emptyList(), habits, zone)
        return EffortModel.build(habits, book, logs.c, logs.s, listOf(coffee, lunch), day(today), now, span, focusThis, focusLast, focusNext, is24 = false, driftKept = kept, countEvents = events)
    }

    @Test
    fun `range kicker names the span and its dates`() {
        val h = habit(1)
        val l = Logs()
        assertEquals("LAST 7 DAYS · SEP 30 – OCT 6", build(listOf(h), l, today = 35).rangeKicker)
        assertEquals("LAST 30 DAYS · SEP 7 – OCT 6", build(listOf(h), l, today = 35, span = EffortSpan.MONTH).rangeKicker)
        assertEquals("THIS YEAR · JAN 1 – OCT 6", build(listOf(h), l, today = 35, span = EffortSpan.YEAR).rangeKicker)
    }

    @Test
    fun `on plan counts starts inside the window and compares with eight weeks ago`() {
        val h = habit(1)
        val l = Logs()
        // Eight weeks back (days 1..7 of a today=63 week): 1 of 2 on plan.
        l.done(h, 1, 6 * 60 + 40)
        l.done(h, 2, 11 * 60)
        // The last 7 days (57..63): 3 on plan, 1 late.
        listOf(57L, 58L, 60L).forEach { l.done(h, it, 6 * 60 + 35) }
        l.done(h, 61, 10 * 60)
        val ui = build(listOf(h), l, today = 63)
        // Planned days with nothing logged count against the rate.
        assertEquals(50, ui.onPlan.percent)
        assertEquals("3 of 6 planned sessions started inside their window. 2 missed. Up from 14% eight weeks ago.", ui.onPlan.line)
        assertEquals(8, ui.onPlan.spark.size)
        assertEquals(0.5f, ui.onPlan.spark.last()!!, 1e-6f)
    }

    @Test
    fun `nothing started says so and has no percent`() {
        val ui = build(listOf(habit(1)), Logs(), today = 10)
        assertNull(ui.onPlan.percent)
        assertEquals("Nothing started in the last 7 days yet.", ui.onPlan.line)
    }

    @Test
    fun `time rows add minutes against planned days and mark a met goal`() {
        val med = habit(1, "Meditate", TrackingMode.MINUTES, target = 20.0)
        val l = Logs()
        (4L..10L).forEach { l.done(med, it, 6 * 60 + 35, 20.0) }
        val track = build(listOf(med), l, today = 10).tracks.getValue(TrackKind.TIME)
        val row = track.rows.single()
        assertTrue(row.met)
        assertEquals("2h 20m / 2h 20m", row.value)
        assertEquals("1 OF 1 GOAL MET", track.head.met)
        assertEquals("2 h 20 m", track.head.big)
        assertEquals("of 2 h 20 m planned", track.head.sub)
    }

    @Test
    fun `a running total has no bar, no goal and says so`() {
        val solved = habit(1, "Problems solved", TrackingMode.COUNT, accumulating = true, unit = "problems")
        val events = listOf(
            CountEventEntity(habitId = 1, day = day(2), amount = 400.0),
            CountEventEntity(habitId = 1, day = day(9), amount = 12.0),
        )
        val ui = build(listOf(solved), Logs(), today = 10, events = events)
        val row = ui.tracks.getValue(TrackKind.COUNT).rows.single()
        assertEquals("412 problems · 2 days", ui.practices.single().line)
        assertNull(row.progress)
        assertEquals("+12 · 412 total", row.value)
        assertEquals("Running total · no target, no streak", row.line)
    }

    @Test
    fun `check rows show the week's dots and what is still to come`() {
        val journal = habit(1, "Journal")
        val l = Logs()
        listOf(4L, 5L, 6L, 8L, 9L).forEach { l.done(journal, it, 6 * 60 + 35) }
        val row = build(listOf(journal), l, today = 10).tracks.getValue(TrackKind.CHECK).rows.single()
        assertEquals("5/6", row.value)
        assertEquals("Daily · still to come today", row.line)
        assertEquals(
            listOf(DotState.KEPT, DotState.KEPT, DotState.KEPT, DotState.MISSED, DotState.KEPT, DotState.KEPT, DotState.OPEN),
            row.dots,
        )
        assertTrue(row.met)
    }

    @Test
    fun `a weekly check counts what is left this week`() {
        val run = habit(1, "Long run", frequency = FrequencyMode.WEEKLY, timesPerWeek = 3)
        val l = Logs()
        // Day 13 is a Monday; today (15) is Wednesday.
        l.done(run, 13, 7 * 60)
        val row = build(listOf(run), l, today = 15).tracks.getValue(TrackKind.CHECK).rows.single()
        assertEquals("3 times a week · 2 left", row.line)
    }

    @Test
    fun `on a sunday a weekly check counts the week's ticks`() {
        val run = habit(1, "Long run", frequency = FrequencyMode.WEEKLY, timesPerWeek = 3)
        val l = Logs()
        // Monday (day 6) and Friday (day 10); today is Sunday (day 12).
        l.done(run, 6, 7 * 60)
        l.done(run, 10, 7 * 60)
        val row = build(listOf(run), l, today = 12).tracks.getValue(TrackKind.CHECK).rows.single()
        assertEquals("3 times a week · 1 left", row.line)
        assertEquals("2/3", row.value)
    }

    @Test
    fun `strength rows sort strongest first with the week's change`() {
        val a = habit(1, "Steady")
        val b = habit(2, "New")
        val l = Logs()
        (0L..20L).forEach { l.done(a, it, 6 * 60 + 35) }
        (18L..20L).forEach { l.done(b, it, 6 * 60 + 35) }
        val rows = build(listOf(a, b), l, today = 20).strength
        assertEquals(listOf("Steady", "New"), rows.map { it.habit.title })
        assertTrue(rows[0].value > rows[1].value)
        assertTrue(rows[1].trend > 0)
    }

    @Test
    fun `every kept day is a bead and a full mala starts the next`() {
        val h = habit(1)
        val l = Logs()
        (0L..109L).forEach { l.done(h, it, 6 * 60 + 35) }
        val mala = build(listOf(h), l, today = 109).mala
        assertEquals(2, mala.number)
        assertEquals(2, mala.filled)
        assertEquals(106, mala.toGo)
    }

    @Test
    fun `archived history still counts toward the mala`() {
        val gone = habit(1, deleted = true)
        val l = Logs()
        (0L..4L).forEach { l.done(gone, it, 6 * 60 + 35) }
        assertEquals(5, build(listOf(gone), l, today = 4).mala.filled)
    }

    @Test
    fun `drift finds starts that slid late and suggests moving the plan`() {
        val read = habit(1, "Read", TrackingMode.COUNT, target = 20.0, momentId = lunch.id, unit = "pages")
        val l = Logs()
        listOf(6L, 7L, 9L, 11L).forEachIndexed { i, n -> l.done(read, n, 21 * 60 + 40 + i * 15, 20.0) }
        l.done(read, 10, 13 * 60 + 5, 20.0)
        val d = build(listOf(read), l, today = 12).drift
        assertNotNull(d)
        assertEquals("Read slid to late night on 4 days.", d!!.headline)
        assertEquals("Planned 1 pm; you started between 9:40 and 10:25 pm.", d.detail)
        assertEquals(21 * 60 + 30, d.moveMinute)
        assertEquals("Move Read to 9:30 pm", d.moveLabel)
        assertEquals("Keep after lunch", d.keepLabel)
    }

    @Test
    fun `a kept suggestion stays quiet for the week`() {
        val read = habit(1, "Read", momentId = lunch.id)
        val l = Logs()
        listOf(6L, 7L, 9L).forEach { l.done(read, it, 22 * 60) }
        assertNotNull(build(listOf(read), l, today = 10).drift)
        assertNull(build(listOf(read), l, today = 10, kept = setOf(1L)).drift)
    }

    @Test
    fun `starts inside the window are not drift`() {
        val h = habit(1)
        val l = Logs()
        (0L..9L).forEach { l.done(h, it, 6 * 60 + 35) }
        assertNull(build(listOf(h), l, today = 9).drift)
    }

    @Test
    fun `sunday evening turns the focus card to next week`() {
        val h = habit(1)
        val l = Logs()
        l.done(h, 12, 6 * 60 + 35) // Sunday Sep 13 is day 12; Mon to Sat were planned and missed
        val before = build(listOf(h), l, today = 12, now = at(12, 17 * 60), focusThis = "Protect the mornings").focus
        assertFalse(before.forNextWeek)
        assertEquals("Protect the mornings", before.text)
        assertEquals("So far: 14% of planned sessions started on plan.", before.soFar)

        val after = build(listOf(h), l, today = 12, now = at(12, 18 * 60), focusThis = "Protect the mornings").focus
        assertTrue(after.forNextWeek)
        assertEquals(day(13), after.targetWeek)
        assertEquals("", after.text)
        assertEquals("This week: “Protect the mornings.” 14% of planned sessions started on plan.", after.before)
    }

    @Test
    fun `practices list live, then paused, then archived with their lines`() {
        val med = habit(1, "Meditate", TrackingMode.MINUTES, target = 20.0)
        val water = habit(2, "Water", TrackingMode.COUNT, target = 8.0, unit = "glasses")
        val old = habit(3, "Cold shower", deleted = true)
        val l = Logs()
        l.done(med, 1, 6 * 60 + 35, 20.0)
        l.done(med, 2, 6 * 60 + 35, 25.0)
        l.done(water, 1, 9 * 60, 8.0)
        l.done(old, 1, 7 * 60)
        val rows = build(listOf(old, water, med), l, today = 3).practices
        assertEquals(listOf("Meditate", "Water", "Cold shower"), rows.map { it.habit.title })
        assertEquals("2 sessions · 45 min", rows[0].line)
        assertEquals("8 glasses · 1 day", rows[1].line)
        assertEquals("Archived · 1 day of history", rows[2].line)
        assertEquals(PracticeState.ARCHIVED, rows[2].state)
    }

    @Test
    fun `next milestone picks the practice nearest its mark`() {
        val med = habit(1, "Meditate", TrackingMode.MINUTES, target = 20.0)
        val l = Logs()
        (0L..29L).forEach { l.done(med, it, 6 * 60 + 35, 20.0) }
        val m = build(listOf(med), l, today = 29).milestone
        assertNotNull(m)
        assertTrue(m!!.title.startsWith("Meditate · "))
    }

    @Test
    fun `this year fills a 52-week grid ending with today`() {
        val h = habit(1)
        val l = Logs()
        (0L..9L).forEach { l.done(h, it, 6 * 60 + 35) }
        val y = build(listOf(h), l, today = 9, span = EffortSpan.YEAR).year!!
        assertEquals(364, y.cells.size)
        assertEquals(3, y.cells[y.todayIndex])
        assertTrue(y.cells.drop(y.todayIndex + 1).all { it == -1 })
        assertEquals(10, y.activeDays)
        assertEquals("100%", y.adherence)
    }
}
