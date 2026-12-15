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

            for (index in 0 until NotificationScheduler.STEP_SLOTS) {
                assertTrue(seen.add(NotificationScheduler.habitNotificationId(id, index, null)))
                assertTrue(seen.add(NotificationScheduler.habitNotificationId(id, null, index)))
            }
        }
    }

    @Test
    fun `Meru's card and alarm sit outside every band`() {
        val alarms = mutableSetOf(
            NotificationScheduler.ROLLOVER_REQUEST_CODE,
            NotificationScheduler.MORNING_REQUEST_CODE,
            NotificationScheduler.DIGEST_REQUEST_CODE,
            NotificationScheduler.EVENING_REQUEST_CODE,
            NotificationScheduler.LOOK_BACK_REQUEST_CODE,
        )
        val notifs = mutableSetOf(
            HabitNotifier.MORNING_ID, HabitNotifier.DIGEST_ID, HabitNotifier.EVENING_ID,
            HabitNotifier.LOOK_BACK_ID, HabitNotifier.BACKUP_ID,
            com.chiraglabs.meru.timer.SessionTimerService.FOCUS_NOTIFICATION_ID,
            com.chiraglabs.meru.timer.SessionTimerService.COMPLETION_NOTIFICATION_ID,
        )
        for (id in ids) {
            alarms += NotificationScheduler.alarmRequestCode(id)
            alarms += NotificationScheduler.taskAlarmRequestCode(id)
            alarms += NotificationScheduler.timerAlarmRequestCode(id)
            alarms += NotificationScheduler.snoozeRequestCode(id)
            notifs += NotificationScheduler.habitNotificationId(id)
            notifs += NotificationScheduler.taskNotificationId(id)
            for (index in 0 until NotificationScheduler.STEP_SLOTS) {
                alarms += NotificationScheduler.alarmRequestCode(id, index, null)
                alarms += NotificationScheduler.alarmRequestCode(id, null, index)
                notifs += NotificationScheduler.habitNotificationId(id, index, null)
                notifs += NotificationScheduler.habitNotificationId(id, null, index)
            }
        }
        assertTrue(com.chiraglabs.meru.meru.Meru.ALARM_CODE !in alarms)
        assertTrue(com.chiraglabs.meru.meru.MeruNotifier.CARD_ID !in notifs)
        // Outside the habit, step, pacing and task notification bands (1.3B to 1.7B).
        assertTrue(com.chiraglabs.meru.meru.MeruNotifier.CARD_ID !in 1_300_000_000 until 1_800_000_000)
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
