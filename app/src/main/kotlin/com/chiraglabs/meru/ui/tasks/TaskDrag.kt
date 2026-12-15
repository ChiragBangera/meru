package com.chiraglabs.meru.ui.tasks

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Hold a card, then drag it to another column or square (Board, Matrix).
 * Cards and drop targets report where they are; the gesture runs on the
 * container, so a column scrolled away mid-drag can't lose it. After the hold
 * it takes the pointer before the scrolling lists see it.
 */
@Stable
class TaskDragState {
    /** The task in the air, or null. */
    var dragging by mutableStateOf<TaskUi?>(null)
        private set

    /** The finger, in root coordinates. */
    var pointer by mutableStateOf(Offset.Zero)
        private set

    /** Where the finger holds the card, from the card's top-left. */
    var grab by mutableStateOf(Offset.Zero)
        private set

    var cardSize by mutableStateOf(IntSize.Zero)
        private set

    /** The drop target under the finger. */
    var hover by mutableStateOf<String?>(null)
        private set

    /** Where the drag began, for "held and let go in place". */
    var from by mutableStateOf<String?>(null)
        private set

    var containerOrigin by mutableStateOf(Offset.Zero)
        internal set

    var containerBounds by mutableStateOf(Rect.Zero)
        internal set

    internal val cards = HashMap<Long, Pair<TaskUi, Rect>>()
    internal val targets = HashMap<String, Rect>()
    private var travelled = 0f

    internal fun start(rootDown: Offset): Boolean {
        val hit = cards.values.firstOrNull { it.second.contains(rootDown) } ?: return false
        dragging = hit.first
        grab = rootDown - hit.second.topLeft
        cardSize = IntSize(hit.second.width.toInt(), hit.second.height.toInt())
        pointer = rootDown
        travelled = 0f
        hover = targetAt(rootDown)
        from = hover
        return true
    }

    internal fun move(by: Offset) {
        pointer += by
        travelled += by.getDistance()
        hover = targetAt(pointer)
    }

    /** Re-reads the target under a still finger after the lists scrolled. */
    internal fun refresh() {
        hover = targetAt(pointer)
    }

    internal fun end(): Triple<TaskUi, String?, Boolean>? {
        val row = dragging ?: return null
        val result = Triple(row, hover, travelled < STILL_PX && hover == from)
        dragging = null
        hover = null
        from = null
        return result
    }

    private fun targetAt(p: Offset): String? = targets.entries.firstOrNull { it.value.contains(p) }?.key

    private companion object {
        const val STILL_PX = 48f
    }
}

@Composable
fun rememberTaskDragState(): TaskDragState = remember { TaskDragState() }

/** A card that can be picked up. */
fun Modifier.dragCard(state: TaskDragState, row: TaskUi): Modifier = composed {
    DisposableEffect(row.task.id) { onDispose { state.cards.remove(row.task.id) } }
    onGloballyPositioned { state.cards[row.task.id] = row to it.boundsInRoot() }
}

/** A column or square that takes drops. */
fun Modifier.dropTarget(state: TaskDragState, key: String): Modifier = composed {
    DisposableEffect(key) { onDispose { state.targets.remove(key) } }
    onGloballyPositioned { state.targets[key] = it.boundsInRoot() }
}

/**
 * The container's gesture. [onLift] when a card is picked up, [onHover] as the
 * target under it changes, [onDrop] with the target (null = nowhere) and
 * whether the card was only held and let go where it was.
 */
fun Modifier.taskDragContainer(
    state: TaskDragState,
    onLift: () -> Unit,
    onHover: () -> Unit,
    onDrop: (row: TaskUi, target: String?, heldInPlace: Boolean) -> Unit,
): Modifier = this
    .onGloballyPositioned {
        state.containerOrigin = it.positionInRoot()
        state.containerBounds = it.boundsInRoot()
    }
    .pointerInput(state) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // Wait out the hold without taking anything: a tap or a scroll stays the lists'.
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                    if (!c.pressed || c.isConsumed) return@withTimeoutOrNull true
                    if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull true
                }
                @Suppress("UNREACHABLE_CODE")
                true
            }
            if (ended != null) return@awaitEachGesture
            if (!state.start(state.containerOrigin + down.position)) return@awaitEachGesture
            onLift()
            var last = state.hover
            try {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull { it.id == down.id }
                    if (c == null || !c.pressed) {
                        c?.consume()
                        state.end()?.let { (row, target, still) -> onDrop(row, target, still) }
                        break
                    }
                    state.move(c.positionChange())
                    c.consume()
                    if (state.hover != last) {
                        last = state.hover
                        onHover()
                    }
                }
            } finally {
                // A gesture cut short (the screen left mid-drag) drops nothing.
                if (state.dragging != null) state.end()
            }
        }
    }
