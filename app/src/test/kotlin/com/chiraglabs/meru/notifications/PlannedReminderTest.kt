package com.chiraglabs.meru.notifications

import android.app.AlarmManager
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.DEFAULT_MOMENTS
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanItem
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.PlanOverrideEntity
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.withAppDatabase
import com.chiraglabs.meru.data.TrackingMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** "Remind me at these times": each planned thing rings once, when it starts. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PlannedReminderTest {
    private val zone = ZoneId.systemDefault()
    private val date = LocalDate.of(2026, 8, 21)
    private val today = date.atStartOfDay(zone).toInstant().toEpochMilli()
    private fun at(minute: Int) = today + minute * 60_000L

    private fun habit(reminder: Int? = null, usual: Int? = null, distributed: String? = null) = HabitEntity(
        id = 7, title = "Guitar", trackingMode = TrackingMode.MINUTES.ordinal, target = 45.0, reminderMinutes = reminder,
        planKind = if (usual == null) PlanKind.ANYTIME.ordinal else PlanKind.CLOCK.ordinal, planMinute = usual, distributedReminderJson = distributed, createdAt = today - 86_400_000L * 10,
    )

    private fun rings(h: HabitEntity, remind: Boolean, minute: Int = 1185): List<Int> {
        val book = PlanBook(DEFAULT_MOMENTS, emptyList(), listOf(PlanOverrideEntity(habitId = 7, day = today, minute = minute, durationMinutes = 45, remind = remind)), emptyList(), listOf(h))
        val times = ReminderPolicy.dayTimes(listOf(h), book, today)
        return ReminderPolicy.alarmsForToday(listOf(h), emptyList(), today, at(600), times).map { ((it.fireAt - today) / 60_000L).toInt() }.sorted()
    }

    @Test fun `a habit without a usual time rings at its planned one`() {
        assertEquals(listOf(1185), rings(habit(), remind = true))
        assertEquals(emptyList<Int>(), rings(habit(), remind = false))
    }

    @Test fun `one with its own reminder rings once, when it starts`() {
        assertEquals(listOf(1185), rings(habit(reminder = 1070, usual = 1080), remind = true))
        assertEquals(listOf(1185), rings(habit(reminder = 1080), remind = true))
        // With the switch off its own reminder goes along, as when it's moved in Calendar.
        assertEquals(listOf(1175), rings(habit(reminder = 1070, usual = 1080), remind = false))
        assertEquals(listOf(1080), rings(habit(reminder = 1080), remind = false))
    }

    @Test fun `one with several reminders keeps them, and never rings twice at once`() {
        val paced = habit(distributed = """{"enabled":true,"customTimes":[700,1185]}""")
        assertEquals(listOf(700, 1185), rings(paced, remind = true))
        assertEquals(listOf(700, 1185, 1200), rings(paced, remind = true, minute = 1200))
    }

    @Test fun `a missed one isn't rung late a second time`() {
        val h = habit(reminder = 540, usual = 540)
        val book = PlanBook(DEFAULT_MOMENTS, emptyList(), listOf(PlanOverrideEntity(habitId = 7, day = today, minute = 1185, durationMinutes = 45, remind = true)), emptyList(), listOf(h))
        val times = ReminderPolicy.dayTimes(listOf(h), book, today)
        assertEquals(emptyList<Any>(), ReminderPolicy.overdueHabitCatchUps(listOf(h), emptyList(), today, at(600), times))
    }

    private fun task(due: Int? = null, before: Int? = null) = TaskEntity(
        id = 3, title = "Fix the gate", dueAt = due?.let(::at), reminderEnabled = due != null, remindBefore = before,
        plannedDay = date.toEpochDay(), plannedMinute = 1335, plannedMinutes = 30, plannedRemind = true,
    )

    @Test fun `a task rings for both of its times, and once when they fall together`() {
        fun rings(t: TaskEntity) = ReminderPolicy.taskAlarmsForToday(listOf(t), at(600), zone).map { (it.fireAt - today) / 60_000L to it.planned }
        assertEquals(listOf(1335L to true), rings(task()))
        assertEquals(listOf(1400L to false, 1335L to true), rings(task(due = 1400)))
        assertEquals(listOf(1335L to false), rings(task(due = 1345, before = 10)))
        assertEquals(emptyList<Any>(), rings(task().copy(plannedRemind = false)))
        assertEquals(emptyList<Any>(), rings(task().copy(done = true)))
        assertEquals(emptyList<Any>(), rings(task().copy(plannedDay = null, plannedMinute = null)))
    }

    /** The alarm may be older than the last change. */
    @Test fun `when it fires, it looks again`() {
        assertTrue(ReminderPolicy.shouldPostPlannedTask(task(), at(1335), zone))
        assertFalse(ReminderPolicy.shouldPostPlannedTask(task().copy(done = true), at(1335), zone))
        assertFalse(ReminderPolicy.shouldPostPlannedTask(task().copy(plannedDay = null, plannedMinute = null, plannedRemind = false), at(1335), zone))
        assertFalse(ReminderPolicy.shouldPostPlannedTask(task().copy(plannedMinute = 1400), at(1335), zone))
        assertFalse(ReminderPolicy.shouldPostPlannedTask(null, at(1335), zone))
    }

    @Test fun `it's there again after a restart, and gone after undo`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        withAppDatabase(app) { db -> runBlocking { restarted(app, Repository(db)) } }
    }

    private suspend fun restarted(app: Application, repo: Repository) {
        val tomorrow = LocalDate.now(zone).plusDays(1)
        val rings = tomorrow.atTime(22, 15).atZone(zone).toInstant().toEpochMilli()
        val id = repo.saveTask(TaskEntity(title = "Fix the gate"))
        fun alarms(): Int {
            val done = CountDownLatch(1)
            NotificationScheduler(app).rescheduleAll { done.countDown() }
            assertTrue(done.await(20, TimeUnit.SECONDS))
            return shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.count { it.triggerAtMs == rings }
        }
        val set = repo.setPlan(tomorrow, listOf(PlanItem("t:$id", 1335, 30)), emptyMap(), remind = true)
        assertEquals(1, alarms())
        assertEquals(1, alarms())
        repo.undoPlan(set)
        assertEquals(0, alarms())
    }
}
