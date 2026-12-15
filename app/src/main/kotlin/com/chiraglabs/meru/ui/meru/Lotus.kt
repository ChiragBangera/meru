package com.chiraglabs.meru.ui.meru

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas

/**
 * The lotus that opens behind the bead when it is time (States03 `.lotus`):
 * five outer petals and four inner ones, fanned upward from the bead's centre.
 */

/** How far one petal is open: its scale and opacity. */
data class PetalPose(val scale: Float, val alpha: Float) {
    companion object {
        val Open = PetalPose(1f, 1f)
        val Shut = PetalPose(.15f, 0f)
    }
}

internal object Petals {
    /** Outer petals, then inner ones, in drawing order: angle and CSS animation delay. */
    val angles = floatArrayOf(-60f, -30f, 0f, 30f, 60f, -44f, -15f, 15f, 44f)
    val delaysMs = intArrayOf(80, 40, 0, 40, 80, 140, 120, 120, 140)
    fun inner(i: Int) = i >= 5

    /** `petal .9s var(--spring) both`: opening, each petal after its delay. */
    private val openScale = Keyframes.of(MeruMotion.CssSpring, 0f to .15f, 1f to 1f)
    private val openAlpha = Keyframes.of(MeruMotion.CssSpring, 0f to 0f, 1f to 1f)

    fun opening(i: Int, elapsedMs: Float): PetalPose {
        val p = Loop(900, delaysMs[i], iterations = 1).progress(elapsedMs) ?: return PetalPose.Shut
        return PetalPose(openScale.value(p), openAlpha.value(p).coerceIn(0f, 1f))
    }

    /** `petalLoop 4.5s infinite`: the gallery's Bloom, opening and folding forever. */
    private val loopEasings = listOf(CubicBezierEasing(.34f, 1.56f, .64f, 1f), MeruMotion.CssEase, CubicBezierEasing(.5f, 0f, .75f, 0f), MeruMotion.CssEase)
    private val loopScale = Keyframes.eased(loopEasings, 0f to .15f, .18f to 1f, .80f to 1f, .96f to .15f, 1f to .15f)
    private val loopAlpha = Keyframes.eased(loopEasings, 0f to 0f, .18f to 1f, .80f to 1f, .96f to 0f, 1f to 0f)

    fun looping(i: Int, elapsedMs: Float): PetalPose {
        // The loop's shorthand drops `both`: during the delay the petal shows open.
        val p = Loop(4500, delaysMs[i]).progress(elapsedMs) ?: return PetalPose.Open
        return PetalPose(loopScale.value(p), loopAlpha.value(p).coerceIn(0f, 1f))
    }

    /** Petals folding back: Exit, all together. */
    fun folding(elapsedMs: Float): PetalPose {
        val t = MeruMotion.Exit.transform((elapsedMs / MeruMotion.EXIT_MS).coerceIn(0f, 1f))
        return PetalPose(1f - .85f * t, 1f - t)
    }
}

/**
 * Nine petals round the centre of this box (about 140 dp at Standard). [s] is
 * the bead's size (petals grow with Large); [scale] grows the flower further,
 * as All kept's 1.1. [pose] is read every frame for petal i, so only layers move.
 */
@Composable
internal fun Lotus(modifier: Modifier, s: Float, scale: Float, dark: Boolean, pose: (Int) -> PetalPose = { PetalPose.Open }) {
    Box(modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
        // 5 Nov: the five outer petals only.
        for (i in Petals.angles.indices) {
            if (Petals.inner(i)) continue
            Canvas(
                Modifier.fillMaxSize().graphicsLayer {
                    val p = pose(i)
                    rotationZ = Petals.angles[i]
                    scaleX = p.scale
                    scaleY = p.scale
                    alpha = p.alpha
                    compositingStrategy = CompositingStrategy.Offscreen
                },
            ) { drawPetal(dark, s) }
        }
    }
}

/**
 * One petal pointing straight up from the centre (5 Nov Beads board `.lotus i`):
 * flat SaffronWash with a 1.5 dp saffron edge, 16 x 30 from 38 above the centre.
 */
private fun DrawScope.drawPetal(dark: Boolean, s: Float) {
    val colors = MeruColors.of(dark)
    val px = density * s
    val cx = size.width / 2f
    val cy = size.height / 2f
    val w = 16f * px
    val h = 30f * px
    val edge = 1.5f * px
    // box-sizing: border-box, so the edge sits inside the 16 x 30.
    val box = RectF(cx - w / 2f + edge / 2f, cy - 38f * px + edge / 2f, cx + w / 2f - edge / 2f, cy - 38f * px + h - edge / 2f)
    val path = petalPath(box)
    drawIntoCanvas { cc ->
        val c = cc.nativeCanvas
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.petal })
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.petalEdge; style = Paint.Style.STROKE; strokeWidth = edge })
    }
}

private fun petalPath(b: RectF): Path {
    val top = b.height() * .66f
    val bottom = b.height() * .34f
    val join = b.top + top
    return Path().apply {
        moveTo(b.left, join)
        arcTo(RectF(b.left, b.top, b.right, b.top + 2f * top), 180f, 180f, false)
        arcTo(RectF(b.left, join - bottom, b.right, join + bottom), 0f, 180f, false)
        close()
    }
}
