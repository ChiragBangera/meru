package com.chiraglabs.meru.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the effort log's append-only contract.
 *
 * The practice record is the app's north star ("the effort the user puts is
 * the reward"): removing a completion may retract the auto-written CHECKIN
 * marker session, but timer and manual sessions are real effort and must
 * always survive.
 */
class RepositoryEffortLogTest {

    private val day = 86_400_000L * 20_000

    // ── Fakes ────────────────────────────────────────────────────────

    private class FakeTaskDao : TaskDao {
        val tasks = linkedMapOf<Long, TaskEntity>()
        private var nextId = 1L

        override fun observeAll(): Flow<List<TaskEntity>> = flow { emit(tasks.values.toList()) }
        override suspend fun getById(id: Long): TaskEntity? = tasks[id]
        override suspend fun upsert(task: TaskEntity) {
            val id = if (task.id == 0L) nextId++ else task.id
            tasks[id] = task.copy(id = id)
        }
        override suspend fun insertNew(task: TaskEntity): Long {
            val id = nextId++
            tasks[id] = task.copy(id = id)
            return id
        }
        override suspend fun setDone(id: Long, done: Boolean, now: Long) {
            tasks[id]?.let { tasks[id] = it.copy(done = done, completedAt = if (done) now else null, updatedAt = now) }
        }
        override suspend fun deleteById(id: Long) { tasks.remove(id) }
        override suspend fun deleteByIds(ids: List<Long>) { ids.forEach { tasks.remove(it) } }
        override suspend fun setDoneMultiple(ids: List<Long>, done: Boolean, now: Long) {
            ids.forEach { setDone(it, done, now) }
        }
        override suspend fun setStageMultiple(ids: List<Long>, stage: Int, now: Long) = Unit
        override suspend fun clearStage(stage: Int) = Unit
        override suspend fun setNudge(ids: List<Long>, nudge: Int) = Unit
        override suspend fun setDueDateMultiple(ids: List<Long>, dueAt: Long?, allDay: Boolean, now: Long) {
            ids.forEach { id ->
                tasks[id]?.let { tasks[id] = it.copy(dueAt = dueAt, allDay = allDay, updatedAt = now) }
            }
        }
        override suspend fun clearAll() { tasks.clear(); nextId = 1L }
        override suspend fun insertAll(newTasks: List<TaskEntity>) {
            newTasks.forEach { t -> val id = if (t.id == 0L) nextId++ else t.id; tasks[id] = t.copy(id = id) }
        }
    }

    private class FakeHabitDao : HabitDao {
        val habits = linkedMapOf<Long, HabitEntity>()
        val completions = mutableListOf<CompletionEntity>()
        private var nextHabitId = 1L
        private var nextCompletionId = 1L

