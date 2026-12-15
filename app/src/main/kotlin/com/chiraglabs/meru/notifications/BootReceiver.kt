package com.chiraglabs.meru.notifications

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.chiraglabs.meru.widget.TaskWidget

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val handledActions = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
        )
        if (action in handledActions) {
            // A reboot or an update empties the shade: Meru's card must post again even if nothing changed.
            if (action != Intent.ACTION_TIME_CHANGED && action != Intent.ACTION_TIMEZONE_CHANGED && action != Intent.ACTION_DATE_CHANGED) {
                com.chiraglabs.meru.meru.MeruNotifier.forgetLastPosted(context)
            }
            // goAsync keeps the process alive until rescheduleAll's coroutine
            // actually finishes — without it the system could kill us right
            // after onReceive returns and alarms would stay unset.
            val pendingResult = goAsync()
            NotificationScheduler(context).rescheduleAll {
                TaskWidget.refreshAsync(context) { pendingResult.finish() }
            }
        }
    }
}
