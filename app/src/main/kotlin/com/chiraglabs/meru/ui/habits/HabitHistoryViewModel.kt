package com.chiraglabs.meru.ui.habits

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.chiraglabs.meru.data.CountEventEntity
import com.chiraglabs.meru.data.CountEventSource
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.Schedule
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HabitHistoryUiState(
    val habit: HabitEntity? = null,
    val sessions: List<EffortSessionEntity> = emptyList(),
    val countEvents: List<CountEventEntity> = emptyList(),
    val lifetimeCount: Double = 0.0,
    val totalMinutes: Double = 0.0,
    val steps: List<com.chiraglabs.meru.data.HabitStep> = emptyList(),
    val doneStepsCount: Int = 0,
    val totalStepsCount: Int = 0,
    val routineAnalytics: com.chiraglabs.meru.data.RoutineAnalytics? = null,
    /** Plan, strength, the scored days and this week's numbers. */
    val plan: HabitPlanInfo? = null,
    /** Days with an entry written after the day was over. */
    val loggedLaterDays: Set<Long> = emptySet(),
    /** Today's logged amount (minutes, count or step share). */
    val todayAmount: Double = 0.0,
    /** Anything ever logged (Edit habit asks before changing how it's tracked). */
    val hasHistory: Boolean = false,
    val isLoading: Boolean = false,
)

