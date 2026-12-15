package com.chiraglabs.meru.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * Central motion tokens — single source of truth for every duration,
 * easing and spring in the app. Screens must never hardcode ms values;
 * reference these so timing stays coherent across surfaces.
 *
 * Ladder: exits are fastest (100-160), standard transitions 200-280.
 */
object MotionTokens {
    // --- Redesign tokens (Build plan §2, "Shape and motion"): calm, physical, rare ---

    /** Standard: cubic-bezier(0.2, 0, 0, 1), 200–280 ms. */
    val StandardEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Coming in: leaves at full speed, settles (decelerate). Sheets, pages, popups. */
    val EaseOut: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    /** Going away: picks up speed and is gone (accelerate). */
    val EaseIn: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    const val DurationSheetIn = 240
    const val DurationSheetOut = 170

    /** A sheet or page arriving / leaving. */
    fun <T> sheetIn() = tween<T>(DurationSheetIn, easing = EaseOut)
    fun <T> sheetOut() = tween<T>(DurationSheetOut, easing = EaseIn)

    const val DurationPress = 120
    const val DurationReducedFade = 150
    const val UndoWindowMillis = 5_000L
    const val PressScaleDial = 0.92f

    fun <T> standard(duration: Int = DurationStandard) = tween<T>(duration, easing = StandardEasing)
    fun <T> press() = tween<T>(DurationPress, easing = StandardEasing)

    /** Reduce motion: every move becomes a 150 ms fade. */
    fun <T> reduced() = tween<T>(DurationReducedFade, easing = LinearOutSlowInEasing)

    // Durations (ms)
    const val DurationExit = 120
    const val DurationFast = 150
    const val DurationMedium = 220
    const val DurationStandard = 240
    const val DurationBannerExpand = 220
    const val DurationBannerCollapse = 150
    const val DurationDockSlideIn = 260
    const val DurationDockSlideOut = 180
    const val DurationTabShift = 280

    // Easings
    // Arrivals ease OUT (full speed, then settle); exits ease IN (speed up, gone).
    // Never ease-in-out on an in/out move: it hesitates, then drifts.
    val EnterEasing: Easing = EaseOut
    val ExitEasing: Easing = EaseIn

    // M3-style emphasized curve — early pickup, long glide, very soft landing.
    // (0.3 head instead of the flatter 0.2: on light themes a sluggish start
    // reads as hesitation-then-dart against high-contrast text.)
    // One curve for BOTH tab pages so they read as a single exchange, not two.
    val TabShiftEasing: Easing = CubicBezierEasing(0.3f, 0f, 0f, 1f)

    // The dock's glide between tabs.
    fun <T> dockSlideSpring() = spring<T>(stiffness = 380f, dampingRatio = 0.82f)

    // Tween helpers
    fun <T> enterTween(duration: Int = DurationMedium) =
        tween<T>(durationMillis = duration, easing = EnterEasing)

    fun <T> exitTween(duration: Int = DurationExit) =
        tween<T>(durationMillis = duration, easing = ExitEasing)

    // Shared-axis X (tab switches). Positions are MIRRORED — identical distance,
    // duration and curve in opposite directions — so the two pages move as one
    // coordinated hand-off instead of two sheets racing. Opacity staggers:
    // outgoing vanishes fast (accelerate), incoming resolves late (decelerate,
    // delayed) so the pages never double-expose and the motion ends exactly when
    // both position and opacity land — no visible end-snap.
    // Positions wait 20ms before moving: destination-screen first composition
    // can stall the main thread ~50-90ms right at tap. A stall during that
    // window lands on the static/fade phase (no positional information), so
    // the page never visibly teleports mid-slide on janky frames.
    //
    // LANDING CONTRACT: every track must stop at the same instant.
    //   position : 20 -> 300ms   (delay 20 + 280 motion)
    //   enter fade: 80 -> 300ms  (delay 80 + 220 fade) — resolves WITH the slide
    //   exit fade : 0 -> 120ms   (accelerates away early)
    // A previous revision let opacity finish 60ms before motion; on light
    // themes that tail read as a fully-opaque drift/jump after arrival.
    fun <T> tabShift() = tween<T>(DurationTabShift, delayMillis = 20, easing = TabShiftEasing)
    fun <T> tabShiftExitFade() = tween<T>(DurationExit, easing = FastOutLinearInEasing)
    fun <T> tabShiftEnterFade() = tween<T>(
        DurationTabShift - 60,
        delayMillis = 80,
        easing = LinearOutSlowInEasing,
    )
    fun <T> tabEnterFade() = tween<T>(DurationMedium - 40, easing = EnterEasing)
    fun <T> tabExitFade() = tween<T>(DurationFast, easing = ExitEasing)

    fun <T> deepEnterFade() = tween<T>(DurationMedium, easing = EnterEasing)
    fun <T> deepExitFade() = tween<T>(DurationExit, easing = ExitEasing)

    fun <T> bannerExpand() = tween<T>(DurationBannerExpand, easing = EnterEasing)
    fun <T> bannerCollapse() = tween<T>(DurationBannerCollapse, easing = ExitEasing)

}
