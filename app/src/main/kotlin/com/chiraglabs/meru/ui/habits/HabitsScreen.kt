package com.chiraglabs.meru.ui.habits

import androidx.compose.material.icons.rounded.Tune

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.contentDescription
import com.chiraglabs.meru.ui.components.BottomButtons
import com.chiraglabs.meru.ui.components.HabitIcon
import com.chiraglabs.meru.ui.components.MeruAlertDialog
import com.chiraglabs.meru.ui.components.MeruConfirmDialog
import com.chiraglabs.meru.ui.components.MeruDialogDismissButton
import com.chiraglabs.meru.ui.components.MeruDialogPrimaryButton
import com.chiraglabs.meru.ui.components.MeruDialogSecondaryButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.timer.SessionTimerService
import com.chiraglabs.meru.timer.TimerChoice
import com.chiraglabs.meru.timer.TimerChoiceStore
import com.chiraglabs.meru.timer.TimerStateHolder
import com.chiraglabs.meru.ui.components.MeruScreenHeader
import com.chiraglabs.meru.ui.components.showUndo
import com.chiraglabs.meru.ui.components.HeaderTool
import com.chiraglabs.meru.ui.components.MeruFab
import com.chiraglabs.meru.ui.navigation.MeruNavIcons
import com.chiraglabs.meru.ui.components.ThinProgress
import com.chiraglabs.meru.ui.theme.habitAccent
import kotlinx.coroutines.launch

