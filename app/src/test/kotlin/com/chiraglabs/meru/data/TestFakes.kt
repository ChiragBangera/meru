package com.chiraglabs.meru.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

class FakeTaskDao : TaskDao {
    val tasks = linkedMapOf<Long, TaskEntity>()
    private var nextId = 1L
    private val flowEmitter = MutableStateFlow<List<TaskEntity>>(emptyList())

    private fun emit() {
        flowEmitter.value = tasks.values.toList()
    }

    override fun observeAll(): Flow<List<TaskEntity>> = flowEmitter.asStateFlow()
    override suspend fun getById(id: Long): TaskEntity? = tasks[id]
    override suspend fun upsert(task: TaskEntity) {
        val id = if (task.id == 0L) nextId++ else task.id
        nextId = maxOf(nextId, id + 1)
        tasks[id] = task.copy(id = id)
        emit()
    }
    override suspend fun insertNew(task: TaskEntity): Long {
        val id = nextId++
        tasks[id] = task.copy(id = id)
        emit()
        return id
    }
    override suspend fun setDone(id: Long, done: Boolean, now: Long) {
        tasks[id]?.let {
            tasks[id] = it.copy(
                done = done,
                completedAt = if (done) now else null,
                stage = stageFor(done, it.stage),
                updatedAt = now,
            )
        }
        emit()
    }
    override suspend fun setStageMultiple(ids: List<Long>, stage: Int, now: Long) {
        ids.forEach { id -> tasks[id]?.takeIf { !it.done }?.let { tasks[id] = it.copy(stage = stage, updatedAt = now) } }
        emit()
    }
    override suspend fun clearStage(stage: Int) {
        tasks.values.filter { it.stage == stage }.forEach { tasks[it.id] = it.copy(stage = 0) }
        emit()
    }
    override suspend fun setNudge(ids: List<Long>, nudge: Int) {
        ids.forEach { id -> tasks[id]?.let { tasks[id] = it.copy(nudge = nudge) } }
        emit()
    }
    override suspend fun deleteById(id: Long) {
        tasks.remove(id)
        emit()
    }
    override suspend fun deleteByIds(ids: List<Long>) {
        ids.forEach { tasks.remove(it) }
        emit()
    }
    override suspend fun setDoneMultiple(ids: List<Long>, done: Boolean, now: Long) {
        ids.forEach { id ->
            tasks[id]?.let {
                tasks[id] = it.copy(
                    done = done,
                    completedAt = if (done) now else null,
                    updatedAt = now,
                )
            }
        }
        emit()
    }
    override suspend fun setDueDateMultiple(ids: List<Long>, dueAt: Long?, allDay: Boolean, now: Long) {
        ids.forEach { id ->
            tasks[id]?.let { tasks[id] = it.copy(dueAt = dueAt, allDay = allDay, updatedAt = now) }
        }
        emit()
    }

    override suspend fun clearAll() {
        tasks.clear()
        nextId = 1L
        emit()
    }

    override suspend fun insertAll(newTasks: List<TaskEntity>) {
        newTasks.forEach { t ->
            val id = if (t.id == 0L) nextId++ else t.id
            tasks[id] = t.copy(id = id)
        }
        emit()
    }
}

class FakeStageDao(initial: List<StageEntity> = DEFAULT_STAGES) : StageDao {
    val stages = linkedMapOf<Long, StageEntity>().apply { initial.forEach { put(it.id, it) } }
    private val flowEmitter = MutableStateFlow(stages.values.toList())
    private fun emit() {
        flowEmitter.value = stages.values.sortedWith(compareBy({ it.sortOrder }, { it.id }))
    }
    override fun observeAll(): Flow<List<StageEntity>> = flowEmitter.asStateFlow()
    override suspend fun getAll(): List<StageEntity> = stages.values.sortedWith(compareBy({ it.sortOrder }, { it.id }))
    override suspend fun upsertAll(stages: List<StageEntity>) {
        stages.forEach { this.stages[it.id] = it }
        emit()
    }
    override suspend fun delete(id: Long) {
        stages.remove(id)
        emit()
    }
    override suspend fun clearAll() {
        stages.clear()
        emit()
    }
}