        override fun observeAll(): Flow<List<HabitEntity>> =
            flow { emit(habits.values.filter { !it.deleted && it.pausedAt == null }.toList()) }
        override fun observePaused(): Flow<List<HabitEntity>> =
            flow { emit(habits.values.filter { it.pausedAt != null }.toList()) }
        override fun observeAllIncludingDeleted(): Flow<List<HabitEntity>> =
            flow { emit(habits.values.toList()) }
        override suspend fun getById(id: Long): HabitEntity? = habits[id]
        override suspend fun setLiveAction(id: Long, action: String?) { habits[id]?.let { upsert(it.copy(liveAction = action)) } }
        override suspend fun upsert(habit: HabitEntity) {
            val id = if (habit.id == 0L) nextHabitId++ else habit.id
            habits[id] = habit.copy(id = id)
        }
        override suspend fun insertNew(habit: HabitEntity): Long {
            val id = nextHabitId++
            habits[id] = habit.copy(id = id)
            return id
        }
        override suspend fun softDelete(id: Long) { habits[id]?.let { habits[id] = it.copy(deleted = true) } }
        override suspend fun restore(id: Long) { habits[id]?.let { habits[id] = it.copy(deleted = false) } }
        override suspend fun setNudge(ids: List<Long>, nudge: Int) { ids.forEach { id -> habits[id]?.let { habits[id] = it.copy(nudge = nudge) } } }
        override suspend fun pause(id: Long, at: Long, resumeAt: Long?) { habits[id]?.let { habits[id] = it.copy(pausedAt = at, resumeAt = resumeAt) } }
        override suspend fun resume(id: Long) { habits[id]?.let { habits[id] = it.copy(pausedAt = null, resumeAt = null) } }
        override suspend fun dueToResume(now: Long) = habits.values.filter { !it.deleted && it.pausedAt != null && (it.resumeAt ?: Long.MAX_VALUE) <= now }
        override suspend fun deleteById(id: Long) { habits.remove(id) }
        override fun observeAllCompletions(): Flow<List<CompletionEntity>> = flow { emit(completions.toList()) }
        override suspend fun insertCompletion(completion: CompletionEntity): Long {
            if (completions.any { it.habitId == completion.habitId && it.day == completion.day }) {
                return -1L
            }
            val id = nextCompletionId++
            completions += completion.copy(id = id)
            return id
        }
        override suspend fun upsertCompletion(completion: CompletionEntity) {
            val idx = completions.indexOfFirst { it.habitId == completion.habitId && it.day == completion.day }
            if (idx >= 0) completions[idx] = completion.copy(id = completions[idx].id)
            else completions += completion.copy(id = nextCompletionId++)
        }
        override suspend fun completionForDay(habitId: Long, day: Long): CompletionEntity? =
            completions.filter { it.habitId == habitId && it.day == day }.maxByOrNull { it.id }
        override suspend fun deleteForDay(habitId: Long, day: Long) {
            completions.removeAll { it.habitId == habitId && it.day == day }
        }
        override suspend fun getAll(): List<HabitEntity> = habits.values.toList()
        override suspend fun deleteCompletionsForHabit(habitId: Long) {
            completions.removeAll { it.habitId == habitId }
        }
        override suspend fun clearAll() { habits.clear(); nextHabitId = 1L }
        override suspend fun insertAll(newHabits: List<HabitEntity>) {
            newHabits.forEach { h -> val id = if (h.id == 0L) nextHabitId++ else h.id; habits[id] = h.copy(id = id) }
        }
        override suspend fun clearAllCompletions() { completions.clear(); nextCompletionId = 1L }
        override suspend fun insertAllCompletions(newCompletions: List<CompletionEntity>) {
            newCompletions.forEach { c -> completions.removeAll { it.id == c.id }; completions += c }
        }
    }

    private class FakeEffortSessionDao : EffortSessionDao {
        val sessions = mutableListOf<EffortSessionEntity>()
        private var nextId = 1L
        override suspend fun anySince(habitId: Long, day: Long, from: Long): Boolean =
            sessions.any { it.habitId == habitId && it.day == day && it.startedAt >= from }

        override fun observeAll(): Flow<List<EffortSessionEntity>> = flow { emit(sessions.toList()) }
        override fun observeByHabit(habitId: Long): Flow<List<EffortSessionEntity>> =
            flow { emit(sessions.filter { it.habitId == habitId }) }
        override suspend fun insert(session: EffortSessionEntity): Long {
            val id = nextId++
            sessions += session.copy(id = id)
            return id
        }
        override suspend fun retimeCheck(id: Long, at: Long) {
            val idx = sessions.indexOfFirst { it.id == id }
            if (idx >= 0) sessions[idx] = sessions[idx].copy(startedAt = at, endedAt = at)
        }
        override suspend fun updateNote(id: Long, note: String) {
            val idx = sessions.indexOfFirst { it.id == id }
            if (idx >= 0) sessions[idx] = sessions[idx].copy(note = note)
        }
        override suspend fun sanitizeNonMinutesSessions() = Unit
        override suspend fun deleteForDayAndSource(habitId: Long, day: Long, source: Int) {
            sessions.removeAll { it.habitId == habitId && it.day == day && it.source == source }
        }
        override suspend fun deleteForDaySourceAndNote(habitId: Long, day: Long, source: Int, note: String) {
            sessions.removeAll { it.habitId == habitId && it.day == day && it.source == source && it.note == note }
        }
        override suspend fun deleteSessionsForHabit(habitId: Long) {
            sessions.removeAll { it.habitId == habitId }
        }
        override suspend fun deleteAt(habitId: Long, startedAt: Long) {
            sessions.removeAll { it.habitId == habitId && it.startedAt == startedAt }
        }
        override suspend fun getById(id: Long): EffortSessionEntity? =
            sessions.firstOrNull { it.id == id }
        override suspend fun getSessionsForDayAndSource(habitId: Long, day: Long, source: Int): List<EffortSessionEntity> =
            sessions.filter { it.habitId == habitId && it.day == day && it.source == source }
                .sortedWith(compareByDescending<EffortSessionEntity> { it.startedAt }.thenByDescending { it.id })
        override suspend fun deleteById(id: Long) {
            sessions.removeAll { it.id == id }
        }
        override suspend fun updateMinutes(id: Long, minutes: Double) {
            val idx = sessions.indexOfFirst { it.id == id }
            if (idx >= 0) sessions[idx] = sessions[idx].copy(minutes = minutes)
        }
        override suspend fun clearAll() { sessions.clear(); nextId = 1L }
        override suspend fun insertAll(newSessions: List<EffortSessionEntity>) {
            newSessions.forEach { s -> sessions.removeAll { it.id == s.id }; sessions += s }
        }
    }

