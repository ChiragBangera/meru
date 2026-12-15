package com.chiraglabs.meru.ui.meru

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import com.chiraglabs.meru.meru.BeadEdge
import com.chiraglabs.meru.meru.BeadFrame
import com.chiraglabs.meru.meru.BeadPose
import com.chiraglabs.meru.meru.MeruButton
import com.chiraglabs.meru.meru.PillKind
import kotlin.math.abs

/*
 * Touch on the bead (0.3 plan, Bead board: "Every gesture"). The windows only
 * recognise the gesture and move; what it does goes out as a BeadCommand, to
 * MeruActions like the card's buttons.
 */

/** What a gesture on the bead asks for. */
sealed interface BeadCommand {
    /** The day card, with [keys] on top (slice 5); until then, the app. */
    data class Open(val keys: List<String> = emptyList()) : BeadCommand

    /** The bloom's first action (Start, Done, +1), or hold for +1. */
    data class Act(val button: MeruButton) : BeadCommand

    /** A bloom pushed into the edge: the same items come back in 15 min, once. */
    data class Later(val keys: List<String>) : BeadCommand

    /** Parked on [edge], at [height] of the screen (null: where it was). */
    data class Move(val edge: BeadEdge, val height: Float? = null) : BeadCommand

    /** Dropped on a tuck target: an hour, or till Waking up tomorrow. */
    data class Tuck(val tillTomorrow: Boolean) : BeadCommand

    /** A tap on a crescent you tucked: wake it early. */
    data object Wake : BeadCommand
}

/** One TalkBack action: what it says, and what it does. */
data class BeadA11y(val label: String, val command: BeadCommand)

/** The bead's TalkBack actions: its click, its long click (hold), and the rest. */
data class BeadA11yActions(val click: BeadA11y, val longClick: BeadA11y?, val more: List<BeadA11y>)

private val pushKinds = setOf(PillKind.NOW, PillKind.BUNDLE, PillKind.CHAIN, PillKind.LAST_CALL, PillKind.PACE, PillKind.FIRM)

/** A bloom's pill is out and can be pushed into the edge for Later. */
fun pushable(frame: BeadFrame): Boolean {
    val p = frame.pill ?: return false
    return p.kind in pushKinds && p.keys.isNotEmpty()
}

/** The pill scene is showing (its words and go button), not the gold chip or All kept. */
fun pillShows(frame: BeadFrame): Boolean {
    val p = frame.pill ?: return false
    return p.kind != PillKind.KEPT && p.kind != PillKind.ALL_KEPT
}

/** A tap on the crescent wakes it only when you tucked it; quiet hours and Do Not Disturb keep their night. */
fun tapWakes(frame: BeadFrame): Boolean = frame.tuckedByYou && frame.pose == BeadPose.NIGHT

/** Every gesture as a TalkBack action (Bead board's last column), for the bead's current [frame]. */
fun beadA11y(frame: BeadFrame, edge: BeadEdge): BeadA11yActions {
    val click = if (tapWakes(frame)) BeadA11y("Wake the bead", BeadCommand.Wake) else BeadA11y("Open today", BeadCommand.Open(frame.pill?.keys.orEmpty()))
    val hold = frame.hold?.let { BeadA11y(it.say ?: it.label, BeadCommand.Act(it)) }
    val more = buildList {
        val first = frame.pill?.action?.takeIf { pillShows(frame) }
        // A pace bloom's +1 is the same as holding: say it once.
        val sameAsHold = first != null && first.action == frame.hold?.action && first.key == frame.hold?.key
        if (first != null && !sameAsHold) {
            add(BeadA11y(first.say ?: first.label, BeadCommand.Act(first)))
        }
        // The pill's own buttons: "Undo kept Meditate".
        if (pillShows(frame)) frame.pill?.more?.forEach { b -> add(BeadA11y(b.say ?: b.label, BeadCommand.Act(b))) }
        if (pushable(frame)) add(BeadA11y("Later", BeadCommand.Later(frame.pill!!.keys)))
        add(if (edge == BeadEdge.RIGHT) BeadA11y("Move to the left edge", BeadCommand.Move(BeadEdge.LEFT)) else BeadA11y("Move to the right edge", BeadCommand.Move(BeadEdge.RIGHT)))
        add(BeadA11y("Tuck for 1 hour", BeadCommand.Tuck(tillTomorrow = false)))
        add(BeadA11y("Tuck till tomorrow", BeadCommand.Tuck(tillTomorrow = true)))
        if (frame.tuckedByYou && click.command != BeadCommand.Wake) add(BeadA11y("Wake the bead", BeadCommand.Wake))
    }
    return BeadA11yActions(click, hold, more)
}

