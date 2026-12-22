package com.chiraglabs.meru.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

enum class DarkModeOption(val label: String, val subtitle: String) {
    LIGHT("Light", "Always light theme"),
    DARK("Dark", "Always dark theme"),
    FOLLOW_SYSTEM("System", "Match Android system theme"),
    SCHEDULED("Scheduled", "Switch automatically at scheduled times"),
}

enum class AppFont(val title: String, val subtitle: String) {
    MANROPE("Manrope", "Calm rounded geometric sans"),
    GOOGLE_SANS("Google Sans", "Familiar Google look via Outfit"),
    JETBRAINS_MONO("JetBrains Mono", "Developer monospace typography"),
}

enum class TimerChimeOption(
    val title: String,
    val subtitle: String,
    val rawResId: Int?,
) {
    // Board order (Settings › Timer sound); stored by name, so order is free.
    ZEN_BELL("Zen bell", "One clear strike, then silence", com.chiraglabs.meru.R.raw.chime_zen_bell),
    SINGING_BOWL("Singing bowl", "A long warm hum", com.chiraglabs.meru.R.raw.chime_singing_bowl),
    CALM_HARP("Calm harp", "Three soft notes", com.chiraglabs.meru.R.raw.chime_calm_harp),
    SYSTEM("System sound", "Your phone’s alert", null),
    NONE("Silent", "Vibration only", null),
}

class SettingsStore(private val context: Context) {

    /** The original light/dark toggle: read only as the upgrade fallback for [darkModeOption]. */
    private val keyDarkTheme = booleanPreferencesKey("dark_theme")
    private val keyDarkModeOption = stringPreferencesKey("dark_mode_option")
    private val keyDarkScheduleOn = androidx.datastore.preferences.core.intPreferencesKey("dark_schedule_on")
    private val keyDarkScheduleOff = androidx.datastore.preferences.core.intPreferencesKey("dark_schedule_off")
    private val keyAppFont = stringPreferencesKey("app_font")
    private val keyWeeklyIntention = stringPreferencesKey("weekly_intention")
    private val keyDndDuringFocus = booleanPreferencesKey("dnd_during_focus")
    private val keyTimerChimeOption = stringPreferencesKey("timer_chime_option")
    private val keyTimerChimeVibrate = booleanPreferencesKey("timer_chime_vibrate")

    val darkModeOption: Flow<DarkModeOption> = context.dataStore.data
        .map { prefs ->
            val raw = prefs[keyDarkModeOption]
            if (raw != null) {
                DarkModeOption.entries.firstOrNull { it.name == raw } ?: DarkModeOption.LIGHT
            } else {
                // Fallback to legacy boolean if present
                val isDark = prefs[keyDarkTheme] ?: false
                if (isDark) DarkModeOption.DARK else DarkModeOption.LIGHT
            }
        }

    suspend fun setDarkModeOption(option: DarkModeOption) {
        context.dataStore.edit {
            it[keyDarkModeOption] = option.name
            if (option == DarkModeOption.DARK) it[keyDarkTheme] = true
            if (option == DarkModeOption.LIGHT) it[keyDarkTheme] = false
        }
    }

    /** Time to switch to dark mode in minutes from midnight (default 19:00 = 1140). */
    val darkScheduleOn: Flow<Int> = context.dataStore.data
        .map { it[keyDarkScheduleOn] ?: DEFAULT_DARK_SCHEDULE_ON }

    suspend fun setDarkScheduleOn(minutes: Int) {
        context.dataStore.edit { it[keyDarkScheduleOn] = minutes }
    }

    /** Time to switch to light mode in minutes from midnight (default 07:00 = 420). */
    val darkScheduleOff: Flow<Int> = context.dataStore.data
        .map { it[keyDarkScheduleOff] ?: DEFAULT_DARK_SCHEDULE_OFF }

    suspend fun setDarkScheduleOff(minutes: Int) {
        context.dataStore.edit { it[keyDarkScheduleOff] = minutes }
    }

    val dndDuringFocus: Flow<Boolean> = context.dataStore.data
        .map { it[keyDndDuringFocus] ?: false }

    suspend fun setDndDuringFocus(enabled: Boolean) {
        context.dataStore.edit { it[keyDndDuringFocus] = enabled }
    }

    val appFont: Flow<AppFont> = context.dataStore.data
        .map { prefs ->
            val name = prefs[keyAppFont]
            AppFont.entries.firstOrNull { it.name == name } ?: AppFont.MANROPE
        }

    suspend fun setAppFont(font: AppFont) {
        context.dataStore.edit { it[keyAppFont] = font.name }
    }

    /** Where the weekly intention lived before Room v18 moved it to
     *  weekly_focus. Read once on start by the move, then cleared. */
    val legacyWeeklyIntention: Flow<String> = context.dataStore.data
        .map { it[keyWeeklyIntention] ?: "" }

