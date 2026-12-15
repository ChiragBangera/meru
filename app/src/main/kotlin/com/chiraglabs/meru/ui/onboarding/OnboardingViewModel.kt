package com.chiraglabs.meru.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.chiraglabs.meru.data.DataExporter
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.notifications.NotifKind
import com.chiraglabs.meru.notifications.NotifPrefs
import com.chiraglabs.meru.settings.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything chosen so far. Nothing is written until Start practicing. */
data class OnboardDraft(
    val picks: List<String> = emptyList(),
    val plans: Map<String, PickPlan> = emptyMap(),
    /** Moments moved with − / + ("Coffee is usually around 6:45 am"). */
    val momentMinutes: Map<Long, Int> = emptyMap(),
    /** Onboard3's tab: which pick is being set. */
    val current: String? = null,
    val practiceReminders: Boolean = true,
    val eveningPlan: Boolean = true,
)

/** Meet Meru during onboarding: what Start Meru chose, applied when the habits are saved. */
data class MeruChoice(
    val level: com.chiraglabs.meru.meru.MeruLevel,
    val summariesOn: Boolean,
    /** Draft habits by -(index + 1), own habits by their id. */
    val habitNudges: Map<Long, Int>,
)

class OnboardingViewModel(
    private val repository: Repository,
    private val settings: SettingsStore,
    private val notifPrefs: NotifPrefs,
) : ViewModel() {

    val moments: StateFlow<List<MomentEntity>> =
        repository.watched.moments.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Habits made with Make your own during onboarding (already saved by the New habit sheet). */
    val own = MutableStateFlow<List<HabitEntity>>(emptyList())

    val eveningMinute: StateFlow<Int> =
        notifPrefs.eveningMinute.stateIn(viewModelScope, SharingStarted.Eagerly, com.chiraglabs.meru.notifications.EVENING_PLAN_MINUTE)

    val draft = MutableStateFlow(OnboardDraft())

    /** Set by Start Meru on Your pace; null when Meru was left for later. */
    val meru = MutableStateFlow<MeruChoice?>(null)

    fun minuteOf(m: MomentEntity): Int = draft.value.momentMinutes[m.id] ?: m.minuteOfDay

    private fun defaultPlan(s: Starter): PickPlan {
        val ms = moments.value
        val m = ms.firstOrNull { it.name.equals(s.anchor, ignoreCase = true) } ?: ms.firstOrNull()
        return PickPlan(momentId = m?.id ?: 0L, amount = s.amount)
    }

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
        for (id in d.picks) if (id !in plans || moments.value.none { it.id == plans.getValue(id).momentId }) {
            Starters.byId(id)?.let { plans[id] = defaultPlan(it) }
        }
        d.copy(plans = plans, current = d.picks.firstOrNull())
    }

    fun pickTab(id: String) = draft.update { it.copy(current = id) }

    fun setMoment(id: String, momentId: Long) = draft.update { d ->
        val plan = d.plans[id] ?: return@update d
        d.copy(plans = d.plans + (id to plan.copy(momentId = momentId)))
    }

    fun shiftMoment(momentId: Long, minute: Int) = draft.update { d ->
        d.copy(momentMinutes = d.momentMinutes + (momentId to Math.floorMod(minute, 24 * 60)))
    }

    fun stepAmount(id: String, up: Boolean) = draft.update { d ->
        val s = Starters.byId(id) ?: return@update d
        val plan = d.plans[id] ?: return@update d
        val next = (plan.amount + if (up) s.step else -s.step).coerceIn(s.min, s.max)
        d.copy(plans = d.plans + (id to plan.copy(amount = next)))
    }

    fun setPracticeReminders(on: Boolean) = draft.update { it.copy(practiceReminders = on) }
    fun setEveningPlan(on: Boolean) = draft.update { it.copy(eveningPlan = on) }

    /**
     * Start practicing: the moments as moved, a habit per pick planned at its
     * moment, the evening plan switch, and onboarding done. One go, so a kill
     * halfway leaves a fresh install that onboards again.
     */
    /** The habits Start practicing will make, ids -(index + 1), then any made with Make your own. */
    fun draftHabits(): List<HabitEntity> {
        val d = draft.value
        val ms = moments.value
        val now = System.currentTimeMillis()
        val made = d.picks.mapIndexedNotNull { i, id ->
            val s = Starters.byId(id) ?: return@mapIndexedNotNull null
            val plan = d.plans[id] ?: defaultPlan(s)
            val m = ms.firstOrNull { it.id == plan.momentId } ?: return@mapIndexedNotNull null
            habitFor(s, plan, m, minuteOf(m), d.practiceReminders, sortOrder = i, now = now).copy(id = -(i + 1L))
        }
        return made + own.value
    }

    /** [startMeru] runs after the habits are saved, so Meru's first card already has them. */
    fun finish(onDone: () -> Unit, startMeru: (suspend (MeruChoice) -> Unit)? = null) {
        val d = draft.value
        val ms = moments.value
        val choice = meru.value
        viewModelScope.launch {
            for ((id, minute) in d.momentMinutes) {
                val m = ms.firstOrNull { it.id == id } ?: continue
                if (m.minuteOfDay != minute) repository.saveMoment(m.copy(minuteOfDay = minute))
            }
            val now = System.currentTimeMillis()
            d.picks.forEachIndexed { i, id ->
                val s = Starters.byId(id) ?: return@forEachIndexed
                val plan = d.plans[id] ?: defaultPlan(s)
                val m = ms.firstOrNull { it.id == plan.momentId } ?: return@forEachIndexed
                val h = habitFor(s, plan, m, minuteOf(m), d.practiceReminders, sortOrder = i, now = now)
                repository.saveHabit(choice?.habitNudges?.get(-(i + 1L))?.let { h.copy(nudge = it) } ?: h)
            }
            choice?.habitNudges?.filterKeys { it > 0 }?.takeIf { it.isNotEmpty() }?.let { repository.setNudges(it, emptyMap()) }
            notifPrefs.set(NotifKind.EVENING_PLAN, d.eveningPlan)
            settings.setOnboarded(true)
            settings.setWhatsNewSeen(WhatsNew.EDITION)
            if (choice != null) runCatching { startMeru?.invoke(choice) }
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
    private val notifPrefs: NotifPrefs,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        OnboardingViewModel(repository, settings, notifPrefs) as T
}
