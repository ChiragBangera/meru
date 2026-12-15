package com.chiraglabs.meru.ui.meru

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import com.chiraglabs.meru.ui.theme.InkSaffron
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import com.chiraglabs.meru.ui.meru.glass.GlassKind
import com.chiraglabs.meru.ui.meru.glass.GlassLens
import com.chiraglabs.meru.ui.meru.glass.GlassPiece
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.meru.BeadFrame
import com.chiraglabs.meru.meru.BeadLight
import com.chiraglabs.meru.meru.BeadPill
import com.chiraglabs.meru.meru.BeadPose
import com.chiraglabs.meru.meru.BeadSky
import com.chiraglabs.meru.meru.BeadState
import com.chiraglabs.meru.meru.MeruAction
import com.chiraglabs.meru.meru.MeruButton
import com.chiraglabs.meru.meru.PillKind
import com.chiraglabs.meru.settings.AppFont
import com.chiraglabs.meru.ui.components.habitImageVector
import com.chiraglabs.meru.ui.theme.fontFamilyFor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * Meru's bead as it draws over other apps (0.3 plan canvas, States03 board;
 * Meru canvas, Bead study, Motion and Dark boards). The engine's BeadFrame
 * says what shows; this only paints it. Positions are the boards' CSS px from
 * the right edge, times the size (Standard 44 dp, Large 56 dp).
 */

/** Settings › Meru › Size. The touch area is never under 48 dp. */
enum class BeadSize(val orb: Dp) {
    STANDARD(44.dp), LARGE(56.dp);

    val scale: Float get() = orb.value / 44f
}

/** Words and colours the frame only names by key. */
data class BeadLook(
    /** Each item's hue as the bead draws it: the habit's light tint (its dark-theme hue), in both modes. */
    val hues: Map<String, Int> = emptyMap(),
    /** Each habit's icon name, as HabitIcon knows them. */
    val icons: Map<String, String> = emptyMap(),
    /** How far each count is today, 0 to 1: its ring in the tail while held. */
    val progress: Map<String, Float> = emptyMap(),
    /** The running timer: how far through, and whole minutes left. */
    val timerProgress: Float = 0f,
    val timerMinutes: Int = 0,
    /** 0.4: each habit's hue as the app's light theme draws it, for words on Meru's light glass. */
    val lightHues: Map<String, Int> = emptyMap(),
)

/** What the bead is doing beyond the frame; its window owns these (slices 4 and 6). */
enum class BeadMoment {
    /** The frame as it rests: the pill out if it has one. */
    PILL,
    /** The first moment of a bloom: the lotus opens and motes rise, before the pill slides out. */
    BLOOM,
    /** Held: the squish, the +1 chip and the count's ring. */
    HELD,
    /** The pill going back into the bead after its time: petals fold, the pill shrinks (Exit, 180 ms). */
    FOLD,
}

/** The habit hues as the bead uses them. */
internal object MeruHues {
    /** Brighter tints for icons and rings, as the boards draw them. */
    private val glows = mapOf(0xB0ADFB to 0xC9C6FF, 0xDF9ED9 to 0xEBB8E6, 0x71C1F7 to 0x9BD4FA, 0x82CB92 to 0xA6DDB2, 0x4FCDCD to 0x7FE0DF)
    /** Opaque discs for a bundle's overlapping icons. */
    private val discs = mapOf(0x82CB92 to 0x2C3B2F, 0x4FCDCD to 0x1E3A3A)

    val Task = hex(0xEEEAE3)
    val Stone = hex(0xBEB6AC)

    fun glow(hue: Int): Int = glows[hue and 0xFFFFFF]?.let { hex(it.toLong()) } ?: mix(hue, 0xFFFFFF, .3f)
    fun disc(hue: Int): Int = discs[hue and 0xFFFFFF]?.let { hex(it.toLong()) } ?: mix(0x1A1618, hue, .2f)

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - t) + ((b shr s) and 0xFF) * t).roundToInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

// ── The scene ──────────────────────────────────────────────────────────

/**
 * The bead and everything round it, drawn against the right edge of this box,
 * its centre [centerY] down. [still]: Android's Remove animations (no sheen,
 * halo, motes, rays; the lotus and pill appear open). [loops]: the gallery
 * repeats the boards' looping moves (the Bloom state's lotus, the hold squish).
 * [shy]: a call or the camera has the phone; only the crescent shows.
 * [frozenAtMs]: draw the moment this far into the state, unmoving (the gallery's
 * side-by-side with the board, frozen at the same time). [sharedClock]: one
 * clock for every window the scene is split across (BeadWindow), so a halo
 * crossing from one window into the next stays in step; its owner restarts it
 * whenever [beadSceneKey] changes and runs it only while [beadMoves].
 */
@Composable
fun BeadScene(
    frame: BeadFrame,
    look: BeadLook,
    dark: Boolean,
    modifier: Modifier = Modifier,
    size: BeadSize = BeadSize.STANDARD,
    still: Boolean = false,
    centerY: Dp = 44.dp,
    moment: BeadMoment = BeadMoment.PILL,
    shy: Boolean = false,
    loops: Boolean = false,
    frozenAtMs: Float? = null,
    sharedClock: State<Float>? = null,
    left: Boolean = false,
    pillDelayMs: Int = MeruMotion.PILL_DELAY_MS,
    /** The held chip's words, kept by the window from the moment of the hold. */
    chip: String? = null,
) {
    val s = size.scale
    val pill = frame.pill
    val shy = shy || frame.shy
    val moving = beadMoves(frame, still, shy)
    // With its own clock the scene is rebuilt for each new state, to start that clock at 0.
    // The bead's windows bring one clock, restarted by them, so their scene is kept: rebuilding
    // it in every window took 120 to 190 ms on the phone, a hitch at each bloom, grow and fold.
    key(if (sharedClock != null) Unit else beadSceneKey(frame, moment, shy, still)) {
        val live = rememberMeruClock(moving && frozenAtMs == null && sharedClock == null)
        val clock = sharedClock ?: if (frozenAtMs == null) live else remember(frozenAtMs) { mutableFloatStateOf(if (moving) frozenAtMs else 0f) }
        BoxWithConstraints(modifier) {
            val e = Edge(left, maxWidth)
            val y = centerY
            // 5 Nov: every piece draws in the app's Appearance.
            CompositionLocalProvider(LocalMeruColors provides MeruColors.of(dark)) { Box(Modifier.fillMaxSize()) { when {
                shy -> {
                    Crescent(dark, s, Modifier.box(e.x(-2f * s), y, 26.dp * s, 26.dp * s))
                    EdgeTouch(e, y, s)
                }
                pill != null && pill.kind == PillKind.KEPT -> KeptScene(frame, pill, look, dark, s, still, clock, e, y)
                // Day 03 is one timeline: the bloom and the activity sliding out at 450 ms share one
                // layout, so nothing is rebuilt (or jumps) when the pill starts to grow.
                pill != null && pill.kind != PillKind.ALL_KEPT && (moment == BeadMoment.PILL || moment == BeadMoment.FOLD || (moment == BeadMoment.BLOOM && pillShows(frame))) ->
                    PillScene(
                        frame, pill, look, dark, s, still, clock, e, y, folding = moment == BeadMoment.FOLD,
                        pillDelayMs = if (moment == BeadMoment.BLOOM) MeruMotion.PILL_DELAY_MS else pillDelayMs,
                    )
                else -> OrbScene(frame, look, dark, s, still, clock, moment, loops, e, y, chip)
            } } }
        }
    }
}