class FakeHabitDao : HabitDao {
    val habits = linkedMapOf<Long, HabitEntity>()
    val completions = mutableListOf<CompletionEntity>()
    private var nextHabitId = 1L
    private var nextCompletionId = 1L
    private val habitsEmitter = MutableStateFlow<List<HabitEntity>>(emptyList())
    private val completionsEmitter = MutableStateFlow<List<CompletionEntity>>(emptyList())

    private fun emitHabits() {
        habitsEmitter.value = habits.values.toList()
    }

    private fun emitCompletions() {
        completionsEmitter.value = completions.toList()
    }

    override fun observeAll(): Flow<List<HabitEntity>> =
        habitsEmitter.map { list -> list.filter { !it.deleted && it.pausedAt == null } }
    override fun observePaused(): Flow<List<HabitEntity>> =
        habitsEmitter.map { list -> list.filter { it.pausedAt != null } }
    override fun observeAllIncludingDeleted(): Flow<List<HabitEntity>> = habitsEmitter.asStateFlow()
    override suspend fun getById(id: Long): HabitEntity? = habits[id]
    override suspend fun setLiveAction(id: Long, action: String?) { habits[id]?.let { upsert(it.copy(liveAction = action)) } }
    override suspend fun upsert(habit: HabitEntity) {
        val id = if (habit.id == 0L) nextHabitId++ else habit.id
        habits[id] = habit.copy(id = id)
        emitHabits()
    }
    override suspend fun insertNew(habit: HabitEntity): Long {
        val id = nextHabitId++
        habits[id] = habit.copy(id = id)
        emitHabits()
        return id
    }
    override suspend fun softDelete(id: Long) {
        habits[id]?.let { habits[id] = it.copy(deleted = true) }
        emitHabits()
    }
    override suspend fun restore(id: Long) {
        habits[id]?.let { habits[id] = it.copy(deleted = false) }
        emitHabits()
    }
    override suspend fun setNudge(ids: List<Long>, nudge: Int) {
        ids.forEach { id -> habits[id]?.let { habits[id] = it.copy(nudge = nudge) } }
        emitHabits()
    }
    override suspend fun pause(id: Long, at: Long, resumeAt: Long?) {
        habits[id]?.let { habits[id] = it.copy(pausedAt = at, resumeAt = resumeAt) }
        emitHabits()
    }
    override suspend fun resume(id: Long) {
        habits[id]?.let { habits[id] = it.copy(pausedAt = null, resumeAt = null) }
        emitHabits()
    }
    override suspend fun dueToResume(now: Long) =
        habits.values.filter { !it.deleted && it.pausedAt != null && (it.resumeAt ?: Long.MAX_VALUE) <= now }
    override suspend fun deleteById(id: Long) {
        habits.remove(id)
        emitHabits()
    }
    override fun observeAllCompletions(): Flow<List<CompletionEntity>> = completionsEmitter.asStateFlow()
    override suspend fun insertCompletion(completion: CompletionEntity): Long {
        // Mirror UNIQUE(habitId, day) + INSERT OR IGNORE: duplicates are dropped.
        if (completions.any { it.habitId == completion.habitId && it.day == completion.day }) {
            return -1L
        }
        val id = nextCompletionId++
        completions += completion.copy(id = id)
        emitCompletions()
        return id
    }
    override suspend fun upsertCompletion(completion: CompletionEntity) {
        val idx = completions.indexOfFirst { it.habitId == completion.habitId && it.day == completion.day }
        if (idx >= 0) {
            completions[idx] = completion.copy(id = completions[idx].id)
        } else {
            completions += completion.copy(id = nextCompletionId++)
        }
        emitCompletions()
    }
    override suspend fun completionForDay(habitId: Long, day: Long): CompletionEntity? =
        completions.filter { it.habitId == habitId && it.day == day }.maxByOrNull { it.id }
    override suspend fun deleteForDay(habitId: Long, day: Long) {
        completions.removeAll { it.habitId == habitId && it.day == day }
        emitCompletions()
    }
    override suspend fun getAll(): List<HabitEntity> = habits.values.toList()
    override suspend fun deleteCompletionsForHabit(habitId: Long) {
        completions.removeAll { it.habitId == habitId }
        emitCompletions()
    }

