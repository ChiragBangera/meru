package com.chiraglabs.meru.ui.tasks

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.chiraglabs.meru.ui.components.BottomButtons
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import kotlin.math.roundToInt

private val SquareShape = RoundedCornerShape(22.dp)
private val RowShape = RoundedCornerShape(12.dp)
private val SquareGap = 8.dp
private val MinSquare = 200.dp

/** The squares run to just above the dock; the mic and the FAB float over Let go's foot. */
private val BottomClear = 12.dp

/** Let go's list ends this far down, so its last row scrolls clear of both buttons. */
private val ButtonsClear = BottomButtons.Clear - BottomClear

/**
 * The Matrix (TasksMatrix board): urgent × important in four squares that
 * share the screen, each scrolling its own tasks. Tap a row's box to complete
 * it; tap the row to open it; hold and drag it to another square to change its
 * priority or date.
 */
@Composable
internal fun TaskMatrixView(
    state: TasksUiState,
    is24: Boolean,
    onComplete: (TaskUi) -> Unit,
    onEdit: (TaskUi) -> Unit,
    onDrop: (TaskUi, from: Quadrant, to: Quadrant) -> Unit,
) {
    val squares = remember(state.rows, state.options, state.today) {
        TaskMatrix.squares(state.rows, state.options.filter, state.options.sort, state.today)
    }
    val drag = rememberTaskDragState()
    val view = LocalView.current
    val density = LocalDensity.current
    val latestToday by rememberUpdatedState(state.today)

    val scrolls = Quadrant.entries.associateWith { rememberScrollState() }

    // A held card near a square's top or bottom edge scrolls that square.
    LaunchedEffect(drag.dragging != null) {
        if (drag.dragging == null) return@LaunchedEffect
        val edge = with(density) { 40.dp.toPx() }
        val speed = with(density) { 6.dp.toPx() }
        while (drag.dragging != null) {
            val q = Quadrant.entries.firstOrNull { it.name == drag.hover }
            val b = q?.let { drag.targets[it.name] }
            if (q != null && b != null) {
                val p = drag.pointer
                val dy = when {
                    p.y < b.top + edge * 2 -> -speed
                    p.y > b.bottom - edge -> speed
                    else -> 0f
                }
                if (dy != 0f) scrolls.getValue(q).scrollBy(dy)
            }
            withFrameNanos { }
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .taskDragContainer(
                drag,
                onLift = { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) },
                onHover = { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) },
                onDrop = { row, key, still ->
                    val from = TaskMatrix.quadrantOf(row, latestToday)
                    val to = Quadrant.entries.firstOrNull { it.name == key }
                    when {
                        still -> onEdit(row)
                        to != null && to != from -> onDrop(row, from, to)
                    }
                },
            ),
    ) {
        // The squares share the height down to the dock. On a short screen
        // (landscape, large font) they keep a usable height and the page scrolls.
        val axis = 26.dp
        val squareHeight = maxOf(MinSquare, (maxHeight - axis - SquareGap - BottomClear) / 2)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = BottomClear),
        ) {
            Row(Modifier.fillMaxWidth().height(axis).padding(start = 18.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                AxisLabel("URGENT · BY TOMORROW", MaterialTheme.colorScheme.onSurfaceVariant, Modifier.weight(1f), fit = true)
                AxisLabel("NOT URGENT", MaterialTheme.colorScheme.onSurfaceVariant, Modifier.weight(1f), fit = true)
            }
            listOf(
                Triple("IMPORTANT", MaterialTheme.colorScheme.onSurfaceVariant, Quadrant.DO_NOW to Quadrant.PLAN_IT),
                Triple("LESS SO", MaterialTheme.colorScheme.onSurfaceVariant, Quadrant.SQUEEZE_IN to Quadrant.LET_GO),
            ).forEachIndexed { i, (label, labelColor, pair) ->
                Box(Modifier.fillMaxWidth().height(squareHeight + if (i == 0) 0.dp else SquareGap).padding(top = if (i == 0) 0.dp else SquareGap)) {
                    Row(
                        Modifier.padding(start = 18.dp).fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(pair.first, pair.second).forEach { q ->
                            Square(
                                q = q,
                                rows = squares[q].orEmpty(),
                                state = state,
                                is24 = is24,
                                drag = drag,
                                scroll = scrolls.getValue(q),
                                onComplete = onComplete,
                                onEdit = onEdit,
                                onDrop = onDrop,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                    AxisLabel(label, labelColor, Modifier.align(Alignment.CenterStart).padding(start = 2.dp).sideways())
                }
            }
        }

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
                MatrixRow(row, TaskMatrix.dueWords(row, state.today, is24), onPaper = false, level = Elevation.E3)
            }
        }
    }
}

@Composable
private fun AxisLabel(text: String, color: Color, modifier: Modifier = Modifier, fit: Boolean = false) {
    val style = MeruMono.kicker.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp, color = color, textAlign = TextAlign.Center)
    // Across the top the label shrinks to its half rather than clipping (360 dp at font 1.3).
    androidx.compose.foundation.text.BasicText(
        text,
        style = style,
        maxLines = 1,
        softWrap = false,
        autoSize = if (fit) androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = style.fontSize) else null,
        modifier = modifier,
    )
}

