package com.chiraglabs.meru.ui.calendar

import com.chiraglabs.meru.ui.components.LiveButton
import androidx.compose.ui.zIndex

import androidx.compose.ui.semantics.heading

import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.runtime.getValue

import androidx.compose.foundation.layout.padding

import androidx.compose.foundation.layout.offset

import androidx.compose.foundation.layout.heightIn

import androidx.compose.foundation.layout.height

import androidx.compose.foundation.layout.fillMaxWidth

import androidx.compose.foundation.layout.Column

import androidx.compose.foundation.border

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.ui.components.MarkState
import com.chiraglabs.meru.ui.components.StateMark
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.habitAccent
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlin.math.PI

// Pieces the three Calendar views share: ‹ › buttons, day rings, marks,
// moment diamonds and the colours the boards draw that have no theme role.

/** The ‹ › pair beside the date line: 44 dp outlined squares (board Day). */
@Composable
fun NavPair(previous: String, next: String, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NavSquare(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, previous, onPrevious)
        NavSquare(Icons.AutoMirrored.Rounded.KeyboardArrowRight, next, onNext)
    }
}

@Composable
private fun NavSquare(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .size(44.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
    }
}

/**
 * Calendar's header (boards Day, Week, Month): "Calendar" with a pill back to
 * now, the Day · Week · Month switch, then the date line, its counts in mono
 * and ‹ ›. A soft shade falls below once content scrolls under it.
 */
@Composable
fun CalendarHeader(
    pill: String,
    onPill: () -> Unit,
    switch: @Composable () -> Unit,
    title: String,
    kicker: String,
    previous: String,
    next: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    scrolled: Boolean,
    /** The gear, as on Today, Habits and Effort; null leaves it out. */
    onOpenSettings: (() -> Unit)? = null,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val shade by androidx.compose.animation.core.animateFloatAsState(if (scrolled) 1f else 0f, com.chiraglabs.meru.ui.theme.MotionTokens.standard(), label = "cal.shade")
    Box(Modifier.fillMaxWidth().zIndex(1f)) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Calendar",
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold),
                    color = ink,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                val pillShape = RoundedCornerShape(18.dp)
                Box(
                    Modifier
                        .heightIn(min = 44.dp)
                        .clickable(role = Role.Button, onClick = onPill),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        pill,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        color = ink,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(pillShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, pillShape)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
                LiveButton()
                if (onOpenSettings != null) {
                    // A 44 dp target pulled onto the gutter, where the other tabs keep theirs.
                    Box(Modifier.offset(x = 10.dp)) {
                        com.chiraglabs.meru.ui.components.HeaderTool(com.chiraglabs.meru.ui.navigation.MeruNavIcons.SettingsOutlined, "Settings", onOpenSettings)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            switch()
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    androidx.compose.foundation.text.BasicText(
                        title,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.ExtraBold, color = ink),
                        maxLines = 1,
                        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 20.sp),
                    )
                    Spacer(Modifier.height(2.dp))
                    androidx.compose.foundation.text.BasicText(
                        kicker,
                        style = MeruMono.kicker.copy(fontSize = 11.sp, letterSpacing = 0.6.sp, color = MaterialTheme.colorScheme.onSurfaceVariant),
                        maxLines = 1,
                        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.sp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                NavPair(previous, next, onPrevious, onNext)
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .offset(y = 8.dp)
                .fillMaxWidth()
                .height(8.dp)
                .graphicsLayer { alpha = shade }
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(ink.copy(alpha = 0.06f), ink.copy(alpha = 0f)))),
        )
    }
}

/** Colours for arcs, rails and folds, light and dark. */
object CalColors {
    val onPlan: Color @Composable get() = if (isDarkScheme) InkSaffron.SaffronNowDark else InkSaffron.SaffronDeep
    val offPlan: Color @Composable get() = if (isDarkScheme) Color(0xFF8A6A3E) else Color(0xFFEBC08A)
    val missed: Color @Composable get() = if (isDarkScheme) Color(0xFF4E4840) else Color(0xFFCFC9BD)
    val planned: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainerHighest
    val rail: Color @Composable get() = if (isDarkScheme) Color(0xFF2A2723) else Color(0xFFE9E5DD)
    val hourLine: Color @Composable get() = if (isDarkScheme) Color(0xFF2A2723) else Color(0xFFE4DFD6)
    val hairline: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
    val sunken: Color @Composable get() = if (isDarkScheme) InkSaffron.SettledDark else InkSaffron.Sunken
    val nowLine: Color @Composable get() = if (isDarkScheme) InkSaffron.SaffronNowDark else InkSaffron.SaffronDeep
    /** A habit's colour at the strength the boards use for its on-plan window. */
    @Composable
    fun window(h: HabitEntity): Color = habitAccent(h).main.copy(alpha = if (isDarkScheme) 0.36f else 0.28f)
}

