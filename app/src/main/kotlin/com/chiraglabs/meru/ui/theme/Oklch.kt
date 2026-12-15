package com.chiraglabs.meru.ui.theme

import kotlin.math.PI
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * OKLCH → sRGB, pure math (no Compose types) so it is unit-testable.
 *
 * Why OKLCH: its lightness is perceptual. Giving every accent hue the same
 * L and C makes them carry equal visual weight — no yellow that glows while
 * the blue sinks, no dark-mode container that turns into a saturated block.
 * Out-of-gamut requests lose chroma (never hue or lightness) until they fit.
 */
object Oklch {

    /** Packed 0xAARRGGBB for OKLCH([l] 0..1, [c] ≥ 0, [hDeg] degrees). */
    fun toArgb(l: Double, c: Double, hDeg: Double): Long {
        var chroma = c
        repeat(40) {
            val rgb = toLinearSrgb(l, chroma, hDeg)
            if (rgb.all { it in -1e-4..1.0001 }) return pack(rgb)
            chroma *= 0.94
        }
        return pack(toLinearSrgb(l, 0.0, hDeg))
    }

    private fun toLinearSrgb(l: Double, c: Double, hDeg: Double): DoubleArray {
        val h = hDeg * PI / 180.0
        val a = c * cos(h)
        val b = c * sin(h)
        val l1 = (l + 0.3963377774 * a + 0.2158037573 * b).pow(3)
        val m1 = (l - 0.1055613458 * a - 0.0638541728 * b).pow(3)
        val s1 = (l - 0.0894841775 * a - 1.2914855480 * b).pow(3)
        return doubleArrayOf(
            4.0767416621 * l1 - 3.3077115913 * m1 + 0.2309699292 * s1,
            -1.2684380046 * l1 + 2.6097574011 * m1 - 0.3413193965 * s1,
            -0.0041960863 * l1 - 0.7034186147 * m1 + 1.7076147010 * s1,
        )
    }

    private fun gammaEncode(x: Double): Double {
        val v = x.coerceIn(0.0, 1.0)
        return if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1 / 2.4) - 0.055
    }

    private fun pack(linear: DoubleArray): Long {
        val (r, g, b) = linear.map { (gammaEncode(it) * 255.0).roundToInt().coerceIn(0, 255) }
        return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }

    /** WCAG relative luminance of a packed colour, for contrast checks. */
    fun relativeLuminance(argb: Long): Double {
        fun ch(shift: Int): Double {
            val v = ((argb shr shift) and 0xFF) / 255.0
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
    }

    fun contrast(a: Long, b: Long): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** OKLab lightness of a packed colour (inverse path), used by tests. */
    fun lightnessOf(argb: Long): Double {
        fun lin(shift: Int): Double {
            val v = ((argb shr shift) and 0xFF) / 255.0
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        val r = lin(16); val g = lin(8); val b = lin(0)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
    }
}