/**
 * The edge the bead rests on, and the scene box's width. The left edge is the
 * right edge's mirror image: only positions flip; the light still falls from
 * the top left and words still read left to right.
 */
private class Edge(val left: Boolean, val w: Dp) {
    /** [inset] in from the edge, as an x in the box. */
    fun x(inset: Float): Dp = if (left) inset.dp else w - inset.dp
    /** Toward the middle of the screen: -1 on the right edge, 1 on the left. */
    val inward: Float get() = if (left) 1f else -1f
}

/** The bead's centre, in from its edge, for each pose (px at Standard). */
fun beadInset(frame: BeadFrame): Float = when {
    frame.pill != null && frame.pill.kind != PillKind.KEPT && frame.pill.kind != PillKind.ALL_KEPT -> 37f
    frame.pose == BeadPose.OUT -> 30f
    frame.pose == BeadPose.TUCKED -> 2f
    else -> -2f
}

/** Half in the edge or further, the bead keeps a touch area 48 dp wide on screen (Bead board). */
private const val EDGE_TOUCH = 48f

@Composable
private fun EdgeTouch(e: Edge, y: Dp, s: Float) {
    val w = maxOf(EDGE_TOUCH, 30f * s)
    PartAt(BeadPart.ORB, e.x(w / 2f), y, w.dp, (ORB_TOUCH * s).dp)
}

/** What restarts the scene's clock: a new sky, light, pill or moment. A bloom and its pill are one scene. */
fun beadSceneKey(frame: BeadFrame, moment: BeadMoment, shy: Boolean, still: Boolean): Any =
    listOf(frame.sky, frame.light, frame.pill?.kind, if (moment == BeadMoment.BLOOM && pillShows(frame)) BeadMoment.PILL else moment, shy || frame.shy, still)

/** Whether anything in the scene moves: only a bead fully out, with animations on. */
fun beadMoves(frame: BeadFrame, still: Boolean, shy: Boolean): Boolean = !still && !shy && !frame.shy && frame.pose == BeadPose.OUT

/**
 * How long the scene's own moves last on its clock, ms, as BeadScene draws them
 * in the bead's windows; null: one repeats (the NOW light's pulse, the kept
 * rays) or the moment ends it (the bloom, at 450 ms). Past it only the sheen
 * turns, so the clock can stop and the windows stop drawing (Motion board:
 * then stillness).
 */
fun beadMomentMs(frame: BeadFrame, moment: BeadMoment, pillDelayMs: Int = 0): Float? {
    if (frame.pose != BeadPose.OUT) return 0f
    val pill = frame.pill
    val bloomed = moment == BeadMoment.BLOOM || pillDelayMs > 0
    return when {
        pill != null && pill.kind == PillKind.KEPT -> null
        // The pill grows over 260 ms (after the bloom's 450 ms, while petals open and motes rise), or folds on Exit.
        pill != null && pill.kind != PillKind.ALL_KEPT && (moment == BeadMoment.PILL || moment == BeadMoment.FOLD || (moment == BeadMoment.BLOOM && pillShows(frame))) -> when {
            moment == BeadMoment.FOLD -> MeruMotion.EXIT_MS.toFloat()
            bloomed -> if (frame.sky == BeadSky.SUNRISE) MOTES_MS else (MeruMotion.PILL_DELAY_MS + GROW_MS).toFloat()
            else -> GROW_MS.toFloat()
        }
        moment == BeadMoment.BLOOM -> null
        frame.light == BeadLight.NOW -> null
        else -> {
            var ms = 0f
            // Petals open over .9 s after up to 140 ms; dawn breathes three times; a hold squishes once.
            if (frame.lotus && (frame.light == BeadLight.SUN || pill == null)) ms = maxOf(ms, 1040f)
            if (frame.light == BeadLight.SOON) ms = maxOf(ms, 9000f)
            if (moment == BeadMoment.HELD) ms = maxOf(ms, 1600f)
            ms
        }
    }
}

// ── Windows ────────────────────────────────────────────────────────────

/**
 * The parts of a scene that must draw at full strength, each in its own small
 * window (BeadWindow); the rest is glow, drawn in a see-through window that
 * taps pass through. [ORB] and [PILL] take touch.
 */
enum class BeadPart { ORB, LOTUS, TAIL, PILL, CHIP }

/** Told where each part was laid out, and null when it leaves the scene. */
fun interface BeadPartSink {
    fun place(part: BeadPart, at: LayoutCoordinates?)
}

/** Set by the bead's windows; the gallery leaves it empty. */
val LocalBeadParts = staticCompositionLocalOf<BeadPartSink?> { null }

/** The glow window draws only what spills outside the bead (BeadLayers.GLOW). */
val LocalBeadLayers = staticCompositionLocalOf { BeadLayers.ALL }

/**
 * The sheen's own clock, ms, when the bead's windows give it one: it turns on
 * while the scene's clock rests, and only the window that shows the bead reads
 * it. Null: the sheen turns on the scene's clock (the gallery).
 */
val LocalBeadSheen = staticCompositionLocalOf<State<Float>?> { null }

/** What moves, by the window that shows it (BeadWindow): a part, or the bead's inside, which only the bead's own window shows. */
enum class BeadMover { ORB, ORB_INSIDE, LOTUS, PILL, TAIL, CHIP }

/**
 * Each mover's clock in this window. A window reads the scene's clock only for
 * what it shows, so a pulse inside the bead doesn't redraw the tail's window.
 * Null: every mover reads the scene's clock (the gallery, the day card).
 */
val LocalBeadMovers = staticCompositionLocalOf<((BeadMover) -> State<Float>)?> { null }

@Composable
private fun State<Float>.of(m: BeadMover): State<Float> = LocalBeadMovers.current?.invoke(m) ?: this

/** The bead's touch area: the orb with room for the timer ring and the red count. */
const val ORB_TOUCH = 56f

private data class PartElement(val part: BeadPart) : ModifierNodeElement<PartNode>() {
    override fun create() = PartNode(part)
    override fun update(node: PartNode) {
        if (node.part != part) {
            node.sink?.place(node.part, null)
            node.part = part
        }
    }
}

private class PartNode(var part: BeadPart) : Modifier.Node(), GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode {
    var sink: BeadPartSink? = null
    override fun onAttach() { sink = currentValueOf(LocalBeadParts) }
    override fun onGloballyPositioned(coordinates: LayoutCoordinates) { sink?.place(part, coordinates) }
    override fun onDetach() { sink?.place(part, null) }
}

