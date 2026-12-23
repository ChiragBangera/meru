package com.chiraglabs.meru.ui.calendar

import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitScore
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.PlanOverrideEntity
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.TaskEntity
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

/** The boards' day (Tue, Oct 6 at 7:42), as data: CalendarDay, Week, Month, Move and PlanTomorrow. */
class CalendarModelTest {

    private val zone = ZoneOffset.UTC
    private val tuesday = LocalDate.of(2026, 10, 6)
    private fun day(n: Long) = tuesday.plusDays(n).atStartOfDay(zone).toInstant().toEpochMilli()
    private val today = day(0)
    private fun at(d: Long, minute: Int) = d + minute * 60_000L
    private val waking = MomentEntity(id = 1, name = "Waking up", minuteOfDay = 6 * 60 + 15)
    private val coffee = MomentEntity(id = 2, name = "Coffee", minuteOfDay = 6 * 60 + 30)
    private val lunch = MomentEntity(id = 4, name = "Lunch", minuteOfDay = 13 * 60)
    private val bedtime = MomentEntity(id = 7, name = "Bedtime", minuteOfDay = 22 * 60 + 30)
    private val moments = listOf(waking, coffee, lunch, bedtime)

    private fun habit(
        id: Long, title: String, kind: PlanKind, minute: Int? = null, moment: MomentEntity? = null,
        tracking: TrackingMode = TrackingMode.DONE, target: Double = 1.0, unit: String = "", weekdays: String? = null,
    ) = HabitEntity(
        id = id, title = title, createdAt = day(-30), planKind = kind.ordinal, momentId = moment?.id, planMinute = minute,
        trackingMode = tracking.ordinal, target = target, unit = unit,
        frequencyMode = if (weekdays != null) FrequencyMode.WEEKDAYS.ordinal else FrequencyMode.DAILY.ordinal,
        weekdays = weekdays ?: "1,2,3,4,5,6,7",
    )

    private val meditate = habit(1, "Meditate", PlanKind.MOMENT, 10, coffee, TrackingMode.MINUTES, 20.0)
    private val deep = habit(2, "Deep work", PlanKind.CLOCK, 9 * 60 + 30, tracking = TrackingMode.MINUTES, target = 50.0, weekdays = "1,2,3,4,5")
    private val read = habit(3, "Read", PlanKind.MOMENT, 20, lunch, TrackingMode.COUNT, 20.0, "pages")
    private val sunset = habit(4, "Digital sunset", PlanKind.MOMENT, -30, bedtime)
    private val water = habit(5, "Water", PlanKind.ANYTIME, tracking = TrackingMode.COUNT, target = 8.0, unit = "glasses")
    private val habits = listOf(meditate, deep, read, sunset, water)

    private fun book(overrides: List<PlanOverrideEntity> = emptyList()) =
        PlanBook(moments, habits.map { planVersionOf(it, day(-30)) }, overrides, emptyList(), habits, zone)

    private fun scores(b: PlanBook, completions: List<CompletionEntity>): Map<Long, HabitScore> =
        habits.associate { it.id to PlanScore.score(it, b, completions, emptyList(), today) }

    private val keptToday = listOf(CompletionEntity(habitId = 1, day = today, value = 20.0, createdAt = at(today, 6 * 60 + 42)))

    @Test
    fun `day places kept, now and planned blocks, all-day water, moments and a now line`() {
        val b = book()
        val ui = CalendarModel.day(habits, scores(b, keptToday), b, moments, emptyList(), today, today, at(today, 6 * 60 + 45), is24 = false, zone = zone)
        assertEquals("1 KEPT · 4 TO GO", ui.kicker)
        assertTrue(ui.title.startsWith("Tuesday, 6 October"))
        assertEquals(listOf("Water"), ui.allDay.map { it.title })
        val med = ui.blocks.first { it.title == "Meditate" }
        assertEquals(BlockLook.KEPT, med.look)
        assertEquals("6:40–7 am · started 6:42 · on plan", med.meta)
        assertEquals(BlockLook.PLANNED, ui.blocks.first { it.title == "Deep work" }.look)
        assertEquals("9:30–10:20 am · hold to move", ui.blocks.first { it.title == "Deep work" }.meta)
        assertEquals("1:20–1:40 pm · 20 pages", ui.blocks.first { it.title == "Read" }.meta)
        assertEquals("10 pm · before bedtime", ui.blocks.first { it.title == "Digital sunset" }.meta)
        assertEquals(listOf("Coffee", "Lunch", "Bedtime"), ui.moments.map { it.name })
        assertEquals(6 * 60 + 45, ui.nowMinute)
        assertEquals(listOf(6 * 60 + 42), ui.starts.map { it.minute })
    }

