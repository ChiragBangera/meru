package com.chiraglabs.meru.ui.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.checklistProgress
import com.chiraglabs.meru.data.decodeChecklist
import com.chiraglabs.meru.data.hasChecklistFeature
import com.chiraglabs.meru.settings.SettingsStore
import com.chiraglabs.meru.settings.TaskGroupBy
import com.chiraglabs.meru.settings.TaskPinPlacement
import com.chiraglabs.meru.settings.TaskSortMode
import com.chiraglabs.meru.data.TrackingMode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One immutable accomplishment record as displayed in the Logbook. */
data class LogbookEntry(
    val id: Long,
    val taskId: Long?,
    val title: String,
    val prioritySnapshot: Int,
    val completedAt: Long,
    /** The detail line kept at the tick ([com.chiraglabs.meru.data.LogbookDetail]); older entries a checklist digest. */
    val detail: String? = null,
)

data class TasksUiState(
    /** Every open task plus today's done ones; [TaskList.sections] places them. */
    val rows: List<TaskUi> = emptyList(),
    /** Done today, newest first: the Done today fold. */
    val doneToday: List<TaskUi> = emptyList(),
    val today: java.time.LocalDate = java.time.LocalDate.now(),
    val yesterdayCompletedCount: Int = 0,
    val allCompletedCount: Int = 0,
    /** Every Logbook entry, newest first. */
    val logbook: List<LogbookEntry> = emptyList(),
    /** Finished task rows still on the list, for Tidy: all, and those older than 30 days. */
    val finishedCount: Int = 0,
    val finishedOldCount: Int = 0,
    val tags: List<TagEntity> = emptyList(),
    val options: TaskListOptions = TaskListOptions(),
    val showCompletedToday: Boolean = true,
    val showNotesPreview: Boolean = true,
    val isLoading: Boolean = false,
) {
    val openCount: Int get() = rows.count { !it.task.done }
    val isEmpty: Boolean get() = rows.isEmpty() && allCompletedCount == 0
}