/**
 * Turns one window's touches into the bead's gestures. A tap, a hold, a drag
 * (follows the finger, in screen pixels), or a push into the edge. Moving past
 * touch slop before the long-press timeout makes it a drag; holding still
 * past it is a hold, after which moves are ignored until the finger lifts.
 */
@SuppressLint("ClickableViewAccessibility")
internal class BeadTouch(context: Context, private val on: Gestures) : View.OnTouchListener {

    interface Gestures {
        /** At ([x], [y]) in the window. */
        fun tap(x: Float, y: Float)

        /** Held still at ([x], [y]); true when it did something (then moves are ignored). */
        fun hold(x: Float, y: Float): Boolean

        /** A drag that went ([dx], [dy]) first would push the bloom into the edge. */
        fun pushes(dx: Float, dy: Float): Boolean

        fun dragStart(rawX: Float, rawY: Float)
        fun dragMove(rawX: Float, rawY: Float)

        /** Let go, at [vx], [vy] px/s; [cancelled] when Android took the touch away. */
        fun dragEnd(vx: Float, vy: Float, cancelled: Boolean)

        /** [dx] px since the push began, + toward the edge. */
        fun pushMove(dx: Float)

        /** Let go, at [vx] px/s toward the edge. */
        fun pushEnd(vx: Float)

        /** Which way is into the edge: 1 on the right edge, -1 on the left. */
        fun outward(): Float
    }

    private enum class State { IDLE, DOWN, HELD, DRAG, PUSH }

    private val main = Handler(Looper.getMainLooper())
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val holdMs = ViewConfiguration.getLongPressTimeout().toLong()
    private var state = State.IDLE
    private var downX = 0f
    private var downY = 0f
    private var localX = 0f
    private var localY = 0f
    private var velocity: VelocityTracker? = null

    private val holdNow = Runnable {
        if (state != State.DOWN) return@Runnable
        // A hold that does nothing (no count to add to) leaves the finger free to drag.
        if (on.hold(localX, localY)) state = State.HELD
    }

    override fun onTouch(v: View, e: MotionEvent): Boolean {
        track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                state = State.DOWN
                downX = e.rawX; downY = e.rawY
                localX = e.x; localY = e.y
                main.postDelayed(holdNow, holdMs)
            }
            MotionEvent.ACTION_MOVE -> when (state) {
                State.DOWN -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > slop || abs(dy) > slop) {
                        main.removeCallbacks(holdNow)
                        if (on.pushes(dx, dy)) {
                            state = State.PUSH
                            on.pushMove(dx * on.outward())
                        } else {
                            state = State.DRAG
                            on.dragStart(downX, downY)
                            on.dragMove(e.rawX, e.rawY)
                        }
                    }
                }
                State.DRAG -> on.dragMove(e.rawX, e.rawY)
                State.PUSH -> on.pushMove((e.rawX - downX) * on.outward())
                else -> Unit
            }
            MotionEvent.ACTION_UP -> {
                main.removeCallbacks(holdNow)
                val vt = velocity
                vt?.computeCurrentVelocity(1000)
                val vx = vt?.xVelocity ?: 0f
                val vy = vt?.yVelocity ?: 0f
                when (state) {
                    State.DOWN -> on.tap(localX, localY)
                    State.DRAG -> on.dragEnd(vx, vy, cancelled = false)
                    State.PUSH -> on.pushEnd(vx * on.outward())
                    else -> Unit
                }
                reset()
            }
            MotionEvent.ACTION_CANCEL -> {
                main.removeCallbacks(holdNow)
                when (state) {
                    State.DRAG -> on.dragEnd(0f, 0f, cancelled = true)
                    State.PUSH -> on.pushEnd(0f)
                    else -> Unit
                }
                reset()
            }
        }
        return true
    }

    /** Velocity in screen pixels: the window moves under the finger, so its own coordinates would lie. */
    private fun track(e: MotionEvent) {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            velocity?.recycle()
            velocity = VelocityTracker.obtain()
        }
        val copy = MotionEvent.obtain(e)
        copy.setLocation(e.rawX, e.rawY)
        velocity?.addMovement(copy)
        copy.recycle()
    }

    private fun reset() {
        state = State.IDLE
        velocity?.recycle()
        velocity = null
    }
}
