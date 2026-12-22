package com.chiraglabs.meru.notifications

import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationSchedulerCodeTest {

    private val ids = listOf(
        1L, 2L, 1_999L, 2_000L, 2_001L, 49_999L, 50_000L, 50_001L,
        99_999L, 100_000L, 999_999L,
    )

    @Test
    fun `alarm and action request codes never collide across ids and slots`() {
        val seen = mutableSetOf<Int>()
        assertTrue(seen.add(NotificationScheduler.ROLLOVER_REQUEST_CODE))

        for (id in ids) {
            assertTrue(seen.add(NotificationScheduler.alarmRequestCode(id)))
            assertTrue(seen.add(NotificationScheduler.taskAlarmRequestCode(id)))
            assertTrue(seen.add(NotificationScheduler.taskAlarmRequestCode(id, planned = true)))
            assertTrue(seen.add(NotificationScheduler.timerAlarmRequestCode(id)))
            assertTrue(seen.add(NotificationScheduler.snoozeRequestCode(id)))

            for (index in 0 until NotificationScheduler.STEP_SLOTS) {
                assertTrue(seen.add(NotificationScheduler.alarmRequestCode(id, index, null)))
                assertTrue(seen.add(NotificationScheduler.alarmRequestCode(id, null, index)))
            }
        }
    }

    @Test
    fun `notification ids never collide across ids and slots`() {
        val seen = mutableSetOf<Int>()

        for (id in ids) {
            assertTrue(seen.add(NotificationScheduler.habitNotificationId(id)))
            assertTrue(seen.add(NotificationScheduler.taskNotificationId(id)))
            assertTrue(seen.add(NotificationScheduler.eventNotificationId(id)))

            for (index in 0 until NotificationScheduler.STEP_SLOTS) {
                assertTrue(seen.add(NotificationScheduler.habitNotificationId(id, index, null)))
                assertTrue(seen.add(NotificationScheduler.habitNotificationId(id, null, index)))
            }
        }
    }

    @Test
    fun `step slots overflow instead of colliding with neighbouring habit ids`() {
        // Slot indexes are clamped, so an out-of-range index can never bleed
        // into the next id's block.
        val id = 42L
        val maxSlot = NotificationScheduler.alarmRequestCode(id, NotificationScheduler.STEP_SLOTS, null)
        val lastValid = NotificationScheduler.alarmRequestCode(id, NotificationScheduler.STEP_SLOTS - 1, null)
        assertTrue(maxSlot == lastValid)
    }

    @Test
    fun `all request codes stay positive 32-bit values`() {
        val codes = ids.flatMap { id ->
            listOf(
                NotificationScheduler.alarmRequestCode(id),
                NotificationScheduler.alarmRequestCode(id, 99, null),
                NotificationScheduler.alarmRequestCode(id, null, 99),
                NotificationScheduler.taskAlarmRequestCode(id),
                NotificationScheduler.timerAlarmRequestCode(id),
                NotificationScheduler.snoozeRequestCode(id),
                NotificationScheduler.habitNotificationId(id, 99, null),
                NotificationScheduler.habitNotificationId(id, null, 99),
                NotificationScheduler.taskNotificationId(id),
            )
        }
        assertTrue(codes.all { it > 0 })
    }
}
