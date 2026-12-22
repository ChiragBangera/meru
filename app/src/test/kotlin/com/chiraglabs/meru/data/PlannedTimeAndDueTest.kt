package com.chiraglabs.meru.data

import com.chiraglabs.meru.notifications.ReminderPolicy
import com.chiraglabs.meru.settings.TaskSortMode
import com.chiraglabs.meru.ui.calendar.CalendarModel
import com.chiraglabs.meru.ui.tasks.TaskBoard
import com.chiraglabs.meru.settings.TaskBoardMode
import com.chiraglabs.meru.ui.tasks.TaskList
import com.chiraglabs.meru.ui.tasks.TaskListFilter
import com.chiraglabs.meru.ui.tasks.TaskMatrix
import com.chiraglabs.meru.ui.tasks.TaskUi
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Everything about being late, due or repeating reads the due date: a planned time changes none of it. */
class PlannedTimeAndDueTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 22)
    private fun at(d: LocalDate, h: Int = 0) = d.atTime(h, 0).atZone(zone).toInstant().toEpochMilli()

    private val tasks = listOf(
        TaskEntity(id = 1, title = "Late", dueAt = at(today.minusDays(2)), allDay = true, reminderEnabled = true),
        TaskEntity(id = 2, title = "Tonight", dueAt = at(today, 19), reminderEnabled = true, remindBefore = 10),
        TaskEntity(id = 3, title = "Tomorrow", dueAt = at(today.plusDays(1)), allDay = true, reminderEnabled = true),
        TaskEntity(id = 4, title = "Weekly", dueAt = at(today.minusDays(1), 9), recurrence = "FREQ=WEEKLY;BYDAY=MO"),
        TaskEntity(id = 5, title = "Undated", priority = 2),
    )

    @Test
    fun `late, due, repeats, the board and the reminder for the due date stay the same`() {
        fun all(list: List<TaskEntity>): List<Any?> = list.map { t ->
            listOf(
                TaskList.isOverdue(t, today, zone), TaskList.dueBucket(t, today, zone), TaskList.dueWords(t, today, false, zone),
                TaskMatrix.quadrantOf(TaskUi(t, overdue = false, dueToday = false), today, zone),
                ReminderPolicy.taskFireAt(t, zone), ReminderPolicy.shouldPostTaskAtFireTime(t),
                CalendarModel.repeatsOn(t, today.plusDays(6), zone), TaskRepeat.words(t),
            )
        } + TaskList.overdueCount(list, at(today, 12), zone) + ReminderPolicy.taskAlarmsForToday(list, at(today, 12), zone).filter { !it.planned } +
            TaskBoard.columns(list.map { TaskUi(it, overdue = false, dueToday = false) }, emptyList(), TaskBoardMode.DATE, TaskListFilter(), TaskSortMode.NAME, today, zone).map { c -> c.cards.map { it.task.id } }

        for (day in listOf(today.minusDays(1), today, today.plusDays(3))) {
            assertEquals(all(tasks), all(tasks.map { it.copy(plannedDay = day.toEpochDay(), plannedMinute = 1335, plannedMinutes = 30, plannedRemind = true) }))
        }
    }

    /** Voice is told nothing new, and nothing about being late may start to read a planned time. */
    @Test
    fun `only the places that show or set a planned time read it`() {
        val root = File("src/main/kotlin/com/chiraglabs/meru").takeIf { it.isDirectory } ?: File("app/src/main/kotlin/com/chiraglabs/meru")
        val readers = root.walk().filter { it.extension == "kt" && Regex("planned(Day|Minutes?|Remind|For)\\b|\\btimeOn\\(").containsMatchIn(it.readText()) }
            .map { it.relativeTo(root).invariantSeparatorsPath }.toSortedSet()
        assertEquals(
            sortedSetOf(
                "data/AppDatabase.kt", "data/DataExporter.kt", "data/Entity.kt", "data/Repository.kt", "data/TaskTime.kt",
                "notifications/ReminderPolicy.kt", "plan/PlanLines.kt", "plan/PlanThings.kt",
                "ui/calendar/CalendarModel.kt", "ui/calendar/CalendarScreen.kt", "ui/tasks/TaskDraft.kt", "ui/tasks/TaskList.kt", "ui/today/TodayModel.kt", "widget/TasksCard.kt",
            ),
            readers,
        )
    }
}
