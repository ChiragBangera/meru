package com.chiraglabs.meru.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY done ASC, isPinned DESC, sortOrder ASC, (dueAt IS NULL) ASC, dueAt ASC, priority DESC, createdAt DESC")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TaskEntity?

    @Upsert
    suspend fun upsert(task: TaskEntity)

    /** Insert-only; returns the generated row id (0 is never returned). */
    @androidx.room.Insert
    suspend fun insertNew(task: TaskEntity): Long

    @Query("UPDATE tasks SET done = :done, completedAt = CASE WHEN :done THEN :now ELSE NULL END, stage = CASE WHEN :done THEN 3 WHEN stage = 3 THEN 0 ELSE stage END, updatedAt = :now WHERE id = :id")
    suspend fun setDone(id: Long, done: Boolean, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM tasks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("UPDATE tasks SET done = :done, completedAt = CASE WHEN :done THEN :now ELSE NULL END, stage = CASE WHEN :done THEN 3 WHEN stage = 3 THEN 0 ELSE stage END, updatedAt = :now WHERE id IN (:ids)")
    suspend fun setDoneMultiple(ids: List<Long>, done: Boolean, now: Long = System.currentTimeMillis())

    @Query("UPDATE tasks SET dueAt = :dueAt, allDay = :allDay, updatedAt = :now WHERE id IN (:ids)")
    suspend fun setDueDateMultiple(ids: List<Long>, dueAt: Long?, allDay: Boolean, now: Long = System.currentTimeMillis())

    /** Board: put open tasks in [stage]. Done is reached through [setDone], never here. */
    @Query("UPDATE tasks SET stage = :stage, updatedAt = :now WHERE id IN (:ids) AND done = 0")
    suspend fun setStageMultiple(ids: List<Long>, stage: Int, now: Long = System.currentTimeMillis())

    /** A deleted stage's tasks go to Next. */
    @Query("UPDATE tasks SET stage = 0 WHERE stage = :stage")
    suspend fun clearStage(stage: Int)

    /** How Meru nudges these tasks (Hand over): 0 Quiet, 1 Normal. */
    @Query("UPDATE tasks SET nudge = :nudge WHERE id IN (:ids)")
    suspend fun setNudge(ids: List<Long>, nudge: Int)

    // ── Backup restore (bulk) ───────────────────────────────────────────
    @Query("DELETE FROM tasks")
    suspend fun clearAll()

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun insertAll(tasks: List<TaskEntity>)
}

/** The Board's named columns (Room v21). */
@Dao
interface StageDao {
    @Query("SELECT * FROM stages ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<StageEntity>>

    @Query("SELECT * FROM stages ORDER BY sortOrder ASC, id ASC")
    suspend fun getAll(): List<StageEntity>

    @Upsert
    suspend fun upsertAll(stages: List<StageEntity>)

    @Query("DELETE FROM stages WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM stages")
    suspend fun clearAll()
}

@Dao
interface HabitDao {
    @Query("SELECT * FROM habits WHERE deleted = 0 AND pausedAt IS NULL ORDER BY sortOrder ASC, createdAt ASC")
    fun observeAll(): Flow<List<HabitEntity>>

    @Query("SELECT * FROM habits WHERE deleted = 0 AND pausedAt IS NOT NULL ORDER BY pausedAt DESC")
    fun observePaused(): Flow<List<HabitEntity>>

    @Query("SELECT * FROM habits ORDER BY createdAt ASC")
    fun observeAllIncludingDeleted(): Flow<List<HabitEntity>>

    @Query("UPDATE habits SET liveAction = :action WHERE id = :id")
    suspend fun setLiveAction(id: Long, action: String?)