    @Test
    fun `the habit inside its window is now, with a start button and its window`() {
        val b = book()
        val ui = CalendarModel.day(habits, scores(b, emptyList()), b, moments, emptyList(), today, today, at(today, 9 * 60 + 40), is24 = false, zone = zone)
        val dw = ui.blocks.first { it.title == "Deep work" }
        assertEquals(BlockLook.NOW, dw.look)
        assertTrue(dw.startable)
        assertEquals("50 min · on plan until 10:10 · 30 min left", dw.meta)
        assertEquals(9 * 60 + 30, ui.live!!.from)
        assertEquals(10 * 60 + 10, ui.live!!.to)
    }

    @Test
    fun `the day is one stretch to scale, so any time can be tapped`() {
        val segs = CalendarModel.segments(
            blocks = listOf(400 to 420, 570 to 620, 800 to 820, 1320 to 1340),
            moments = listOf(390, 780, 1350),
            now = 462,
            dayStart = CalendarModel.DAY_START,
            dayEnd = 24 * 60,
        )
        assertEquals(1, segs.size)
        assertFalse(segs.single().fold)
        assertEquals(5 * 60, segs.single().from)
        assertEquals(24 * 60, segs.single().to)
        val t = Timeline(segs, 56f / 60f, 0f)
        // Every hour the same height, and empty time answers a tap.
        assertEquals(t.y(10 * 60) - t.y(9 * 60), t.y(15 * 60) - t.y(14 * 60), 0.01f)
        assertEquals(14 * 60 + 15, t.minuteAt(t.y(14 * 60 + 15) + 0.1f))
        // Something before 5 am pulls the start back to its hour.
        assertEquals(4 * 60, CalendarModel.segments(listOf(4 * 60 + 20 to 4 * 60 + 40), emptyList(), null, 5 * 60, 24 * 60).single().from)
    }

    @Test
    fun `a one-day move shows at its new time and a weekend skips weekday habits`() {
        val b = book(listOf(PlanOverrideEntity(habitId = 2, day = today, minute = 10 * 60 + 30, durationMinutes = 50)))
        val ui = CalendarModel.day(habits, scores(b, emptyList()), b, moments, emptyList(), today, today, at(today, 7 * 60), is24 = false, zone = zone)
        assertEquals(10 * 60 + 30, ui.blocks.first { it.title == "Deep work" }.from)
        val saturday = CalendarModel.day(habits, scores(b, emptyList()), b, moments, emptyList(), day(4), today, at(today, 7 * 60), is24 = false, zone = zone)
        assertTrue(saturday.blocks.none { it.title == "Deep work" })
        assertTrue(saturday.kicker.endsWith("PLANNED"))
    }

    @Test
    fun `tasks sit at their time, all-day tasks in All day`() {
        val b = book()
        val tasks = listOf(
            TaskEntity(id = 1, title = "Pay rent", dueAt = at(today, 18 * 60), recurrence = "FREQ=MONTHLY"),
            TaskEntity(id = 2, title = "Call mom", dueAt = at(today, 19 * 60 + 30)),
            TaskEntity(id = 3, title = "Groceries", dueAt = today, allDay = true),
        )
        val ui = CalendarModel.day(habits, scores(b, emptyList()), b, moments, tasks, today, today, at(today, 7 * 60), is24 = false, zone = zone)
        assertEquals("6 pm · task · monthly", ui.blocks.first { it.title == "Pay rent" }.meta)
        assertEquals("7:30 pm · task", ui.blocks.first { it.title == "Call mom" }.meta)
        assertTrue(ui.allDay.any { it.title == "Groceries" })
    }