    override suspend fun clearAll() {
        habits.clear()
        nextHabitId = 1L
        emitHabits()
    }

    override suspend fun insertAll(newHabits: List<HabitEntity>) {
        newHabits.forEach { h ->
            val id = if (h.id == 0L) nextHabitId++ else h.id
            habits[id] = h.copy(id = id)
        }
        emitHabits()
    }

    override suspend fun clearAllCompletions() {
        completions.clear()
        nextCompletionId = 1L
        emitCompletions()
    }

    override suspend fun insertAllCompletions(newCompletions: List<CompletionEntity>) {
        newCompletions.forEach { c ->
            completions.removeAll { it.id == c.id }
            completions += c
        }
        emitCompletions()
    }
}

class FakeEffortSessionDao : EffortSessionDao {
    val sessions = mutableListOf<EffortSessionEntity>()
    private var nextId = 1L
    override suspend fun anySince(habitId: Long, day: Long, from: Long): Boolean =
        sessions.any { it.habitId == habitId && it.day == day && it.startedAt >= from }
    private val sessionsEmitter = MutableStateFlow<List<EffortSessionEntity>>(emptyList())

    private fun emit() {
        sessionsEmitter.value = sessions.toList()
    }

    override fun observeAll(): Flow<List<EffortSessionEntity>> = sessionsEmitter.asStateFlow()
    override fun observeByHabit(habitId: Long): Flow<List<EffortSessionEntity>> =
        sessionsEmitter.map { list -> list.filter { it.habitId == habitId } }
    override suspend fun insert(session: EffortSessionEntity): Long {
        val id = nextId++
        sessions += session.copy(id = id)
        emit()
        return id
    }
    override suspend fun retimeCheck(id: Long, at: Long) {
        val idx = sessions.indexOfFirst { it.id == id }
        if (idx >= 0) sessions[idx] = sessions[idx].copy(startedAt = at, endedAt = at)
        emit()
    }
    override suspend fun updateNote(id: Long, note: String) {
        val idx = sessions.indexOfFirst { it.id == id }
        if (idx >= 0) sessions[idx] = sessions[idx].copy(note = note)
        emit()
    }
    override suspend fun sanitizeNonMinutesSessions() = Unit
    override suspend fun deleteForDayAndSource(habitId: Long, day: Long, source: Int) {
        sessions.removeAll { it.habitId == habitId && it.day == day && it.source == source }
        emit()
    }
    override suspend fun deleteForDaySourceAndNote(habitId: Long, day: Long, source: Int, note: String) {
        sessions.removeAll { it.habitId == habitId && it.day == day && it.source == source && it.note == note }
        emit()
    }
    override suspend fun deleteSessionsForHabit(habitId: Long) {
        sessions.removeAll { it.habitId == habitId }
        emit()
    }
    override suspend fun deleteAt(habitId: Long, startedAt: Long) {
        sessions.removeAll { it.habitId == habitId && it.startedAt == startedAt }
        emit()
    }
    override suspend fun getById(id: Long): EffortSessionEntity? =
        sessions.firstOrNull { it.id == id }
    override suspend fun getSessionsForDayAndSource(habitId: Long, day: Long, source: Int): List<EffortSessionEntity> =
        sessions.filter { it.habitId == habitId && it.day == day && it.source == source }
            .sortedWith(compareByDescending<EffortSessionEntity> { it.startedAt }.thenByDescending { it.id })
    override suspend fun deleteById(id: Long) {
        sessions.removeAll { it.id == id }
        emit()
    }
    override suspend fun updateMinutes(id: Long, minutes: Double) {
        val idx = sessions.indexOfFirst { it.id == id }
        if (idx >= 0) sessions[idx] = sessions[idx].copy(minutes = minutes)
        emit()
    }

