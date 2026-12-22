package com.chiraglabs.meru.widget

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.chiraglabs.meru.settings.DarkModeOption
import com.chiraglabs.meru.settings.SettingsStore
import kotlinx.coroutines.flow.first
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/** The widgets draw in the app's own Appearance (Settings › Appearance: Light, Dark, System or Scheduled). */
object WidgetTheme {
    private const val TURN = "widget-appearance-turn"

    private fun phoneDark(): Boolean =
        (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    suspend fun appDark(app: Context): Boolean {
        val s = SettingsStore(app)
        return SettingsStore.isDarkNow(
            option = s.darkModeOption.first(),
            scheduleOnMinutes = s.darkScheduleOn.first(),
            scheduleOffMinutes = s.darkScheduleOff.first(),
            systemDark = phoneDark(),
        )
    }

    /** Minutes until a Scheduled appearance next turns; null when it doesn't turn by the clock. */
    internal fun nextTurn(option: DarkModeOption, on: Int, off: Int, now: Int): Int? =
        if (option != DarkModeOption.SCHEDULED) null
        else listOf(on, off).map { Math.floorMod(it - now, 24 * 60) }.filter { it > 0 }.minOrNull()

    /** The Appearance or its times changed, or a turn just came: every widget is redrawn, and the next turn is set. */
    suspend fun changed(app: Context, turning: Boolean = false, redraw: Boolean = true) {
        val s = SettingsStore(app)
        val option = s.darkModeOption.first()
        WidgetPreviews.follow(app, option)
        if (redraw) {
            DayWidget.refresh(app)
            HabitsWidget.refresh(app)
            CalendarWidget.refresh(app)
            TaskWidget.refresh(app)
            TasksWidget.refresh(app)
        }
        val time = LocalTime.now()
        val wait = nextTurn(option, s.darkScheduleOn.first(), s.darkScheduleOff.first(), time.hour * 60 + time.minute)
        runCatching {
            val manager = WorkManager.getInstance(app)
            if (wait == null) manager.cancelUniqueWork(TURN) else manager.enqueueUniqueWork(
                TURN, if (turning) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<AppearanceWorker>().setInitialDelay(wait * 60L - time.second + 1, TimeUnit.SECONDS).build(),
            )
        }
    }
}

/** A Scheduled appearance turns even while Meru is closed. */
class AppearanceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        WidgetTheme.changed(applicationContext, turning = true)
        return Result.success()
    }
}
