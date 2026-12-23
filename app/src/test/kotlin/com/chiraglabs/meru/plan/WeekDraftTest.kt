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
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.planVersionOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** Several days side by side: Tuesday 22 December, 6:30 pm, to Sunday. Every work evening is free from 7 to 11. */
class WeekDraftTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val tuesday = LocalDate.of(2026, 12, 22)
    private val wednesday = tuesday.plusDays(1)
    private val thursday = tuesday.plusDays(2)
    private val friday = tuesday.plusDays(3)
    private val saturday = tuesday.plusDays(4)
    private val sunday = tuesday.plusDays(5)
    private fun millis(d: LocalDate, minute: Int = 0) = d.atStartOfDay(zone).toInstant().toEpochMilli() + minute * 60_000L
    private val moments = listOf(MomentEntity(id = 1, name = "Waking up", minuteOfDay = 390), MomentEntity(id = 7, name = "Bedtime", minuteOfDay = 1350))
    private val hours = Hours(DayOfWeek.entries.take(5).toSet(), start = 570, end = 1110, after = 30, until = 1410, before = 30)
    private val source = CalendarSource(1, "a|Personal", "a", "Personal", 0, canEdit = true, syncOn = true)

    private fun event(id: Long, on: LocalDate, from: Int, to: Int) = CalEvent(id, millis(on, from), millis(on, to), false, "Busy", "", null, false, source, false)
    private fun task(id: Long, minutes: Int?, due: LocalDate? = null, at: Int? = null) =
        TaskEntity(id = id, title = "Task $id", dueAt = due?.let { millis(it, at ?: 0) }, allDay = due != null && at == null, durationMinutes = minutes)
    private fun TaskEntity.on(day: LocalDate, minute: Int) = copy(plannedDay = day.toEpochDay(), plannedMinute = minute, plannedMinutes = durationMinutes)
    private fun habit(id: Long, minutes: Double?, weekly: Int? = null, monthly: Int? = null) = HabitEntity(
        id = id, title = "Habit $id", createdAt = millis(tuesday.minusDays(60)), planKind = PlanKind.ANYTIME.ordinal,
        trackingMode = (if (minutes == null) TrackingMode.DONE else TrackingMode.MINUTES).ordinal, target = minutes ?: 1.0,
        frequencyMode = (if (weekly != null) FrequencyMode.WEEKLY else if (monthly != null) FrequencyMode.MONTHLY else FrequencyMode.DAILY).ordinal,
        timesPerWeek = weekly ?: 3, timesPerMonth = monthly ?: 1,
    )
    private fun put(id: Long, day: LocalDate, minute: Int, minutes: Int) = PlanOverrideEntity(habitId = id, day = millis(day), minute = minute, durationMinutes = minutes)
    private fun log(id: Long, minutes: Double, day: LocalDate) = CompletionEntity(habitId = id, day = millis(day), value = minutes, createdAt = millis(day, 600))

    private fun facts(
        habits: List<HabitEntity> = emptyList(), tasks: List<TaskEntity> = emptyList(), events: List<CalEvent> = emptyList(), done: List<CompletionEntity> = emptyList(),
        overrides: List<PlanOverrideEntity> = emptyList(), from: LocalDate = tuesday, to: LocalDate = sunday, busy: List<Busy> = emptyList(),
    ): List<Facts> {
        val book = PlanBook(moments, habits.map { planVersionOf(it, it.createdAt) }, overrides, emptyList(), habits, zone)
        val scores = habits.associate { it.id to PlanScore.score(it, book, done, emptyList(), millis(tuesday)) }
        return generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.map {
            PlanThings.of(it, tuesday.atTime(18, 30), habits, scores, book, moments, tasks, CalendarRead(Access.ON, events), Planning(hours), null, zone, busy)
        }.toList()
    }

    private fun WeekDraft.on(key: String) = placed.filter { it.second.key == key }.map { it.first }
    private fun WeekDraft.at(key: String) = placed.first { it.second.key == key }.let { (d, p) -> Triple(d, p.from, p.minutes) }

    @Test fun `tasks go in the order they are due, and one due later than the Monday after waits`() {
        val monday = sunday.plusDays(1)
        val w = WeekDraft.make(facts(tasks = listOf(task(1, 60, monday), task(2, 30, thursday), task(3, 30, wednesday), task(4, 30, monday.plusDays(1)), task(5, 30, tuesday.minusDays(2)))))
        assertEquals(listOf(tuesday), w.on("t:5"))
        assertEquals(listOf(tuesday), w.on("t:3"))
        assertEquals(listOf(tuesday), w.on("t:2"))
        // Half of Tuesday's four hours would be passed with it.
        assertEquals(listOf(wednesday), w.on("t:1"))
        assertTrue(w.on("t:4").isEmpty())
        assertTrue(w.unfit.isEmpty())
    }

    @Test fun `a day is filled to half before the next one, and further only when nothing else fits`() {
        val w = WeekDraft.make(facts(tasks = listOf(task(1, 90, sunday), task(2, 60, sunday), task(3, 60, sunday))))
        assertEquals(listOf(tuesday, wednesday, wednesday), listOf(1, 2, 3).map { w.on("t:$it").single() })
        assertEquals("due today, so today it is", listOf(tuesday), WeekDraft.make(facts(tasks = listOf(task(1, 150, tuesday)))).on("t:1"))
    }

    @Test fun `nothing goes after its due date, and what doesn't fit before it is named`() {
        val full = listOf(event(1, tuesday, 1140, 1380))
        val w = WeekDraft.make(facts(tasks = listOf(task(1, 60, tuesday), task(2, 60, wednesday)), events = full))
        assertEquals(listOf(wednesday), w.on("t:2"))
        assertEquals(listOf("t:1" to NoRoom.LONG), w.unfit.map { it.thing.key to it.why })
    }

    @Test fun `a task that has a time that week stays where it is`() {
        val w = WeekDraft.make(facts(tasks = listOf(task(1, 30, thursday, at = 1200), task(2, 30, friday).on(friday, 1200))))
        assertTrue(w.placed.isEmpty())
        assertEquals(listOf(thursday to "t:1", friday to "t:2"), w.days.flatMap { d -> d.there.filter { it.what == What.TASK }.map { d.day.date to it.key } })
    }

    @Test fun `a weekly goal gets what is left, on different days`() {
        // 4 times 45 is 180. 45 is done and 60 is set for Friday, which leaves 75.
        val w = WeekDraft.make(facts(listOf(habit(1, 45.0, weekly = 4)), done = listOf(log(1, 45.0, tuesday.minusDays(1))), overrides = listOf(put(1, friday, 1200, 60))))
        assertEquals(listOf(45, 30), w.placed.map { it.second.minutes })
        assertEquals(2, w.on("h:1").toSet().size)
        assertTrue(friday !in w.on("h:1"))
        assertEquals("spread, not both at the start", listOf(tuesday, thursday), w.on("h:1"))
    }

    @Test fun `a goal of times a week gets its days too, and one that is met gets none`() {
        val w = WeekDraft.make(facts(listOf(habit(1, null, weekly = 3), habit(2, null, weekly = 1)), done = listOf(log(2, 1.0, tuesday.minusDays(1)))))
        assertEquals(3, w.on("h:1").toSet().size)
        assertTrue(w.on("h:2").isEmpty())
    }

    @Test fun `a monthly goal gets its share of the month, or all of it when the month ends`() {
        // Ten days are left on 22 December: six of them are this week.
        assertEquals(2, WeekDraft.make(facts(listOf(habit(1, 30.0, monthly = 3)))).on("h:1").size)
        val end = tuesday.plusDays(9)
        assertEquals(2, WeekDraft.make(facts(listOf(habit(1, 30.0, monthly = 2)), from = sunday.plusDays(1), to = end)).on("h:1").size)
    }

    @Test fun `a daily habit is on each of its days`() {
        val w = WeekDraft.make(facts(listOf(habit(1, 30.0))))
        assertEquals(listOf(tuesday, wednesday, thursday, friday, saturday, sunday), w.on("h:1"))
    }

    @Test fun `the same week gives the same plan`() {
        val f = facts(listOf(habit(1, 45.0, weekly = 3), habit(2, 30.0)), listOf(task(1, 60, friday), task(2, 30, wednesday), task(3, 90, sunday)))
        assertEquals(WeekDraft.make(f).placed, WeekDraft.make(f.map { it.copy(things = it.things.reversed()) }).placed)
    }

    @Test fun `one day follows the rules for a day`() {
        val f = facts(listOf(habit(1, 45.0)), listOf(task(1, 30, wednesday)), to = tuesday)
        assertEquals(PlanDraft.make(f[0].day, f[0].things).placed, WeekDraft.make(f).placed.map { it.second })
    }

    // ── Changes ──────────────────────────────────────────────────────────

    @Test fun `a move to another day changes nothing else`() {
        val f = facts(tasks = listOf(task(1, 60, sunday), task(2, 30, sunday)))
        val w = WeekDraft.make(f)
        val (moved, misses) = w.put(listOf(Put("t:1", thursday, at = 1200)))
        assertTrue(misses.isEmpty())
        assertEquals(Triple(thursday, 1200, 60), moved.at("t:1"))
        assertEquals(w.at("t:2"), moved.at("t:2"))
    }

    @Test fun `two things can swap`() {
        val f = facts(tasks = listOf(task(1, 30, sunday).on(tuesday, 1185), task(2, 45, sunday).on(tuesday, 1290)))
        val (w, misses) = WeekDraft.of(f).put(listOf(Put("t:1", tuesday, at = 1290), Put("t:2", tuesday, at = 1185)))
        assertTrue(misses.isEmpty())
        assertEquals(listOf(Triple(tuesday, 1290, 30), Triple(tuesday, 1185, 45)), listOf(w.at("t:1"), w.at("t:2")))
        assertEquals(2, w.check(f).fits.sumOf { it.second.size })
    }

    @Test fun `a time that is taken or gone is a miss, with the nearest that fits`() {
        val f = facts(tasks = listOf(task(1, 30, sunday)), events = listOf(event(1, tuesday, 1200, 1260)))
        val taken = WeekDraft.of(f).put(listOf(Put("t:1", tuesday, at = 1215))).second.single()
        assertEquals(listOf<Any?>(What.EVENT, 1260), listOf(taken.with?.what, taken.next))
        assertEquals(listOf<Any?>(null, true), WeekDraft.of(f).put(listOf(Put("t:1", tuesday, at = 900))).second.single().let { listOf(it.with, it.passed) })
    }

    @Test fun `somewhere in the evening is the first gap in it, near the usual time`() {
        val f = facts(tasks = listOf(task(1, 45, sunday)), events = listOf(event(1, thursday, 1140, 1215)))
        assertEquals(Triple(thursday, 1215, 45), WeekDraft.of(f).put(listOf(Put("t:1", thursday, after = 1020))).first.at("t:1"))
        val none = WeekDraft.of(f).put(listOf(Put("t:1", thursday, after = 1140, before = 1230))).second.single()
        assertEquals(1215, none.next)
    }

    @Test fun `a goal's session set for one day goes to another, and the old day is let go`() {
        val f = facts(listOf(habit(1, 45.0, weekly = 1)), overrides = listOf(put(1, wednesday, 1200, 45)))
        val (w, misses) = WeekDraft.of(f).put(listOf(Put("h:1", friday, from = wednesday)))
        assertTrue(misses.isEmpty())
        assertEquals(friday, w.at("h:1").first)
        assertEquals(45, w.at("h:1").third)
        val checked = w.check(f)
        assertEquals(listOf(friday), checked.fits.map { it.first })
        assertEquals(listOf(1L to wednesday), checked.left)
        assertTrue("nothing is left on Wednesday", w.days.first { it.day.date == wednesday }.there.none { it.key == "h:1" })
    }

    @Test fun `busy until nine moves only what is in the way`() {
        val tasks = listOf(task(1, 45, tuesday), task(2, 30, tuesday))
        val w = WeekDraft.make(facts(tasks = tasks, to = tuesday))
        assertEquals(1140, w.at("t:1").second)
        val (at, second) = w.at("t:2").let { it.second to it }
        val after = w.with(facts(tasks = tasks, to = tuesday, busy = listOf(Busy(tuesday, 0, 1200))))
        assertTrue(after.at("t:1").second >= 1200)
        if (at >= 1200) assertEquals(second, after.at("t:2"))
        assertTrue(after.days.single().clashes.isEmpty())
    }

    @Test fun `a length given later puts the task in, and nothing else moves`() {
        val f = facts(tasks = listOf(task(1, null, thursday), task(2, 60, thursday)))
        val w = WeekDraft.make(f)
        assertEquals(listOf("t:1"), w.unsized.map { it.key })
        val sized = w.size("t:1", 30)
        assertEquals(30, sized.at("t:1").third)
        assertEquals(w.at("t:2"), sized.at("t:2"))
        assertEquals(mapOf(1L to 30), sized.check(f).lengths)
    }

    @Test fun `what is left out stays out`() {
        val f = facts(listOf(habit(1, 30.0)), listOf(task(1, 60, sunday)))
        val w = WeekDraft.make(f).leave("t:1", null).leave("h:1", friday)
        assertTrue(w.on("t:1").isEmpty() && friday !in w.on("h:1") && saturday in w.on("h:1"))
        assertTrue(w.with(f).on("t:1").isEmpty())
        assertTrue(w.unfit.isEmpty())
    }

    @Test fun `a meeting that arrives holds back only what it lands on`() {
        val tasks = listOf(task(1, 60, tuesday), task(2, 60, sunday), task(3, 60, sunday))
        val w = WeekDraft.make(facts(tasks = tasks))
        val (day, from) = w.at("t:1")
        val checked = w.check(facts(tasks = tasks, events = listOf(event(1, day, from, from + 60))))
        assertEquals(listOf("t:1" to Held.CLASH), checked.held.map { it.second.placed.key to it.second.why })
        assertEquals(setOf("t:2", "t:3"), checked.fits.flatMap { d -> d.second.map { it.key } }.toSet())
    }

    @Test fun `a set session that gets another time doesn't count as one of those still to place`() {
        val w = WeekDraft.make(facts(listOf(habit(1, 45.0, weekly = 3)), overrides = listOf(put(1, thursday, 1200, 45)), events = listOf(event(1, thursday, 1170, 1260))))
        assertEquals("Thursday's, and the two that are left", 3, w.on("h:1").toSet().size)
    }
}
