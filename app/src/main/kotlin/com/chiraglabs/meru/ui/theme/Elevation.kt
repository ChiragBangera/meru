package com.chiraglabs.meru.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/**
 * Depth instead of lines (Build plan §2, "Elevation"). Each level is two soft,
 * warm-tinted layers in light; in dark, black layers plus a faint top light.
 *
 *   e1 rest      cards, rows, chips
 *   e2 lifted    the live card, the selected option, the new block
 *   e3 floating  dock, FAB, a block being dragged
 *   e4 sheet     bottom sheets and dialogs (cast upward)
 *   settled      done and past things sink a little (inner shadow)
 */
enum class Elevation { E1, E2, E3, E4 }

private data class Layer(val y: Int, val blur: Int, val color: Color)

private val warm = Color(0xFF3C2A14)
private val deep = Color(0xFF1E160C)

private fun layers(level: Elevation, dark: Boolean): List<Layer> = if (!dark) {
    when (level) {
        Elevation.E1 -> listOf(Layer(1, 2, warm.copy(alpha = 0.05f)), Layer(4, 12, warm.copy(alpha = 0.07f)))
        Elevation.E2 -> listOf(Layer(2, 6, warm.copy(alpha = 0.07f)), Layer(14, 32, warm.copy(alpha = 0.14f)))
        Elevation.E3 -> listOf(Layer(10, 24, deep.copy(alpha = 0.20f)), Layer(28, 56, deep.copy(alpha = 0.16f)))
        Elevation.E4 -> listOf(Layer(-12, 40, InkSaffron.Ink.copy(alpha = 0.24f)))
    }
} else {
    when (level) {
        Elevation.E1 -> listOf(Layer(1, 2, Color.Black.copy(alpha = 0.45f)), Layer(6, 16, Color.Black.copy(alpha = 0.35f)))
        Elevation.E2 -> listOf(Layer(2, 6, Color.Black.copy(alpha = 0.50f)), Layer(16, 36, Color.Black.copy(alpha = 0.55f)))
        Elevation.E3 -> listOf(Layer(10, 24, Color.Black.copy(alpha = 0.55f)), Layer(28, 56, Color.Black.copy(alpha = 0.45f)))
        Elevation.E4 -> listOf(Layer(-12, 40, Color.Black.copy(alpha = 0.60f)))
    }
}

/** True when the active scheme is dark; elevation and settled wells switch on it. */
val isDarkScheme: Boolean
    @Composable @ReadOnlyComposable
    get() = MaterialTheme.colorScheme.background.luminance() < 0.2f

/** Lift a surface to [level]. Apply before `background(shape)`. */
@Composable
fun Modifier.elevation(level: Elevation, shape: Shape): Modifier {
    val dark = isDarkScheme
    var m = this
    layers(level, dark).forEach { l ->
        m = m.dropShadow(shape, Shadow(radius = l.blur.dp, color = l.color, offset = DpOffset(0.dp, l.y.dp)))
    }
    if (dark && level != Elevation.E4) {
        val topLight = if (level == Elevation.E1) 0.05f else 0.08f
        m = m.innerShadow(shape, Shadow(radius = 0.dp, color = Color.White.copy(alpha = topLight), offset = DpOffset(0.dp, 1.dp)))
    }
    return m
}

/** Done and past things sink a little. Apply after `background(shape)`. */
@Composable
fun Modifier.settled(shape: Shape): Modifier {
    val dark = isDarkScheme
    return innerShadow(
        shape,
        Shadow(
            radius = if (dark) 3.dp else 2.dp,
            color = if (dark) Color.Black.copy(alpha = 0.55f) else warm.copy(alpha = 0.08f),
            offset = DpOffset(0.dp, 1.dp),
        ),
    )
}

/** The settled surface colour (done, kept, past): surfaceContainer in every preset. */
val settledColor: Color
    @Composable @ReadOnlyComposable
    get() = MaterialTheme.colorScheme.surfaceContainer