    private class Fixture {
        val taskDao = FakeTaskDao()
        val habitDao = FakeHabitDao()
        val effortDao = FakeEffortSessionDao()
        val tagDao = FakeTagDao()
        val countEventDao = FakeCountEventDao()
        val repo = Repository(taskDao, habitDao, effortDao, tagDao, countEventDao)
    }

    // ── Builders ─────────────────────────────────────────────────────

    private fun habit(
        id: Long = 1L,
        title: String = "Meditation",
        trackingMode: Int = TrackingMode.DONE.ordinal,
        target: Double = 1.0,
        steps: List<String> = emptyList(),
        stepsJson: String? = null,
    ) = HabitEntity(
        id = id,
        title = title,
        trackingMode = trackingMode,
        target = target,
        stepsJson = stepsJson ?: encodeSteps(steps.map { HabitStep(it) }),
    )

    private suspend fun Fixture.logTimerSession(h: HabitEntity, minutes: Double) {
        val started = day + 3_600_000L
        repo.completeTimerSession(
            habitId = h.id,
            title = h.title,
            icon = h.icon,
            day = day,
            startedAt = started,
            endedAt = started + (minutes * 60_000.0).toLong(),
        )
    }

    // ── Un-checking must not erase unrelated effort ──────────────────

    @Test
    fun `unchecking a check-in preserves the day's timer sessions`() = runTest {
        val f = Fixture()
        val h = habit()
        f.repo.saveHabit(h)
        assertTrue(f.repo.toggleCheckIn(h, day))
        f.logTimerSession(h, minutes = 40.0)
        assertEquals(2, f.effortDao.sessions.size)

        assertFalse(f.repo.toggleCheckIn(h, day))

        assertNull(f.habitDao.completionForDay(h.id, day))
        assertEquals(listOf(EffortSource.TIMER), f.effortDao.sessions.map { EffortSource.entries[it.source] })
        assertEquals(40.0, f.effortDao.sessions.single().minutes, 0.001)
    }

    @Test
    fun `unchecking a check-in preserves the day's manual logs`() = runTest {
        val f = Fixture()
        val h = habit(title = "Hydration", trackingMode = TrackingMode.COUNT.ordinal, target = 8.0)
        f.repo.saveHabit(h)
        f.repo.addEffort(h, day, 3.0)
        assertTrue(f.repo.toggleCheckIn(h, day))

        assertFalse(f.repo.toggleCheckIn(h, day))

        assertEquals(listOf(EffortSource.MANUAL), f.effortDao.sessions.map { EffortSource.entries[it.source] })
    }

    @Test
    fun `checking in a partially progressed day tops up to full instead of erasing progress`() = runTest {
        val f = Fixture()
        val h = habit(title = "Hydration", trackingMode = TrackingMode.COUNT.ordinal, target = 8.0)
        f.repo.saveHabit(h)
        f.repo.addEffort(h, day, 3.0)

        assertTrue(f.repo.toggleCheckIn(h, day))

        assertEquals(8.0, f.habitDao.completionForDay(h.id, day)!!.value, 0.001)
        assertEquals(1, sessionsOfSource(f, EffortSource.MANUAL).size)
        assertEquals(0, sessionsOfSource(f, EffortSource.CHECKIN).size)
    }

    @Test
    fun `unchecking a partially progressed day first removes only the topped-up remainder`() = runTest {
        val f = Fixture()
        val h = habit(title = "Hydration", trackingMode = TrackingMode.COUNT.ordinal, target = 8.0)
        f.repo.saveHabit(h)
        f.repo.addEffort(h, day, 3.0)
        f.repo.toggleCheckIn(h, day)

        assertFalse(f.repo.toggleCheckIn(h, day))

        assertNull(f.habitDao.completionForDay(h.id, day))
        assertEquals(listOf(EffortSource.MANUAL), f.effortDao.sessions.map { EffortSource.entries[it.source] })
    }

