package com.chiraglabs.meru.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.chiraglabs.meru.widget.TaskWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Alarm side of notifications: each alarm names what to post and
 * [HabitNotifier] re-checks the day before posting anything.
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_ROLLOVER -> {
                val pending = goAsync()
                NotificationScheduler(context).rescheduleAll {
                    TaskWidget.refreshAsync(context) { pending.finish() }
                }
            }
            ACTION_REMINDER, ACTION_SNOOZED -> {
                val habitId = intent.getLongExtra(EXTRA_HABIT_ID, -1L)
                if (habitId <= 0L) return
                val step = intent.getIntExtra(EXTRA_STEP_INDEX, -1).takeIf { it >= 0 }
                val dist = intent.getIntExtra(EXTRA_DISTRIBUTED_INDEX, -1).takeIf { it >= 0 }
                async { HabitNotifier.nudge(context, habitId, step, dist, snoozed = intent.action == ACTION_SNOOZED) }
            }
            ACTION_TASK_REMINDER -> {
                val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
                if (taskId <= 0L) return
                async {
                    val task = com.chiraglabs.meru.data.AppDatabase.get(context).taskDao().getById(taskId)
                    val planned = intent.getBooleanExtra(EXTRA_PLANNED, false)
                    val post = if (planned) ReminderPolicy.shouldPostPlannedTask(task, System.currentTimeMillis()) else ReminderPolicy.shouldPostTaskAtFireTime(task)
                    if (post) HabitNotifier.taskDue(context, task!!, planned)
                }
            }
            ACTION_EVENT -> async { (context.applicationContext as com.chiraglabs.meru.MeruApp).eventRinger.check() }
            ACTION_MORNING -> {
                val pending = goAsync()
                NotificationScheduler(context).postMorning { pending.finish() }
            }
            ACTION_DIGEST -> {
                val pending = goAsync()
                NotificationScheduler(context).postDigest { pending.finish() }
            }
            ACTION_EVENING -> {
                val pending = goAsync()
                NotificationScheduler(context).postEvening { pending.finish() }
            }
            ACTION_LOOK_BACK -> {
                val pending = goAsync()
                NotificationScheduler(context).postLookBack { pending.finish() }
            }
        }
    }

    private fun async(block: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                block()
            } catch (e: Exception) {
                android.util.Log.e("Meru", "Notification failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_HABIT_ID = "extra_habit_id"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_PLANNED = "extra_planned"
        const val EXTRA_STEP_INDEX = "extra_step_index"
        const val EXTRA_DISTRIBUTED_INDEX = "extra_distributed_index"

        const val ACTION_REMINDER = "com.chiraglabs.meru.action.REMINDER"
        const val ACTION_SNOOZED = "com.chiraglabs.meru.action.SNOOZED"
        const val ACTION_TASK_REMINDER = "com.chiraglabs.meru.action.TASK_REMINDER"
        const val ACTION_EVENT = "com.chiraglabs.meru.action.EVENT_REMINDER"
        const val ACTION_ROLLOVER = "com.chiraglabs.meru.action.ROLLOVER"
        const val ACTION_MORNING = "com.chiraglabs.meru.action.MORNING_CHECKIN"
        const val ACTION_DIGEST = "com.chiraglabs.meru.action.OVERDUE_DIGEST"
        const val ACTION_EVENING = "com.chiraglabs.meru.action.EVENING_PLAN"
        const val ACTION_LOOK_BACK = "com.chiraglabs.meru.action.LOOK_BACK"
    }
}