/** Marks this box as [part]. */
private fun Modifier.part(part: BeadPart): Modifier = this then PartElement(part)

/** An empty box that only marks where [part] sits, centred on ([cx], [cy]). */
@Composable
private fun PartAt(part: BeadPart, cx: Dp, cy: Dp, w: Dp, h: Dp) = Spacer(Modifier.box(cx, cy, w, h).part(part))

/**
 * The lotus's petals reach 42 out and 43 up from its centre, and 5 below,
 * with the opening spring's overshoot; [k] is All kept's 1.1.
 */
@Composable
private fun LotusPart(x: Dp, y: Dp, s: Float, k: Float) = PartAt(BeadPart.LOTUS, x, y - (19f * s * k).dp, (84f * s * k).dp, (48f * s * k).dp)

/** The bead at rest, blooming or held, with its tail below. */
@Composable
private fun OrbScene(frame: BeadFrame, look: BeadLook, dark: Boolean, s: Float, still: Boolean, clock: State<Float>, moment: BeadMoment, loops: Boolean, e: Edge, y: Dp, chip: String? = null) {
    val inset = when (frame.pose) {
        BeadPose.OUT -> 30f
        BeadPose.TUCKED -> 2f
        BeadPose.NIGHT -> -2f
    }
    val x = e.x(inset * s)
    val held = moment == BeadMoment.HELD
    val lotusClock = clock.of(BeadMover.LOTUS)
    val orbClock = clock.of(BeadMover.ORB)
    val allKept = frame.light == BeadLight.SUN
    // 5 Nov Beads board 15: all kept is the kept green with the sun and its rays, no lotus.
    if (allKept && !still) Rays(s, clock, Modifier.box(x, y, 100.dp * s, 100.dp * s))
    if (frame.lotus && !allKept && (moment == BeadMoment.BLOOM || frame.pill == null)) {
        val pose: (Int) -> PetalPose = when {
            still -> { _ -> PetalPose.Open }
            loops -> { i -> Petals.looping(i, lotusClock.value) }
            else -> { i -> Petals.opening(i, lotusClock.value) }
        }
        Lotus(Modifier.box(x, y, 140.dp * s, 140.dp * s), s, 1f, dark, pose)
        LotusPart(x, y, s, 1f)
    }
    val holdKey = frame.hold?.key
    val glowHue = when {
        held && holdKey != null -> look.hues[holdKey]
        frame.behindKey != null -> look.hues[frame.behindKey]
        else -> null
    }
    val squish = remember { Keyframes.of(MeruMotion.CssSpring, 0f to 1f, .6f to 1f, .7f to .86f, .82f to 1.08f, 1f to 1f) }
    BeadOrb(
        frame, look, dark, s, still, clock,
        Modifier.box(x, y, ORB_BOX.dp * s, ORB_BOX.dp * s).graphicsLayer {
            if (frame.pose == BeadPose.NIGHT) alpha = .92f
            if (moment == BeadMoment.BLOOM && !still && !loops) {
                val k = bloomSwell.value(Loop(520, iterations = 1).progress(orbClock.value) ?: 0f)
                scaleX = k; scaleY = k
            }
            if (held && !still) {
                if (loops) {
                    val k = squish.value(Loop(2400).progress(orbClock.value) ?: 0f)
                    scaleX = k; scaleY = k
                } else {
                    // Under the thumb: once, as WaterHold's `squish` (1.6 s on --snap).
                    val p = Loop(1600, iterations = 1).progress(orbClock.value) ?: 0f
                    scaleX = heldX.value(p); scaleY = heldY.value(p)
                }
            }
        },
        hueGlow = glowHue,
        left = e.left,
    )
    if (frame.pose == BeadPose.OUT) PartAt(BeadPart.ORB, x, y, (ORB_TOUCH * s).dp, (ORB_TOUCH * s).dp) else EdgeTouch(e, y, s)
    if (frame.pose != BeadPose.NIGHT) {
        val beads = tailItems(frame, look, MeruColors.of(dark))
        // 0.4 Beads board: the tail's top 26 below the centre for every light, the timer's ring touching it.
        if (beads.isNotEmpty() || allKept) Tail(beads, dark, s, clock, still, Modifier.tailAt(x, y + (26f * s).dp, beads, s, empty = allKept).part(BeadPart.TAIL))
    }
    if (moment == BeadMoment.BLOOM && frame.sky == BeadSky.SUNRISE && !still) Motes(x, y, s, clock, e.inward)
    // 0.4 Beads board, Pace: the chip is words only ("+2 Water · 5 of 8"), growing out beside the bead.
    if (held && frame.hold != null) {
        Chip(chip ?: frame.holdWords ?: frame.hold!!.label, dark, s, Modifier.fromEdge(e, (62f * s).dp, y).part(BeadPart.CHIP).grows(e, still, clock.of(BeadMover.CHIP)))
    }
}

/**
 * 0.4 Migrate board, Motion: glass appears by its lens growing from flat in 260 ms, never a
 * fade. Arrivals ease out; the fold leaves on Exit (180 ms, ease in).
 */
internal const val GROW_MS = 260

/** The pill's (and a chip's) lens grows from the bead's side: scaleX .2 and scaleY .7 to none, opaque throughout. */
private val pillGrowX = Keyframes.of(MeruMotion.ArriveEasing, 0f to .2f, 1f to 1f)
private val pillGrowY = Keyframes.of(MeruMotion.ArriveEasing, 0f to .7f, 1f to 1f)

/** A chip's lens growing out from the bead's side on [clock] (0 when it appeared). */
private fun Modifier.grows(e: Edge, still: Boolean, clock: State<Float>): Modifier = graphicsLayer {
    if (still) return@graphicsLayer
    transformOrigin = TransformOrigin(if (e.left) 0f else 1f, .5f)
    val p = Loop(GROW_MS, iterations = 1).progress(clock.value) ?: 0f
    scaleX = pillGrowX.value(p); scaleY = pillGrowY.value(p)
}

/** Bead study, the bloom frame by frame: it swells to 112% at 120 ms and settles by 520 ms. */
private val bloomSwell = Keyframes.eased(listOf(MeruMotion.CssEase, MeruMotion.CssSpring), 0f to 1f, .23f to 1.12f, 1f to 1f)

/** WaterHold's `squish`: 0.88 by 0.92 under the thumb, a little past 1, then still. */
private val heldX = Keyframes.of(MeruMotion.CssSnap, 0f to 1f, .2f to .88f, .45f to 1.04f, .7f to 1f, 1f to 1f)
private val heldY = Keyframes.of(MeruMotion.CssSnap, 0f to 1f, .2f to .92f, .45f to .98f, .7f to 1f, 1f to 1f)