    @Test
    fun `removeCheckIn deletes only the check-in marker session`() = runTest {
        val f = Fixture()
        val h = habit()
        f.repo.saveHabit(h)
        f.repo.completeCheckIn(h, day)
        f.logTimerSession(h, minutes = 12.0)

        f.repo.removeCheckIn(h, day)

        assertNull(f.habitDao.completionForDay(h.id, day))
        assertEquals(1, f.effortDao.sessions.size)
        assertEquals(EffortSource.TIMER, EffortSource.entries[f.effortDao.sessions.single().source])
    }

    @Test
    fun `deducting minutes retracts hand-logged minutes from the practice record`() = runTest {
        val f = Fixture()
        val h = habit(trackingMode = TrackingMode.MINUTES.ordinal, target = 30.0)
        f.repo.saveHabit(h)
        f.repo.addEffort(h, day, 10.0)
        f.repo.addEffort(h, day, 20.0)

        f.repo.removeEffort(h, day, 30.0)

        assertNull(f.habitDao.completionForDay(h.id, day))
        assertTrue(sessionsOfSource(f, EffortSource.MANUAL).isEmpty())
    }

    @Test
    fun `partial minute deduction trims the newest manual session and spares timer time`() = runTest {
        val f = Fixture()
        val h = habit(trackingMode = TrackingMode.MINUTES.ordinal, target = 60.0)
        f.repo.saveHabit(h)
        f.logTimerSession(h, minutes = 25.0)
        f.repo.addEffort(h, day, 10.0)
        f.repo.addEffort(h, day, 20.0)

        f.repo.removeEffort(h, day, 25.0)

        assertEquals(30.0, f.habitDao.completionForDay(h.id, day)!!.value, 0.001)
        // 25 retracted from manual logs only: the 20 goes, the 10 becomes 5.
        assertEquals(listOf(5.0), sessionsOfSource(f, EffortSource.MANUAL).map { it.minutes })
        assertEquals(25.0, sessionsOfSource(f, EffortSource.TIMER).single().minutes, 0.001)
        // Habits card and Effort page now agree on the day's total.
        assertEquals(30.0, f.effortDao.sessions.sumOf { it.minutes }, 0.001)
    }

    @Test
    fun `resetDay clears a counter's day on both the card and the effort record`() = runTest {
        val f = Fixture()
        val h = habit(title = "Pushups", trackingMode = TrackingMode.COUNT.ordinal, target = 50.0)
        f.repo.saveHabit(h)
        f.repo.addEffort(h, day, 20.0)
        f.repo.addEffort(h, day, 10.0)

        f.repo.resetDay(h, day)

        assertNull(f.habitDao.completionForDay(h.id, day))
        assertTrue(f.effortDao.sessions.isEmpty())
        assertTrue(f.countEventDao.getEventsForHabit(h.id).isEmpty())
    }

    @Test
    fun `resetDay keeps measured timer sessions`() = runTest {
        val f = Fixture()
        val h = habit(trackingMode = TrackingMode.MINUTES.ordinal, target = 30.0)
        f.repo.saveHabit(h)
        f.logTimerSession(h, minutes = 15.0)
        f.repo.addEffort(h, day, 10.0)

        f.repo.resetDay(h, day)

        assertNull(f.habitDao.completionForDay(h.id, day))
        assertEquals(listOf(EffortSource.TIMER), f.effortDao.sessions.map { EffortSource.entries[it.source] })
    }

    // ── Complete-only semantics ──────────────────────────────────────

    @Test
    fun `completeCheckIn is idempotent and never un-completes`() = runTest {
        val f = Fixture()
        val h = habit()
        f.repo.saveHabit(h)

        f.repo.completeCheckIn(h, day)
        f.repo.completeCheckIn(h, day)

        assertNotNull(f.habitDao.completionForDay(h.id, day))
        assertEquals(1, sessionsOfSource(f, EffortSource.CHECKIN).size)
    }

    @Test
    fun `toggleCheckIn round-trip restores completion via completeCheckIn`() = runTest {
        val f = Fixture()
        val h = habit(target = 1.0)
        f.repo.saveHabit(h)

        assertTrue(f.repo.toggleCheckIn(h, day))
        assertFalse(f.repo.toggleCheckIn(h, day))
        f.repo.completeCheckIn(h, day)

        assertNotNull(f.habitDao.completionForDay(h.id, day))
        assertEquals(maxOf(h.target, 1.0), f.habitDao.completionForDay(h.id, day)!!.value, 0.001)
    }

