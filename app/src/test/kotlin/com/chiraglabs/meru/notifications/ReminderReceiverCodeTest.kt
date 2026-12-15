package com.chiraglabs.meru.notifications

import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderReceiverCodeTest {

    @Test
    fun `notification ids and snooze codes are disjoint`() {
        val seenCodes = mutableSetOf<Int>()

        for (habitId in 1L..50L) {
            assertTrue(seenCodes.add(NotificationScheduler.habitNotificationId(habitId)))
            assertTrue(seenCodes.add(NotificationScheduler.taskNotificationId(habitId)))
            assertTrue(seenCodes.add(NotificationScheduler.snoozeRequestCode(habitId)))

            for (idx in 0..99) {
                assertTrue(seenCodes.add(NotificationScheduler.habitNotificationId(habitId, idx, null)))
                assertTrue(seenCodes.add(NotificationScheduler.habitNotificationId(habitId, null, idx)))
            }
        }
    }

    @Test
    fun `habits sharing small moduli still get distinct codes`() {
        // The old allocator truncated ids modulo 2_000/50_000, so these pairs
        // silently shared PendingIntents and notification ids.
        val formerCollisions = listOf(1L to 2_001L, 1L to 50_001L, 7L to 7_007L)

        for ((a, b) in formerCollisions) {
            assertTrue(NotificationScheduler.alarmRequestCode(a) != NotificationScheduler.alarmRequestCode(b))
            assertTrue(NotificationScheduler.alarmRequestCode(a, 0, null) != NotificationScheduler.alarmRequestCode(b, 0, null))
            assertTrue(NotificationScheduler.alarmRequestCode(a, null, 0) != NotificationScheduler.alarmRequestCode(b, null, 0))
            assertTrue(NotificationScheduler.habitNotificationId(a) != NotificationScheduler.habitNotificationId(b))
            assertTrue(NotificationScheduler.habitNotificationId(a, 0, null) != NotificationScheduler.habitNotificationId(b, 0, null))
            assertTrue(NotificationScheduler.habitNotificationId(a, null, 0) != NotificationScheduler.habitNotificationId(b, null, 0))
            assertTrue(NotificationScheduler.snoozeRequestCode(a) != NotificationScheduler.snoozeRequestCode(b))
        }
    }
}