/** The activity out of the bloom: the pill, the lotus round the go button, the tail below. */
@Composable
private fun PillScene(frame: BeadFrame, pill: BeadPill, look: BeadLook, dark: Boolean, s: Float, still: Boolean, clock: State<Float>, e: Edge, y: Dp, folding: Boolean = false, pillDelayMs: Int = MeruMotion.PILL_DELAY_MS) {
    val x = e.x(37f * s)
    val pillClock = clock.of(BeadMover.PILL)
    val lotusClock = clock.of(BeadMover.LOTUS)
    // A pill that bloomed: it grows after the bloom's 450 ms on the same clock.
    val blooming = pillDelayMs > 0 && !still && !folding
    val petals: (Int) -> PetalPose = when {
        still -> { _ -> PetalPose.Open }
        folding -> { _ -> Petals.folding(lotusClock.value) }
        // Opened already by the bloom just before (the bead's windows): they stay open.
        pillDelayMs == 0 -> { _ -> PetalPose.Open }
        else -> { i -> Petals.opening(i, lotusClock.value) }
    }
    // What the pill's and the tail's glass bend at their rims: the lotus round the go button.
    val lotusBehind: (@Composable BoxScope.() -> Unit)? = if (frame.lotus) ({ Lotus(Modifier.box(x, y, 140.dp * s, 140.dp * s), s, 1f, dark, petals) }) else null
    // Day 03 `.pill`: grows from the bead's side (260 ms, ease out) after the bloom's 450 ms; folds back on Exit.
    PillArt(
        pill, look, dark, s, e.left, lotusBehind,
        Modifier.fromEdge(e, (8f * s).dp, y).part(BeadPart.PILL).graphicsLayer {
            if (still) return@graphicsLayer
            transformOrigin = TransformOrigin(if (e.left) 0f else 1f, .5f)
            if (folding) {
                val t = MeruMotion.Exit.transform((pillClock.value / MeruMotion.EXIT_MS).coerceIn(0f, 1f))
                scaleX = 1f - .8f * t; scaleY = 1f - .3f * t; alpha = 1f - t
            } else {
                // Grows from flat, opaque: never a fade in.
                val p = Loop(GROW_MS, pillDelayMs, iterations = 1).progress(pillClock.value) ?: 0f
                scaleX = pillGrowX.value(p); scaleY = pillGrowY.value(p)
            }
        },
    )
    if (frame.lotus) {
        Lotus(Modifier.box(x, y, 140.dp * s, 140.dp * s), s, 1f, dark, petals)
        LotusPart(x, y, s, 1f)
    }
    if (pill.kind == PillKind.RUNNING) {
        // Day 05: the pill ends in the bead's place, a card disc with the hue's ring and the minutes.
        RunGo(frame, look, dark, s, Modifier.box(x, y, 46.dp * s, 46.dp * s))
    } else {
        // The bloom: the bead, now the go button, swells to 112% and settles (Bead study, Motion board).
        Go(
            goIcon(pill), dark, s,
            Modifier.box(x, y, (46f + 2 * GO_PAD).dp * s, (46f + 2 * GO_PAD).dp * s).graphicsLayer {
                if (blooming) {
                    val k = bloomSwell.value(Loop(520, iterations = 1).progress(pillClock.value) ?: 1f)
                    scaleX = k; scaleY = k
                }
            },
        )
        // 5 Nov: nothing outside the circle; while something is now the count waits in the card.
    }
    val beads = tailItems(frame, look, MeruColors.of(dark))
    if (beads.isNotEmpty()) Tail(beads, dark, s, clock, still, Modifier.tailAt(x, y + (37f * s).dp, beads, s).part(BeadPart.TAIL), lotusBehind)
    if (blooming && frame.sky == BeadSky.SUNRISE) Motes(x, y, s, clock, e.inward, once = true)
}

/** Kept: a gold burst with rays, the words in a chip, its bead climbing the cord. */
@Composable
private fun KeptScene(frame: BeadFrame, pill: BeadPill, look: BeadLook, dark: Boolean, s: Float, still: Boolean, clock: State<Float>, e: Edge, y: Dp) {
    val x = e.x(30f * s)
    val raysBehind: (@Composable BoxScope.() -> Unit)? = if (still) null else ({ Rays(s, clock, Modifier.box(x, y, 100.dp * s, 100.dp * s)) })
    if (!still) Rays(s, clock, Modifier.box(x, y, 100.dp * s, 100.dp * s))
    val burst = remember { Keyframes.of(MeruMotion.CssSpring, 0f to .7f, .35f to 1.22f, 1f to 1f) }
    val orbClock = clock.of(BeadMover.ORB)
    BeadOrb(
        frame, look, dark, s, still, clock,
        Modifier.box(x, y, ORB_BOX.dp * s, ORB_BOX.dp * s).graphicsLayer {
            if (!still) {
                val k = burst.value(Loop(1400, iterations = 1).progress(orbClock.value) ?: 0f)
                scaleX = k; scaleY = k
            }
        },
        left = e.left,
    )
    PartAt(BeadPart.ORB, x, y, (ORB_TOUCH * s).dp, (ORB_TOUCH * s).dp)
    Chip(pill.title, dark, s, Modifier.fromEdge(e, (62f * s).dp, y).part(BeadPart.CHIP).grows(e, still, clock.of(BeadMover.CHIP)), behind = raysBehind)
    val keptKey = pill.keys.firstOrNull()
    val colors = MeruColors.of(dark)
    val kept = keptKey?.let { k -> k.startsWith("t:").let { task -> TailItem(k, if (task) colors.ink else colors.hue(look.hues[k]).main, task = task, absorb = true) } }
    val beads = listOfNotNull(kept) + tailItems(frame, look, colors).filter { it.key != keptKey }
    if (beads.isNotEmpty()) Tail(beads, dark, s, clock, still, Modifier.tailAt(x, y + (28f * s).dp, beads, s).part(BeadPart.TAIL))
}

// ── The bead itself ────────────────────────────────────────────────────

/** The orb's box: the bead plus room round it. */
private const val ORB_BOX = 148f

/**
 * The bead (5 Nov Beads board `.bd`): a Card disc with the bead's shadow, kept green
 * when kept, the settled colour at night, and its mark inside. [hueRing]: a paced
 * count's hue rings it inside (held, or 2 behind). [shadowsOverride]: a lifted bead.
 */
@Composable
internal fun BeadOrb(frame: BeadFrame, look: BeadLook, dark: Boolean, s: Float, still: Boolean, clock: State<Float>, modifier: Modifier, hueGlow: Int? = null, left: Boolean = false, shadowsOverride: List<CssShadow>? = null) {
    val colors = MeruColors.of(dark)
    val kept = frame.light == BeadLight.CHECK || frame.light == BeadLight.SUN
    val fill = when {
        kept -> colors.kept
        frame.pose == BeadPose.NIGHT -> colors.settled
        else -> colors.card
    }
    val running = frame.light == BeadLight.TIMER
    val ring = when {
        running -> colors.hue(frame.runningKey?.let { look.hues[it] }).main
        hueGlow != null -> colors.hue(hueGlow).main
        else -> null
    }
    // A tucked bead shows only its inner half: the mark moves toward the screen with it.
    val inward = if (left) 1f else -1f
    val shift = when {
        frame.pose == BeadPose.NIGHT -> 14f
        frame.pose == BeadPose.TUCKED -> 10f
        else -> 0f
    } * inward * s
    // The overdue badge sits where the dot was; now, kept or running win over it.
    val owed = frame.owed > 0 && frame.light in setOf(BeadLight.CORE, BeadLight.SOON, BeadLight.MOON, BeadLight.STAR)
    OrbArt(
        fill, shadowsOverride ?: colors.bead, 44.dp * s, modifier,
        layers = LocalBeadLayers.current,
        ring = ring,
        ringDp = if (running) 3f else 2f,
        inner = {
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = shift * density }, contentAlignment = Alignment.Center) {
                if (owed) OwedBadge(frame.owed, s) else LightArt(frame.light, colors, s, still, clock, look)
            }
        },
    )
}

