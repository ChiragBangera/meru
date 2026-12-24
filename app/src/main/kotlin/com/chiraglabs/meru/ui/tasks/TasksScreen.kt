package com.chiraglabs.meru.ui.tasks

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.data.decodeChecklist
import com.chiraglabs.meru.settings.TaskLayout
import com.chiraglabs.meru.ui.components.BottomButtons
import com.chiraglabs.meru.ui.components.HeaderTool
import com.chiraglabs.meru.ui.components.MeruFab
import com.chiraglabs.meru.ui.components.MeruScreenHeader
import com.chiraglabs.meru.ui.components.MeruSnackbarHost
import com.chiraglabs.meru.ui.components.offerUndo
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.settled
import com.chiraglabs.meru.ui.theme.settledColor
import com.chiraglabs.meru.ui.theme.tagAccent

/**
 * The Tasks tab (Tasks board): kicker, List · Board · Matrix, View and filter,
 * search, chips, then the groups. A ticked row settles where it is for the rest
 * of the visit; the others finished today sit in the Done today fold.
 */
@Composable
fun TasksScreen(
    vm: TasksViewModel,
    /** Quick add's Habit: New habit is saved through the habits screen's model. */
    habitsVm: com.chiraglabs.meru.ui.habits.HabitsViewModel? = null,
    /** Selecting tasks: the batch bar takes the dock's place. */
    onSelecting: (Boolean) -> Unit = {},
    /** Meru's "Notes, checklist and more in Meru": the task editor opens on what was typed there. */
    newTask: QuickState? = null,
    onNewTaskShown: () -> Unit = {},
    /** A widget's task: its editor opens straight away. */
    openTask: Long? = null,
    onOpenTaskShown: () -> Unit = {},
    /** The gear, as on Today, Habits and Effort; null leaves it out. */
    onOpenSettings: (() -> Unit)? = null,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    // Fully drawn once the tasks is on screen (startup metrics, Play vitals).
    androidx.activity.compose.ReportDrawnWhen { !state.isLoading }
    val layout by vm.layout.collectAsStateWithLifecycle()
    val folded by vm.foldOverrides.collectAsState()
    val stages by vm.stages.collectAsStateWithLifecycle()
    val boardMode by vm.boardMode.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val snackbar = remember { SnackbarHostState() }
    val is24 = rememberIs24Hour()

    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showNew by rememberSaveable { mutableStateOf(false) }
    var newHabit by rememberSaveable { mutableStateOf(false) }
    var showView by rememberSaveable { mutableStateOf(false) }
    var showLogbook by rememberSaveable { mutableStateOf(false) }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var doneOpen by rememberSaveable { mutableStateOf(false) }
    // Ticked on this visit: they settle in place instead of jumping to Done today.
    var stayIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var openLists by remember { mutableStateOf<Set<Long>>(emptySet()) }
    // A Board column's "+ Add": what the new task starts with.
    var addInto by remember { mutableStateOf<BoardColumn?>(null) }
    // Meru's quick add, handed over: straight into the editor with it.
    var fromMeru by remember { mutableStateOf<QuickState?>(null) }
    androidx.compose.runtime.LaunchedEffect(newTask) {
        if (newTask != null) {
            fromMeru = newTask
            addInto = null
            showNew = true
            onNewTaskShown()
        }
    }
    androidx.compose.runtime.LaunchedEffect(openTask) {
        if (openTask != null) {
            editingId = openTask
            onOpenTaskShown()
        }
    }
    // The stage sheet: -1 = "+ Stage", else the stage being edited.
    var stageSheet by rememberSaveable { mutableStateOf<Long?>(null) }
    // Search's Logbook match opens the Logbook searching for it.
    var logbookQuery by remember { mutableStateOf("") }
    // Selecting (TaskBatch board): null = not selecting. Only in List.
    var picked by remember { mutableStateOf<Set<Long>?>(null) }
    var batchPart by remember { mutableStateOf<BatchPart?>(null) }
    val selecting = picked != null && layout == TaskLayout.LIST
    androidx.compose.runtime.LaunchedEffect(selecting) { onSelecting(selecting) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onSelecting(false) } }
    androidx.activity.compose.BackHandler(enabled = selecting) { picked = null }
    // Only open tasks still on the list stay picked; picking none ends it.
    androidx.compose.runtime.LaunchedEffect(state.rows, layout) {
        picked = picked?.let { TaskSelection.prune(it, state.rows) }?.takeIf { it.isNotEmpty() && layout == TaskLayout.LIST }
    }

    fun pick(id: Long) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        picked = TaskSelection.toggle(picked.orEmpty(), id).takeIf { it.isNotEmpty() }
    }

    fun startSelecting(row: TaskUi) {
        if (!TaskSelection.canPick(row)) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        picked = setOf(row.task.id)
    }

    fun tick(row: TaskUi) {
        val t = row.task
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        if (!t.done) stayIds = stayIds + t.id
        vm.toggle(t.id)
        snackbar.offerUndo((if (t.done) "Reopened: " else "Done: ") + t.title) {
            if (t.done) vm.toggle(t.id) else vm.undoComplete(setOf(t.id))
        }
    }

    fun stageName(id: Long) = stages.firstOrNull { it.id == id }?.name ?: "Next"

    /** Your stages: into Done completes, out of Done reopens; Undo puts it back. */
    fun moveToStage(row: TaskUi, stage: Long) {
        val was = com.chiraglabs.meru.data.Stages.of(row.task, stages)
        if (was == stage) return
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        vm.setStage(row.task.id, stage)
        snackbar.offerUndo(row.task.title + " moved to " + stageName(stage)) {
            if (stage == com.chiraglabs.meru.data.STAGE_DONE && !row.task.done) vm.undoDone(row.task.id, was) else vm.setStage(row.task.id, was)
        }
    }

    fun place(row: TaskUi, placement: TaskPlacement, where: String) {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        vm.place(row.task.id, placement) { old ->
            snackbar.offerUndo(row.task.title + " moved to " + where) { vm.restorePlacement(old) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        val listState = rememberLazyListState()
        val boardScroll = androidx.compose.foundation.rememberScrollState()
        val scrolled by remember(layout) {
            derivedStateOf {
                when (layout) {
                    TaskLayout.LIST -> listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
                    TaskLayout.BOARD -> boardScroll.value > 0
                    TaskLayout.MATRIX -> false
                }
            }
        }
        Column(Modifier.fillMaxSize()) {
            val sections = remember(state.rows, state.options, state.today, stayIds) {
                TaskList.sections(state.rows, state.options, state.today, stayIds)
            }
            if (selecting) {
                val shown = sections.flatMap { it.rows }
                SelectHeader(
                    count = picked.orEmpty().size,
                    allPicked = TaskSelection.allPicked(picked.orEmpty(), shown),
                    onExit = { picked = null },
                    onSelectAll = { picked = TaskSelection.selectAll(picked.orEmpty(), shown).takeIf { it.isNotEmpty() } },
                )
            } else {
                MeruScreenHeader(
                    kicker = TaskList.kicker(state.today, state.openCount),
                    title = "Tasks",
                    scrolled = scrolled,
                    tools = {
                        LayoutSwitch(layout) { vm.setLayout(it) }
                        HeaderTool(
                            TaskIcons.Sliders,
                            if (state.options.filter.active > 0) "View and filter, ${state.options.filter.active} on" else "View and filter",
                        ) { showView = true }
                        if (onOpenSettings != null) {
                            HeaderTool(com.chiraglabs.meru.ui.navigation.MeruNavIcons.SettingsOutlined, "Settings", onOpenSettings)
                        }
                    },
                )
            }
            if (state.isLoading) {
                Box(Modifier.fillMaxSize())
            } else if (layout == TaskLayout.BOARD) {
                TaskBoardView(
                    state = state,
                    stages = stages,
                    mode = boardMode,
                    is24 = is24,
                    scroll = boardScroll,
                    onMode = { vm.setBoardMode(it) },
                    // A tap opens the task in every mode; only a drag moves it.
                    onTap = { row -> editingId = row.task.id },
                    onDrop = { row, col ->
                        when (val t = col.target) {
                            is BoardTarget.Stage -> moveToStage(row, t.id)
                            else -> place(row, TaskBoard.placementFor(t, state.today), col.name)
                        }
                    },
                    onEdit = { editingId = it.task.id },
                    onAdd = { col ->
                        editingId = null
                        addInto = col
                        showNew = true
                    },
                    onAddStage = { stageSheet = -1L },
                    onEditStage = { stageSheet = it.id },
                )
            } else if (layout == TaskLayout.MATRIX) {
                TaskMatrixView(
                    state = state,
                    is24 = is24,
                    onComplete = { row ->
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        vm.toggle(row.task.id)
                        snackbar.offerUndo("Done: " + row.task.title) { vm.undoComplete(setOf(row.task.id)) }
                    },
                    onEdit = { editingId = it.task.id },
                    onDrop = { row, from, to -> place(row, TaskMatrix.placementFor(row, from, to, state.today), to.title) },
                )
            } else {
                val doneFold = state.doneToday.filter { it.task.id !in stayIds }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = BottomButtons.Clear),
                ) {
                    if (!selecting) {
                        item(key = "search") { SearchLink { showSearch = true } }
                        item(key = "chips") {
                            ChipRow(TaskChip.entries, state.options.chip, { it.label }) { vm.setChip(it) }
                        }
                    }
                    if (sections.isEmpty()) {
                        item(key = "empty") { EmptyNote(state) }
                    }
                    sections.forEach { section ->
                        val isFolded = section.foldable && section.key in folded
                        item(key = "label_${section.key}") {
                            SectionLabel(
                                section,
                                folded = isFolded,
                                onFold = if (section.foldable) ({ vm.toggleGroupFold(section.key) }) else null,
                            )
                        }
                        if (!isFolded) {
                            item(key = "group_${section.key}") {
                                GroupCard {
                                    section.rows.forEachIndexed { i, row ->
                                        TaskListRow(
                                            row = row,
                                            today = state.today,
                                            is24 = is24,
                                            divider = i > 0,
                                            showNote = state.showNotesPreview,
                                            listOpen = row.task.id in openLists && !row.task.done,
                                            onTick = { tick(row) },
                                            onOpen = { editingId = row.task.id },
                                            onToggleList = {
                                                openLists = if (row.task.id in openLists) openLists - row.task.id else openLists + row.task.id
                                            },
                                            onTickItem = { vm.toggleChecklistItem(row.task.id, it) },
                                            onRenameItem = { index, was, now -> vm.renameChecklistItem(row.task.id, index, was, now) },
                                            onAddItem = { vm.addChecklistItem(row.task.id, it) },
                                            selecting = selecting,
                                            picked = row.task.id in picked.orEmpty(),
                                            onHold = { startSelecting(row) },
                                            onPick = { if (TaskSelection.canPick(row)) pick(row.task.id) },
                                        )
                                    }
                                    if (section.moveToToday && !selecting) {
                                        GroupFooter("Move to today") {
                                            val ids = section.rows.filter { !it.task.done }.map { it.task.id }.toSet()
                                            vm.moveToToday(ids) { old ->
                                                val n = old.size
                                                snackbar.offerUndo(if (n == 1) "Moved 1 task to today" else "Moved $n tasks to today") { vm.restoreDates(old) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (!selecting) item(key = "footer") {
                        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (state.showCompletedToday && doneFold.isNotEmpty()) {
                                DoneTodayButton(TaskList.doneTodayWords(doneFold.map { it.task.title }), doneOpen) { doneOpen = !doneOpen }
                            }
                            LogbookLink(TaskList.logbookWords(state.yesterdayCompletedCount, state.allCompletedCount)) {
                                logbookQuery = ""
                                showLogbook = true
                            }
                        }
                    }
                    if (state.showCompletedToday && doneOpen && doneFold.isNotEmpty() && !selecting) {
                        item(key = "done_rows") {
                            Spacer(Modifier.height(8.dp))
                            GroupCard {
                                doneFold.forEachIndexed { i, row ->
                                    TaskListRow(
                                        row = row,
                                        today = state.today,
                                        is24 = is24,
                                        divider = i > 0,
                                        showNote = false,
                                        listOpen = false,
                                        onTick = { tick(row) },
                                        onOpen = { editingId = row.task.id },
                                        onToggleList = {},
                                        onTickItem = {},
                                        onRenameItem = { _, _, _ -> },
                                        onAddItem = {},
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (selecting) {
            val ids = picked.orEmpty()
            BatchBar(
                open = batchPart,
                enabled = ids.isNotEmpty(),
                onDone = {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    stayIds = stayIds + ids
                    picked = null
                    vm.completeTasks(ids) { done ->
                        if (done.isNotEmpty()) snackbar.offerUndo(TaskSelection.doneWords(done.size)) { vm.undoComplete(done) }
                    }
                },
                onOpen = { batchPart = it },
                onDelete = {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    picked = null
                    vm.deleteTasks(ids) { removed ->
                        if (removed.size > 0) snackbar.offerUndo(TaskSelection.deletedWords(removed.size)) { vm.restoreTasks(removed) }
                    }
                },
                // The dock's place (App: 16 dp sides, 12 dp off the bottom).
                modifier = Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            )
        } else {
            MeruFab(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    editingId = null
                    addInto = null
                    showNew = true
                },
                contentDescription = "New task",
                label = "New task",
                // Folds to the + once the list moves, so it stops covering the row beside it.
                expanded = !scrolled,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = BottomButtons.Side, bottom = BottomButtons.NewBottom),
            )
        }
        // Undo sits 12 dp above the mic, or above the batch bar, never over them.
        MeruSnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).padding(bottom = if (selecting) 12.dp + 64.dp + 12.dp else BottomButtons.Clear),
        )
    }

    val part = batchPart
    if (selecting && part != null) {
        val ids = picked.orEmpty()
        val pickedTags = remember(ids, state.rows) {
            state.rows.filter { it.task.id in ids }.flatMap { it.tags }.distinctBy { it.id }
        }
        BatchSheet(
            count = ids.size,
            part = part,
            today = state.today,
            allTags = state.tags,
            pickedTags = pickedTags,
            onCreateTag = { name, colorKey, icon, onMade -> vm.createTag(name, colorKey, icon) { onMade(it.id) } },
            onApply = { edit ->
                batchPart = null
                picked = null
                vm.applyBatch(ids, edit, state.today) { undo ->
                    val words = TaskSelection.appliedWords(ids.size, edit, state.today) { id -> state.tags.firstOrNull { it.id == id }?.name }
                    snackbar.offerUndo(words) { vm.undoBatch(undo) }
                }
            },
            onDismiss = { batchPart = null },
        )
    }

    if (showView) {
        TaskViewSheet(
            state = state,
            layout = layout,
            onApply = { v ->
                vm.setLayout(v.layout)
                vm.setTaskGroupBy(v.groupBy)
                vm.setSortMode(v.sort)
                vm.setTaskPinPlacement(v.pins)
                vm.setShowNotesPreview(v.notes)
                vm.setShowCompletedToday(v.showDone)
                vm.setFilter(v.filter)
                showView = false
            },
            onDismiss = { showView = false },
        )
    }

    if (showSearch) {
        TaskSearchSheet(
            state = state,
            is24 = is24,
            onOpenTask = { id ->
                showSearch = false
                editingId = id
            },
            onAddTask = { title ->
                showSearch = false
                vm.save(com.chiraglabs.meru.data.TaskEntity(title = title))
            },
            onOpenLogbook = { title ->
                showSearch = false
                logbookQuery = title
                showLogbook = true
            },
            onDismiss = { showSearch = false },
        )
    }

    if (showLogbook) {
        val keepDays by vm.logbookKeepDays.collectAsStateWithLifecycle()
        LogbookPage(
            state = state,
            is24 = is24,
            keepDays = keepDays,
            initialQuery = logbookQuery,
            onTidy = { days, onRemoved -> vm.tidy(days, onRemoved) },
            onRestore = { vm.restoreTasks(it) },
            onDismiss = {
                showLogbook = false
                logbookQuery = ""
            },
        )
    }

    if (showNew) {
        val into = addInto
        NewTaskFlow(
            allTags = state.tags,
            onAdd = { task, tagIds ->
                // "+ Add" under a stage puts the new task in that stage.
                val stage = (into?.target as? BoardTarget.Stage)?.id
                if (stage == null) vm.saveTaskWithTags(task, tagIds) else vm.saveTaskInStage(task, tagIds, stage)
            },
            onCreateTag = { name, colorKey, icon -> vm.createTag(name, colorKey, icon) },
            onHabit = if (habitsVm != null) ({ showNew = false; newHabit = true }) else null,
            onDismiss = { showNew = false; addInto = null; fromMeru = null },
            initial = fromMeru ?: quickStateFor(into, state.today),
            startInEditor = fromMeru != null,
        )
    }

    stageSheet?.let { id ->
        val stage = stages.firstOrNull { it.id == id }
        if (id == -1L || stage != null) {
            StageSheet(
                stage = stage,
                stages = stages,
                taskCount = state.rows.count { !it.task.done && com.chiraglabs.meru.data.Stages.of(it.task, stages) == id },
                onAdd = { vm.addStage(it) },
                onRename = { sid, name -> vm.renameStage(sid, name) },
                onMove = { sid, by -> vm.moveStage(sid, by) },
                onDelete = { sid -> vm.deleteStage(sid) },
                onDismiss = { stageSheet = null },
            )
        }
    }

    if (newHabit && habitsVm != null) {
        com.chiraglabs.meru.ui.habits.HabitEditorSheet(
            initial = null,
            allTags = state.tags,
            onSave = { habit, tagIds ->
                habitsVm.saveHabitWithTags(habit, tagIds) {}
                newHabit = false
            },
            onCreateTag = { habitsVm.createTag(it) },
            onDelete = null,
            onDismiss = { newHabit = false },
        )
    }

    val editorRow = editingId?.let { id -> state.rows.firstOrNull { it.task.id == id } }
    if (editorRow != null) {
        val tagIds = remember(editorRow.task.id) { editorRow.tags.map { it.id }.toSet() }
        TaskEditSheet(
            initial = editorRow.task,
            initialTagIds = tagIds,
            allTags = state.tags,
            onSave = { task, ids ->
                vm.saveTaskWithTags(task, ids)
                editingId = null
            },
            onDelete = {
                val task = editorRow.task
                vm.delete(task.id)
                editingId = null
                snackbar.offerUndo("Deleted: " + task.title) { vm.saveTaskWithTags(task, tagIds) }
            },
            onDismiss = { editingId = null },
            onCreateTag = { name, colorKey, icon -> vm.createTag(name, colorKey, icon) },
        )
    }
}

/** Quick add as a Board column's "+ Add" opens it: that day, or that priority. */
private fun quickStateFor(column: BoardColumn?, today: java.time.LocalDate): QuickState = when (val t = column?.target) {
    is BoardTarget.Due -> when (t.bucket) {
        DueBucket.OVERDUE, DueBucket.TODAY -> QuickState(picked = TaskDraft(day = today))
        DueBucket.UPCOMING -> QuickState(picked = TaskDraft(day = today.plusDays(1)))
        DueBucket.NO_DATE -> QuickState()
    }
    is BoardTarget.Priority -> when (t.priority) {
        2 -> QuickState(high = true)
        0 -> QuickState(basePriority = 0)
        else -> QuickState()
    }
    else -> QuickState()
}

// ── Header ───────────────────────────────────────────────────────────────

/** List · Board · Matrix: three 34 dp icon segments on a sunken well. */
@Composable
private fun LayoutSwitch(selected: TaskLayout, onSelect: (TaskLayout) -> Unit) {
    val haptics = LocalHapticFeedback.current
    // As MeruSegmented: the lifted grey in dark, white in light.
    val segment = if (isDarkScheme) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surface
    Row(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(3.dp)
            .semantics { contentDescription = "Task views" },
    ) {
        listOf(TaskLayout.LIST to TaskIcons.List, TaskLayout.BOARD to TaskIcons.Board, TaskLayout.MATRIX to TaskIcons.Matrix).forEach { (l, icon) ->
            val on = l == selected
            Box(
                Modifier
                    .width(34.dp)
                    .height(28.dp)
                    .then(if (on) Modifier.elevation(Elevation.E1, RoundedCornerShape(9.dp)) else Modifier)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (on) segment else Color.Transparent)
                    .selectable(selected = on, role = Role.Tab) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(l)
                    }
                    .semantics { contentDescription = l.name.lowercase().replaceFirstChar { it.uppercase() } },
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            }
        }
    }
    Spacer(Modifier.width(2.dp))
}

/** "Search tasks, notes, the Logbook": opens Search. */
@Composable
private fun SearchLink(onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .height(46.dp)
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(TaskIcons.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Text(
            "Search tasks, notes, the Logbook",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold),
            color = Roles.ink3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Equal 34 dp pills, ink when picked (Tasks board chips). */
@Composable
internal fun <T> ChipRow(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    side: androidx.compose.ui.unit.Dp = 16.dp,
    top: androidx.compose.ui.unit.Dp = 14.dp,
    onSelect: (T) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier.fillMaxWidth().padding(start = side, end = side, top = top),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { o ->
            val on = o == selected
            val shape = RoundedCornerShape(17.dp)
            Box(
                Modifier
                    .weight(1f)
                    .height(34.dp)
                    .then(if (on) Modifier else Modifier.elevation(Elevation.E1, shape))
                    .clip(shape)
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                    .selectable(selected = on, role = Role.RadioButton) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(o)
                    }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                val style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                )
                BasicText(
                    label(o),
                    style = style,
                    maxLines = 1,
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize),
                )
            }
        }
    }
}

// ── Groups ───────────────────────────────────────────────────────────────

private val danger: Color
    @Composable get() = if (isDarkScheme) InkSaffron.DangerDark else InkSaffron.Danger

/** "OVERDUE ········ 1". */
@Composable
private fun SectionLabel(section: TaskSection, folded: Boolean, onFold: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onFold != null) Modifier.clickable(role = Role.Button, onClick = onFold) else Modifier)
            .padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 8.dp)
            .semantics(mergeDescendants = true) {
                heading()
                if (onFold != null) stateDescription = if (folded) "Folded" else "Open"
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        section.tag?.let { Box(Modifier.size(8.dp).clip(CircleShape).background(tagAccent(it).main)) }
        Text(
            section.label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
            color = if (section.danger) danger else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            section.note,
            style = MeruMono.kicker.copy(fontSize = 11.sp, letterSpacing = 0.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (onFold != null) {
            Icon(
                TaskIcons.ChevronDown,
                null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(12.dp).rotate(if (folded) -90f else 0f),
            )
        }
    }
}

@Composable
private fun GroupCard(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface),
    ) { content() }
}

@Composable
private fun RowDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.surfaceContainerLow))
}