    suspend fun clearLegacyWeeklyIntention() {
        context.dataStore.edit { it.remove(keyWeeklyIntention) }
    }

    val timerChimeOption: Flow<TimerChimeOption> = context.dataStore.data
        .map { prefs ->
            val name = prefs[keyTimerChimeOption]
            TimerChimeOption.entries.firstOrNull { it.name == name } ?: TimerChimeOption.SINGING_BOWL
        }

    suspend fun setTimerChimeOption(option: TimerChimeOption) {
        context.dataStore.edit { it[keyTimerChimeOption] = option.name }
    }

    val timerChimeVibrate: Flow<Boolean> = context.dataStore.data
        .map { it[keyTimerChimeVibrate] ?: true }

    suspend fun setTimerChimeVibrate(enabled: Boolean) {
        context.dataStore.edit { it[keyTimerChimeVibrate] = enabled }
    }

    private val keyHabitSortMode = stringPreferencesKey("habit_sort_mode")
    private val keyTaskSortMode = stringPreferencesKey("task_sort_mode")

    val habitSortMode: Flow<HabitSortMode> = context.dataStore.data
        .map { HabitSortMode.fromRaw(it[keyHabitSortMode]) }

    suspend fun setHabitSortMode(mode: HabitSortMode) {
        context.dataStore.edit { it[keyHabitSortMode] = HabitSortMode.toRaw(mode) }
    }

    val taskSortMode: Flow<TaskSortMode> = context.dataStore.data
        .map { TaskSortMode.fromRaw(it[keyTaskSortMode]) }

    suspend fun setTaskSortMode(mode: TaskSortMode) {
        context.dataStore.edit { it[keyTaskSortMode] = mode.name }
    }

    // Legacy key reused on purpose: an old List/Priority/By-Tag choice migrates
    // straight into Group By.
    private val keyTaskGroupBy = stringPreferencesKey("task_view_mode")

    /**
     * The SINGLE active group-by for the task list. One at a time, by definition.
     * Reuses the historical key so an earlier List/Priority/By-Tag choice
     * migrates as-is (LIST maps to SECTIONS).
     */
    val taskGroupBy: Flow<TaskGroupBy> = context.dataStore.data
        .map { TaskGroupBy.fromStored(it[keyTaskGroupBy]) }

    suspend fun setTaskGroupBy(groupBy: TaskGroupBy) {
        context.dataStore.edit { it[keyTaskGroupBy] = groupBy.name }
    }

    private val keyTaskLayout = stringPreferencesKey("task_layout")

    /** Tasks header's List · Board · Matrix switch. */
    val taskLayout: Flow<TaskLayout> = context.dataStore.data
        .map { raw -> TaskLayout.entries.firstOrNull { it.name == raw[keyTaskLayout] } ?: TaskLayout.LIST }

    suspend fun setTaskLayout(layout: TaskLayout) {
        context.dataStore.edit { it[keyTaskLayout] = layout.name }
    }

    private val keyTaskBoardMode = stringPreferencesKey("task_board_mode")

    /** Board's Your stages · By date · By priority. */
    val taskBoardMode: Flow<TaskBoardMode> = context.dataStore.data
        .map { raw -> TaskBoardMode.entries.firstOrNull { it.name == raw[keyTaskBoardMode] } ?: TaskBoardMode.STAGES }

    suspend fun setTaskBoardMode(mode: TaskBoardMode) {
        context.dataStore.edit { it[keyTaskBoardMode] = mode.name }
    }

    private val keyTaskPinPlacement = stringPreferencesKey("task_pin_placement")

    val taskPinPlacement: Flow<TaskPinPlacement> = context.dataStore.data
        .map { TaskPinPlacement.fromRaw(it[keyTaskPinPlacement]) }

    suspend fun setTaskPinPlacement(placement: TaskPinPlacement) {
        context.dataStore.edit { it[keyTaskPinPlacement] = placement.name }
    }

    /**
     * Per-group FOLD overrides, persisted so the accordion remembers the user's
     * arrangement across sessions. A key present here means "flip that group's
     * default" (a default-open group was folded; a default-closed one opened).
     */
    private val keyTaskGroupFoldOverrides = stringSetPreferencesKey("task_group_fold_overrides")

    val taskGroupFoldOverrides: Flow<Set<String>> = context.dataStore.data
        .map { it[keyTaskGroupFoldOverrides] ?: emptySet() }

    suspend fun setTaskGroupFoldOverrides(keys: Set<String>) {
        context.dataStore.edit { it[keyTaskGroupFoldOverrides] = keys }
    }

    /**
     * Effort's "Keep" on a drift suggestion: "habitId@weekStart" entries, so
     * a kept plan isn't suggested again that week.
     */
    private val keyDriftKept = stringSetPreferencesKey("effort_drift_kept")

    val driftKept: Flow<Set<String>> = context.dataStore.data
        .map { it[keyDriftKept] ?: emptySet() }