    @Test
    fun `completeCheckIn writes full target value`() = runTest {
        val f = Fixture()
        val h = habit(trackingMode = TrackingMode.COUNT.ordinal, target = 8.0)
        f.repo.saveHabit(h)

        f.repo.completeCheckIn(h, day)

        assertNotNull(f.habitDao.completionForDay(h.id, day))
        assertEquals(8.0, f.habitDao.completionForDay(h.id, day)!!.value, 0.001)
    }

    // ── Step completion value bug ────────────────────────────────────

    @Test
    fun `completing all steps writes full target value not hardcoded one`() = runTest {
        val f = Fixture()
        val h = habit(trackingMode = TrackingMode.COUNT.ordinal, target = 5.0, steps = listOf("Warm-up", "Practice"))
        f.repo.saveHabit(h)

        f.repo.toggleStep(h, index = 0, day = day)
        f.repo.toggleStep(h, index = 1, day = day)

        assertEquals(5.0, f.habitDao.completionForDay(h.id, day)!!.value, 0.001)
        assertEquals(2, sessionsOfSource(f, EffortSource.CHECKIN).size)
    }

    @Test
    fun `untoggling a step retracts that step marker but keeps remaining steps and timer sessions`() = runTest {
        val f = Fixture()
        val h = habit(steps = listOf("Warm-up", "Practice"))
        f.repo.saveHabit(h)
        f.repo.toggleStep(h, index = 0, day = day)
        f.repo.toggleStep(h, index = 1, day = day)
        f.logTimerSession(h, minutes = 9.0)

        // Untoggle step 1; step 0 remains done
        f.repo.toggleStep(h, index = 1, day = day)

        assertNotNull(f.habitDao.completionForDay(h.id, day))
        assertEquals(0.5, f.habitDao.completionForDay(h.id, day)!!.value, 0.001)
        val sessions = f.effortDao.sessions
        assertEquals(2, sessions.size) // 1 CHECKIN (Warm-up) + 1 TIMER
        assertTrue(sessions.any { it.source == EffortSource.CHECKIN.ordinal && it.note == "Step: Warm-up" })
        assertTrue(sessions.any { it.source == EffortSource.TIMER.ordinal })

        // Untoggle step 0 as well -> now 0 steps done
        f.repo.toggleStep(h, index = 0, day = day)
        assertNull(f.habitDao.completionForDay(h.id, day))
        assertEquals(listOf(EffortSource.TIMER), f.effortDao.sessions.map { EffortSource.entries[it.source] })
    }

    @Test
    fun `unticking every step keeps timer sessions`() = runTest {
        val f = Fixture()
        val h = habit(steps = listOf("Warm-up"))
        f.repo.saveHabit(h)
        f.repo.toggleAllSteps(h, day = day)
        f.logTimerSession(h, minutes = 6.0)

        f.repo.toggleAllSteps(h, day = day)

        assertNull(f.habitDao.completionForDay(h.id, day))
        assertEquals(listOf(EffortSource.TIMER), f.effortDao.sessions.map { EffortSource.entries[it.source] })
    }

    @Test
    fun `undoing a timer keeps a check-off that was already there`() = runTest {
        val f = Fixture()
        val h = habit()
        f.repo.saveHabit(h)
        assertTrue(f.repo.toggleCheckIn(h, day))
        f.logTimerSession(h, minutes = 10.0)
        val timer = f.effortDao.sessions.single { it.source == EffortSource.TIMER.ordinal }

        f.repo.undoTimerSession(timer.id)

        assertNotNull("the earlier check-in stays", f.habitDao.completionForDay(h.id, day))
        assertEquals(listOf(EffortSource.CHECKIN), f.effortDao.sessions.map { EffortSource.entries[it.source] })
    }

    @Test
    fun `undoing a timer that completed the habit removes the completion`() = runTest {
        val f = Fixture()
        val h = habit()
        f.repo.saveHabit(h)
        f.logTimerSession(h, minutes = 10.0)
        val timer = f.effortDao.sessions.single()
        assertNotNull(f.habitDao.completionForDay(h.id, day))

        f.repo.undoTimerSession(timer.id)

        assertNull(f.habitDao.completionForDay(h.id, day))
        assertTrue(f.effortDao.sessions.isEmpty())
    }

    // ── Hard delete still removes everything ─────────────────────────

    @Test
    fun `hardDeleteHabit removes completions and every session including foreign sources`() = runTest {
        val f = Fixture()
        val h = habit()
        f.repo.saveHabit(h)
        f.repo.completeCheckIn(h, day)
        f.logTimerSession(h, minutes = 15.0)

        f.repo.hardDeleteHabit(h.id)

        assertTrue(f.habitDao.habits.isEmpty())
        assertTrue(f.habitDao.completions.isEmpty())
        assertTrue(f.effortDao.sessions.isEmpty())
    }