class TasksViewModel(
    private val repository: Repository,
    private val settingsStore: SettingsStore? = null,
    private val computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
    clockFlow: Flow<Long>? = null,
) : ViewModel() {

    // A minute tick keeps Today/Overdue honest across midnight; the pipeline
    // only runs while the Tasks screen collects it (WhileSubscribed below).
    private val clock = clockFlow ?: flow {
        emit(System.currentTimeMillis())
        while (true) {
            delay(60_000)
            emit(System.currentTimeMillis())
        }
    }

    private val chip = MutableStateFlow(TaskChip.ALL)
    private val filter = MutableStateFlow(TaskListFilter())

    private val inMemorySortMode = MutableStateFlow(TaskSortMode.DUE_DATE)
    private val inMemoryShowCompletedToday = MutableStateFlow(true)
    private val inMemoryShowNotesPreview = MutableStateFlow(true)
    private val inMemoryGroupBy = MutableStateFlow(TaskGroupBy.SECTIONS)
    private val inMemoryPinPlacement = MutableStateFlow(TaskPinPlacement.TOP_OF_SCREEN)
    private val inMemoryFoldOverrides = MutableStateFlow<Set<String>>(emptySet())

    private val sortMode = settingsStore?.taskSortMode ?: inMemorySortMode
    private val showCompletedTodayPref = settingsStore?.showCompletedToday ?: inMemoryShowCompletedToday
    private val showNotesPreviewPref = settingsStore?.showTaskNotesPreview ?: inMemoryShowNotesPreview
    private val foldOverridesPref = settingsStore?.taskGroupFoldOverrides ?: inMemoryFoldOverrides
    private val groupByPref: Flow<TaskGroupBy> = settingsStore?.taskGroupBy ?: inMemoryGroupBy
    private val pinPlacementPref: Flow<TaskPinPlacement> = settingsStore?.taskPinPlacement ?: inMemoryPinPlacement

    init {
        // Keep the in-memory mirror authoritative for toggle math: a fresh
        // process would otherwise flip folds against an empty set.
        settingsStore?.taskGroupFoldOverrides?.let { flow ->
            viewModelScope.launch { flow.collect { inMemoryFoldOverrides.value = it } }
        }
    }

    val state: StateFlow<TasksUiState> = combine(
        repository.watched.tasks,
        clock,
        sortMode,
        showCompletedTodayPref,
        showNotesPreviewPref,
        repository.watched.tags,
        repository.watched.taskTagCrossRefs,
        repository.watched.habits,
        chip,
        filter,
        repository.watched.taskCompletions,
        groupByPref,
        pinPlacementPref,
    ) { args: Array<Any?> ->
        @Suppress("UNCHECKED_CAST")
        val tasks = args[0] as List<TaskEntity>
        val now = args[1] as Long
        val activeSortMode = args[2] as TaskSortMode
        val showCompleted = args[3] as Boolean
        val showNotes = args[4] as Boolean
        @Suppress("UNCHECKED_CAST")
        val allTags = args[5] as List<TagEntity>
        @Suppress("UNCHECKED_CAST")
        val taskTagRefs = args[6] as List<com.chiraglabs.meru.data.TaskTagCrossRef>
        @Suppress("UNCHECKED_CAST")
        val habits = args[7] as List<com.chiraglabs.meru.data.HabitEntity>
        val activeChip = args[8] as TaskChip
        val activeFilter = args[9] as TaskListFilter
        // The append-only accomplishment record, newest first: the Logbook's source.
        @Suppress("UNCHECKED_CAST")
        val completionEvents = (args[10] as List<com.chiraglabs.meru.data.TaskCompletionEntity>)
            .sortedByDescending { it.completedAt }
        val activeGroupBy = args[11] as TaskGroupBy
        val activePinPlacement = args[12] as TaskPinPlacement

        val zone = java.time.ZoneId.systemDefault()
        val today = TaskList.localDate(now, zone)
        val taskToTagIds = taskTagRefs.groupBy({ it.taskId }, { it.tagId })
        val tagMap = allTags.associateBy { it.id }
        // A finished task with a linked tag adds +1 to that counting habit.
        val linkedByTag = habits
            .filter { !it.deleted && it.pausedAt == null && it.trackingMode == TrackingMode.COUNT.ordinal && it.linkedTagId != null }
            .associateBy { it.linkedTagId!! }

        val rows = tasks.mapNotNull { task ->
            if (task.done && !TaskList.doneOn(task, today, zone)) return@mapNotNull null
            val tagsForTask = taskToTagIds[task.id].orEmpty().mapNotNull { tagMap[it] }
            val linked = tagsForTask.firstNotNullOfOrNull { linkedByTag[it.id] }
            val (clDone, clTotal) = checklistProgress(decodeChecklist(task.checklistJson))
            TaskUi(
                task = task,
                overdue = TaskList.isOverdue(task, today, zone),
                dueToday = !task.done && TaskList.bucket(task, today, zone) == DueBucket.TODAY,
                tags = tagsForTask,
                checklistDone = clDone,
                checklistTotal = clTotal,
                hasChecklist = hasChecklistFeature(task.checklistJson),
                linkedHabitId = linked?.id,
                linkedHabitTitle = linked?.title,
                linkedHabitColorKey = linked?.colorKey,
            )
        }
        val doneToday = rows.filter { it.task.done }.sortedByDescending { it.task.completedAt ?: it.task.updatedAt }

        // The Logbook comes from the accomplishment record, never task rows.
        val logbook = completionEvents.map {
            LogbookEntry(it.id, it.taskId, it.titleSnapshot, it.prioritySnapshot, it.completedAt, it.detailSnapshot)
        }
        val yesterday = today.minusDays(1)
        val finished = tasks.filter { it.done }
        val oldCutoff = now - Logbook.TIDY_DAYS * 86_400_000L

        TasksUiState(
            rows = rows,
            doneToday = doneToday,
            today = today,
            yesterdayCompletedCount = completionEvents.count { TaskList.localDate(it.completedAt, zone) == yesterday },
            allCompletedCount = completionEvents.size,
            logbook = logbook,
            finishedCount = finished.size,
            finishedOldCount = finished.count { it.completedAt != null && it.completedAt < oldCutoff },
            tags = allTags,
            options = TaskListOptions(
                groupBy = activeGroupBy,
                sort = activeSortMode,
                pins = activePinPlacement,
                chip = activeChip,
                filter = activeFilter,
            ),
            showCompletedToday = showCompleted,
            showNotesPreview = showNotes,
            isLoading = false,
        )
    }.flowOn(computationDispatcher).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TasksUiState(isLoading = true),
    )

    /**
     * The raw task rows, tags and task tags for screens outside the Tasks tab
     * (Today, Calendar, the dock's overdue badge): reading them never runs the
     * list pipeline above, Logbook included.
     */
    val allTasks: StateFlow<List<TaskEntity>> = repository.watched.tasks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val tags: StateFlow<List<TagEntity>> = repository.watched.tags
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val taskTagIds: StateFlow<Map<Long, Set<Long>>> = repository.watched.taskTagCrossRefs
        .map { refs -> refs.groupBy({ it.taskId }, { it.tagId }).mapValues { it.value.toSet() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Fold overrides live OUTSIDE [state]: toggling must not re-run the sort/group pipeline. */
    val foldOverrides: StateFlow<Set<String>> = foldOverridesPref
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val inMemoryLayout = MutableStateFlow(com.chiraglabs.meru.settings.TaskLayout.LIST)

    /** List · Board · Matrix. */
    val layout: StateFlow<com.chiraglabs.meru.settings.TaskLayout> = (settingsStore?.taskLayout ?: inMemoryLayout)
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.chiraglabs.meru.settings.TaskLayout.LIST)

    fun setLayout(value: com.chiraglabs.meru.settings.TaskLayout) {
        inMemoryLayout.value = value
        viewModelScope.launch { settingsStore?.setTaskLayout(value) }
    }

    /** Your stages, in Board order (Done last). */
    val stages: StateFlow<List<com.chiraglabs.meru.data.StageEntity>> = repository.watched.stages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.chiraglabs.meru.data.DEFAULT_STAGES)

    private val inMemoryBoardMode = MutableStateFlow(com.chiraglabs.meru.settings.TaskBoardMode.STAGES)

    /** Board's Your stages · By date · By priority. */
    val boardMode: StateFlow<com.chiraglabs.meru.settings.TaskBoardMode> = (settingsStore?.taskBoardMode ?: inMemoryBoardMode)
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.chiraglabs.meru.settings.TaskBoardMode.STAGES)

    fun setBoardMode(value: com.chiraglabs.meru.settings.TaskBoardMode) {
        inMemoryBoardMode.value = value
        viewModelScope.launch { settingsStore?.setTaskBoardMode(value) }
    }

    /** Board, Your stages: tap or drop. Into Done completes it; out of Done reopens it. */
    fun setStage(id: Long, stage: Long) {
        viewModelScope.launch { repository.setTaskStage(id, stage) }
    }

    /** Board (By date, By priority) and Matrix drops; [onPlaced] gets the row as it was, for Undo. */
    fun place(id: Long, placement: TaskPlacement, onPlaced: (TaskEntity) -> Unit = {}) {
        if (placement.isEmpty) return
        viewModelScope.launch {
            repository.placeTask(id, placement.day, placement.clearDate, placement.priority)?.let(onPlaced)
        }
    }

    fun restorePlacement(old: TaskEntity) {
        viewModelScope.launch { repository.restoreTaskPlacement(old) }
    }

    /** "+ Add" under a stage: saved, then put in it (Done completes it, with its Logbook line). */
    fun saveTaskInStage(task: TaskEntity, tagIds: Set<Long>, stage: Long) {
        viewModelScope.launch {
            val id = repository.saveTaskWithTags(task, tagIds)
            repository.setTaskStage(id, stage)
        }
    }

    fun addStage(name: String) {
        viewModelScope.launch { repository.addStage(name) }
    }

    fun renameStage(id: Long, name: String) {
        viewModelScope.launch { repository.renameStage(id, name) }
    }

    fun moveStage(id: Long, by: Int) {
        viewModelScope.launch { repository.moveStage(id, by) }
    }

    fun deleteStage(id: Long) {
        viewModelScope.launch { repository.deleteStage(id) }
    }

    fun setChip(value: TaskChip) {
        chip.value = value
    }

    fun setFilter(value: TaskListFilter) {
        filter.value = value
    }

    fun setSortMode(mode: TaskSortMode) {
        inMemorySortMode.value = mode
        viewModelScope.launch { settingsStore?.setTaskSortMode(mode) }
    }

    fun setShowCompletedToday(show: Boolean) {
        inMemoryShowCompletedToday.value = show
        viewModelScope.launch { settingsStore?.setShowCompletedToday(show) }
    }

    fun setShowNotesPreview(show: Boolean) {
        inMemoryShowNotesPreview.value = show
        viewModelScope.launch { settingsStore?.setShowTaskNotesPreview(show) }
    }

    fun setTaskPinPlacement(placement: TaskPinPlacement) {
        inMemoryPinPlacement.value = placement
        viewModelScope.launch { settingsStore?.setTaskPinPlacement(placement) }
    }

    fun setTaskGroupBy(groupBy: TaskGroupBy) {
        inMemoryGroupBy.value = groupBy
        viewModelScope.launch { settingsStore?.setTaskGroupBy(groupBy) }
    }

    /** Flip a group's fold state and persist the override. */
    fun toggleGroupFold(key: String) {
        val next = if (key in inMemoryFoldOverrides.value) inMemoryFoldOverrides.value - key else inMemoryFoldOverrides.value + key
        inMemoryFoldOverrides.value = next
        viewModelScope.launch { settingsStore?.setTaskGroupFoldOverrides(next) }
    }

    /** Logbook's Tidy: [olderThanDays] null = every finished task. [onRemoved] gets them for Undo. */
    fun tidy(olderThanDays: Int?, onRemoved: (com.chiraglabs.meru.data.RemovedTasks) -> Unit) {
        viewModelScope.launch { onRemoved(repository.tidyFinishedTasks(olderThanDays)) }
    }

    fun restoreTasks(removed: com.chiraglabs.meru.data.RemovedTasks) {
        viewModelScope.launch { repository.restoreTasks(removed) }
    }

    /** How long Settings › Logbook history keeps entries; 0 = forever. */
    val logbookKeepDays: StateFlow<Int> = (settingsStore?.trimCompletionHistoryDays ?: flowOf(0))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun createTag(name: String, colorKey: String? = null, icon: String? = null, onCreated: ((TagEntity) -> Unit)? = null) {
        viewModelScope.launch {
            val tag = repository.createOrGetTag(name, colorKey, icon)
            onCreated?.invoke(tag)
        }
    }

    fun saveTaskWithTags(task: TaskEntity, tagIds: Set<Long>) {
        viewModelScope.launch { repository.saveTaskWithTags(task, tagIds) }
    }


    fun toggle(id: Long) {
        viewModelScope.launch { repository.toggleTask(id) }
    }

    /** OVERDUE's "Move to today"; [onMoved] gets the old dates for Undo. */
    fun moveToToday(ids: Set<Long>, onMoved: (Map<Long, Long?>) -> Unit) {
        viewModelScope.launch { onMoved(repository.moveTasksToToday(ids)) }
    }

    fun restoreDates(dates: Map<Long, Long?>) {
        viewModelScope.launch { repository.restoreTaskDates(dates) }
    }

    fun save(task: TaskEntity) {
        viewModelScope.launch { repository.saveTask(task) }
    }

    fun toggleChecklistItem(taskId: Long, index: Int) {
        viewModelScope.launch { repository.toggleChecklistItem(taskId, index) }
    }

    fun renameChecklistItem(taskId: Long, index: Int, title: String, newTitle: String) {
        viewModelScope.launch { repository.renameChecklistItem(taskId, index, title, newTitle) }
    }

    fun addChecklistItem(taskId: Long, title: String) {
        viewModelScope.launch { repository.addChecklistItems(taskId, listOf(title)) }
    }

    fun delete(id: Long) {
        viewModelScope.launch { repository.deleteTask(id) }
    }

    /** Snackbar Undo of a tick: open again, its Logbook line, next repeat and +1 taken back. */
    fun undoComplete(ids: Set<Long>) {
        viewModelScope.launch { repository.undoTaskCompletion(ids) }
    }

    /** Board's Undo of a move into Done: as [undoComplete], then back to [stage]. */
    fun undoDone(id: Long, stage: Long) {
        viewModelScope.launch {
            repository.undoTaskCompletion(setOf(id))
            repository.setTaskStage(id, stage)
        }
    }

    // ── Batch (TaskBatch board) ──────────────────────────────────────────

    fun completeTasks(ids: Set<Long>, onDone: (Set<Long>) -> Unit) {
        viewModelScope.launch { onDone(repository.completeTasks(ids)) }
    }

    fun deleteTasks(ids: Set<Long>, onRemoved: (com.chiraglabs.meru.data.RemovedTasks) -> Unit) {
        viewModelScope.launch { onRemoved(repository.deleteTasksForUndo(ids)) }
    }

    /** Edit N tasks › Apply; [onApplied] gets what Undo needs. */
    fun applyBatch(ids: Set<Long>, edit: BatchEdit, today: java.time.LocalDate, onApplied: (BatchUndo) -> Unit) {
        viewModelScope.launch {
            val day = edit.day(today)
            val placed = if (day != null || edit.date == BatchDate.CLEAR || edit.priority != null) {
                repository.placeTasks(ids, day, edit.date == BatchDate.CLEAR, edit.priority)
            } else emptyList()
            val added = edit.addTag?.let { repository.addTagToTasksFresh(ids, it) }.orEmpty()
            val removed = edit.removeTag?.let { repository.removeTagFromTasksHad(ids, it) }.orEmpty()
            onApplied(BatchUndo(placed, edit.addTag, added, edit.removeTag, removed))
        }
    }

    fun undoBatch(undo: BatchUndo) {
        viewModelScope.launch {
            repository.restoreTaskPlacements(undo.placed)
            undo.addTag?.let { tag -> repository.removeTagFromTasks(undo.added, tag) }
            undo.removeTag?.let { tag -> repository.addTagToTasks(undo.removed, tag) }
        }
    }
}

class TasksViewModelFactory(
    private val repository: Repository,
    private val settingsStore: SettingsStore? = null,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        TasksViewModel(repository, settingsStore) as T
}