    @Test
    fun `week lists every habit and task by day, in time order`() {
        val b = book()
        val done = keptToday + CompletionEntity(habitId = 2, day = day(-1), value = 50.0, createdAt = at(day(-1), 9 * 60 + 35))
        val tasks = listOf(
            TaskEntity(id = 1, title = "Call mom", dueAt = at(today, 19 * 60 + 30)),
            TaskEntity(id = 2, title = "Groceries", dueAt = today, allDay = true),
            TaskEntity(id = 3, title = "Insurance", dueAt = at(day(-1), 12 * 60)),
        )
        val ui = CalendarModel.week(habits, scores(b, done), b, tasks, today, today, at(today, 7 * 60), zone = zone)
        assertEquals(7, ui.columns.size)
        val monday = ui.columns[0]
        assertEquals(ItemLook.KEPT, monday.items.first { it.title == "Deep work" }.look)
        assertEquals(ItemLook.OVERDUE, monday.items.first { it.title == "Insurance" }.look)
        val tuesday = ui.columns[1]
        assertTrue(tuesday.today)
        // Any-time things first, then by time.
        assertEquals("Water", tuesday.items.first { it.task == null && it.minute == null }.title)
        val timed = tuesday.items.mapNotNull { it.minute }
        assertEquals(timed.sorted(), timed)
        assertTrue(tuesday.items.any { it.title == "Groceries" && it.minute == null })
        // Habits are dots, so the now line sits among the tasks: after Groceries, before Call mom.
        assertEquals(listOf("Groceries", "Call mom"), tuesday.chips.map { it.title })
        assertEquals(1, tuesday.nowAt)
        assertTrue(ui.columns[5].items.none { it.title == "Deep work" }) // Saturday
        assertTrue(ui.title.startsWith("5 – 11 October"))
        assertTrue(ui.kicker.contains("KEPT"))
    }

    @Test
    fun `month names everything on each day`() {
        val b = book()
        val done = keptToday + CompletionEntity(habitId = 1, day = day(-1), value = 20.0, createdAt = at(day(-1), 8 * 60))
        val ui = CalendarModel.month(habits, scores(b, done), b, emptyList(), today, today, at(today, 7 * 60), zone = zone)
        assertEquals("October 2026", ui.title)
        assertEquals(0, ui.cells.size % 7)
        val todayCell = ui.cells.first { it.today }
        assertEquals(ItemLook.KEPT, todayCell.items.first { it.title == "Meditate" }.look)
        val yesterday = ui.cells.first { it.day == day(-1) }
        assertEquals(ItemLook.KEPT, yesterday.items.first { it.title == "Meditate" }.look)
        assertTrue(yesterday.items.any { it.look == ItemLook.MISSED })
        assertTrue(ui.cells.filter { !it.inMonth }.all { it.items.isEmpty() })
    }

    @Test
    fun `a repeating task shows on its later days, not past ones or after it ends`() {
        val b = book()
        val weekly = TaskEntity(id = 9, title = "Bins out", dueAt = at(day(-1), 20 * 60), recurrence = "FREQ=DAILY;COUNT=3")
        val zoneDate = { n: Long -> tuesday.plusDays(n) }
        // Due yesterday (overdue), COUNT=3: today and tomorrow are the two left.
        assertTrue(CalendarModel.repeatsOn(weekly, zoneDate(0), zone))
        assertTrue(CalendarModel.repeatsOn(weekly, zoneDate(1), zone))
        assertFalse(CalendarModel.repeatsOn(weekly, zoneDate(2), zone))
        val ui = CalendarModel.week(habits, scores(b, emptyList()), b, listOf(weekly), today, today, at(today, 7 * 60), zone = zone)
        val monday = ui.columns[0]
        assertEquals(ItemLook.OVERDUE, monday.items.single { it.title == "Bins out" }.look)
        val tue = ui.columns[1].items.single { it.title == "Bins out" }
        assertTrue(tue.preview)
        assertEquals(20 * 60, tue.minute)
        assertTrue(ui.columns[3].items.none { it.title == "Bins out" })
        // A done one has made its next copy already: no previews.
        val done = CalendarModel.week(habits, scores(b, emptyList()), b, listOf(weekly.copy(done = true)), today, today, at(today, 7 * 60), zone = zone)
        assertTrue(done.columns[1].items.none { it.title == "Bins out" })
        // Day shows the preview at its time too.
        val dayUi = CalendarModel.day(habits, scores(b, emptyList()), b, moments, listOf(weekly), day(1), today, at(today, 7 * 60), is24 = false, zone = zone)
        assertEquals(BlockLook.TASK, dayUi.blocks.single { it.title == "Bins out" }.look)
    }

