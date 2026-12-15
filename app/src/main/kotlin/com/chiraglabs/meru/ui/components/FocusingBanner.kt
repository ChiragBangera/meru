package com.chiraglabs.meru.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.timer.TimerStateHolder
import com.chiraglabs.meru.ui.focus.Focus
import com.chiraglabs.meru.ui.focus.bigClock
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.rememberReduceMotion

private val BarShape = RoundedCornerShape(22.dp)

/**
 * The focusing bar (TimerMinimized board): follows you to every tab but
 * Today while a session runs. A ring for progress, "12:18 left · focusing",
 * pause, and finish. Tap it to open the focus screen.
 */
@Composable
fun FocusingBanner(
    onTogglePause: () -> Unit,
    onDone: () -> Unit,
    onOpenTimer: () -> Unit,
    /** The habit's colour in the dark palette. */
    ring: Color = Color(0xFFB0ADFB),
    modifier: Modifier = Modifier,
) {
    val state by TimerStateHolder.state.collectAsStateWithLifecycle()
    val tick by TimerStateHolder.tick.collectAsStateWithLifecycle()
    val running = state ?: return
    @Suppress("UNUSED_EXPRESSION") tick
    val elapsed = running.elapsed() / 1000L
    val limit = running.limitSeconds
    val progress = if (limit != null) (elapsed.toFloat() / limit).coerceIn(0f, 1f) else 1f
    val shown by animateFloatAsState(progress, tween(900, easing = LinearEasing), label = "bar.ring")
    val reduce = rememberReduceMotion()
    val pulse = rememberInfiniteTransition(label = "bar.breathe")
    val b by pulse.animateFloat(1f, 0.6f, infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bar.b")
    val line = when {
        limit != null -> bigClock(limit - elapsed) + " left · " + if (running.paused) "paused" else "focusing"
        else -> bigClock(elapsed) + " · " + if (running.paused) "paused" else "counting up"
    }
    Row(
        modifier
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
            .fillMaxWidth()
            .height(62.dp)
            .elevation(Elevation.E3, BarShape)
            .clip(BarShape)
            .background(Color(0xE61A1814))
            .padding(start = 12.dp, end = 8.dp)
            .semantics(mergeDescendants = false) { contentDescription = "Focus timer running" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .height(62.dp)
                .clickable(role = Role.Button, onClickLabel = "Open the focus timer", onClick = onOpenTimer),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The breath is read in the layer, so it redraws the ring alone, not the bar, each frame.
            Canvas(Modifier.size(38.dp).graphicsLayer { alpha = if (running.paused || reduce) 1f else b }) {
                val s = size.width / 40f
                val r = 16f * s
                val sw = 4f * s
                drawCircle(Color.White.copy(alpha = 0.14f), r, style = Stroke(sw))
                drawArc(ring, -90f, 360f * shown, false, Offset(center.x - r, center.y - r), Size(r * 2, r * 2), style = Stroke(sw, cap = StrokeCap.Round))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    running.habitTitle,
                    style = androidx.compose.material3.MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.ExtraBold),
                    color = Focus.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(line, style = MeruMono.kicker.copy(fontSize = 12.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Medium), color = Focus.ink(0.7f), maxLines = 1)
            }
        }
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.10f))
                .clickable(role = Role.Button, onClick = onTogglePause)
                .semantics { contentDescription = if (running.paused) "Resume" else "Pause" },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(16.dp)) {
                val s = size.width / 24f
                if (running.paused) {
                    drawPath(Path().apply { moveTo(8f * s, 4.5f * s); lineTo(8f * s, 19.5f * s); lineTo(20f * s, 12f * s); close() }, Focus.Ink)
                } else {
                    drawRoundRect(Focus.Ink, Offset(6f * s, 4.5f * s), Size(4f * s, 15f * s), CornerRadius(1.5f * s))
                    drawRoundRect(Focus.Ink, Offset(14f * s, 4.5f * s), Size(4f * s, 15f * s), CornerRadius(1.5f * s))
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Focus.Paper)
                .clickable(role = Role.Button, onClick = onDone)
                .semantics { contentDescription = "Finish and log" },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(18.dp)) {
                val s = size.width / 24f
                drawPath(
                    Path().apply { moveTo(20f * s, 6f * s); lineTo(9f * s, 17f * s); lineTo(4f * s, 12f * s) },
                    Focus.InkOnPaper,
                    style = Stroke(2.8f * s, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}
