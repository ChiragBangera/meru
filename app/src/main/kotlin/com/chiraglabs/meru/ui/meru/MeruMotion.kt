package com.chiraglabs.meru.ui.meru

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos

/**
 * Meru's motion (Meru canvas, Motion board; the 17 Oct rule): anything coming
 * in or going out is a tween, arriving on ease-out (full speed at once, then
 * settle, ~240-260 ms) and leaving on ease-in (~180 ms), never ease-in-out and
 * never a bouncy spring. Springs stay only for what follows a finger (the drag,
 * the pull to a target) and the loops' own bursts. The CSS curves the boards
 * loop with are here too, so the drawing moves exactly as the boards do.
 */
object MeruMotion {
    /** The pill sliding out, the kept chip, hold to add one, the pull toward a tuck target. 9% over, 220 ms. */
    fun <T> snap(): SpringSpec<T> = spring(dampingRatio = 0.6f, stiffness = 800f)

    /** The gold burst and other in-place flourishes, never an arrival. 13% over, 430 ms. */
    fun <T> bloom(): SpringSpec<T> = spring(dampingRatio = 0.55f, stiffness = 400f)

    /** Drag and park, a push let go short of Later: moves that carry a finger's speed. 1.5% over, 330 ms. */
    fun <T> settle(): SpringSpec<T> = spring(dampingRatio = 0.8f, stiffness = 380f)

    /** The sky changing inside the glass, opacity, words fading in. Colour and opacity only. */
    fun <T> effects(): SpringSpec<T> = spring(dampingRatio = 1f, stiffness = 1600f)

    /** Leaving never springs: tucking in, petals folding, the card going back into the bead. */
    val Exit: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f)
    fun <T> exit(ms: Int = EXIT_MS): TweenSpec<T> = tween(ms, easing = Exit)

    const val EXIT_MS = 180

    /**
     * Arrivals: the app's ease-out, cubic-bezier(0.05, 0.7, 0.1, 1). Full speed on the
     * first frame, then settle. (`--in`, [CssIn], starts at zero speed: it hesitated.)
     */
    val ArriveEasing: Easing = com.chiraglabs.meru.ui.theme.MotionTokens.EnterEasing

    /** The bead coming out of its edge: Meru turned on, or back after Later. Ease-out, never a spring. */
    fun <T> arrive(ms: Int = ARRIVE_MS): TweenSpec<T> = tween(ms, easing = ArriveEasing)
    const val ARRIVE_MS = 240

    /** The day card growing out of the bead (Migrate: glass appears by growing, 260 ms). */
    fun <T> open(): TweenSpec<T> = tween(OPEN_MS, easing = ArriveEasing)
    const val OPEN_MS = 260
    /** 5 Nov: the card's pages settling after a swipe or a tap on the switch (Prototype board), ease-out 280 ms. */
    val PageEasing: Easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    fun <T> page(): TweenSpec<T> = tween(PAGE_MS, easing = PageEasing)
    const val PAGE_MS = 280

    /** Remove animations: still frames joined by short cross-fades. */
    const val REDUCED_MS = 120
    const val SHEEN_TURN_MS = 10_000
    /** The pill starts sliding out this long into the bloom. */
    const val PILL_DELAY_MS = 450

    // ── The boards' CSS curves ──────────────────────────────────────────

    /** `--in`: cubic-bezier(0.2, 0, 0, 1). Only for the boards' own loops (motes, rays): never an arrival. */
    val CssIn: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** `--spring`: the linear() trace of a 13% overshoot spring. */
    val CssSpring: Easing = Traced(
        0f to 0f, .025f to .063f, .054f to .243f, .086f to .5f, .128f to .784f, .174f to .985f,
        .215f to 1.087f, .252f to 1.123f, .294f to 1.114f, .342f to 1.077f, .405f to 1.031f,
        .476f to .998f, .55f to .987f, .66f to .994f, .78f to 1.001f, 1f to 1f,
    )

    /** `--snap`: the linear() trace of a 9% overshoot spring. */
    val CssSnap: Easing = Traced(
        0f to 0f, .03f to .1f, .07f to .39f, .13f to .77f, .19f to 1.02f, .24f to 1.08f,
        .30f to 1.06f, .40f to 1.01f, .52f to .995f, 1f to 1f,
    )

    val CssEase: Easing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
}

/** CSS `linear(...)`: straight lines between traced points. */
class Traced(vararg points: Pair<Float, Float>) : Easing {
    private val xs = FloatArray(points.size) { points[it].first }
    private val ys = FloatArray(points.size) { points[it].second }
    override fun transform(fraction: Float): Float {
        if (fraction <= xs[0]) return ys[0]
        for (i in 1 until xs.size) {
            if (fraction <= xs[i]) {
                val t = (fraction - xs[i - 1]) / (xs[i] - xs[i - 1])
                return ys[i - 1] + (ys[i] - ys[i - 1]) * t
            }
        }
        return ys.last()
    }
}

/**
 * One CSS @keyframes track for one property: values at offsets (0..1), each
 * segment run through its own timing function, as CSS does.
 */
class Keyframes(private val at: FloatArray, private val values: FloatArray, private val easings: List<Easing>) {
    /** [progress] in 0..1 of one iteration. */
    fun value(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        if (p <= at[0]) return values[0]
        for (i in 1 until at.size) {
            if (p <= at[i]) {
                val span = at[i] - at[i - 1]
                val t = if (span <= 0f) 1f else (p - at[i - 1]) / span
                val e = easings[(i - 1).coerceAtMost(easings.size - 1)].transform(t)
                return values[i - 1] + (values[i] - values[i - 1]) * e
            }
        }
        return values.last()
    }

    companion object {
        fun of(easing: Easing, vararg points: Pair<Float, Float>) =
            Keyframes(FloatArray(points.size) { points[it].first }, FloatArray(points.size) { points[it].second }, listOf(easing))

        fun eased(easings: List<Easing>, vararg points: Pair<Float, Float>) =
            Keyframes(FloatArray(points.size) { points[it].first }, FloatArray(points.size) { points[it].second }, easings)
    }
}

/**
 * A CSS animation clock: [periodMs] long, starting [delayMs] after the clock's
 * start, run [iterations] times (0 = forever). Before it starts it reads
 * [before]; after its last turn it holds the end (fill both).
 */
class Loop(val periodMs: Int, val delayMs: Int = 0, val iterations: Int = 0) {
    /** Progress through the current turn, or null before the first one starts. */
    fun progress(elapsedMs: Float): Float? {
        val t = elapsedMs - delayMs
        if (t < 0f) return null
        if (iterations > 0 && t >= periodMs * iterations.toFloat()) return 1f
        return (t % periodMs) / periodMs
    }
}

/** Milliseconds since this first composed; ticks every frame only while [running]. */
@Composable
fun rememberMeruClock(running: Boolean): State<Float> {
    val ms = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val base = ms.floatValue
        var start = -1L
        while (true) {
            withFrameNanos { now ->
                if (start < 0) start = now
                ms.floatValue = base + (now - start) / 1_000_000f
            }
        }
    }
    return ms
}
