package com.chiraglabs.meru.ui.focus

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.ui.theme.rememberReduceMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The focus screens' own dark palette (TimerRun, TimerOpen, TimerDone, TimerLandscape): always dark. */
object Focus {
    val Ink = Color(0xFFEEEAE3)
    val Paper = Color(0xFFF5F3EE)
    val InkOnPaper = Color(0xFF1A1814)
    val SaffronLight = Color(0xFFF5B25F)
    val SaffronDeep = Color(0xFFC66B08)
    val Danger = Color(0xFFB42F22)
    val Empty = Color.White.copy(alpha = 0.10f)
    val Ghost = Color.White.copy(alpha = 0.07f)
    val Chip = Color.White.copy(alpha = 0.05f)
    val Field = Color.White.copy(alpha = 0.06f)
    val Pill = Color.White.copy(alpha = 0.08f)
    fun ink(alpha: Float) = Ink.copy(alpha = alpha)
}

/**
 * The bead clock: [state] beads on a ring with the goal bead at the top. Full
 * beads take [full]; the live bead fills over its minute in [live] and its
 * halo breathes over 10 s while [running]. [empty] colours beads still to come.
 */
@Composable
fun BeadRing(
    state: BeadState,
    full: Color,
    live: Color,
    empty: Color,
    running: Boolean,
    goalLit: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 300.dp,
) {
    val reduce = rememberReduceMotion()
    // Each new live bead starts empty: a fresh Animatable per bead, so the
    // last bead's full fill never drains back across the next one.
    val fillAnim = remember(state.full) { Animatable(0f) }
    LaunchedEffect(state.full, state.liveFill) {
        if (reduce) fillAnim.snapTo(state.liveFill) else fillAnim.animateTo(state.liveFill, tween(900, easing = LinearEasing))
    }
    val fill = fillAnim.value
    // The bead just finished settles into its colour over 600 ms (TimerRun board).
    val opened = remember { state.full }
    val settle = remember(state.full) { Animatable(if (state.full == opened) 1f else 0f) }
    LaunchedEffect(state.full) { if (reduce) settle.snapTo(1f) else settle.animateTo(1f, tween(600, easing = FastOutSlowInEasing)) }
    val breathe = rememberInfiniteTransition(label = "bead.breathe")
    val phase by breathe.animateFloat(0f, 1f, infiniteRepeatable(tween(5000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bead.phase")
    Canvas(modifier.size(size)) {
        // Read while drawing: the breath redraws the ring each frame without recomposing it.
        val b = if (running && !reduce) phase else 0f
        val s = this.size.width / 300f
        val c = Offset(150f * s, 150f * s)
        val r = 124f * s
        drawCircle(Color.White.copy(alpha = 0.04f), r, c, style = Stroke(1f * s))
        val n = state.count
        val gap = (2 * PI * r / (n + 1)).toFloat()
        val br = (gap * 0.3f).coerceIn(3.5f * s, 8f * s)
        fun pos(i: Int): Offset {
            val a = -PI / 2 + (i + 1) * (2 * PI / (n + 1))
            return Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat())
        }
        for (i in 0 until n) {
            val p = pos(i)
            when {
                i < state.full - 1 -> drawCircle(full, br, p)
                i == state.full - 1 -> drawCircle(androidx.compose.ui.graphics.lerp(Color.White.copy(alpha = 0.10f), full, settle.value), br, p)
                i == state.full -> {
                    drawCircle(Color.White.copy(alpha = 0.10f), br, p)
                    drawCircle(live, br * fill.coerceAtLeast(0.15f), p)
                    drawCircle(
                        live.copy(alpha = 0.35f + 0.55f * b),
                        (br + 4f * s) * (1f + 0.35f * b),
                        p,
                        style = Stroke(1.5f * s),
                    )
                }
                else -> drawCircle(empty, br, p)
            }
        }
        // The goal bead, with its tick, at the top.
        drawLine(Focus.SaffronDeep, Offset(150f * s, 4f * s), Offset(150f * s, 14f * s), 2f * s)
        val top = Offset(150f * s, 26f * s)
        val goal = if (goalLit) Focus.SaffronLight else Focus.SaffronDeep
        drawCircle(goal.copy(alpha = 0.25f), 17f * s, top)
        drawCircle(goal, 11f * s, top)
    }
}

/** Landscape's bead strip: beads in a row, the goal bead last. */
@Composable
fun BeadStrip(state: BeadState, full: Color, running: Boolean, goalLit: Boolean, modifier: Modifier = Modifier) {
    val fill by animateFloatAsState(state.liveFill, tween(900, easing = LinearEasing), label = "strip.fill")
    Row(modifier.fillMaxWidth().height(24.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until state.count) {
            Box(Modifier.size(12.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(12.dp)) {
                    val r = this.size.width / 2
                    when {
                        i < state.full -> drawCircle(full, r)
                        i == state.full && !state.goalMet -> {
                            drawCircle(Focus.Empty, r)
                            val f = (fill.coerceAtLeast(2f / 12f)) * r
                            if (running) drawCircle(full.copy(alpha = 0.35f), f + 3.dp.toPx())
                            drawCircle(full, f)
                        }
                        else -> drawCircle(Focus.Empty, r)
                    }
                }
            }
        }
        Canvas(Modifier.size(20.dp)) {
            val goal = if (goalLit) Focus.SaffronLight else Focus.SaffronDeep
            drawCircle(goal.copy(alpha = 0.3f), this.size.width / 2 + 4.dp.toPx())
            drawCircle(goal, this.size.width / 2)
        }
    }
}