    @Query("SELECT * FROM habits WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): HabitEntity?

    @Upsert
    suspend fun upsert(habit: HabitEntity)

    /** Insert-only; returns the generated row id (0 is never returned). */
    @androidx.room.Insert
    suspend fun insertNew(habit: HabitEntity): Long

    @Query("UPDATE habits SET deleted = 1 WHERE id = :id")
    suspend fun softDelete(id: Long)

    @Query("UPDATE habits SET deleted = 0 WHERE id = :id")
    suspend fun restore(id: Long)

    /** How Meru nudges these habits (Hand over): 0 Quiet, 1 Normal, 2 Firm. */
    @Query("UPDATE habits SET nudge = :nudge WHERE id IN (:ids)")
    suspend fun setNudge(ids: List<Long>, nudge: Int)

    @Query("UPDATE habits SET pausedAt = :at, resumeAt = :resumeAt WHERE id = :id")
    suspend fun pause(id: Long, at: Long, resumeAt: Long?)

    @Query("UPDATE habits SET pausedAt = NULL, resumeAt = NULL WHERE id = :id")
    suspend fun resume(id: Long)

    @Query("SELECT * FROM habits WHERE deleted = 0 AND pausedAt IS NOT NULL AND resumeAt IS NOT NULL AND resumeAt <= :now")
    suspend fun dueToResume(now: Long): List<HabitEntity>

    @Query("DELETE FROM habits WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM habit_completions")
    fun observeAllCompletions(): Flow<List<CompletionEntity>>

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun insertCompletion(completion: CompletionEntity): Long

    @Upsert
    suspend fun upsertCompletion(completion: CompletionEntity)

    @Query("SELECT * FROM habit_completions WHERE habitId = :habitId AND day = :day ORDER BY id DESC LIMIT 1")
    suspend fun completionForDay(habitId: Long, day: Long): CompletionEntity?

    @Query("DELETE FROM habit_completions WHERE habitId = :habitId AND day = :day")
    suspend fun deleteForDay(habitId: Long, day: Long)

    @Query("SELECT * FROM habits")
    suspend fun getAll(): List<HabitEntity>

    @Query("DELETE FROM habit_completions WHERE habitId = :habitId")
    suspend fun deleteCompletionsForHabit(habitId: Long)

    // ── Backup restore (bulk) ───────────────────────────────────────────
    @Query("DELETE FROM habits")
    suspend fun clearAll()

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun insertAll(habits: List<HabitEntity>)

    @Query("DELETE FROM habit_completions")
    suspend fun clearAllCompletions()

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun insertAllCompletions(completions: List<CompletionEntity>)
}

@Dao
interface EffortSessionDao {
    @Query("SELECT * FROM effort_sessions")
    fun observeAll(): Flow<List<EffortSessionEntity>>

    @Query("SELECT * FROM effort_sessions WHERE habitId = :habitId ORDER BY startedAt DESC")
    fun observeByHabit(habitId: Long): Flow<List<EffortSessionEntity>>

    @androidx.room.Insert
    suspend fun insert(session: EffortSessionEntity): Long

    @Query("UPDATE effort_sessions SET startedAt = :at, endedAt = :at WHERE id = :id")
    suspend fun retimeCheck(id: Long, at: Long)

    @Query("UPDATE effort_sessions SET note = :note WHERE id = :id")
    suspend fun updateNote(id: Long, note: String)

    // Touches only rows still wrong: an UPDATE that changes nothing fires no
    // invalidation, so the start-up sweep doesn't reload every effort observer.
    @Query("UPDATE effort_sessions SET minutes = 0.0 WHERE minutes != 0.0 AND habitId IN (SELECT id FROM habits WHERE trackingMode != 2)")
    suspend fun sanitizeNonMinutesSessions()

    /** Deletes only the auto-written check-in marker session for the day;
     *  timer and manual sessions are real effort and must survive. */
    @Query("DELETE FROM effort_sessions WHERE habitId = :habitId AND day = :day AND source = :source")
    suspend fun deleteForDayAndSource(habitId: Long, day: Long, source: Int)

    @Query("DELETE FROM effort_sessions WHERE habitId = :habitId AND day = :day AND source = :source AND note = :note")
    suspend fun deleteForDaySourceAndNote(habitId: Long, day: Long, source: Int, note: String)

    @Query("DELETE FROM effort_sessions WHERE habitId = :habitId")
    suspend fun deleteSessionsForHabit(habitId: Long)

    /** The session a finished task's +1 logged at [startedAt]. */
    @Query("DELETE FROM effort_sessions WHERE habitId = :habitId AND startedAt = :startedAt")
    suspend fun deleteAt(habitId: Long, startedAt: Long)

