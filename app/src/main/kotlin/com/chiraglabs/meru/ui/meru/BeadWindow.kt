package com.chiraglabs.meru.ui.meru

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.chiraglabs.meru.meru.BeadEdge
import com.chiraglabs.meru.meru.BeadFrame
import com.chiraglabs.meru.meru.BeadPose
import com.chiraglabs.meru.meru.BeadSky
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Everything one picture of the bead needs. */
data class BeadScreen(
    val frame: BeadFrame,
    val look: BeadLook,
    val dark: Boolean,
    val size: BeadSize,
    val still: Boolean,
    /** Where it rests, as a share of the screen's height. */
    val height: Float,
    /** A few words for TalkBack: "Meru · Meditate now". */
    val label: String,
    /** The edge it rests on. */
    val edge: BeadEdge = BeadEdge.RIGHT,
)

/**
 * Meru's bead over other apps (0.3 plan, Build board: "Two windows draw it").
 * One scene, drawn by [BeadScene], seen through several windows:
 *
 * - A glow window, untouchable and at 80% opacity. Android 12 and later pass
 *   a tap through another app's untouchable overlay only at 80% or less, so
 *   taps on the glow still reach the app underneath. Its colours' opacity is
 *   raised by 1/0.8 first, so the glow lands at the board's strength.
 * - A small solid window for each part that must draw at full strength
 *   ([BeadPart]): the bead, the lotus, the tail, the pill, the chip. They take
 *   the touch ([BeadTouch]).
 * - While you drag or push it, or it slides in or out, a full-screen window that
 *   stands in for the bead: the edge guides, the tuck targets and what moves,
 *   moved by its layer. Added once right after the glow so the bead's own windows
 *   stay above it. It takes touches (and so draws at full strength) only while a
 *   finger drags or pushes the bead; otherwise it is untouchable at the
 *   touch-through limit, and the glow goes to opacity 0 meanwhile, so the two
 *   together never block a tap meant for the app below.
 *
 * The glow window leaves out what the solid windows draw, and the solid ones
 * leave out each other, so no pixel is drawn twice. Every window is placed
 * from the anchor: the bead's edge, at its height. Slice 0 found the windows
 * must lay out in screen coordinates (FLAG_LAYOUT_IN_SCREEN) and that one
 * clock must drive them all. Main thread only.
 *
 * Speed (26 Oct, measured on the phone): a window reads the clocks only for
 * what it shows, the clock stops when the scene's moves are done (the sheen
 * keeps its own), the scene is never rebuilt to restart a clock, and while
 * something moves the bead asks Android for the high frame rate.
 *
 * Gestures (slice 4, Bead board): a drag lifts the bead in the stand-in, which
 * follows the finger while the bead's windows draw nothing; let go, it springs
 * to the nearest edge at that height, or onto a tuck target, and the windows,
 * moved there meanwhile, take over. A push slides the whole scene into the edge
 * in the stand-in. What a gesture does goes out as a [BeadCommand].
 */
object BeadWindow {

    /** What the windows show; null removes them. */
    private val scene = mutableStateOf<BeadScreen?>(null)

    /** Where each part was laid out, relative to the anchor, in px. Written by the glow window. */
    private val parts = mutableStateMapOf<BeadPart, IntRect>()

    /** The solid windows that have drawn: the glow leaves only those out. */
    private val placed = mutableStateMapOf<BeadPart, IntRect>()

    private val clock = mutableFloatStateOf(0f)
    /** The sheen's own clock, ms: one turn every 10 s while the bead is out. */
    private val sheen = mutableFloatStateOf(0f)
    private var clockKey: Any? = null
    private var clockRunning = false
    private var clockBase = 0f
    private var clockStart = -1L

