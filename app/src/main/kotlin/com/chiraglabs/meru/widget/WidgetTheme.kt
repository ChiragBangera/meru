package com.chiraglabs.meru.widget

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import kotlinx.coroutines.flow.first

/** The widgets draw in the app's own Appearance (Settings › Appearance: Light, Dark, System or Scheduled). */
object WidgetTheme {
    private fun phoneDark(): Boolean =
        (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    suspend fun appDark(app: Context): Boolean {
        val s = com.chiraglabs.meru.settings.SettingsStore(app)
        return com.chiraglabs.meru.settings.SettingsStore.isDarkNow(
            option = s.darkModeOption.first(),
            scheduleOnMinutes = s.darkScheduleOn.first(),
            scheduleOffMinutes = s.darkScheduleOff.first(),
            systemDark = phoneDark(),
        )
    }
}