/** Turns a line of text to read upward, as the board's side labels. */
private fun Modifier.sideways(): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(Constraints(maxWidth = if (constraints.hasBoundedHeight) constraints.maxHeight else Constraints.Infinity))
    layout(p.height, p.width) {
        p.placeWithLayer(-(p.width - p.height) / 2, (p.width - p.height) / 2) { rotationZ = -90f }
    }
}

/**
 * Tasks have no hue (Foundations): titles are ink, and only Do now, the next
 * action, takes saffron text.
 */
@Composable
private fun titleColor(q: Quadrant): Color =
    if (q == Quadrant.DO_NOW) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface

@Composable
private fun Square(
    q: Quadrant,
    rows: List<TaskUi>,
    state: TasksUiState,
    is24: Boolean,
    drag: TaskDragState,
    scroll: ScrollState,
    onComplete: (TaskUi) -> Unit,
    onEdit: (TaskUi) -> Unit,
    onDrop: (TaskUi, Quadrant, Quadrant) -> Unit,
    modifier: Modifier,
) {
    val hovered = drag.dragging != null && drag.hover == q.name && drag.from != q.name
    Column(
        modifier
            .dropTarget(drag, q.name)
            .elevation(Elevation.E1, SquareShape)
            .clip(SquareShape)
            .background(MaterialTheme.colorScheme.surface)
            .then(if (hovered) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f), SquareShape) else Modifier)
            .padding(top = 12.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .semantics(mergeDescendants = true) {
                    heading()
                    contentDescription = "${q.title}, ${rows.size}. ${q.sub}"
                },
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                q.title,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold),
                color = titleColor(q),
                modifier = Modifier.weight(1f),
            )
            Text(
                "${rows.size}",
                style = MeruMono.kicker.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            q.sub,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp).clearAndSetSemantics {},
        )
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 18.dp, vertical = 16.dp), contentAlignment = Alignment.Center) {
                Text(
                    q.empty,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            return@Column
        }
        // The rows scroll inside the square; the last one fades out while more wait below.
        Column(
            Modifier
                .padding(top = 6.dp)
                .fillMaxWidth()
                .weight(1f)
                .fadeBottom(scroll.canScrollForward)
                .verticalScroll(scroll)
                .padding(start = 10.dp, end = 10.dp, bottom = if (q == Quadrant.LET_GO) ButtonsClear else 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
        rows.forEach { row ->
            val lifted = drag.dragging?.task?.id == row.task.id
            Box(
                Modifier
                    .fillMaxWidth()
                    .dragCard(drag, row)
                    .alpha(if (lifted) 0.35f else 1f)
                    .semantics {
                        customActions = buildList {
                            Quadrant.entries.filter { it != q }.forEach { to ->
                                add(CustomAccessibilityAction("Move to ${to.title}") { onDrop(row, q, to); true })
                            }
                        }
                    },
            ) {
                MatrixRow(
                    row = row,
                    due = TaskMatrix.dueWords(row, state.today, is24),
                    onPaper = true,
                    level = Elevation.E1,
                    onComplete = { onComplete(row) },
                    onOpen = { onEdit(row) },
                )
            }
        }
        }
    }
}

/** Fades the bottom 18 dp to nothing, as the board's squares do when more rows wait. */
private fun Modifier.fadeBottom(on: Boolean): Modifier =
    if (!on) this else this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val h = 18.dp.toPx()
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - h, endY = size.height),
                topLeft = Offset(0f, size.height - h),
                blendMode = BlendMode.DstIn,
            )
        }

/**
 * One row in a square: the 16 dp box (red when overdue), title, due words.
 * In a square it sits on the sunken neutral; lifted in a drag it is a raised card.
 */
@Composable
private fun MatrixRow(
    row: TaskUi,
    due: String,
    onPaper: Boolean,
    level: Elevation,
    onComplete: (() -> Unit)? = null,
    onOpen: (() -> Unit)? = null,
) {
    val t = row.task
    val lifted = level == Elevation.E3
    val boxColor = if (row.overdue) boardDanger else Roles.ink3
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .then(if (!onPaper || lifted) Modifier.elevation(level, RowShape) else Modifier)
            .clip(RowShape)
            .background(if (onPaper && !lifted) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface)
            .then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClickLabel = "Edit", onClick = onOpen) else Modifier)
            .padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 30.dp, height = 40.dp)
                .then(
                    if (onComplete != null) {
                        Modifier
                            .clickable(role = Role.Checkbox, onClickLabel = "Complete", onClick = onComplete)
                            .semantics { contentDescription = "Complete ${t.title}" }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(16.dp).border(2.dp, boxColor, RoundedCornerShape(5.dp)))
        }
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(
                t.title,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                due,
                style = MeruMono.kicker.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
                color = if (row.overdue) boardDanger else MaterialTheme.colorScheme.onSurfaceVariant,
                // Two lines at large font so "Overdue · Thu, Oct 15" keeps its date.
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