    override suspend fun clearAll() {
        sessions.clear()
        nextId = 1L
        emit()
    }

    override suspend fun insertAll(newSessions: List<EffortSessionEntity>) {
        newSessions.forEach { s ->
            sessions.removeAll { it.id == s.id }
            sessions += s
        }
        emit()
    }
}

class FakeTagDao : TagDao {
    val tags = linkedMapOf<Long, TagEntity>()
    val habitTags = mutableListOf<HabitTagCrossRef>()
    val taskTags = mutableListOf<TaskTagCrossRef>()
    private var nextTagId = 1L
    private val tagsEmitter = MutableStateFlow<List<TagEntity>>(emptyList())
    private val habitTagsEmitter = MutableStateFlow<List<HabitTagCrossRef>>(emptyList())
    private val taskTagsEmitter = MutableStateFlow<List<TaskTagCrossRef>>(emptyList())

    private fun emitTags() {
        tagsEmitter.value = tags.values.sortedBy { it.name.lowercase() }
    }
    private fun emitHabitTags() {
        habitTagsEmitter.value = habitTags.toList()
    }
    private fun emitTaskTags() {
        taskTagsEmitter.value = taskTags.toList()
    }

    override fun observeAll(): Flow<List<TagEntity>> = tagsEmitter.asStateFlow()
    suspend fun getAll(): List<TagEntity> = tags.values.sortedBy { it.name.lowercase() }
    override suspend fun getById(id: Long): TagEntity? = tags[id]
    override suspend fun findByNormalizedName(normalizedName: String): TagEntity? =
        tags.values.firstOrNull { it.normalizedName == normalizedName }

    override suspend fun insert(tag: TagEntity): Long {
        val existing = findByNormalizedName(tag.normalizedName)
        if (existing != null) return -1L
        val id = if (tag.id == 0L) nextTagId++ else tag.id
        val newTag = tag.copy(id = id)
        tags[id] = newTag
        emitTags()
        return id
    }

    suspend fun upsert(tag: TagEntity): Long {
        val id = if (tag.id == 0L) nextTagId++ else tag.id
        val newTag = tag.copy(id = id)
        tags[id] = newTag
        emitTags()
        return id
    }

    override suspend fun rename(id: Long, name: String, normalizedName: String) {
        tags[id]?.let {
            tags[id] = it.copy(name = name, normalizedName = normalizedName)
            emitTags()
        }
    }

    override suspend fun updateColor(id: Long, colorKey: String?) {
        tags[id]?.let {
            tags[id] = it.copy(colorKey = colorKey)
            emitTags()
        }
    }

    override suspend fun updateIcon(id: Long, icon: String?) {
        tags[id]?.let {
            tags[id] = it.copy(icon = icon)
            emitTags()
        }
    }

    override suspend fun deleteById(id: Long) {
        tags.remove(id)
        habitTags.removeAll { it.tagId == id }
        taskTags.removeAll { it.tagId == id }
        emitTags()
        emitHabitTags()
        emitTaskTags()
    }

    override fun observeHabitTags(): Flow<List<HabitTagCrossRef>> = habitTagsEmitter.asStateFlow()
    override fun observeTaskTags(): Flow<List<TaskTagCrossRef>> = taskTagsEmitter.asStateFlow()

    override suspend fun getTagsForHabit(habitId: Long): List<TagEntity> {
        val tagIds = habitTags.filter { it.habitId == habitId }.map { it.tagId }.toSet()
        return tags.values.filter { it.id in tagIds }.sortedBy { it.name.lowercase() }
    }

    override suspend fun getTagsForTask(taskId: Long): List<TagEntity> {
        val tagIds = taskTags.filter { it.taskId == taskId }.map { it.tagId }.toSet()
        return tags.values.filter { it.id in tagIds }.sortedBy { it.name.lowercase() }
    }

