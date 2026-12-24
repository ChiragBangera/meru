package com.chiraglabs.meru.data

import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn

/** Suspend transaction alias so fakes can substitute an inline runner. */
typealias TransactionBlock = suspend (suspend () -> Unit) -> Unit

class Repository(
    private val taskDao: TaskDao,
    private val habitDao: HabitDao,
    private val effortSessionDao: EffortSessionDao,
    private val tagDao: TagDao,
    private val countEventDao: CountEventDao,
    private val completionDao: TaskCompletionDao? = null,
    private val runInTransaction: TransactionBlock = { block -> block() },
    /** Plans and weekly focus. Null in legacy test fakes. */
    private val planDao: PlanDao? = null,
    /** The Board's named stages. Null in legacy test fakes (the four defaults). */
    private val stageDao: StageDao? = null,
    /** Links saved for a practice. Null in legacy test fakes. */
    private val savedLinkDao: SavedLinkDao? = null,
    /** The day log and notes (Room v25). Null in legacy test fakes. */
    private val dayLogDao: DayLogDao? = null,
    private val noteDao: NoteDao? = null,
    /** Shares the tables screens watch ([watched]); null in tests and one-shot readers. */
    shareScope: CoroutineScope? = null,
) {
    constructor(db: AppDatabase, shareScope: CoroutineScope? = null) : this(
        taskDao = db.taskDao(),
        habitDao = db.habitDao(),
        effortSessionDao = db.effortSessionDao(),
        tagDao = db.tagDao(),
        countEventDao = db.countEventDao(),
        completionDao = db.taskCompletionDao(),
        runInTransaction = { block -> db.withTransaction { block() } },
        planDao = db.planDao(),
        stageDao = db.stageDao(),
        savedLinkDao = db.savedLinkDao(),
        dayLogDao = db.dayLogDao(),
        noteDao = db.noteDao(),
        shareScope = shareScope,
    )

    val tasks: Flow<List<TaskEntity>> get() = taskDao.observeAll()
    val habits: Flow<List<HabitEntity>> get() = habitDao.observeAll()
    /** Includes soft-deleted habits — Effort reads them for archived history. */
    val allHabits: Flow<List<HabitEntity>> get() = habitDao.observeAllIncludingDeleted()
    /** Habits currently on vacation / paused. */
    val pausedHabits: Flow<List<HabitEntity>> get() = habitDao.observePaused()
    val completions: Flow<List<CompletionEntity>> get() = habitDao.observeAllCompletions()
    /** The permanent practice record — never pruned when a habit is deleted. */
    val effortSessions: Flow<List<EffortSessionEntity>> get() = effortSessionDao.observeAll()
    val tags: Flow<List<TagEntity>> get() = tagDao.observeAll()
    val habitTagCrossRefs: Flow<List<HabitTagCrossRef>> get() = tagDao.observeHabitTags()
    val taskTagCrossRefs: Flow<List<TaskTagCrossRef>> get() = tagDao.observeTaskTags()
    val countEvents: Flow<List<CountEventEntity>> get() = countEventDao.observeAll()

    /**
     * The permanent task accomplishment record. Survives un-completion, task
     * deletion and every row-cleanup path — only explicit history trimming
     * removes entries. Null when the DAO was not wired (legacy test fakes).
     */
    val taskCompletions: Flow<List<TaskCompletionEntity>>
        get() = completionDao?.observeAll() ?: kotlinx.coroutines.flow.flowOf(emptyList())

    /** Everything on-plan scoring needs, rebuilt whenever a plan or rest day changes. */
    val planBook: Flow<PlanBook>
        get() {
            val dao = planDao ?: return allHabits.map { habits ->
                PlanBook(emptyList(), emptyList(), emptyList(), habits)
            }
            return kotlinx.coroutines.flow.combine(
                dao.observePlanVersions(),
                dao.observePlanOverrides(),
                dao.observeRestDays(),
                allHabits,
            ) { versions, overrides, rest, habits -> PlanBook(versions, overrides, rest, habits) }
        }

    /**
     * The tables screens keep open, each read once per change however many
     * screens watch it (Today alone watches habits three times over). For view
     * models and screens only: one-shot reads (`first()`), which must see a
     * write made a moment before, use the fresh flows above.
     */
    val watched = Watched(shareScope)

    inner class Watched(private val scope: CoroutineScope?) {
        private fun <T> Flow<T>.shared(): Flow<T> = scope?.let {
            // Stops 5 s after the last screen leaves, and forgets the last value
            // then, so a screen coming back never starts from an old list.
            shareIn(it, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0), replay = 1)
        } ?: this

        val tasks: Flow<List<TaskEntity>> = this@Repository.tasks.shared()
        val habits: Flow<List<HabitEntity>> = this@Repository.habits.shared()
        val allHabits: Flow<List<HabitEntity>> = this@Repository.allHabits.shared()
        val pausedHabits: Flow<List<HabitEntity>> = this@Repository.pausedHabits.shared()
        val completions: Flow<List<CompletionEntity>> = this@Repository.completions.shared()
        val effortSessions: Flow<List<EffortSessionEntity>> = this@Repository.effortSessions.shared()
        val tags: Flow<List<TagEntity>> = this@Repository.tags.shared()
        val habitTagCrossRefs: Flow<List<HabitTagCrossRef>> = this@Repository.habitTagCrossRefs.shared()
        val taskTagCrossRefs: Flow<List<TaskTagCrossRef>> = this@Repository.taskTagCrossRefs.shared()
        val countEvents: Flow<List<CountEventEntity>> = this@Repository.countEvents.shared()
        val taskCompletions: Flow<List<TaskCompletionEntity>> = this@Repository.taskCompletions.shared()
        val stages: Flow<List<StageEntity>> = this@Repository.stages.shared()
        val planBook: Flow<PlanBook> = (
            planDao?.let { dao ->
                combine(dao.observePlanVersions(), dao.observePlanOverrides(), dao.observeRestDays(), allHabits) { v, o, r, h ->
                    PlanBook(v, o, r, h)
                }
            } ?: allHabits.map { h -> PlanBook(emptyList(), emptyList(), emptyList(), h) }
        ).shared()
    }

    /**
     * Log or fix a past day (Backfill): sets each habit's amount for [day] to
     * the value in [amounts] and marks the day as rest or not. New entries
     * carry loggedLater; check-offs are kept (> 0) or missed (0).
     */
    suspend fun backfillDay(day: Long, rest: Boolean, amounts: Map<Long, Double>) = runInTransaction {
        setRestDay(day, rest)
        for ((habitId, wanted) in amounts) {
            val habit = habitDao.getById(habitId) ?: continue
            val current = habitDao.completionForDay(habitId, day)?.value ?: 0.0
            when {
                habit.trackingMode == TrackingMode.DONE.ordinal ->
                    if (wanted > 0.0 && current <= 0.0) completeCheckIn(habit, day) else if (wanted <= 0.0 && current > 0.0) removeCheckIn(habit, day)
                wanted > current -> addEffort(habit, day, wanted - current)
                wanted < current -> removeEffort(habit, day, current - wanted)
            }
        }
    }

    /** Marks [day] as a rest day for every habit, or clears it. */
    suspend fun setRestDay(day: Long, rest: Boolean) = runInTransaction {
        val dao = planDao ?: return@runInTransaction
        dao.clearWholeRestDay(day)
        if (rest) dao.insertRestDay(RestDayEntity(day = day))
    }

    // ── Calendar: move a habit for one day, or change its plan ──────────

    /**
     * Just today (CalendarMove, CalendarCreate): [habit] starts at [minute] on
     * [day] only. Moving it back to the plan's own time drops the override.
     * Returns the override that was there before, for Undo.
     */
    suspend fun moveForDay(habit: HabitEntity, day: Long, minute: Int): PlanOverrideEntity? {
        var before: PlanOverrideEntity? = null
        runInTransaction {
            val dao = planDao ?: return@runInTransaction
            val was = dao.getPlanOverride(habit.id, day, extra = false)
            before = was
            val book = planBook.first()
            if (was?.remind != true && book.plannedWindowFor(habit, day)?.startMinute == minute) {
                dao.deletePlanOverride(habit.id, day, extra = false)
            } else {
                dao.putPlanOverride(
                    was?.copy(id = 0L, minute = minute.coerceIn(0, 24 * 60 - 1))
                        ?: PlanOverrideEntity(habitId = habit.id, day = day, minute = minute.coerceIn(0, 24 * 60 - 1), durationMinutes = book.lengthMinutes(habit)),
                )
            }
        }
        return before
    }

    /** Puts back what [moveForDay] replaced: [before], or no override at all. */
    suspend fun restoreDayPlan(habitId: Long, day: Long, before: PlanOverrideEntity?) = runInTransaction {
        val dao = planDao ?: return@runInTransaction
        dao.deletePlanOverride(habitId, day, extra = false)
        before?.let { dao.putPlanOverride(it) }
    }

    /**
     * An extra session of a habit on [day] (a second one after it was kept, or
     * one on a day it isn't planned): shown, nudged by nothing, never scored.
     * A day holds one; a new one replaces it. Returns the one it replaced, for Undo.
     */
    suspend fun addExtraSession(habit: HabitEntity, day: Long, minute: Int, durationMinutes: Int): PlanOverrideEntity? {
        var before: PlanOverrideEntity? = null
        runInTransaction {
            val dao = planDao ?: return@runInTransaction
            before = dao.getPlanOverride(habit.id, day, extra = true)
            dao.putPlanOverride(
                PlanOverrideEntity(habitId = habit.id, day = day, minute = minute.coerceIn(0, 24 * 60 - 1), durationMinutes = durationMinutes, extra = true),
            )
        }
        return before
    }

    /** Undo for [addExtraSession]: takes the new one away and puts back the one it replaced. */
    suspend fun removeExtraSession(habitId: Long, day: Long, before: PlanOverrideEntity? = null) = runInTransaction {
        planDao?.deletePlanOverride(habitId, day, extra = true)
        before?.let { planDao?.putPlanOverride(it) }
    }

    /**
     * Change the plan: [habit] is planned at [minute] on the clock from now
     * on. The plan version starts tomorrow (past days keep the plan they were
     * scored against) and [today] gets the same time as a one-day move, so
     * "from now on" includes the rest of today. An AT nudge moves with it.
     * Returns what Undo needs: the habit as it was and today's old override.
     */
    suspend fun changePlanTime(habit: HabitEntity, minute: Int, today: Long, includeToday: Boolean = true): Pair<HabitEntity, PlanOverrideEntity?> {
        var before: PlanOverrideEntity? = null
        val clamped = minute.coerceIn(0, 24 * 60 - 1)
        runInTransaction {
            writeHabit(
                habit.copy(
                    planKind = PlanKind.CLOCK.ordinal,
                    afterHabitId = null,
                    planMinute = clamped,
                    reminderMinutes = habit.reminderMinutes?.let { clamped },
                ),
            )
            val dao = planDao ?: return@runInTransaction
            before = dao.getPlanOverride(habit.id, today, extra = false)
            // A habit already kept today keeps the window it was kept in; the new time starts tomorrow.
            if (includeToday) {
                dao.putPlanOverride(
                    PlanOverrideEntity(habitId = habit.id, day = today, minute = clamped, durationMinutes = planBook.first().lengthMinutes(habit)),
                )
            }
        }
        return habit to before
    }

    /** Undo for [changePlanTime]: the old plan back (from tomorrow) and today's old override. */
    suspend fun undoPlanChange(habit: HabitEntity, today: Long, before: PlanOverrideEntity?) = runInTransaction {
        writeHabit(habit)
        val dao = planDao ?: return@runInTransaction
        dao.deletePlanOverride(habit.id, today, extra = false)
        before?.let { dao.putPlanOverride(it) }
    }

    /**
     * Stores a day's plan in one step: all of it, or nothing. A task that is done, or anything gone by now, is left
     * out of the answer. [lengths]: how long a task takes, chosen while planning, for tasks that had none.
     */
    suspend fun setPlan(
        day: java.time.LocalDate,
        items: List<PlanItem>,
        lengths: Map<Long, Int>,
        remind: Boolean,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): SetPlan = setPlans(listOf(DayPlan(day, items)), emptyList(), lengths, remind, zone).singleOrNull() ?: SetPlan(day, emptyList())

    /**
     * The same for several days at once. [left]: habits whose time on a day goes away, because they went to another
     * one or shouldn't be planned any more. [untimed]: tasks that lose theirs.
     */
    suspend fun setPlans(
        days: List<DayPlan>,
        left: List<Pair<Long, java.time.LocalDate>>,
        lengths: Map<Long, Int>,
        remind: Boolean,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
        untimed: List<Long> = emptyList(),
    ): List<SetPlan> {
        fun start(day: java.time.LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val sets = ArrayList<SetPlan>()
        runInTransaction {
            val dao = planDao ?: return@runInTransaction
            for ((day, items) in days) {
                val stored = ArrayList<PlanItem>()
                val changes = ArrayList<SetPlan.Change>()
                for (item in items) {
                    val id = item.key.substringAfter(':').toLong()
                    val minute = item.minute.coerceIn(0, 24 * 60 - 1)
                    if (item.key.startsWith("t:")) {
                        val was = taskDao.getById(id)?.takeIf { !it.done } ?: continue
                        val now = was.copy(
                            durationMinutes = lengths[id] ?: was.durationMinutes,
                            plannedDay = day.toEpochDay(), plannedMinute = minute, plannedMinutes = item.minutes, plannedRemind = remind,
                            updatedAt = System.currentTimeMillis(),
                        )
                        taskDao.upsert(now)
                        changes += SetPlan.OfTask(was, now)
                    } else {
                        if (habitDao.getById(id)?.deleted != false) continue
                        val was = dao.getPlanOverride(id, start(day), extra = false)
                        val now = PlanOverrideEntity(habitId = id, day = start(day), minute = minute, durationMinutes = item.minutes, remind = remind)
                        dao.putPlanOverride(now)
                        changes += SetPlan.OfHabit(was, now, doneOn(id, start(day)))
                    }
                    stored += item
                }
                sets += SetPlan(day, stored, changes)
            }
            for ((id, day) in left) {
                val was = dao.getPlanOverride(id, start(day), extra = false) ?: continue
                dao.deletePlanOverride(id, start(day), extra = false)
                sets += SetPlan(day, emptyList(), listOf(SetPlan.LeftHabit(was, sets.firstOrNull { s -> s.items.any { it.key == "h:$id" } }?.day)))
            }
            for (id in untimed) {
                val was = taskDao.getById(id)?.takeIf { !it.done && it.plannedDay != null } ?: continue
                val now = was.copy(plannedDay = null, plannedMinute = null, plannedMinutes = null, updatedAt = System.currentTimeMillis())
                taskDao.upsert(now)
                sets += SetPlan(java.time.LocalDate.ofEpochDay(was.plannedDay!!), emptyList(), listOf(SetPlan.OfTask(was, now)))
            }
        }
        return sets
    }

    /** Undo for [setPlan]: each thing goes back to how it was, unless it was moved or done since. */
    suspend fun undoPlan(set: SetPlan): Undone = undoPlans(listOf(set))

    suspend fun undoPlans(sets: List<SetPlan>): Undone {
        var back = 0
        val stays = ArrayList<Stays>()
        runInTransaction {
            val dao = planDao ?: return@runInTransaction
            val stuck = HashSet<Pair<Long, java.time.LocalDate>>()
            for (set in sets) for (change in set.changes) when (change) {
                is SetPlan.OfTask -> {
                    val (was, then) = change
                    val now = taskDao.getById(was.id) ?: continue
                    val same = now.plannedDay == then.plannedDay && now.plannedMinute == then.plannedMinute &&
                        now.plannedMinutes == then.plannedMinutes && now.plannedRemind == then.plannedRemind
                    if (now.done || !same) { stays += Stays(now.title, now.done); continue }
                    taskDao.upsert(
                        now.copy(
                            durationMinutes = if (now.durationMinutes == then.durationMinutes) was.durationMinutes else now.durationMinutes,
                            plannedDay = was.plannedDay, plannedMinute = was.plannedMinute, plannedMinutes = was.plannedMinutes, plannedRemind = was.plannedRemind,
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                    back++
                }
                is SetPlan.OfHabit -> {
                    val (was, then, done) = change
                    val habit = habitDao.getById(then.habitId)?.takeIf { !it.deleted } ?: continue
                    val did = doneOn(habit.id, then.day) != done
                    if (did || dao.getPlanOverride(habit.id, then.day, extra = false)?.copy(id = 0L) != then) { stays += Stays(habit.title, did); stuck += habit.id to set.day; continue }
                    dao.deletePlanOverride(habit.id, then.day, extra = false)
                    was?.let { dao.putPlanOverride(it) }
                    back++
                }
                is SetPlan.LeftHabit -> {
                    val (was, to) = change
                    if (habitDao.getById(was.habitId)?.deleted != false || to != null && (was.habitId to to) in stuck) continue
                    // Something was put there since: that stays.
                    if (dao.getPlanOverride(was.habitId, was.day, extra = false) != null) continue
                    dao.putPlanOverride(was)
                    if (to == null) back++
                }
            }
        }
        return Undone(back, stays)
    }

    private suspend fun doneOn(habitId: Long, day: Long): Double = habitDao.completionForDay(habitId, day)?.value ?: 0.0

    /** "Repeat today's plan": [from]'s one-day moves copied onto [to]; [to]'s own moves are replaced. */
    suspend fun repeatDayPlan(from: Long, to: Long) = runInTransaction {
        val dao = planDao ?: return@runInTransaction
        dao.getPlanOverridesForDay(to).filter { !it.extra }.forEach { dao.deletePlanOverride(it.habitId, to, extra = false) }
        dao.getPlanOverridesForDay(from).filter { !it.extra }.forEach { dao.putPlanOverride(it.copy(id = 0L, day = to)) }
    }

    /** Per-habit session history for the detail timeline. */
    fun effortSessionsForHabit(habitId: Long): Flow<List<EffortSessionEntity>> =
        effortSessionDao.observeByHabit(habitId)

    /** Per-habit count events history for the accumulator timeline. */
    fun countEventsForHabit(habitId: Long): Flow<List<CountEventEntity>> =
        countEventDao.observeByHabit(habitId)

    /** Lifetime total for an accumulating habit. */
    fun totalCountForHabit(habitId: Long): Flow<Double> =
        countEventDao.observeTotalForHabit(habitId)

    /** Meru's Hand over: each habit and task to Quiet, Normal or Firm, in one go. */
    suspend fun setNudges(habits: Map<Long, Int>, tasks: Map<Long, Int>) = runInTransaction {
        habits.entries.groupBy({ it.value }, { it.key }).forEach { (nudge, ids) -> habitDao.setNudge(ids, nudge) }
        tasks.entries.groupBy({ it.value }, { it.key }).forEach { (nudge, ids) -> taskDao.setNudge(ids, nudge) }
    }

    suspend fun saveTask(task: TaskEntity): Long {
        val now = System.currentTimeMillis()
        val completedAt = if (task.done) {
            task.completedAt ?: now
        } else {
            null
        }
        val updated = task.copy(
            title = taskTitle(task.title),
            completedAt = completedAt,
            stage = stageFor(task.done, task.stage),
            updatedAt = now,
        )
        return if (updated.id == 0L) {
            // Insert path must return the generated id — callers rely on it
            // to attach tags (and anything else) to the new row.
            taskDao.insertNew(updated)
        } else {
            taskDao.upsert(updated)
            updated.id
        }
    }

    /** Saves the task and rewrites its tags atomically. Returns the saved id. */
    suspend fun saveTaskWithTags(task: TaskEntity, tagIds: Set<Long>): Long {
        // The editor rewrites checklistJson wholesale, so rules R1/R2/R3 are
        // re-applied here — but ONLY when the checklist actually changed:
        // reconciling unconditionally would let an unrelated tag edit reopen a
        // task that batch-Done'd past its own partial checklist.
        val beforeItems = if (task.id != 0L) {
            decodeChecklist(taskDao.getById(task.id)?.checklistJson)
        } else {
            emptyList()
        }
        val afterItems = decodeChecklist(task.checklistJson)
        fun fingerprint(list: List<ChecklistItem>) =
            list.map { Triple(it.title, it.done, it.completedAt) }
        val checklistChanged = fingerprint(beforeItems) != fingerprint(afterItems)

        var savedId = 0L
        runInTransaction {
            savedId = saveTask(task)
            tagDao.deleteTaskTagCrossRefs(savedId)
            if (tagIds.isNotEmpty()) {
                tagDao.insertTaskTagCrossRefs(tagIds.map { TaskTagCrossRef(savedId, it) })
            }
        }
        if (checklistChanged) {
            reconcileChecklistCompletion(savedId)
        }
        return savedId
    }

    suspend fun toggleTask(id: Long) {
        // Earned effort credit survives un-completion (AccumulatingCountTest
        // pins this): the undo path only flips the flag, never revokes the
        // linked count event. The completing path is atomic so a kill between
        // setDone and onTaskCompleted can't leave a done task without its
        // logbook record.
        val task = taskDao.getById(id) ?: return
        val willBeDone = !task.done
        if (willBeDone) {
            runInTransaction {
                taskDao.setDone(id, done = true)
                onTaskCompleted(id)
            }
        } else {
            runInTransaction { reopenTask(task) }
        }
    }

    /**
     * Opens a done task again. A repeating one also takes back the fresh next
     * task its tick put on the list, as long as nobody has touched it yet, so
     * Undo leaves one task, not two.
     */
    private suspend fun reopenTask(task: TaskEntity) {
        taskDao.setDone(task.id, done = false)
        nextTaskOf(task)?.let { next ->
            tagDao.deleteTaskTagCrossRefs(next.id)
            taskDao.deleteById(next.id)
        }
    }

    /** The untouched task [task]'s tick made: same title and repeat, made since, never edited. */
    private suspend fun nextTaskOf(task: TaskEntity): TaskEntity? {
        val repeat = TaskRepeat.of(task) ?: return null
        val since = (task.completedAt ?: return null) - 1_000
        val carried = repeat.forNext().applyTo(task)
        return taskDao.observeAll().first().firstOrNull {
            it.id != task.id && !it.done && taskTitle(it.title) == taskTitle(task.title) && it.createdAt >= since &&
                it.updatedAt == it.createdAt && it.recurrence == carried.recurrence && it.recurAfterDays == carried.recurAfterDays
        }
    }

    /**
     * The fresh task a repeating [done] task puts on the list (your call, Oct
     * 19): same title, notes, tags, priority, reminder and checklist with every
     * item unticked, due on the repeat's next day at the same time. None once
     * the repeat has ended.
     */
    private suspend fun queueNextRepeat(done: TaskEntity, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()) {
        val repeat = TaskRepeat.of(done) ?: return
        val dueAt = done.dueAt?.let { java.time.Instant.ofEpochMilli(it).atZone(zone) }
        val nextDay = nextRepeatDay(done, zone) ?: return
        val allDay = done.allDay || dueAt == null
        val nextDue = if (allDay) nextDay.atStartOfDay(zone) else nextDay.atTime(dueAt.toLocalTime()).atZone(zone)
        val items = decodeChecklist(done.checklistJson)
        val now = System.currentTimeMillis()
        val fresh = repeat.forNext().applyTo(
            done.copy(
                id = 0L,
                title = taskTitle(done.title),
                dueAt = nextDue.toInstant().toEpochMilli(),
                allDay = allDay,
                done = false,
                completedAt = null,
                stage = TaskStage.NEXT.ordinal,
                // The time was planned for the one that is done.
                plannedDay = null,
                plannedMinute = null,
                plannedMinutes = null,
                plannedRemind = false,
                checklistJson = if (items.isEmpty()) done.checklistJson else encodeChecklist(items.map { it.copy(done = false, completedAt = null) }),
                createdAt = now,
                updatedAt = now,
            ),
        )
        val id = taskDao.insertNew(fresh)
        val tagIds = tagDao.getTagsForTask(done.id).map { it.id }
        if (tagIds.isNotEmpty()) tagDao.insertTaskTagCrossRefs(tagIds.map { TaskTagCrossRef(id, it) })
    }

    /** The day a repeating [done] task's next one falls on; null once the repeat has ended. */
    private fun nextRepeatDay(done: TaskEntity, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): java.time.LocalDate? {
        val repeat = TaskRepeat.of(done) ?: return null
        val doneOn = java.time.Instant.ofEpochMilli(done.completedAt ?: System.currentTimeMillis()).atZone(zone).toLocalDate()
        val dueOn = done.dueAt?.let { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        return repeat.nextDue(dueOn, doneOn)
    }

    /**
     * Snackbar Undo of a tick (Batch and Logbook boards): opens the tasks again
     * and takes back what that tick wrote: its Logbook line, a repeat's next
     * task, the +1 on a linked habit. Opening a task later keeps all of it.
     */
    suspend fun undoTaskCompletion(ids: Set<Long>) {
        if (ids.isEmpty()) return
        runInTransaction {
            ids.mapNotNull { taskDao.getById(it) }.filter { it.done }.forEach { task ->
                val at = task.completedAt
                reopenTask(task)
                if (at != null) {
                    completionDao?.deleteTick(task.id, at)
                    takeBackLinkedCredit(task.id, at)
                }
            }
        }
    }

    /** The +1s a finished task added at [at] to the habits its tags link to. */
    private suspend fun takeBackLinkedCredit(taskId: Long, at: Long) {
        val tags = tagDao.getTagsForTask(taskId).map { it.id }.toSet()
        val habits = linkedHabitsFor(tags).associateBy { it.id }
        if (habits.isEmpty()) return
        countEventDao.getAt(habits.keys.toList(), at, CountEventSource.LINKED_TASK.ordinal).forEach { e ->
            val habit = habits[e.habitId] ?: return@forEach
            countEventDao.deleteById(e.id)
            effortSessionDao.deleteAt(habit.id, at)
            if (!habit.isAccumulating) {
                habitDao.completionForDay(habit.id, e.day)?.let { c ->
                    val left = c.value - e.amount
                    if (left <= 0.0) habitDao.deleteForDay(habit.id, e.day) else habitDao.upsertCompletion(c.copy(value = left))
                }
            }
        }
    }

    /** Counting habits a finished task with these tags adds +1 to. */
    private suspend fun linkedHabitsFor(tagIds: Set<Long>): List<HabitEntity> {
        if (tagIds.isEmpty()) return emptyList()
        return habitDao.getAll().filter {
            !it.deleted && it.pausedAt == null && it.trackingMode == TrackingMode.COUNT.ordinal &&
                it.linkedTagId != null && it.linkedTagId in tagIds
        }
    }

    /** Batch Done: each one as if ticked. Returns the ids it finished, for [undoTaskCompletion]. */
    suspend fun completeTasks(ids: Set<Long>): Set<Long> {
        var done = emptySet<Long>()
        runInTransaction {
            done = ids.mapNotNull { taskDao.getById(it) }.filter { !it.done }.map { it.id }.toSet()
            if (done.isNotEmpty()) {
                taskDao.setDoneMultiple(done.toList(), true)
                done.forEach { onTaskCompleted(it) }
            }
        }
        return done
    }

    /**
     * Batch edit's Apply: [day] moves each task to that day at its own time,
     * [clearDate] takes dates away, [priority] sets it. Returns the rows as they
     * were, for [restoreTaskPlacements].
     */
    suspend fun placeTasks(ids: Set<Long>, day: java.time.LocalDate?, clearDate: Boolean, priority: Int?): List<TaskEntity> {
        val old = mutableListOf<TaskEntity>()
        runInTransaction {
            ids.forEach { id -> placeTask(id, day, clearDate, priority)?.let { old += it } }
        }
        return old
    }

    suspend fun restoreTaskPlacements(old: List<TaskEntity>) {
        runInTransaction { old.forEach { restoreTaskPlacement(it) } }
    }

    /** Batch tag add; returns the tasks that didn't have it, for Undo. */
    suspend fun addTagToTasksFresh(taskIds: Set<Long>, tagId: Long): Set<Long> {
        val fresh = taskIds.filter { id -> tagDao.getTagsForTask(id).none { it.id == tagId } }.toSet()
        if (fresh.isNotEmpty()) tagDao.insertTaskTagCrossRefs(fresh.map { TaskTagCrossRef(it, tagId) })
        return fresh
    }

    /** Batch tag remove; returns the tasks that had it, for Undo. */
    suspend fun removeTagFromTasksHad(taskIds: Set<Long>, tagId: Long): Set<Long> {
        val had = taskIds.filter { id -> tagDao.getTagsForTask(id).any { it.id == tagId } }.toSet()
        if (had.isNotEmpty()) tagDao.removeTagFromTasks(had.toList(), tagId)
        return had
    }

    /** Batch Delete: gone, with what [restoreTasks] needs to bring them back. */
    suspend fun deleteTasksForUndo(ids: Set<Long>): RemovedTasks {
        var removed = RemovedTasks()
        runInTransaction {
            val tasks = ids.mapNotNull { taskDao.getById(it) }
            removed = snapshot(tasks)
            if (tasks.isNotEmpty()) {
                tasks.forEach { tagDao.deleteTaskTagCrossRefs(it.id) }
                taskDao.deleteByIds(tasks.map { it.id })
            }
        }
        return removed
    }

    /**
     * Logbook's Tidy the task list: finished tasks off the list, those finished
     * more than [olderThanDays] ago or all of them (null). Their Logbook lines stay.
     */
    suspend fun tidyFinishedTasks(olderThanDays: Int?, now: Long = System.currentTimeMillis()): RemovedTasks {
        val cutoff = olderThanDays?.let { now - it * 86_400_000L }
        val ids = taskDao.observeAll().first()
            .filter { it.done && (cutoff == null || (it.completedAt != null && it.completedAt < cutoff)) }
            .map { it.id }.toSet()
        return deleteTasksForUndo(ids)
    }

    private suspend fun snapshot(tasks: List<TaskEntity>): RemovedTasks {
        if (tasks.isEmpty()) return RemovedTasks()
        val ids = tasks.map { it.id }
        return RemovedTasks(
            tasks = tasks,
            tagIds = tasks.associate { t -> t.id to tagDao.getTagsForTask(t.id).map { it.id } },
            completionIds = completionDao?.getForTasks(ids).orEmpty().associate { it.id to it.taskId!! },
            countEventIds = countEventDao.getBySourceTasks(ids).associate { it.id to it.sourceTaskId!! },
        )
    }

    /** Undo for [deleteTasksForUndo] and [tidyFinishedTasks]: same rows, tags and links. */
    suspend fun restoreTasks(removed: RemovedTasks) {
        if (removed.tasks.isEmpty()) return
        runInTransaction {
            taskDao.insertAll(removed.tasks)
            removed.tagIds.forEach { (taskId, tags) ->
                if (tags.isNotEmpty()) tagDao.insertTaskTagCrossRefs(tags.map { TaskTagCrossRef(taskId, it) })
            }
            removed.completionIds.forEach { (id, taskId) -> completionDao?.relink(id, taskId) }
            removed.countEventIds.forEach { (id, taskId) -> countEventDao.relink(id, taskId) }
        }
    }

    suspend fun deleteTask(id: Long) {
        runInTransaction {
            tagDao.deleteTaskTagCrossRefs(id)
            taskDao.deleteById(id)
        }
    }

    suspend fun setDoneTasks(ids: Set<Long>, done: Boolean) {
        if (ids.isEmpty()) return
        runInTransaction {
            val tasksToComplete = if (done) {
                ids.mapNotNull { taskDao.getById(it) }.filter { !it.done }.map { it.id }
            } else emptyList()
            if (done) {
                taskDao.setDoneMultiple(ids.toList(), true)
                tasksToComplete.forEach { onTaskCompleted(it) }
            } else {
                ids.mapNotNull { taskDao.getById(it) }.forEach { if (it.done) reopenTask(it) else taskDao.setDone(it.id, false) }
            }
        }
    }

    suspend fun setDueDateTasks(ids: Set<Long>, dueAt: Long?, allDay: Boolean) {
        if (ids.isEmpty()) return
        taskDao.setDueDateMultiple(ids.toList(), dueAt, allDay)
    }

    /**
     * Tasks list's "Move to today": each task keeps its time of day on today's
     * date. Returns the old rows' dates for [restoreTaskDates] (Undo).
     */
    suspend fun moveTasksToToday(ids: Set<Long>, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Map<Long, Long?> {
        val today = java.time.LocalDate.now(zone)
        val old = mutableMapOf<Long, Long?>()
        runInTransaction {
            ids.mapNotNull { taskDao.getById(it) }.forEach { t ->
                old[t.id] = t.dueAt
                val time = t.dueAt?.let { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
                val moved = if (t.allDay || time == null) today.atStartOfDay(zone) else today.atTime(time).atZone(zone)
                taskDao.upsert(t.copy(dueAt = moved.toInstant().toEpochMilli(), updatedAt = System.currentTimeMillis()))
            }
        }
        return old
    }

    suspend fun restoreTaskDates(dates: Map<Long, Long?>) {
        runInTransaction {
            dates.forEach { (id, due) ->
                taskDao.getById(id)?.let { taskDao.upsert(it.copy(dueAt = due, updatedAt = System.currentTimeMillis())) }
            }
        }
    }

    // ── Board stages and drops (Room v21) ──────────────────────────────

    /** Your stages, in Board order (Done last). */
    val stages: Flow<List<StageEntity>>
        get() = (stageDao?.observeAll() ?: kotlinx.coroutines.flow.flowOf(DEFAULT_STAGES)).map { Stages.ordered(it) }

    /** "+ Stage": a new column just before Done. */
    suspend fun addStage(name: String) {
        val dao = stageDao ?: return
        if (name.isBlank()) return
        runInTransaction {
            val all = dao.getAll()
            val fresh = Stages.newStage(name, all)
            // Done keeps the last place.
            dao.upsertAll(listOf(fresh) + all.filter { it.id == STAGE_DONE }.map { it.copy(sortOrder = fresh.sortOrder + 1) })
        }
    }

    suspend fun renameStage(id: Long, name: String) {
        val dao = stageDao ?: return
        if (name.isBlank()) return
        dao.getAll().firstOrNull { it.id == id }?.let { dao.upsertAll(listOf(it.copy(name = name.trim()))) }
    }

    /** One place earlier (-1) or later (+1); Done never moves. */
    suspend fun moveStage(id: Long, by: Int) {
        val dao = stageDao ?: return
        runInTransaction {
            val all = dao.getAll()
            val stage = all.firstOrNull { it.id == id } ?: return@runInTransaction
            if (stage.id == STAGE_DONE) return@runInTransaction
            dao.upsertAll(Stages.moved(stage, by, all))
        }
    }

    /** Deletes a stage; its tasks go to Next. Next and Done stay. */
    suspend fun deleteStage(id: Long) {
        val dao = stageDao ?: return
        if (id == STAGE_NEXT || id == STAGE_DONE) return
        runInTransaction {
            taskDao.clearStage(id.toInt())
            dao.delete(id)
        }
    }

    /**
     * Board, Your stages: puts the task in [stage]. Done completes it (its
     * Logbook line, a repeat's next task); leaving Done reopens it.
     */
    suspend fun setTaskStage(id: Long, stage: Long) {
        val task = taskDao.getById(id) ?: return
        runInTransaction {
            when {
                stage == STAGE_DONE -> if (!task.done) {
                    taskDao.setDone(id, done = true)
                    onTaskCompleted(id)
                }
                task.done -> {
                    reopenTask(task)
                    taskDao.setStageMultiple(listOf(id), stage.toInt())
                }
                else -> taskDao.setStageMultiple(listOf(id), stage.toInt())
            }
        }
    }

    /**
     * Board (By date, By priority) and Matrix drops. [day] moves the task to
     * that day at its own time of day (an undated task becomes all day);
     * [clearDate] takes the date away; [priority] sets it. Returns the row as
     * it was, for [restoreTaskPlacement].
     */
    suspend fun placeTask(
        id: Long,
        day: java.time.LocalDate? = null,
        clearDate: Boolean = false,
        priority: Int? = null,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): TaskEntity? {
        val t = taskDao.getById(id) ?: return null
        var next = t
        if (clearDate) {
            next = next.copy(dueAt = null, allDay = false, reminderEnabled = false)
        } else if (day != null) {
            val time = t.dueAt?.takeIf { !t.allDay }?.let { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
            val at = if (time == null) day.atStartOfDay(zone) else day.atTime(time).atZone(zone)
            next = next.copy(dueAt = at.toInstant().toEpochMilli(), allDay = time == null)
        }
        if (priority != null) next = next.copy(priority = priority)
        if (next != t) taskDao.upsert(next.copy(updatedAt = System.currentTimeMillis()))
        return t
    }

    /** A task let go at another time in Calendar. Returns the row as it was, for [restoreTaskPlacement]. */
    suspend fun moveTask(id: Long, due: Long, now: Long): TaskEntity? {
        val t = taskDao.getById(id) ?: return null
        taskDao.upsert(t.movedTo(due, now).copy(updatedAt = System.currentTimeMillis()))
        return t
    }

    /** Its planned time today or later goes to [minute]; when it's due stays. Returns the row as it was, for [restoreTaskPlacement]. */
    suspend fun movePlannedTask(id: Long, minute: Int): TaskEntity? {
        val t = taskDao.getById(id)?.takeIf { it.plannedDay != null } ?: return null
        taskDao.upsert(t.copy(plannedMinute = minute.coerceIn(0, 24 * 60 - 1), updatedAt = System.currentTimeMillis()))
        return t
    }

    /** Undo for [placeTask], [moveTask] and [movePlannedTask]: the date, planned time, priority and reminder as they were. */
    suspend fun restoreTaskPlacement(old: TaskEntity) {
        taskDao.getById(old.id)?.let {
            taskDao.upsert(
                it.copy(
                    dueAt = old.dueAt,
                    allDay = old.allDay,
                    priority = old.priority,
                    reminderEnabled = old.reminderEnabled,
                    remindBefore = old.remindBefore,
                    plannedDay = old.plannedDay,
                    plannedMinute = old.plannedMinute,
                    plannedMinutes = old.plannedMinutes,
                    plannedRemind = old.plannedRemind,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    /**
     * Retention sweep for the accomplishment record. Opt-in via Settings
     * (0 = keep forever); day-granular, run at app start and on setting change.
     * Task ROWS are never touched here — only the completion history.
     */
    suspend fun trimTaskCompletionHistory(days: Int) {
        if (days <= 0) return
        val cutoff = System.currentTimeMillis() - (days.toLong() * 86_400_000L)
        completionDao?.deleteOlderThan(cutoff)
    }

    // ── Task Checklists ───────────────────────────────────────────────

    /**
     * Checklist-driven completion rules, applied AFTER any item mutation.
     * R1: every item done -> task completes through the standard setDone path
     * so onTaskCompleted fires exactly once. R2: an open item on a done task
     * reopens it (the logbook record survives by design). Empty checklists
     * never touch task state — deleting the whole list is not an opinion
     * about whether the work happened. A list that never ends skips R1: its
     * items get ticked, the task stays.
     */
    private suspend fun reconcileChecklistCompletion(taskId: Long) {
        val task = taskDao.getById(taskId) ?: return
        val items = decodeChecklist(task.checklistJson)
        if (items.isEmpty()) return
        val shouldComplete = items.all { it.done } && !task.neverEnds
        when {
            shouldComplete && !task.done -> {
                taskDao.setDone(taskId, done = true)
                onTaskCompleted(taskId)
            }
            !shouldComplete && task.done -> reopenTask(task)
        }
    }

    /** Toggles one item (original authoring index) and re-applies the rules. */
    suspend fun toggleChecklistItem(taskId: Long, index: Int) = runInTransaction {
        val task = taskDao.getById(taskId) ?: return@runInTransaction
        val items = decodeChecklist(task.checklistJson)
        if (index !in items.indices) return@runInTransaction
        val now = System.currentTimeMillis()
        val updated = items.mapIndexed { i, item ->
            if (i == index) item.copy(done = !item.done, completedAt = if (!item.done) now else null) else item
        }
        taskDao.upsert(task.copy(checklistJson = encodeChecklist(updated), updatedAt = now))
        reconcileChecklistCompletion(taskId)
    }

    /**
     * Ticks or unticks the item the widget showed: [index] as drawn, checked
     * against [title] in case the list changed in between (then the first item
     * with that title).
     */
    suspend fun toggleChecklistItem(taskId: Long, index: Int, title: String) {
        val at = checklistPlace(decodeChecklist(taskDao.getById(taskId)?.checklistJson), index, title)
        if (at >= 0) toggleChecklistItem(taskId, at)
    }

    /**
     * Fixes an item's words; it keeps its tick and its place. Blank or
     * unchanged words leave it as it was. No completion rules: nothing was
     * ticked or unticked.
     */
    suspend fun renameChecklistItem(taskId: Long, index: Int, title: String, newTitle: String) = runInTransaction {
        val clean = newTitle.trim().take(MAX_CHECKLIST_TITLE_LENGTH)
        if (clean.isEmpty()) return@runInTransaction
        val task = taskDao.getById(taskId) ?: return@runInTransaction
        val items = decodeChecklist(task.checklistJson)
        val at = checklistPlace(items, index, title)
        if (at < 0 || items[at].title == clean) return@runInTransaction
        val updated = items.mapIndexed { i, item -> if (i == at) item.copy(title = clean) else item }
        taskDao.upsert(task.copy(checklistJson = encodeChecklist(updated), updatedAt = System.currentTimeMillis()))
    }

    /** "Remove from list": one item goes, then the completion rules, as removing it in the editor does. */
    suspend fun removeChecklistItem(taskId: Long, index: Int, title: String) = runInTransaction {
        val task = taskDao.getById(taskId) ?: return@runInTransaction
        val items = decodeChecklist(task.checklistJson)
        val at = checklistPlace(items, index, title)
        if (at < 0) return@runInTransaction
        val left = items.filterIndexed { i, _ -> i != at }
        taskDao.upsert(
            task.copy(
                checklistJson = if (left.isEmpty()) CHECKLIST_ENABLED_EMPTY else encodeChecklist(left),
                updatedAt = System.currentTimeMillis(),
            ),
        )
        reconcileChecklistCompletion(taskId)
    }

    /**
     * The task widget's + (widgets canvas, board 4): [title] goes to the top of
     * the list. One already there, ticked or not, is unticked instead, so a
     * shopping list never holds "Milk" twice. Says what it did, for the sheet's
     * line ("Added Butter" · "Eggs is back on the list"), with the name as the
     * list spells it.
     */
    suspend fun addToList(taskId: Long, title: String): ListAdd {
        var result = ListAdd(ListAdd.Kind.NONE, title.trim())
        runInTransaction {
            val clean = title.trim().take(MAX_CHECKLIST_TITLE_LENGTH)
            if (clean.isEmpty()) return@runInTransaction
            val task = taskDao.getById(taskId) ?: return@runInTransaction
            val items = decodeChecklist(task.checklistJson)
            val same = items.indexOfFirst { it.title.equals(clean, ignoreCase = true) }
            val updated = when {
                same >= 0 && !items[same].done -> {
                    result = ListAdd(ListAdd.Kind.ALREADY, items[same].title)
                    return@runInTransaction
                }
                same >= 0 -> {
                    result = ListAdd(ListAdd.Kind.BACK, items[same].title)
                    items.mapIndexed { i, it -> if (i == same) it.copy(done = false, completedAt = null) else it }
                }
                items.size >= MAX_CHECKLIST_ITEMS -> {
                    result = ListAdd(ListAdd.Kind.FULL, clean)
                    return@runInTransaction
                }
                else -> {
                    result = ListAdd(ListAdd.Kind.ADDED, clean)
                    listOf(ChecklistItem(clean)) + items
                }
            }
            taskDao.upsert(task.copy(checklistJson = encodeChecklist(updated), updatedAt = System.currentTimeMillis()))
            reconcileChecklistCompletion(taskId)
        }
        return result
    }

    /** "Clear N done": the ticked items leave the list. */
    suspend fun clearDoneItems(taskId: Long) = runInTransaction {
        val task = taskDao.getById(taskId) ?: return@runInTransaction
        val items = decodeChecklist(task.checklistJson)
        val open = items.filterNot { it.done }
        if (open.size == items.size) return@runInTransaction
        taskDao.upsert(
            task.copy(
                checklistJson = if (open.isEmpty()) CHECKLIST_ENABLED_EMPTY else encodeChecklist(open),
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun taskById(id: Long): TaskEntity? = taskDao.getById(id)

    /** The next one a done repeating task put on the list, if it's still there: a widget moves on to it. */
    suspend fun nextOf(taskId: Long): TaskEntity? = taskDao.getById(taskId)?.takeIf { it.done }?.let { nextTaskOf(it) }

    /** Appends trimmed titles up to [MAX_CHECKLIST_ITEMS]; blanks skipped.
     *  New items are open, so this doubles as rule R3: adding to a done task
     *  reopens it via reconciliation. */
    suspend fun addChecklistItems(taskId: Long, titles: List<String>) = runInTransaction {
        val task = taskDao.getById(taskId) ?: return@runInTransaction
        val items = decodeChecklist(task.checklistJson)
        val room = MAX_CHECKLIST_ITEMS - items.size
        if (room <= 0) return@runInTransaction
        val additions = titles.map { it.trim().take(MAX_CHECKLIST_TITLE_LENGTH) }.filter { it.isNotEmpty() }.take(room)
        if (additions.isEmpty()) return@runInTransaction
        taskDao.upsert(
            task.copy(
                checklistJson = encodeChecklist(items + additions.map { ChecklistItem(it) }),
                updatedAt = System.currentTimeMillis(),
            ),
        )
        reconcileChecklistCompletion(taskId)
    }

    // ── Tag Management ────────────────────────────────────────────────

    suspend fun createOrGetTag(name: String, colorKey: String? = null, icon: String? = null): TagEntity {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Tag name cannot be blank" }
        val finalName = if (cleanName.length > 32) cleanName.substring(0, 32) else cleanName
        val normalized = finalName.lowercase()
        val existing = tagDao.findByNormalizedName(normalized)
        if (existing != null) return existing

        val newTag = TagEntity(
            name = finalName,
            normalizedName = normalized,
            colorKey = colorKey,
            icon = icon,
        )
        val id = tagDao.insert(newTag)
        return if (id == -1L) {
            tagDao.findByNormalizedName(normalized) ?: newTag
        } else {
            newTag.copy(id = id)
        }
    }

    /** Renames a tag. Returns false (no write) when the name is blank or
     *  another tag already owns the normalized name — the unique index on
     *  normalizedName would otherwise crash the rename. */
    suspend fun renameTag(id: Long, newName: String): Boolean {
        val cleanName = newName.trim()
        if (cleanName.isEmpty()) return false
        val finalName = if (cleanName.length > 32) cleanName.substring(0, 32) else cleanName
        val normalized = finalName.lowercase()
        val clash = tagDao.findByNormalizedName(normalized)
        if (clash != null && clash.id != id) return false
        tagDao.rename(id, finalName, normalized)
        return true
    }

    suspend fun updateTagColor(id: Long, colorKey: String?) {
        tagDao.updateColor(id, colorKey)
    }

    suspend fun updateTagIcon(id: Long, icon: String?) {
        tagDao.updateIcon(id, icon)
    }

    /** Deletes the tag and returns what Undo needs: the tag and where it was used. */
    suspend fun deleteTagForUndo(id: Long): RemovedTag? {
        var removed: RemovedTag? = null
        runInTransaction {
            val tag = tagDao.getById(id) ?: return@runInTransaction
            removed = RemovedTag(
                tag = tag,
                habitRefs = tagDao.observeHabitTags().first().filter { it.tagId == id },
                taskRefs = tagDao.observeTaskTags().first().filter { it.tagId == id },
            )
            tagDao.deleteById(id)
        }
        return removed
    }

    /** Undo for [deleteTagForUndo]: same id, so a habit's linked tag points at it again. */
    suspend fun restoreTag(removed: RemovedTag) = runInTransaction {
        tagDao.insert(removed.tag)
        tagDao.insertHabitTagCrossRefs(removed.habitRefs)
        tagDao.insertTaskTagCrossRefs(removed.taskRefs)
    }

    suspend fun setTagsForHabit(habitId: Long, tagIds: Set<Long>) {
        runInTransaction {
            tagDao.deleteHabitTagCrossRefs(habitId)
            if (tagIds.isNotEmpty()) {
                tagDao.insertHabitTagCrossRefs(tagIds.map { HabitTagCrossRef(habitId, it) })
            }
        }
    }

    suspend fun setTagsForTask(taskId: Long, tagIds: Set<Long>) {
        runInTransaction {
            tagDao.deleteTaskTagCrossRefs(taskId)
            if (tagIds.isNotEmpty()) {
                tagDao.insertTaskTagCrossRefs(tagIds.map { TaskTagCrossRef(taskId, it) })
            }
        }
    }

    suspend fun addTagToTasks(taskIds: Set<Long>, tagId: Long) {
        if (taskIds.isEmpty()) return
        tagDao.insertTaskTagCrossRefs(taskIds.map { TaskTagCrossRef(it, tagId) })
    }

    suspend fun removeTagFromTasks(taskIds: Set<Long>, tagId: Long) {
        if (taskIds.isEmpty()) return
        tagDao.removeTagFromTasks(taskIds.toList(), tagId)
    }

    suspend fun getTagsForHabit(habitId: Long): List<TagEntity> = tagDao.getTagsForHabit(habitId)

    suspend fun getTagsForTask(taskId: Long): List<TagEntity> = tagDao.getTagsForTask(taskId)

    // ── Accumulating Count & Count Events ─────────────────────────────

    suspend fun addCountEvent(
        habitId: Long,
        amount: Double,
        source: CountEventSource = CountEventSource.MANUAL,
        note: String = "",
        day: Long = Schedule.startOfDayMillis(System.currentTimeMillis()),
        sourceTaskId: Long? = null,
        at: Long = System.currentTimeMillis(),
    ): Long {
        var id: Long = -1L
        runInTransaction {
            val event = CountEventEntity(
                habitId = habitId,
                day = day,
                amount = amount,
                source = source.ordinal,
                sourceTaskId = sourceTaskId,
                note = note.trim(),
                createdAt = at,
            )
            id = countEventDao.insert(event)
            // Every logged rep is real effort — mirror it into the append-only
            // practice record so accumulating habits appear on the Effort page
            // (rows, sparklines, totals, weekly grid) like every other habit.
            // Negative corrections are bookkeeping, not effort: no session.
            if (id != -1L && amount > 0) {
                habitDao.getById(habitId)?.let { habit ->
                    val now = at
                    val countStr = if (amount % 1.0 == 0.0) amount.toLong().toString() else String.format(java.util.Locale.US, "%.1f", amount)
                    val countNote = "Count: $countStr" + (if (note.isNotBlank()) " | $note" else "")
                    effortSessionDao.insert(
                        EffortSessionEntity(
                            habitId = habit.id,
                            habitTitle = habit.title,
                            habitIcon = habit.icon,
                            day = day,
                            startedAt = now,
                            endedAt = now,
                            minutes = 0.0,
                            source = EffortSource.MANUAL.ordinal,
                            note = countNote,
                        ),
                    )
                }
            }
        }
        return id
    }

    suspend fun logCountCorrection(
        habitId: Long,
        delta: Double,
        note: String = "",
        day: Long = Schedule.startOfDayMillis(System.currentTimeMillis()),
    ): Long {
        val id = addCountEvent(
            habitId = habitId,
            amount = delta,
            source = CountEventSource.CORRECTION,
            note = note,
            day = day,
        )
        if (delta < 0) {
            val habit = habitDao.getById(habitId)
            if (habit != null) {
                runInTransaction {
                    decrementManualCountSessions(habit, day, -delta)
                }
            }
        }
        return id
    }

    private suspend fun onTaskCompleted(taskId: Long) = runInTransaction {
        // Single choke point for EVERY completion path (manual toggle, batch,
        // notification action, checklist auto-complete). Insert-or-ignore
        // against the unique taskId index makes repeats idempotent and pins the
        // FIRST completion timestamp. Written before any habit linkage: every
        // finished task earns its record, linked or not.
        val completedTask = taskDao.getById(taskId)
        // One timestamp for the tick, its Logbook line and its +1s, so Undo finds them.
        val at = completedTask?.completedAt ?: System.currentTimeMillis()
        val taskTags = tagDao.getTagsForTask(taskId)
        val linkedHabits = linkedHabitsFor(taskTags.map { it.id }.toSet())
        if (completedTask != null && completionDao != null) {
            // The Logbook line keeps its words even after the task row is gone.
            val linked = linkedHabits.firstOrNull()
            val tagName = (linked?.let { h -> taskTags.firstOrNull { it.id == h.linkedTagId } } ?: taskTags.firstOrNull())?.name
            val zone = java.time.ZoneId.systemDefault()
            val firstTime = completionDao.insert(
                TaskCompletionEntity(
                    taskId = completedTask.id,
                    titleSnapshot = completedTask.title,
                    prioritySnapshot = completedTask.priority,
                    completedAt = at,
                    detailSnapshot = LogbookDetail.line(
                        completedTask,
                        tagName = tagName,
                        linkedHabit = linked?.title,
                        next = nextRepeatDay(completedTask, zone),
                        today = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate(),
                    ),
                ),
            ) != -1L
            // Only the first tick moves a repeat on; re-ticking after Undo already took its next one back.
            if (firstTime || nextTaskOf(completedTask) == null) queueNextRepeat(completedTask)
        } else if (completedTask != null) {
            queueNextRepeat(completedTask)
        }
        val today = Schedule.startOfDayMillis(System.currentTimeMillis())
        for (habit in linkedHabits) {
            if (habit.isAccumulating) {
                addCountEvent(
                    habitId = habit.id,
                    amount = 1.0,
                    source = CountEventSource.LINKED_TASK,
                    sourceTaskId = taskId,
                    day = today,
                    at = at,
                )
            } else {
                // A count with a daily goal: the finished task is +1 toward today.
                addEffort(habit, today, 1.0, at = at, source = CountEventSource.LINKED_TASK)
            }
        }
    }

    /**
     * The day something done now goes on. [lastNight]: it is past midnight and still yesterday's ([PlanBook.isLastNights]).
     * [already]: it was finished there earlier the same night. [amount]: what that day holds so far.
     */
    data class LogDay(val day: Long, val lastNight: Boolean = false, val already: Boolean = false, val amount: Double = 0.0) {
        /** "Kept Dinner for yesterday": [done] with the day, when it isn't the one on screen. */
        fun said(done: String) = if (lastNight) "$done for yesterday" else done
    }

    /** Where [habit], done at [now], belongs when nobody named a day. Every way of marking one asks here. */
    suspend fun logDay(habit: HabitEntity, now: Long = System.currentTimeMillis()): LogDay {
        suspend fun amountOn(day: Long) = if (habit.isAccumulating) countEventDao.sumOn(habit.id, day)
            else habitDao.completionForDay(habit.id, day)?.value ?: 0.0
        val today = Schedule.startOfDayMillis(now)
        val here = LogDay(today, amount = amountOn(today))
        // What today holds stays today's, so a second tap takes it off again.
        if (here.amount > 0.0 || !planBook.first().isLastNights(habit, now)) return here
        val yesterday = Schedule.dayBefore(today)
        val amount = amountOn(yesterday)
        val full = !habit.isAccumulating && amount >= maxOf(habit.target, 1.0)
        // Finished before midnight: this is a new one. Finished or written down after it: the same one, said or tapped again.
        if (full && !effortSessionDao.anySince(habit.id, yesterday, today) &&
            habitDao.completionForDay(habit.id, yesterday)!!.createdAt !in today until Schedule.dayAfter(today)) return here
        return LogDay(yesterday, lastNight = true, already = full, amount = amount)
    }

    /** [logDay] for one step: a step yesterday didn't ask for is today's. */
    suspend fun stepDay(habit: HabitEntity, index: Int, now: Long = System.currentTimeMillis()): LogDay {
        val on = logDay(habit, now)
        val step = decodeSteps(habit.stepsJson).getOrNull(index)
        return if (on.lastNight && step?.appliesOn(on.day) == false) LogDay(Schedule.startOfDayMillis(now)) else on
    }

    /** The day a timer started at [startedAt] counts for. */
    suspend fun timerDay(habitId: Long, startedAt: Long): Long =
        habitDao.getById(habitId)?.let { logDay(it, startedAt).day } ?: Schedule.startOfDayMillis(startedAt)

    /** A tap on a check-off or a whole routine: on and off for today, only on for last night, which the screen doesn't show. */
    suspend fun tap(habit: HabitEntity, now: Long = System.currentTimeMillis()): LogDay {
        val on = logDay(habit, now)
        when {
            on.already -> Unit
            hasSteps(habit, on.day) -> toggleAllSteps(habit, on.day)
            else -> toggleCheckIn(habit, on.day, now)
        }
        return on
    }

    /** Undo of [tap] on [day]. */
    suspend fun untap(habit: HabitEntity, day: Long) {
        if (hasSteps(habit, day)) toggleAllSteps(habit, day) else toggleCheckIn(habit, day)
    }

    private fun hasSteps(habit: HabitEntity, day: Long) = decodeSteps(habit.stepsJson).any { it.appliesOn(day) }

    /** A tap on one step, by the same rule. */
    suspend fun tapStep(habit: HabitEntity, index: Int, now: Long = System.currentTimeMillis()): LogDay {
        val on = stepDay(habit, index, now)
        if (on.already) return on
        if (!on.lastNight) toggleStep(habit, index, on.day)
        else {
            val fresh = habitDao.getById(habit.id) ?: habit
            if (decodeSteps(fresh.stepsJson, forDay = on.day).getOrNull(index)?.done == true) return on.copy(already = true)
            completeStep(habit, index, on.day)
        }
        return on
    }

    /** A tap that adds [amount], by the same rule. */
    suspend fun tapAdd(habit: HabitEntity, amount: Double, source: CountEventSource = CountEventSource.MANUAL, now: Long = System.currentTimeMillis()): LogDay {
        val on = logDay(habit, now)
        if (habit.isAccumulating) addCountEvent(habit.id, amount, source, day = on.day, at = now)
        else addEffort(habit, on.day, amount, at = now, source = source)
        return on
    }

    /** Takes [amount] off [day] again. */
    suspend fun tapUndo(habit: HabitEntity, day: Long, amount: Double) {
        if (habit.isAccumulating) logCountCorrection(habit.id, -amount, day = day) else removeEffort(habit, day, amount)
    }

    /**
     * Check in: toggles today's completion for a habit (full target value).
     * A partially-progressed day (counter/timer logs below target) is topped
     * up to full rather than erased — accumulated effort is never destroyed;
     * only a fully-complete day toggles back off.
     */
    suspend fun toggleCheckIn(habit: HabitEntity, day: Long, at: Long? = null): Boolean {
        var result = false
        runInTransaction {
            val full = maxOf(habit.target, 1.0)
            val existing = habitDao.completionForDay(habit.id, day) ?: run {
                completeCheckIn(habit, day, at)
                result = true
                return@runInTransaction
            }
            if (existing.value >= full) {
                removeCheckIn(habit, day)
                result = false
            } else {
                habitDao.upsertCompletion(existing.copy(value = full))
                result = true
            }
        }
        return result
    }

    /**
     * Complete-only check-in: idempotent, never un-completes. Writes the
     * completion at full target value plus the CHECKIN effort session if the
     * day isn't already complete. Safe from notification actions where
     * a toggle could undo a finished day.
     */
    /** Entries written for a day that is already over carry the "logged later" mark. */
    private fun isLoggedLater(day: Long, at: Long?): Boolean = day < Schedule.startOfDayMillis(System.currentTimeMillis()) &&
        // Done after midnight and kept on the day before is not late: that is when it happened. Without a time, nobody knows.
        !(at != null && at >= Schedule.dayAfter(day) && Schedule.timeKnown(at, day))

    suspend fun completeCheckIn(habit: HabitEntity, day: Long, at: Long? = null, note: String = "", timeSaid: Boolean = at != null) = runInTransaction {
        if (habitDao.completionForDay(habit.id, day) != null) return@runInTransaction
        // The time it was done: when the user said ("I had lunch at 3"), else now.
        val now = at ?: System.currentTimeMillis()
        val later = isLoggedLater(day, now.takeIf { timeSaid })
        habitDao.insertCompletion(
            CompletionEntity(
                habitId = habit.id,
                day = day,
                value = maxOf(habit.target, 1.0),
                loggedLater = later,
            ),
        )
        effortSessionDao.insert(
            EffortSessionEntity(
                habitId = habit.id,
                habitTitle = habit.title,
                habitIcon = habit.icon,
                day = day,
                startedAt = now,
                endedAt = now,
                minutes = 0.0,
                source = EffortSource.CHECKIN.ordinal,
                note = note,
                loggedLater = later,
            ),
        )
    }

    /**
     * Adds [value] of effort to the day's total for an effort-tracked habit,
     * placed at [at] (Log an amount's "Earlier today") with an optional [note].
     * Count habits record a count event with [source] (a correction's +1 is
     * kept as a correction).
     */
    suspend fun addEffort(
        habit: HabitEntity,
        day: Long,
        value: Double,
        note: String = "",
        at: Long? = null,
        source: CountEventSource = CountEventSource.MANUAL,
        /** False when [at] is only the time of writing it down. */
        timeSaid: Boolean = at != null,
    ) = addEffortAt(habit, day, value, note, at ?: System.currentTimeMillis(), source, timeSaid)

    private suspend fun addEffortAt(habit: HabitEntity, day: Long, value: Double, note: String, at: Long, source: CountEventSource, timeSaid: Boolean) = runInTransaction {
        val existing = habitDao.completionForDay(habit.id, day)
        val later = isLoggedLater(day, at.takeIf { timeSaid })
        habitDao.upsertCompletion(
            (existing ?: CompletionEntity(habitId = habit.id, day = day, loggedLater = later)).copy(
                value = (existing?.value ?: 0.0) + value,
            ),
        )
        val userNote = note.trim()
        if (habit.trackingMode == TrackingMode.COUNT.ordinal) {
            countEventDao.insert(
                CountEventEntity(
                    habitId = habit.id,
                    day = day,
                    amount = value,
                    source = source.ordinal,
                    note = userNote,
                    createdAt = at,
                ),
            )
        }
        val minutesLogged = if (habit.trackingMode == TrackingMode.MINUTES.ordinal) value else 0.0
        val sessionNote = if (habit.trackingMode == TrackingMode.COUNT.ordinal) {
            val countStr = if (value % 1.0 == 0.0) value.toLong().toString() else String.format(java.util.Locale.US, "%.1f", value)
            "Count: $countStr" + if (userNote.isNotEmpty()) " | $userNote" else ""
        } else {
            userNote
        }
        effortSessionDao.insert(
            EffortSessionEntity(
                habitId = habit.id,
                habitTitle = habit.title,
                habitIcon = habit.icon,
                day = day,
                startedAt = at,
                endedAt = at,
                minutes = minutesLogged,
                source = EffortSource.MANUAL.ordinal,
                note = sessionNote,
                loggedLater = later,
            ),
        )
    }

    /**
     * Log an amount, Deduct: takes [value] off a goal count's day as a
     * correction. Unlike [removeEffort] nothing is erased: the −N stays in the
     * log, so the history never changes silently.
     */
    suspend fun deductCount(habit: HabitEntity, day: Long, value: Double, note: String = "") = runInTransaction {
        val existing = habitDao.completionForDay(habit.id, day) ?: return@runInTransaction
        val taken = minOf(value, existing.value)
        if (taken <= 0.0) return@runInTransaction
        val left = existing.value - taken
        if (left <= 0.0) habitDao.deleteForDay(habit.id, day) else habitDao.upsertCompletion(existing.copy(value = left))
        countEventDao.insert(
            CountEventEntity(
                habitId = habit.id,
                day = day,
                amount = -taken,
                source = CountEventSource.CORRECTION.ordinal,
                note = note.trim(),
                createdAt = System.currentTimeMillis(),
            ),
        )
        decrementManualCountSessions(habit, day, taken)
    }

    /** Cleans any past corrupted sessions where count-based habits logged counts into minutes. */
    suspend fun sanitizeEffortSessions() {
        try {
            effortSessionDao.sanitizeNonMinutesSessions()
        } catch (_: Exception) {}
    }

    /** Decrements [value] of effort from the day's total for an effort-tracked habit. If new total <= 0, deletes completion for the day. */
    suspend fun removeEffort(habit: HabitEntity, day: Long, value: Double = 1.0) = runInTransaction {
        val existing = habitDao.completionForDay(habit.id, day) ?: return@runInTransaction
        val newValue = (existing.value - value).coerceAtLeast(0.0)
        val now = System.currentTimeMillis()
        if (newValue <= 0.0) {
            habitDao.deleteForDay(habit.id, day)
            effortSessionDao.deleteForDayAndSource(habit.id, day, EffortSource.CHECKIN.ordinal)
            if (habit.trackingMode == TrackingMode.COUNT.ordinal) {
                effortSessionDao.deleteForDayAndSource(habit.id, day, EffortSource.MANUAL.ordinal)
                countEventDao.deleteForDay(habit.id, day)
            }
        } else {
            habitDao.upsertCompletion(existing.copy(value = newValue))
            if (habit.trackingMode == TrackingMode.COUNT.ordinal) {
                countEventDao.insert(
                    CountEventEntity(
                        habitId = habit.id,
                        day = day,
                        amount = -value,
                        source = CountEventSource.MANUAL.ordinal,
                        createdAt = now,
                    ),
                )
                decrementManualCountSessions(habit, day, value)
            }
        }
        // A deduction is a correction of hand-logged minutes: retract them from
        // the practice record too, or Effort keeps showing time the user just
        // said didn't happen. Timer sessions are measured, never touched here.
        if (habit.trackingMode == TrackingMode.MINUTES.ordinal) {
            decrementManualMinuteSessions(habit, day, minOf(value, existing.value))
        }
    }

    /** Retracts [minutesToRemove] from the day's MANUAL minute sessions, newest first. */
    private suspend fun decrementManualMinuteSessions(habit: HabitEntity, day: Long, minutesToRemove: Double) {
        if (minutesToRemove <= 0.0) return
        var remaining = minutesToRemove
        val sessions = effortSessionDao.getSessionsForDayAndSource(habit.id, day, EffortSource.MANUAL.ordinal)
            .filter { it.minutes > 0.0 }
        for (session in sessions) {
            if (remaining <= 0.0) break
            if (remaining >= session.minutes) {
                effortSessionDao.deleteById(session.id)
                remaining -= session.minutes
            } else {
                effortSessionDao.updateMinutes(session.id, session.minutes - remaining)
                remaining = 0.0
            }
        }
    }

    /**
     * "Reset today" from the log dialog: an explicit correction, so the day's
     * completion AND its hand-logged effort (manual minutes, manual counts and
     * their count events, check-in markers) are retracted together — the
     * Habits card and the Effort page stay in agreement. Timer sessions are
     * measured focus time and survive, like every other un-check path.
     */
    suspend fun resetDay(habit: HabitEntity, day: Long) = runInTransaction {
        habitDao.deleteForDay(habit.id, day)
        effortSessionDao.deleteForDayAndSource(habit.id, day, EffortSource.CHECKIN.ordinal)
        if (habit.trackingMode == TrackingMode.COUNT.ordinal ||
            habit.trackingMode == TrackingMode.MINUTES.ordinal
        ) {
            effortSessionDao.deleteForDayAndSource(habit.id, day, EffortSource.MANUAL.ordinal)
        }
        if (habit.trackingMode == TrackingMode.COUNT.ordinal) {
            countEventDao.deleteForDay(habit.id, day)
        }
    }

    private suspend fun decrementManualCountSessions(habit: HabitEntity, day: Long, amountToRemove: Double) {
        if (amountToRemove <= 0.0) return
        val sessions = effortSessionDao.getSessionsForDayAndSource(habit.id, day, EffortSource.MANUAL.ordinal)
        if (sessions.isEmpty()) return
        var remaining = amountToRemove
        for (session in sessions) {
            val sessionCount = parseSessionCount(session)
            if (remaining >= sessionCount) {
                effortSessionDao.deleteById(session.id)
                remaining -= sessionCount
                if (remaining <= 0.0) break
            } else {
                val newCount = sessionCount - remaining
                val countStr = if (newCount % 1.0 == 0.0) newCount.toLong().toString() else String.format(java.util.Locale.US, "%.1f", newCount)
                val userNote = when {
                    session.note.contains(" | ") -> " | " + session.note.substringAfter(" | ")
                    !session.note.startsWith("Count: ") && session.note.isNotBlank() -> " | " + session.note.trim()
                    else -> ""
                }
                effortSessionDao.updateNote(session.id, "Count: $countStr$userNote")
                remaining = 0.0
                break
            }
        }
    }

    private fun parseSessionCount(session: EffortSessionEntity): Double {
        if (session.note.startsWith("Count: ")) {
            val raw = session.note.removePrefix("Count: ").substringBefore(" | ").trim()
            val parsed = raw.toDoubleOrNull()
            if (parsed != null && parsed > 0.0) return parsed
        }
        return 1.0
    }

    /** Removes the day's completion and its auto-written CHECKIN session.
     *  Timer and manual sessions are real effort and always survive. */
    suspend fun removeCheckIn(habit: HabitEntity, day: Long) = runInTransaction {
        habitDao.deleteForDay(habit.id, day)
        effortSessionDao.deleteForDayAndSource(habit.id, day, EffortSource.CHECKIN.ordinal)
    }

    /**
     * A finished focus session. The timer is the log: elapsed minutes are
     * written straight into today's practice record. Sessions under 5 seconds
     * are discarded silently (accidental taps, not effort).
     *
     * Effect by tracking mode (looked up live so a habit deleted mid-session
     * still logs its effort):
     *  - MINUTES: minutes accumulate toward the day's target.
     *  - DONE: the day counts as completed.
     *  - COUNT: logged to the practice record only — a timer can't fake a count.
     *
     * @return the logged session, or null if it was discarded.
     */
    suspend fun completeTimerSession(
        habitId: Long,
        title: String,
        icon: String,
        day: Long,
        startedAt: Long,
        endedAt: Long,
        elapsedMs: Long = (endedAt - startedAt).coerceAtLeast(0L),
        note: String = "",
    ): EffortSessionEntity? {
        if (elapsedMs < 5_000L) return null // Discard accidental taps under 5 seconds

        val minutes = (elapsedMs / 60_000.0).coerceAtLeast(0.1)
        var session: EffortSessionEntity? = null
        runInTransaction {
            val habit = habitDao.getById(habitId)
            if (habit != null) {
                when (habit.trackingMode) {
                    TrackingMode.MINUTES.ordinal -> {
                        val existing = habitDao.completionForDay(habit.id, day)
                        habitDao.upsertCompletion(
                            (existing ?: CompletionEntity(habitId = habit.id, day = day)).copy(
                                value = (existing?.value ?: 0.0) + minutes,
                            ),
                        )
                    }

                    TrackingMode.DONE.ordinal -> {
                        if (habitDao.completionForDay(habit.id, day) == null) {
                            habitDao.insertCompletion(
                                CompletionEntity(
                                    habitId = habit.id,
                                    day = day,
                                    value = maxOf(habit.target, 1.0),
                                ),
                            )
                        }
                    }
                    // COUNT: no completion write.
                }
            }
            val createdSession = EffortSessionEntity(
                habitId = habitId,
                habitTitle = title,
                habitIcon = icon,
                day = day,
                startedAt = startedAt,
                endedAt = endedAt,
                minutes = minutes,
                source = EffortSource.TIMER.ordinal,
                note = note.trim(),
            )
            session = createdSession.copy(id = effortSessionDao.insert(createdSession))
        }
        return session
    }

    /**
     * Undo on Meru's Time's up: the timer's session comes off, and so does
     * what it added to the day (minutes, or the check-off it made).
     */
    suspend fun undoTimerSession(sessionId: Long) = runInTransaction {
        val s = effortSessionDao.getById(sessionId) ?: return@runInTransaction
        effortSessionDao.deleteById(sessionId)
        val habit = s.habitId?.let { habitDao.getById(it) } ?: return@runInTransaction
        val existing = habitDao.completionForDay(habit.id, s.day) ?: return@runInTransaction
        when (habit.trackingMode) {
            TrackingMode.MINUTES.ordinal -> {
                val left = existing.value - s.minutes
                if (left <= 0.001) habitDao.deleteForDay(habit.id, s.day) else habitDao.upsertCompletion(existing.copy(value = left))
            }
            TrackingMode.DONE.ordinal -> {
                // Only take the check-off away when the timer was the only thing that made it.
                val others = listOf(EffortSource.CHECKIN, EffortSource.MANUAL, EffortSource.TIMER)
                    .any { effortSessionDao.getSessionsForDayAndSource(habit.id, s.day, it.ordinal).isNotEmpty() }
                if (!others) habitDao.deleteForDay(habit.id, s.day)
            }
            else -> Unit
        }
    }

    suspend fun saveHabit(habit: HabitEntity): Long {
        var savedId = 0L
        runInTransaction { savedId = writeHabit(habit) }
        return savedId
    }

    /**
     * Inserts or updates [habit] and keeps its plan history in step. A new
     * habit's plan starts on the day it was created; a changed plan starts
     * tomorrow, so the days already scored keep the plan they had.
     */
    private suspend fun writeHabit(habit: HabitEntity): Long {
        val planned = habit
        // Insert path must return the generated id — callers rely on it
        // to bind tags/reminders to the new row.
        val id = if (planned.id == 0L) habitDao.insertNew(planned) else planned.id.also { habitDao.upsert(planned) }
        val dao = planDao ?: return id
        val saved = planned.copy(id = id)
        val latest = dao.latestPlanVersion(id)
        when {
            latest == null ->
                dao.putPlanVersion(planVersionOf(saved, Schedule.startOfDayMillis(saved.createdAt)))
            planDiffers(saved, latest) ->
                dao.putPlanVersion(planVersionOf(saved, maxOf(tomorrowMillis(), latest.fromDay)))
        }
        return id
    }

    private fun tomorrowMillis(): Long {
        val zone = java.time.ZoneId.systemDefault()
        return java.time.LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** Saves the habit and rewrites its tags atomically. Returns the saved id. */
    suspend fun saveHabitWithTags(habit: HabitEntity, tagIds: Set<Long>): Long {
        var savedId = 0L
        runInTransaction {
            savedId = writeHabit(habit)
            tagDao.deleteHabitTagCrossRefs(savedId)
            if (tagIds.isNotEmpty()) {
                tagDao.insertHabitTagCrossRefs(tagIds.map { HabitTagCrossRef(savedId, it) })
            }
        }
        return savedId
    }

    /**
     * Soft delete (ARCHIVE): hides the habit from Habits and stops reminders,
     * but every completion and effort session stays — the effort history
     * survives on the Effort page and the habit can be restored from there.
     */
    suspend fun deleteHabit(id: Long) {
        habitDao.softDelete(id)
    }

    /** Permanent delete: removes the habit and every log of it — completions and
     *  effort sessions are gone for good. There is no restore. */
    suspend fun hardDeleteHabit(id: Long) {
        runInTransaction {
            habitDao.deleteCompletionsForHabit(id)
            effortSessionDao.deleteSessionsForHabit(id)
            countEventDao.deleteForHabit(id)
            tagDao.deleteHabitTagCrossRefs(id)
            habitDao.deleteById(id)
        }
    }

    suspend fun restoreHabit(id: Long) {
        habitDao.restore(id)
    }

    suspend fun toggleStep(habit: HabitEntity, index: Int, day: Long = Schedule.startOfDayMillis(System.currentTimeMillis())) = runInTransaction {
        val fresh = habitDao.getById(habit.id) ?: habit
        val steps = decodeSteps(fresh.stepsJson, forDay = day)
        if (index !in steps.indices) return@runInTransaction
        val targetStep = steps[index]
        val willBeDone = !targetStep.done
        val stepNote = "Step: ${targetStep.title}"

        val updated = steps.mapIndexed { i, s ->
            if (i == index) {
                s.copy(done = willBeDone, lastDoneDay = if (willBeDone) day else null)
            } else s
        }
        // Weekday-only steps sit out weekends: the day counts the steps it asks for.
        val asked = updated.filter { it.appliesOn(day) }
        val doneCount = asked.count { it.done }
        val totalCount = asked.size
        val allDone = totalCount > 0 && doneCount == totalCount
        habitDao.upsert(fresh.copy(stepsJson = encodeSteps(updated)))

        val now = System.currentTimeMillis()
        if (willBeDone) {
            effortSessionDao.insert(
                EffortSessionEntity(
                    habitId = fresh.id,
                    habitTitle = fresh.title,
                    habitIcon = fresh.icon,
                    day = day,
                    startedAt = now,
                    endedAt = now,
                    minutes = 0.0,
                    source = EffortSource.CHECKIN.ordinal,
                    note = stepNote,
                ),
            )
        } else {
            effortSessionDao.deleteForDaySourceAndNote(fresh.id, day, EffortSource.CHECKIN.ordinal, stepNote)
        }

        val existing = habitDao.completionForDay(fresh.id, day)
        if (allDone) {
            val targetVal = maxOf(fresh.target, 1.0)
            if (existing == null) {
                habitDao.upsertCompletion(
                    CompletionEntity(
                        habitId = fresh.id,
                        day = day,
                        value = targetVal,
                    ),
                )
            } else {
                habitDao.upsertCompletion(existing.copy(value = targetVal))
            }
        } else if (doneCount > 0) {
            val partialVal = (doneCount.toDouble() / totalCount.toDouble()) * maxOf(fresh.target, 1.0)
            if (existing == null) {
                habitDao.upsertCompletion(
                    CompletionEntity(
                        habitId = fresh.id,
                        day = day,
                        value = partialVal,
                    ),
                )
            } else {
                habitDao.upsertCompletion(existing.copy(value = partialVal))
            }
        } else {
            if (existing != null) {
                habitDao.deleteForDay(fresh.id, day)
            }
        }
    }

    /**
     * Complete-only step check-in: idempotent, never un-completes. For
     * notification quick actions where a toggle could undo a finished step on
     * a double-tap. Steps already done are left untouched (no duplicate
     * session); newly completed steps write one CHECKIN session each.
     */
    suspend fun completeStep(habit: HabitEntity, index: Int, day: Long = Schedule.startOfDayMillis(System.currentTimeMillis())) = runInTransaction {
        val fresh = habitDao.getById(habit.id) ?: habit
        val steps = decodeSteps(fresh.stepsJson, forDay = day)
        if (index !in steps.indices) return@runInTransaction
        if (steps[index].done) return@runInTransaction
        val targetStep = steps[index]
        val stepNote = "Step: ${targetStep.title}"
        val updated = steps.mapIndexed { i, s ->
            if (i == index) s.copy(done = true, lastDoneDay = day) else s
        }
        habitDao.upsert(fresh.copy(stepsJson = encodeSteps(updated)))
        val now = System.currentTimeMillis()
        effortSessionDao.insert(
            EffortSessionEntity(
                habitId = fresh.id,
                habitTitle = fresh.title,
                habitIcon = fresh.icon,
                day = day,
                startedAt = now,
                endedAt = now,
                minutes = 0.0,
                source = EffortSource.CHECKIN.ordinal,
                note = stepNote,
            ),
        )
        val asked = updated.filter { it.appliesOn(day) }
        val doneCount = asked.count { it.done }
        val totalCount = asked.size
        if (totalCount > 0 && doneCount == totalCount) {
            val targetVal = maxOf(fresh.target, 1.0)
            val existing = habitDao.completionForDay(fresh.id, day)
            if (existing == null) {
                habitDao.upsertCompletion(
                    CompletionEntity(habitId = fresh.id, day = day, value = targetVal),
                )
            } else {
                habitDao.upsertCompletion(existing.copy(value = targetVal))
            }
        } else if (doneCount > 0) {
            val partialVal = (doneCount.toDouble() / totalCount.toDouble()) * maxOf(fresh.target, 1.0)
            val existing = habitDao.completionForDay(fresh.id, day)
            if (existing == null) {
                habitDao.upsertCompletion(
                    CompletionEntity(habitId = fresh.id, day = day, value = partialVal),
                )
            } else {
                // Marked whole some other way, it stays whole.
                habitDao.upsertCompletion(existing.copy(value = maxOf(existing.value, partialVal)))
            }
        }
    }

    suspend fun toggleAllSteps(habit: HabitEntity, day: Long = Schedule.startOfDayMillis(System.currentTimeMillis())) = runInTransaction {
        val fresh = habitDao.getById(habit.id) ?: habit
        val steps = decodeSteps(fresh.stepsJson, forDay = day)
        if (steps.none { it.appliesOn(day) }) return@runInTransaction
        val allCurrentlyDone = steps.filter { it.appliesOn(day) }.all { it.done }
        val willBeDone = !allCurrentlyDone
        val updated = steps.map { s ->
            if (!s.appliesOn(day)) s else s.copy(done = willBeDone, lastDoneDay = if (willBeDone) day else null)
        }
        habitDao.upsert(fresh.copy(stepsJson = encodeSteps(updated)))

        val now = System.currentTimeMillis()
        if (willBeDone) {
            steps.forEach { s ->
                if (!s.done && s.appliesOn(day)) {
                    effortSessionDao.insert(
                        EffortSessionEntity(
                            habitId = fresh.id,
                            habitTitle = fresh.title,
                            habitIcon = fresh.icon,
                            day = day,
                            startedAt = now,
                            endedAt = now,
                            minutes = 0.0,
                            source = EffortSource.CHECKIN.ordinal,
                            note = "Step: ${s.title}",
                        ),
                    )
                }
            }
            val targetVal = maxOf(fresh.target, 1.0)
            val existing = habitDao.completionForDay(fresh.id, day)
            if (existing == null) {
                habitDao.upsertCompletion(
                    CompletionEntity(
                        habitId = fresh.id,
                        day = day,
                        value = targetVal,
                    ),
                )
            } else {
                habitDao.upsertCompletion(existing.copy(value = targetVal))
            }
        } else {
            effortSessionDao.deleteForDayAndSource(fresh.id, day, EffortSource.CHECKIN.ordinal)
            habitDao.deleteForDay(fresh.id, day)
        }
    }

    /**
     * Make a step weekday-only or every day again (HabitDetailCheck's "Weekdays
     * only"). Past days keep what was logged; from now on weekends don't ask
     * for it, so ticking the rest keeps the habit.
     */
    suspend fun setStepWeekdaysOnly(habitId: Long, index: Int, on: Boolean) = runInTransaction {
        val fresh = habitDao.getById(habitId) ?: return@runInTransaction
        val steps = decodeSteps(fresh.stepsJson)
        if (index !in steps.indices) return@runInTransaction
        habitDao.upsert(fresh.copy(stepsJson = encodeSteps(steps.mapIndexed { i, s -> if (i == index) s.copy(weekdaysOnly = on) else s })))
    }

    // ── Pause / Vacation mode ────────────────────────────────────────

    /** Pause a habit: hides from Today, freezes streak. */
    suspend fun pauseHabit(id: Long, resumeAt: Long? = null) {
        habitDao.pause(id, System.currentTimeMillis(), resumeAt)
    }

    /** Undo for Pause, straight after it: back as it was, no days away to keep. */
    suspend fun undoPause(id: Long) {
        habitDao.resume(id)
    }

    /** Resume a paused habit: back on Today; the days it was away stay rest days. */
    suspend fun resumeHabit(id: Long) = runInTransaction {
        val habit = habitDao.getById(id) ?: return@runInTransaction
        planDao?.insertRestDays(Pause.restDays(habit, Schedule.startOfDayMillis(System.currentTimeMillis())))
        habitDao.resume(id)
    }

    /**
     * Undo for Resume: [paused] is the habit as it was before resuming. The
     * pause comes back as it was and the rest days the resume wrote go away.
     */
    suspend fun undoResume(paused: HabitEntity) = runInTransaction {
        val at = paused.pausedAt ?: return@runInTransaction
        planDao?.clearHabitRestDays(paused.id, Schedule.startOfDayMillis(at), Schedule.startOfDayMillis(System.currentTimeMillis()))
        habitDao.pause(paused.id, at, paused.resumeAt)
    }

    /** Attach or update a note on an existing effort session. */
    suspend fun addNoteToSession(sessionId: Long, note: String) {
        val trimmed = note.trim()
        val session = effortSessionDao.getById(sessionId)
        if (session != null && session.note.startsWith("Count: ")) {
            val countPrefix = session.note.substringBefore(" | ")
            val updated = if (trimmed.isNotEmpty()) "$countPrefix | $trimmed" else countPrefix
            effortSessionDao.updateNote(sessionId, updated)
        } else {
            effortSessionDao.updateNote(sessionId, trimmed)
        }
    }

    // ── Data Export ──────────────────────────────────────────────────

    /** Gathers all user data into a clean export payload. */
    suspend fun exportData(): ExportPayload {
        val habits = allHabits.first()
        val sessions = effortSessions.first()
        val taskList = tasks.first()
        val allTags = tags.first()
        val allHabitTags = habitTagCrossRefs.first()
        val allTaskTags = taskTagCrossRefs.first()
        val allCountEvents = countEvents.first()
        return ExportPayload(
            habits = habits,
            completions = completions.first(),
            sessions = sessions,
            tasks = taskList,
            tags = allTags,
            habitTags = allHabitTags,
            taskTags = allTaskTags,
            countEvents = allCountEvents,
            taskCompletions = taskCompletions.first(),
            planVersions = planDao?.getPlanVersions(),
            planOverrides = planDao?.getPlanOverrides().orEmpty(),
            restDays = planDao?.getRestDays().orEmpty(),
            weeklyFocus = planDao?.getAllWeeklyFocus(),
            stages = stageDao?.getAll(),
            savedLinks = savedLinkDao?.getAll(),
            dayLog = dayLogDao?.getAll(),
            notes = noteDao?.getAll(),
        )
    }

    // ── The day log and notes (Room v25) ─────────────────────────────

    val dayLog: Flow<List<DayLogEntity>> get() = dayLogDao?.observeAll() ?: kotlinx.coroutines.flow.flowOf(emptyList())
    val notes: Flow<List<NoteEntity>> get() = noteDao?.observeAll() ?: kotlinx.coroutines.flow.flowOf(emptyList())
    /** Keep a check-off and its Day log entry at the same time, whichever screen edited it. */
    suspend fun retimeCheck(sessionId: Long, at: Long, now: Long = System.currentTimeMillis()) = runInTransaction {
        val session = requireNotNull(effortSessionDao.getById(sessionId)) { "That check-off is no longer there." }
        require(session.source == EffortSource.CHECKIN.ordinal && !session.note.startsWith("Step: ")) { "Choose a simple check-off." }
        require(at <= now && Schedule.timeKnown(at, session.day)) { "Choose a time on the same day, no later than now." }
        effortSessionDao.retimeCheck(sessionId, at)
        dayLogDao?.retimeLinked(sessionId, at)
    }

    suspend fun retimeDayLog(id: Long, at: Long, now: Long = System.currentTimeMillis()) = runInTransaction {
        val dao = requireNotNull(dayLogDao)
        val entry = requireNotNull(dao.getById(id)) { "That entry is no longer there." }
        val check = entry.sessionId?.let { effortSessionDao.getById(it) }
        require(at <= now && (check != null || Schedule.startOfDayMillis(at) == Schedule.startOfDayMillis(entry.at))) { "Choose a time on the same day, no later than now." }
        if (check != null) retimeCheck(check.id, at, now)
        else dao.update(entry.copy(at = at, timeGiven = true, sessionId = null))
    }

    /** Keep the original history. Only a selected entry from today becomes a check-off. */
    suspend fun convertLog(topic: LogTopic, check: DayLogEntity?, now: Long = System.currentTimeMillis()): HabitEntity {
        lateinit var habit: HabitEntity
        runInTransaction {
            val dao = requireNotNull(dayLogDao)
            val rows = dao.getAll().filter { it.topic == topic && it.at <= now }
            require(rows.isNotEmpty()) { "There are no entries to convert." }
            val today = Schedule.startOfDayMillis(now)
            if (check != null) {
                require(check in rows && Schedule.startOfDayMillis(check.at) == today) { "Select a current entry from today." }
                require(check.sessionId?.let { effortSessionDao.getById(it) } == null) { "That entry is already checked off." }
            }
            habit = createLogHabit(topic, now)
            if (check != null) {
                completeCheckIn(habit, today, check.at, check.what)
                val session = effortSessionDao.getSessionsForDayAndSource(habit.id, today, EffortSource.CHECKIN.ordinal).single()
                dao.update(check.copy(sessionId = session.id))
            }
        }
        return habit
    }

    /** Call inside the same transaction as the check-off to guard against two simultaneous creates. */
    internal suspend fun createLogHabit(topic: LogTopic, now: Long): HabitEntity {
        require(habitDao.getAll().none { !it.deleted && topic.matches(it) }) {
            "A ${topic.title} habit already exists. Check your active and paused habits."
        }
        val icon = when (topic.kind) {
            DayLogKind.SLEEP -> "sleep"
            DayLogKind.WAKE -> "morning"
            DayLogKind.DRINK -> "hydration"
            else -> "nutrition"
        }
        val draft = HabitEntity(title = topic.title, icon = icon, logActivity = topic.key, createdAt = now)
        return draft.copy(id = writeHabit(draft))
    }

    suspend fun forgetLiveAction(habitId: Long) = habitDao.setLiveAction(habitId, null)

    suspend fun addDayLog(entry: DayLogEntity): Long = dayLogDao?.insert(entry) ?: 0L
    suspend fun deleteDayLog(id: Long) { dayLogDao?.delete(id) }
    suspend fun addNote(note: NoteEntity): Long = noteDao?.insert(note) ?: 0L
    suspend fun deleteNote(id: Long) { noteDao?.delete(id) }

    // ── Saved for a practice (Room v22) ──────────────────────────────

    /** Links still waiting for [habitId], oldest first. */
    fun savedLinks(habitId: Long): Flow<List<SavedLinkEntity>> =
        savedLinkDao?.observeOpen(habitId) ?: kotlinx.coroutines.flow.flowOf(emptyList())

    /** Saves [url] for [habitId]; returns its id for Undo. */
    suspend fun saveLink(habitId: Long, title: String, url: String, now: Long = System.currentTimeMillis()): Long =
        savedLinkDao?.insert(SavedLinkEntity(habitId = habitId, title = title.trim(), url = url.trim(), savedAt = now)) ?: 0L

    /** Undo of [saveLink]. */
    suspend fun deleteSavedLink(id: Long) {
        savedLinkDao?.delete(id)
    }

    /** "Done with it": the link stops waiting. Undo passes null. */
    suspend fun setSavedLinkDone(id: Long, doneAt: Long?) {
        savedLinkDao?.setDoneAt(id, doneAt)
    }

    /** Practices saved for, most recent first. */
    suspend fun recentlySavedForHabitIds(): List<Long> = savedLinkDao?.recentHabitIds().orEmpty()

    // ── Weekly focus ─────────────────────────────────────────────────

    /** This week's intention, "" when none. Re-reads when the week turns only
     *  on resubscribe, which is how the Effort screens already behave. */
    fun weeklyFocus(now: Long = System.currentTimeMillis()): Flow<String> =
        planDao?.observeWeeklyFocus(weekStartMillis(now))?.map { it.orEmpty() }
            ?: kotlinx.coroutines.flow.flowOf("")

    suspend fun setWeeklyFocus(text: String, now: Long = System.currentTimeMillis()) {
        planDao?.putWeeklyFocus(WeeklyFocusEntity(weekStartMillis(now), text.trim()))
    }

    /** The focus for the week starting [weekStart] (a Monday at local midnight), "" when none. */
    fun weeklyFocusFor(weekStart: Long): Flow<String> =
        planDao?.observeWeeklyFocus(weekStart)?.map { it.orEmpty() }
            ?: kotlinx.coroutines.flow.flowOf("")

    suspend fun setWeeklyFocusFor(weekStart: Long, text: String) {
        planDao?.putWeeklyFocus(WeeklyFocusEntity(weekStart, text.trim()))
    }

    /**
     * Effort's drift fix: [habit] is planned at [minute] from tomorrow on,
     * today left as it was. Returns the habit as it stood, for Undo.
     */
    suspend fun planFromTomorrow(habit: HabitEntity, minute: Int): HabitEntity {
        val clamped = minute.coerceIn(0, 24 * 60 - 1)
        runInTransaction {
            writeHabit(
                habit.copy(
                    planKind = PlanKind.CLOCK.ordinal,
                    afterHabitId = null,
                    planMinute = clamped,
                    reminderMinutes = habit.reminderMinutes?.let { clamped },
                ),
            )
        }
        return habit
    }

    /** Undo for [planFromTomorrow]: the old plan back from tomorrow. */
    suspend fun undoPlanFromTomorrow(before: HabitEntity) = runInTransaction { writeHabit(before) }

    /**
     * One-time move of the weekly intention out of settings (Room v18). Writes
     * it to this week unless this week already has one. Returns true when the
     * caller may clear the setting.
     */
    suspend fun adoptLegacyWeeklyIntention(text: String, now: Long = System.currentTimeMillis()): Boolean {
        val dao = planDao ?: return false
        if (text.isBlank()) return true
        val week = weekStartMillis(now)
        if (dao.getWeeklyFocus(week) == null) dao.putWeeklyFocus(WeeklyFocusEntity(week, text.trim()))
        return true
    }

    /**
     * Destructive restore: replaces EVERY table with [payload]'s contents in
     * one transaction — either everything applies or nothing does. Insert order
     * respects foreign keys (parents before children).
     */
    suspend fun restoreFromPayload(payload: ExportPayload) {
        runInTransaction {
            // Clear children first so FK CASCADEs don't surprise us mid-clear.
            tagDao.clearTaskTagCrossRefs()
            tagDao.clearHabitTagCrossRefs()
            completionDao?.clearAll()
            countEventDao.clearAll()
            effortSessionDao.clearAll()
            habitDao.clearAllCompletions()
            taskDao.clearAll()
            habitDao.clearAll()
            // Tags too: otherwise local-only tags survive a "replace everything"
            // restore as orphans the backup never contained.
            tagDao.clearAll()

            tagDao.insertAll(payload.tags)
            habitDao.insertAll(payload.habits)
            taskDao.insertAll(payload.tasks)
            habitDao.insertAllCompletions(payload.completions)
            effortSessionDao.insertAll(payload.sessions)
            countEventDao.insertAll(payload.countEvents)
            completionDao?.insertAll(payload.taskCompletions)
            tagDao.insertHabitTagCrossRefs(payload.habitTags)
            tagDao.insertTaskTagCrossRefs(payload.taskTags)

            // Plans: a file from before format 8 gets what the v18 migration
            // gives an old install: one plan per habit
            // from the day it was created. Weekly focus was never in old
            // files, so it stays as it is on the device.
            planDao?.let { dao ->
                dao.clearPlanOverrides()
                dao.clearRestDays()
                dao.clearPlanVersions()
                dao.insertPlanVersions(
                    payload.planVersions
                        ?: payload.habits.map { planVersionOf(it, Schedule.startOfDayMillis(it.createdAt)) },
                )
                dao.insertPlanOverrides(payload.planOverrides)
                dao.insertRestDays(payload.restDays)
                payload.weeklyFocus?.let {
                    dao.clearWeeklyFocus()
                    dao.insertWeeklyFocus(it)
                }
            }
            // Stages: a file from before format 9 gets the four defaults,
            // which its tasks' stage numbers already point at.
            stageDao?.let { dao ->
                dao.clearAll()
                dao.upsertAll(payload.stages?.takeIf { it.isNotEmpty() } ?: DEFAULT_STAGES)
            }
            // Saved links point at the file's habits, so they come from the
            // file too: none for a file from before format 10.
            savedLinkDao?.let { dao ->
                dao.clearAll()
                dao.insertAll(payload.savedLinks.orEmpty())
            }
            // The day log and notes stand on their own: a file from before format 13 leaves the device's as they are.
            payload.dayLog?.let { log -> dayLogDao?.let { dao -> dao.clearAll(); dao.insertAll(log) } }
            payload.notes?.let { notes -> noteDao?.let { dao -> dao.clearAll(); dao.insertAll(notes) } }
        }
    }
}

/** A deleted tag and where it was used, for Undo. */
data class RemovedTag(
    val tag: TagEntity,
    val habitRefs: List<HabitTagCrossRef>,
    val taskRefs: List<TaskTagCrossRef>,
)

/**
 * Tasks taken off the list by Delete or Tidy, with what Undo needs to put them
 * back as they were: their tags, and the Logbook lines and +1s that pointed at them.
 */
data class RemovedTasks(
    val tasks: List<TaskEntity> = emptyList(),
    val tagIds: Map<Long, List<Long>> = emptyMap(),
    /** Logbook line id → its task id. */
    val completionIds: Map<Long, Long> = emptyMap(),
    /** Count event id → its task id. */
    val countEventIds: Map<Long, Long> = emptyMap(),
) {
    val size: Int get() = tasks.size
}
