package com.chiraglabs.meru.meru

import com.chiraglabs.meru.data.CountBehavior
import com.chiraglabs.meru.data.DistributedReminderConfig
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitStep
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.NUDGE_FIRM
import com.chiraglabs.meru.data.NUDGE_NORMAL
import com.chiraglabs.meru.data.NUDGE_QUIET
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.encodeDistributedReminders
import com.chiraglabs.meru.data.encodeSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Setup 2 · Hand over: the sample Tuesday's 21 notifications, and what Start Meru writes. */
class MeruHandoverTest {

    private val today = MeruFixtures.TODAY
    private val coffee = MomentEntity(id = 2, name = "Coffee", minuteOfDay = 6 * 60 + 30)
    private val moments = listOf(MomentEntity(id = 1, name = "Waking up", minuteOfDay = 6 * 60 + 15), coffee)

    private fun habit(id: Long, title: String, reminder: Int? = null, nudge: Int = NUDGE_NORMAL, block: HabitEntity.() -> HabitEntity = { this }) =
        HabitEntity(id = id, title = title, reminderMinutes = reminder, nudge = nudge, sortOrder = id.toInt(), planKind = PlanKind.CLOCK.ordinal).block()

    private val meditate = habit(1, "Meditate", 6 * 60 + 40) {
        copy(trackingMode = TrackingMode.MINUTES.ordinal, target = 20.0, planKind = PlanKind.MOMENT.ordinal, momentId = 2)
    }
    private val journal = habit(2, "Journal") {
        copy(stepsJson = encodeSteps(listOf(HabitStep("Top priority", reminderMinutes = 7 * 60), HabitStep("Three lines", reminderMinutes = 7 * 60 + 5), HabitStep("Gratitude", reminderMinutes = 7 * 60 + 10))))
    }
    private val water = habit(3, "Water") {
        copy(
            trackingMode = TrackingMode.COUNT.ordinal,
            countBehavior = CountBehavior.TARGETED.ordinal,
            target = 8.0,
            unit = "glasses",
            distributedReminderJson = encodeDistributedReminders(DistributedReminderConfig(enabled = true)),
        )
    }
    private val stretch = habit(4, "Stretch", 8 * 60 + 30)
    private val deepWork = habit(5, "Deep work", 9 * 60 + 40)
    private val read = habit(6, "Read", 13 * 60 + 10)
    private val sunset = habit(7, "Sunset", 21 * 60 + 50)
    private val noReminder = habit(8, "Floss", null, NUDGE_QUIET)
    private val tuesday = listOf(meditate, journal, water, stretch, deepWork, read, sunset, noReminder)

    private val rent = TaskEntity(id = 1, title = "Pay rent", dueAt = today + 18 * 60 * 60_000L, reminderEnabled = true)
    private val mom = TaskEntity(id = 2, title = "Call mom", dueAt = today + (19 * 60 + 30) * 60_000L, reminderEnabled = true)
    private val later = TaskEntity(id = 3, title = "Renew passport", dueAt = today + 5 * 24 * 60 * 60_000L, reminderEnabled = true)
    private val silent = TaskEntity(id = 4, title = "Groceries", dueAt = today + 10 * 60 * 60_000L, reminderEnabled = false)

    private fun plan(habits: List<HabitEntity> = tuesday, tasks: List<TaskEntity> = listOf(rent, mom, later, silent)) =
        MeruHandover.build(habits, tasks, moments, today, summaries = 3, summariesOn = true, is24 = true)

    @Test
    fun sampleTuesdayHandsOver21() {
        val p = plan()
        assertEquals(21, p.total)
        assertEquals(listOf("Meditate", "Journal", "Water", "Stretch, Deep work, Read, Sunset"), p.habits.map { it.title })
        assertEquals(listOf("after coffee", "3 step alerts", "paced, 8 doses", "one each"), p.habits.map { it.line })
        assertEquals(listOf(1, 3, 8, 4), p.habits.map { it.count })
        assertEquals("Pay rent, Call mom", p.tasks!!.line)
        assertEquals(2, p.tasks!!.count)
        assertEquals(3, p.summaries.count)
    }

    @Test
    fun pacedAndStepHabitsKeepTheirOwnRows() {
        // Stretch now comes before Water's first dose: Water still gets its own row.
        val early = stretch.copy(reminderMinutes = 7 * 60 + 40)
        val p = plan(habits = listOf(meditate, journal, water, early, deepWork, read, sunset))
        assertEquals(listOf("Meditate", "Journal", "Water", "Stretch, Deep work, Read, Sunset"), p.habits.map { it.title })
        assertEquals(21, p.total)
    }

    @Test
    fun habitsWithoutRemindersAreLeftOut() {
        val p = plan()
        assertTrue(p.rows.none { 8L in it.habitIds })
    }

    @Test
    fun fourOrFewerHabitsEachGetARow() {
        val p = plan(habits = listOf(meditate, stretch, deepWork, read))
        assertEquals(listOf("Meditate", "Stretch", "Deep work", "Read"), p.habits.map { it.title })
        assertEquals("at 08:30", p.habits[1].line)
    }

    @Test
    fun noTasksWithRemindersMeansNoTaskRow() {
        assertNull(plan(tasks = listOf(silent)).tasks)
        assertEquals("None due today", plan(tasks = listOf(later)).tasks!!.line)
    }

    @Test
    fun switchingOffMakesQuietAndOnBringsNormal() {
        val firm = meditate.copy(nudge = NUDGE_FIRM)
        val quietRead = read.copy(nudge = NUDGE_QUIET)
        val habits = listOf(firm, journal, water, stretch, deepWork, quietRead, sunset)
        val p = plan(habits = habits)
        val group = p.habits.last()
        val (h, t) = MeruHandover.nudges(p, mapOf("h:3" to false, group.key to true, MeruHandover.TASKS to false), habits, listOf(rent, mom))
        // Water off: Quiet. The group on: Read comes back Normal. Meditate stays Firm.
        assertEquals(mapOf(3L to NUDGE_QUIET, 6L to NUDGE_NORMAL), h)
        assertEquals(mapOf(1L to NUDGE_QUIET, 2L to NUDGE_QUIET), t)
    }

    @Test
    fun everyRowStartsOnBecauseItRemindsToday() {
        // A step-alert habit the migration once made Quiet still reminds: handed over unless switched off.
        val p = plan(habits = listOf(journal.copy(nudge = NUDGE_QUIET), stretch))
        assertEquals(listOf(true, true), p.habits.map { it.on })
        val (h, _) = MeruHandover.nudges(p, emptyMap(), listOf(journal.copy(nudge = NUDGE_QUIET), stretch), emptyList())
        assertEquals(mapOf(2L to NUDGE_NORMAL), h)
    }
}
