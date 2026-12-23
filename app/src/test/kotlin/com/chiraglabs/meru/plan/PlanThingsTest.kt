package com.chiraglabs.meru.plan

import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.PlanOverrideEntity
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.RestDayEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.planVersionOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** What is on a day already and what could go in it, from habits, tasks, events and the running timer. */
class PlanThingsTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val tuesday = LocalDate.of(2026, 12, 22)
    private fun millis(d: LocalDate, minute: Int = 0) = d.atStartOfDay(zone).toInstant().toEpochMilli() + minute * 60_000L
    private val moments = listOf(MomentEntity(id = 1, name = "Waking up", minuteOfDay = 390), MomentEntity(id = 7, name = "Bedtime", minuteOfDay = 1350))
    private val hours = Hours(DayOfWeek.entries.take(5).toSet(), start = 570, end = 1110, after = 30, until = 1410, before = 30)

    private fun habit(id: Long, minutes: Double? = null, at: Int? = null, weekly: Int? = null) = HabitEntity(
        id = id, title = "Habit $id", createdAt = millis(tuesday.minusDays(60)), planKind = (if (at == null) PlanKind.ANYTIME else PlanKind.CLOCK).ordinal, planMinute = at,
        trackingMode = (if (minutes == null) TrackingMode.DONE else TrackingMode.MINUTES).ordinal, target = minutes ?: 1.0,
        frequencyMode = (if (weekly == null) FrequencyMode.DAILY else FrequencyMode.WEEKLY).ordinal, timesPerWeek = weekly ?: 3,
    )

    private val source = CalendarSource(1, "a|Personal", "a", "Personal", 0, canEdit = true, syncOn = true)
    private fun event(id: Long, from: Int, to: Int, on: LocalDate = tuesday, free: Boolean = false, allDay: Boolean = false, title: String = "Busy") =
        if (allDay) CalEvent(id, on.toEpochDay() * 86_400_000L, on.plusDays(1).toEpochDay() * 86_400_000L, true, title, "", null, free, source, false)
        else CalEvent(id, millis(on, from), millis(on, to), false, title, "", null, free, source, false)

    private fun facts(
        habits: List<HabitEntity> = emptyList(), tasks: List<TaskEntity> = emptyList(), events: List<CalEvent> = emptyList(), done: List<CompletionEntity> = emptyList(),
        overrides: List<PlanOverrideEntity> = emptyList(), rest: List<RestDayEntity> = emptyList(), date: LocalDate = tuesday, now: Int = 1110,
        read: CalendarRead = CalendarRead(Access.ON, events), planning: Planning = Planning(hours), running: Running? = null,
    ): Facts {
        val book = PlanBook(moments, habits.map { planVersionOf(it, it.createdAt) }, overrides, rest, habits, zone)
        val scores = habits.associate { it.id to PlanScore.score(it, book, done, emptyList(), millis(tuesday)) }
        return PlanThings.of(date, tuesday.atTime(now / 60, now % 60), habits, scores, book, moments, tasks, read, planning, running, zone)
    }

    private fun task(id: Long, due: LocalDate? = null, at: Int? = null, minutes: Int? = 30) =
        TaskEntity(id = id, title = "Task $id", dueAt = due?.let { millis(it, at ?: 0) }, allDay = due != null && at == null, durationMinutes = minutes)

    private fun log(id: Long, minutes: Double, daysAgo: Long = 0, at: Int = 600) =
        CompletionEntity(habitId = id, day = millis(tuesday.minusDays(daysAgo)), value = minutes, createdAt = millis(tuesday.minusDays(daysAgo), at))

    private fun Facts.offered() = things.filter { it.rank in Rank.DUE..Rank.HIGH }.map { it.key }
    private fun Facts.thing(key: String) = things.first { it.key == key }

    // ── Tasks ────────────────────────────────────────────────────────────

    @Test
    fun `the four groups, in order`() {
        val f = facts(
            habits = listOf(habit(1, minutes = 45.0)),
            tasks = listOf(
                task(1), task(2).copy(priority = 2), task(3, tuesday.plusDays(7)), task(4, tuesday.plusDays(2)), task(5, tuesday.plusDays(1)), task(6, tuesday.minusDays(3)),
                task(7, tuesday.plusDays(8)), task(8, tuesday.minusDays(3)).copy(done = true), task(9, tuesday).copy(neverEnds = true),
            ),
        )
        assertEquals(listOf("t:6", "t:5", "h:1", "t:4", "t:3", "t:2"), f.offered())
        assertEquals(listOf("t:1", "t:7", "t:9"), f.things.filter { it.rank == Rank.LATER }.map { it.key }.sorted())
        assertEquals(6, f.waiting)
        assertNull(facts(tasks = listOf(task(1, tuesday, minutes = null))).thing("t:1").minutes)
    }

    @Test
    fun `due that day at a time stays there, and is offered once that time has passed`() {
        val f = facts(tasks = listOf(task(1, tuesday, at = 1140, minutes = 45), task(2, tuesday, at = 1000), task(3, tuesday.plusDays(1), at = 1080)))
        assertEquals(listOf(Taken("t:1", "Task 1", 1140, 1185, What.TASK)), f.day.taken.filter { it.what == What.TASK })
        assertEquals(listOf("t:2", "t:3"), f.offered())
        // Tomorrow: what's still to come today isn't offered, what's late is.
        val next = facts(tasks = listOf(task(1, tuesday, at = 1140), task(2, tuesday, at = 1000)), date = tuesday.plusDays(1))
        assertEquals(listOf("t:2"), next.offered())
    }

    @Test
    fun `planned for that day is set, for another day it is left alone, and once passed it's offered again`() {
        fun planned(id: Long, on: LocalDate, minute: Int) = task(id, tuesday.plusDays(1)).copy(plannedDay = on.toEpochDay(), plannedMinute = minute, plannedMinutes = 30)
        val f = facts(tasks = listOf(planned(1, tuesday, 1335), planned(2, tuesday.plusDays(1), 1200), planned(3, tuesday, 1000), planned(4, tuesday.minusDays(1), 1200)))
        assertEquals(listOf(Taken("t:1", "Task 1", 1335, 1365, What.TASK, set = true)), f.day.taken.filter { it.what == What.TASK })
        assertEquals(Rank.THERE to 1335, f.thing("t:1").let { it.rank to it.at })
        assertEquals(listOf("t:3", "t:4"), f.offered())
        assertTrue(f.things.none { it.key == "t:2" })
    }

    // ── Habits ───────────────────────────────────────────────────────────

    @Test
    fun `time habits still open are offered, others wait to be added`() {
        val f = facts(habits = listOf(habit(1, minutes = 45.0), habit(2), habit(3, minutes = 20.0, at = 420), habit(4, at = 1290), habit(5, at = 420)))
        assertEquals(listOf("h:1", "h:3"), f.offered())
        assertEquals(listOf("h:2", "h:5"), f.things.filter { it.rank == Rank.LATER }.map { it.key })
        assertEquals(20, f.thing("h:2").minutes)
        assertEquals(listOf(Taken("h:4", "Habit 4", 1290, 1310, What.HABIT)), f.day.taken.filter { it.what == What.HABIT })
        assertEquals(Rank.THERE, f.thing("h:4").rank)
    }

    @Test
    fun `done, paused, resting, off and running aren't offered`() {
        val all = (1L..5L).map { habit(it, minutes = 30.0) }.toMutableList()
        all[1] = all[1].copy(pausedAt = millis(tuesday.minusDays(2)))
        all[3] = all[3].copy(frequencyMode = FrequencyMode.WEEKDAYS.ordinal, weekdays = "6,7")
        val f = facts(all, done = listOf(log(1, 30.0)), rest = listOf(RestDayEntity(day = millis(tuesday), habitId = 3)), running = Running(5, "Habit 5", left = 20))
        assertEquals(emptyList<String>(), f.things.map { it.key })
        assertEquals(listOf(Taken("h:5", "Habit 5", 1110, 1130, What.TIMER)), f.day.taken.filter { it.what == What.TIMER })
        // Paused only until tomorrow.
        val back = facts(listOf(all[1].copy(resumeAt = millis(tuesday.plusDays(1)))), date = tuesday.plusDays(1))
        assertEquals(listOf("h:2"), back.offered())
    }

    @Test
    fun `part of today's time leaves the rest of it`() {
        val f = facts(listOf(habit(1, minutes = 45.0)), done = listOf(log(1, 12.0)))
        assertEquals(35, f.thing("h:1").minutes)
        assertEquals(Amount(12, 45, Per.DAY), f.thing("h:1").amount)
    }

    @Test
    fun `weekly minutes count what's done and what's planned before that day`() {
        val h = habit(1, minutes = 45.0, weekly = 4)
        // Monday 45; last week doesn't count.
        val done = listOf(log(1, 45.0, daysAgo = 1), log(1, 45.0, daysAgo = 3))
        assertEquals(Amount(45, 180, Per.WEEK), facts(listOf(h), done = done).thing("h:1").amount)
        val tonight = listOf(PlanOverrideEntity(habitId = 1, day = millis(tuesday), minute = 1185, durationMinutes = 45))
        val f = facts(listOf(h), done = done, overrides = tonight, date = tuesday.plusDays(1), now = 1270 - 100)
        assertEquals(Amount(90, 180, Per.WEEK, byThen = true), f.thing("h:1").amount)
        // Enough for the week, or for today.
        assertTrue(facts(listOf(habit(1, minutes = 45.0, weekly = 1)), done = done).things.isEmpty())
        assertTrue(facts(listOf(h), done = listOf(log(1, 45.0))).things.isEmpty())
        assertEquals(25, facts(listOf(habit(1, minutes = 35.0, weekly = 2)), done = listOf(log(1, 45.0, daysAgo = 1))).thing("h:1").minutes)
    }

    @Test
    fun `when it usually starts comes from recent days`() {
        val days = listOf(1L to 1280, 2L to 1290, 3L to 1295, 4L to 1310, 40L to 600)
        assertEquals(1292, facts(listOf(habit(1, minutes = 30.0)), done = days.map { log(1, 30.0, it.first, it.second) }).thing("h:1").usual)
        assertNull("two days say nothing", facts(listOf(habit(1, minutes = 30.0)), done = days.take(2).map { log(1, 30.0, it.first, it.second) }).thing("h:1").usual)
    }

    // ── Events ───────────────────────────────────────────────────────────

    @Test
    fun `only what takes up your time counts, whenever it began`() {
        val f = facts(
            events = listOf(
                event(1, 1245, 1290), event(2, 1300, 1320, free = true), event(3, 1380, 1500, on = tuesday.minusDays(1)), event(4, 1400, 1500),
                event(5, 0, 0, allDay = true, free = true), event(6, 1200, 1200),
            ),
        )
        assertEquals(listOf(0 to 60, 1245 to 1290, 1400 to 1440), f.day.taken.filter { it.what == What.EVENT }.map { it.from to it.to })
        assertNull(f.day.whole)
        val away = facts(tasks = listOf(task(1, tuesday)), events = listOf(event(5, 0, 0, allDay = true, title = "Offsite")))
        assertEquals("Offsite" to 0, away.day.whole to away.day.minutes)
    }

    @Test
    fun `a calendar that couldn't be read is never taken for free time`() {
        assertTrue(facts().sure)
        assertTrue(facts(read = CalendarRead(Access.NONE)).sure)
        assertFalse(facts(read = CalendarRead(Access.OFF)).sure)
        assertFalse(facts(read = CalendarRead(Access.ON, missing = listOf("Personal"))).sure)
        assertFalse(facts(read = CalendarRead(Access.ON, loading = true)).sure)
    }

    @Test
    fun `a set thing a meeting lands on needs a new time, unless it was kept`() {
        val guitar = habit(1, minutes = 45.0, weekly = 4)
        val put = listOf(PlanOverrideEntity(habitId = 1, day = millis(tuesday), minute = 1185, durationMinutes = 45))
        val meeting = listOf(event(1, 1185, 1230))
        val f = facts(listOf(guitar), events = meeting, overrides = put, now = 1130)
        assertEquals(listOf<Any?>(Rank.SET, 1185, 45), f.thing("h:1").let { listOf(it.rank, it.at, it.minutes) })
        assertEquals("h:1" to 1185, f.clash?.let { (t, e) -> t.key to e.from })
        assertEquals(0, f.waiting)
        val kept = facts(listOf(guitar), events = meeting, overrides = put, now = 1130, planning = Planning(hours, kept = mapOf(tuesday to setOf("h:1"))))
        assertEquals(Rank.THERE, kept.thing("h:1").rank)
        assertNull(kept.clash)
        // A free event, one that only touches, or a habit's usual time: no clash.
        assertNull(facts(listOf(guitar), events = listOf(event(1, 1185, 1230, free = true), event(2, 1230, 1290)), overrides = put, now = 1130).clash)
        assertNull(facts(listOf(habit(2, at = 1185)), events = meeting, now = 1130).clash)
        val task = task(1, tuesday.plusDays(1)).copy(plannedDay = tuesday.toEpochDay(), plannedMinute = 1200, plannedMinutes = 30)
        assertEquals("t:1", facts(tasks = listOf(task), events = meeting, now = 1130).clash?.first?.key)
    }

    // ── What is set already ──────────────────────────────────────────────

    private fun put(id: Long, on: LocalDate, minute: Int, minutes: Int = 45, extra: Boolean = false) = PlanOverrideEntity(habitId = id, day = millis(on), minute = minute, durationMinutes = minutes, extra = extra)

    @Test
    fun `a session set for later in the week counts too`() {
        val h = habit(1, minutes = 45.0, weekly = 2)
        val sunday = tuesday.plusDays(5)
        // 45 done on Monday and 45 set for Sunday: that's the week.
        assertTrue(facts(listOf(h), done = listOf(log(1, 45.0, daysAgo = 1)), overrides = listOf(put(1, sunday, 600))).things.isEmpty())
        val f = facts(listOf(habit(1, minutes = 45.0, weekly = 3)), done = listOf(log(1, 30.0, daysAgo = 1)), overrides = listOf(put(1, sunday, 600, minutes = 90)))
        assertEquals(15, f.thing("h:1").minutes)
        assertEquals("what's done by then leaves Sunday out", Amount(30, 135, Per.WEEK), f.thing("h:1").amount)
        // A check-off counts by the time.
        assertTrue(facts(listOf(habit(2, weekly = 1)), overrides = listOf(put(2, sunday, 600))).things.isEmpty())
    }

    @Test
    fun `its own session stays on the day, also when the week is covered or some of it is done`() {
        val covered = facts(listOf(habit(1, minutes = 45.0, weekly = 1)), done = listOf(log(1, 45.0, daysAgo = 1)), overrides = listOf(put(1, tuesday, 1200)))
        assertEquals(listOf(Taken("h:1", "Habit 1", 1200, 1245, What.HABIT, set = true)), covered.day.taken.filter { it.what == What.HABIT })
        assertEquals(Rank.THERE, covered.thing("h:1").rank)
        val part = facts(listOf(habit(1, minutes = 45.0)), done = listOf(log(1, 40.0)), overrides = listOf(put(1, tuesday, 1200)))
        assertEquals(listOf(1200 to 1245), part.day.taken.filter { it.what == What.HABIT }.map { it.from to it.to })
        // Done for today: nothing is left of it.
        assertTrue(facts(listOf(habit(1, minutes = 45.0)), done = listOf(log(1, 45.0)), overrides = listOf(put(1, tuesday, 1200))).day.taken.none { it.what == What.HABIT })
    }

    @Test
    fun `a second session takes its time, and counts for the week`() {
        val h = habit(1, minutes = 45.0, weekly = 3)
        val f = facts(listOf(h), done = listOf(log(1, 45.0)), overrides = listOf(put(1, tuesday, 1200, extra = true)))
        assertEquals(listOf(Taken("x:1", "Habit 1", 1200, 1245, What.HABIT, set = true)), f.day.taken.filter { it.what == What.HABIT })
        assertTrue("it is over", facts(listOf(h), overrides = listOf(put(1, tuesday, 1000, extra = true))).day.taken.none { it.what == What.HABIT })
        // Monday 45, tonight 45 set as a second one: 45 left for Wednesday.
        val next = facts(listOf(h), done = listOf(log(1, 45.0, daysAgo = 1)), overrides = listOf(put(1, tuesday, 1200, extra = true)), date = tuesday.plusDays(1))
        assertEquals(Amount(90, 135, Per.WEEK, byThen = true), next.thing("h:1").amount)
        val monthly = habit(1, minutes = 45.0).copy(frequencyMode = FrequencyMode.MONTHLY.ordinal, timesPerMonth = 2)
        assertTrue(facts(listOf(monthly), done = listOf(log(1, 45.0, daysAgo = 1)), overrides = listOf(put(1, tuesday.plusDays(1), 600, extra = true))).things.isEmpty())
    }

    @Test
    fun `an event that takes the whole day lands on what was set for it`() {
        val offsite = listOf(event(5, 0, 0, allDay = true, title = "Offsite"))
        val f = facts(listOf(habit(1, minutes = 45.0)), events = offsite, overrides = listOf(put(1, tuesday, 1200)))
        assertEquals(Rank.SET, f.thing("h:1").rank)
        assertEquals("h:1" to "Offsite", f.clash?.let { (t, e) -> t.key to e.title })
        val kept = facts(listOf(habit(1, minutes = 45.0)), events = offsite, overrides = listOf(put(1, tuesday, 1200)), planning = Planning(hours, kept = mapOf(tuesday to setOf("h:1"))))
        assertNull(kept.clash)
    }
}