@Composable
private fun GroupFooter(label: String, onClick: () -> Unit) {
    RowDivider()
    Box(
        Modifier.fillMaxWidth().height(46.dp).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold))
    }
}

// ── Row ──────────────────────────────────────────────────────────────────

/**
 * One task: 44 dp tick, title, note line, then flag · due · repeat · bell ·
 * tag · linked habit; pin and the checklist pill on the right.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskListRow(
    row: TaskUi,
    today: java.time.LocalDate,
    is24: Boolean,
    divider: Boolean,
    showNote: Boolean,
    listOpen: Boolean,
    onTick: () -> Unit,
    onOpen: () -> Unit,
    onToggleList: () -> Unit,
    onTickItem: (Int) -> Unit,
    onRenameItem: (index: Int, was: String, now: String) -> Unit,
    onAddItem: (String) -> Unit,
    /** Selecting (TaskBatch board): a tap picks the row, the round mark replaces the tick. */
    selecting: Boolean = false,
    picked: Boolean = false,
    onHold: (() -> Unit)? = null,
    onPick: () -> Unit = {},
) {
    val t = row.task
    val done = t.done
    // A picked row sits on the sunken neutral: tasks have no hue.
    val bg by animateColorAsState(
        when {
            selecting && picked -> MaterialTheme.colorScheme.surfaceContainerHigh
            done -> settledColor
            else -> MaterialTheme.colorScheme.surface
        },
        label = "task.bg",
    )
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    if (divider) RowDivider()
    Column(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .then(
                if (selecting) {
                    Modifier.toggleable(value = picked, enabled = !done, role = Role.Checkbox, onValueChange = { onPick() })
                } else {
                    Modifier
                },
            ),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (selecting) SelectMark(picked) else TickBox(done = done, overdue = row.overdue, title = t.title, onClick = onTick)
            Column(
                Modifier
                    .weight(1f)
                    .then(
                        if (selecting) {
                            Modifier
                        } else {
                            Modifier.combinedClickable(
                                role = Role.Button,
                                onClickLabel = "Edit",
                                onLongClickLabel = if (onHold != null && !done) "Select" else null,
                                onLongClick = if (onHold != null && !done) onHold else null,
                                onClick = onOpen,
                            )
                        },
                    ),
            ) {
                Text(
                    t.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold),
                    color = if (done) Roles.ink3 else ink,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                    modifier = Modifier.padding(top = 10.dp),
                )
                if (showNote && t.notes.isNotBlank()) {
                    val firstLine = t.notes.lineSequence().first { it.isNotBlank() }
                    Text(
                        if (TaskList.linkOf(t) != null) com.chiraglabs.meru.share.ShareText.siteAndPath(firstLine.trim()) else firstLine,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                        color = ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                val meta = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
                FlowRow(
                    Modifier.padding(top = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (t.priority == 2 && !done) {
                            Icon(TaskIcons.Flag, "High priority", tint = danger, modifier = Modifier.size(11.dp))
                        }
                        val planned = if (done) null else TaskList.plannedWords(t, com.chiraglabs.meru.ui.today.nowHere(), is24)
                        if (planned == null) {
                            Text(TaskList.dueWords(t, today, is24), style = meta, color = if (row.overdue) danger else ink2)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(com.chiraglabs.meru.ui.calendar.CalIcons.Plan, null, tint = ink2, modifier = Modifier.size(12.dp))
                                Text(planned, style = meta, color = ink2)
                            }
                            TaskList.dueBesidePlan(t, today, is24)?.let { Text(it, style = meta, color = if (row.overdue) danger else ink2) }
                        }
                    }
                    TaskList.repeatWords(t)?.let { words ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(TaskIcons.Repeat, null, tint = ink2, modifier = Modifier.size(12.dp))
                            Text(words, style = meta, color = ink2)
                        }
                    }
                    if (t.reminderEnabled && t.dueAt != null && !done) {
                        Icon(TaskIcons.Bell, "Reminder on", tint = ink2, modifier = Modifier.size(12.dp))
                    }
                    row.tags.firstOrNull()?.let { tag ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(tagAccent(tag).main))
                            Text(tag.name, style = meta, color = ink2)
                        }
                    }
                    row.linkedHabitTitle?.let { name ->
                        val accent = com.chiraglabs.meru.ui.theme.HabitAccentPalette.resolve(row.linkedHabitColorKey ?: "auto", row.linkedHabitId ?: 0L, isDarkScheme)
                        Text("+1 $name", style = meta, color = accent.onContainer)
                    }
                }
            }
            val link = TaskList.linkOf(t)
            if (t.isPinned || link != null || (row.hasChecklist && row.checklistTotal > 0)) {
                Column(
                    Modifier.padding(top = 10.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (t.isPinned) Icon(TaskIcons.Pin, "Pinned", tint = ink2, modifier = Modifier.size(16.dp))
                    if (link != null && !selecting) {
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClickLabel = "Open the link") {
                                    runCatching {
                                        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link)))
                                    }
                                }
                                .semantics { contentDescription = "Link" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(30.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                                Icon(TaskIcons.Link, null, tint = ink2, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                    if (row.hasChecklist && row.checklistTotal > 0) {
                        ChecklistPill("${row.checklistDone}/${row.checklistTotal}", listOpen, enabled = !done && !selecting, onClick = onToggleList)
                    }
                }
            }
        }
        AnimatedVisibility(listOpen && !selecting) {
            InlineChecklist(t.checklistJson, onTickItem, onRenameItem, onAddItem)
        }
    }
}

