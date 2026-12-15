package com.chiraglabs.meru.ui.tasks

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.chiraglabs.meru.data.StageEntity
import com.chiraglabs.meru.settings.TaskBoardMode
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.settled
import com.chiraglabs.meru.ui.theme.settledColor
import com.chiraglabs.meru.ui.theme.tagAccent
import kotlin.math.roundToInt

private val COLUMN_WIDTH = 200.dp
private val WellShape = RoundedCornerShape(22.dp)
private val CardShape = RoundedCornerShape(16.dp)

/** Red: overdue and High only. */
internal val boardDanger: Color
    @Composable @ReadOnlyComposable
    get() = if (isDarkScheme) InkSaffron.DangerDark else InkSaffron.Danger

/** A column's dot, from [BoardColumn.dot]: tasks have no hue. */
@Composable
internal fun boardDot(key: String): Color = when (key) {
    "ink3" -> Roles.ink3
    "saffron" -> Roles.now
    "ink" -> MaterialTheme.colorScheme.onSurface
    "danger" -> boardDanger
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

/**
 * The Board (TasksBoard board): Your stages · By date · By priority, the line
 * under them, then the columns in sunken wells. Tap a card on Your stages to
 * move it on; hold and drag any card to another column; hold and let go where
 * it is to open it.
 */
@Composable
internal fun TaskBoardView(
    state: TasksUiState,
    stages: List<StageEntity>,
    mode: TaskBoardMode,
    is24: Boolean,
    scroll: ScrollState,
    onMode: (TaskBoardMode) -> Unit,
    onTap: (TaskUi) -> Unit,
    onDrop: (TaskUi, BoardColumn) -> Unit,
    onEdit: (TaskUi) -> Unit,
    onAdd: (BoardColumn) -> Unit,
    onAddStage: () -> Unit,
    onEditStage: (StageEntity) -> Unit,
) {
    val columns = androidx.compose.runtime.remember(state.rows, stages, mode, state.options, state.today) {
        TaskBoard.columns(state.rows, stages, mode, state.options.filter, state.options.sort, state.today)
    }
    val drag = rememberTaskDragState()
    val rowState = rememberLazyListState()
    val view = LocalView.current
    val density = LocalDensity.current
    val latestColumns by rememberUpdatedState(columns)

    // Near an edge the lists carry the card on: sideways across columns, down a long column.
    LaunchedEffect(drag.dragging != null) {
        if (drag.dragging == null) return@LaunchedEffect
        val edge = with(density) { 48.dp.toPx() }
        val speed = with(density) { 9.dp.toPx() }
        while (drag.dragging != null) {
            val b = drag.containerBounds
            val p = drag.pointer
            val dx = when {
                p.x < b.left + edge -> -speed
                p.x > b.right - edge -> speed
                else -> 0f
            }
            val dy = when {
                p.y < b.top + edge -> -speed
                p.y > b.bottom - edge * 2.5f -> speed
                else -> 0f
            }
            if (dx != 0f) rowState.scrollBy(dx)
            if (dy != 0f) scroll.scrollBy(dy)
            withFrameNanos { }
            if (dx != 0f || dy != 0f) drag.refresh()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .taskDragContainer(
                drag,
                onLift = { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) },
                onHover = { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) },
                onDrop = { row, key, still ->
                    val target = latestColumns.firstOrNull { it.key == key }
                    when {
                        still -> onEdit(row)
                        target != null && target.droppable && !TaskBoard.sameColumn(row, target, stages, state.today) -> onDrop(row, target)
                    }
                },
            ),
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            ChipRow(TaskBoardMode.entries, mode, { it.label }, side = 20.dp, top = 0.dp) { onMode(it) }
            Text(
                TaskBoard.modeNote(mode),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
            )
            LazyRow(
                state = rowState,
                flingBehavior = rememberSnapFlingBehavior(rowState, SnapPosition.Start),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                items(columns, key = { it.key }) { col ->
                    BoardWell(
                        column = col,
                        mode = mode,
                        stages = stages,
                        state = state,
                        is24 = is24,
                        drag = drag,
                        others = columns.filter { it.key != col.key && it.droppable },
                        onTap = onTap,
                        onDrop = onDrop,
                        onEdit = onEdit,
                        onAdd = { onAdd(col) },
                        onEditStage = col.stage?.let { st -> { onEditStage(st) } },
                    )
                }
                if (mode == TaskBoardMode.STAGES) {
                    item(key = "add_stage") { AddStageButton(onAddStage) }
                }
            }
            Spacer(Modifier.height(120.dp))
        }

        // The card in the air: lifted to e3 under the finger.
        drag.dragging?.let { row ->
            val o = drag.pointer - drag.grab - drag.containerOrigin
            val w = with(density) { drag.cardSize.width.toDp() }
            Box(
                Modifier
                    .zIndex(10f)
                    .offset { IntOffset(o.x.roundToInt(), o.y.roundToInt()) }
                    .width(w)
                    .graphicsLayer { scaleX = 1.03f; scaleY = 1.03f },
            ) {
                BoardCardBody(
                    row = row,
                    due = TaskBoard.cardDue(row, state.today, is24, TaskBoard.showsWaitingNote(mode, row, stages)),
                    level = Elevation.E3,
                )
            }
        }
    }
}