@Composable
fun HabitsScreen(
    vm: HabitsViewModel,
    onHabitsChanged: () -> Unit = {},
    onOpenTimer: (habitId: Long, title: String, icon: String, limitSeconds: Int?, colorKey: String) -> Unit = { _, _, _, _, _ -> },
    onOpenHistory: ((Long) -> Unit)? = null,
    onOpenSettings: () -> Unit = {},
    onOpenEffort: () -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    // Fully drawn once the habits is on screen (startup metrics, Play vitals).
    androidx.activity.compose.ReportDrawnWhen { !state.isLoading }
    val filter by vm.filter.collectAsStateWithLifecycle()
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    // Dialog targets are habit IDs (rememberSaveable) resolved against fresh
    // rows each composition — rotation reopens the same dialog with live data
    // instead of dismissing it or holding a stale snapshot.
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showNew by rememberSaveable { mutableStateOf(false) }
    var checkInHabitId by rememberSaveable { mutableStateOf<Long?>(null) }
    var logAmountId by rememberSaveable { mutableStateOf<Long?>(null) }
    var backfillDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleteForeverTargetId by rememberSaveable { mutableStateOf<Long?>(null) }
    var archiveTargetId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showFilterSheet by rememberSaveable { mutableStateOf(false) }
    val editing: HabitEntity? = editingId?.let { id -> state.rows.firstOrNull { it.habit.id == id }?.habit }
    val checkInHabit: HabitRowUi? = checkInHabitId?.let { id -> state.rows.firstOrNull { it.habit.id == id } }
    val deleteForeverTarget: HabitRowUi? = deleteForeverTargetId?.let { id -> state.rows.firstOrNull { it.habit.id == id } }
    val archiveTarget: HabitRowUi? = archiveTargetId?.let { id -> state.rows.firstOrNull { it.habit.id == id } }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val timerState by TimerStateHolder.state.collectAsStateWithLifecycle()

    val choiceStore = remember { TimerChoiceStore(context) }
    val timerChoices = remember { mutableStateMapOf<Long, TimerChoice>() }

    LaunchedEffect(state.rows) {
        state.rows.filter { it.habit.trackingMode == TrackingMode.MINUTES.ordinal }.forEach { row ->
            if (!timerChoices.containsKey(row.habit.id)) {
                timerChoices[row.habit.id] = choiceStore.choiceFor(row.habit.id)
                    ?: TimerChoice.GOAL // default: run until today's remaining target
            }
        }
    }

    val plans by vm.plans.collectAsStateWithLifecycle()
    val moments by vm.moments.collectAsStateWithLifecycle()
    val archived by vm.archived.collectAsStateWithLifecycle()
    val is24 = com.chiraglabs.meru.ui.components.rememberIs24Hour()
    // Every habit as the filter sees it; rank follows the by-moment list.
    val filterItems = remember(state.rows, state.pausedHabits, archived, plans, state.tagIdsByHabit) {
        val byMoment = state.rows.mapNotNull { r -> plans[r.habit.id]?.let { r.habit to it } }
            .groupBy { it.second.group }
            .toSortedMap(compareBy { it.ordinal })
            .values.flatMap { HabitGroups.order(it) }
            .map { it.first }
        val rest = (state.rows.map { it.habit } - byMoment.toSet()).sortedBy { it.title.lowercase() }
        fun item(h: HabitEntity, status: HabitShow, rank: Int) = FilterItem(
            id = h.id,
            name = h.title,
            kind = TypeChip.entries.first { it != TypeChip.ALL && it.matches(h) },
            status = status,
            tagIds = state.tagIdsByHabit[h.id].orEmpty() + listOfNotNull(h.linkedTagId),
            strength = plans[h.id]?.strength?.takeIf { !h.isAccumulating },
            streak = plans[h.id]?.score?.streak ?: 0,
            rank = rank,
        )
        val active = (byMoment + rest).mapIndexed { i, h -> item(h, HabitShow.ACTIVE, i) }
        val paused = state.pausedHabits.sortedBy { it.title.lowercase() }.mapIndexed { i, h -> item(h, HabitShow.PAUSED, active.size + i) }
        val gone = archived.sortedBy { it.title.lowercase() }.mapIndexed { i, h -> item(h, HabitShow.ARCHIVED, active.size + paused.size + i) }
        active + paused + gone
    }
    val visibleIds = remember(filterItems, filter) { HabitFilters.result(filterItems, filter).map { it.id }.toSet() }
    var timeActionsId by rememberSaveable { mutableStateOf<Long?>(null) }
    val timeActionsRow: HabitRowUi? = timeActionsId?.let { id -> state.rows.firstOrNull { it.habit.id == id } }

    fun remainingSeconds(row: HabitRowUi) = ((row.effectiveTarget - row.todayEffort) * 60).toInt().coerceAtLeast(1)
    fun startTimer(row: HabitRowUi, limitSec: Int?) {
        SessionTimerService.start(context, habitId = row.habit.id, title = row.habit.title, icon = row.habit.icon, limitSeconds = limitSec)
        onOpenTimer(row.habit.id, row.habit.title, row.habit.icon, limitSec, row.habit.colorKey)
    }
    /** Every log here offers Undo for 5 s (Undo board). */
    fun undoable(message: String, detail: String? = null, undo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showUndo(message, detail)) undo()
        }
    }

    fun onDial(row: HabitRowUi) {
        val h = row.habit
        when {
            timerState?.habitId == h.id ->
                onOpenTimer(h.id, h.title, h.icon, timerState?.limitSeconds, h.colorKey)
            row.isAccumulating -> {
                val step = row.paceStep.coerceAtLeast(1).toDouble()
                vm.addCountEvent(h, step)
                undoable("+${Schedule.formatAmount(step)} · ${h.title}") { vm.logCountCorrection(h, -step) }
            }
            h.trackingMode == TrackingMode.MINUTES.ordinal -> {
                val choice = timerChoices[h.id] ?: TimerChoice.GOAL
                startTimer(
                    row,
                    when (choice.mode) {
                        TimerChoice.Mode.GOAL -> remainingSeconds(row)
                        TimerChoice.Mode.SIMPLE -> null
                        TimerChoice.Mode.PRESET -> choice.presetMinutes?.takeIf { it > 0 }?.times(60)
                    },
                )
            }
            h.trackingMode == TrackingMode.COUNT.ordinal ->
                if (row.doneToday) {
                    logAmountId = h.id
                } else {
                    val step = row.paceStep.coerceAtLeast(1).toDouble()
                    vm.checkIn(h, step)
                    val unit = h.unit.ifBlank { "times" }
                    val word = if (step == 1.0) singularUnit(unit) ?: unit else unit
                    undoable("+${Schedule.formatAmount(step)} $word · ${Schedule.formatAmount(row.todayEffort + step)} of ${Schedule.formatAmount(row.effectiveTarget)}") {
                        vm.decrementCheckIn(h, step)
                    }
                }
            row.steps.isNotEmpty() -> {
                vm.toggleAllSteps(h)
                undoable((if (row.doneToday) "Unmarked " else "Kept ") + h.title) { vm.toggleAllSteps(h) }
            }
            else -> {
                vm.toggleCheckIn(h)
                undoable((if (row.doneToday) "Unmarked " else "Kept ") + h.title) { vm.toggleCheckIn(h) }
            }
        }
    }
    fun onDialLong(row: HabitRowUi) {
        when {
            row.habit.trackingMode == TrackingMode.MINUTES.ordinal -> timeActionsId = row.habit.id
            row.habit.trackingMode == TrackingMode.COUNT.ordinal -> logAmountId = row.habit.id
            else -> onOpenHistory?.invoke(row.habit.id)
        }
    }

    Box(Modifier.fillMaxSize()) {
        val lazyListState = rememberLazyListState()
        val listScrolled by remember {
            derivedStateOf { lazyListState.firstVisibleItemIndex > 0 || lazyListState.firstVisibleItemScrollOffset > 0 }
        }
        Column(Modifier.fillMaxSize()) {
            val pausedCount = state.pausedHabits.size
            MeruScreenHeader(
                kicker = "${state.rows.size} ACTIVE" + if (pausedCount > 0) " · $pausedCount PAUSED" else "",
                title = "Habits",
                scrolled = listScrolled,
                subtitle = if (state.rows.isEmpty() && pausedCount == 0) {
                    "Track what matters, one step at a time"
                } else {
                    "Grouped by the moment they hang on. Tap for history, hold to edit."
                },
                tools = {
                    HeaderTool(androidx.compose.material.icons.Icons.Rounded.Tune, if (filter.changes > 0) "Filter and sort, ${filter.changes} on" else "Filter and sort") {
                        showFilterSheet = true
                    }
                    HeaderTool(MeruNavIcons.SettingsOutlined, "Settings", onOpenSettings)
                },
            )
            if (state.isLoading) {
                Box(Modifier.fillMaxSize())
            } else if (state.rows.isEmpty() && state.pausedHabits.isEmpty() && archived.isEmpty()) {
                HabitsEmpty()
            } else {
                // The chips count active habits under the tag filter, whatever the kind.
                val chipBase = filter.copy(kind = TypeChip.ALL, show = setOf(HabitShow.ACTIVE))
                val counts = TypeChip.entries.associateWith { HabitFilters.result(filterItems, chipBase.copy(kind = it)).size }
                val shown = state.rows.filter { it.habit.id in visibleIds }
                val grouped = shown
                    .mapNotNull { r -> plans[r.habit.id]?.let { r to it } }
                    .groupBy { it.second.group }
                    .toSortedMap(compareBy { it.ordinal })
                val momentMinutes = moments.associate { it.id to it.minuteOfDay }
                val pausedShown = state.pausedHabits.filter { it.id in visibleIds }
                val archivedShown = archived.filter { it.id in visibleIds }
                @Composable
                fun HabitRow(row: HabitRowUi, info: HabitPlanInfo, divider: Boolean, chainAbove: Boolean = false, chainBelow: Boolean = false) {
                    val habit = row.habit
                    LibraryRow(
                        row = row,
                        info = info,
                        is24 = is24,
                        divider = divider,
                        chainAbove = chainAbove,
                        chainBelow = chainBelow,
                        timerRunning = timerState?.habitId == habit.id,
                        onOpen = { onOpenHistory?.invoke(habit.id) ?: run { editingId = habit.id } },
                        onEdit = { editingId = habit.id },
                        onDial = { onDial(row) },
                        onDialLong = { onDialLong(row) },
                        onStep = { i ->
                            vm.toggleStep(row.habit, i)
                            undoable("Step changed · ${row.habit.title}") { vm.toggleStep(row.habit, i) }
                        },
                    )
                }
                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 0.dp, bottom = BottomButtons.Clear),
                ) {
                    item(key = "chips") { TypeChips(filter.kind, counts) { vm.setKind(it) } }
                    if (filter.order == com.chiraglabs.meru.settings.HabitSortMode.MOMENT) {
                        grouped.forEach { (group, rows) ->
                            val ordered = HabitGroups.order(rows.map { it.first.habit to it.second })
                            val rowById = rows.associate { it.first.habit.id to it.first }
                            item(key = "group_${group.name}") {
                                GroupLabel(
                                    group.label,
                                    groupNote(group, ordered, is24) { momentMinutes[it] },
                                    mark = if (ordered.any { it.second.momentId != null }) GroupMark.DIAMOND else GroupMark.CIRCLE,
                                )
                                GroupPanel {
                                    ordered.forEachIndexed { i, (habit, info) ->
                                        HabitRow(
                                            rowById.getValue(habit.id),
                                            info,
                                            divider = i > 0,
                                            chainAbove = info.afterHabitId != null && ordered.getOrNull(i - 1)?.first?.id == info.afterHabitId,
                                            chainBelow = ordered.getOrNull(i + 1)?.second?.afterHabitId == habit.id,
                                        )
                                    }
                                }
                            }
                        }
                    } else if (shown.isNotEmpty()) {
                        // Needs attention, streak or name: one panel in that order.
                        val order = HabitFilters.sort(filterItems.filter { it.status == HabitShow.ACTIVE && it.id in visibleIds }, filter.order)
                        val rowById = shown.associateBy { it.habit.id }
                        item(key = "flat") {
                            Spacer(Modifier.height(14.dp))
                            GroupPanel {
                                order.mapNotNull { rowById[it.id] }.forEachIndexed { i, row ->
                                    plans[row.habit.id]?.let { HabitRow(row, it, divider = i > 0) }
                                }
                            }
                        }
                    }
                    if (pausedShown.isNotEmpty()) {
                        item(key = "paused") {
                            GroupLabel("Paused", "streaks frozen, strength held", GroupMark.SQUARE, top = 24.dp)
                            PausedPanel(
                                pausedShown,
                                onOpen = { onOpenHistory?.invoke(it.id) ?: run { editingId = it.id } },
                                onEdit = { editingId = it.id },
                                onResume = { h ->
                                    vm.resumeHabit(h) { onHabitsChanged() }
                                    scope.launch {
                                        if (snackbar.showUndo("${h.title} resumed")) vm.undoResume(h) { onHabitsChanged() }
                                    }
                                },
                            )
                        }
                    }
                    if (archivedShown.isNotEmpty()) {
                        item(key = "archived") {
                            GroupLabel("Archived", "history kept", GroupMark.SQUARE, top = 24.dp)
                            ArchivedPanel(
                                archivedShown,
                                onOpen = { onOpenHistory?.invoke(it.id) },
                                onRestore = { vm.restoreHabit(it) },
                            )
                        }
                    } else if (archived.isNotEmpty() && HabitShow.ARCHIVED !in filter.show) {
                        item(key = "archived") { ArchivedLink(archived.size, onOpenEffort) }
                    }
                }
            }
        }
        MeruFab(
            onClick = { showNew = true },
            contentDescription = "New habit",
            label = "New habit",
            // Folds to the + once the list moves, so it stops covering the dial of the row beside it.
            expanded = !listScrolled,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = BottomButtons.Side, bottom = BottomButtons.NewBottom),
        )
        // Habits keeps its own snackbar 12 dp above the mic, so Undo never covers it.
        com.chiraglabs.meru.ui.components.MeruSnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).padding(bottom = BottomButtons.Clear),
        )
    }

    val editorHabit = editing
    val editorRow = editorHabit?.let { e -> state.rows.firstOrNull { it.habit.id == e.id } }
    val initialTagIds = remember(editorRow) { editorRow?.tags?.map { it.id }?.toSet() ?: emptySet() }
    val accumulatingHabitLinkedTagIds = remember(state.rows, editorHabit) {
        state.rows.filter { it.isAccumulating && it.habit.id != editorHabit?.id }
            .mapNotNull { it.habit.linkedTagId }
            .toSet()
    }
    if (showNew || editorHabit != null) {
        HabitEditorSheet(
            initial = editorHabit,
            allTags = state.tags,
            initialTagIds = initialTagIds,
            accumulatingHabitLinkedTagIds = accumulatingHabitLinkedTagIds,
            hasHistory = editorRow?.hasHistory ?: false,
            onSave = { habit, tagIds ->
                vm.saveHabitWithTags(habit, tagIds) { onHabitsChanged() }
                editingId = null
                showNew = false
            },
            onCreateTag = { name -> vm.createTag(name) },
            onCreateTagWithColorAndIcon = { name, colorKey, icon -> vm.createTag(name, colorKey, icon) },
            onPause = editorHabit?.let { habit ->
                { until ->
                    vm.pauseHabit(habit, until) { onHabitsChanged() }
                    editingId = null
                    undoable(pausedWords(habit.title, until), PAUSED_DETAIL) { vm.undoPause(habit) { onHabitsChanged() } }
                }
            },
            onResume = editorHabit?.let { habit ->
                {
                    vm.resumeHabit(habit) { onHabitsChanged() }
                    editingId = null
                }
            },
            onDelete = editorHabit?.let { habit ->
                {
                    if (timerState?.habitId == habit.id) {
                        SessionTimerService.cancel(context)
                    }
                    vm.delete(habit) { onHabitsChanged() }
                    undoable("${habit.title} archived", ARCHIVED_DETAIL) { vm.restoreHabit(habit) }
                }
            },
            onDeleteForever = editorHabit?.let { habit ->
                {
                    if (timerState?.habitId == habit.id) {
                        SessionTimerService.cancel(context)
                    }
                    vm.deleteForever(habit) { onHabitsChanged() }
                }
            },
            onDismiss = {
                editingId = null
                showNew = false
            },
        )
    }

    val checkIn = checkInHabit
    if (checkIn != null) {
        EffortDialog(
            row = checkIn,
            onAdd = { value ->
                if (checkIn.isAccumulating) {
                    vm.addCountEvent(checkIn.habit, value)
                } else {
                    vm.checkIn(checkIn.habit, value)
                }
                checkInHabitId = null
            },
            onSubtract = { value ->
                if (checkIn.isAccumulating) {
                    vm.logCountCorrection(checkIn.habit, -value)
                } else {
                    vm.decrementCheckIn(checkIn.habit, value)
                }
                checkInHabitId = null
            },
            onReset = {
                if (!checkIn.isAccumulating) {
                    vm.resetToday(checkIn.habit)
                }
                checkInHabitId = null
            },
            onDismiss = { checkInHabitId = null },
        )
    }

    logAmountId?.let { id ->
        LogAmountSheet(
            habitId = id,
            onOlderDay = {
                logAmountId = null
                backfillDay = Schedule.startOfDayMillis(System.currentTimeMillis()) - 2 * 86_400_000L
            },
            onDismiss = { logAmountId = null },
        )
    }
    backfillDay?.let { day -> BackfillSheet(startDay = day, onDismiss = { backfillDay = null }) }

    val deleteForeverRow = deleteForeverTarget
    if (deleteForeverRow != null) {
        MeruConfirmDialog(
            title = "Delete habit forever?",
            message = "This permanently deletes “${deleteForeverRow.habit.title}” and all completion and effort history. This cannot be undone.",
            confirmLabel = "Delete forever",
            isDestructive = true,
            onConfirm = {
                val habit = deleteForeverRow.habit
                deleteForeverTargetId = null
                scope.launch {
                    if (timerState?.habitId == habit.id) {
                        SessionTimerService.cancel(context)
                    }
                    vm.deleteForever(habit)
                    onHabitsChanged()
                }
            },
            onDismiss = { deleteForeverTargetId = null },
        )
    }

    val archiveRow = archiveTarget
    if (archiveRow != null) {
        MeruConfirmDialog(
            title = "Archive habit?",
            message = "“${archiveRow.habit.title}” will be hidden from Today's Practices. Its history is preserved and can be restored anytime.",
            confirmLabel = "Archive",
            onConfirm = {
                val habit = archiveRow.habit
                archiveTargetId = null
                scope.launch {
                    if (timerState?.habitId == habit.id) {
                        SessionTimerService.cancel(context)
                    }
                    vm.delete(habit)
                    onHabitsChanged()
                }
            },
            onDismiss = { archiveTargetId = null },
        )
    }

    val timeRow = timeActionsRow
    if (timeRow != null) {
        com.chiraglabs.meru.ui.focus.StartOptions(
            habit = timeRow.habit,
            info = plans[timeRow.habit.id],
            goalMinutes = timeRow.effectiveTarget,
            doneMinutes = timeRow.todayEffort,
            onStarted = { limit -> onOpenTimer(timeRow.habit.id, timeRow.habit.title, timeRow.habit.icon, limit, timeRow.habit.colorKey) },
            onDismiss = {
                val id = timeRow.habit.id
                timeActionsId = null
                scope.launch { choiceStore.choiceFor(id)?.let { timerChoices[id] = it } }
            },
        )
    }
    if (showFilterSheet) {
        val habitTagIds = filterItems.flatMap { it.tagIds }.toSet()
        HabitFilterSheet(
            items = filterItems,
            // Most-used first, as the board lists them.
            tags = state.tags.filter { it.id in habitTagIds }
                .sortedWith(compareByDescending<com.chiraglabs.meru.data.TagEntity> { t -> filterItems.count { t.id in it.tagIds } }.thenBy { it.name.lowercase() }),
            taskOnlyTags = state.tags.filter { it.id !in habitTagIds && (state.tagUsageCounts[it.id]?.second ?: 0) > 0 }.map { it.name },
            initial = filter,
            onApply = { f ->
                vm.applyFilter(f)
                showFilterSheet = false
            },
            onDismiss = { showFilterSheet = false },
        )
    }
}

