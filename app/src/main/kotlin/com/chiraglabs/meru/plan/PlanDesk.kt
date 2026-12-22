package com.chiraglabs.meru.plan

import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.data.DayPlan
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitScore
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanItem
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.SetPlan
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.Undone
import com.chiraglabs.meru.ui.today.nowHere
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** One day as it was read at [now]: what's free and waiting, and what the page needs to show the rest of it. */
data class DaySeen(
    val now: LocalDateTime,
    val facts: Facts,
    val planning: Planning,
    val read: CalendarRead,
    val habits: Map<Long, HabitEntity>,
    val tasks: Map<Long, TaskEntity>,
    val book: PlanBook,
    val moments: List<MomentEntity>,
    val scores: Map<Long, HabitScore>,
)

/** How "Find another time" ended. */
sealed interface Another {
    /** [title] is at [at] now, and [set] takes it back. */
    data class At(val title: String, val at: Int, val set: SetPlan) : Another
    data class NoRoom(val title: String) : Another
    /** A calendar can't be read, so nothing can be called free. */
    data object Unread : Another
    /** Done, moved or no longer in the way of anything. */
    data object Gone : Another
}

/** Where planning meets the phone: reads a day fresh each time, and stores and undoes a plan. Keeps nothing of it. */
class PlanDesk(
    private val repo: Repository,
    private val google: GoogleCalendar,
    val hours: PlanHours,
    private val zone: ZoneId? = null,
    private val running: () -> Running?,
    val now: () -> LocalDateTime = ::nowHere,
) {
    private val here get() = zone ?: ZoneId.systemDefault()

    /** [known]: the scores of all habits, when a screen has them already. */
    suspend fun look(date: LocalDate, known: Map<Long, HabitScore>? = null): DaySeen = look(listOf(date), known = known).single()

    /** Several days from one look, in their order. Not [counted]: the calendar isn't opened at all. [busy]: stretches they said they're busy. */
    suspend fun look(dates: List<LocalDate>, counted: Boolean = true, busy: List<Busy> = emptyList(), known: Map<Long, HabitScore>? = null): List<DaySeen> = withContext(Dispatchers.IO) {
        val at = now()
        fun millis(d: LocalDate) = d.atStartOfDay(here).toInstant().toEpochMilli()
        val habits = repo.allHabits.first().filter { !it.deleted }
        val book = repo.planBook.first()
        val moments = repo.moments.first()
        val tasks = repo.tasks.first()
        val scores = known?.takeIf { k -> habits.all { it.id in k } } ?: run {
            val done = repo.completions.first().groupBy { it.habitId }
            val sessions = repo.effortSessions.first().groupBy { it.habitId }
            habits.associate { it.id to PlanScore.score(it, book, done[it.id].orEmpty(), sessions[it.id].orEmpty(), millis(at.toLocalDate())) }
        }
        val read = if (counted) google.read(millis(dates.min()), millis(dates.max().plusDays(1))) else CalendarRead(Access.NONE)
        val planning = hours.state.value
        val (habitsById, tasksById, timer) = Triple(habits.associateBy { it.id }, tasks.associateBy { it.id }, running())
        dates.map { DaySeen(at, PlanThings.of(it, at, habits, scores, book, moments, tasks, read, planning, timer, here, busy), planning, read, habitsById, tasksById, book, moments, scores) }
    }

    /** The days from today on that [key] has a time of its own for: a task's one day, or each day a habit was put on. */
    suspend fun days(key: String): List<LocalDate> = withContext(Dispatchers.IO) {
        val today = now().toLocalDate()
        val id = key.substringAfter(':').toLong()
        if (key.startsWith("t:")) listOfNotNull(repo.tasks.first().firstOrNull { it.id == id && !it.done }?.plannedDay?.let(LocalDate::ofEpochDay)).filter { it >= today }
        else repo.planBook.first().let { b -> (0L..AHEAD).map(today::plusDays).filter { b.overrideFor(id, it.atStartOfDay(here).toInstant().toEpochMilli()) != null } }
    }

    /** The day, looked at again whenever something on it may have changed, and each minute. */
    fun watch(date: () -> LocalDate, more: Flow<Unit>, known: Flow<Map<Long, HabitScore>>? = null): Flow<DaySeen> = merge(
        repo.watched.tasks.map {}, repo.watched.allHabits.map {}, repo.watched.completions.map {}, repo.watched.effortSessions.map {}, repo.watched.planBook.map {},
        google.changes, google.choices.state.map {}, hours.state.map {}, more, known?.map {} ?: flow {},
        flow { while (true) { emit(Unit); delay(60_000 - System.currentTimeMillis() % 60_000) } },
    ).conflate().map { look(date(), known?.first()) }.flowOn(Dispatchers.IO)

    /** Throws when the phone can't store it; then nothing is. */
    suspend fun save(date: LocalDate, placed: List<Placed>, lengths: Map<Long, Int>): SetPlan =
        repo.setPlan(date, items(placed), lengths, hours.state.value.remind, here)

    /** All of it in one step. [left]: habits' times that go away, and [untimed]: tasks'. */
    suspend fun save(days: List<Pair<LocalDate, List<Placed>>>, left: List<Pair<Long, LocalDate>>, lengths: Map<Long, Int>, untimed: List<Long> = emptyList()): List<SetPlan> =
        repo.setPlans(days.map { (date, placed) -> DayPlan(date, items(placed)) }, left, lengths, hours.state.value.remind, here, untimed)

    /** The next time on [date] that fits for [key], after a meeting landed on it. Nothing else moves. */
    suspend fun another(date: LocalDate, key: String): Another {
        val facts = look(date).facts
        if (!facts.sure) return Another.Unread
        val thing = facts.things.firstOrNull { it.key == key && it.rank == Rank.SET } ?: return Another.Gone
        val to = PlanDraft(facts.day, facts.things, out = facts.things.mapTo(HashSet()) { it.key } - key).mend().placed.singleOrNull() ?: return Another.NoRoom(thing.title)
        val set = save(date, listOf(to), emptyMap())
        return if (set.items.isEmpty()) Another.Gone else Another.At(thing.title, to.from, set)
    }

    suspend fun undo(set: SetPlan): Undone = repo.undoPlan(set)
    suspend fun undo(sets: List<SetPlan>): Undone = repo.undoPlans(sets)

    private fun items(placed: List<Placed>) = placed.map { PlanItem(it.key, it.from, it.minutes) }

    private companion object {
        /** As far ahead as a planned time is looked for. */
        const val AHEAD = 62L
    }
}