private val pulseKeys = Keyframes.of(MeruMotion.CssSpring, 0f to 1f, .2f to 1.35f, 1f to 1f)

/** Dawn's halo breathes three times, then holds (States 02). */
private val haloKeys = Keyframes.of(MeruMotion.CssEase, 0f to 1f, .5f to 1.5f, 1f to 1f)

/** The mark inside the bead (5 Nov Beads board). */
@Composable
private fun LightArt(light: BeadLight, colors: MeruColors, s: Float, still: Boolean, sceneClock: State<Float>, look: BeadLook) {
    val inside = sceneClock.of(BeadMover.ORB_INSIDE)
    when (light) {
        BeadLight.CORE, BeadLight.SOON, BeadLight.NOW, BeadLight.STAR -> Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                if (light == BeadLight.NOW && !still) {
                    val k = pulseKeys.value(Loop(2400).progress(inside.value) ?: 0f)
                    scaleX = k; scaleY = k
                }
            },
        ) {
            val px = density * s
            when (light) {
                // `.m-rest`: an 8 px Ink 3 dot.
                BeadLight.CORE -> drawCircle(Color(colors.ink3), 4f * px)
                // `.m-soon`: a 10 px Ink 2 dot with a 5 px halo of ink at 12%.
                BeadLight.SOON -> {
                    val k = if (still) 1f else haloKeys.value(Loop(3000, iterations = 3).progress(inside.value) ?: 0f)
                    drawCircle(Color(colors.halo), (5f + 5f * k) * px)
                    drawCircle(Color(colors.ink2), 5f * px)
                }
                // `.m-now`: the Focus clock's goal bead, 16 px of saffron with a 5 px ring at 32%.
                BeadLight.NOW -> {
                    drawCircle(Color(alpha(colors.nowFill, .32f)), 13f * px)
                    drawCircle(Color(colors.nowFill), 8f * px)
                }
                // `.m-star`: one 4 px Ink 3 star.
                else -> drawCircle(Color(colors.ink3), 2f * px)
            }
        }
        // `.bd.kept`: the check, 18 px, stroke 3, on the kept green.
        BeadLight.CHECK -> Canvas(Modifier.fillMaxSize()) { drawIcon(BoardIcons.Tick, 18f * s, stroke = 3f, color = colors.onKept) }
        // All kept: the sun, 20 px, stroke 2.2.
        BeadLight.SUN -> Canvas(Modifier.fillMaxSize()) {
            drawIcon(BoardIcons.SunDisc, 20f * s, stroke = 2.2f, color = colors.onKept)
            drawIcon(BoardIcons.SunRays, 20f * s, stroke = 2.2f, color = colors.onKept)
        }
        // Evening: the moon, 18 px, in Ink 2.
        BeadLight.MOON -> Canvas(Modifier.fillMaxSize()) { drawIcon(BoardIcons.Moon, 18f * s, fill = colors.ink2) }
        // Running: the minutes in mono Ink, inside the hue's ring.
        BeadLight.TIMER -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("${look.timerMinutes}", style = cssText(11f * s, null, FontWeight.Bold, Color(colors.ink), mono()))
        }
    }
}

/**
 * The app's overdue badge (the dock's Tasks badge, GlassDock.kt): the Overdue red
 * pill, 18 tall with 9 corners, a white extra-bold number. Inside the bead only.
 */