    // ── Accumulating habits in the practice record ───────────────────

    @Test
    fun `accumulating taps write a zero-minute manual session so effort pages see them`() = runTest {
        val f = Fixture()
        f.habitDao.upsert(
            habit(id = 7L, title = "Problems", trackingMode = TrackingMode.COUNT.ordinal)
                .copy(countBehavior = CountBehavior.ACCUMULATING.ordinal),
        )

        f.repo.addCountEvent(habitId = 7L, amount = 1.0, day = day)

        val sessions = f.effortDao.observeAll().first()
        assertEquals("one logged rep = one practice-record row", 1, sessions.size)
        val s = sessions.single()
        assertEquals(day, s.day)
        assertEquals(0.0, s.minutes, 0.001)
        assertEquals(EffortSource.MANUAL.ordinal, s.source)
        assertEquals("Problems", s.habitTitle)
    }

    @Test
    fun `count corrections are bookkeeping and never write effort sessions`() = runTest {
        val f = Fixture()
        f.habitDao.upsert(
            habit(id = 7L, title = "Problems", trackingMode = TrackingMode.COUNT.ordinal)
                .copy(countBehavior = CountBehavior.ACCUMULATING.ordinal),
        )
        f.repo.addCountEvent(habitId = 7L, amount = 2.0, day = day)
        f.repo.logCountCorrection(7L, -1.0)

        assertTrue(f.countEventDao.events.sumOf { it.amount } == 1.0)
        assertEquals("corrections must not pollute the practice record", 1, f.effortDao.sessions.size)
    }

    @Test
    fun `toggleStep writes discrete step effort session and proportional completion`() = runTest {
        val f = Fixture()
        val steps = listOf(HabitStep(title = "Warmup"), HabitStep(title = "Pushups"), HabitStep(title = "Cooldown"))
        val habitWithSteps = habit(id = 10L, title = "Workout", stepsJson = encodeSteps(steps))
        f.habitDao.upsert(habitWithSteps)

        // Toggle first step
        f.repo.toggleStep(habitWithSteps, 0, day)

        val sessions = f.effortDao.observeAll().first()
        assertEquals("one completed step = one practice-record row", 1, sessions.size)
        val s1 = sessions.single()
        assertEquals(day, s1.day)
        assertEquals("Step: Warmup", s1.note)
        assertEquals(EffortSource.CHECKIN.ordinal, s1.source)

        // Proportional completion
        val comp = f.habitDao.completionForDay(10L, day)
        assertNotNull("proportional completion should be recorded", comp)
        assertEquals(1.0 / 3.0, comp!!.value, 0.001)

        // Toggle second step
        f.repo.toggleStep(habitWithSteps, 1, day)
        val sessions2 = f.effortDao.observeAll().first()
        assertEquals("two completed steps = two practice-record rows", 2, sessions2.size)
        val comp2 = f.habitDao.completionForDay(10L, day)
        assertEquals(2.0 / 3.0, comp2!!.value, 0.001)

        // Toggle third step (all done)
        f.repo.toggleStep(habitWithSteps, 2, day)
        val sessions3 = f.effortDao.observeAll().first()
        assertEquals("three completed steps = three practice-record rows", 3, sessions3.size)
        val comp3 = f.habitDao.completionForDay(10L, day)
        assertEquals(1.0, comp3!!.value, 0.001)

        // Untoggle first step
        f.repo.toggleStep(habitWithSteps, 0, day)
        val sessions4 = f.effortDao.observeAll().first()
        assertEquals("untoggling a step retracts that step's session", 2, sessions4.size)
        assertFalse(sessions4.any { it.note == "Step: Warmup" })
        assertTrue(sessions4.any { it.note == "Step: Pushups" })
        assertTrue(sessions4.any { it.note == "Step: Cooldown" })
        val comp4 = f.habitDao.completionForDay(10L, day)
        assertEquals(2.0 / 3.0, comp4!!.value, 0.001)
    }

