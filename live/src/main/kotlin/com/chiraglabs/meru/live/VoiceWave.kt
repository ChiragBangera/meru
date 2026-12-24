package com.chiraglabs.meru.live

import android.animation.ValueAnimator
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/** The wave moves one bar in this time. */
private const val STEP_NS = 100_000_000L
private val BAR = 3.dp
private val STEP = 6.dp
private val FADE = 14.dp
private val WaveInk = Color(0xFFFAF6F0)
/** With animations off: a wave that stands still, the same for any loudness. */
private val STILL = listOf(1500, 2600, 4200, 6400, 4800, 7600, 9200, 7000, 8400, 5600, 6600, 4000, 2800, 1600)

/** Your voice as a wave, the newest loudness on the right. Decoration only; the words beside it say the same. */
@Composable
fun VoiceWave(voice: Voice, modifier: Modifier = Modifier) {
    val wave = remember { Wave() }
    var levels by remember { mutableStateOf(wave.levels(Wave.BARS)) }
    // How far the bars are into the next step, 0 to 1.
    var part by remember { mutableFloatStateOf(0f) }
    val moving = ValueAnimator.areAnimatorsEnabled()
    val lifecycle = LocalLifecycleOwner.current
    if (moving) LaunchedEffect(voice, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = withFrameNanos { it }
            var since = 0L
            while (true) {
                val now = withFrameNanos { it }
                // After a long stall one step is enough; the wave never leaps to catch up.
                since += (now - last).coerceIn(0, STEP_NS)
                last = now
                if (since >= STEP_NS) {
                    since -= STEP_NS
                    wave.push(voice.loudness())
                    levels = wave.levels(Wave.BARS)
                }
                part = since.toFloat() / STEP_NS
            }
        }
    }
    Canvas(modifier.clearAndSetSemantics { }) {
        val bar = BAR.toPx()
        val step = STEP.toPx()
        val fade = FADE.toPx()
        val bars = if (moving) levels else STILL
        // The newest bar comes in from just outside the right edge, and is all in when the next one follows.
        var x = if (moving) size.width - step * part else size.width - (size.width - step * bars.size + (step - bar)) / 2 - bar
        for (level in bars.asReversed()) {
            if (x < -bar) break
            val middle = x + bar / 2
            val alpha = (minOf(middle, size.width - middle) / fade).coerceIn(0f, 1f)
            val high = maxOf(bar, size.height * level / 10_000f)
            drawRoundRect(WaveInk, Offset(x, (size.height - high) / 2), Size(bar, high), CornerRadius(bar / 2), alpha = alpha)
            x -= step
        }
    }
}