@Composable
internal fun OwedBadge(count: Int, s: Float) {
    val words = if (count > 99) "99+" else "$count"
    Box(
        Modifier
            .height((18f * s).dp)
            .widthIn(min = (18f * s).dp)
            .clip(RoundedCornerShape((9f * s).dp))
            .background(InkSaffron.Overdue)
            .padding(horizontal = (5f * s).dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(words, maxLines = 1, softWrap = false, style = cssText(10.5f * s, 18f * s, FontWeight.ExtraBold, Color.White, manrope()))
    }
}

// ── Tail ───────────────────────────────────────────────────────────────

internal data class TailItem(
    val key: String,
    /** The bead's colour: the habit's hue as this appearance draws it. Tasks: ink. */
    val color: Int,
    val task: Boolean,
    /** Dawn's next or the chain's next: the bigger bead. */
    val big: Boolean = false,
    /** Just kept: it climbs the cord into Meru. */
    val absorb: Boolean = false,
)

private const val TAIL_MAX = 5

private fun tailItems(frame: BeadFrame, look: BeadLook, colors: MeruColors): List<TailItem> {
    val dueTask = frame.pill?.takeIf { it.kind == PillKind.NOW }?.keys?.firstOrNull()?.takeIf { it.startsWith("t:") }
    return frame.tail.map { b ->
        val color = if (b.task) colors.ink else colors.hue(look.hues[b.key] ?: b.hue).main
        TailItem(b.key, color, b.task, big = b.key == frame.glowKey || (b.task && b.key == dueTask), absorb = b.state == BeadState.KEPT)
    }
}

private fun itemSize(t: TailItem) = if (t.big) 10f else 7f

private const val TAIL_W = 16f
private const val TAIL_GAP = 6f

private fun tailHeight(items: List<TailItem>, empty: Boolean): Float {
    // All kept: an empty string, a card capsule 16 by 22 (Beads board 15).
    if (items.isEmpty()) return if (empty) 22f else 0f
    val shown = items.take(TAIL_MAX)
    val more = items.size > TAIL_MAX
    val parts = shown.map(::itemSize) + (if (more) listOf(9f) else emptyList())
    return 16f + parts.sum() + TAIL_GAP * (parts.size - 1)
}

private fun Modifier.tailAt(cx: Dp, top: Dp, items: List<TailItem>, s: Float, empty: Boolean = false): Modifier {
    val w = TAIL_W * s
    val h = tailHeight(items, empty) * s
    return box(cx, top + (h / 2f).dp, w.dp, h.dp)
}

/** `.tail`: today's open beads on a cord, the next one first, on a card capsule. */
@Composable
private fun Tail(items: List<TailItem>, dark: Boolean, s: Float, sceneClock: State<Float>, still: Boolean, modifier: Modifier, @Suppress("UNUSED_PARAMETER") behind: (@Composable BoxScope.() -> Unit)? = null) {
    val colors = MeruColors.of(dark)
    val clock = sceneClock.of(BeadMover.TAIL)
    val absorb = remember { Pair(Keyframes.of(MeruMotion.CssIn, 0f to 0f, 1f to -34f), Keyframes.of(MeruMotion.CssIn, 0f to 1f, .7f to 1f, 1f to 0f)) }
    val absorbScale = remember { Keyframes.of(MeruMotion.CssIn, 0f to 1f, 1f to .3f) }
    GlassPiece(GlassKind.OVER_APP, (TAIL_W / 2f * s).dp, GlassLens.Tail, modifier, floating = true) { Column(
        Modifier.matchParentSize().drawBehind {
            // `::before`: the cord in Track, 1.5 px, 4 px in from each end.
            val px = density * s
            val top = 4f * px
            val bottom = size.height - 4f * px
            if (bottom > top) drawRoundRect(
                Color(colors.track),
                Offset(size.width / 2f - .75f * px, top),
                androidx.compose.ui.geometry.Size(1.5f * px, bottom - top),
                androidx.compose.ui.geometry.CornerRadius(px, px),
            )
        }.padding(vertical = (8f * s).dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((TAIL_GAP * s).dp),
    ) {
        items.take(TAIL_MAX).forEach { t ->
            val d = (itemSize(t) * s).dp
            Canvas(
                Modifier.size(d).graphicsLayer {
                    if (t.absorb && !still) {
                        val p = Loop(1600).progress(clock.value) ?: 0f
                        translationY = absorb.first.value(p) * s * density
                        val k = absorbScale.value(p)
                        scaleX = k; scaleY = k
                        alpha = absorb.second.value(p)
                    }
                },
            ) { drawTailBead(t, s, colors) }
        }
        if (items.size > TAIL_MAX) {
            Text("+${items.size - TAIL_MAX}", style = cssText(8.5f * s, 9f * s, FontWeight.Bold, Color(colors.ink3), mono()))
        }
    } }
}

/** `.tail i` (a habit: a flat dot in its hue) or `.t` (a task: a square, 2 px corners, a 1.5 px ink edge on the card). */
internal fun DrawScope.drawTailBead(t: TailItem, s: Float, colors: MeruColors) {
    val px = density * s
    if (!t.task) {
        drawCircle(Color(t.color), size.minDimension / 2f)
        return
    }
    val edge = 1.5f * px
    val r = (if (t.big) 3f else 2f) * px
    drawRoundRect(Color(colors.card), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r))
    drawRoundRect(
        Color(t.color),
        topLeft = Offset(edge / 2f, edge / 2f),
        size = androidx.compose.ui.geometry.Size(size.width - edge, size.height - edge),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(r - edge / 2f, r - edge / 2f),
        style = Stroke(edge),
    )
}

// ── Pill, go and chip ──────────────────────────────────────────────────

/** `.pill`: the activity, in words, out of the bloom: the app's card capsule. */
@Composable
private fun PillArt(pill: BeadPill, look: BeadLook, dark: Boolean, s: Float, left: Boolean, @Suppress("UNUSED_PARAMETER") behind: (@Composable BoxScope.() -> Unit)?, modifier: Modifier) {
    val colors = MeruColors.of(dark)
    val running = pill.kind == PillKind.RUNNING
    val habits = if (running) emptyList() else pill.keys.filter { look.icons.containsKey(it) }
    // Tasks keep no colour and no icon of their own: one plain task glyph (Beads board, Task due).
    val task = !running && habits.isEmpty() && pill.keys.firstOrNull()?.startsWith("t:") == true
    val far = ((if (running) 18f else if (habits.isEmpty() && !task) 20f else 8f) * s).dp
    val near = (62f * s).dp
    GlassPiece(GlassKind.OVER_APP, ((if (running) 31f else 29f) * s).dp, GlassLens.Pill, modifier.height(((if (running) 62f else 58f) * s).dp), floating = true) { Row(
        Modifier.fillMaxHeight()
            .padding(start = if (left) near else far, end = if (left) far else near),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(((if (task || pill.kind == PillKind.CHAIN) 8f else 10f) * s).dp),
    ) {
        // On the left edge the row runs the other way: the go button, the words, the icon.
        if (left) PillWords(pill, colors, s)
        when {
            pill.kind == PillKind.BUNDLE && habits.size >= 2 -> Box(Modifier.size((62f * s).dp, (42f * s).dp)) {
                habits.take(2).forEachIndexed { i, k ->
                    Hic(k, look, colors, s, Modifier.padding(start = (20f * i * s).dp), ringed = true, iconSize = 19f)
                }
            }
            habits.isNotEmpty() -> Hic(habits.first(), look, colors, s, Modifier, ringed = false, iconSize = 20f)
            task -> TaskHic(colors, s)
        }
        if (!left) PillWords(pill, colors, s)
        if (running) {
            // Day 05: Pause and Finish, round, before the bead.
            Spacer(Modifier.width((8f * s).dp))
            for (b in pill.more) RoundButton(b, colors, s)
        } else {
            // Day 06: "Undo kept" sits in the pill beside the words.
            for (b in pill.more) PillButton(b, colors, s)
        }
    } }
}

/** Day 05's `.rb`: 46 round; Pause a sunken disc, Finish an ink disc with a check. */
@Composable
private fun RoundButton(b: MeruButton, colors: MeruColors, s: Float) {
    val sink = LocalPillButtons.current
    DisposableEffect(b, sink) { onDispose { sink?.place(b, null) } }
    val finish = b.action == MeruAction.TIMER_FINISH
    Canvas(Modifier.size((46f * s).dp).onGloballyPositioned { sink?.place(b, it) }) {
        drawCircle(Color(if (finish) colors.ink else colors.sunken), size.minDimension / 2f)
        when {
            finish -> drawIcon(BoardIcons.Tick, 18f * s, stroke = 2.8f, color = colors.paper)
            b.action == MeruAction.TIMER_RESUME -> drawIcon(BoardIcons.Play, 16f * s, fill = colors.ink)
            else -> drawIcon(BoardIcons.Pause, 16f * s, fill = colors.ink)
        }
    }
}

/** The running timer to the second ("12:18 left · focusing"), or [fallback] when none runs. */
@Composable
private fun runningClock(fallback: String): String {
    val timer by com.chiraglabs.meru.timer.TimerStateHolder.state.collectAsState()
    val t = timer ?: return fallback
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(t) {
        while (true) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(1000L - now % 1000L)
        }
    }
    val elapsed = t.elapsed(now)
    val limit = t.limitSeconds?.takeIf { it > 0 }?.let { it * 1000L }
    fun mmss(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(sec / 60, sec % 60)
    }
    return when {
        t.paused -> "paused"
        limit != null -> "${mmss(limit - elapsed + 999L)} left · focusing"
        else -> "${mmss(elapsed)} · focusing"
    }
}

/** Told where each of the pill's own buttons sits in its window, so a tap on one acts (BeadWindow). */
fun interface PillButtonSink {
    fun place(button: MeruButton, at: LayoutCoordinates?)
}