    suspend fun setDriftKept(keys: Set<String>) {
        context.dataStore.edit { it[keyDriftKept] = keys }
    }

    private val keyWhatsNewSeen = androidx.datastore.preferences.core.intPreferencesKey("whats_new_seen")

    /** The last What's new edition shown (0 = none yet). */
    val whatsNewSeen: Flow<Int> = context.dataStore.data.map { it[keyWhatsNewSeen] ?: 0 }

    suspend fun setWhatsNewSeen(edition: Int) {
        context.dataStore.edit { it[keyWhatsNewSeen] = edition }
    }

    private val keyOnboarded = booleanPreferencesKey("onboarded")

    /** Null until decided: a fresh install onboards (Onboard1-5), an update skips it. */
    val onboarded: Flow<Boolean?> = context.dataStore.data
        .map { it[keyOnboarded] }

    suspend fun setOnboarded(done: Boolean) {
        context.dataStore.edit { it[keyOnboarded] = done }
    }

    private val keyShowCompletedToday = booleanPreferencesKey("task_show_completed_today")

    val showCompletedToday: Flow<Boolean> = context.dataStore.data
        .map { it[keyShowCompletedToday] ?: true }

    suspend fun setShowCompletedToday(show: Boolean) {
        context.dataStore.edit { it[keyShowCompletedToday] = show }
    }

    private val keyShowTaskNotesPreview = booleanPreferencesKey("task_show_notes_preview")

    val showTaskNotesPreview: Flow<Boolean> = context.dataStore.data
        .map { it[keyShowTaskNotesPreview] ?: true }

    suspend fun setShowTaskNotesPreview(show: Boolean) {
        context.dataStore.edit { it[keyShowTaskNotesPreview] = show }
    }

    /**
     * Opt-in retention window for the task accomplishment record, in days.
     * 0 (the default) keeps history forever; a positive value trims entries
     * completed before the cutoff at app start and whenever it changes.
     */
    private val keyTrimTaskCompletionHistoryDays = intPreferencesKey("task_trim_completion_history_days")

    val trimCompletionHistoryDays: Flow<Int> = context.dataStore.data
        .map { it[keyTrimTaskCompletionHistoryDays] ?: 0 }

    suspend fun setTrimCompletionHistoryDays(days: Int) {
        context.dataStore.edit { it[keyTrimTaskCompletionHistoryDays] = days }
    }



    private val keyDefaultLandingTab = stringPreferencesKey("default_landing_tab")

    val defaultLandingTab: Flow<LandingTab> = context.dataStore.data
        .map { LandingTab.fromRaw(it[keyDefaultLandingTab]) }

    suspend fun setDefaultLandingTab(tab: LandingTab) {
        context.dataStore.edit { it[keyDefaultLandingTab] = tab.route }
    }

    private val keyRemindBefore = intPreferencesKey("remind_before")

    /** The usual reminder for new things with a time, as a [com.chiraglabs.meru.data.Lead]. Null until the person has answered. */
    val remindBefore: Flow<Int?> = context.dataStore.data
        .map { it[keyRemindBefore] }

    suspend fun setRemindBefore(lead: Int) {
        context.dataStore.edit { it[keyRemindBefore] = lead }
    }

    /** Reads the settings file into memory, so the first screen's reads answer at once. */
    suspend fun preload() {
        context.dataStore.data.first()
    }

    companion object {
        /** Single-source defaults — UI layers must reference these, not re-copy literals. */
        const val DEFAULT_DARK_SCHEDULE_ON = 1140   // 19:00
        const val DEFAULT_DARK_SCHEDULE_OFF = 420   // 07:00

        fun isDarkNow(
            option: DarkModeOption,
            scheduleOnMinutes: Int,
            scheduleOffMinutes: Int,
            systemDark: Boolean,
            // Sentinel default so the clock is read exactly once — calling
            // LocalTime.now() for hour and minute separately could straddle
            // a minute boundary and produce an inconsistent value.
            nowMinutesFromMidnight: Int = -1,
        ): Boolean {
            val nowMinutes = if (nowMinutesFromMidnight >= 0) {
                nowMinutesFromMidnight
            } else {
                java.time.LocalTime.now().let { it.hour * 60 + it.minute }
            }
            return when (option) {
                DarkModeOption.LIGHT -> false
                DarkModeOption.DARK -> true
                DarkModeOption.FOLLOW_SYSTEM -> systemDark
                DarkModeOption.SCHEDULED -> {
                    if (scheduleOnMinutes > scheduleOffMinutes) {
                        // e.g. 19:00 (1140) to 07:00 (420)
                        nowMinutes >= scheduleOnMinutes || nowMinutes < scheduleOffMinutes
                    } else {
                        // e.g. 08:00 (480) to 18:00 (1080)
                        nowMinutes in scheduleOnMinutes until scheduleOffMinutes
                    }
                }
            }
        }
    }
}