    override suspend fun insertHabitTagCrossRefs(crossRefs: List<HabitTagCrossRef>) {
        crossRefs.forEach { crossRef ->
            if (habitTags.none { it.habitId == crossRef.habitId && it.tagId == crossRef.tagId }) habitTags += crossRef
        }
        emitHabitTags()
    }

    override suspend fun deleteHabitTagCrossRefs(habitId: Long) {
        habitTags.removeAll { it.habitId == habitId }
        emitHabitTags()
    }

    override suspend fun insertTaskTagCrossRefs(crossRefs: List<TaskTagCrossRef>) {
        crossRefs.forEach { crossRef ->
            if (taskTags.none { it.taskId == crossRef.taskId && it.tagId == crossRef.tagId }) taskTags += crossRef
        }
        emitTaskTags()
    }

    override suspend fun deleteTaskTagCrossRefs(taskId: Long) {
        taskTags.removeAll { it.taskId == taskId }
        emitTaskTags()
    }

    override suspend fun removeTagFromTasks(taskIds: List<Long>, tagId: Long) {
        taskTags.removeAll { it.taskId in taskIds && it.tagId == tagId }
        emitTaskTags()
    }

    override suspend fun clearAll() {
        tags.clear()
        nextTagId = 1L
        emitTags()
    }

    override suspend fun insertAll(newTags: List<TagEntity>) {
        newTags.forEach { t ->
            val id = if (t.id == 0L) nextTagId++ else t.id
            tags[id] = t.copy(id = id)
        }
        emitTags()
    }

    override suspend fun clearHabitTagCrossRefs() {
        habitTags.clear()
        emitHabitTags()
    }

    override suspend fun clearTaskTagCrossRefs() {
        taskTags.clear()
        emitTaskTags()
    }
}

class FakeCountEventDao : CountEventDao {
    val events = mutableListOf<CountEventEntity>()
    private var nextId = 1L
    override suspend fun sumOn(habitId: Long, day: Long): Double =
        events.filter { it.habitId == habitId && it.day == day }.sumOf { it.amount }
    private val eventsEmitter = MutableStateFlow<List<CountEventEntity>>(emptyList())

    private fun emit() {
        eventsEmitter.value = events.sortedByDescending { it.createdAt }
    }

    override fun observeAll(): Flow<List<CountEventEntity>> = eventsEmitter.asStateFlow()
    override fun observeByHabit(habitId: Long): Flow<List<CountEventEntity>> =
        eventsEmitter.map { list -> list.filter { it.habitId == habitId } }

    suspend fun getEventsForHabit(habitId: Long): List<CountEventEntity> =
        events.filter { it.habitId == habitId }.sortedByDescending { it.createdAt }

    override suspend fun insert(event: CountEventEntity): Long {
        // Mirror UNIQUE(habitId, sourceTaskId): same task credits a habit once.
        // NULL sourceTaskId (manual/correction) is never conflicting.
        if (event.sourceTaskId != null && events.any { it.habitId == event.habitId && it.sourceTaskId == event.sourceTaskId }) {
            return -1L
        }
        val id = if (event.id == 0L) nextId++ else event.id
        val newEvent = event.copy(id = id)
        events += newEvent
        emit()
        return id
    }

    override suspend fun insertAll(newEvents: List<CountEventEntity>) {
        newEvents.forEach { insert(it) }
    }

    override suspend fun deleteForHabit(habitId: Long) {
        events.removeAll { it.habitId == habitId }
        emit()
    }

    override suspend fun deleteForDay(habitId: Long, day: Long) {
        events.removeAll { it.habitId == habitId && it.day == day }
        emit()
    }

    override suspend fun getAt(habitIds: List<Long>, at: Long, source: Int): List<CountEventEntity> =
        events.filter { it.habitId in habitIds && it.createdAt == at && it.source == source }

    override suspend fun deleteById(id: Long) {
        events.removeAll { it.id == id }
        emit()
    }

    override suspend fun getBySourceTasks(taskIds: List<Long>): List<CountEventEntity> =
        events.filter { it.sourceTaskId != null && it.sourceTaskId in taskIds }