val LocalPillButtons = staticCompositionLocalOf<PillButtonSink?> { null }

/** `.pb`: a button in the pill, 40 high, 12 across, a sunken fill, 12.5 px extra bold Ink. */
@Composable
private fun PillButton(b: MeruButton, colors: MeruColors, s: Float) {
    val sink = LocalPillButtons.current
    DisposableEffect(b, sink) { onDispose { sink?.place(b, null) } }
    Box(
        Modifier.height((40f * s).dp).clip(RoundedCornerShape((20f * s).dp)).background(Color(colors.sunken))
            .padding(horizontal = (12f * s).dp).onGloballyPositioned { sink?.place(b, it) },
        contentAlignment = Alignment.Center,
    ) {
        Text(b.label, maxLines = 1, softWrap = false, style = cssText(12.5f * s, 16f * s, FontWeight.ExtraBold, Color(colors.ink), manrope()))
    }
}

@Composable
private fun PillWords(pill: BeadPill, colors: MeruColors, s: Float) {
    Column {
        Text(pill.title, maxLines = 1, softWrap = false, style = cssText(14.5f * s, 19f * s, FontWeight.ExtraBold, Color(colors.ink), manrope()))
        if (pill.kind == PillKind.RUNNING) {
            // Day 05: "12:18 left · focusing", in mono, to the second.
            Text(runningClock(pill.sub), maxLines = 1, softWrap = false, style = cssText(12f * s, 16f * s, FontWeight.Medium, Color(colors.ink2), mono()))
        } else if (pill.sub.isNotEmpty()) {
            Text(pill.sub, maxLines = 1, softWrap = false, style = cssText(12f * s, 16f * s, FontWeight.SemiBold, Color(colors.ink2), manrope()))
        }
    }
}

/** `.hic`: the habit's icon in its hue on a disc of the hue's wash. A bundle's discs are ringed in the card colour. */
@Composable
private fun Hic(key: String, look: BeadLook, colors: MeruColors, s: Float, modifier: Modifier, ringed: Boolean, iconSize: Float) {
    val hue = colors.hue(look.hues[key])
    Box(
        modifier.size((42f * s).dp).drawBehind {
            val r = size.width / 2f
            if (ringed) drawCircle(Color(colors.card), r + 2f * s * density)
            drawCircle(Color(hue.wash), r)
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(habitImageVector(look.icons[key] ?: ""), contentDescription = null, tint = Color(hue.main), modifier = Modifier.size((iconSize * s).dp))
    }
}

/** The task's `.hic`: a sunken disc with a plain ink square (16 px icon, rx 4, stroke 2.4). */
@Composable
private fun TaskHic(colors: MeruColors, s: Float) {
    Canvas(Modifier.size((42f * s).dp)) {
        drawCircle(Color(colors.sunken), size.width / 2f)
        drawIcon(BoardIcons.Square, 16f * s, stroke = 2.4f, color = colors.ink)
    }
}

private enum class GoIcon { PLAY, NEXT, DONE, TASK_DONE, PLUS }

private fun goIcon(pill: BeadPill): GoIcon = when (pill.action?.action) {
    MeruAction.START -> GoIcon.PLAY
    MeruAction.PLUS -> GoIcon.PLUS
    MeruAction.TASK_DONE -> GoIcon.TASK_DONE
    MeruAction.DONE, MeruAction.STEP_DONE -> GoIcon.DONE
    // Beads board, Bundle: a check on the go button, though its tap opens the card with both on top.
    null -> if (pill.kind == PillKind.BUNDLE) GoIcon.DONE else GoIcon.NEXT
    else -> GoIcon.NEXT
}

private const val GO_PAD = 30f

/**
 * `.gob`: where the bead was, 46 round. Saffron when the bloom is now; Next (the
 * chain) isn't now, so it is an ink disc with a Paper arrow.
 */
@Composable
private fun Go(icon: GoIcon, dark: Boolean, s: Float, modifier: Modifier) {
    val colors = MeruColors.of(dark)
    Canvas(modifier) {
        val px = density * s
        val next = icon == GoIcon.NEXT
        drawCircle(Color(if (next) colors.ink else colors.nowFill), 23f * px)
        val ink = colors.onNow
        when (icon) {
            GoIcon.PLAY -> drawIcon(BoardIcons.PlayGo, 17f * s, fill = ink)
            GoIcon.NEXT -> drawIcon(BoardIcons.Arrow, 18f * s, stroke = 2.6f, color = colors.paper)
            GoIcon.DONE -> drawIcon(BoardIcons.Tick, 17f * s, stroke = 2.8f, color = ink)
            // Task due: the same check at 19 px.
            GoIcon.TASK_DONE -> drawIcon(BoardIcons.Tick, 19f * s, stroke = 2.8f, color = ink)
            GoIcon.PLUS -> drawIcon(BoardIcons.Plus, 17f * s, stroke = 2.8f, color = ink)
        }
    }
}

/** Day 05, Running: the pill ends in a card disc with the hue's 3 px ring and the minutes. */
@Composable
private fun RunGo(frame: BeadFrame, look: BeadLook, dark: Boolean, s: Float, modifier: Modifier) {
    val colors = MeruColors.of(dark)
    val hue = colors.hue(frame.runningKey?.let { look.hues[it] }).main
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val px = density * s
            val r = 23f * px
            drawCircle(Color(colors.card), r)
            drawCircle(Color(hue), r - 1.5f * px, style = Stroke(3f * px))
        }
        Text("${look.timerMinutes}", style = cssText(11f * s, null, FontWeight.Bold, Color(colors.ink), mono()))
    }
}