@Composable
private fun HabitsEmpty() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.Checklist,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "No habits yet",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Add a habit to begin your practice.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}


/**
 * Effort check-in for COUNT/MINUTES habits. Shows today's total, lets the
 * user log the actual amount they did (effort is the point), with quick
 * chips and a reset for mistakes.
 */
@Composable
private fun EffortDialog(
    row: HabitRowUi,
    onAdd: (Double) -> Unit,
    onSubtract: ((Double) -> Unit)? = null,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val habit = row.habit
    val isCount = habit.trackingMode == TrackingMode.COUNT.ordinal
    val rawUnit = if (row.isAccumulating) {
        (row.habit.unitLabel ?: row.habit.unit).ifBlank { "" }
    } else if (isCount) {
        habit.unit.ifBlank { "" }
    } else {
        "min"
    }
    val isGenericUnit = rawUnit.isBlank() || rawUnit.equals("times", ignoreCase = true)
    val unit = if (isGenericUnit) "" else rawUnit
    val target = habit.target.coerceAtLeast(1.0)
    val currentLogged = if (row.isAccumulating) {
        if (row.todayCount > 0) row.todayCount else row.lifetimeCount
    } else {
        row.todayEffort
    }

    val quickChips = remember(isCount, row.isAccumulating, target, row.paceStep) {
        if (!isCount) {
            listOf(5.0, 15.0, 25.0, 60.0)
        } else {
            val baseChips = if (row.isAccumulating || target >= 20.0) {
                listOf(1.0, 5.0, 10.0, 25.0)
            } else {
                listOf(1.0, 2.0, 5.0, 10.0)
            }
            if (row.paceStep > 1 && row.paceStep.toDouble() !in baseChips) {
                (baseChips + row.paceStep.toDouble()).sorted()
            } else {
                baseChips
            }
        }
    }

    var textValue by remember(row.habit.id) {
        mutableStateOf(if (row.paceStep > 1) row.paceStep.toString() else "1")
    }
    val parsedAmount = textValue.toDoubleOrNull() ?: 0.0
    val amount = parsedAmount.coerceIn(0.0, 9999.0)

    val overTarget = (row.todayEffort - target).coerceAtLeast(0.0)
    val haptic = LocalHapticFeedback.current
    // The habit's own accent — the tag palette has no "indigo"/"teal" keys and
    // would fall back to a name-hashed colour that matches nothing on screen.
    val accent = habitAccent(habit)
    val canDeduct = currentLogged > 0.0 && onSubtract != null && amount > 0.0
    val canReset = row.todayEffort > 0.0 && !row.isAccumulating

    MeruAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.container),
                    contentAlignment = Alignment.Center,
                ) {
                    HabitIcon(
                        key = habit.icon.ifBlank { "meditation" },
                        tint = accent.main,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (row.isAccumulating) "Log Practice" else "Log Effort",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = habit.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (row.isAccumulating) "Lifetime total" else "Today's progress",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (row.isAccumulating) {
                                Text(
                                    text = "${Schedule.formatAmount(row.lifetimeCount)}${if (unit.isNotBlank()) " $unit" else ""}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                Text(
                                    text = "${Schedule.formatAmount(row.todayEffort)} / ${Schedule.formatAmount(target)}${if (unit.isNotBlank()) " $unit" else ""}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (row.progress >= 1f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        if (!row.isAccumulating) {
                            Spacer(Modifier.height(8.dp))
                            ThinProgress(
                                fraction = row.progress,
                                height = 5.dp,
                                fill = MaterialTheme.colorScheme.primary,
                                track = MaterialTheme.colorScheme.surfaceContainerHighest,
                                showThumb = false,
                            )
                            if (overTarget > 0) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "+${Schedule.formatAmount(overTarget)}${if (unit.isNotBlank()) " $unit" else ""} beyond daily goal",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Amount to log or deduct",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium,
                    )
                    if (row.paceStep > 1 && isCount) {
                        Text(
                            text = "Pace: ${row.paceStep}${if (unit.isNotBlank()) " $unit" else ""}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val canDec = (textValue.toDoubleOrNull() ?: 0.0) > 1.0
                    val isDark = isSystemInDarkTheme()
                    val decInteraction = remember { MutableInteractionSource() }
                    val decPressed by decInteraction.collectIsPressedAsState()
                    val decScale by animateFloatAsState(
                        targetValue = if (decPressed) 0.92f else 1f,
                        animationSpec = tween(100),
                        label = "decPress",
                    )

                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val curr = textValue.toDoubleOrNull() ?: 1.0
                            val next = (curr - 1.0).coerceAtLeast(1.0)
                            textValue = if (next % 1.0 == 0.0) next.toInt().toString() else next.toString()
                        },
                        enabled = canDec,
                        interactionSource = decInteraction,
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = if (canDec) (if (isDark) 1.dp else 2.dp) else 0.dp,
                        border = BorderStroke(
                            1.dp,
                            if (canDec) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .graphicsLayer {
                                scaleX = decScale
                                scaleY = decScale
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Remove,
                                contentDescription = "Decrease",
                                tint = if (canDec) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    OutlinedTextField(
                        value = textValue,
                        onValueChange = { input ->
                            val filtered = input.filter { it.isDigit() || it == '.' }
                            if (filtered.count { it == '.' } <= 1 && filtered.length <= 5) {
                                textValue = filtered
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        textStyle = MaterialTheme.typography.titleMedium.copy(
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.Bold,
                        ),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        suffix = if (unit.isNotBlank()) {
                            {
                                Text(
                                    text = unit,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else null,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        ),
                    )

                    val canInc = (textValue.toDoubleOrNull() ?: 0.0) < 9999.0
                    val incInteraction = remember { MutableInteractionSource() }
                    val incPressed by incInteraction.collectIsPressedAsState()
                    val incScale by animateFloatAsState(
                        targetValue = if (incPressed) 0.92f else 1f,
                        animationSpec = tween(100),
                        label = "incPress",
                    )

                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val curr = textValue.toDoubleOrNull() ?: 0.0
                            val next = (curr + 1.0).coerceAtMost(9999.0)
                            textValue = if (next % 1.0 == 0.0) next.toInt().toString() else next.toString()
                        },
                        enabled = canInc,
                        interactionSource = incInteraction,
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = if (canInc) (if (isDark) 1.dp else 2.dp) else 0.dp,
                        border = BorderStroke(
                            1.dp,
                            if (canInc) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .graphicsLayer {
                                scaleX = incScale
                                scaleY = incScale
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = "Increase",
                                tint = if (canInc) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    quickChips.forEach { chip ->
                        val chipStr = Schedule.formatAmount(chip)
                        val isSelected = textValue == chipStr || (textValue.toDoubleOrNull() == chip)
                        EffortQuickChip(
                            label = if (isCount) chipStr else "${chipStr}m",
                            selected = isSelected,
                            onClick = {
                                textValue = chipStr
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
            ) {
                val formattedAmount = Schedule.formatAmount(amount)
                val buttonUnit = if (unit.isNotBlank() && unit.length <= 5) " $unit" else ""
                val deductAmount = minOf(amount, currentLogged)
                val formattedDeduct = Schedule.formatAmount(if (deductAmount > 0) deductAmount else amount)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MeruDialogSecondaryButton(
                        text = if (amount > 0) "− Deduct $formattedDeduct$buttonUnit" else "− Deduct",
                        onClick = {
                            if (deductAmount > 0 && onSubtract != null) {
                                onSubtract(deductAmount)
                            }
                        },
                        enabled = canDeduct,
                        modifier = Modifier.weight(1f),
                    )

                    MeruDialogPrimaryButton(
                        text = if (amount > 0) "+ Add $formattedAmount$buttonUnit" else "+ Add",
                        onClick = { onAdd(amount) },
                        enabled = amount > 0,
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (canReset) Arrangement.SpaceBetween else Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (canReset) {
                        TextButton(
                            onClick = onReset,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Text(
                                "Reset today",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    MeruDialogDismissButton(
                        text = "Cancel",
                        onClick = onDismiss,
                    )
                }
            }
        },
        dismissButton = null,
    )
}

@Composable
private fun EffortQuickChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = tween(durationMillis = 100),
        label = "chipPress",
    )
    val isDark = isSystemInDarkTheme()
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(150),
        label = "chipBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(150),
        label = "chipContent",
    )
    val targetElevation = if (selected) (if (isDark) 1.dp else 2.dp) else 0.dp
    val animatedElevation by animateDpAsState(
        targetValue = targetElevation,
        animationSpec = tween(150),
        label = "chipElevation",
    )
    val borderStroke = if (selected) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }

    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        interactionSource = interactionSource,
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        tonalElevation = 0.dp,
        shadowElevation = animatedElevation,
        border = borderStroke,
        modifier = modifier
            .height(38.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize(),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                ),
                color = contentColor,
            )
        }
    }
}

