package com.chiraglabs.meru.ui.effort

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.CountEventEntity
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.weekStartMillis
import com.chiraglabs.meru.settings.SettingsStore
import com.chiraglabs.meru.ui.today.devNow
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the drift card shows after a choice: which one, and its result line. */
data class DriftChoice(val habitId: Long, val moved: Boolean, val text: String)

/**
 * Effort (board Effort). Everything comes from [EffortModel] over the live
 * tables; the span, the drift choice and the 12/24-hour setting are the only
 * state held here.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EffortViewModel(
    private val repository: Repository,
    private val settingsStore: SettingsStore? = null,
    private val computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val span = MutableStateFlow(EffortSpan.WEEK)
    private val is24 = MutableStateFlow(false)
    private val choice = MutableStateFlow<DriftChoice?>(null)

    /** The drift suggestion as it stood when chosen, so its card stays with the result line. */
    private var chosenDrift: DriftUi? = null

    private val nowFlow: Flow<Long> = flow {
        while (currentCoroutineContext().isActive) {
            val now = devNow() ?: System.currentTimeMillis()
            emit(now)
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }

    private val weekFlow = nowFlow.map { weekStartMillis(it) }.distinctUntilChanged()

    // The model reads the clock for the day, and for Sunday evening (at 6 pm
    // the focus card turns to next week), so only those changes rebuild it.
    private val clockFlow: Flow<Long> = nowFlow.distinctUntilChanged { a, b -> clockKey(a) == clockKey(b) }

    private fun clockKey(now: Long): Long {
        val at = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault())
        val sundayEvening = at.dayOfWeek == java.time.DayOfWeek.SUNDAY && at.hour >= 18
        return Schedule.startOfDayMillis(now) * 2 + if (sundayEvening) 1 else 0
    }

    private data class Focus(val last: String, val now: String, val next: String)

    private val focus: Flow<Focus> = weekFlow.flatMapLatest { week ->
        combine(
            // Mondays found from mid-week, so a clock change can't shift them an hour.
            repository.weeklyFocusFor(weekStartMillis(week - 3L * DAY_MS)),
            repository.weeklyFocusFor(week),
            repository.weeklyFocusFor(weekStartMillis(week + 10L * DAY_MS)),
        ) { last, now, next -> Focus(last, now, next) }
    }

    private val keptThisWeek: Flow<Set<Long>> = combine(weekFlow, settingsStore?.driftKept ?: flowOf(emptySet())) { week, kept ->
        kept.mapNotNull { k -> k.split("@").takeIf { it.size == 2 && it[1] == week.toString() }?.get(0)?.toLongOrNull() }.toSet()
    }

    private data class Data(
        val habits: List<HabitEntity>,
        val completions: List<CompletionEntity>,
        val sessions: List<EffortSessionEntity>,
        val book: PlanBook,
        val moments: List<MomentEntity>,
        val countEvents: List<CountEventEntity>,
    )

    private val data: Flow<Data> = combine(
        combine(repository.watched.allHabits, repository.watched.completions, repository.watched.effortSessions) { h, c, s -> Triple(h, c, s) },
        repository.watched.planBook,
        repository.watched.moments,
        repository.watched.countEvents,
    ) { (h, c, s), b, m, e -> Data(h, c, s, b, m, e) }

    val ui: StateFlow<EffortUi?> = combine(data, clockFlow, span, focus, combine(is24, keptThisWeek) { a, b -> a to b }) { d, now, sp, f, (h24, kept) ->
        val today = Schedule.startOfDayMillis(now)
        val built = EffortModel.build(
            habits = d.habits,
            book = d.book,
            completions = d.completions,
            sessions = d.sessions,
            moments = d.moments,
            today = today,
            nowMillis = now,
            span = sp,
            focusThis = f.now,
            focusLast = f.last,
            focusNext = f.next,
            is24 = h24,
            driftKept = kept,
            countEvents = d.countEvents,
        )
        // A chosen suggestion keeps its card (with the result line) for this visit.
        val held = chosenDrift
        if (held != null && choice.value != null) built.copy(drift = held) else built
    }.flowOn(computationDispatcher).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val selectedSpan: StateFlow<EffortSpan> = span
    val driftChoice: StateFlow<DriftChoice?> = choice

    fun setSpan(value: EffortSpan) {
        span.value = value
    }

    fun setIs24(value: Boolean) {
        is24.value = value
    }

    fun setFocus(weekStart: Long, text: String) {
        viewModelScope.launch { repository.setWeeklyFocusFor(weekStart, text) }
    }

    /** Moves the plan from tomorrow; [onDone] gets the old habit for Undo. */
    fun moveDrift(drift: DriftUi, onDone: (HabitEntity) -> Unit) {
        chosenDrift = drift
        choice.value = DriftChoice(drift.habit.id, moved = true, text = drift.movedText)
        viewModelScope.launch {
            val before = repository.planFromTomorrow(drift.habit, drift.moveMinute)
            onDone(before)
        }
    }

    fun undoMove(before: HabitEntity, onDone: () -> Unit = {}) {
        chosenDrift = null
        choice.value = null
        viewModelScope.launch {
            repository.undoPlanFromTomorrow(before)
            onDone()
        }
    }

    fun keepDrift(drift: DriftUi) {
        chosenDrift = drift
        choice.value = DriftChoice(drift.habit.id, moved = false, text = drift.keptText)
        val store = settingsStore ?: return
        viewModelScope.launch {
            val week = weekStartMillis(devNow() ?: System.currentTimeMillis())
            // Only this week's entries are worth keeping.
            val kept = store.driftKept.first().filter { it.endsWith("@$week") }.toSet()
            store.setDriftKept(kept + "${drift.habit.id}@$week")
        }
    }

    fun restore(habitId: Long) {
        viewModelScope.launch { repository.restoreHabit(habitId) }
    }

    /** Undo of a Restore: back to the archive, its history untouched. */
    suspend fun archiveAgain(habitId: Long) = repository.deleteHabit(habitId)

    private companion object {
        const val DAY_MS = 86_400_000L
    }
}

class EffortViewModelFactory(
    private val repository: Repository,
    private val settingsStore: SettingsStore? = null,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        EffortViewModel(repository, settingsStore) as T
}