/** The 24 dp square tick in a 44 dp target; red-edged when overdue, ink when done. */
@Composable
private fun TickBox(done: Boolean, overdue: Boolean, title: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(7.dp)
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Checkbox, onClickLabel = if (done) "Reopen" else "Complete", onClick = onClick)
            .semantics {
                contentDescription = (if (done) "Reopen " else "Complete ") + title
                stateDescription = if (done) "Done" else "Open"
            },
        contentAlignment = Alignment.Center,
    ) {
        if (done) {
            Box(Modifier.size(24.dp).clip(shape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Icon(TaskIcons.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
            }
        } else {
            Box(Modifier.size(24.dp).border(2.dp, if (overdue) danger else Roles.ink3, shape))
        }
    }
}

@Composable
private fun ChecklistPill(text: String, open: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "pill.chevron")
    Row(
        Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = if (open) "Hide checklist" else "Show checklist", onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text,
            style = MeruMono.kicker.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { contentDescription = "Checklist $text done" },
        )
        Icon(TaskIcons.ChevronDown, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(10.dp).rotate(turn))
    }
}

/** The checklist opened on the card: the box ticks, the words open to be fixed, "+ Add item". */
@Composable
private fun InlineChecklist(
    json: String,
    onTick: (Int) -> Unit,
    onRename: (index: Int, was: String, now: String) -> Unit,
    onAdd: (String) -> Unit,
) {
    val items = remember(json) { decodeChecklist(json) }
    var adding by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    // The item whose words are being fixed: its place, and what it read before.
    var editing by remember { mutableStateOf<Pair<Int, String>?>(null) }
    // The box's tap area reaches 10 dp left of the box, so the column starts that much earlier.
    Column(Modifier.fillMaxWidth().padding(start = 38.dp, end = 16.dp, bottom = 10.dp)) {
        items.forEachIndexed { i, item ->
            Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(width = 38.dp, height = 32.dp)
                        .toggleable(value = item.done, role = Role.Checkbox) { onTick(i) }
                        .semantics { contentDescription = item.title }
                        .padding(start = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    val shape = RoundedCornerShape(5.dp)
                    if (item.done) {
                        Box(Modifier.size(18.dp).clip(shape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                            Icon(TaskIcons.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(11.dp))
                        }
                    } else {
                        Box(Modifier.size(18.dp).border(2.dp, Roles.ink3, shape))
                    }
                }
                val nameStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                val edit = editing
                if (edit != null && edit.first == i && edit.second == item.title) {
                    key(edit) {
                        ItemNameField(
                            name = item.title,
                            style = nameStyle,
                            onText = {},
                            onFinish = { words ->
                                onRename(edit.first, edit.second, words)
                                if (editing == edit) editing = null
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clickable(role = Role.Button, onClickLabel = "Edit item") { editing = i to item.title },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            item.title,
                            style = nameStyle,
                            color = if (item.done) Roles.ink3 else MaterialTheme.colorScheme.onSurface,
                            textDecoration = if (item.done) TextDecoration.LineThrough else null,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        val addStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold)
        if (adding) {
            val focus = remember { FocusRequester() }
            androidx.compose.runtime.LaunchedEffect(Unit) { focus.requestFocus() }
            Box(Modifier.fillMaxWidth().height(30.dp).padding(start = 38.dp), contentAlignment = Alignment.CenterStart) {
                if (draft.isEmpty()) Text("New item", style = addStyle, color = Roles.ink3)
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it.take(80) },
                    singleLine = true,
                    textStyle = addStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (draft.isNotBlank()) onAdd(draft.trim())
                        draft = ""
                        adding = false
                    }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "New checklist item" },
                )
            }
        } else if (items.size < 30) {
            Text(
                "+ Add item",
                style = addStyle,
                color = Roles.ink3,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 30.dp)
                    .clickable(role = Role.Button) { adding = true }
                    .padding(start = 38.dp, top = 6.dp),
            )
        }
    }
}