    private val main = Handler(Looper.getMainLooper())
    private val ui = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)

    private var app: Context? = null
    private var owner: OverlayOwner? = null
    private var glow: Win? = null
    private val solids = HashMap<BeadPart, Win>()
    private var targets: ComposeView? = null
    private var targetsParams: WindowManager.LayoutParams? = null
    private var hidden = false
    private var onCommand: ((BeadCommand) -> Unit)? = null
    private var onShown: (() -> Unit)? = null
    private var anchorY = 0
    /** State: the scene's box is as wide as the screen, so turning the phone recomposes it. */
    private val screenWState = mutableIntStateOf(0)
    private var screenW: Int
        get() = screenWState.intValue
        set(v) { screenWState.intValue = v }
    private var screenH = 0

    // ── What the bead is doing between frames (slice 4) ─────────────────

    /** Held: the squish, the chip naming the count, the count's ring. */
    private val moment = mutableStateOf(BeadMoment.PILL)

    /** The held chip's words, from the moment of the hold. */
    private val heldChip = mutableStateOf<String?>(null)

    /** How far every window is pushed into the edge, px. */
    private var shift = 0f
    private val shiftAnim = Animatable(0f)

    /** Pushed into the edge for Later: hidden until a frame without that bloom arrives. */
    private var awayKeys: List<String>? = null

    /** The day card is open: it draws the bead itself, risen to the top, so these windows hide. */
    private var cardOpen = false

    private var drag: Drag? = null
    private val dragLook = mutableStateOf<DragLook?>(null)

    /**
     * During a drag or a push the full-screen targets window stands in for the
     * bead: it draws what moves and its layer moves it, so no window is moved
     * by Android each frame (that made drags stutter and stall on the phone).
     * The bead's own windows stay where they are and draw nothing meanwhile.
     */
    private val blank = mutableStateOf(false)
    /** Where the stand-in draws the dragged bead's centre, screen px. */
    private val dragAt = mutableStateOf(Offset.Zero)
    /** The stand-in shows the whole scene pushed this far into the edge, px. */
    private val pushShift = mutableFloatStateOf(0f)
    private val pushing = mutableStateOf(false)
    /** The stand-in stays up after the gesture until the bead's windows draw again. */
    private var proxyHeld = false
    /** The targets window's place on screen. */
    private val proxyAt = IntArray(2)
    private val lift = Animatable(1f)
    private val pull = Animatable(0f)
    /** Each tuck target's centre on screen, px; unknown until the targets window lays out. */
    private val targetCenters = arrayOfNulls<Offset>(2)

    /** The TalkBack actions added to each touch window, to take off before the next frame's. */
    private val a11yIds = HashMap<BeadPart, List<Int>>()

    /** Drawing order for the solid windows: earlier ones win where two overlap. */
    private val priority = listOf(BeadPart.ORB, BeadPart.PILL, BeadPart.LOTUS, BeadPart.TAIL, BeadPart.CHIP)

    /** The scene's own box, in dp at Standard: the bead sits at its edge, this far down. */
    private const val SCENE_TOP = 180f
    private const val SCENE_H = 460f

    /** The glow window reaches this far past the anchor beyond the edge and above it, and this far round each part. */
    private const val GLOW_RIGHT = 80f
    private const val GLOW_TOP = 104f
    // 5 Nov: room for the pieces' app shadows (the float shadow reaches 58 below).
    private const val GLOW_SPILL = 72f
    /** An unused window goes off screen this long after it stops drawing. */
    private const val PARK_MS = 300L
    /** A moved window is on screen where it was drawn by then. */
    // 70 ms covered Android's own slide of a moved window; with that turned off
    // (Android 13+, setCanPlayMoveAnimation) the window is there with its next frame.
    private val SETTLE_MS = if (Build.VERSION.SDK_INT >= 33) 17L else 70L
    /** Two frames at 60 Hz. */
    private const val TWO_FRAMES_MS = 34L
    /** The longest a scene's moves wait for a moved window to land. */
    private const val LAND_WAIT_MS = 160L
    /** The stand-in up this long with nothing moving: it was left behind, so it goes. */
    private const val PROXY_WATCH_MS = 1500L
    /** Longest wait for a window's frame to reach the screen before going on anyway. */
    private const val SHOWN_WAIT_MS = 300L
    /** The glow window reaches this far in from the edge: a long pill and its glow. */
    private const val GLOW_REACH = 400f

    /** The card's glass warms up this long after the bead first shows. */
    private const val PREWARM_AFTER_MS = 2_000L

    /** The chip after a hold stays this long (the gallery's loop). */
    private const val HELD_MS = 2400L

    /** Pushed this far into the edge (dp at Standard), or flicked, it goes for Later. */
    private const val PUSH_GOES = 48f
    private const val PUSH_FLING = 1000f

    /** A frame that never comes: show again after this long anyway. */
    private const val WAIT_MS = 1500L

    val showing: Boolean get() = glow != null

    /**
     * Shows [screen], adding the windows if they aren't up. [command] carries
     * what each gesture asks for. [shown] runs once a frame is on screen (the
     * service may start then, as Android 15 asks); it runs again after each
     * time the bead comes back from hiding.
     * False: Android refused the window (Display over other apps is off).
     */
    fun show(context: Context, screen: BeadScreen, command: (BeadCommand) -> Unit, shown: () -> Unit): Boolean {
        val a = context.applicationContext
        app = a
        onCommand = command
        onShown = shown
        // Turned back on while sliding away: it stays, back at rest.
        leaving?.let {
            it.cancel()
            leaving = null
            pushShift.floatValue = 0f
            handBack()
        }
        val prev = scene.value
        val first = prev == null || glow == null
        if (prev != null && prev.edge != screen.edge) forgetPlaces()
        val draw = moments(prev, screen, first)
        scene.value = draw
        restFor(draw)
        measure(a)
        restartClock(draw, force = draw !== screen || moment.value == BeadMoment.BLOOM)
        if (first) {
            try {
                addGlow(a)
            } catch (_: RuntimeException) {
                // BadToken or Security: the permission went between the check and here.
                remove()
                return false
            }
            slideIn(a)
            // The day card's glass compiles its shaders now, off screen, not on its first open.
            main.postDelayed({ if (glow != null) CardWindow.prewarm(a) }, PREWARM_AFTER_MS)
        } else {
            placeAll()
            accessibility(screen)
        }
        arrived(draw, prev)
        return true
    }

    // ── Blooms (slice 6, Motion board) ──────────────────────────────────

    /** A frame waiting for the pill's fold to finish. */
    private var foldTo: BeadScreen? = null

    /** The pill that bloomed: it grows 450 ms into the scene's clock (Day 03's one timeline). */
    private val bloomedPill = mutableStateOf<Any?>(null)
    /** The scene the bloom started; another scene for the same pill starts its own clock at 0. */
    private var bloomKey: Any? = null

    /** How far into the scene's clock the pill starts to grow. */
    private fun pillDelay(screen: BeadScreen): Int =
        if (bloomedPill.value != null && pillId(screen.frame.pill) == bloomedPill.value) MeruMotion.PILL_DELAY_MS else 0

    /** What blooms: the lotus opens, then the activity slides out. Kept and All kept have their own bursts. */
    private val blooms = setOf(
        com.chiraglabs.meru.meru.PillKind.NOW, com.chiraglabs.meru.meru.PillKind.BUNDLE, com.chiraglabs.meru.meru.PillKind.CHAIN,
        com.chiraglabs.meru.meru.PillKind.LAST_CALL, com.chiraglabs.meru.meru.PillKind.PACE, com.chiraglabs.meru.meru.PillKind.FIRM,
        com.chiraglabs.meru.meru.PillKind.TIMES_UP, com.chiraglabs.meru.meru.PillKind.EVENING, com.chiraglabs.meru.meru.PillKind.LOOK_BACK,
        com.chiraglabs.meru.meru.PillKind.RUNNING,
    )

    private fun pillId(p: com.chiraglabs.meru.meru.BeadPill?): Any? = p?.let { listOf(it.kind, it.keys) }

    /**
     * Which screen to draw now. A new bloom: the bead swells and nine petals
     * spring open, two motes rise and one soft tick plays, then at 450 ms the
     * pill grows out of it. A pill whose time is up (or that you acted on)
     * folds back first: petals and pill go on Exit in 180 ms, then the frame
     * after it shows. Pushed into the edge, dragged, hidden or under the card:
     * no fold, it simply goes.
     */
    private fun moments(prev: BeadScreen?, next: BeadScreen, first: Boolean): BeadScreen {
        val was = prev?.frame?.pill
        val pill = next.frame.pill
        if (foldTo != null) {
            if (pill == null) {
                foldTo = next
                return prev ?: next
            }
            main.removeCallbacks(foldDone)
            foldTo = null
            moment.value = BeadMoment.PILL
        }
        val quiet = next.still || hidden || cardOpen || drag != null || awayKeys != null
        if (!first && !quiet && prev != null && was != null && was.kind in blooms && pill == null && moment.value == BeadMoment.PILL) {
            foldTo = next
            moment.value = BeadMoment.FOLD
            main.postDelayed(foldDone, MeruMotion.EXIT_MS.toLong())
            return prev
        }
        if (pill != null && pill.kind in blooms && pillId(pill) != pillId(was)) {
            main.removeCallbacks(bloomDone)
            // The running pill (Day 05) only grows out: no lotus, no swell.
            if (!quiet && moment.value != BeadMoment.HELD && pill.kind != com.chiraglabs.meru.meru.PillKind.RUNNING) {
                moment.value = BeadMoment.BLOOM
                bloomedPill.value = pillId(pill)
                bloomKey = null
                main.postDelayed(bloomDone, MeruMotion.PILL_DELAY_MS.toLong())
                // One soft tick, never a buzz.
                tick(null)
            } else if (moment.value == BeadMoment.BLOOM) {
                moment.value = BeadMoment.PILL
            }
        }
        if (pill == null && moment.value == BeadMoment.BLOOM) {
            main.removeCallbacks(bloomDone)
            moment.value = BeadMoment.PILL
        }
        return next
    }

    private val bloomDone = Runnable {
        if (moment.value != BeadMoment.BLOOM) return@Runnable
        moment.value = BeadMoment.PILL
        scene.value?.let { restartClock(it, force = true) }
        main.post { placeGlow() }
    }

    private val foldDone = Runnable {
        val next = foldTo ?: return@Runnable
        foldTo = null
        if (moment.value == BeadMoment.FOLD) moment.value = BeadMoment.PILL
        val prev = scene.value
        scene.value = next
        restFor(next)
        restartClock(next, force = true)
        placeAll()
        accessibility(next)
        arrived(next, prev)
    }

    /** Hides the windows without removing them: inside the app, on the lock screen. */
    fun setHidden(value: Boolean) {
        if (hidden == value) return
        hidden = value
        if (value && drag != null) finishDrag(null, null)
        visibility()
        if (!value) glow?.armShown()
        // Back from inside the app: out again for its 8 s.
        if (!value) outAgain()
        scene.value?.let { restartClock(it, force = true) }
    }

    val isHidden: Boolean get() = hidden

    /** What the bead shows now, for the day card to draw it risen. */
    val screenNow: BeadScreen? get() = scene.value

    /** The bead's centre on screen as it rests, px: the card grows from here. */
    fun restCenterNow(): Offset? {
        val s = scene.value ?: return null
        return restCenter(s.edge, s.height, shownFrame(s))
    }

    /** The day card opened or closed over the bead. */
    fun setCardOpen(value: Boolean) {
        if (cardOpen == value) return
        cardOpen = value
        if (value && drag != null) finishDrag(null, null)
        visibility()
        if (!value && !hidden) glow?.armShown()
        if (!value) outAgain()
        scene.value?.let { restartClock(it, force = true) }
    }

    /** Calls onShown again after the next frame: the service wasn't allowed to start yet. */
    fun poke() {
        if (!hidden) glow?.armShown()
    }

    /** The screen turned or changed size: place everything again. */
    fun relayout(context: Context) {
        if (glow == null) return
        if (drag != null) finishDrag(null, null)
        measure(context.applicationContext)
        placeAll()
        placeTargets()
    }

    /** Removes every window. */
    fun remove() {
        val a = app ?: return
        val wm = a.getSystemService(WindowManager::class.java)
        ui.coroutineContext.cancelChildren()
        main.removeCallbacks(heldDone)
        main.removeCallbacks(waited)
        main.removeCallbacks(proxyWatch)
        fingerPush = false
        main.removeCallbacks(bloomDone)
        main.removeCallbacks(foldDone)
        main.removeCallbacks(restTuck)
        restKey = null
        restTucked.value = false
        foldTo = null
        bloomedPill.value = null
        bloomKey = null
        drag = null
        dragLook.value = null
        standInGen++
        blank.value = false
        pushing.value = false
        pushShift.floatValue = 0f
        proxyHeld = false
        glowMuted = false
        sliding = false
        awayKeys = null
        shift = 0f
        moment.value = BeadMoment.PILL
        (solids.values.map { it.view } + listOfNotNull(glow?.view, targets)).forEach { v -> runCatching { wm.removeViewImmediate(v) } }
        solids.clear()
        glow = null
        targets = null
        targetsParams = null
        owner?.stop()
        owner = null
        scene.value = null
        parts.clear()
        placed.clear()
        glowReach = 0
        glowBottom = 0
        a11yIds.clear()
        stopClock()
    }

    /** A new frame landed: end what was waiting for it, and feel a keep. */
    private fun arrived(screen: BeadScreen, prev: BeadScreen?) {
        val f = screen.frame
        awayKeys?.let { keys ->
            // The pushed bloom has gone: the bead comes back out of the edge.
            if (f.pill == null || f.pill.keys != keys) comeBack()
        }
        drag?.let { d ->
            if (d.tucked && d.landed && f.pose == BeadPose.NIGHT) finishDrag(null, null)
        }
        // Kept, here or in the app: one CONFIRM as the gold bursts (Motion board).
        val gold = f.pill?.kind == com.chiraglabs.meru.meru.PillKind.KEPT
        val wasGold = prev?.frame?.pill?.kind == com.chiraglabs.meru.meru.PillKind.KEPT
        if (gold && !wasGold && !hidden) feel(HapticFeedbackConstants.CONFIRM)
    }

    // ── Placing ─────────────────────────────────────────────────────────

    private fun left(): Boolean = scene.value?.edge == BeadEdge.LEFT

    /** What the scene draws: a held bead comes fully out of the edge; a resting one tucks after its 8 s. */
    private fun shownFrame(screen: BeadScreen): BeadFrame = when {
        moment.value == BeadMoment.HELD -> screen.frame.copy(pose = BeadPose.OUT)
        restTucked.value && tucksAtRest(screen.frame) -> screen.frame.copy(pose = BeadPose.TUCKED)
        else -> screen.frame
    }

    // ── Out, then tucked (0.4 Beads board, Tucked · dusk) ───────────────

    /**
     * The engine rests an evening bead, or one with a red count, fully out
     * (tiles 09, 12). Untouched for this long with nothing new on it, the
     * window tucks it half into the edge (tile 01: "Half into the edge after
     * 8 s untouched"); a touch, or a new sky, light, count or pill, brings it
     * out again for another 8 s. The tuck is a new still frame, so Remove
     * animations needs nothing more.
     */
    private const val REST_TUCK_MS = 8_000L

    /** The window has tucked the resting bead half into the edge. */
    private val restTucked = mutableStateOf(false)

    /** What the resting bead shows; null when it has nothing the window would tuck. */
    private var restKey: Any? = null

    /** Out only for the evening or a red count, with no pill: the window tucks it in time. */
    private fun tucksAtRest(f: BeadFrame): Boolean =
        f.pose == BeadPose.OUT && f.pill == null && !f.shy && (f.sky == BeadSky.EVENING || f.sky == BeadSky.DUSK)

    /** A frame arrived: anything new on a resting bead starts its 8 s again. */
    private fun restFor(screen: BeadScreen) {
        val f = screen.frame
        val key = if (tucksAtRest(f)) listOf(f.sky, f.light, f.owed) else null
        if (key == restKey) return
        restKey = key
        outAgain()
    }

    /** Out again (if tucked) for another 8 s: a touch, or the bead coming back. */
    private fun outAgain() {
        main.removeCallbacks(restTuck)
        val was = restTucked.value
        restTucked.value = false
        if (restKey != null) main.postDelayed(restTuck, REST_TUCK_MS)
        if (was) {
            scene.value?.let { restartClock(it, force = true) }
            main.post { placeGlow() }
        }
    }

    private val restTuck: Runnable = object : Runnable {
        override fun run() {
            val s = scene.value ?: return
            if (restKey == null || !tucksAtRest(s.frame)) return
            // Mid-gesture, held, or not on screen: once that's over it gets another 8 s.
            if (drag != null || pushing.value || moment.value != BeadMoment.PILL || awayKeys != null || hidden || cardOpen) {
                main.postDelayed(this, REST_TUCK_MS)
                return
            }
            restTucked.value = true
            restartClock(s, force = true)
            main.post { placeGlow() }
        }
    }

    private fun measure(a: Context) {
        val wm = a.getSystemService(WindowManager::class.java)
        val b = wm.currentWindowMetrics.bounds
        screenW = b.width(); screenH = b.height()
        anchorY = ((scene.value?.height ?: (1f / 3f)) * screenH).roundToInt()
    }

    private fun px(a: Context, dp: Float) = dp * a.resources.displayMetrics.density

    private fun scale() = scene.value?.size?.scale ?: 1f

    /**
     * The windows changed edge. The left edge is the right's mirror image, so
     * each part's place mirrors about the anchor at once, and every window lands
     * right on the first frame; the glow window's next layout confirms it. What
     * each solid window drew is somewhere else now.
     */
    private fun forgetPlaces() {
        val mirrored = parts.mapValues { (_, r) -> IntRect(-r.right, r.top, -r.left, r.bottom) }
        parts.clear()
        parts.putAll(mirrored)
        fun mirror(r: IntRect) = IntRect(-r.right, r.top, -r.left, r.bottom)
        placed.clear()
        solids.forEach { (part, w) ->
            if (w.rel.value != parked) w.rel.value = mirror(w.rel.value)
            w.pending = w.pending?.let(::mirror)
            w.draws.value?.let { d ->
                val m = mirror(d)
                w.draws.value = m
                placed[part] = m
            }
        }
    }

    /** The glow window: past the anchor beyond the edge and above it, and round every part. */
    private fun glowRect(a: Context): IntRect {
        val s = scale()
        // Slice 6: one size for every state, so the glow never resizes as a pill comes and goes
        // (a resize drew the glow cut off at its old edge for a frame). It only grows, for a longer pill.
        val spill = px(a, GLOW_SPILL * s)
        val top = -px(a, GLOW_TOP * s).roundToInt()
        val beyond = px(a, GLOW_RIGHT * s).roundToInt()
        var reach = px(a, GLOW_REACH * s)
        var b = px(a, (SCENE_H - SCENE_TOP) * s)
        parts.values.forEach { p ->
            reach = maxOf(reach, (if (left()) p.right.toFloat() else -p.left.toFloat()) + spill)
            b = maxOf(b, p.bottom + spill)
        }
        glowReach = maxOf(glowReach, ceil(reach).toInt())
        glowBottom = maxOf(glowBottom, ceil(b).toInt())
        return if (left()) IntRect(-beyond, top, glowReach, glowBottom) else IntRect(-glowReach, top, beyond, glowBottom)
    }

    /** How far in and down the glow window reaches, px: kept while the bead is up. */
    private var glowReach = 0
    private var glowBottom = 0

    private fun params(rel: IntRect, glow: Boolean, title: String) = WindowManager.LayoutParams(
        rel.width.coerceAtLeast(1), rel.height.coerceAtLeast(1),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            (if (glow) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL),
        PixelFormat.TRANSLUCENT,
    ).apply {
        // From the bead's edge, so a window that grows inward keeps its drawing still.
        val push = shift.roundToInt()
        if (left()) {
            gravity = Gravity.TOP or Gravity.LEFT
            x = rel.left - push
        } else {
            gravity = Gravity.TOP or Gravity.RIGHT
            x = -rel.right - push
        }
        y = anchorY + rel.top
        if (glow) alpha = if (glowMuted) 0f else glowAlpha()
        windowAnimations = 0
        inScreen()
        this.title = title
    }

    private fun WindowManager.LayoutParams.inScreen() {
        // Android 14+: no system slide when a window moves. Without this the bead
        // flew in from where its window was parked and lagged behind on every move.
        // The call does not exist on Android 13: asking for it there stops the app.
        if (Build.VERSION.SDK_INT >= 34) setCanPlayMoveAnimation(false)
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
    }

    /** As much opacity as Android lets a tap pass through. */
    private fun glowAlpha(): Float {
        val im = app?.getSystemService(InputManager::class.java)
        return (im?.maximumObscuringOpacityForTouch ?: .8f).coerceIn(.5f, 1f)
    }

    private fun addGlow(a: Context) {
        val o = owner ?: OverlayOwner().also { it.start(); owner = it }
        val rel = glowRect(a)
        val win = Win(BeadPart.ORB, ComposeView(a), mutableStateOf(rel), glow = true)
        win.view.prepare(o)
        win.view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        win.view.setContent { WindowScene(win) }
        if (hidden || cardOpen) win.view.visibility = View.GONE
        win.params = params(rel, glow = true, title = "Meru glow")
        val wm = a.getSystemService(WindowManager::class.java)
        wm.addView(win.view, win.params)
        glow = win
        win.armShown()
        addTargets(a, o, wm)
        addSolids(a, o, wm)
        frameRate(force = true)
    }

    /** The guides and tuck targets: added once, right after the glow, so every touch window stays above them. */
    private fun addTargets(a: Context, o: OverlayOwner, wm: WindowManager) {
        val v = ComposeView(a)
        v.prepare(o)
        v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        v.visibility = View.GONE
        v.setContent { TargetsScene(v) }
        // Untouchable at the touch-through limit, except while a finger drags or pushes the
        // bead (touchModes): a full-screen touchable window takes every tap on the phone,
        // and a slide or Later's return happens while you are using another app.
        val p = WindowManager.LayoutParams(
            screenW.coerceAtLeast(1), screenH.coerceAtLeast(1),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            alpha = glowAlpha()
            windowAnimations = 0
            inScreen()
            title = "Meru targets"
        }
        try {
            wm.addView(v, p)
            targets = v
            targetsParams = p
        } catch (_: RuntimeException) {
            // Without targets a drag still parks; it just can't tuck.
        }
    }

    private fun placeTargets() {
        val v = targets ?: return
        val p = targetsParams ?: return
        if (p.width == screenW && p.height == screenH) return
        p.width = screenW; p.height = screenH
        runCatching { app?.getSystemService(WindowManager::class.java)?.updateViewLayout(v, p) }
    }

    /**
     * Android 14 and up: the windows' next frames reach the screen in one
     * transaction, so a part arriving, moving or leaving never shows the glow
     * with a hole or drawn twice for a frame (slice 6: the pill's bloom and
     * fold left light rectangles). [after] runs once that frame is in.
     */
    private fun together(change: () -> Unit, withTargets: Boolean = false) {
        if (Build.VERSION.SDK_INT < 34) {
            change()
            return
        }
        val views = (listOfNotNull(glow?.view, targets?.takeIf { withTargets }) + solids.values.map { it.view }).filter { it.isAttachedToWindow && it.isShown }
        val g = android.window.SurfaceSyncGroup("Meru bead")
        views.forEach { v -> v.rootSurfaceControl?.let { g.add(it, null) } }
        change()
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        views.forEach { it.invalidate() }
        g.markSyncReady()
    }

    /**
     * A solid window with no part to draw: one pixel far above the screen. Its
     * drawing stays composed, so the frame it comes back in already has it
     * (coming back into an empty composition drew one empty frame: a hole).
     */
    private val parked = IntRect(0, -20_000, 1, -19_999)

    /**
     * The five solid windows, made once right after the glow and the targets
     * (slice 6). A part arriving, moving or leaving then only moves its window,
     * in the same frame as the glow's cut-outs change: no window is ever added
     * mid-animation, which is what left light rectangles for a frame.
     */
    private fun addSolids(a: Context, o: OverlayOwner, wm: WindowManager) {
        for (part in priority) {
            val win = Win(part, ComposeView(a), mutableStateOf(parked), glow = false)
            win.view.prepare(o)
            win.view.setContent { WindowScene(win) }
            win.view.setOnTouchListener(BeadTouch(a, gestures(win)))
            if (part == BeadPart.ORB || part == BeadPart.PILL) {
                win.view.isClickable = true
                win.view.isLongClickable = true
                keepFromBackSwipe(win.view)
            }
            win.view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            if (hidden || cardOpen) win.view.visibility = View.GONE
            win.params = params(parked, glow = false, title = "Meru ${part.name.lowercase()}")
            try {
                wm.addView(win.view, win.params)
                solids[part] = win
            } catch (_: RuntimeException) {
                return
            }
        }
    }

    /**
     * After the glow window lays the scene out. Windows don't move mid-animation
     * (a moved window lands a frame or more apart from the others, even synced,
     * and the tail showed twice). A part that still fits inside its window only
     * changes what each window draws, all in one frame. A part that doesn't fit
     * gets its window moved first, drawing nothing while the glow window still
     * draws the part, and takes over once that window has drawn there.
     */
    private fun syncSolids() {
        val a = app ?: return
        if (glow == null) return
        val now = ArrayList<() -> Unit>()
        for (part in priority) {
            val w = solids[part] ?: continue
            val rel = parts[part]
            when {
                rel == null -> {
                    w.pending = null
                    if (w.draws.value != null) now += { w.draws.value = null; placed.remove(part) }
                    // The bead's own window stays where it is; the others go off screen once they draw nothing.
                    if (part != BeadPart.ORB && w.rel.value != parked) {
                        main.postDelayed({ if (parts[part] == null && solids[part] === w) move(w, parked) }, PARK_MS)
                    }
                }
                w.pending == null && w.rel.value.holds(rel) -> {
                    if (w.draws.value != rel) now += { w.draws.value = rel; placed[part] = rel }
                }
                else -> {
                    if (w.draws.value != null) now += { w.draws.value = null; placed.remove(part) }
                    val room = roomFor(part, rel)
                    w.pending = rel
                    // Two frames on, after the frame where it stops drawing has landed. A window
                    // that already drew nothing (parked) moves at once: the wait only delayed
                    // the lotus and the tail at a bloom, which then popped in half open.
                    val wait = if (w.draws.value == null) 0L else TWO_FRAMES_MS
                    main.postDelayed({
                        if (w.pending == null || solids[part] !== w) return@postDelayed
                        move(w, room)
                        // Drawn there isn't on screen there yet: Android places the window a few frames later.
                        w.afterDrawnAt(room.width.coerceAtLeast(1), room.height.coerceAtLeast(1)) { main.postDelayed({ takeOver(w) }, SETTLE_MS) }
                    }, wait)
                }
            }
        }
        if (now.isNotEmpty()) together({ now.forEach { it() } })
        placeGlow()
        scene.value?.let { accessibility(it) }
    }

    /** The window has drawn where its part now is: it draws the part from the next frame, with the glow leaving it out. */
    private fun takeOver(w: Win) {
        if (w.pending == null || solids[w.part] !== w) return
        val rel = parts[w.part] ?: return
        if (!w.rel.value.holds(rel)) {
            // The part moved on while the window did: a later sync moves it again.
            w.pending = null
            syncSolids()
            return
        }
        w.pending = null
        together({
            w.draws.value = rel
            placed[w.part] = rel
        })
        scene.value?.let { accessibility(it) }
    }

    private fun move(w: Win, rel: IntRect) {
        val a = app ?: return
        w.rel.value = rel
        w.params = params(rel, glow = false, title = "Meru ${w.part.name.lowercase()}")
        runCatching { a.getSystemService(WindowManager::class.java).updateViewLayout(w.view, w.params) }
    }

    /**
     * A window round [rel] with room for where its part goes next: the bead
     * moves 7 dp in as its go button and back, the lotus with it, and the tail
     * drops 11 dp under a pill. The window is the touch area, so the room is small.
     */
    private fun roomFor(part: BeadPart, rel: IntRect): IntRect {
        val a = app ?: return rel
        val s = scale()
        val x = px(a, (if (part == BeadPart.ORB || part == BeadPart.LOTUS || part == BeadPart.TAIL) 8f else 0f) * s).roundToInt()
        val y = px(a, (if (part == BeadPart.TAIL) 12f else 0f) * s).roundToInt()
        return IntRect(rel.left - x, rel.top - y, rel.right + x, rel.bottom + y)
    }

    private fun IntRect.holds(o: IntRect) = o.left >= left && o.top >= top && o.right <= right && o.bottom <= bottom

    private fun placeGlow() {
        val a = app ?: return
        val g = glow ?: return
        val rel = glowRect(a)
        val p = params(rel, glow = true, title = "Meru glow")
        val old = g.params
        if (rel == g.rel.value && old != null && old.x == p.x && old.y == p.y && old.gravity == p.gravity) return
        g.rel.value = rel
        g.params = p
        runCatching { a.getSystemService(WindowManager::class.java).updateViewLayout(g.view, p) }
    }

    private fun placeAll() {
        val a = app ?: return
        val wm = a.getSystemService(WindowManager::class.java)
        placeGlow()
        solids.values.forEach { w ->
            val p = params(w.rel.value, glow = false, title = "Meru ${w.part.name.lowercase()}")
            val old = w.params
            if (old != null && old.x == p.x && old.y == p.y && old.width == p.width && old.height == p.height && old.gravity == p.gravity) return@forEach
            w.params = p
            runCatching { wm.updateViewLayout(w.view, p) }
        }
    }

    /** Every window shows unless hidden; a drag shows only the bead under the finger and the targets; a push away hides all. */
    private fun visibility() {
        val d = drag
        fun of(w: Win) = when {
            hidden || cardOpen -> View.GONE
            awayKeys != null -> View.GONE
            else -> View.VISIBLE
        }
        glow?.let { it.view.visibility = of(it) }
        solids.values.forEach { it.view.visibility = of(it) }
        val show = !hidden && (d != null || proxyHeld)
        touchModes(show)
        targets?.visibility = if (show) View.VISIBLE else View.GONE
        main.removeCallbacks(proxyWatch)
        if (show) main.postDelayed(proxyWatch, PROXY_WATCH_MS)
    }

    /** The glow window is at opacity 0 while the stand-in draws the bead untouchable. */
    private var glowMuted = false

    /**
     * Who may take a touch while the stand-in shows. Only a finger on the bead
     * (a drag, a push) makes it touchable, at full strength; for a slide in or
     * out, Later's return and each hand-back it is untouchable at the limit
     * Android lets a tap through (80%, so the stand-in draws a little faded for
     * those moments). Android adds up the opacity of one app's untouchable
     * windows over a tap, so the glow (itself at that limit) goes to 0 then:
     * the bead's windows draw nothing of the bead while the stand-in does.
     */
    private fun touchModes(show: Boolean) {
        val a = app ?: return
        val wm = a.getSystemService(WindowManager::class.java) ?: return
        val touch = standInTakesTouch(show, drag != null, fingerPush)
        val v = targets
        val p = targetsParams
        if (v != null && p != null) {
            val flags = if (touch) p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv() else p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            val alpha = if (touch) 1f else glowAlpha()
            if (flags != p.flags || alpha != p.alpha) {
                p.flags = flags
                p.alpha = alpha
                runCatching { wm.updateViewLayout(v, p) }
            }
        }
        val mute = show && !touch
        if (mute != glowMuted) {
            glowMuted = mute
            glow?.let { g ->
                g.params?.let { gp ->
                    gp.alpha = if (mute) 0f else glowAlpha()
                    runCatching { wm.updateViewLayout(g.view, gp) }
                }
            }
        }
    }

    /**
     * Should a gesture's end ever be missed, the stand-in must not stay up over
     * the phone: with nothing moving, it goes.
     */
    private val proxyWatch: Runnable = object : Runnable {
        override fun run() {
            val t = targets ?: return
            if (t.visibility != View.VISIBLE) return
            if (drag != null || fingerPush || shiftAnim.isRunning || leaving != null) {
                main.postDelayed(this, PROXY_WATCH_MS)
                return
            }
            pushing.value = false
            blank.value = false
            dragLook.value = null
            proxyHeld = false
            visibility()
        }
    }

    /**
     * The bead rests on the screen's edge, where gesture navigation's back
     * swipe starts: without this, a drag that heads inward is taken for Back
     * and Android takes the touch away mid-drag (found on the phone, slice 4).
     * Android allows 200 dp of these per edge; the bead and the pill are about 114.
     */
    private fun keepFromBackSwipe(v: View) {
        v.addOnLayoutChangeListener { view, l, t, r, b, _, _, _, _ ->
            ViewCompat.setSystemGestureExclusionRects(view, listOf(android.graphics.Rect(0, 0, r - l, b - t)))
        }
    }

    // ── TalkBack ────────────────────────────────────────────────────────

    /** Each gesture as a TalkBack action on the bead and the pill (Bead board's last column). */
    private fun accessibility(screen: BeadScreen) {
        val acts = beadA11y(screen.frame, screen.edge)
        for (part in listOf(BeadPart.ORB, BeadPart.PILL)) {
            val v = solids[part]?.takeIf { it.inUse }?.view ?: continue
            v.contentDescription = screen.label
            a11yIds.remove(part)?.forEach { ViewCompat.removeAccessibilityAction(v, it) }
            ViewCompat.replaceAccessibilityAction(v, AccessibilityActionCompat.ACTION_CLICK, acts.click.label) { _, _ -> send(acts.click.command); true }
            val hold = acts.longClick
            if (hold != null) {
                ViewCompat.replaceAccessibilityAction(v, AccessibilityActionCompat.ACTION_LONG_CLICK, hold.label) { _, _ -> send(hold.command); true }
            } else {
                ViewCompat.replaceAccessibilityAction(v, AccessibilityActionCompat.ACTION_LONG_CLICK, null, null)
            }
            a11yIds[part] = acts.more.map { a -> ViewCompat.addAccessibilityAction(v, a.label) { _, _ -> send(a.command); true } }.filter { it != View.NO_ID }
        }
    }

    private fun send(c: BeadCommand) {
        onCommand?.invoke(c)
    }

    /** Dev app: each touch window's TalkBack label and actions, as Android reports them. Main thread. */
    fun describeAccessibility(): List<String> = listOf(BeadPart.ORB, BeadPart.PILL).mapNotNull { part ->
        val v = solids[part]?.takeIf { it.inUse }?.view ?: return@mapNotNull null
        val info = v.createAccessibilityNodeInfo()
        "$part '${info.contentDescription}' " + info.actionList.filter { it.label != null }.joinToString(" | ") { it.label }
    }

    /** Dev app: performs the bead's TalkBack action labelled [label], as TalkBack would. Main thread. */
    fun performAccessibility(label: String): Boolean {
        val v = listOf(BeadPart.ORB, BeadPart.PILL).mapNotNull { solids[it] }.firstOrNull { it.inUse }?.view ?: return false
        val a = v.createAccessibilityNodeInfo().actionList.firstOrNull { it.label?.toString() == label } ?: return false
        return v.performAccessibilityAction(a.id, null)
    }

    // ── Feel ────────────────────────────────────────────────────────────

    /** Android's own haptics, so its Touch feedback setting is followed. */
    private fun feel(constant: Int, view: View? = null) {
        val v = view ?: solids[BeadPart.ORB]?.view ?: solids.values.firstOrNull()?.view ?: return
        v.performHapticFeedback(constant)
    }

    /** A tick as it snaps: parking, or reaching a target. */
    private fun tick(view: View?) =
        feel(if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK, view)

    // ── Gestures ────────────────────────────────────────────────────────

    private fun gestures(win: Win) = object : BeadTouch.Gestures {
        override fun tap(x: Float, y: Float) = tapped(win, x, y)
        override fun hold(x: Float, y: Float): Boolean = held(win, x, y)
        override fun pushes(dx: Float, dy: Float): Boolean {
            val s = scene.value ?: return false
            return (win.part == BeadPart.PILL || win.part == BeadPart.LOTUS) && moment.value == BeadMoment.PILL && pushable(s.frame) &&
                abs(dx) > abs(dy) && dx * outward() > 0f
        }
        override fun dragStart(rawX: Float, rawY: Float) = startDrag(win, rawX, rawY)
        override fun dragMove(rawX: Float, rawY: Float) = moveDrag(rawX, rawY)
        override fun dragEnd(vx: Float, vy: Float, cancelled: Boolean) = endDrag(vx, vy, cancelled)
        override fun pushMove(dx: Float) = pushTo(dx)
        override fun pushEnd(vx: Float) = letGoOfPush(vx)
        override fun outward(): Float = if (left()) -1f else 1f
    }

    /** The go button's centre, in [win]'s own pixels: 37 in from the edge, at the anchor. */
    private fun onGo(win: Win, x: Float, y: Float): Boolean {
        val a = app ?: return false
        val s = scale()
        val gx = px(a, 37f * s) * (if (left()) 1f else -1f)
        val r = win.rel.value
        return hypot(x - (gx - r.left), y - (0f - r.top)) <= px(a, 30f * s)
    }

    private fun tapped(win: Win, x: Float, y: Float) {
        val s = scene.value ?: return
        outAgain()
        val f = s.frame
        val pill = f.pill
        // The pill's own buttons ("Undo kept") act where they sit.
        if (pill != null && moment.value == BeadMoment.PILL) {
            win.buttons.entries.firstOrNull { (b, r) -> b in pill.more && r.contains(Offset(x, y)) }?.let { (b, _) ->
                send(BeadCommand.Act(b))
                return
            }
        }
        val c = when {
            pill != null && pillShows(f) && moment.value == BeadMoment.PILL && (win.part == BeadPart.PILL || win.part == BeadPart.LOTUS) ->
                // The bloom itself: its first action. Its words: the day with it on top.
                if (win.part == BeadPart.LOTUS || onGo(win, x, y)) pill.action?.let { BeadCommand.Act(it) } ?: BeadCommand.Open(pill.keys) else BeadCommand.Open(pill.keys)
            tapWakes(f) -> BeadCommand.Wake
            else -> BeadCommand.Open(pill?.keys.orEmpty())
        }
        send(c)
    }

    /** Hold: +1 on the paced count furthest behind, with a squish, a chip and LONG_PRESS (rule 22). */
    private fun held(win: Win, x: Float, y: Float): Boolean {
        val s = scene.value ?: return false
        val b = s.frame.hold ?: return false
        // On the pill only its go button is the bead.
        if (win.part == BeadPart.PILL && pillShows(s.frame) && !onGo(win, x, y)) return false
        outAgain()
        feel(HapticFeedbackConstants.LONG_PRESS, win.view)
        // The chip says the count as it is after this +1, and keeps saying it while the data catches up.
        heldChip.value = s.frame.holdWords
        moment.value = BeadMoment.HELD
        restartClock(s, force = true)
        main.removeCallbacks(heldDone)
        main.postDelayed(heldDone, HELD_MS)
        send(BeadCommand.Act(b))
        return true
    }

    private val heldDone = Runnable {
        moment.value = BeadMoment.PILL
        scene.value?.let { restartClock(it, force = true) }
        main.post { placeGlow() }
    }

    // ── Drag and park ───────────────────────────────────────────────────

    private class Drag(val win: Win, val offX: Float, val offY: Float, val home: Offset, val downY: Float) {
        /** Where the finger puts the bead's centre, px on screen. */
        var fx = home.x
        var fy = home.y
        var targets = false
        var active = -1
        /** The target being let go of, while the pull eases off it. */
        var leaving: Offset? = null
        var landing: Job? = null
        var landed = false
        var tucked = false
    }

    /** What the dragged bead and the targets draw. */
    private data class DragLook(val part: BeadPart, val frame: BeadFrame, val targets: Boolean = false, val active: Int = -1, val released: Boolean = false)

    /** The bead's centre on screen, px, resting on [edge] at [height]. */
    private fun restCenter(edge: BeadEdge, height: Float, frame: BeadFrame): Offset {
        val a = app ?: return Offset.Zero
        val inset = px(a, beadInset(frame) * scale())
        return Offset(if (edge == BeadEdge.LEFT) inset else screenW - inset, (height * screenH).roundToInt().toFloat())
    }

    private fun startDrag(win: Win, rawX: Float, rawY: Float) {
        val s = scene.value ?: return
        if (hidden || drag != null || awayKeys != null) return
        main.removeCallbacks(heldDone)
        moment.value = BeadMoment.PILL
        // From where it shows: half in the edge if it has tucked at rest.
        val home = restCenter(s.edge, s.height, shownFrame(s))
        val d = Drag(win, home.x - rawX, home.y - rawY, home, rawY)
        drag = d
        dragLook.value = DragLook(win.part, s.frame)
        stopClock()
        dragAt.value = home
        proxyHeld = true
        visibility()
        standIn { drag === d }
        ui.launch {
            pull.snapTo(0f)
            if (s.still) lift.snapTo(DRAG_LIFT) else lift.animateTo(DRAG_LIFT, MeruMotion.settle())
        }
    }

    private fun moveDrag(rawX: Float, rawY: Float) {
        val d = drag ?: return
        val a = app ?: return
        if (d.landing != null) return
        d.fx = rawX + d.offX
        d.fy = rawY + d.offY
        if (!d.targets && rawY - d.downY > px(a, TARGETS_AFTER)) {
            d.targets = true
            dragLook.value = dragLook.value?.copy(targets = true)
        }
        if (d.targets) {
            val near = nearest(a, d.fx, d.fy)
            if (near != d.active) {
                if (d.active >= 0) d.leaving = targetCenters[d.active]
                d.active = near
                dragLook.value = dragLook.value?.copy(active = near)
                if (near >= 0) tick(d.win.view)
                val still = scene.value?.still == true
                ui.launch {
                    val to = if (near >= 0) 1f else 0f
                    if (still) pull.snapTo(to) else pull.animateTo(to, MeruMotion.snap()) { if (drag === d && d.landing == null) placeDrag(center(d)) }
                    if (drag === d && d.landing == null) placeDrag(center(d))
                }
                // On a target the bead is the board's 52 px whatever its size, so the 64 px ring shows round it.
                val size = if (near >= 0) minOf(DRAG_LIFT, 52f / (44f * scale())) else DRAG_LIFT
                ui.launch { if (still) lift.snapTo(size) else lift.animateTo(size, MeruMotion.snap()) }
            }
        }
        placeDrag(center(d))
    }

    /** Within [TARGET_SNAP] of a target: which one, by the finger; else -1. */
    private fun nearest(a: Context, x: Float, y: Float): Int {
        val reach = px(a, TARGET_SNAP)
        var best = -1
        var bestD = Float.MAX_VALUE
        targetCenters.forEachIndexed { i, c ->
            if (c == null) return@forEachIndexed
            val dist = hypot(x - c.x, y - c.y)
            if (dist <= reach && dist < bestD) { best = i; bestD = dist }
        }
        return best
    }

    /** The finger's place, pulled toward the target it is on (or easing off the one it left). */
    private fun center(d: Drag): Offset {
        val t = (if (d.active >= 0) targetCenters[d.active] else d.leaving) ?: return Offset(d.fx, d.fy)
        val p = pull.value
        return Offset(d.fx + (t.x - d.fx) * p, d.fy + (t.y - d.fy) * p)
    }

    /** The dragged bead's centre goes to [c], screen px: only the stand-in's layer moves. */
    private fun placeDrag(c: Offset) {
        if (drag == null) return
        dragAt.value = c
    }

    /**
     * The stand-in takes over: once it has drawn, the bead's windows stop
     * drawing, in one frame where Android allows it. Until then both draw, the
     * stand-in under the bead, so the bead never vanishes for a frame.
     */
    private fun standIn(still: () -> Boolean) {
        val v = targets ?: run { blank.value = true; return }
        // A hand-back (or show, or remove) since: this one is stale and must not blank the bead again.
        val gen = standInGen
        v.viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
            private var done = false
            override fun onDraw() {
                if (done) return
                done = true
                v.post {
                    v.viewTreeObserver.takeIf { it.isAlive }?.removeOnDrawListener(this)
                    v.postOnAnimation { if (gen == standInGen && still()) together({ blank.value = true }) }
                }
            }
        })
        v.invalidate()
    }

    /** Counts hand-backs: a stand-in started before the latest one never blanks the bead. */
    private var standInGen = 0

    /**
     * The gesture is over and the bead's windows are where the bead now rests:
     * they draw again and the stand-in lets go in the same frame, then it hides.
     */
    private fun handBack() {
        if (drag != null) return
        standInGen++
        if (Build.VERSION.SDK_INT >= 34) {
            // One frame, synced: the bead's windows have kept their drawing recorded while
            // blank (at opacity 0), so their first real frame is cheap and lands in the same
            // transaction as the stand-in letting go. Drawn by both meanwhile, the clear
            // glass over other apps showed twice as dark for a few frames.
            together({
                blank.value = false
                pushing.value = false
                dragLook.value = null
            }, withTargets = true)
            afterShown(beadViews() + listOfNotNull(targets).filter { it.isShown }, SHOWN_WAIT_MS) {
                if (drag != null || pushing.value) return@afterShown
                proxyHeld = false
                blank.value = false
                visibility()
            }
            return
        }
        // Before Android 14 nothing syncs the windows: two steps. The bead's windows draw
        // again first, over the stand-in drawing the same bead in the same place; it lets
        // go two frames on, so the bead never blinks out.
        together({ blank.value = false })
        // Not a fixed wait: a bead window's first real frame can take 60 ms or more.
        afterShown(beadViews(), SHOWN_WAIT_MS) {
            if (drag != null) return@afterShown
            together({
                pushing.value = false
                dragLook.value = null
            }, withTargets = true)
            main.postDelayed({
                if (drag != null || pushing.value) return@postDelayed
                proxyHeld = false
                blank.value = false
                visibility()
            }, TWO_FRAMES_MS)
        }
    }

    private fun beadViews(): List<View> =
        (listOfNotNull(glow?.view) + solids.values.map { it.view }).filter { it.isAttachedToWindow && it.isShown }

    /** [then] once each of [views] has drawn and handed that frame to the screen, or after [timeoutMs]. */
    private fun afterShown(views: List<View>, timeoutMs: Long, then: () -> Unit) {
        var left = views.size
        var fired = false
        val fire = { if (!fired) { fired = true; then() } }
        if (left == 0) {
            main.post(fire)
            return
        }
        main.postDelayed(fire, timeoutMs)
        views.forEach { v ->
            v.viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
                private var done = false
                override fun onDraw() {
                    if (done) return
                    done = true
                    val step = { left -= 1; if (left == 0) v.postOnAnimation(fire) }
                    v.viewTreeObserver.registerFrameCommitCallback(step)
                    v.post { v.viewTreeObserver.takeIf { it.isAlive }?.removeOnDrawListener(this) }
                }
            })
            v.invalidate()
        }
    }

    private fun endDrag(vx: Float, vy: Float, cancelled: Boolean) {
        val d = drag ?: return
        val s = scene.value ?: return finishDrag(null, null)
        if (d.landing != null) return
        when {
            // Android took the touch: back to where it was, unchanged.
            cancelled -> {
                dragLook.value = dragLook.value?.copy(targets = false, active = -1, released = true)
                land(d, d.home, Offset.Zero) { finishDrag(null, null) }
            }
            d.active >= 0 -> {
                // Dropped on a target: it springs back to its edge as night, never gone.
                d.tucked = true
                send(BeadCommand.Tuck(tillTomorrow = d.active == 1))
                val night = nightOf(s.frame)
                dragLook.value = dragLook.value?.copy(frame = night, targets = false, active = -1, released = true)
                land(d, restCenter(s.edge, s.height, night), Offset.Zero) {
                    d.landed = true
                    // Waits for the night frame, so the bead doesn't flash its old sky.
                    main.postDelayed(waited, WAIT_MS)
                }
            }
            else -> {
                // Springs to the nearest edge at the finger's height, with the fling's speed, and remembers it.
                val edge = if (d.fx + vx * .12f < screenW / 2f) BeadEdge.LEFT else BeadEdge.RIGHT
                val height = (d.fy / screenH.coerceAtLeast(1)).coerceIn(.08f, .92f)
                send(BeadCommand.Move(edge, height))
                dragLook.value = dragLook.value?.copy(targets = false, active = -1, released = true)
                // Still drawing nothing, the windows go to where it will rest while it springs there.
                restAt(edge, height)
                land(d, restCenter(edge, height, s.frame), Offset(vx.coerceIn(-6000f, 6000f), vy.coerceIn(-6000f, 6000f))) {
                    tick(d.win.view)
                    finishDrag(edge, height)
                }
            }
        }
    }

    private val waited = Runnable {
        if (drag?.landed == true) finishDrag(null, null)
        if (awayKeys != null) comeBack()
    }

    /** Settle to [to], carrying [velocity]; the lift eases back down on the way. */
    private fun land(d: Drag, to: Offset, velocity: Offset, done: () -> Unit) {
        val from = center(d)
        val still = scene.value?.still == true
        d.landing = ui.launch {
            launch { if (still) lift.snapTo(1f) else lift.animateTo(1f, MeruMotion.settle()) }
            // Settled within half a pixel: a window can't sit between pixels anyway.
            val pos = Animatable(from, Offset.VectorConverter, visibilityThreshold = Offset(.5f, .5f))
            if (!still) pos.animateTo(to, spring(.8f, 380f, Offset(.5f, .5f)), initialVelocity = velocity) { if (drag === d) placeDrag(value) }
            if (drag === d) {
                placeDrag(to)
                done()
            }
        }
    }

    /** The drag is over: the bead's windows, at its new place, draw again as the stand-in lets go. */
    private fun finishDrag(edge: BeadEdge?, height: Float?) {
        val d = drag ?: return
        val a = app ?: return
        drag = null
        // The finger is gone: the stand-in stops taking touches for the rest of the hand-back.
        visibility()
        main.removeCallbacks(waited)
        if (d.landing?.isActive == true) d.landing?.cancel()
        dragLook.value = dragLook.value?.copy(targets = false, active = -1, released = true)
        restAt(edge, height)
        outAgain()
        ui.launch { pull.snapTo(0f) }
        scene.value?.let {
            restartClock(it, force = true)
            accessibility(it)
        }
        // The stand-in shows it resting until Android has the windows on screen there.
        val wait = (movedAt + SETTLE_MS + TWO_FRAMES_MS - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0L)
        main.postDelayed({ handBack() }, wait)
    }

    /** When the bead's windows last moved for a drag. */
    private var movedAt = 0L

    /** The bead rests at [edge] and [height] from now: its windows, drawing nothing, go there. */
    private fun restAt(edge: BeadEdge?, height: Float?) {
        val a = app ?: return
        val s = scene.value ?: return
        val next = s.copy(edge = edge ?: s.edge, height = height ?: s.height)
        if (next == s) return
        if (next.edge != s.edge) forgetPlaces()
        scene.value = next
        measure(a)
        placeAll()
        syncSolids()
        movedAt = android.os.SystemClock.uptimeMillis()
    }

    // ── Push into the edge ──────────────────────────────────────────────

    /** Dev app: push the bead this far into the edge (dp), as a finger would; null lets go. */
    fun debugPush(dp: Float?) {
        val a = app ?: return
        if (dp == null) letGoOfPush(0f) else pushTo(px(a, dp * scale()))
    }

    private fun pushTo(dx: Float) {
        val a = app ?: return
        if (awayKeys != null || drag != null) return
        val wasPushing = fingerPush
        fingerPush = true
        if (!pushing.value) {
            pushing.value = true
            proxyHeld = true
            visibility()
            standIn { pushing.value && drag == null }
            frameRate()
        } else if (!wasPushing) {
            // Pushed again while it eased back: the finger's on it, so it takes touches again.
            visibility()
        }
        // Into the edge it follows; the other way it gives only a little.
        pushShift.floatValue = if (dx >= 0f) dx else maxOf(dx * .3f, -px(a, 16f))
    }

    /** A finger is pushing the bead into the edge right now. */
    private var fingerPush = false

    private fun letGoOfPush(vx: Float) {
        fingerPush = false
        visibility()
        outAgain()
        val a = app ?: return
        val s = scene.value ?: return
        val keys = s.frame.pill?.keys
        val from = pushShift.floatValue
        val goes = keys != null && pushable(s.frame) && (from >= px(a, PUSH_GOES * scale()) || vx >= px(a, PUSH_FLING))
        ui.launch {
            shiftAnim.snapTo(from)
            frameRate()
            if (goes) {
                // Exit, 180 ms, never a spring: right off the screen.
                val far = (parts[BeadPart.PILL]?.width ?: px(a, 320f).roundToInt()) + px(a, 120f * scale())
                if (!s.still) shiftAnim.animateTo(far, MeruMotion.exit()) { pushShift.floatValue = value }
                frameRate()
                awayKeys = keys
                pushing.value = false
                proxyHeld = false
                blank.value = false
                pushShift.floatValue = 0f
                visibility()
                send(BeadCommand.Later(keys!!))
                main.postDelayed(waited, WAIT_MS)
            } else {
                if (!s.still) shiftAnim.animateTo(0f, MeruMotion.settle()) { pushShift.floatValue = value }
                frameRate()
                pushShift.floatValue = 0f
                handBack()
            }
        }
    }

    /** Back out of the edge once the pushed bloom has gone. */
    private fun comeBack() {
        awayKeys = null
        main.removeCallbacks(waited)
        shift = 0f
        placeAll()
        app?.let { slideIn(it) }
        visibility()
        if (!hidden) glow?.armShown()
    }

    // ── Coming and going (0.4): the bead slides along its edge, it never pops ──

    /** Far enough off the edge that nothing of the bead, its lotus or its pill shows, px. */
    private fun offEdge(a: Context): Float =
        (parts[BeadPart.PILL]?.width ?: 0).toFloat() + px(a, 96f * scale())

    /**
     * Out of the edge, 240 ms ease-out: Meru turned on, the bead allowed again,
     * or back after Later. The stand-in draws it moving; the bead's own windows
     * draw nothing until it rests, then take over in the same frame.
     */
    private fun slideIn(a: Context) {
        val s = scene.value ?: return
        if (hidden || cardOpen || s.still || drag != null || targets == null) return
        val far = offEdge(a)
        pushShift.floatValue = far
        blank.value = true
        pushing.value = true
        proxyHeld = true
        visibility()
        // The stand-in's first frame takes a while (a new window, the whole scene):
        // started before it, most of the slide ran unseen and the bead seemed to pop.
        afterShown(listOfNotNull(targets), SHOWN_WAIT_MS) {
            if (drag != null) return@afterShown
            if (!pushing.value) {
                // Taken over meanwhile: just let the bead's windows draw.
                handBack()
                return@afterShown
            }
            ui.launch {
                shiftAnim.snapTo(far)
                // The high rate from the slide's first frame, not from its second.
                sliding = true
                frameRate()
                try {
                    shiftAnim.animateTo(0f, MeruMotion.arrive()) { pushShift.floatValue = value }
                } finally {
                    sliding = false
                }
                pushShift.floatValue = 0f
                frameRate()
                handBack()
            }
        }
    }

    /**
     * Into the edge, 180 ms ease-in, then every window goes: Meru or the bead
     * turned off. Hidden, still (Remove animations) or mid-gesture: gone at once.
     */
    suspend fun leave() {
        // Already on its way out (Meru off and the refresh after it both put it away).
        leaving?.let { it.join(); return }
        val a = app
        val s = scene.value
        if (a == null || s == null || glow == null || targets == null || hidden || cardOpen || s.still || drag != null || awayKeys != null) {
            remove()
            return
        }
        val job = ui.launch {
            if (!pushing.value) {
                pushing.value = true
                proxyHeld = true
                visibility()
                standIn { pushing.value && drag == null }
            }
            // Wait for the stand-in to take over, or the bead shows twice for a frame.
            sliding = true
            frameRate()
            try {
                withTimeoutOrNull(150L) { snapshotFlow { blank.value }.first { it } }
                shiftAnim.snapTo(pushShift.floatValue)
                shiftAnim.animateTo(offEdge(a), MeruMotion.exit()) { pushShift.floatValue = value }
            } finally {
                sliding = false
                frameRate()
            }
        }
        leaving = job
        job.join()
        // show() took it back mid-slide.
        if (leaving !== job) return
        leaving = null
        remove()
    }

    private var leaving: Job? = null

    // ── One clock for every window ──────────────────────────────────────

    /**
     * A new scene's clock starts on the frame after the one that builds it:
     * that frame can take 150 ms (every window composes the new scene), and a
     * clock running through it skipped the pill's grow (slice 6).
     */
    private var holdFrames = 0
    /** When the clock began waiting for a moved window to land, ns; -1 when it isn't. */
    private var landingSince = -1L

    /** The scene's moves end this far into its clock, ms; null: they repeat. */
    private var momentEnd: Float? = null

    /** The scene's clock is running; past its last move it rests while the sheen turns on alone. */
    private var momentRunning = false
    private var sheenRunning = false
    private var sheenBase = 0f
    private var sheenStart = -1L

    private val tick = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!clockRunning) return
            if (sheenRunning) {
                if (sheenStart < 0) sheenStart = frameTimeNanos
                sheen.floatValue = sheenBase + (frameTimeNanos - sheenStart) / 1_000_000f
            }
            if (momentRunning) {
                // A part's window still on its way to where the part now is (a bloom unparks the
                // lotus and the tail, ~65 ms): the moves wait for it, so the lotus opens from
                // closed rather than popping in half open. Never longer than LAND_WAIT_MS.
                val landing = clockStart < 0 && solids.values.any { it.pending != null && parts[it.part] != null }
                if (landing && landingSince < 0) landingSince = frameTimeNanos
                val waitLanding = landing && frameTimeNanos - landingSince < LAND_WAIT_MS * 1_000_000L
                if (holdFrames > 0 || waitLanding) {
                    if (holdFrames > 0) holdFrames--
                    clockStart = -1L
                } else {
                    landingSince = -1L
                    if (clockStart < 0) clockStart = frameTimeNanos
                    clock.floatValue = clockBase + (frameTimeNanos - clockStart) / 1_000_000f
                    // This frame draws the last move's end: then the scene rests.
                    val end = momentEnd
                    if (end != null && clock.floatValue >= end) {
                        momentRunning = false
                        frameRate()
                    }
                }
            }
            Snapshot.sendApplyNotifications()
            if (momentRunning || sheenRunning) Choreographer.getInstance().postFrameCallback(this) else clockRunning = false
        }
    }

    /**
     * Restarts at 0 when the scene changes as BeadScene's own clock would; runs
     * only while something moves. The sheen keeps its own time, so it turns on
     * through a change of scene without jumping back.
     */
    private fun restartClock(screen: BeadScreen, force: Boolean = false) {
        val f = shownFrame(screen)
        val key = beadSceneKey(f, moment.value, shy = false, still = screen.still)
        val fresh = key != clockKey
        if (fresh) {
            clockKey = key
            clockBase = 0f
            clock.floatValue = 0f
            clockStart = -1L
            holdFrames = 1
            // The bloom's scene keeps its timeline; any other scene starts the pill at 0.
            if (moment.value == BeadMoment.BLOOM && bloomKey == null) bloomKey = key
            else if (key != bloomKey) bloomedPill.value = null
            momentEnd = beadMomentMs(f, moment.value, pillDelay(screen))
        }
        val run = beadMoves(f, screen.still, shy = false) && !hidden && !cardOpen && drag == null
        val moves = run && momentEnd.let { it == null || clock.floatValue < it }
        if (!force && !fresh && run == sheenRunning && moves == momentRunning) return
        if (!run) {
            stopClock()
            return
        }
        if (moves && !momentRunning) {
            clockBase = clock.floatValue
            clockStart = -1L
        }
        if (!sheenRunning) {
            sheenBase = sheen.floatValue
            sheenStart = -1L
        }
        momentRunning = moves
        sheenRunning = true
        frameRate()
        if (!clockRunning) {
            clockRunning = true
            Choreographer.getInstance().postFrameCallback(tick)
        }
    }

    private fun stopClock() {
        clockRunning = false
        momentRunning = false
        sheenRunning = false
        frameRate()
        Choreographer.getInstance().removeFrameCallback(tick)
    }

    // ── Frame rate ──────────────────────────────────────────────────────

    private var high = false

    /** The bead is sliding in or out of its edge (slideIn, leave). */
    private var sliding = false

    /**
     * Android 15 and up: small views that move get the screen's normal rate
     * (60 Hz on a 120 Hz phone), which made every spring and drag look
     * stepped next to the rest of the phone. While something springs, drags
     * or is pushed, the bead asks for the high rate; the slow sheen alone
     * leaves it to Android.
     */
    private fun frameRate(force: Boolean = false) {
        if (Build.VERSION.SDK_INT < 35) return
        val want = momentRunning || drag != null || shiftAnim.isRunning || sliding
        if (want == high && !force) return
        high = want
        val rate = if (want) View.REQUESTED_FRAME_RATE_CATEGORY_HIGH else View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
        val views = listOfNotNull(glow?.view, targets) + solids.values.map { it.view }
        views.forEach { v ->
            v.requestedFrameRate = rate
            (v as? android.view.ViewGroup)?.let { g -> for (i in 0 until g.childCount) g.getChildAt(i).requestedFrameRate = rate }
        }
    }

    // ── The scene in one window ─────────────────────────────────────────

    private class Win(val part: BeadPart, val view: ComposeView, val rel: androidx.compose.runtime.MutableState<IntRect>, val glow: Boolean) {
        var params: WindowManager.LayoutParams? = null
        /** The pill's own buttons, in this window's pixels. */
        val buttons = HashMap<com.chiraglabs.meru.meru.MeruButton, androidx.compose.ui.geometry.Rect>()
        /** The part's rectangle this window draws, from the anchor; null: it draws nothing. */
        val draws = mutableStateOf<IntRect?>(null)
        /** Moved or resized for its part, not yet drawn there: it takes over once it has. */
        var pending: IntRect? = null
        val inUse: Boolean get() = draws.value != null

        /** [then] runs once this window has drawn at [w] by [h] px and that frame is on screen. */
        fun afterDrawnAt(w: Int, h: Int, then: () -> Unit) {
            val v = view
            v.viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
                private var done = false
                override fun onDraw() {
                    if (done || v.width != w || v.height != h) return
                    done = true
                    v.post {
                        v.viewTreeObserver.takeIf { it.isAlive }?.removeOnDrawListener(this)
                        v.postOnAnimation(then)
                    }
                }
            })
            v.invalidate()
        }
        var scene: LayoutCoordinates? = null
        private var waiting = false

        /** Calls onShown after the next frame reaches the screen. */
        fun armShown() {
            if (waiting) return
            waiting = true
            view.viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
                override fun onDraw() {
                    if (!waiting) return
                    waiting = false
                    // The frame lands on the next vsync; Android counts the window as seen after it (slice 0: 142 ms).
                    view.post {
                        view.viewTreeObserver.takeIf { it.isAlive }?.removeOnDrawListener(this)
                        view.postOnAnimation { if (view.isShown) onShown?.invoke() }
                    }
                }
            })
            view.invalidate()
        }
    }

    /** Raises the glow's opacity by 1/alpha; null when the window is fully opaque anyway (before Android 12). */
    private val boost: Paint? by lazy {
        val k = 1f / glowAlpha()
        if (k <= 1.001f) null else Paint().apply {
            colorFilter = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, k, 0f)))
        }
    }

    /**
     * Reports each part's place from the glow window, relative to the anchor.
     * The anchor is read at each report: a part keeps the sink it first had,
     * so the sink must follow the edge itself.
     */
    private fun sinkFor(win: Win, top: Int) = BeadPartSink { part, at ->
        if (at == null) {
            if (parts.remove(part) != null) win.view.post { syncSolids() }
            return@BeadPartSink
        }
        val box = win.scene ?: return@BeadPartSink
        if (!box.isAttached || !at.isAttached) return@BeadPartSink
        val r = box.localBoundingBoxOf(at, clipBounds = false)
        val ax = if (left()) 0 else screenW
        val rel = IntRect(floor(r.left).toInt() - ax, floor(r.top).toInt() - top, ceil(r.right).toInt() - ax, ceil(r.bottom).toInt() - top)
        if (parts[part] != rel) {
            parts[part] = rel
            win.view.post { syncSolids() }
        }
    }

    /**
     * A window's view of a clock: while [open] says it draws nothing that moves,
     * it holds its last value without reading the clock, so the window doesn't
     * redraw every frame for nothing.
     */
    private class Gated(private val src: State<Float>, initial: Float = 0f, private val open: () -> Boolean) : State<Float> {
        private var last = initial
        override val value: Float get() = if (open()) src.value.also { last = it } else last
    }

    /** The glow's boosted layer: round every part with room for its glow, in the glow window's px. */
    private fun glowBounds(ax: Float, ay: Float, w: Float, h: Float): Rect {
        val a = app
        if (a == null || parts.isEmpty()) return Rect(0f, 0f, w, h)
        val spill = px(a, GLOW_SPILL * scale())
        var l = Float.MAX_VALUE
        var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE
        var b = -Float.MAX_VALUE
        parts.values.forEach { p ->
            l = minOf(l, ax + p.left - spill); t = minOf(t, ay + p.top - spill)
            r = maxOf(r, ax + p.right + spill); b = maxOf(b, ay + p.bottom + spill)
        }
        return Rect(maxOf(0f, l), maxOf(0f, t), minOf(w, r), minOf(h, b))
    }

    @Composable
    private fun WindowScene(win: Win) {
        val screen = scene.value ?: return
        val a = app ?: return
        val s = screen.size.scale
        // A parked window keeps its scene built (it draws nothing): built only once given a
        // part, its first frame took ~60 ms, so at a bloom the lotus and the tail came late.
        val left = screen.edge == BeadEdge.LEFT
        val sw = screenW.coerceAtLeast(1)
        val top = px(a, SCENE_TOP * s).roundToInt()
        val sh = px(a, SCENE_H * s).roundToInt()
        val ax = if (left) 0 else sw
        val sink = if (win.glow) remember(win, top) { sinkFor(win, top) } else null
        // A window reads the clocks only while it draws a part: a parked one stays still.
        val moving = remember(win) { Gated(clock) { win.glow || win.draws.value != null } }
        // Only the window with the bead itself in it (or the running pill's) turns the sheen.
        val turning = remember(win) { Gated(sheen) { !win.glow && win.draws.value != null && (win.part == BeadPart.ORB || win.part == BeadPart.PILL) } }
        // What another window shows rests at its end here (it is cut out of this window anyway).
        val movers: (BeadMover) -> State<Float> = remember(win) {
            val rests = Gated(clock, initial = 1e7f) { false }
            val pick: (BeadMover) -> State<Float> = { m ->
                val shows = if (win.glow) m != BeadMover.ORB_INSIDE else when (m) {
                    BeadMover.ORB, BeadMover.ORB_INSIDE -> win.part == BeadPart.ORB
                    // The bead and the pill win over the lotus where they overlap, so they draw it moving too.
                    BeadMover.LOTUS -> win.part == BeadPart.LOTUS || win.part == BeadPart.ORB || win.part == BeadPart.PILL
                    BeadMover.PILL -> win.part == BeadPart.PILL
                    BeadMover.TAIL -> win.part == BeadPart.TAIL
                    BeadMover.CHIP -> win.part == BeadPart.CHIP
                }
                if (shows) moving else rests
            }
            pick
        }
        Box(
            Modifier.fillMaxSize().clearAndSetSemantics { }.drawWithContent {
                // The stand-in draws the bead while a gesture is on. This window keeps its drawing
                // recorded at opacity 0 meanwhile, so the frame it draws again in is cheap.
                if (blank.value) {
                    drawIntoCanvas { c ->
                        c.saveLayer(Rect(0f, 0f, size.width, size.height), androidx.compose.ui.graphics.Paint().apply { alpha = 0f })
                        drawContent()
                        c.restore()
                    }
                    return@drawWithContent
                }
                // The scene this window composes now: the pill's has no bead part, whatever the
                // glow window (another composition) has told the others yet.
                val now = scene.value
                val noOrb = now != null && drawsPillScene(shownFrame(now), moment.value)
                if (noOrb && !win.glow && win.part == BeadPart.ORB) return@drawWithContent
                val r = win.rel.value
                // The anchor in this window: the edge side of the window is r.left or r.right from it.
                val anchorX = if (left) -r.left.toFloat() else size.width - r.right
                val anchorY = -r.top.toFloat()
                // Leave out what the solid windows draw: all of them from the glow, the earlier ones
                // from a solid. Only parts the scene still has: a window left with a part's old
                // rectangle draws its stale frame there, and cutting it out shows only that.
                val cut = Path()
                val live = placed.entries.filter { parts.containsKey(it.key) && !(noOrb && it.key == BeadPart.ORB) }
                val others = if (win.glow) live else live.filter { priority.indexOf(it.key) < priority.indexOf(win.part) }
                others.forEach { (_, p) -> cut.addRect(Rect(anchorX + p.left, anchorY + p.top, anchorX + p.right, anchorY + p.bottom)) }
                // A solid window draws only its part's rectangle, and nothing while it waits to take over.
                val own = if (win.glow) null else (win.draws.value ?: return@drawWithContent)
                drawIntoCanvas { c ->
                    c.save()
                    if (own != null) c.clipRect(Rect(anchorX + own.left, anchorY + own.top, anchorX + own.right, anchorY + own.bottom))
                    if (!cut.isEmpty) c.clipPath(cut, ClipOp.Difference)
                    val layer = if (win.glow) boost else null
                    // Only round the parts: a layer the window's full size cost 4 ms a frame on the phone.
                    if (layer != null) c.saveLayer(glowBounds(anchorX, anchorY, size.width, size.height), layer)
                    drawContent()
                    if (layer != null) c.restore()
                    c.restore()
                }
            },
        ) {
            val buttonSink = remember(win) {
                PillButtonSink { b, at ->
                    if (at == null || !at.isAttached) win.buttons.remove(b) else win.buttons[b] = at.boundsInWindow()
                }
            }
            CompositionLocalProvider(
                LocalBeadLayers provides if (win.glow) BeadLayers.GLOW else BeadLayers.ALL,
                com.chiraglabs.meru.ui.meru.glass.LocalGlassHidden provides win.glow,
                LocalBeadSheen provides turning,
                LocalBeadMovers provides movers,
                LocalBeadParts provides sink,
                LocalPillButtons provides buttonSink,
            ) {
                BeadScene(
                    shownFrame(screen), screen.look, screen.dark,
                    Modifier
                        .layout { m, c ->
                            val p = m.measure(Constraints.fixed(sw, sh))
                            layout(c.maxWidth, c.maxHeight) {
                                val r = win.rel.value
                                val anchorX = if (left) -r.left else c.maxWidth - r.right
                                p.place(anchorX - ax, -r.top - top)
                            }
                        }
                        .onPlaced { win.scene = it },
                    size = screen.size,
                    still = screen.still,
                    centerY = (SCENE_TOP * s).dp,
                    moment = moment.value,
                    sharedClock = moving,
                    left = left,
                    pillDelayMs = pillDelay(screen),
                    chip = heldChip.value,
                )
            }
        }
    }

    /** The full-screen guides and targets, while a drag is on. */
    @Composable
    private fun TargetsScene(view: View) {
        val screen = scene.value ?: return
        val a = app ?: return
        Box(Modifier.fillMaxSize().onGloballyPositioned { view.getLocationOnScreen(proxyAt) }) {
            // Built while hidden too (as the targets below): composed only once a slide or push
            // began, its first frame took a while and the slide started late or stepped.
            PushedScene(screen, a)
            // Built while hidden too, so a drag shows at once: only layout and drawing are left then.
            val dl = dragLook.value
            val active = dl?.active ?: -1
            val pulse = key(active) { rememberMeruClock(running = active >= 0 && !screen.still) }
            TuckTargets(screen.dark, screen.still, guides = dl != null && !dl.released, targets = dl?.targets == true, active = active, clock = { pulse.value }) { i, c ->
                val at = IntArray(2)
                view.getLocationOnScreen(at)
                targetCenters[i] = Offset(c.x + at[0], c.y + at[1])
            }
            // The bead under the finger: its layer follows the finger, no window moves.
            Box(
                Modifier.size((DRAG_BOX * screen.size.scale).dp).graphicsLayer {
                    alpha = if (dragLook.value != null) 1f else 0f
                    val c = dragAt.value
                    translationX = c.x - proxyAt[0] - size.width / 2f
                    translationY = c.y - proxyAt[1] - size.height / 2f
                },
            ) {
                DragBead(
                    dl?.frame ?: screen.frame, screen.look, screen.dark, screen.size,
                    lift = { lift.value },
                    stretch = { if (active >= 0 && !screen.still) pulse.value else null },
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
        }
    }

    /** The whole scene as it rests, pushed into the edge by its layer while you push it. */
    @Composable
    private fun PushedScene(screen: BeadScreen, a: Context) {
        val s = screen.size.scale
        val left = screen.edge == BeadEdge.LEFT
        val sw = screenW.coerceAtLeast(1)
        val top = px(a, SCENE_TOP * s).roundToInt()
        val sh = px(a, SCENE_H * s).roundToInt()
        CompositionLocalProvider(LocalBeadSheen provides sheen) {
            BeadScene(
                shownFrame(screen), screen.look, screen.dark,
                Modifier
                    .layout { m, c ->
                        val p = m.measure(Constraints.fixed(sw, sh))
                        layout(c.maxWidth, c.maxHeight) { p.place(-proxyAt[0], anchorY - top - proxyAt[1]) }
                    }
                    .graphicsLayer { translationX = if (left) -pushShift.floatValue else pushShift.floatValue }
                    .drawWithContent { if (pushing.value) drawContent() },
                size = screen.size,
                still = screen.still,
                centerY = (SCENE_TOP * s).dp,
                moment = moment.value,
                sharedClock = clock,
                left = left,
                pillDelayMs = pillDelay(screen),
                chip = heldChip.value,
            )
        }
    }

    private fun ComposeView.prepare(o: OverlayOwner) {
        setViewTreeLifecycleOwner(o)
        setViewTreeSavedStateRegistryOwner(o)
    }
}

/** Whether the stand-in takes touches: only while it shows and a finger drags or pushes the bead. */
internal fun standInTakesTouch(shows: Boolean, dragging: Boolean, pushing: Boolean): Boolean = shows && (dragging || pushing)

/**
 * The scene the bead's windows compose is the pill's (BeadScene's PillScene, which
 * has no bead part of its own): a pill out, blooming or folding, not Kept, not shy.
 */
internal fun drawsPillScene(frame: BeadFrame, moment: BeadMoment): Boolean {
    val p = frame.pill ?: return false
    if (frame.shy) return false
    if (p.kind == com.chiraglabs.meru.meru.PillKind.KEPT || p.kind == com.chiraglabs.meru.meru.PillKind.ALL_KEPT) return false
    return moment == BeadMoment.PILL || moment == BeadMoment.FOLD || (moment == BeadMoment.BLOOM && pillShows(frame))
}

/** A lifecycle for windows with no activity behind them. */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    fun start() {
        saved.performRestore(null as Bundle?)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun stop() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}