    @Test
    fun `toggleAllSteps logs all step sessions and resets cleanly`() = runTest {
        val f = Fixture()
        val steps = listOf(HabitStep(title = "Step A"), HabitStep(title = "Step B"))
        val habitWithSteps = habit(id = 11L, title = "Routine", stepsJson = encodeSteps(steps))
        f.habitDao.upsert(habitWithSteps)

        // Toggle all on
        f.repo.toggleAllSteps(habitWithSteps, day)
        val sessions = f.effortDao.observeAll().first()
        assertEquals(2, sessions.size)
        assertTrue(sessions.any { it.note == "Step: Step A" })
        assertTrue(sessions.any { it.note == "Step: Step B" })
        val comp = f.habitDao.completionForDay(11L, day)
        assertEquals(1.0, comp!!.value, 0.001)

        // Untick them all again
        f.repo.toggleAllSteps(habitWithSteps, day)
        val sessionsAfterReset = f.effortDao.observeAll().first()
        assertEquals(0, sessionsAfterReset.size)
        val compAfterReset = f.habitDao.completionForDay(11L, day)
        assertNull(compAfterReset)
    }

    @Test
    fun `counter habit - removing full session decreases session count by one`() = runTest {
        val f = Fixture()
        val h = habit(id = 20L, title = "Pushups", trackingMode = TrackingMode.COUNT.ordinal, target = 40.0)
        f.habitDao.upsert(h)

        // Log 8 reps (+8)
        f.repo.addEffort(h, day, 8.0)
        assertEquals(1, f.effortDao.sessions.size)
        assertEquals("Count: 8", f.effortDao.sessions.single().note)

        // Decrement by 8 (-8)
        f.repo.removeEffort(h, day, 8.0)
        assertEquals("session count should reduce by 1 when full set is undone", 0, f.effortDao.sessions.size)
        assertNull(f.habitDao.completionForDay(h.id, day))
    }

    @Test
    fun `counter habit - partial decrement retains session and updates accounted count`() = runTest {
        val f = Fixture()
        val h = habit(id = 21L, title = "Pushups", trackingMode = TrackingMode.COUNT.ordinal, target = 40.0)
        f.habitDao.upsert(h)

        // Log 8 reps (+8)
        f.repo.addEffort(h, day, 8.0)
        assertEquals(1, f.effortDao.sessions.size)

        // Reduce by 1 (-1) -> 7 reps remain
        f.repo.removeEffort(h, day, 1.0)
        assertEquals("session should still be accounted when partially reduced", 1, f.effortDao.sessions.size)
        assertEquals("Count: 7", f.effortDao.sessions.single().note)
        assertEquals(7.0, f.habitDao.completionForDay(h.id, day)!!.value, 0.001)

        // Reduce by 6 (-6) -> 1 rep remains
        f.repo.removeEffort(h, day, 6.0)
        assertEquals("session should still be accounted with 1 rep remaining", 1, f.effortDao.sessions.size)
        assertEquals("Count: 1", f.effortDao.sessions.single().note)
        assertEquals(1.0, f.habitDao.completionForDay(h.id, day)!!.value, 0.001)

        // Reduce remaining 1 (-1) -> 0 reps remain
        f.repo.removeEffort(h, day, 1.0)
        assertEquals("session should be removed when remaining count reaches zero", 0, f.effortDao.sessions.size)
        assertNull(f.habitDao.completionForDay(h.id, day))
    }

    @Test
    fun `counter habit - multiple sessions decrement latest session first`() = runTest {
        val f = Fixture()
        val h = habit(id = 22L, title = "Pushups", trackingMode = TrackingMode.COUNT.ordinal, target = 40.0)
        f.habitDao.upsert(h)

        // Two distinct sets of 8 reps
        f.repo.addEffort(h, day, 8.0)
        f.repo.addEffort(h, day, 8.0)
        assertEquals(2, f.effortDao.sessions.size)

        // Decrement by 8 (-8)
        f.repo.removeEffort(h, day, 8.0)
        assertEquals("one session should be removed, leaving 1 active session", 1, f.effortDao.sessions.size)
        assertEquals(8.0, f.habitDao.completionForDay(h.id, day)!!.value, 0.001)
        assertEquals("Count: 8", f.effortDao.sessions.single().note)

        // Decrement by 3 (-3) from remaining 8 reps -> 5 reps remain
        f.repo.removeEffort(h, day, 3.0)
        assertEquals("first session should still be accounted with 5 reps", 1, f.effortDao.sessions.size)
        assertEquals("Count: 5", f.effortDao.sessions.single().note)
        assertEquals(5.0, f.habitDao.completionForDay(h.id, day)!!.value, 0.001)
    }