// ── Footer ───────────────────────────────────────────────────────────────

/** "Done today · 2 · Paid electricity bill, Booked the cab", settled, opens the fold. */
@Composable
private fun DoneTodayButton(words: String, open: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "done.chevron")
    Row(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(shape)
            .background(settledColor)
            .settled(shape)
            .clickable(role = Role.Button, onClickLabel = if (open) "Hide" else "Show", onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "Done today",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            "· $words",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(TaskIcons.ChevronDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp).rotate(turn))
    }
}

@Composable
private fun LogbookLink(words: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
        Icon(TaskIcons.Logbook, null, tint = ink2, modifier = Modifier.size(18.dp))
        Row(Modifier.weight(1f)) {
            Text("Logbook", style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurface)
            Text(
                " · $words",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                color = ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(TaskIcons.ChevronRight, null, tint = ink2, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun EmptyNote(state: TasksUiState) {
    val words = when {
        state.isEmpty -> "Nothing here yet. Add a task with New task."
        state.options.filter.active > 0 -> "No task matches the filter."
        else -> when (state.options.chip) {
            TaskChip.TODAY -> "Nothing due today."
            TaskChip.UPCOMING -> "Nothing coming up."
            TaskChip.REPEATING -> "No repeating tasks yet."
            TaskChip.ALL -> "All clear."
        }
    }
    Text(
        words,
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 28.dp),
    )
}
