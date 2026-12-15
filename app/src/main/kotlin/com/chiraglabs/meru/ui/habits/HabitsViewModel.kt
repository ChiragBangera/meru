package com.chiraglabs.meru.ui.habits

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.chiraglabs.meru.data.CountEventEntity
import com.chiraglabs.meru.data.CountEventSource
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.settings.HabitSortMode
import com.chiraglabs.meru.settings.SettingsStore
import com.chiraglabs.meru.timer.DailyGoalStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class HabitRowUi(
    val habit: HabitEntity,
    val doneToday: Boolean,
    val progress: Float,
    val todayEffort: Double,
    val effectiveTarget: Double = habit.target,
    /** True if this habit has any completion or count event recorded. */
    val hasHistory: Boolean,
    val steps: List<com.chiraglabs.meru.data.HabitStep> = emptyList(),
    val tags: List<TagEntity> = emptyList(),
    val lifetimeCount: Double = 0.0,
    val todayCount: Double = 0.0,
    val linkedTag: TagEntity? = null,
    val isAccumulating: Boolean = false,
    val paceStep: Int = com.chiraglabs.meru.data.getHabitPaceStep(habit).toInt(),
)

data class HabitsUiState(
    val rows: List<HabitRowUi>,
    val pausedHabits: List<HabitEntity> = emptyList(),
    val tags: List<TagEntity> = emptyList(),
    val tagUsageCounts: Map<Long, Pair<Int, Int>> = emptyMap(),
    /** Tag ids per habit, active, paused and archived alike (the filter needs all three). */
    val tagIdsByHabit: Map<Long, Set<Long>> = emptyMap(),
    val isLoading: Boolean = false,
)