class HabitHistoryViewModel(
    private val habitId: Long,
    private val repository: Repository,
    private val computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    val state: StateFlow<HabitHistoryUiState> = combine(
        repository.watched.allHabits,
        repository.effortSessionsForHabit(habitId),
        repository.watched.completions,
        repository.countEventsForHabit(habitId),
        combine(repository.watched.planBook, repository.watched.moments) { b, m -> b to m },
    ) { allHabits, sessions, completions, events, bookAndMoments ->
        val (book, moments) = bookAndMoments
        val habit = allHabits.firstOrNull { it.id == habitId }
        val habitCompletions = completions.filter { it.habitId == habitId }
        val today = Schedule.startOfDayMillis(System.currentTimeMillis())

        val totalMinutes = sessions.sumOf { it.minutes }
        val lifetimeTotal = if (events.isNotEmpty()) events.sumOf { it.amount } else habitCompletions.sumOf { it.value }

        val habitSteps = if (habit != null) com.chiraglabs.meru.data.decodeSteps(habit.stepsJson, forDay = today) else emptyList()
        // Indices stay those of the full list (toggles); counts are today's asked steps.
        val askedSteps = habitSteps.filter { it.appliesOn(today) }
        val hasSteps = habitSteps.isNotEmpty()
        val doneSteps = askedSteps.count { it.done }

        val routineAnalytics = if (habit != null && hasSteps) {
            com.chiraglabs.meru.data.SubtaskAnalyticsCalculator.analyze(habit, sessions, today)
        } else null

        val now = System.currentTimeMillis()
        val plan = habit?.let {
            HabitGroups.build(
                habits = listOf(it),
                book = book,
                moments = moments,
                completions = habitCompletions,
                sessions = sessions,
                countEvents = events,
                today = today,
                nowMillis = now,
                titles = allHabits.associate { h -> h.id to h.title },
            )[it.id]
        }

        HabitHistoryUiState(
            plan = plan,
            loggedLaterDays = (habitCompletions.filter { it.loggedLater }.map { it.day } +
                sessions.filter { it.loggedLater }.map { it.day }).toSet(),
            todayAmount = habitCompletions.filter { it.day == today }.sumOf { it.value },
            hasHistory = habitCompletions.isNotEmpty() || events.isNotEmpty(),
            habit = habit,
            sessions = sessions.sortedByDescending { it.startedAt },
            countEvents = events.sortedByDescending { it.createdAt },
            lifetimeCount = lifetimeTotal,
            totalMinutes = totalMinutes,
            steps = habitSteps,
            doneStepsCount = doneSteps,
            totalStepsCount = askedSteps.size,
            routineAnalytics = routineAnalytics,
            isLoading = false,
        )
    }.flowOn(computationDispatcher).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HabitHistoryUiState(isLoading = true),
    )

    /** This habit's tags, for Edit habit. */
    val tagIds: StateFlow<Set<Long>> = repository.watched.habitTagCrossRefs
        .map { refs -> refs.filter { it.habitId == habitId }.map { it.tagId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** The habit page's Resume: back on Today from now; [undoResume] puts the pause back. */
    fun resume() {
        val habit = state.value.habit ?: return
        viewModelScope.launch { repository.resumeHabit(habit.id) }
    }

    suspend fun undoResume(paused: HabitEntity) = repository.undoResume(paused)

    fun toggleStep(index: Int) {
        val habit = state.value.habit ?: return
        viewModelScope.launch {
            repository.toggleStep(habit, index)
        }
    }

    private fun todayMillis() = Schedule.startOfDayMillis(System.currentTimeMillis())

    fun toggleCheckIn() {
        val habit = state.value.habit ?: return
        viewModelScope.launch {
            if (com.chiraglabs.meru.data.hasChecklistFeature(habit.stepsJson) && state.value.steps.isNotEmpty()) {
                repository.toggleAllSteps(habit)
            } else {
                repository.toggleCheckIn(habit, todayMillis())
            }
        }
    }

    /** Adds (or with a negative [value], takes back) effort for today. */
    fun addToday(value: Double) {
        val habit = state.value.habit ?: return
        viewModelScope.launch {
            if (value >= 0) repository.addEffort(habit, todayMillis(), value) else repository.removeEffort(habit, todayMillis(), -value)
        }
    }

    /**
     * Log a correction (HabitDetailCount): a negative [delta] takes back,
     * a positive one adds one that was forgotten; both are kept as corrections.
     */
    fun correctCount(delta: Int) {
        val habit = state.value.habit ?: return
        if (delta == 0) return
        viewModelScope.launch {
            when {
                habit.isAccumulating -> repository.logCountCorrection(habitId, delta.toDouble(), day = todayMillis())
                delta < 0 -> repository.deductCount(habit, todayMillis(), -delta.toDouble())
                else -> repository.addEffort(habit, todayMillis(), delta.toDouble(), source = CountEventSource.CORRECTION)
            }
        }
    }

    /** HabitDetailCheck's "Weekdays only": the step sits out weekends from now on. */
    fun setStepWeekdaysOnly(index: Int, on: Boolean = true) {
        viewModelScope.launch { repository.setStepWeekdaysOnly(habitId, index, on) }
    }

    /** Log time by hand (TimerLog): [minutes] on today or yesterday, started at [startMinute]. */
    fun logTime(minutes: Int, daysAgo: Int, startMinute: Int, note: String) {
        val habit = state.value.habit ?: return
        val day = todayMillis() - daysAgo * 86_400_000L
        viewModelScope.launch { repository.addEffort(habit, day, minutes.toDouble(), note, at = day + startMinute * 60_000L) }
    }

    /** Undo for [logTime]: takes the hand-logged minutes back off that day. */
    fun removeTime(minutes: Int, daysAgo: Int) {
        val habit = state.value.habit ?: return
        val day = todayMillis() - daysAgo * 86_400_000L
        viewModelScope.launch { repository.removeEffort(habit, day, minutes.toDouble()) }
    }

    fun updateSessionNote(sessionId: Long, note: String) {
        viewModelScope.launch {
            repository.addNoteToSession(sessionId, note)
        }
    }

    fun addCountEvent(amount: Double, note: String = "") {
        viewModelScope.launch {
            val today = Schedule.startOfDayMillis(System.currentTimeMillis())
            repository.addCountEvent(
                habitId = habitId,
                amount = amount,
                source = CountEventSource.MANUAL,
                day = today,
                note = note,
            )
        }
    }

    fun logCorrection(delta: Double, note: String = "") {
        viewModelScope.launch {
            val today = Schedule.startOfDayMillis(System.currentTimeMillis())
            repository.logCountCorrection(
                habitId = habitId,
                delta = delta,
                day = today,
                note = note,
            )
        }
    }
}

class HabitHistoryViewModelFactory(
    private val habitId: Long,
    private val repository: Repository,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        HabitHistoryViewModel(habitId, repository) as T
}