@Composable
fun arcColor(arc: Arc, onInk: Boolean = false): Color = when (arc) {
    Arc.ON_PLAN -> if (onInk) (if (isDarkScheme) InkSaffron.SaffronDeep else InkSaffron.SaffronLight) else CalColors.onPlan
    Arc.OFF_PLAN -> CalColors.offPlan
    Arc.MISSED -> CalColors.missed
    Arc.PLANNED -> if (onInk) MaterialTheme.colorScheme.background.copy(alpha = 0.22f) else CalColors.planned
}

/**
 * A day ring: one arc per practice, saffron when kept on plan. [size] is the
 * drawn ring; the stroke and gaps scale with it as on the boards (r 15 of 36,
 * stroke 3.4, 2.4 between arcs).
 */
@Composable
fun DayRing(arcs: List<Arc>, size: Dp, stroke: Dp, onInk: Boolean = false, modifier: Modifier = Modifier, radius: Float = 15f / 18f, gap: Float = 2.4f) {
    val colors = arcs.map { arcColor(it, onInk) }
    val empty = arcColor(Arc.PLANNED, onInk)
    Canvas(modifier.size(size)) {
        val sw = stroke.toPx()
        val r = this.size.minDimension / 2f * radius
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val topLeft = Offset(c.x - r, c.y - r)
        val box = Size(r * 2, r * 2)
        if (colors.isEmpty()) {
            drawCircle(empty, r, c, style = Stroke(sw))
            return@Canvas
        }
        val n = colors.size
        val circumference = 2f * PI.toFloat() * r
        val gapDeg = if (n > 1) (gap / 36f * this.size.minDimension) / circumference * 360f else 0f
        val each = 360f / n
        colors.forEachIndexed { i, col ->
            drawArc(col, -90f + i * each + gapDeg / 2f, each - gapDeg, false, topLeft, box, style = Stroke(sw))
        }
    }
}

/** The boards' state marks, through the shared [StateMark]; now adds its soft saffron halo. */
@Composable
fun CalMark(mark: Mark, habit: HabitEntity?, size: Dp = 14.dp, square: Boolean = false, modifier: Modifier = Modifier) {
    val color = habit?.let { habitAccent(it).main } ?: MaterialTheme.colorScheme.onSurface
    val state = when (mark) {
        Mark.KEPT -> MarkState.KEPT
        Mark.NOW -> MarkState.NOW
        Mark.PLANNED -> MarkState.PLANNED
        Mark.MISSED -> MarkState.MISSED
        Mark.REST, Mark.OFF -> MarkState.NOT_THAT_DAY
    }
    val halo = Roles.now.copy(alpha = 0.22f)
    StateMark(
        state,
        color,
        size = size,
        square = square,
        modifier = if (mark == Mark.NOW) modifier.drawBehind { drawCircle(halo, this.size.minDimension / 2f + 3.dp.toPx()) } else modifier,
    )
}

