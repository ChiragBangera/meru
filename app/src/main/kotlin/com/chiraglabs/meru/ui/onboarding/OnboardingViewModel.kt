package com.chiraglabs.meru.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.chiraglabs.meru.data.DataExporter
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.settings.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything chosen so far. Nothing is written until Start practicing. */
data class OnboardDraft(
    val picks: List<String> = emptyList(),
    val plans: Map<String, PickPlan> = emptyMap(),
    /** Onboard3's tab: which pick is being set. */
    val current: String? = null,
    val practiceReminders: Boolean = true,
)

class OnboardingViewModel(
    private val repository: Repository,
    private val settings: SettingsStore,
) : ViewModel() {

    /** Habits made with Make your own during onboarding (already saved by the New habit sheet). */
    val own = MutableStateFlow<List<HabitEntity>>(emptyList())

    val draft = MutableStateFlow(OnboardDraft())

    private fun defaultPlan(s: Starter) = PickPlan(minute = s.minute, amount = s.amount)

    fun toggle(id: String) = draft.update { d ->
        when {
            id in d.picks -> d.copy(picks = d.picks - id)
            d.picks.size + own.value.size >= Starters.MAX_PICKS -> d
            else -> d.copy(picks = d.picks + id)
        }
    }

    /** Make your own: the New habit sheet's habit, saved now and shown as a chosen card. */
    fun saveOwn(habit: HabitEntity, tagIds: Set<Long>) {
        viewModelScope.launch {
            val id = repository.saveHabitWithTags(habit, tagIds)
            own.update { it + habit.copy(id = id) }
        }
    }

    /** Opening Onboard3: plans for any new pick, and the first tab. */
    fun startTimes() = draft.update { d ->
        val plans = d.plans.toMutableMap()
        for (id in d.picks) if (id !in plans) Starters.byId(id)?.let { plans[id] = defaultPlan(it) }
        d.copy(plans = plans, current = d.picks.firstOrNull())
    }

    fun pickTab(id: String) = draft.update { it.copy(current = id) }

    fun setMinute(id: String, minute: Int) = draft.update { d ->
        val plan = d.plans[id] ?: return@update d
        d.copy(plans = d.plans + (id to plan.copy(minute = Math.floorMod(minute, 24 * 60))))
    }

    fun stepAmount(id: String, up: Boolean) = draft.update { d ->
        val s = Starters.byId(id) ?: return@update d
        val plan = d.plans[id] ?: return@update d
        val next = (plan.amount + if (up) s.step else -s.step).coerceIn(s.min, s.max)
        d.copy(plans = d.plans + (id to plan.copy(amount = next)))
    }

    fun setPracticeReminders(on: Boolean) = draft.update { it.copy(practiceReminders = on) }

    /** The habits Start practicing will make, ids -(index + 1), then any made with Make your own. */
    fun draftHabits(): List<HabitEntity> {
        return made(System.currentTimeMillis()).mapIndexed { i, h -> h.copy(id = -(i + 1L)) } + own.value
    }

    private fun made(now: Long): List<HabitEntity> {
        val d = draft.value
        return d.picks.mapNotNull { Starters.byId(it) }.mapIndexed { i, s ->
            habitFor(s, d.plans[s.id] ?: defaultPlan(s), d.practiceReminders, sortOrder = i, now = now)
        }
    }

    /** Start practicing: a habit for each pick, and onboarding done. One go, so a kill halfway leaves a fresh install that onboards again. */
    fun finish(onDone: () -> Unit) {
        val habits = made(System.currentTimeMillis())
        viewModelScope.launch {
            habits.forEach { repository.saveHabit(it) }
            settings.setOnboarded(true)
            settings.setWhatsNewSeen(WhatsNew.EDITION)
            onDone()
        }
    }

    /** Restore from a backup on a fresh install: nothing to replace, so no warning. */
    suspend fun restore(json: String): Boolean {
        val ok = runCatching {
            if (!DataExporter.isMeruBackup(json)) return@runCatching false
            repository.restoreFromPayload(DataExporter.parseJson(json))
            true
        }.getOrDefault(false)
        if (ok) {
            settings.setOnboarded(true)
            settings.setWhatsNewSeen(WhatsNew.EDITION)
        }
        return ok
    }

    companion object {
        /**
         * Decides once whether this install onboards: a fresh one does; one
         * updated from a version with habits already in it never does.
         */
        suspend fun needsOnboarding(repository: Repository, settings: SettingsStore): Boolean {
            settings.onboarded.first()?.let { return !it }
            val hasData = repository.allHabits.first().isNotEmpty() || repository.tasks.first().isNotEmpty()
            if (hasData) settings.setOnboarded(true)
            return !hasData
        }
    }
}

class OnboardingViewModelFactory(
    private val repository: Repository,
    private val settings: SettingsStore,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        OnboardingViewModel(repository, settings) as T
}