@Composable
private fun BoardWell(
    column: BoardColumn,
    mode: TaskBoardMode,
    stages: List<StageEntity>,
    state: TasksUiState,
    is24: Boolean,
    drag: TaskDragState,
    others: List<BoardColumn>,
    onTap: (TaskUi) -> Unit,
    onDrop: (TaskUi, BoardColumn) -> Unit,
    onEdit: (TaskUi) -> Unit,
    onAdd: () -> Unit,
    onEditStage: (() -> Unit)?,
) {
    val hovered = drag.dragging != null && drag.hover == column.key && drag.from != column.key && column.droppable
    Column(
        Modifier
            .width(COLUMN_WIDTH)
            .dropTarget(drag, column.key)
            .clip(WellShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .settled(WellShape)
            .then(if (hovered) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f), WellShape) else Modifier)
            .padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(
                    if (onEditStage != null) {
                        Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = "Edit stage", onClick = onEditStage)
                    } else {
                        Modifier
                    },
                )
                .padding(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 8.dp)
                .semantics(mergeDescendants = true) {
                    heading()
                    contentDescription = "${column.name}, ${column.cards.size}"
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(boardDot(column.dot)))
            Text(
                column.name,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(
                "${column.cards.size}",
                style = MeruMono.kicker.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        column.cards.forEach { row ->
            val next = if (mode == TaskBoardMode.STAGES) {
                val id = TaskBoard.nextStage(row, stages)
                stages.firstOrNull { it.id == id }?.name
            } else {
                null
            }
            val lifted = drag.dragging?.task?.id == row.task.id
            Box(
                Modifier
                    .padding(bottom = 8.dp)
                    .fillMaxWidth()
                    .dragCard(drag, row)
                    .alpha(if (lifted) 0.35f else 1f)
                    .semantics {
                        customActions = buildList {
                            others.forEach { o -> add(CustomAccessibilityAction("Move to ${o.name}") { onDrop(row, o); true }) }
                            add(CustomAccessibilityAction("Edit") { onEdit(row); true })
                        }
                    },
            ) {
                BoardCardBody(
                    row = row,
                    due = TaskBoard.cardDue(row, state.today, is24, TaskBoard.showsWaitingNote(mode, row, stages)),
                    level = Elevation.E1,
                    onClick = { onTap(row) },
                    clickLabel = next?.let { "Move to $it" } ?: "Edit",
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onAdd)
                .semantics { contentDescription = "Add a task to ${column.name}" }
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                "+ Add",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * One card: title, flag · due · tag, the checklist bar. A done card settles:
 * no lift, struck through.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoardCardBody(
    row: TaskUi,
    due: String,
    level: Elevation,
    onClick: (() -> Unit)? = null,
    clickLabel: String? = null,
) {
    val t = row.task
    val done = t.done
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (done) Modifier else Modifier.elevation(level, CardShape))
            .clip(CardShape)
            .background(if (done) settledColor else MaterialTheme.colorScheme.surface)
            .then(if (done) Modifier.settled(CardShape) else Modifier)
            .then(
                if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = clickLabel, onClick = onClick) else Modifier,
            )
            .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 9.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = listOfNotNull(
                    t.title,
                    if (t.priority == 2 && !done) "High priority" else null,
                    due,
                    row.tags.firstOrNull()?.name,
                    if (row.checklistTotal > 0) "${row.checklistDone} of ${row.checklistTotal} done" else null,
                ).joinToString(", ")
            },
    ) {
        Text(
            t.title,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold),
            color = if (done) Roles.ink3 else MaterialTheme.colorScheme.onSurface,
            textDecoration = if (done) TextDecoration.LineThrough else null,
        )
        // Wraps rather than cutting the date short: at large font the tag drops to its own line.
        androidx.compose.foundation.layout.FlowRow(
            Modifier.padding(top = 6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (t.priority == 2 && !done) Icon(TaskIcons.Flag, null, tint = boardDanger, modifier = Modifier.size(11.dp))
            Text(
                due,
                style = MeruMono.kicker.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
                color = if (row.overdue) boardDanger else ink2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            row.tags.firstOrNull()?.let { tag ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(tagAccent(tag).main))
                    Text(
                        tag.name,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                        color = ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (row.checklistTotal > 0) {
            val pct = row.checklistDone.toFloat() / row.checklistTotal
            Box(
                Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Box(Modifier.fillMaxWidth(pct).height(4.dp).background(MaterialTheme.colorScheme.onSurface))
            }
        }
    }
}

/** "+ Stage": an outlined slot after the last column. */
@Composable
private fun AddStageButton(onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val line = if (isDarkScheme) MaterialTheme.colorScheme.surfaceContainerHighest else Color(0xFFDAD5CA)
    Box(
        Modifier
            .width(120.dp)
            .height(44.dp)
            .clip(shape)
            .border(1.5.dp, line, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Add a stage" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "+ Stage",
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
