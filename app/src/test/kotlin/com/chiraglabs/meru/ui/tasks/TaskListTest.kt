package com.chiraglabs.meru.ui.tasks

import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TaskRepeat
import com.chiraglabs.meru.settings.TaskGroupBy
import com.chiraglabs.meru.settings.TaskPinPlacement
import com.chiraglabs.meru.settings.TaskSortMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TaskListTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 10, 6) // a Tuesday, as on the boards

    private fun at(day: LocalDate, hour: Int = 0, minute: Int = 0) = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun row(id: Long, title: String, due: Long? = null, allDay: Boolean = false, priority: Int = 1, pinned: Boolean = false, done: Boolean = false, tags: List<TagEntity> = emptyList(), rule: String? = null, after: Int? = null) =
        TaskUi(
            task = TaskEntity(id = id, title = title, dueAt = due, allDay = allDay, priority = priority, isPinned = pinned, done = done, completedAt = if (done) at(today, 9) else null, recurrence = rule, recurAfterDays = after),
            overdue = !done && due != null && TaskList.localDate(due, zone).isBefore(today),
            dueToday = false,
            tags = tags,
        )

    private fun sections(rows: List<TaskUi>, options: TaskListOptions = TaskListOptions(), stay: Set<Long> = emptySet()) =
        TaskList.sections(rows, options, today, stay, zone)

    @Test
    fun `due groups follow the board order and overdue is by date`() {
        val rows = listOf(
            row(1, "Submit expense receipts", at(today.minusDays(4), 10), priority = 2),
            row(2, "Pay rent", at(today, 18)),
            row(3, "Dentist", at(today.plusDays(8)), allDay = true),
            row(4, "Learn sourdough"),
            row(5, "Renew passport", at(today.plusDays(27)), pinned = true),
        )
        val s = sections(rows)
        assertEquals(listOf("pinned", "overdue", "today", "upcoming", "someday"), s.map { it.key })
        assertTrue(s[1].danger && s[1].moveToToday)
        // A task due at 6 pm today stays in Today after 6 pm.
        assertFalse(TaskList.isOverdue(rows[1].task, today, zone))
    }

    @Test
    fun `done rows stay in place only when ticked this visit`() {
        val rows = listOf(row(1, "Call mom", at(today, 19, 30), done = true), row(2, "Grocery run", at(today), allDay = true))
        assertEquals(listOf(2L), sections(rows).flatMap { it.rows }.map { it.task.id })
        assertEquals(listOf(1L, 2L), sections(rows, stay = setOf(1L)).flatMap { it.rows }.map { it.task.id }.sorted())
    }

    @Test
    fun `chips narrow the list and Repeating is one group`() {
        val rows = listOf(
            row(1, "Old", at(today.minusDays(1))),
            row(2, "Rent", at(today, 18), rule = "FREQ=MONTHLY;BYMONTHDAY=6"),
            row(3, "Plants", at(today.plusDays(1)), after = 3),
            row(4, "Someday"),
        )
        assertEquals(setOf(1L, 2L), sections(rows, TaskListOptions(chip = TaskChip.TODAY)).flatMap { it.rows }.map { it.task.id }.toSet())
        assertEquals(listOf(3L), sections(rows, TaskListOptions(chip = TaskChip.UPCOMING)).flatMap { it.rows }.map { it.task.id })
        val rep = sections(rows, TaskListOptions(chip = TaskChip.REPEATING))
        assertEquals(listOf("repeating"), rep.map { it.key })
        assertEquals(setOf(2L, 3L), rep.single().rows.map { it.task.id }.toSet())
    }

    @Test
    fun `filter combines due, priority and tags`() {
        val home = TagEntity(id = 7, name = "Home", normalizedName = "home")
        val rows = listOf(
            row(1, "Rent", at(today, 18), priority = 2, tags = listOf(home)),
            row(2, "Mom", at(today, 19), priority = 1),
            row(3, "Bake", priority = 0, tags = listOf(home)),
        )
        val f = TaskListFilter(due = setOf(DueBucket.TODAY), tagIds = setOf(7))
        assertEquals(listOf(1L), sections(rows, TaskListOptions(filter = f)).flatMap { it.rows }.map { it.task.id })
        assertEquals(1, TaskList.countFor(rows, f, today, zone))
        assertEquals(2, f.active)
    }

    @Test
    fun `priority groups count today's done ones in their progress`() {
        val rows = listOf(row(1, "A", priority = 2), row(2, "B", priority = 2, done = true), row(3, "C", priority = 0))
        val s = sections(rows, TaskListOptions(groupBy = TaskGroupBy.PRIORITY))
        assertEquals(listOf("p2", "p0"), s.map { it.key })
        assertEquals("1 OF 2 DONE", s[0].note)
    }

    @Test
    fun `pins inside groups sort first in their group`() {
        val rows = listOf(row(1, "Normal", at(today, 9), priority = 2), row(2, "Pinned", at(today, 20), priority = 0, pinned = true))
        val s = sections(rows, TaskListOptions(pins = TaskPinPlacement.INSIDE_GROUPS, sort = TaskSortMode.DUE_DATE))
        assertEquals(listOf("today"), s.map { it.key })
        assertEquals(listOf(2L, 1L), s.single().rows.map { it.task.id })
    }

    @Test
    fun `due words match the boards`() {
        fun words(due: Long?, allDay: Boolean = false) = TaskList.dueWords(TaskEntity(title = "x", dueAt = due, allDay = allDay), today, false, zone)
        assertEquals("Fri, Oct 2 · 4 days late", words(at(LocalDate.of(2026, 10, 2), 10)))
        assertEquals("6 pm", words(at(today, 18)))
        assertEquals("7:30 pm", words(at(today, 19, 30)))
        assertEquals("Today", words(at(today), allDay = true))
        assertEquals("Wed", words(at(today.plusDays(1)), allDay = true))
        assertEquals("Thu 6 pm", words(at(today.plusDays(2), 18)))
        assertEquals("Wed, Oct 14", words(at(LocalDate.of(2026, 10, 14)), allDay = true))
        assertEquals("No date", words(null))
        assertEquals("TUE, OCT 6 · 10 OPEN", TaskList.kicker(today, 10))
        assertEquals("yesterday 4 done · 128 in all", TaskList.logbookWords(4, 128))
        assertEquals("2 · Paid electricity bill, Booked the cab", TaskList.doneTodayWords(listOf("Paid electricity bill", "Booked the cab")))
    }

    @Test
    fun `repeat words read the rule`() {
        fun w(rule: String) = TaskRepeat.parse(rule)!!.words()
        assertEquals("Monthly on the 6th", w("FREQ=MONTHLY;BYMONTHDAY=6"))
        assertEquals("Every Thursday", w("FREQ=WEEKLY;BYDAY=TH"))
        assertEquals("Weekdays", w("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"))
        assertEquals("Daily", w("FREQ=DAILY"))
        assertEquals("Every 2 weeks on Saturday", w("FREQ=WEEKLY;INTERVAL=2;BYDAY=SA"))
        assertEquals("Yearly on Oct 6", w("FREQ=YEARLY;BYMONTH=10;BYMONTHDAY=6"))
        assertEquals("3 days after I finish", TaskRepeat.words(TaskEntity(title = "x", recurAfterDays = 3)))
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=6", TaskRepeat.parse("FREQ=MONTHLY;BYMONTHDAY=6")!!.toRule())
        assertEquals("1st", TaskRepeat.ordinal(1))
        assertEquals("12th", TaskRepeat.ordinal(12))
        assertEquals("22nd", TaskRepeat.ordinal(22))
    }

    @Test
    fun `search splits matches from things that only contain the word`() {
        val rows = listOf(
            row(1, "Pay rent", at(today, 18), rule = "FREQ=MONTHLY;BYMONTHDAY=6"),
            row(2, "Parent-teacher meeting"),
            TaskUi(TaskEntity(id = 3, title = "Call landlord", notes = "About the rent hike"), overdue = false, dueToday = false),
        )
        val logbook = listOf(TaskSearch.Done(null, "Rent receipt for taxes", null, at(LocalDate.of(2026, 9, 3), 10)))
        val hits = TaskSearch.search("rent", TaskSearch.Show.ALL, rows, logbook, today, false, zone)
        val groups = TaskSearch.groups("rent", hits)
        assertEquals("MATCHES · 3", groups[0].first)
        assertEquals(listOf("Pay rent", "Call landlord", "Rent receipt for taxes"), groups[0].second.map { it.title.before + it.title.match + it.title.after })
        assertEquals("Today 6 pm · Monthly on the 6th", groups[0].second[0].meta)
        assertEquals("Done Sep 3 · Logbook", groups[0].second[2].meta)
        assertEquals("ALSO CONTAINS “RENT” · 1", groups[1].first)
        assertTrue(TaskSearch.search("rent", TaskSearch.Show.DONE, rows, logbook, today, false, zone).all { it.done })
        assertEquals(listOf("mom", "rent", "dentist"), TaskSearch.remember(listOf("rent", "dentist", "receipts"), "mom"))
    }

    // ── Planned times (PRD 4 phase A) ────────────────────────────────────

    private fun TaskUi.planned(day: LocalDate, minute: Int, minutes: Int = 30) = copy(task = task.copy(plannedDay = day.toEpochDay(), plannedMinute = minute, plannedMinutes = minutes))

    @Test
    fun `planned for today is under Today by its planned time, and a late one stays late`() {
        val rows = listOf(
            row(1, "Pack", at(today.plusDays(1)), allDay = true).planned(today, 1335),
            row(2, "Cook dinner", at(today, 19)),
            row(3, "Renew the pass", at(today.minusDays(2)), allDay = true).planned(today, 1140),
            row(4, "Wrap gifts", at(today.plusDays(2)), allDay = true).planned(today.plusDays(1), 1140),
            row(5, "Sort photos").planned(today.plusDays(1), 1300),
            row(6, "Call the bank", at(today.plusDays(2)), allDay = true),
            row(7, "Fix the bike").planned(today.minusDays(1), 600),
        )
        val s = sections(rows)
        assertEquals(
            listOf("overdue" to listOf(3L), "today" to listOf(2L, 1L), "upcoming" to listOf(4L, 5L, 6L), "someday" to listOf(7L)),
            s.map { sec -> sec.key to sec.rows.map { it.task.id } },
        )
        assertEquals(1, TaskList.overdueCount(rows.map { it.task }, at(today, 12), zone))
    }

    @Test
    fun `the words beside a planned task`() {
        fun words(day: LocalDate, minute: Int, now: Int, minutes: Int = 30) = TaskList.plannedWords(row(1, "Pack").planned(day, minute, minutes).task, today.atTime(now / 60, now % 60), is24 = false)
        assertEquals("Planned 10:15 pm", words(today, 1335, 1110))
        assertEquals("Planned 10:15 pm", words(today, 1335, 1360))
        assertEquals("Was planned for 10:15 pm", words(today, 1335, 1365))
        assertEquals("Planned Wed 7 pm", words(today.plusDays(1), 1140, 1110))
        assertEquals("Planned Wed, Oct 14 7 pm", words(today.plusDays(8), 1140, 1110))
        assertEquals(null, words(today.minusDays(1), 1140, 1110))
        assertEquals(null, TaskList.plannedWords(row(1, "Pack").task, today.atTime(9, 0), is24 = false))

        fun page(day: LocalDate, minute: Int, now: Int, minutes: Int? = 30, due: Long? = 1L) = TaskList.plannedRow(row(1, "Pack", due).task.copy(plannedDay = day.toEpochDay(), plannedMinute = minute, plannedMinutes = minutes), today.atTime(now / 60, now % 60), is24 = false)
        assertEquals("Planned for today, 10:15 pm" to "30 min. Doesn’t change when it’s due.", page(today, 1335, 1200))
        assertEquals("Planned for " + today.plusDays(1).dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()) + ", 7 pm" to "30 min", page(today.plusDays(1), 1140, 1200, due = null))
        assertEquals("Was planned for today, 10:15 pm" to "30 min. Doesn’t change when it’s due.", page(today, 1335, 1400))
        assertEquals(null, TaskList.plannedRow(row(1, "Pack").task, today.atTime(9, 0), is24 = false))

        fun due(due: Long?, allDay: Boolean = false) = TaskList.dueBesidePlan(row(1, "Pack", due, allDay).task, today, is24 = false, zone = zone)
        assertEquals("Due Wed", due(at(today.plusDays(1)), allDay = true))
        assertEquals("Due Wed 6 pm", due(at(today.plusDays(1), 18)))
        assertEquals("Due today", due(at(today), allDay = true))
        assertEquals("Due 6 pm", due(at(today, 18)))
        assertEquals("Fri, Oct 2 · 4 days late", due(at(today.minusDays(4)), allDay = true))
        assertEquals(null, due(null))
    }
}
