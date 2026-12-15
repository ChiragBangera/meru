package com.chiraglabs.meru.ui.theme

/**
 * The tag colour system, as numbers. Pure (no Compose) so contrast and
 * balance are unit-tested (TagTonesTest).
 *
 * A tag's colour has exactly one job: the dot / icon that identifies it.
 * Every hue gets the SAME OKLCH lightness and chroma, so all eight carry
 * equal weight on every theme preset. There are deliberately no tinted
 * container, border or text roles: a selected tag is drawn in the theme's
 * own neutrals (see TagChip), never a pastel wash of its hue.
 *
 * [Tone.inverse] is the same hue tuned for the opposite theme, for a dot
 * sitting on an inverted (ink) selected chip.
 */
object TagTones {

    /**
     * Tag key → OKLCH hue in degrees. ORDER IS DATA: tags without an explicit
     * colour pick `keys[hash % size]`, so reordering would recolour them.
     */
    val hues: List<Pair<String, Double>> = listOf(
        "blue" to 255.0,
        "emerald" to 160.0,
        "coral" to 32.0,
        "amber" to 75.0,
        "ocean" to 215.0,
        "lavender" to 305.0,
        "rose" to 355.0,
        "slate" to 255.0,
    )

    /** Slate is the one near-neutral tone: same lightness, almost no chroma. */
    private fun chromaScale(key: String): Double = if (key == "slate") 0.18 else 1.0

    data class Tone(val main: Long, val inverse: Long)

    /** Dot lightness/chroma per theme. */
    private const val LIGHT_L = 0.56
    private const val LIGHT_C = 0.14
    private const val DARK_L = 0.76
    private const val DARK_C = 0.12

    private fun build(darkTheme: Boolean): Map<String, Tone> = hues.associate { (key, h) ->
        val k = chromaScale(key)
        val light = Oklch.toArgb(LIGHT_L, LIGHT_C * k, h)
        val dark = Oklch.toArgb(DARK_L, DARK_C * k, h)
        key to if (darkTheme) Tone(main = dark, inverse = light) else Tone(main = light, inverse = dark)
    }

    val light: Map<String, Tone> by lazy { build(darkTheme = false) }
    val dark: Map<String, Tone> by lazy { build(darkTheme = true) }

    val keys: List<String> = hues.map { it.first }

    fun tone(key: String, darkTheme: Boolean): Tone =
        (if (darkTheme) dark else light)[key] ?: (if (darkTheme) dark else light).getValue("blue")
}
