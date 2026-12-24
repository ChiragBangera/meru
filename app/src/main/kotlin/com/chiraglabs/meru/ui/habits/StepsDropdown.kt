package com.chiraglabs.meru.ui.habits

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.decodeSteps
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.habitAccent
import com.chiraglabs.meru.ui.theme.isDarkScheme

/** One of today's asked steps with its place in the habit's full step list (what toggles use). */
data class AskedStep(val index: Int, val title: String, val done: Boolean)

/** Today's asked steps; weekday-only steps sit out weekends but keep their full-list index. */
fun askedSteps(habit: HabitEntity, day: Long): List<AskedStep> =
    decodeSteps(habit.stepsJson, forDay = day).withIndex()
        .filter { it.value.appliesOn(day) }
        .map { (i, s) -> AskedStep(i, s.title, s.done) }

/**
 * A check-off habit with steps: a "1/3 ▾" pill in place of the dial. Tap it
 * and today's steps float over the list, anchored to the row, so the card
 * never grows; tap a step to tick it. Hold the pill to tick (or clear) all.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StepsPill(
    habit: HabitEntity,
    /** [close] puts the menu away: it shows today, so a step kept for yesterday has nothing to show there. */
    onToggleStep: (index: Int, close: () -> Unit) -> Unit,
    onToggleAll: () -> Unit,
) {
    val today = Schedule.startOfDayMillis(System.currentTimeMillis())
    val steps = remember(habit.stepsJson, today) { askedSteps(habit, today) }
    val accent = habitAccent(habit)
    val haptic = LocalHapticFeedback.current
    var open by rememberSaveable(habit.id) { mutableStateOf(false) }
    val done = steps.count { it.done }
    val allDone = steps.isNotEmpty() && done == steps.size
    val bg = if (allDone) accent.main else accent.container
    val fg = if (allDone) (if (isDarkScheme) MaterialTheme.colorScheme.background else Color.White) else accent.onContainer
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "steps.chevron")
    val pillShape = RoundedCornerShape(18.dp)
    Box {
        Row(
            Modifier
                .height(36.dp)
                .clip(pillShape)
                .background(bg)
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = if (open) "Hide steps" else "Show steps",
                    onLongClickLabel = if (allDone) "Clear all steps" else "Tick all steps",
                    onClick = { open = !open },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        open = false
                        onToggleAll()
                    },
                )
                .semantics {
                    contentDescription = "${habit.title} steps"
                    stateDescription = "$done of ${steps.size} done"
                }
                .padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text("$done/${steps.size}", style = MeruMono.kicker.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp), color = fg)
            Canvas(Modifier.size(14.dp).rotate(turn)) {
                val p = Path().apply {
                    moveTo(size.width * 0.25f, size.height * 0.4f)
                    lineTo(size.width * 0.5f, size.height * 0.65f)
                    lineTo(size.width * 0.75f, size.height * 0.4f)
                }
                drawPath(p, fg, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        if (open) {
            val density = LocalDensity.current
            val gap = with(density) { 6.dp.roundToPx() }
            val pad = with(density) { 28.dp.roundToPx() }
            Popup(
                popupPositionProvider = remember(gap, pad) { BelowOrAbove(gap, pad) },
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                // Room around the menu so its shadow isn't cut off by the popup window.
                Box(Modifier.padding(28.dp)) {
                    StepsMenu(habit.title, steps, accent.main) { step ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleStep(step.index) { open = false }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepsMenu(title: String, steps: List<AskedStep>, main: Color, onTap: (AskedStep) -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val ink3 = Roles.ink3
    val check = if (isDarkScheme) MaterialTheme.colorScheme.background else Color.White
    val left = steps.count { !it.done }
    Column(
        Modifier
            .width(264.dp)
            .elevation(Elevation.E2, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(8.dp),
    ) {
        steps.forEach { step ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Checkbox, onClickLabel = (if (step.done) "Untick " else "Tick ") + step.title) { onTap(step) }
                    .semantics { stateDescription = if (step.done) "Done" else "Not done" }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(22.dp)) {
                    val r = size.minDimension / 2
                    if (step.done) {
                        drawCircle(main, r)
                        val s = size.width / 24f
                        val p = Path().apply { moveTo(6.5f * s, 12.5f * s); lineTo(10.5f * s, 16.5f * s); lineTo(17.5f * s, 8.5f * s) }
                        drawPath(p, check, style = Stroke(2.6f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    } else {
                        drawCircle(ink3, r - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    step.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        textDecoration = if (step.done) TextDecoration.LineThrough else null,
                    ),
                    color = if (step.done) ink3 else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)))
        Text(
            when (left) {
                0 -> "$title kept for today".uppercase()
                1 -> "Last step keeps $title".uppercase()
                else -> "$left steps left · tick in any order".uppercase()
            },
            style = MeruMono.kicker.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.3.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 4.dp),
        )
    }
}

/** Right-aligned under the pill; above it when there's no room below. */
private class BelowOrAbove(private val gap: Int, private val pad: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.right + pad - popupContentSize.width).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val below = anchorBounds.bottom + gap - pad
        val y = if (below + popupContentSize.height <= windowSize.height) below else (anchorBounds.top - gap + pad - popupContentSize.height).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}
