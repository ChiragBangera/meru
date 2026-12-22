package com.chiraglabs.meru.plan

import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.calendar.GoogleCalendar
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
import com.chiraglabs.meru.ui.today.devNow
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
import java.time.Instant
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

/** Where the page meets the phone: reads a day fresh each time, and stores and undoes a plan. Keeps nothing of it. */
class PlanDesk(
    private val repo: Repository,
    private val google: GoogleCalendar,
    val hours: PlanHours,
    private val zone: ZoneId? = null,
    private val running: () -> Running?,
    val now: () -> LocalDateTime = { (devNow()?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDateTime() } ?: LocalDateTime.now()) },
) {
    private val here get() = zone ?: ZoneId.systemDefault()

    /** [known]: the scores of all habits, when a screen has them already. */
    suspend fun look(date: LocalDate, known: Map<Long, HabitScore>? = null): DaySeen = withContext(Dispatchers.IO) {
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
        val read = google.read(millis(date), millis(date.plusDays(1)))
        val planning = hours.state.value
        DaySeen(at, PlanThings.of(date, at, habits, scores, book, moments, tasks, read, planning, running(), here), planning, read, habits.associateBy { it.id }, tasks.associateBy { it.id }, book, moments, scores)
    }

    /** The day, looked at again whenever something on it may have changed, and each minute. */
    fun watch(date: () -> LocalDate, more: Flow<Unit>, known: Flow<Map<Long, HabitScore>>? = null): Flow<DaySeen> = merge(
        repo.watched.tasks.map {}, repo.watched.allHabits.map {}, repo.watched.completions.map {}, repo.watched.effortSessions.map {}, repo.watched.planBook.map {},
        google.changes, google.choices.state.map {}, hours.state.map {}, more, known?.map {} ?: flow {},
        flow { while (true) { emit(Unit); delay(60_000 - System.currentTimeMillis() % 60_000) } },
    ).conflate().map { look(date(), known?.first()) }.flowOn(Dispatchers.IO)

    /** Throws when the phone can't store it; then nothing is. */
    suspend fun save(date: LocalDate, placed: List<Placed>, lengths: Map<Long, Int>): SetPlan =
        repo.setPlan(date, placed.map { PlanItem(it.key, it.from, it.minutes) }, lengths, hours.state.value.remind, here)

    suspend fun undo(set: SetPlan): Undone = repo.undoPlan(set)
}
