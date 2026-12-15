package com.chiraglabs.meru.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.chiraglabs.meru.data.DataExporter
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitTagCrossRef
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.data.TaskTagCrossRef
import com.chiraglabs.meru.settings.AppFont
import com.chiraglabs.meru.settings.DarkModeOption
import com.chiraglabs.meru.settings.LandingTab
import com.chiraglabs.meru.settings.SettingsStore
import com.chiraglabs.meru.settings.TimerChimeOption
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Row counts shown in the restore confirmation dialog. */
data class BackupSummary(
    val habits: Int,
    val completions: Int,
    val sessions: Int,
    val tasks: Int,
    val tags: Int,
    val taskLogbook: Int,
)

/**
 * Immutable snapshot of everything the Settings page renders. Defaults mirror
 * [SettingsStore] (schedule literals come from its companion constants), so a
 * cold start never flashes placeholder values.
 */
class SettingsUiState(
    val darkModeOption: DarkModeOption = DarkModeOption.LIGHT,
    val darkScheduleOn: Int = SettingsStore.DEFAULT_DARK_SCHEDULE_ON,
    val darkScheduleOff: Int = SettingsStore.DEFAULT_DARK_SCHEDULE_OFF,
    val appFont: AppFont = AppFont.MANROPE,
    val dndDuringFocus: Boolean = false,
    val timerChimeOption: TimerChimeOption = TimerChimeOption.SINGING_BOWL,
    val timerChimeVibrate: Boolean = true,
    val defaultLandingTab: LandingTab = LandingTab.TODAY,
    val trimCompletionHistoryDays: Int = 0,
    // Tag management data — only consumed by ManageTagsSheet + the count summary.
    val tags: List<TagEntity> = emptyList(),
    val habitTagRefs: List<HabitTagCrossRef> = emptyList(),
    val taskTagRefs: List<TaskTagCrossRef> = emptyList(),
    /** Your day, in day order. */
    val moments: List<MomentEntity> = emptyList(),
    /** Live habits planned at each moment, by moment id. */
    val momentUse: Map<Long, Int> = emptyMap(),
)

/**
 * Settings page ViewModel. The screen becomes a dumb renderer: it reads [state]
 * and calls event methods; every DataStore/Room write lives here.
 */
class SettingsViewModel(
    private val repository: Repository,
    private val settingsStore: SettingsStore,
) : ViewModel() {

    val state: StateFlow<SettingsUiState> = combine(
        settingsStore.darkModeOption,
        settingsStore.darkScheduleOn,
        settingsStore.darkScheduleOff,
        settingsStore.appFont,
        settingsStore.dndDuringFocus,
        settingsStore.timerChimeOption,
        settingsStore.timerChimeVibrate,
        settingsStore.defaultLandingTab,
        settingsStore.trimCompletionHistoryDays,
        repository.watched.tags,
        repository.watched.habitTagCrossRefs,
        repository.watched.taskTagCrossRefs,
        repository.watched.moments,
        repository.watched.habits,
    ) { args: Array<Any?> ->
        @Suppress("UNCHECKED_CAST")
        SettingsUiState(
            darkModeOption = args[0] as DarkModeOption,
            darkScheduleOn = args[1] as Int,
            darkScheduleOff = args[2] as Int,
            appFont = args[3] as AppFont,
            dndDuringFocus = args[4] as Boolean,
            timerChimeOption = args[5] as TimerChimeOption,
            timerChimeVibrate = args[6] as Boolean,
            defaultLandingTab = args[7] as LandingTab,
            trimCompletionHistoryDays = args[8] as Int,
            tags = args[9] as List<TagEntity>,
            habitTagRefs = args[10] as List<HabitTagCrossRef>,
            taskTagRefs = args[11] as List<TaskTagCrossRef>,
            moments = (args[12] as List<MomentEntity>).sortedBy { it.minuteOfDay },
            momentUse = (args[13] as List<HabitEntity>)
                .filter { it.planKind == PlanKind.MOMENT.ordinal && it.momentId != null }
                .groupingBy { it.momentId!! }.eachCount(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsUiState())

    // ── Appearance ──────────────────────────────────────────────────────

    fun setDarkModeOption(option: DarkModeOption) = launch { settingsStore.setDarkModeOption(option) }
    fun setDarkScheduleOn(minutes: Int) = launch { settingsStore.setDarkScheduleOn(minutes) }
    fun setDarkScheduleOff(minutes: Int) = launch { settingsStore.setDarkScheduleOff(minutes) }
    fun setAppFont(font: AppFont) = launch { settingsStore.setAppFont(font) }

    // ── Focus & sounds ──────────────────────────────────────────────────

    fun setDndDuringFocus(enabled: Boolean) = launch { settingsStore.setDndDuringFocus(enabled) }
    fun setTimerChimeOption(option: TimerChimeOption) = launch { settingsStore.setTimerChimeOption(option) }
    fun setTimerChimeVibrate(enabled: Boolean) = launch { settingsStore.setTimerChimeVibrate(enabled) }

    // ── Preferences & data ─────────────────────────────────────────────

    fun setDefaultLandingTab(tab: LandingTab) = launch { settingsStore.setDefaultLandingTab(tab) }
    fun setTrimCompletionHistoryDays(days: Int) = launch { settingsStore.setTrimCompletionHistoryDays(days) }

    // ── Data export / restore ──────────────────────────────────────────

    suspend fun exportData() = repository.exportData()

    /** Row counts for the confirmation dialog, or null if not a valid backup. */
    suspend fun validateBackup(json: String): BackupSummary? = runCatching {
        if (!DataExporter.isMeruBackup(json)) return@runCatching null
        DataExporter.parseJson(json)
    }.getOrNull()?.let {
        BackupSummary(
            habits = it.habits.size,
            completions = it.completions.size,
            sessions = it.sessions.size,
            tasks = it.tasks.size,
            tags = it.tags.size,
            taskLogbook = it.taskCompletions.size,
        )
    }

    /** Applies a destructive full replace; false on parse/DB failure. */
    suspend fun restoreBackup(json: String): Boolean = runCatching {
        if (!DataExporter.isMeruBackup(json)) return@runCatching false
        repository.restoreFromPayload(DataExporter.parseJson(json))
        true
    }.getOrDefault(false)

    // ── Tags (suspend so the screen can surface success/failure feedback) ──

    suspend fun renameTag(id: Long, newName: String): Boolean = repository.renameTag(id, newName)
    suspend fun deleteTagForUndo(id: Long) = repository.deleteTagForUndo(id)
    fun restoreTag(removed: com.chiraglabs.meru.data.RemovedTag) = launch { repository.restoreTag(removed) }
    fun createOrGetTag(name: String, colorKey: String? = null, iconKey: String? = null) =
        launch { repository.createOrGetTag(name, colorKey, iconKey) }
    fun updateTagColor(id: Long, colorKey: String) = launch { repository.updateTagColor(id, colorKey) }
    fun updateTagIcon(id: Long, iconKey: String?) = launch { repository.updateTagIcon(id, iconKey) }

    // ── Your day ───────────────────────────────────────────────────────

    fun saveMoment(moment: MomentEntity) = launch { repository.saveMoment(moment) }
    fun deleteMoment(moment: MomentEntity) = launch { repository.deleteMoment(moment) }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}

class SettingsViewModelFactory(
    private val repository: Repository,
    private val settingsStore: SettingsStore,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        SettingsViewModel(repository, settingsStore) as T
}