    @Test
    fun `accumulating habit - negative correction of full amount removes session`() = runTest {
        val f = Fixture()
        val h = habit(id = 23L, title = "Books", trackingMode = TrackingMode.COUNT.ordinal)
            .copy(countBehavior = CountBehavior.ACCUMULATING.ordinal)
        f.habitDao.upsert(h)

        // Log 2 books
        f.repo.addCountEvent(h.id, amount = 2.0, day = day)
        assertEquals(1, f.effortDao.sessions.size)

        // Log correction of -2
        f.repo.logCountCorrection(h.id, delta = -2.0, day = day)
        assertEquals("session should be removed when full amount is corrected", 0, f.effortDao.sessions.size)
    }

    @Test
    fun `counter habit - decrement across multiple sessions deletes latest and partially reduces previous`() = runTest {
        val f = Fixture()
        val h = habit(id = 24L, title = "Squats", trackingMode = TrackingMode.COUNT.ordinal, target = 50.0)
        f.habitDao.upsert(h)

        // Two distinct sessions of 5 reps each
        f.repo.addEffort(h, day, 5.0)
        f.repo.addEffort(h, day, 5.0)
        assertEquals(2, f.effortDao.sessions.size)
        assertEquals(10.0, f.habitDao.completionForDay(h.id, day)!!.value, 0.001)

        // Decrement by 8 reps: undoes the second session (5) and reduces first session from 5 to 2
        f.repo.removeEffort(h, day, 8.0)
        assertEquals("should leave exactly 1 active session", 1, f.effortDao.sessions.size)
        assertEquals("Count: 2", f.effortDao.sessions.single().note)
        assertEquals(2.0, f.habitDao.completionForDay(h.id, day)!!.value, 0.001)
    }

    @Test
    fun `counter habit - partial decrement preserves custom user note attached to session`() = runTest {
        val f = Fixture()
        val h = habit(id = 25L, title = "Pullups", trackingMode = TrackingMode.COUNT.ordinal, target = 30.0)
        f.habitDao.upsert(h)

        f.repo.addEffort(h, day, 8.0)
        val session = f.effortDao.sessions.single()
        f.repo.addNoteToSession(session.id, "Strict form")
        assertEquals("Count: 8 | Strict form", f.effortDao.sessions.single().note)

        // Decrement by 3 reps
        f.repo.removeEffort(h, day, 3.0)
        assertEquals(1, f.effortDao.sessions.size)
        assertEquals("Count: 5 | Strict form", f.effortDao.sessions.single().note)
    }

    @Test
    fun `counter habit - partial decrement preserves legacy note without Count prefix`() = runTest {
        val f = Fixture()
        val h = habit(id = 26L, title = "Jumping Jacks", trackingMode = TrackingMode.COUNT.ordinal, target = 100.0)
        f.habitDao.upsert(h)

        // Simulate legacy session without Count: prefix
        val now = System.currentTimeMillis()
        f.habitDao.upsertCompletion(CompletionEntity(habitId = h.id, day = day, value = 1.0))
        f.effortDao.insert(
            EffortSessionEntity(
                habitId = h.id,
                habitTitle = h.title,
                habitIcon = h.icon,
                day = day,
                startedAt = now,
                endedAt = now,
                minutes = 0.0,
                source = EffortSource.MANUAL.ordinal,
                note = "Warmup set",
            ),
        )

        // Decrement by 0.5
        f.repo.removeEffort(h, day, 0.5)
        assertEquals(1, f.effortDao.sessions.size)
        assertEquals("Count: 0.5 | Warmup set", f.effortDao.sessions.single().note)
    }

    @Test
    fun `accumulating habit - partial negative correction retains session with updated count`() = runTest {
        val f = Fixture()
        val h = habit(id = 27L, title = "Pages", trackingMode = TrackingMode.COUNT.ordinal)
            .copy(countBehavior = CountBehavior.ACCUMULATING.ordinal)
        f.habitDao.upsert(h)

        // Log 10 pages
        f.repo.addCountEvent(h.id, amount = 10.0, day = day, note = "Deep reading")
        assertEquals(1, f.effortDao.sessions.size)
        assertEquals("Count: 10 | Deep reading", f.effortDao.sessions.single().note)

        // Correct -4 pages
        f.repo.logCountCorrection(h.id, delta = -4.0, day = day)
        assertEquals("session should still be accounted when partially corrected", 1, f.effortDao.sessions.size)
        assertEquals("Count: 6 | Deep reading", f.effortDao.sessions.single().note)
    }

    companion object {
        private fun sessionsOfSource(f: Fixture, source: EffortSource) =
            f.effortDao.sessions.filter { it.source == source.ordinal }
    }
}
