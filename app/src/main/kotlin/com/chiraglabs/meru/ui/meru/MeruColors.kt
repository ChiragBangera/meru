package com.chiraglabs.meru.ui.meru

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.chiraglabs.meru.ui.theme.HabitAccentPalette
import com.chiraglabs.meru.ui.theme.InkSaffron

/*
 * Meru in the app's own theme (5 Nov canvas "Meru in the app's theme", Main board).
 * Solid surfaces, depth by the app's elevation shadows. Light or dark follows
 * The app's Appearance setting, never the phone's. Every colour here is a token
 * from ui/theme/Color.kt and Elevation.kt.
 */

/** Meru's material in one appearance. Colours are ARGB ints, as Meru's canvases draw them. */
@Immutable
internal class MeruColors private constructor(val dark: Boolean) {
    /** Card pieces, the bead, pill, tail, chip and footer capsules. */
    val card: Int = (if (dark) InkSaffron.CardDark else InkSaffron.Card).toArgb()

    /** Buttons, close ×, chips, "Undo kept": Sunken in light, Lifted in dark. */
    val sunken: Int = (if (dark) InkSaffron.LiftedDark else InkSaffron.Sunken).toArgb()

    /** An open row, an inset, the quick-add field; the night bead's disc. */
    val settled: Int = (if (dark) InkSaffron.SettledDark else InkSaffron.Settled).toArgb()

    /** The tail's cord. */
    val track: Int = (if (dark) InkSaffron.TrackDark else InkSaffron.Track).toArgb()

    val paper: Int = (if (dark) InkSaffron.PaperDark else InkSaffron.Paper).toArgb()
    val ink: Int = (if (dark) InkSaffron.InkDark else InkSaffron.Ink).toArgb()
    val ink2: Int = (if (dark) InkSaffron.Ink2Dark else InkSaffron.Ink2).toArgb()
    val ink3: Int = (if (dark) InkSaffron.Ink3Dark else InkSaffron.Ink3).toArgb()

    /** The "NOW ·" label's words. */
    val nowText: Int = (if (dark) InkSaffron.SaffronNowDark else InkSaffron.SaffronText).toArgb()

    /** The one "now" fill: the goal bead, Start, the go button for a due bloom. Same in both. */
    val nowFill: Int = InkSaffron.SaffronLight.toArgb()

    /** Words and marks on [nowFill]. */
    val onNow: Int = hex(0x2A1A10)

    /** The app's green, for kept. Never gold. */
    val kept: Int = (if (dark) InkSaffron.KeptDark else InkSaffron.Kept).toArgb()
    val onKept: Int = if (dark) InkSaffron.PaperDark.toArgb() else hex(0xFFFFFF)

    val overdue: Int = InkSaffron.Overdue.toArgb()

    /** Dawn's halo round the soon dot: ink at 12% (14% in dark). */
    val halo: Int = if (dark) rgba(238, 234, 227, .14f) else rgba(26, 24, 20, .12f)

    /** The lotus: flat petals in the wash with a saffron edge. */
    val petal: Int = (if (dark) InkSaffron.SaffronWashDark else InkSaffron.SaffronWash).toArgb()
    val petalEdge: Int = (if (dark) InkSaffron.SaffronNowDark else InkSaffron.SaffronLight).toArgb()

    /** A new task's row, for 1.6 s. */
    val flash: Int = petal

    /** The Undo snackbar (Cards board `.snack`): an Ink bar, Paper words, saffron "Undo", in both. */
    val snack: Int = ink
    val onSnack: Int = paper
    val snackAction: Int = InkSaffron.SaffronLight.toArgb()

    /** A hairline between parts of a piece (Cards board `--line`). */
    val line: Int = if (dark) hex(0x2A2723) else hex(0xEEEBE5)

    /** Overdue words on the card (Cards board `--od`); the badge itself is [overdue]. */
    val overdueText: Int = if (dark) hex(0xF08A7C) else hex(0xC2412F)

    /** `Elevation.E3` as CSS shadows (dp): the card's pieces, pill, chip, tail. */
    val e3: List<CssShadow> = if (dark) listOf(
        CssShadow(0f, 10f, 24f, 0f, rgba(0, 0, 0, .55f)),
        CssShadow(0f, 28f, 56f, 0f, rgba(0, 0, 0, .45f)),
        CssShadow(0f, 1f, 0f, 0f, rgba(255, 255, 255, .08f), inset = true),
    ) else listOf(
        CssShadow(0f, 10f, 24f, 0f, rgba(30, 22, 12, .20f)),
        CssShadow(0f, 28f, 56f, 0f, rgba(30, 22, 12, .16f)),
    )

    /** The Beads board's floating shadow for the pill, chip and tail beside the bead. */
    val float: List<CssShadow> = if (dark) listOf(
        CssShadow(0f, 6f, 16f, 0f, rgba(0, 0, 0, .55f)),
        CssShadow(0f, 18f, 40f, 0f, rgba(0, 0, 0, .45f)),
        CssShadow(0f, 1f, 0f, 0f, rgba(255, 255, 255, .08f), inset = true),
    ) else listOf(
        CssShadow(0f, 6f, 16f, 0f, rgba(30, 22, 12, .18f)),
        CssShadow(0f, 18f, 40f, 0f, rgba(30, 22, 12, .14f)),
    )

    /** The bead's own small shadow. */
    val bead: List<CssShadow> = if (dark) listOf(
        CssShadow(0f, 2f, 6f, 0f, rgba(0, 0, 0, .50f)),
        CssShadow(0f, 8f, 20f, 0f, rgba(0, 0, 0, .45f)),
        CssShadow(0f, 1f, 0f, 0f, rgba(255, 255, 255, .08f), inset = true),
    ) else listOf(
        CssShadow(0f, 2f, 6f, 0f, rgba(30, 22, 12, .16f)),
        CssShadow(0f, 8f, 20f, 0f, rgba(30, 22, 12, .14f)),
    )

    fun c(argb: Int) = Color(argb)

    /**
     * A habit's hue in this appearance, from the hue Meru keys it by (the habit's
     * dark-theme main). The icon and tail bead take [HueInk.main], the icon's disc
     * [HueInk.wash].
     */
    fun hue(darkMain: Int?): HueInk {
        val h = darkMain?.let { HabitAccentPalette.forDarkMain(it, dark) }
        return if (h != null) HueInk(h.main.toArgb(), h.container.toArgb(), h.onContainer.toArgb())
        else HueInk(ink2, sunken, ink)
    }

    companion object {
        val Light = MeruColors(false)
        val Dark = MeruColors(true)
        fun of(dark: Boolean) = if (dark) Dark else Light
    }
}

/** A habit hue on Meru: the colour itself, its wash, and words on the wash. */
internal data class HueInk(val main: Int, val wash: Int, val text: Int)

/** The appearance every Meru piece below draws in. */
internal val LocalMeruColors = staticCompositionLocalOf { MeruColors.Light }
