package com.chiraglabs.meru.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.widget.RemoteViews
import com.chiraglabs.meru.R
import com.chiraglabs.meru.settings.DarkModeOption

/**
 * The launcher's widget picker follows the phone's light or dark. With Meru set to Light or Dark,
 * the previews are Meru's too, on phones that take one from the app (Android 15).
 */
internal object WidgetPreviews {
    class Looks(val light: Int, val dark: Int)

    val all: Map<Class<*>, Looks> = mapOf(
        DayWidgetReceiver::class.java to Looks(R.layout.widget_day_preview_light, R.layout.widget_day_preview_dark),
        TasksWidgetReceiver::class.java to Looks(R.layout.widget_tasks_preview_light, R.layout.widget_tasks_preview_dark),
        TaskWidgetReceiver::class.java to Looks(R.layout.widget_task_preview_light, R.layout.widget_task_preview_dark),
        HabitsWidgetReceiver::class.java to Looks(R.layout.widget_habits_preview_light, R.layout.widget_habits_preview_dark),
        CalendarWidgetReceiver::class.java to Looks(R.layout.widget_calendar_preview_light, R.layout.widget_calendar_preview_dark),
    )

    /** Android takes only a few an hour, and drops them all when Meru is updated, so each is given once per install and Appearance; one it refuses is offered at the next start. */
    fun follow(app: Context, option: DarkModeOption) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val dark = when (option) { DarkModeOption.DARK -> true; DarkModeOption.LIGHT -> false; else -> null }
        val given = app.getSharedPreferences("widget_previews", Context.MODE_PRIVATE)
        val mark = "$dark ${app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime}"
        val manager = AppWidgetManager.getInstance(app)
        for ((receiver, looks) in all) runCatching {
            if (given.getString(receiver.simpleName, null) == mark) return@runCatching
            val name = ComponentName(app, receiver)
            val taken = if (dark == null) { manager.removeWidgetPreview(name, HOME); true }
            else manager.setWidgetPreview(name, HOME, RemoteViews(app.packageName, if (dark) looks.dark else looks.light))
            if (taken) given.edit().putString(receiver.simpleName, mark).apply()
        }
    }

    private const val HOME = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
}
