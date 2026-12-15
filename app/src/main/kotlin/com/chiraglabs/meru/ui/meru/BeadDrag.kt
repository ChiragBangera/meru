package com.chiraglabs.meru.ui.meru

import com.chiraglabs.meru.ui.meru.glass.GlassKind
import com.chiraglabs.meru.ui.meru.glass.GlassLens
import com.chiraglabs.meru.ui.meru.glass.GlassPiece
import com.chiraglabs.meru.ui.meru.glass.drawGlass
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.meru.BeadFrame
import com.chiraglabs.meru.meru.BeadLight
import com.chiraglabs.meru.meru.BeadPose
import com.chiraglabs.meru.meru.BeadSky

/*
 * The bead while you drag it, and the tuck targets that appear when you drag
 * it down (Meru canvas, "Drag down to tuck" board; Motion board: Drag and
 * park, Tuck targets). CSS px are dp.
 */

/** The dragged bead is drawn 52 px across (the board) over the resting 44: lifted. */
const val DRAG_LIFT = 52f / 44f

/** The window round the dragged bead, dp at Standard: room for the lifted shadow and the stretch. */
const val DRAG_BOX = 200f

/** Within this far of a target, the bead is pulled onto it (Motion board: "Snap within 64 px"). */
const val TARGET_SNAP = 64f

/** How far down a drag goes before the targets appear. */
const val TARGETS_AFTER = 48f

/** The bead dropped on a target goes back to its edge as night. */
fun nightOf(frame: BeadFrame): BeadFrame =
    frame.copy(sky = BeadSky.NIGHT, light = BeadLight.STAR, pose = BeadPose.NIGHT, owed = 0, tail = emptyList(), pill = null, lotus = false, runningKey = null, behindKey = null)

/**
 * `.orb` on the board: the bead under the finger, lifted ([lift] from 1 to
 * [DRAG_LIFT]), nothing round it. [stretch]: ms since it was pulled onto a
 * target, for the board's `stretch` keyframes; null when it isn't.
 */
@Composable
fun DragBead(frame: BeadFrame, look: BeadLook, dark: Boolean, size: BeadSize, lift: () -> Float, stretch: () -> Float?, modifier: Modifier = Modifier) {
    val s = size.scale
    val clock = remember { mutableFloatStateOf(0f) }
    // 5 Nov: lifted under the finger, the bead floats on the app's E3.
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        BeadOrb(
            frame.copy(pose = BeadPose.OUT), look, dark, s, still = true, clock,
            shadowsOverride = MeruColors.of(dark).e3,
            modifier =
            Modifier.size((148f * s).dp).graphicsLayer {
                val l = lift()
                val p = stretch()?.let { Loop(1400, iterations = 1).progress(it) }
                scaleX = l * (p?.let(stretchX::value) ?: 1f)
                scaleY = l * (p?.let(stretchY::value) ?: 1f)
            },
        )
    }
}

/** `@keyframes stretch` on the board's --spring: wider and shorter, then a little taller, then still. */
private val stretchX = Keyframes.of(MeruMotion.CssSpring, 0f to 1f, .2f to 1.12f, .45f to .96f, .7f to 1f, 1f to 1f)
private val stretchY = Keyframes.of(MeruMotion.CssSpring, 0f to 1f, .2f to .92f, .45f to 1.05f, .7f to 1f, 1f to 1f)

/** `@keyframes pull` on --spring: the active target swells and settles, again and again. */
private val pullScale = Keyframes.of(MeruMotion.CssSpring, 0f to 1f, .5f to 1.12f, 1f to 1f)

private val Moon by lazy { PathParser().parsePathString("M15.5 3.5a8.5 8.5 0 1 0 5 13.6A7 7 0 0 1 15.5 3.5z").toPath() }

/**
 * The whole screen while you drag: dashed guides down both edges, and once the
 * drag goes down, a scrim with the two targets. [active]: the target the bead
 * is pulled onto (0 an hour, 1 tomorrow), or -1. [placed] reports each
 * target's centre, in this window's pixels.
 */