/** A moment: a grey diamond with a ring of paper around it. */
@Composable
fun MomentDiamond(modifier: Modifier = Modifier, size: Dp = 10.dp) {
    val paper = MaterialTheme.colorScheme.background
    val ink3 = Roles.ink3
    Box(
        modifier
            .size(size)
            .rotate(45f)
            .drawBehind {
                val ring = 2.dp.toPx()
                drawRoundRect(paper, Offset(-ring, -ring), Size(this.size.width + ring * 2, this.size.height + ring * 2), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
            }
            .clip(RoundedCornerShape(2.dp))
            .background(ink3),
    )
}

/** One legend entry: a mark and its words. */
@Composable
fun LegendItem(text: String, mark: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        mark()
        Spacer(Modifier.width(5.dp))
        Text(text, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SmallDot(color: Color, size: Dp = 10.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(color))
}

val MonoMeta
    @Composable get() = MeruMono.kicker.copy(fontSize = 10.5.sp, lineHeight = 14.sp, letterSpacing = 0.sp)

// ── One look for Day, Week and Month (boards Day, Week A, Month A) ──────

/** How one habit or task is painted: kept solid, planned pale + outline, missed grey outline, task white + square. */
data class ItemPaint(val fill: Color, val border: Color?, val ink: Color, val ink2: Color)

@Composable
fun itemPaint(look: ItemLook, habit: HabitEntity?): ItemPaint {
    val scheme = MaterialTheme.colorScheme
    val accent = habit?.let { habitAccent(it) }
    return when (look) {
        ItemLook.KEPT -> {
            val main = accent?.main ?: scheme.onSurface
            // Dark hues are light: ink goes dark on them.
            val on = if (isDarkScheme) InkSaffron.PaperDark else Color.White
            ItemPaint(main, null, on, on.copy(alpha = 0.86f))
        }
        ItemLook.PLANNED, ItemLook.NOW -> ItemPaint(
            fill = accent?.container ?: scheme.surface,
            border = if (look == ItemLook.NOW) Roles.now else accent?.main ?: scheme.outline,
            ink = accent?.onContainer ?: scheme.onSurface,
            ink2 = accent?.onContainer ?: scheme.onSurfaceVariant,
        )
        ItemLook.MISSED -> ItemPaint(Color.Transparent, CalColors.missed, scheme.onSurfaceVariant, Roles.ink3)
        ItemLook.TASK -> ItemPaint(scheme.surface, scheme.outline, scheme.onSurface, scheme.onSurfaceVariant)
        ItemLook.TASK_DONE -> ItemPaint(scheme.surface, scheme.outline, Roles.ink3, Roles.ink3)
        ItemLook.OVERDUE -> ItemPaint(scheme.surface, scheme.outline, if (isDarkScheme) InkSaffron.DangerDark else InkSaffron.Danger, scheme.onSurfaceVariant)
        ItemLook.EVENT -> ItemPaint(scheme.surfaceContainerHighest, null, scheme.onSurface, scheme.onSurfaceVariant)
    }
}

fun BlockLook.item(): ItemLook = when (this) {
    BlockLook.KEPT -> ItemLook.KEPT
    BlockLook.NOW -> ItemLook.NOW
    BlockLook.PLANNED, BlockLook.EXTRA -> ItemLook.PLANNED
    BlockLook.MISSED -> ItemLook.MISSED
    BlockLook.TASK -> ItemLook.TASK
    BlockLook.TASK_DONE -> ItemLook.TASK_DONE
    BlockLook.OVERDUE -> ItemLook.OVERDUE
    BlockLook.EVENT -> ItemLook.EVENT
}

/** The small mark before a name: a dot for a habit (filled when kept), a square for a task (filled when done, red when overdue). */
@Composable
fun ItemMark(look: ItemLook, habit: HabitEntity?, paint: ItemPaint, size: Dp = 12.dp) {
    val task = look == ItemLook.TASK || look == ItemLook.TASK_DONE || look == ItemLook.OVERDUE
    val shape = if (task) RoundedCornerShape(size * 0.25f) else CircleShape
    val stroke = if (size < 10.dp) 1.5.dp else 2.dp
    when {
        look == ItemLook.KEPT -> Box(Modifier.size(size).clip(shape).background(paint.ink))
        look == ItemLook.OVERDUE -> Box(Modifier.size(size).clip(shape).background(InkSaffron.Overdue))
        look == ItemLook.TASK_DONE -> Box(Modifier.size(size).clip(shape).background(Roles.ink3))
        else -> {
            val ring = when (look) {
                ItemLook.MISSED -> Roles.ink3
                ItemLook.TASK -> MaterialTheme.colorScheme.onSurfaceVariant
                ItemLook.NOW -> Roles.now
                else -> habit?.let { habitAccent(it).main } ?: MaterialTheme.colorScheme.onSurfaceVariant
            }
            Box(Modifier.size(size).clip(shape).drawBehind {
                val w = stroke.toPx()
                if (task) {
                    drawRoundRect(ring, Offset(w / 2, w / 2), Size(this.size.width - w, this.size.height - w), androidx.compose.ui.geometry.CornerRadius(this.size.width * 0.2f), style = Stroke(w))
                } else {
                    drawCircle(ring, this.size.minDimension / 2f - w / 2, style = Stroke(w))
                }
            })
        }
    }
}

/** The key under the date: Kept · Planned · Missed · Task · Now, the same on Day, Week and Month. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CalendarKey(modifier: Modifier = Modifier) {
    val sample = Color(0xFF716CBB)
    val sampleTint = if (isDarkScheme) Color(0xFF2B2944) else Color(0xFFECECFF)
    val sampleDark = Color(0xFFB0ADFB)
    val main = if (isDarkScheme) sampleDark else sample
    androidx.compose.foundation.layout.FlowRow(
        modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LegendItem("Kept") { Box(Modifier.size(width = 14.dp, height = 8.dp).clip(RoundedCornerShape(2.dp)).background(main)) }
        LegendItem("Planned") {
            Box(Modifier.size(width = 14.dp, height = 8.dp).clip(RoundedCornerShape(2.dp)).background(sampleTint).drawBehind {
                drawRoundRect(main, style = Stroke(1.dp.toPx()), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
            })
        }
        val missed = CalColors.missed
        LegendItem("Missed") {
            Box(Modifier.size(width = 14.dp, height = 8.dp).drawBehind {
                drawRoundRect(missed, style = Stroke(1.dp.toPx()), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
            })
        }
        LegendItem("Task") { ItemMark(ItemLook.TASK, null, itemPaint(ItemLook.TASK, null), size = 8.dp) }
        LegendItem("Now") { Box(Modifier.size(width = 14.dp, height = 2.dp).background(Roles.now)) }
    }
}
