package com.chiraglabs.meru.ui.meru.glass

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.ui.meru.CssShadow
import com.chiraglabs.meru.ui.meru.LocalMeruColors
import com.chiraglabs.meru.ui.meru.MeruColors
import com.chiraglabs.meru.ui.meru.boxShadows
import com.chiraglabs.meru.ui.meru.rrectPath
import com.chiraglabs.meru.ui.meru.rrectShape

/*
 * Meru's pieces in the app's own theme (5 Nov, "Meru in the app's theme", Main board).
 * The liquid glass is gone: no sky, no blur, no lens. Each piece is the app's Card
 * surface, rounded, lifted by the app's E3 shadow. The names stay from the glass so
 * the callers keep their shape.
 */

/** Which appearance a piece draws in. */
enum class GlassKind {
    /** Always light (a preview of the light appearance). */
    SKY_LIGHT,

    /** Always dark. */
    SKY_DARK,

    /** The app's Appearance, as the scene provides it ([LocalMeruColors]). */
    OVER_APP,
}

/** The colours a piece of [kind] draws in, here. */
@Composable
internal fun GlassKind.colors(): MeruColors = when (this) {
    GlassKind.SKY_LIGHT -> MeruColors.Light
    GlassKind.SKY_DARK -> MeruColors.Dark
    GlassKind.OVER_APP -> LocalMeruColors.current
}

/** Kept for the callers: a piece's size class. It no longer changes how the piece draws. */
data class GlassLens(val bezel: Float, val bend: Float, val frost: Float) {
    companion object {
        val Card = GlassLens(24f, 30f, 1f)
        val Pill = GlassLens(16f, 18f, 1f)
        val Chip = GlassLens(12f, 11f, 1f)
        val Tail = GlassLens(7f, 6f, 0f)
    }
}

/**
 * One piece, [radius] round, sized by [modifier] or its [content]: a Card-coloured
 * surface with E3 under it. Where [LocalGlassHidden] is set (the bead's see-through
 * window, which draws what lies outside the solid part windows), only the shadow
 * draws; the piece itself is drawn by its own window.
 */
@Composable
fun GlassPiece(
    kind: GlassKind,
    radius: Dp,
    @Suppress("UNUSED_PARAMETER") lens: GlassLens,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") scene: DpSize? = null,
    @Suppress("UNUSED_PARAMETER") behind: (@Composable BoxScope.() -> Unit)? = null,
    /** The pill, chip and tail beside the bead: the Beads board's smaller floating shadow. */
    floating: Boolean = false,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val colors = kind.colors()
    val shadow = if (floating) colors.float else colors.e3
    val hidden = LocalGlassHidden.current
    Box(
        modifier
            .drawBehind { drawSurfaceShadow(shadow, radius.toPx()) }
            .then(if (hidden) Modifier.graphicsLayer { alpha = 0f } else Modifier)
            .drawBehind { drawSurface(colors.card, shadow, radius.toPx()) },
        content = content,
    )
}

/** The outer shadows of a rounded box filling this scope. */
internal fun DrawScope.drawSurfaceShadow(shadows: List<CssShadow>, radiusPx: Float) {
    val box = RectF(0f, 0f, size.width, size.height)
    drawIntoCanvas { it.nativeCanvas.boxShadows(shadows, density, inset = false, shape = rrectShape(box, radiusPx)) }
}

/** The fill of a rounded box filling this scope, and its inset shadows (dark's top light). */
internal fun DrawScope.drawSurface(fill: Int, shadows: List<CssShadow>, radiusPx: Float) {
    val box = RectF(0f, 0f, size.width, size.height)
    drawIntoCanvas {
        val c = it.nativeCanvas
        c.drawPath(rrectPath(box, radiusPx), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
        c.boxShadows(shadows, density, inset = true, shape = rrectShape(box, radiusPx))
    }
}

/**
 * A whole piece drawn straight onto a canvas (the tuck targets): its shadow, fill and
 * top light. The appearance comes from [colors].
 */
internal fun DrawScope.drawGlass(colors: MeruColors, radiusPx: Float) {
    drawSurfaceShadow(colors.float, radiusPx)
    drawSurface(colors.card, colors.float, radiusPx)
}

/** The bead's see-through window: lays the pieces out and draws only what lies outside them. */
val LocalGlassHidden = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * The card grows open inside a layer scaled by [scale] about [pivot] (root px).
 * Kept for the card window, which still says so; solid pieces need nothing from it.
 */
data class GlassScaling(val pivot: Offset, val scale: Float)

val LocalGlassScaling = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.State<GlassScaling?>?> { null }

/** For callers that size a margin by hand. */
val GlassLens.marginDp: Dp get() = (bend + 2f).dp