    @Test
    fun `day words for a past, empty and later day`() {
        val b = book()
        val past = CalendarModel.day(habits, scores(b, keptToday), b, moments, emptyList(), day(-1), today, at(today, 7 * 60), is24 = false, zone = zone)
        assertTrue(past.kicker.startsWith("0 KEPT"))
        assertTrue(past.kicker.contains("MISSED"))
        val later = CalendarModel.day(habits, scores(b, emptyList()), b, moments, emptyList(), day(3), today, at(today, 7 * 60), is24 = false, zone = zone)
        assertEquals("5 PLANNED", later.kicker)
        val empty = CalendarModel.day(emptyList(), emptyMap(), b, moments, emptyList(), day(3), today, at(today, 7 * 60), is24 = false, zone = zone)
        assertEquals("NOTHING PLANNED", empty.kicker)
        // A task late in the evening never runs past midnight.
        val late = TaskEntity(id = 4, title = "Late", dueAt = at(today, 23 * 60 + 50), durationMinutes = 45)
        val ui = CalendarModel.day(habits, scores(b, emptyList()), b, moments, listOf(late), today, today, at(today, 7 * 60), is24 = false, zone = zone)
        assertEquals(24 * 60, ui.blocks.single { it.title == "Late" }.to)
    }

    @Test
    fun `drift finds the last starts and yesterday's move`() {
        val b = book(listOf(PlanOverrideEntity(habitId = 2, day = day(-1), minute = 10 * 60 + 15, durationMinutes = 50)))
        val starts = listOf(-5L to 572, -4L to 581, -7L to 588, -6L to 615, -1L to 640)
        val done = starts.map { (d, m) -> CompletionEntity(habitId = 2, day = day(d), value = 50.0, createdAt = at(day(d), m)) }
        val d = CalendarModel.drift(deep, PlanScore.score(deep, b, done, emptyList(), today), b, today, 10 * 60 + 30, zone)
        assertEquals(5, d.starts.size)
        assertEquals(10 * 60 + 15, d.movedYesterday)
        assertEquals(9 * 60 + 30, d.window!!.startMinute)
        assertTrue(d.axisFrom <= 9 * 60 && d.axisTo >= 11 * 60)
    }

    @Test
    fun `a far-off start widens the drift axis by an hour at most`() {
        val b = book()
        val starts = listOf(-5L to 572, -4L to 581, -1L to 19 * 60 + 30)
        val done = starts.map { (d, m) -> CompletionEntity(habitId = 2, day = day(d), value = 50.0, createdAt = at(day(d), m)) }
        val d = CalendarModel.drift(deep, PlanScore.score(deep, b, done, emptyList(), today), b, today, 10 * 60 + 30, zone)
        assertEquals(3, d.starts.size)
        // Window 9:30–10:10, new start 10:30: the 7:30 pm start stops the axis at 12:00.
        assertEquals(9 * 60, d.axisFrom)
        assertEquals(12 * 60, d.axisTo)
    }

    @Test
    fun `a habit started late on four of six days gets a suggestion`() {
        val b = book()
        val late = listOf(1L, 2L, 3L, 5L).map { CompletionEntity(habitId = 3, day = day(-it), value = 20.0, createdAt = at(day(-it), 21 * 60 + 40)) }
        val onTime = listOf(4L, 6L).map { CompletionEntity(habitId = 3, day = day(-it), value = 20.0, createdAt = at(day(-it), 13 * 60 + 25)) }
        val s = CalendarModel.suggestion(read, PlanScore.score(read, b, late + onTime, emptyList(), today), b, day(1), zone)
        assertNotNull(s)
        assertEquals(4, s!!.late)
        assertEquals(6, s.of)
        assertEquals(21 * 60 + 30, s.minute)
        assertEquals(21 * 60 + 30, s.usualStart)
        assertNull(CalendarModel.suggestion(read, PlanScore.score(read, b, onTime, emptyList(), today), b, day(1), zone))
    }