    override suspend fun relink(id: Long, taskId: Long) {
        val i = events.indexOfFirst { it.id == id }
        if (i >= 0) events[i] = events[i].copy(sourceTaskId = taskId)
        emit()
    }

    override suspend fun clearAll() {
        events.clear()
        nextId = 1L
        emit()
    }

    override fun observeTotalForHabit(habitId: Long): Flow<Double> =
        eventsEmitter.map { list -> list.filter { it.habitId == habitId }.sumOf { it.amount } }

}

class FakeTaskCompletionDao : TaskCompletionDao {
    val completions = mutableListOf<TaskCompletionEntity>()
    private var nextId = 1L
    private val emitter = MutableStateFlow<List<TaskCompletionEntity>>(emptyList())

    private fun emit() {
        emitter.value = completions.sortedByDescending { it.completedAt }
    }

    override fun observeAll(): Flow<List<TaskCompletionEntity>> = emitter.asStateFlow()

    override suspend fun insert(completion: TaskCompletionEntity): Long {
        // Enforce UNIQUE index on taskId (idempotency of the record)
        if (completion.taskId != null && completions.any { it.taskId == completion.taskId }) {
            return -1L
        }
        val id = if (completion.id == 0L) nextId++ else completion.id
        completions += completion.copy(id = id)
        emit()
        return id
    }

    override suspend fun deleteOlderThan(cutoff: Long) {
        completions.removeAll { it.completedAt < cutoff }
        emit()
    }

    override suspend fun deleteTick(taskId: Long, at: Long) {
        completions.removeAll { it.taskId == taskId && it.completedAt == at }
        emit()
    }

    override suspend fun getForTasks(taskIds: List<Long>): List<TaskCompletionEntity> =
        completions.filter { it.taskId != null && it.taskId in taskIds }

    override suspend fun relink(id: Long, taskId: Long) {
        val i = completions.indexOfFirst { it.id == id }
        if (i >= 0) completions[i] = completions[i].copy(taskId = taskId)
        emit()
    }

    suspend fun count(): Int = completions.size

    override suspend fun clearAll() {
        completions.clear()
        nextId = 1L
        emit()
    }

    override suspend fun insertAll(newCompletions: List<TaskCompletionEntity>) {
        // REPLACE semantics: a restored logbook entry replaces any row with the same id.
        newCompletions.forEach { c ->
            completions.removeAll { it.id == c.id }
            completions += c
        }
        emit()
    }
}

class FakeSavedLinkDao(initial: List<SavedLinkEntity> = emptyList()) : SavedLinkDao {
    val links = linkedMapOf<Long, SavedLinkEntity>().apply { initial.forEach { put(it.id, it) } }
    private var nextId = (links.keys.maxOrNull() ?: 0L) + 1
    private val flowEmitter = MutableStateFlow(links.values.toList())
    private fun emit() {
        flowEmitter.value = links.values.toList()
    }
    override fun observeOpen(habitId: Long): Flow<List<SavedLinkEntity>> = flowEmitter.asStateFlow().map { all ->
        all.filter { it.habitId == habitId && it.doneAt == null }.sortedWith(compareBy({ it.savedAt }, { it.id }))
    }
    override suspend fun recentHabitIds(): List<Long> =
        links.values.groupBy { it.habitId }.entries.sortedByDescending { e -> e.value.maxOf { it.savedAt } }.map { it.key }
    override suspend fun getAll(): List<SavedLinkEntity> = links.values.sortedBy { it.id }
    override suspend fun insert(link: SavedLinkEntity): Long {
        val id = if (link.id == 0L) nextId++ else link.id
        links[id] = link.copy(id = id)
        emit()
        return id
    }
    override suspend fun insertAll(links: List<SavedLinkEntity>) {
        links.forEach { insert(it) }
    }
    override suspend fun setDoneAt(id: Long, doneAt: Long?) {
        links[id]?.let { links[id] = it.copy(doneAt = doneAt) }
        emit()
    }
    override suspend fun delete(id: Long) {
        links.remove(id)
        emit()
    }
    override suspend fun clearAll() {
        links.clear()
        emit()
    }
}
