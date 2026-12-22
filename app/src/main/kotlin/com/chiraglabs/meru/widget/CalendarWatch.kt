package com.chiraglabs.meru.widget

import android.content.Context
import android.provider.CalendarContract
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.chiraglabs.meru.MeruApp
import java.util.concurrent.TimeUnit

/**
 * Has Android wake Meru when the phone's calendar changes, so an event moved in Google moves on
 * the widget, and its reminder moves with it. Only while one of the two needs it.
 */
object CalendarWatch {
    private const val WORK = "calendar-widget-watch"

    fun keep(context: Context, again: Boolean = false) {
        val app = context.applicationContext as? MeruApp ?: return
        val google = app.googleCalendar
        val needed = CalendarWidget.ids(app).isNotEmpty() || app.eventReminders.state.value.isNotEmpty()
        runCatching {
            val manager = WorkManager.getInstance(app)
            if (!needed || google.choices.state.value.calendars.isEmpty() || !google.allowed()) { manager.cancelUniqueWork(WORK); return }
            val work = OneTimeWorkRequestBuilder<CalendarChangedWorker>().setConstraints(
                Constraints.Builder().addContentUriTrigger(CalendarContract.CONTENT_URI, true)
                    // A sync makes many changes at once.
                    .setTriggerContentUpdateDelay(2, TimeUnit.SECONDS).setTriggerContentMaxDelay(20, TimeUnit.SECONDS).build(),
            ).build()
            manager.enqueueUniqueWork(WORK, if (again) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP, work)
        }
    }
}