/** `.chip`: a few words beside the bead ("Kept on plan · strength 87", "+2 Water · 5 of 8"): a card capsule. */
@Composable
private fun Chip(words: String, dark: Boolean, s: Float, modifier: Modifier, @Suppress("UNUSED_PARAMETER") behind: (@Composable BoxScope.() -> Unit)? = null) {
    val colors = MeruColors.of(dark)
    GlassPiece(GlassKind.OVER_APP, (17f * s).dp, GlassLens.Chip, modifier.height((34f * s).dp), floating = true) { Row(
        Modifier.fillMaxHeight().padding(horizontal = (14f * s).dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(words, maxLines = 1, softWrap = false, style = cssText(13f * s, null, FontWeight.ExtraBold, Color(colors.ink), manrope()))
    } }
}

// ── Effects ────────────────────────────────────────────────────────────

private val rayY = Keyframes.of(MeruMotion.CssIn, 0f to 10f, 1f to -6f)
private val rayAlpha = Keyframes.of(MeruMotion.CssIn, 0f to 0f, .3f to 1f, 1f to 0f)

/** `.rays`: eight short rays, 4 by 10, in the kept green, leaving the bead. */
@Composable
private fun Rays(s: Float, sceneClock: State<Float>, modifier: Modifier) {
    val colors = LocalMeruColors.current
    val clock = sceneClock.of(BeadMover.ORB)
    Canvas(modifier) {
        val p = Loop(1200).progress(clock.value) ?: 0f
        val px = density * s
        val a = rayAlpha.value(p)
        if (a <= 0f) return@Canvas
        val dy = rayY.value(p) * px
        for (i in 0 until 8) {
            withTransform({ rotate(45f * i, center) }) {
                drawRoundRect(
                    Color(colors.kept).copy(alpha = a),
                    Offset(center.x - 2f * px, center.y - 36f * px + dy),
                    androidx.compose.ui.geometry.Size(4f * px, 10f * px),
                    androidx.compose.ui.geometry.CornerRadius(2f * px, 2f * px),
                )
            }
        }
    }
}

private val moteX = Keyframes.of(MeruMotion.CssIn, 0f to 0f, 1f to -16f)
private val moteY = Keyframes.of(MeruMotion.CssIn, 0f to 0f, 1f to -30f)
private val moteScale = Keyframes.of(MeruMotion.CssIn, 0f to .4f, 1f to 1f)
private val moteAlpha = Keyframes.of(MeruMotion.CssIn, 0f to 0f, .2f to 1f, 1f to 0f)

/** The second mote has risen and gone by then, ms into the bloom. */
const val MOTES_MS = 1100f + 2600f

/** Two small saffron motes rising off the bloom (5 and 4 px). */
@Composable
private fun Motes(x: Dp, y: Dp, s: Float, sceneClock: State<Float>, inward: Float, once: Boolean = false) {
    val colors = LocalMeruColors.current
    val clock = sceneClock.of(BeadMover.ORB)
    listOf(Triple(-7.5f, -18.5f, 5f) to 0, Triple(-25f, -23f, 4f) to 1100).forEach { (m, delay) ->
        val (mx, my, d) = m
        Canvas(
            Modifier.box(x + (-mx * inward * s).dp, y + (my * s).dp, (d * s).dp, (d * s).dp).graphicsLayer {
                val p = Loop(2600, delay, iterations = if (once) 1 else 0).progress(clock.value)
                if (p == null) return@graphicsLayer
                translationX = -moteX.value(p) * inward * s * density
                translationY = moteY.value(p) * s * density
                val k = moteScale.value(p)
                scaleX = k; scaleY = k
                alpha = moteAlpha.value(p)
            },
        ) { drawCircle(Color(colors.nowFill), size.width / 2f) }
    }
}

/** `.cres`: a small dim settled disc at the edge while a call or the camera has the phone. */
@Composable
private fun Crescent(dark: Boolean, @Suppress("UNUSED_PARAMETER") s: Float, modifier: Modifier) {
    val colors = MeruColors.of(dark)
    val layers = LocalBeadLayers.current
    Canvas(modifier.graphicsLayer { alpha = .7f }) {
        drawDisc(colors.settled, size.minDimension, colors.bead, body = layers != BeadLayers.GLOW)
    }
}

// ── Glass, icons, type, placing ────────────────────────────────────────

/** The boards' own SVG paths, on a 24 viewBox. */
internal object BoardIcons {
    private fun p(d: String) = PathParser().parsePathString(d).toPath()
    val Play = p("M8 4.5v15l12-7.5z")
    /** The go button's play (Beads board `.gob`). */
    val PlayGo = p("M8 5.5v13l10.5-6.5z")
    /** The 5 Nov boards' check. */
    val Tick = p("M5 12.5l4.5 4.5L19 7.5")
    /** The task's square. */
    val Square = p("M8 4h8a4 4 0 0 1 4 4v8a4 4 0 0 1-4 4H8a4 4 0 0 1-4-4V8a4 4 0 0 1 4-4z")
    val Chevron = p("M6 9l6 6 6-6")
    val Arrow = p("M5 12h13M13 6l6 6-6 6")
    val Check = p("M20 6 9 17l-5-5")
    val Plus = p("M12 5v14M5 12h14")
    val Moon = p("M15.5 3.5a8.5 8.5 0 1 0 5 13.6A7 7 0 0 1 15.5 3.5z")
    val SunDisc = p("M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8z")
    val SunRays = p("M12 2.5v2.5M12 19v2.5M2.5 12H5M19 12h2.5M5.3 5.3l1.8 1.8M16.9 16.9l1.8 1.8M5.3 18.7l1.8-1.8M16.9 7.1l1.8-1.8")
    /** Day 05's pause: two bars, 4 by 14, rx 1. */
    val Pause = p("M7 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM15 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z")
}

/** An icon [sizeDp] square at the centre, filled or stroked (stroke width in viewBox units). */
internal fun DrawScope.drawIcon(path: androidx.compose.ui.graphics.Path, sizeDp: Float, fill: Int? = null, stroke: Float? = null, color: Int = 0, dropShadow: CssShadow? = null) {
    val side = sizeDp * density
    val k = side / 24f
    withTransform({
        translate(center.x - side / 2f, center.y - side / 2f)
        scale(k, k, Offset.Zero)
    }) {
        if (dropShadow != null) drawIntoCanvas {
            // drop-shadow(): the shape's own outline, blurred; the blur scales with the canvas.
            it.nativeCanvas.drawPath(path.asAndroidPath(), shadowPaint(dropShadow.argb, dropShadow.blur / 2f * density / k))
        }
        if (fill != null) drawPath(path, Color(fill))
        if (stroke != null) drawPath(path, Color(color), style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun manrope(): FontFamily = remember { fontFamilyFor(AppFont.MANROPE) }

@Composable
internal fun mono(): FontFamily = remember { fontFamilyFor(AppFont.JETBRAINS_MONO) }

/** CSS type in px (dp), so the bead's words keep its size whatever the font scale; Large is the bigger choice. */
@Composable
internal fun cssText(sizePx: Float, linePx: Float?, weight: FontWeight, color: Color, family: FontFamily): TextStyle {
    val d = LocalDensity.current
    return with(d) {
        TextStyle(
            color = color,
            fontSize = sizePx.dp.toSp(),
            lineHeight = linePx?.dp?.toSp() ?: TextStyle.Default.lineHeight,
            fontWeight = weight,
            fontFamily = family,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        )
    }
}

/** Places a [w] x [h] box with its centre at ([cx], [cy]) of the parent, taking no room itself. */
internal fun Modifier.box(cx: Dp, cy: Dp, w: Dp, h: Dp): Modifier = layout { m, _ ->
    val p = m.measure(Constraints.fixed(w.roundToPx(), h.roundToPx()))
    layout(0, 0) { p.place((cx - w / 2f).roundToPx(), (cy - h / 2f).roundToPx()) }
}

/** Places something by its own size, its near side [inset] in from the bead's edge, centred on [cy]. */
private fun Modifier.fromEdge(e: Edge, inset: Dp, cy: Dp): Modifier = layout { m, _ ->
    val p = m.measure(Constraints())
    layout(0, 0) {
        val x = if (e.left) inset.roundToPx() else e.w.roundToPx() - inset.roundToPx() - p.width
        p.place(x, cy.roundToPx() - p.height / 2)
    }
}
