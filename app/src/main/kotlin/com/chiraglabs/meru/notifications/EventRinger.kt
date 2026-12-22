package com.chiraglabs.meru.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.chiraglabs.meru.calendar.EventReminder
import com.chiraglabs.meru.calendar.EventReminders
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.calendar.News
import com.chiraglabs.meru.calendar.Step
import com.chiraglabs.meru.calendar.next
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Rings for events that only Meru has a reminder for. It keeps one alarm, for the next of them,
 * and looks at every one again when Meru starts, after a restart, at midnight, when the phone's
 * calendar changes, and when that alarm goes off.
 */
class EventRinger(
    private val context: Context,
    private val google: GoogleCalendar,
    private val reminders: EventReminders,
    private val clock: () -> Long = System::currentTimeMillis,
    private val tell: suspend (EventReminder, calendar: String, News) -> Unit,
) {
    private val lock = Mutex()

    suspend fun check() = lock.withLock {
        val shown = google.choices.state.value.calendars.associate { it.key to it.name }
        reminders.keepOnly(shown.keys)
        val now = clock()
        var first: Long? = null
        for (r in reminders.state.value) when (val step = next(r, google.find(r), now)) {
            is Step.Wait -> {
                if (step.r != r) reminders.follow(r, step.r)
                first = minOf(first ?: step.until, step.until)
            }
            // Said before it's forgotten: the other way round, a crash in between would lose it.
            is Step.Ring -> { tell(r, shown.getValue(r.calendar), step.news); reminders.remove(r) }
            Step.Drop -> reminders.remove(r)
        }
        arm(first)
    }

    private fun arm(at: Long?) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val alarm = PendingIntent.getBroadcast(
            context, NotificationScheduler.EVENT_REQUEST_CODE, Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_EVENT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        when {
            at == null -> alarms.cancel(alarm)
            alarms.canScheduleExactAlarms() -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
        }
    }
}