class HabitsViewModel(
    private val repository: Repository,
    private val settingsStore: SettingsStore? = null,
    private val dailyGoalStore: DailyGoalStore? = null,
    private val computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val filterDraft = MutableStateFlow(HabitFilter())
    private val sortMode = settingsStore?.habitSortMode ?: flowOf(HabitSortMode.MOMENT)

    /** What the list shows: kind, statuses and tags for this visit, the order from settings. */
    val filter: StateFlow<HabitFilter> = combine(filterDraft, sortMode) { f, order -> f.copy(order = order) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HabitFilter())
    private val todayFlow: Flow<Long> = flow {
        while (currentCoroutineContext().isActive) {
            val now = System.currentTimeMillis()
            val today = Schedule.startOfDayMillis(now)
            emit(today)
            val zone = java.time.ZoneId.systemDefault()
            val nextMidnight = java.time.Instant.ofEpochMilli(today)
                .atZone(zone)
                .toLocalDate()
                .plusDays(1)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()
            val delayMs = (nextMidnight - System.currentTimeMillis()).coerceAtLeast(1000L)
            delay(delayMs)
        }
    }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val dailyTargets: Flow<Map<Long, Double>> = todayFlow.flatMapLatest { today ->
        dailyGoalStore?.observeTargetsForDay(today) ?: flowOf(emptyMap())
    }

    val state: StateFlow<HabitsUiState> = combine(
        todayFlow,
        repository.watched.habits,
        repository.watched.pausedHabits,
        repository.watched.allHabits,
        repository.watched.completions,
        repository.watched.tags,
        repository.watched.habitTagCrossRefs,
        repository.watched.taskTagCrossRefs,
        repository.watched.countEvents,
        dailyTargets,
    ) { args: Array<Any?> ->
        val today = args[0] as Long
        @Suppress("UNCHECKED_CAST")
        val habits = args[1] as List<HabitEntity>
        @Suppress("UNCHECKED_CAST")
        val paused = args[2] as List<HabitEntity>
        @Suppress("UNCHECKED_CAST")
        val allHabits = args[3] as List<HabitEntity>
        @Suppress("UNCHECKED_CAST")
        val completions = args[4] as List<com.chiraglabs.meru.data.CompletionEntity>
        @Suppress("UNCHECKED_CAST")
        val allTags = args[5] as List<TagEntity>
        @Suppress("UNCHECKED_CAST")
        val habitTagRefs = args[6] as List<com.chiraglabs.meru.data.HabitTagCrossRef>
        @Suppress("UNCHECKED_CAST")
        val taskTagRefs = args[7] as List<com.chiraglabs.meru.data.TaskTagCrossRef>
        @Suppress("UNCHECKED_CAST")
        val allCountEvents = args[8] as List<CountEventEntity>
        @Suppress("UNCHECKED_CAST")
        val dailyTargetsMap = args[9] as Map<Long, Double>
        val habitToTagIds = habitTagRefs.groupBy({ it.habitId }, { it.tagId })
        val habitCountsByTag = habitTagRefs.groupingBy { it.tagId }.eachCount()
        val taskCountsByTag = taskTagRefs.groupingBy { it.tagId }.eachCount()
        val tagUsageCounts = allTags.associate { tag ->
            tag.id to Pair(habitCountsByTag[tag.id] ?: 0, taskCountsByTag[tag.id] ?: 0)
        }

        val sortedRows = com.chiraglabs.meru.data.DayRows.build(
            today = today,
            habits = habits,
            completions = completions,
            countEvents = allCountEvents,
            dailyTargets = dailyTargetsMap,
            tags = allTags,
            habitTagRefs = habitTagRefs,
        )

        HabitsUiState(
            rows = sortedRows,
            pausedHabits = paused,
            tags = allTags,
            tagUsageCounts = tagUsageCounts,
            tagIdsByHabit = habitToTagIds.mapValues { it.value.toSet() },
            isLoading = false,
        )
    }.flowOn(computationDispatcher).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HabitsUiState(rows = emptyList(), isLoading = true),
    )

    /** Ticks each minute so the "now" dial follows the clock. */
    private val minuteFlow: Flow<Long> = flow {
        while (currentCoroutineContext().isActive) {
            val now = System.currentTimeMillis()
            emit(now)
            delay(60_000L - now % 60_000L)
        }
    }

    /**
     * Plan, strength and this week's numbers for every habit, by id (Habits
     * list rows). Scoring every habit's history runs when the data or the day
     * changes; each minute only re-checks which dials read NOW.
     */
    private val scoredPlans: Flow<Map<Long, HabitPlanInfo>> = combine(
        todayFlow,
        repository.watched.allHabits,
        repository.watched.completions,
        repository.watched.effortSessions,
        repository.watched.countEvents,
        repository.watched.planBook,
        repository.watched.moments,
    ) { args: Array<Any?> ->
        @Suppress("UNCHECKED_CAST")
        HabitGroups.build(
            habits = args[1] as List<HabitEntity>,
            book = args[5] as com.chiraglabs.meru.data.PlanBook,
            moments = args[6] as List<com.chiraglabs.meru.data.MomentEntity>,
            completions = args[2] as List<com.chiraglabs.meru.data.CompletionEntity>,
            sessions = args[3] as List<com.chiraglabs.meru.data.EffortSessionEntity>,
            countEvents = args[4] as List<CountEventEntity>,
            today = args[0] as Long,
            nowMillis = System.currentTimeMillis(),
        )
    }.flowOn(computationDispatcher)

    val plans: StateFlow<Map<Long, HabitPlanInfo>> = combine(scoredPlans, minuteFlow) { scored, now ->
        val at = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault())
        HabitGroups.atMinute(scored, at.hour * 60 + at.minute)
    }.flowOn(computationDispatcher).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val moments: StateFlow<List<com.chiraglabs.meru.data.MomentEntity>> =
        repository.watched.moments.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Archived habits, for the fold under the list. */
    val archived: StateFlow<List<HabitEntity>> = repository.watched.allHabits.map { all -> all.filter { it.deleted } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun restoreHabit(habit: HabitEntity) {
        viewModelScope.launch { repository.restoreHabit(habit.id) }
    }

    /** The list's type chips and the sheet's TRACKING row. */
    fun setKind(kind: TypeChip) {
        filterDraft.value = filterDraft.value.copy(kind = kind)
    }

    fun applyFilter(f: HabitFilter) {
        filterDraft.value = f.copy(order = HabitSortMode.MOMENT)
        setSortMode(f.order)
    }

    fun createTag(name: String, colorKey: String? = null, icon: String? = null, onCreated: ((TagEntity) -> Unit)? = null) {
        viewModelScope.launch {
            val tag = repository.createOrGetTag(name, colorKey, icon)
            onCreated?.invoke(tag)
        }
    }

    fun addCountEvent(
        habit: HabitEntity,
        amount: Double = 1.0,
        source: CountEventSource = CountEventSource.MANUAL,
        note: String = "",
    ) {
        viewModelScope.launch {
            repository.addCountEvent(
                habitId = habit.id,
                amount = amount,
                source = source,
                day = Schedule.startOfDayMillis(System.currentTimeMillis()),
                note = note,
            )
        }
    }

    fun logCountCorrection(habit: HabitEntity, delta: Double, note: String = "") {
        viewModelScope.launch {
            repository.logCountCorrection(
                habitId = habit.id,
                delta = delta,
                day = Schedule.startOfDayMillis(System.currentTimeMillis()),
                note = note,
            )
        }
    }

    fun setSortMode(mode: HabitSortMode) {
        viewModelScope.launch {
            settingsStore?.setHabitSortMode(mode)
        }
    }

    fun pauseHabit(habit: HabitEntity, resumeAt: Long? = null, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.pauseHabit(habit.id, resumeAt)
            onDone()
        }
    }

    fun undoPause(habit: HabitEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.undoPause(habit.id)
            onDone()
        }
    }

    fun resumeHabit(habit: HabitEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.resumeHabit(habit.id)
            onDone()
        }
    }

    /** Undo for Resume: the pause as it was, [paused] being the habit before resuming. */
    fun undoResume(paused: HabitEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.undoResume(paused)
            onDone()
        }
    }

    fun toggleCheckIn(habit: HabitEntity) {
        viewModelScope.launch {
            repository.toggleCheckIn(
                habit,
                Schedule.startOfDayMillis(System.currentTimeMillis()),
            )
        }
    }

    /** Logs [value] of effort for an effort-tracked habit today. */
    fun checkIn(habit: HabitEntity, value: Double) {
        viewModelScope.launch {
            repository.addEffort(
                habit,
                Schedule.startOfDayMillis(System.currentTimeMillis()),
                value,
            )
        }
    }

    /** Decrements [value] of effort for an effort-tracked habit today. */
    fun decrementCheckIn(habit: HabitEntity, value: Double = 1.0) {
        viewModelScope.launch {
            repository.removeEffort(
                habit,
                Schedule.startOfDayMillis(System.currentTimeMillis()),
                value,
            )
        }
    }

    /** "Reset today": retracts today's completion and its hand-logged effort. */
    fun resetToday(habit: HabitEntity) {
        viewModelScope.launch {
            repository.resetDay(
                habit,
                Schedule.startOfDayMillis(System.currentTimeMillis()),
            )
        }
    }

    suspend fun delete(habit: HabitEntity) {
        repository.deleteHabit(habit.id)
    }

    suspend fun deleteForever(habit: HabitEntity) {
        repository.hardDeleteHabit(habit.id)
    }

    // ── UI-safe write launches ────────────────────────────────────────────
    // These run in viewModelScope, not a composition scope: a rotation or
    // navigating away mid-save can no longer cancel the transaction.

    fun saveHabitWithTags(habit: HabitEntity, tagIds: Set<Long>, onSaved: () -> Unit) {
        viewModelScope.launch {
            repository.saveHabitWithTags(habit, tagIds)
            onSaved()
        }
    }

    fun delete(habit: HabitEntity, onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.deleteHabit(habit.id)
            onDeleted()
        }
    }

    fun deleteForever(habit: HabitEntity, onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.hardDeleteHabit(habit.id)
            onDeleted()
        }
    }

    fun toggleStep(habit: HabitEntity, index: Int) {
        viewModelScope.launch { repository.toggleStep(habit, index) }
    }

    fun toggleAllSteps(habit: HabitEntity) {
        viewModelScope.launch { repository.toggleAllSteps(habit) }
    }

}

class HabitsViewModelFactory(
    private val repository: Repository,
    private val settingsStore: SettingsStore? = null,
    private val dailyGoalStore: DailyGoalStore? = null,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        HabitsViewModel(repository, settingsStore, dailyGoalStore) as T
}
