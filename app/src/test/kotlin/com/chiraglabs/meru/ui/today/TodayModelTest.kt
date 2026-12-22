package com.chiraglabs.meru.ui.today

import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.planVersionOf
import com.chiraglabs.meru.ui.habits.HabitGroups
import com.chiraglabs.meru.ui.habits.HabitRowUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class TodayModelTest {

    private val zone = ZoneOffset.UTC
    private val monday = LocalDate.of(2026, 10, 12)
    private fun day(n: Long) = monday.plusDays(n).atStartOfDay(zone).toInstant().toEpochMilli()
    private val today = day(0)
    private val coffee = MomentEntity(id = 2, name = "Coffee", minuteOfDay = 6 * 60 + 30)
    private val lunch = MomentEntity(id = 4, name = "Lunch", minuteOfDay = 13 * 60)
    private val bedtime = MomentEntity(id = 7, name = "Bedtime", minuteOfDay = 22 * 60 + 30)
    private val waking = MomentEntity(id = 1, name = "Waking up", minuteOfDay = 6 * 60 + 15)
    private val moments = listOf(waking, coffee, lunch, bedtime)

    private fun habit(id: Long, title: String, kind: PlanKind, minute: Int? = null, moment: MomentEntity? = null, tracking: TrackingMode = TrackingMode.DONE, target: Double = 1.0, unit: String = "") =
        HabitEntity(
            id = id, title = title, createdAt = day(-10), planKind = kind.ordinal, momentId = moment?.id, planMinute = minute,
            trackingMode = tracking.ordinal, target = target, unit = unit, frequencyMode = FrequencyMode.DAILY.ordinal,
        )

    private fun row(h: HabitEntity, done: Boolean = false, effort: Double = 0.0) = HabitRowUi(
        habit = h, doneToday = done, progress = if (done) 1f else (effort / h.target).toFloat(),
        todayEffort = effort, hasHistory = false,
    )

    private fun build(habits: List<Pair<HabitEntity, HabitRowUi>>, completions: List<CompletionEntity>, nowMinute: Int, tasks: List<TaskEntity> = emptyList(), pinned: Set<String> = emptySet(), overlaps: Map<String, String> = emptyMap()): TodayUi {
        val hs = habits.map { it.first }
        val now = today + nowMinute * 60_000L
        val plans = HabitGroups.build(
            hs, PlanBook(moments, hs.map { planVersionOf(it, day(-10)) }, emptyList(), emptyList(), hs, zone),
            moments, completions, emptyList(), emptyList(), today, now, zone,
        )
        return TodayModel.build(habits.map { it.second }, plans, moments, tasks, today, now, is24 = false, pinned = pinned, overlaps = overlaps, zone = zone)
    }

    private val meditate = habit(1, "Meditate", PlanKind.MOMENT, 0, coffee, TrackingMode.MINUTES, 20.0)
    private val stretch = habit(2, "Stretch", PlanKind.CLOCK, 7 * 60 + 30, tracking = TrackingMode.MINUTES, target = 10.0)
    private val read = habit(3, "Read", PlanKind.MOMENT, 20, lunch, TrackingMode.COUNT, 20.0, "pages")
    private val water = habit(4, "Water", PlanKind.ANYTIME, tracking = TrackingMode.COUNT, target = 8.0, unit = "glasses")
    private val sunset = habit(5, "Digital sunset", PlanKind.MOMENT, -30, bedtime)
    private val kept = listOf(CompletionEntity(habitId = 1, day = today, value = 20.0, createdAt = today + (6 * 60 + 42) * 60_000L))

    private fun day7am(minute: Int) = build(
        listOf(meditate to row(meditate, done = true, effort = 20.0), stretch to row(stretch), read to row(read), water to row(water, effort = 3.0), sunset to row(sunset)),
        kept, minute,
    )

    @Test
    fun `a morning like the board`() {
        val ui = day7am(7 * 60 + 42)
        assertEquals(listOf("Water"), ui.allDay.map { it.title })
        assertEquals(listOf("Meditate"), ui.earlier.map { it.title })
        assertEquals("Kept 6:42 am · on plan · 20 min", ui.earlier.single().line)
        assertEquals("1 kept, on plan", ui.earlierWords)
        assertEquals("h:2", ui.featured?.key)
        assertEquals(FeatureMode.DUE_NOW, ui.featured?.mode)
        assertEquals(DayPart.MORNING, ui.sections.first().part)
        assertTrue("the part of the day you're in carries no label", !ui.sections.first().showLabel)
        val afternoon = ui.sections.first { it.part == DayPart.AFTERNOON }
        assertEquals("· after lunch", afternoon.note)
        assertTrue(afternoon.entries.first() is RailEntry.Moment)
        assertEquals("1/5", "${ui.dayBar.kept}/${ui.dayBar.planned}")
        assertEquals(6 * 60, ui.dayBar.startMinute)
        assertEquals(23 * 60, ui.dayBar.endMinute)
        assertEquals("15 h 18 m", leftWords(ui.dayBar.leftMinutes))
    }

    @Test
    fun `past its window and not done waits in still open`() {
        val ui = day7am(14 * 60 + 5)
        assertEquals(listOf("Stretch", "Read"), ui.stillOpen.map { it.title })
        assertEquals("0 of 20 pages · planned after lunch", ui.stillOpen.last().line)
        assertEquals(FeatureMode.UP_NEXT, ui.featured?.mode)
        assertEquals("h:5", ui.featured?.key)
    }

    @Test
    fun `a row kept on this visit stays where it was`() {
        val done = build(
            listOf(stretch to row(stretch, done = true, effort = 10.0)),
            listOf(CompletionEntity(habitId = 2, day = today, value = 10.0, createdAt = today + (7 * 60 + 45) * 60_000L)),
            7 * 60 + 46, pinned = setOf("h:2"),
        )
        assertTrue(done.earlier.isEmpty())
        assertEquals("h:2", done.featured?.key)
        val later = build(
            listOf(stretch to row(stretch, done = true, effort = 10.0)),
            listOf(CompletionEntity(habitId = 2, day = today, value = 10.0, createdAt = today + (7 * 60 + 45) * 60_000L)),
            7 * 60 + 46,
        )
        assertEquals(listOf("Stretch"), later.earlier.map { it.title })
        assertNull(later.featured)
    }

    @Test
    fun `tasks sit on the rail at their time, all-day tasks in all day`() {
        val tasks = listOf(
            TaskEntity(id = 1, title = "Pay rent", dueAt = today + 18 * 60 * 60_000L),
            TaskEntity(id = 2, title = "Groceries", dueAt = today, allDay = true),
            TaskEntity(id = 3, title = "Tomorrow", dueAt = day(1) + 60_000L),
        )
        val ui = build(emptyList(), emptyList(), 9 * 60, tasks)
        assertEquals(listOf("Groceries"), ui.allDay.map { it.title })
        val evening = ui.sections.single()
        assertEquals(DayPart.EVENING, evening.part)
        assertEquals("Pay rent", (evening.entries.single() as RailEntry.Item).item.title)
        assertTrue(ui.dayBar.marks.single().square)
    }

    @Test
    fun `rail clock is 24-hour and unpadded`() {
        assertEquals("7:30", railClock(7 * 60 + 30))
        assertEquals("13:20", railClock(13 * 60 + 20))
        assertEquals("22:00", railClock(22 * 60))
        // A 12-hour phone: words in a sentence, the bare number in the rail column.
        assertEquals("1:20 pm", railClock(13 * 60 + 20, is24 = false))
        assertEquals("1:20", railClock(13 * 60 + 20, is24 = false, short = true))
        assertEquals("12:05", railClock(5, is24 = false, short = true))
    }

    // ── Planned times (PRD 4 phase A) ────────────────────────────────────

    private val pack = TaskEntity(id = 31, title = "Pack", dueAt = day(1), allDay = true, durationMinutes = 30, plannedDay = monday.toEpochDay(), plannedMinute = 1335, plannedMinutes = 30)

    @Test
    fun `a planned task is on the rail at its planned time, with when it's due`() {
        val ui = build(emptyList(), emptyList(), 1110, listOf(pack))
        val item = ui.sections.flatMap { it.entries }.filterIsInstance<RailEntry.Item>().single().item
        assertEquals(listOf<Any?>("t:31", 1335, "Task · 30 min · due tomorrow"), listOf(item.key, item.minute, item.line))
        assertTrue(ui.dayBar.marks.any { it.minute == 1335 && it.square })
        assertEquals("Task · 30 min", build(emptyList(), emptyList(), 1110, listOf(pack.copy(dueAt = null))).let { u -> (u.sections.flatMap { it.entries }.single() as RailEntry.Item).item.line })
    }

    @Test
    fun `when the planned time has passed it is still open, until midnight`() {
        assertEquals(listOf("t:31"), build(emptyList(), emptyList(), 1380, listOf(pack)).stillOpen.map { it.key })
        val gone = build(emptyList(), emptyList(), 1380, listOf(pack.copy(plannedDay = monday.minusDays(1).toEpochDay())))
        assertTrue(gone.stillOpen.isEmpty() && gone.allDay.isEmpty() && gone.sections.isEmpty())
    }

    @Test
    fun `a weekly habit planned for today is on the rail, and without a plan it isn't on Today`() {
        val guitar = habit(9, "Guitar", PlanKind.ANYTIME, tracking = TrackingMode.MINUTES, target = 45.0, unit = "min").copy(frequencyMode = FrequencyMode.WEEKLY.ordinal, timesPerWeek = 4)
        fun ui(overrides: List<com.chiraglabs.meru.data.PlanOverrideEntity>): TodayUi {
            val now = today + 1110 * 60_000L
            val plans = HabitGroups.build(listOf(guitar), PlanBook(moments, listOf(planVersionOf(guitar, day(-10))), overrides, emptyList(), listOf(guitar), zone), moments, emptyList(), emptyList(), emptyList(), today, now, zone)
            return TodayModel.build(listOf(row(guitar)), plans, moments, emptyList(), today, now, is24 = false, zone = zone)
        }
        assertTrue(ui(emptyList()).let { it.sections.isEmpty() && it.allDay.isEmpty() })
        val put = ui(listOf(com.chiraglabs.meru.data.PlanOverrideEntity(habitId = 9, day = today, minute = 1185, durationMinutes = 45)))
        val item = put.sections.flatMap { it.entries }.filterIsInstance<RailEntry.Item>().single().item
        assertEquals("h:9" to 1185, item.key to item.minute)
        assertTrue(put.dayBar.marks.any { it.minute == 1185 && !it.square })
    }

    /** Thursday, with the week's one session kept on Tuesday. */
    @Test
    fun `a session put on today shows even when the week is met`() {
        for (mode in listOf(FrequencyMode.WEEKLY, FrequencyMode.MONTHLY)) {
            val guitar = habit(9, "Guitar", PlanKind.ANYTIME).copy(frequencyMode = mode.ordinal, timesPerWeek = 1, timesPerMonth = 1)
            val thursday = day(3)
            fun ui(vararg put: com.chiraglabs.meru.data.PlanOverrideEntity): TodayUi {
                val now = thursday + 600 * 60_000L
                val kept = listOf(CompletionEntity(habitId = 9, day = day(1), value = 1.0, createdAt = day(1) + 600 * 60_000L))
                val plans = HabitGroups.build(listOf(guitar), PlanBook(moments, listOf(planVersionOf(guitar, day(-10))), put.toList(), emptyList(), listOf(guitar), zone), moments, kept, emptyList(), emptyList(), thursday, now, zone)
                return TodayModel.build(listOf(row(guitar)), plans, moments, emptyList(), thursday, now, is24 = false, zone = zone)
            }
            assertTrue("$mode", ui().let { it.sections.isEmpty() && it.allDay.isEmpty() })
            val put = ui(com.chiraglabs.meru.data.PlanOverrideEntity(habitId = 9, day = thursday, minute = 1185, durationMinutes = 45))
            assertEquals("$mode", listOf("h:9"), put.sections.flatMap { it.entries }.filterIsInstance<RailEntry.Item>().map { it.item.key })
        }
    }

    @Test
    fun `a planned thing under a meeting says so in its row`() {
        val pack = TaskEntity(id = 7, title = "Pack", durationMinutes = 30, plannedDay = java.time.Instant.ofEpochMilli(today).atZone(zone).toLocalDate().toEpochDay(), plannedMinute = 1185, plannedMinutes = 30)
        fun line(overlaps: Map<String, String>) = build(emptyList(), emptyList(), 1110, listOf(pack), overlaps = overlaps).sections.flatMap { it.entries }.filterIsInstance<RailEntry.Item>().single().item.line
        assertEquals("Task · 30 min", line(emptyMap()))
        assertEquals("Task · overlaps a busy time", line(mapOf("t:7" to "overlaps a busy time")))
        assertEquals("Task · 30 min", line(mapOf("t:8" to "overlaps a busy time")))
    }

    @Test
    fun `a task says how long it takes, or what its note says`() {
        val t = TaskEntity(title = "Cook dinner", durationMinutes = 45)
        assertEquals("Task · 45 min", TodayModel.taskLine(t))
        assertEquals("Task · the good pan", TodayModel.taskLine(t.copy(notes = "the good pan\nand rice")))
        assertEquals("Task", TodayModel.taskLine(t.copy(durationMinutes = null)))
    }
}
