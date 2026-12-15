package com.chiraglabs.meru.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.settings.AppFont
import com.chiraglabs.meru.settings.SettingsStore

/**
 * The app's theme from Settings, for screens outside MainActivity (the share
 * capture sheet). Same choices as App.kt; Scheduled dark is read once, as these
 * screens only live for a few seconds.
 */
@Composable
fun MeruThemeFromSettings(settings: SettingsStore, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val dark by remember(systemDark) {
        kotlinx.coroutines.flow.combine(
            settings.darkModeOption,
            settings.darkScheduleOn,
            settings.darkScheduleOff,
        ) { option, on, off ->
            SettingsStore.isDarkNow(option = option, scheduleOnMinutes = on, scheduleOffMinutes = off, systemDark = systemDark)
        }
    }.collectAsStateWithLifecycle(initialValue = systemDark)
    val font by settings.appFont.collectAsStateWithLifecycle(initialValue = AppFont.MANROPE)
    MeruTheme(darkTheme = dark, font = font, content = content)
}
