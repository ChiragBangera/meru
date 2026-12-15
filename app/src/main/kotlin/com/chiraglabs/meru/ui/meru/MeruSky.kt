package com.chiraglabs.meru.ui.meru

import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * CSS painting helpers for Meru, and the bead's disc (5 Nov Beads board).
 * 1 CSS px is 1 dp.
 */

internal data class Stop(val at: Float, val argb: Int)

/** A CSS box-shadow in CSS px (dp). */
internal data class CssShadow(val dx: Float, val dy: Float, val blur: Float, val spread: Float, val argb: Int, val inset: Boolean = false)

internal fun rgba(r: Int, g: Int, b: Int, a: Float) = ((a * 255f + 0.5f).toInt() shl 24) or (r shl 16) or (g shl 8) or b
internal fun hex(h: Long) = (0xFF000000 or h).toInt()
internal fun alpha(argb: Int, a: Float) = ((a * 255f + 0.5f).toInt().coerceIn(0, 255) shl 24) or (argb and 0xFFFFFF)

/** Which parts to draw: all of it, the bead without what spills outside it, or only that spill (the glow window). */
enum class BeadLayers { ALL, BODY, GLOW }

// ── CSS painting helpers ───────────────────────────────────────────────

/** CSS blur is a Gaussian sigma; Skia's blur radius r gives sigma = 0.57735 r + 0.5. */
internal fun skiaRadius(sigmaPx: Float) = max(0f, (sigmaPx - 0.5f) / 0.57735f)

internal fun shadowPaint(argb: Int, sigmaPx: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
    color = argb
    val r = skiaRadius(sigmaPx)
    if (r > 0f) maskFilter = BlurMaskFilter(r, BlurMaskFilter.Blur.NORMAL)
}

internal fun radial(stops: List<Stop>, cx: Float, cy: Float, r: Float): Shader =
    RadialGradient(cx, cy, max(r, 0.01f), stops.map { it.argb }.toIntArray(), stops.map { it.at }.toFloatArray(), Shader.TileMode.CLAMP)

/** `radial-gradient(ellipse rx ry at x y, ...)`. */
internal fun ellipse(stops: List<Stop>, cx: Float, cy: Float, rx: Float, ry: Float): Shader =
    radial(stops, cx, cy, rx).apply { setLocalMatrix(Matrix().apply { setScale(1f, ry / rx, cx, cy) }) }

/** `radial-gradient(circle at x y, ...)` sized to the farthest corner of the box. */
internal fun cornerRadial(stops: List<Stop>, box: RectF, fx: Float, fy: Float): Shader {
    val gx = box.left + fx * box.width()
    val gy = box.top + fy * box.height()
    val far = maxOf(hypot(box.left - gx, box.top - gy), hypot(box.right - gx, box.top - gy), hypot(box.left - gx, box.bottom - gy), hypot(box.right - gx, box.bottom - gy))
    return radial(stops, gx, gy, far)
}

/** `linear-gradient(<deg>, ...)` over the box. */
internal fun cssLinear(deg: Float, stops: List<Stop>, box: RectF): Shader {
    val a = Math.toRadians(deg.toDouble())
    val sx = sin(a).toFloat()
    val sy = -cos(a).toFloat()
    val len = abs(box.width() * sx) + abs(box.height() * sy)
    val cx = box.centerX()
    val cy = box.centerY()
    return LinearGradient(cx - sx * len / 2, cy - sy * len / 2, cx + sx * len / 2, cy + sy * len / 2, stops.map { it.argb }.toIntArray(), stops.map { it.at }.toFloatArray(), Shader.TileMode.CLAMP)
}

/**
 * CSS box-shadows round a shape: outer ones outside it only, inset ones inside it
 * only, first listed on top. [shape] gives the shape moved by (dx, dy) and grown
 * by [grow] px; [px] turns CSS px into pixels.
 */
internal fun android.graphics.Canvas.boxShadows(shadows: List<CssShadow>, px: Float, inset: Boolean, shape: (dx: Float, dy: Float, grow: Float) -> Path) {
    val list = shadows.filter { it.inset == inset }
    if (list.isEmpty()) return
    val base = shape(0f, 0f, 0f)
    save()
    if (inset) clipPath(base) else clipOutPath(base)
    val b = android.graphics.RectF()
    base.computeBounds(b, true)
    list.asReversed().forEach { s ->
        val p = shadowPaint(s.argb, s.blur * px / 2f)
        val moved = shape(s.dx * px, s.dy * px, (if (inset) -s.spread else s.spread) * px)
        if (inset) {
            val frame = Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(b.left - b.width() * 4, b.top - b.height() * 4, b.right + b.width() * 4, b.bottom + b.height() * 4, Path.Direction.CW)
                addPath(moved)
            }
            drawPath(frame, p)
        } else {
            drawPath(moved, p)
        }
    }
    restore()
}

internal fun circlePath(cx: Float, cy: Float, r: Float) = Path().apply { addCircle(cx, cy, max(0f, r), Path.Direction.CW) }

internal fun rrectPath(box: RectF, radius: Float) = Path().apply { addRoundRect(box, max(0f, radius), max(0f, radius), Path.Direction.CW) }

/** A box moved and grown as box-shadow moves and spreads it, corners growing with it. */
internal fun rrectShape(box: RectF, radius: Float): (Float, Float, Float) -> Path = { dx, dy, g ->
    rrectPath(RectF(box.left + dx - g, box.top + dy - g, box.right + dx + g, box.bottom + dy + g), radius + g)
}

// ── The bead ───────────────────────────────────────────────────────────

/**
 * One bead centred in its box (5 Nov Beads board `.bd`): a [fill] disc [orb] across
 * with the bead's [shadows] under it, then an inset [ring] in a hue ([ringDp] wide),
 * then [inner] (the mark) and [over]. In the bead's see-through window
 * ([BeadLayers.GLOW]) only the shadow outside the disc draws.
 */
@Composable
internal fun OrbArt(
    fill: Int,
    shadows: List<CssShadow>,
    orb: Dp,
    modifier: Modifier,
    layers: BeadLayers = BeadLayers.ALL,
    ring: Int? = null,
    ringDp: Float = 0f,
    inner: @Composable BoxScope.() -> Unit = {},
    over: @Composable BoxScope.() -> Unit = {},
) {
    val cached = Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    if (layers == BeadLayers.GLOW) {
        Canvas(modifier) { drawDisc(fill, orb.toPx(), shadows, body = false) }
        return
    }
    Box(modifier) {
        Canvas(cached) {
            drawDisc(fill, orb.toPx(), shadows, body = true)
            if (ring != null && ringDp > 0f) {
                val w = ringDp * density * (orb.toPx() / (44f * density))
                drawCircle(androidx.compose.ui.graphics.Color(ring), orb.toPx() / 2f - w / 2f, style = androidx.compose.ui.graphics.drawscope.Stroke(w))
            }
        }
        inner()
        over()
    }
}

/** A disc [d] across at the centre: its outer shadows, and with [body] its fill and inset shadows. */
internal fun DrawScope.drawDisc(fill: Int, d: Float, shadows: List<CssShadow>, body: Boolean) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = d / 2f
    val px = density
    drawIntoCanvas { cc ->
        val c = cc.nativeCanvas
        val shape: (Float, Float, Float) -> Path = { dx, dy, g -> circlePath(cx + dx, cy + dy, r + g) }
        c.boxShadows(shadows, px, inset = false, shape = shape)
        if (!body) return@drawIntoCanvas
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
        c.boxShadows(shadows, px, inset = true, shape = shape)
    }
}