@Composable
fun TuckTargets(dark: Boolean, still: Boolean, guides: Boolean, targets: Boolean, active: Int, clock: () -> Float, placed: (Int, Offset) -> Unit) {
    // Arriving on Effects; leaving is quick (Exit), never a spring.
    fun spec(on: Boolean) = when {
        still -> tween<Float>(MeruMotion.REDUCED_MS)
        on -> MeruMotion.effects()
        else -> MeruMotion.exit()
    }
    // 0.4: the targets' glass grows from flat (260 ms, ease out), never a fade; they leave on Exit and may fade.
    val shown by animateFloatAsState(if (targets) 1f else 0f, if (still) tween(MeruMotion.REDUCED_MS) else if (targets) tween(GROW_MS, easing = MeruMotion.ArriveEasing) else MeruMotion.exit(), label = "targets")
    val lines by animateFloatAsState(if (guides) 1f else 0f, spec(guides), label = "guides")
    val guide = if (dark) rgba(244, 240, 234, .3f) else rgba(26, 24, 20, .25f)
    androidx.compose.runtime.CompositionLocalProvider(LocalMeruColors provides MeruColors.of(dark)) { Box(Modifier.fillMaxSize()) {
        // The dashed guides, 2 px, 3 px in from each edge: where it can park.
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = lines }) {
            val w = 2.dp.toPx()
            val top = 170.dp.toPx()
            val bottom = size.height - 260.dp.toPx()
            if (bottom <= top) return@Canvas
            val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx()))
            for (x in listOf(3.dp.toPx() + w / 2f, size.width - 3.dp.toPx() - w / 2f)) {
                drawLine(Color(guide), Offset(x, top), Offset(x, bottom), strokeWidth = w, pathEffect = dash)
            }
        }
        // 0.4: no scrim; the targets are clear glass with nothing round them (Migrate board).
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 70.dp).graphicsLayer {
                if (still) { alpha = shown; return@graphicsLayer }
                // Growing from the bottom edge; only leaving fades.
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(.5f, 1f)
                scaleX = shown; scaleY = shown
                alpha = if (targets) 1f else shown
            },
            horizontalArrangement = Arrangement.spacedBy(56.dp),
        ) {
            Target(0, "Tuck for 1 hour", moon = false, active == 0, still, clock, placed)
            Target(1, "Tuck till tomorrow", moon = true, active == 1, still, clock, placed)
        }
    }
}
}

/** `.tg`: a 64 px ring, and its words under it. */
@Composable
private fun Target(index: Int, words: String, moon: Boolean, on: Boolean, still: Boolean, clock: () -> Float, placed: (Int, Offset) -> Unit) {
    val colors = LocalMeruColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            Modifier.size(64.dp)
                .onGloballyPositioned { placed(index, it.boundsInWindow().center) }
                .graphicsLayer {
                    if (on && !still) {
                        val k = pullScale.value(Loop(1400).progress(clock()) ?: 0f)
                        scaleX = k; scaleY = k
                    }
                },
        ) {
            val r = size.width / 2f
            val ring = 2.dp.toPx()
            // 5 Nov: a card disc on the app's shadow. Pulled on, it swells and rings in Ink:
            // saffron is only for the one "now" action.
            drawGlass(colors, r)
            if (on) drawCircle(Color(colors.ink), r - ring / 2f, style = Stroke(ring))
            if (moon) {
                val side = 22.dp.toPx()
                val k = side / 24f
                withTransform({
                    translate(center.x - side / 2f, center.y - side / 2f)
                    scale(k, k, Offset.Zero)
                }) { drawPath(Moon, Color(colors.ink2)) }
            }
        }
        GlassPiece(GlassKind.OVER_APP, 12.dp, GlassLens.Chip, floating = true) {
            Text(words, maxLines = 1, softWrap = false, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = cssText(12.5f, null, FontWeight.ExtraBold, Color(colors.ink), manrope()))
        }
    }
}