    // ── Planned times (PRD 4 phase A) ────────────────────────────────────

    private val pack = TaskEntity(id = 31, title = "Pack", dueAt = day(1), allDay = true, durationMinutes = 30, plannedDay = tuesday.toEpochDay(), plannedMinute = 1335, plannedMinutes = 30)

    @Test
    fun `a planned task is a block at its planned time, and still due on its own day`() {
        val b = book()
        fun on(d: Long, now: Long = today) = CalendarModel.day(emptyList(), emptyMap(), b, moments, listOf(pack), d, now, at(now, 1110), is24 = false, zone = zone)
        val block = on(today).blocks.single()
        assertEquals(listOf<Any>("t:31", 1335, 1365, true), listOf(block.key, block.from, block.to, block.movable))
        assertEquals("10:15–10:45 pm · task", block.meta)
        assertTrue(on(today).kicker, on(today).kicker.contains("1 TASK"))
        assertTrue(on(day(1)).blocks.isEmpty())
        assertEquals(listOf("Pack"), on(day(1)).allDay.map { it.title })
        // The next morning it has no time again, and yesterday doesn't call it overdue.
        assertTrue(on(today, now = day(1)).blocks.isEmpty())
        assertTrue(on(today, now = day(1)).allDay.isEmpty())
    }

    @Test
    fun `week, month and the widget show the planned time too`() {
        val items = { d: Long -> CalendarModel.items(emptyList(), emptyMap(), book(), listOf(pack), d, today, 1110, zone) }
        assertEquals(listOf(1335 to ItemLook.TASK), items(today).map { it.minute to it.look })
        assertEquals(listOf(null to ItemLook.TASK), items(day(1)).map { it.minute to it.look })
    }

    @Test
    fun `a repeating task planned for tomorrow is there once`() {
        val t = pack.copy(dueAt = at(today, 9 * 60), allDay = false, recurrence = "FREQ=DAILY", plannedDay = tuesday.plusDays(1).toEpochDay())
        val tomorrow = CalendarModel.day(emptyList(), emptyMap(), book(), moments, listOf(t), day(1), today, at(today, 480), is24 = false, zone = zone)
        assertEquals(listOf("t:31" to 1335), tomorrow.blocks.map { it.key to it.from })
        assertEquals(listOf("t:31"), CalendarModel.items(emptyList(), emptyMap(), book(), listOf(t), day(1), today, 480, zone).map { it.key })
    }

    @Test
    fun `a one-day time brings its own length`() {
        fun block(minutes: Int, h: HabitEntity = deep): DayBlock {
            val b = book(listOf(PlanOverrideEntity(habitId = h.id, day = today, minute = 1185, durationMinutes = minutes)))
            return CalendarModel.day(habits, scores(b, emptyList()), b, moments, emptyList(), today, today, at(today, 1110), is24 = false, zone = zone).blocks.first { it.key == "h:${h.id}" }
        }
        assertEquals(1185 to 1215, block(30).let { it.from to it.to })
        assertTrue(block(30).meta, block(30).meta.startsWith("7:45–8:15 pm"))
        assertEquals(1185 to 1235, block(50).let { it.from to it.to })
        // Meru writes 10 minutes for a check-off moved by hand: it keeps the size it always had.
        assertEquals(1185 to 1205, block(10, sunset).let { it.from to it.to })
        assertEquals(1185 to 1215, block(30, water).let { it.from to it.to })
    }

    @Test
    fun `a monthly goal knows how many days it still needs that month`() {
        val massage = habit(9, "Massage", PlanKind.ANYTIME).copy(frequencyMode = FrequencyMode.MONTHLY.ordinal, timesPerMonth = 2)
        fun left(at: Long, vararg kept: Long) = CalendarModel.monthLeft(massage, HabitScore(0.0, 0, 0, null, 0, 0, kept.map { com.chiraglabs.meru.data.DayScore(it, com.chiraglabs.meru.data.DayState.KEPT) }), at, zone)
        assertEquals(1, left(today, day(-1), day(-10)))
        assertEquals(0, left(today, day(-1), day(-2), day(-3)))
        assertEquals(2, left(day(40), day(-1)))
        assertEquals(0, CalendarModel.monthLeft(water, null, today, zone))
    }
}