    @Query("SELECT * FROM effort_sessions WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): EffortSessionEntity?

    @Query("SELECT * FROM effort_sessions WHERE habitId = :habitId AND day = :day AND source = :source ORDER BY startedAt DESC, id DESC")
    suspend fun getSessionsForDayAndSource(habitId: Long, day: Long, source: Int): List<EffortSessionEntity>

    @Query("DELETE FROM effort_sessions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE effort_sessions SET minutes = :minutes WHERE id = :id")
    suspend fun updateMinutes(id: Long, minutes: Double)

    // ── Backup restore (bulk) ───────────────────────────────────────────
    @Query("DELETE FROM effort_sessions")
    suspend fun clearAll()

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun insertAll(sessions: List<EffortSessionEntity>)
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TagEntity?

    @Query("SELECT * FROM tags WHERE normalizedName = :normalizedName LIMIT 1")
    suspend fun findByNormalizedName(normalizedName: String): TagEntity?

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun insert(tag: TagEntity): Long

    @Query("UPDATE tags SET name = :name, normalizedName = :normalizedName WHERE id = :id")
    suspend fun rename(id: Long, name: String, normalizedName: String)

    @Query("UPDATE tags SET colorKey = :colorKey WHERE id = :id")
    suspend fun updateColor(id: Long, colorKey: String?)

    @Query("UPDATE tags SET icon = :icon WHERE id = :id")
    suspend fun updateIcon(id: Long, icon: String?)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM habit_tag_cross_ref")
    fun observeHabitTags(): Flow<List<HabitTagCrossRef>>

    @Query("SELECT * FROM task_tag_cross_ref")
    fun observeTaskTags(): Flow<List<TaskTagCrossRef>>

    @Query("SELECT t.* FROM tags t INNER JOIN habit_tag_cross_ref h ON t.id = h.tagId WHERE h.habitId = :habitId ORDER BY t.name COLLATE NOCASE ASC")
    suspend fun getTagsForHabit(habitId: Long): List<TagEntity>

    @Query("SELECT t.* FROM tags t INNER JOIN task_tag_cross_ref k ON t.id = k.tagId WHERE k.taskId = :taskId ORDER BY t.name COLLATE NOCASE ASC")
    suspend fun getTagsForTask(taskId: Long): List<TagEntity>

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun insertHabitTagCrossRefs(crossRefs: List<HabitTagCrossRef>)

    @Query("DELETE FROM habit_tag_cross_ref WHERE habitId = :habitId")
    suspend fun deleteHabitTagCrossRefs(habitId: Long)

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun insertTaskTagCrossRefs(crossRefs: List<TaskTagCrossRef>)

    @Query("DELETE FROM task_tag_cross_ref WHERE taskId = :taskId")
    suspend fun deleteTaskTagCrossRefs(taskId: Long)

    @Query("DELETE FROM task_tag_cross_ref WHERE taskId IN (:taskIds) AND tagId = :tagId")
    suspend fun removeTagFromTasks(taskIds: List<Long>, tagId: Long)

    // ── Backup restore (bulk) ───────────────────────────────────────────
    @Query("DELETE FROM tags")
    suspend fun clearAll()

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun insertAll(tags: List<TagEntity>)

    @Query("DELETE FROM habit_tag_cross_ref")
    suspend fun clearHabitTagCrossRefs()

    @Query("DELETE FROM task_tag_cross_ref")
    suspend fun clearTaskTagCrossRefs()
}

@Dao
interface CountEventDao {
    @Query("SELECT * FROM count_events ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<CountEventEntity>>

    @Query("SELECT * FROM count_events WHERE habitId = :habitId ORDER BY createdAt DESC")
    fun observeByHabit(habitId: Long): Flow<List<CountEventEntity>>

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun insert(event: CountEventEntity): Long

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun insertAll(events: List<CountEventEntity>)

    @Query("DELETE FROM count_events WHERE habitId = :habitId")
    suspend fun deleteForHabit(habitId: Long)

    @Query("DELETE FROM count_events WHERE habitId = :habitId AND day = :day")
    suspend fun deleteForDay(habitId: Long, day: Long)

    /** What a finished task added to its linked habits at [at]. */
    @Query("SELECT * FROM count_events WHERE habitId IN (:habitIds) AND createdAt = :at AND source = :source")
    suspend fun getAt(habitIds: List<Long>, at: Long, source: Int): List<CountEventEntity>

    @Query("DELETE FROM count_events WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM count_events WHERE sourceTaskId IN (:taskIds)")
    suspend fun getBySourceTasks(taskIds: List<Long>): List<CountEventEntity>

    @Query("UPDATE count_events SET sourceTaskId = :taskId WHERE id = :id")
    suspend fun relink(id: Long, taskId: Long)

    @Query("DELETE FROM count_events")
    suspend fun clearAll()

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM count_events WHERE habitId = :habitId")
    fun observeTotalForHabit(habitId: Long): Flow<Double>
}

@Dao
interface TaskCompletionDao {
    @Query("SELECT * FROM task_completions ORDER BY completedAt DESC")
    fun observeAll(): Flow<List<TaskCompletionEntity>>

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun insert(completion: TaskCompletionEntity): Long

    @Query("DELETE FROM task_completions WHERE completedAt < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)

    /** Undo of a tick: the line that tick wrote (an older line for the task stays). */
    @Query("DELETE FROM task_completions WHERE taskId = :taskId AND completedAt = :at")
    suspend fun deleteTick(taskId: Long, at: Long)

    @Query("SELECT * FROM task_completions WHERE taskId IN (:taskIds)")
    suspend fun getForTasks(taskIds: List<Long>): List<TaskCompletionEntity>

    /** Undo of a delete: the line points at its task again. */
    @Query("UPDATE task_completions SET taskId = :taskId WHERE id = :id")
    suspend fun relink(id: Long, taskId: Long)

    // ── Backup restore (bulk) ───────────────────────────────────────────
    @Query("DELETE FROM task_completions")
    suspend fun clearAll()

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun insertAll(completions: List<TaskCompletionEntity>)
}

/** Moments, plan versions, overrides, rest days and weekly focus (Room v18). */
@Dao
interface PlanDao {
    @Query("SELECT * FROM moments ORDER BY sortOrder ASC, minuteOfDay ASC")
    fun observeMoments(): Flow<List<MomentEntity>>

