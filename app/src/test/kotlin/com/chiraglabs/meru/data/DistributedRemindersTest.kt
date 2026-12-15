package com.chiraglabs.meru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DistributedRemindersTest {

    @Test
    fun `calculateDistributedTimes generates evenly spaced times for target`() {
        // Hydration goal: 8 glasses between 8:00 AM (480m) and 8:00 PM (1200m).
        // Spread covers the whole window: first at start, last at end.
        // 12 hours = 720 minutes. 720 / 7 ≈ 102.86 mins step.
        val times = calculateDistributedTimes(
            startMinutes = 8 * 60,
            endMinutes = 20 * 60,
            targetCount = 8,
        )

        assertEquals(8, times.size)
        assertEquals(480, times[0])   // 8:00 AM (start)
        assertEquals(583, times[1])
        assertEquals(686, times[2])
        assertEquals(789, times[3])
        assertEquals(891, times[4])
        assertEquals(994, times[5])
        assertEquals(1097, times[6])
        assertEquals(1200, times[7])  // 8:00 PM (end)
    }

    @Test
    fun `calculateDistributedTimes never drops reminders to rounding collisions`() {
        // 10 prompts in a 9-minute window: raw slots collide after rounding,
        // but nudging must preserve the full count within bounds.
        val times = calculateDistributedTimes(
            startMinutes = 480,
            endMinutes = 489,
            targetCount = 10,
        )
        assertEquals(10, times.size)
        assertEquals(480, times.first())
        assertTrue(times.all { it in 480..489 })
        assertEquals(times.size, times.toSet().size)
    }

    @Test
    fun `calculateDistributedTimes handles custom interval correctly`() {
        val times = calculateDistributedTimes(
            startMinutes = 8 * 60,
            endMinutes = 14 * 60, // 8 AM to 2 PM (6 hours)
            targetCount = 5,
            customIntervalMinutes = 120, // every 2 hours
        )

        // 8:00 (480), 10:00 (600), 12:00 (720), 14:00 (840)
        assertEquals(listOf(480, 600, 720, 840), times)
    }

    @Test
    fun `calculateDistributedTimes gracefully normalizes edge cases to prevent 0 reminders`() {
        // targetCount 0 or negative is coerced to at least 1 reminder
        val zeroTarget = calculateDistributedTimes(480, 1200, 0)
        assertTrue(zeroTarget.isNotEmpty())
        assertEquals(1, zeroTarget.size)

        val negTarget = calculateDistributedTimes(480, 1200, -5)
        assertTrue(negTarget.isNotEmpty())
        assertEquals(1, negTarget.size)

        // start >= end is normalized so users never get 0 reminders
        val invertedWindow = calculateDistributedTimes(1200, 480, 5)
        assertTrue(invertedWindow.isNotEmpty())
        assertTrue(invertedWindow.size in 4..6)

        // target 1
        assertEquals(listOf(480), calculateDistributedTimes(480, 1200, 1))
    }

    @Test
    fun `calculateDistributedTimes smartly paces large targets like 50 pushups`() {
        // Daily target of 50 pushups between 9:00 AM (540m) and 7:00 PM (1140m)
        val times = calculateDistributedTimes(
            startMinutes = 540,
            endMinutes = 1140,
            targetCount = 50,
        )

        // Must create 4 to 6 checkpoints instead of spamming 50 reminders
        assertEquals(5, times.size)
        assertEquals(540, times.first())
        assertEquals(1140, times.last())

        // Ten a checkpoint, in whole numbers
        assertEquals(listOf(10, 10, 10, 10, 10), calculatePaceDoses(target = 50, reminderCount = times.size))
    }

    @Test
    fun `calculatePaceDoses splits into discrete whole integers without floats`() {
        // User's example: 28 divided across 5 checkpoints -> 6, 6, 6, 6, 4
        val doses28 = calculatePaceDoses(target = 28, reminderCount = 5)
        assertEquals(listOf(6, 6, 6, 6, 4), doses28)
        assertEquals(28, doses28.sum())

        // User's example: 34 divided across 6 checkpoints -> 6, 6, 6, 6, 6, 4
        val doses34 = calculatePaceDoses(target = 34, reminderCount = 6)
        assertEquals(listOf(6, 6, 6, 6, 6, 4), doses34)
        assertEquals(34, doses34.sum())

        // Even distribution
        val doses50 = calculatePaceDoses(target = 50, reminderCount = 5)
        assertEquals(listOf(10, 10, 10, 10, 10), doses50)
        assertEquals(50, doses50.sum())

        // 50 across 6 checkpoints
        val doses50in6 = calculatePaceDoses(target = 50, reminderCount = 6)
        assertEquals(listOf(9, 9, 9, 9, 9, 5), doses50in6)
        assertEquals(50, doses50in6.sum())

        // 10 across 4 checkpoints -> 3, 3, 3, 1
        val doses10in4 = calculatePaceDoses(target = 10, reminderCount = 4)
        assertEquals(listOf(3, 3, 3, 1), doses10in4)
        assertEquals(10, doses10in4.sum())

        // 10 across 6 checkpoints -> 2, 2, 2, 2, 1, 1
        val doses10in6 = calculatePaceDoses(target = 10, reminderCount = 6)
        assertEquals(listOf(2, 2, 2, 2, 1, 1), doses10in6)
        assertEquals(10, doses10in6.sum())

        // Single reminder
        assertEquals(listOf(15), calculatePaceDoses(target = 15, reminderCount = 1))

        // Target less than count
        val dosesSmall = calculatePaceDoses(target = 3, reminderCount = 5)
        assertEquals(listOf(1, 1, 1, 0, 0), dosesSmall)
        assertEquals(3, dosesSmall.sum())

        // Edge cases
        assertTrue(calculatePaceDoses(target = 0, reminderCount = 5).isEmpty())
        assertTrue(calculatePaceDoses(target = 10, reminderCount = 0).isEmpty())
    }

    @Test
    fun `codec round trips DistributedReminderConfig accurately`() {
        val config = DistributedReminderConfig(
            enabled = true,
            startMinutes = 480,
            endMinutes = 1200,
            intervalMinutes = 90,
            customTimes = listOf(480, 570, 660),
        )

        val json = encodeDistributedReminders(config)
        assertNotNull(json)

        val decoded = decodeDistributedReminders(json)
        assertNotNull(decoded)
        assertEquals(config.enabled, decoded?.enabled)
        assertEquals(config.startMinutes, decoded?.startMinutes)
        assertEquals(config.endMinutes, decoded?.endMinutes)
        assertEquals(config.intervalMinutes, decoded?.intervalMinutes)
        assertEquals(config.customTimes, decoded?.customTimes)
    }

    @Test
    fun `codec handles null or empty safely`() {
        assertNull(encodeDistributedReminders(null))
        assertNull(decodeDistributedReminders(null))
        assertNull(decodeDistributedReminders(""))
        assertNull(decodeDistributedReminders("{}"))
        assertNull(decodeDistributedReminders("null"))
        assertNull(decodeDistributedReminders("invalid-json"))
    }

    @Test
    fun `formatMinuteOfDay formats 12h and 24h times accurately`() {
        // 12-hour tests
        assertEquals("8:00 AM", formatMinuteOfDay(480, is24Hour = false))
        assertEquals("12:00 PM", formatMinuteOfDay(720, is24Hour = false))
        assertEquals("1:30 PM", formatMinuteOfDay(810, is24Hour = false))
        assertEquals("7:30 AM", formatMinuteOfDay(450, is24Hour = false))
        assertEquals("7:30 PM", formatMinuteOfDay(1170, is24Hour = false))
        assertEquals("11:45 PM", formatMinuteOfDay(1425, is24Hour = false))
        assertEquals("12:00 AM", formatMinuteOfDay(0, is24Hour = false))

        // 24-hour tests
        assertEquals("08:00", formatMinuteOfDay(480, is24Hour = true))
        assertEquals("12:00", formatMinuteOfDay(720, is24Hour = true))
        assertEquals("13:30", formatMinuteOfDay(810, is24Hour = true))
        assertEquals("07:30", formatMinuteOfDay(450, is24Hour = true))
        assertEquals("19:30", formatMinuteOfDay(1170, is24Hour = true))
        assertEquals("23:45", formatMinuteOfDay(1425, is24Hour = true))
        assertEquals("00:00", formatMinuteOfDay(0, is24Hour = true))
    }

    @Test
    fun `getHabitPaceStep returns accurate step for paced habits and falls back to 1`() {
        // 1. 50 pushups across daytime window (auto pacing = 5 checkpoints -> 10 each)
        val habit50 = HabitEntity(
            id = 1L,
            title = "Pushups",
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 50.0,
            distributedReminderJson = """{"enabled":true,"startMinutes":480,"endMinutes":1200}""",
        )
        assertEquals(10.0, getHabitPaceStep(habit50), 0.001)

        // 2. Custom times: 10 reps over 2 checkpoints -> 5 each
        val habit10Custom = HabitEntity(
            id = 2L,
            title = "Pushups",
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 10.0,
            distributedReminderJson = """{"enabled":true,"startMinutes":480,"endMinutes":1200,"customTimes":[480,720]}""",
        )
        assertEquals(5.0, getHabitPaceStep(habit10Custom), 0.001)

        // 3. 28 reps across 5 checkpoints -> initial dose is 6
        val habit28 = HabitEntity(
            id = 3L,
            title = "Pullups",
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 28.0,
            distributedReminderJson = """{"enabled":true,"startMinutes":480,"endMinutes":1200}""",
        )
        assertEquals(6.0, getHabitPaceStep(habit28), 0.001)

        // 4. 8 glasses of water across 8 checkpoints -> 1 each
        val habit8 = HabitEntity(
            id = 4L,
            title = "Water",
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 8.0,
            distributedReminderJson = """{"enabled":true,"startMinutes":480,"endMinutes":1200}""",
        )
        assertEquals(1.0, getHabitPaceStep(habit8), 0.001)

        // 5. Distributed reminders disabled -> 1.0
        val habitDisabled = HabitEntity(
            id = 5L,
            title = "Pushups",
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 50.0,
            distributedReminderJson = """{"enabled":false,"startMinutes":480,"endMinutes":1200}""",
        )
        assertEquals(1.0, getHabitPaceStep(habitDisabled), 0.001)

        // 6. Null or empty json -> 1.0
        val habitNoJson = HabitEntity(
            id = 6L,
            title = "Pushups",
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 50.0,
            distributedReminderJson = null,
        )
        assertEquals(1.0, getHabitPaceStep(habitNoJson), 0.001)

        // 7. Non-count habit (e.g. DONE or MINUTES) -> 1.0
        val habitDone = HabitEntity(
            id = 7L,
            title = "Meditation",
            trackingMode = TrackingMode.DONE.ordinal,
            target = 1.0,
            distributedReminderJson = """{"enabled":true,"startMinutes":480,"endMinutes":1200}""",
        )
        assertEquals(1.0, getHabitPaceStep(habitDone), 0.001)

        val habitMinutes = HabitEntity(
            id = 8L,
            title = "Reading",
            trackingMode = TrackingMode.MINUTES.ordinal,
            target = 60.0,
            distributedReminderJson = """{"enabled":true,"startMinutes":480,"endMinutes":1200}""",
        )
        assertEquals(1.0, getHabitPaceStep(habitMinutes), 0.001)

        // 8. Target <= 1 -> 1.0
        val habitTarget1 = HabitEntity(
            id = 9L,
            title = "Check",
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 1.0,
            distributedReminderJson = """{"enabled":true,"startMinutes":480,"endMinutes":1200}""",
        )
        assertEquals(1.0, getHabitPaceStep(habitTarget1), 0.001)
    }

    @Test
    fun `HabitRowUi correctly inherits paceStep from habit`() {
        val habit50 = HabitEntity(
            id = 1L,
            title = "Pushups",
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 50.0,
            distributedReminderJson = """{"enabled":true,"startMinutes":480,"endMinutes":1200}""",
        )
        val row50 = com.chiraglabs.meru.ui.habits.HabitRowUi(
            habit = habit50,
            doneToday = false,
            progress = 0f,
            todayEffort = 0.0,
            hasHistory = false,
        )
        assertEquals(10, row50.paceStep)

        val habitDefault = HabitEntity(
            id = 2L,
            title = "Normal",
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 10.0,
        )
        val rowDefault = com.chiraglabs.meru.ui.habits.HabitRowUi(
            habit = habitDefault,
            doneToday = false,
            progress = 0f,
            todayEffort = 0.0,
            hasHistory = false,
        )
        assertEquals(1, rowDefault.paceStep)
    }

    @Test
    fun `getHabitPaceStep handles duplicate customTimes and intervalMinutes`() {
        // Duplicate custom times in JSON should be deduplicated
        val habitDuplicate = HabitEntity(
            id = 10L,
            title = "Pushups",
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 10.0,
            distributedReminderJson = """{"enabled":true,"startMinutes":480,"endMinutes":1200,"customTimes":[480,720,720]}""",
        )
        assertEquals(5.0, getHabitPaceStep(habitDuplicate), 0.001)

        // Custom interval: 120m across 8am-8pm (7 checkpoints: 480, 600, 720, 840, 960, 1080, 1200) for 50 reps -> 8 each
        val habitInterval = HabitEntity(
            id = 11L,
            title = "Pushups",
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 50.0,
            distributedReminderJson = """{"enabled":true,"startMinutes":480,"endMinutes":1200,"intervalMinutes":120}""",
        )
        assertEquals(8.0, getHabitPaceStep(habitInterval), 0.001)
    }

}