    @Query("SELECT * FROM moments ORDER BY sortOrder ASC, minuteOfDay ASC")
    suspend fun getMoments(): List<MomentEntity>

    @Query("SELECT * FROM habit_plan_versions ORDER BY habitId ASC, fromDay ASC")
    fun observePlanVersions(): Flow<List<HabitPlanVersionEntity>>

    @Query("SELECT * FROM habit_plan_versions ORDER BY habitId ASC, fromDay ASC")
    suspend fun getPlanVersions(): List<HabitPlanVersionEntity>

    @Query("SELECT * FROM habit_plan_versions WHERE habitId = :habitId ORDER BY fromDay DESC LIMIT 1")
    suspend fun latestPlanVersion(habitId: Long): HabitPlanVersionEntity?

    /** Replaces a version that starts the same day (unique habitId + fromDay). */
    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun putPlanVersion(version: HabitPlanVersionEntity)

    @Upsert
    suspend fun putMoment(moment: MomentEntity): Long

    @Query("DELETE FROM moments WHERE id = :id")
    suspend fun deleteMoment(id: Long)

    @Query("SELECT * FROM plan_overrides")
    fun observePlanOverrides(): Flow<List<PlanOverrideEntity>>

    @Query("SELECT * FROM plan_overrides")
    suspend fun getPlanOverrides(): List<PlanOverrideEntity>

    /** Replaces the row for the same habit, day and kind (unique habitId + day + extra). */
    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun putPlanOverride(override: PlanOverrideEntity)

    @Query("SELECT * FROM plan_overrides WHERE habitId = :habitId AND day = :day AND extra = :extra LIMIT 1")
    suspend fun getPlanOverride(habitId: Long, day: Long, extra: Boolean): PlanOverrideEntity?

    @Query("DELETE FROM plan_overrides WHERE habitId = :habitId AND day = :day AND extra = :extra")
    suspend fun deletePlanOverride(habitId: Long, day: Long, extra: Boolean)

    @Query("SELECT * FROM plan_overrides WHERE day = :day")
    suspend fun getPlanOverridesForDay(day: Long): List<PlanOverrideEntity>

    @Query("SELECT * FROM rest_days")
    fun observeRestDays(): Flow<List<RestDayEntity>>

    @Query("SELECT * FROM rest_days")
    suspend fun getRestDays(): List<RestDayEntity>

    @androidx.room.Insert
    suspend fun insertRestDay(day: RestDayEntity)

    @Query("DELETE FROM rest_days WHERE day = :day AND habitId IS NULL")
    suspend fun clearWholeRestDay(day: Long)

    @Query("DELETE FROM rest_days WHERE habitId = :habitId AND day >= :from AND day < :until")
    suspend fun clearHabitRestDays(habitId: Long, from: Long, until: Long)

    @Query("SELECT text FROM weekly_focus WHERE weekStart = :weekStart LIMIT 1")
    fun observeWeeklyFocus(weekStart: Long): Flow<String?>

    @Query("SELECT * FROM weekly_focus WHERE weekStart = :weekStart LIMIT 1")
    suspend fun getWeeklyFocus(weekStart: Long): WeeklyFocusEntity?

    @Query("SELECT * FROM weekly_focus ORDER BY weekStart ASC")
    suspend fun getAllWeeklyFocus(): List<WeeklyFocusEntity>

    @Upsert
    suspend fun putWeeklyFocus(focus: WeeklyFocusEntity)

    // ── Backup restore (bulk) ───────────────────────────────────────────
    @Query("DELETE FROM moments")
    suspend fun clearMoments()

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun insertMoments(moments: List<MomentEntity>)

    @Query("DELETE FROM habit_plan_versions")
    suspend fun clearPlanVersions()

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun insertPlanVersions(versions: List<HabitPlanVersionEntity>)

    @Query("DELETE FROM plan_overrides")
    suspend fun clearPlanOverrides()

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun insertPlanOverrides(overrides: List<PlanOverrideEntity>)

    @Query("DELETE FROM rest_days")
    suspend fun clearRestDays()

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun insertRestDays(days: List<RestDayEntity>)

    @Query("DELETE FROM weekly_focus")
    suspend fun clearWeeklyFocus()

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun insertWeeklyFocus(focus: List<WeeklyFocusEntity>)
}
