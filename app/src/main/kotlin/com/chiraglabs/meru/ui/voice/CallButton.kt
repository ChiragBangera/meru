package com.chiraglabs.meru.ui.voice

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.live.Voice
import com.chiraglabs.meru.ui.components.BottomButtons
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.rememberReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** The call button for a page that keeps it in its header: its [face], read where it's drawn, and what a [tap] does. */
class HeaderCall(val face: () -> CallFace, val tap: () -> Unit)

val LocalHeaderCall = staticCompositionLocalOf { HeaderCall({ CallFace.CALL }, {}) }

fun callLabel(face: CallFace) = if (face == CallFace.END) "End call" else "Talk to Meru"

internal enum class Press { TAP, HOLD, SLID_AWAY }

/** How a press that just began turns out. */
internal suspend fun AwaitPointerEventScope.pressKind(): Press {
    var kind = Press.HOLD
    withTimeoutOrNull(HOLD_MS) { kind = if (waitForUpOrCancellation() != null) Press.TAP else Press.SLID_AWAY }
    return kind
}

/** Talks until the finger lifts. Whatever takes the button away meanwhile, the microphone doesn't stay open. */
internal suspend fun AwaitPointerEventScope.talkWhileHeld(voice: Voice) {
    voice.tapFeel(strong = true)
    try {
        voice.holdStart()
        do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed })
    } finally {
        voice.holdEnd()
        voice.tapFeel()
    }
}

private const val HOLD_MS = 280L
/** A list has stopped once it hasn't moved for this long. */
private const val STILL_MS = 300L

/**
 * The mic above the New button, and the red button in its place during a call. A tap calls,
 * holding it talks until it's let go.
 * [place]: this page has it at all. [start]: calls, or goes on after a pause.
 */
@Composable
fun CallButton(voice: Voice, place: () -> Boolean, scroll: ScrollAway, start: () -> Unit, modifier: Modifier = Modifier) {
    var held by remember { mutableStateOf(false) }
    val exploring by rememberTouchExploring()
    val reduce = rememberReduceMotion()
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.steps }.collectLatest { delay(STILL_MS); scroll.stopped() }
    }
    val visible = micShown(place(), scroll.away, callFace(voice.on, voice.paused), held, exploring)
    val shown = animateFloatAsState(
        if (visible) 1f else 0f,
        if (reduce) MotionTokens.reduced() else if (visible) MotionTokens.enterTween(MotionTokens.DurationFast) else MotionTokens.exitTween(),
        label = "call.shown",
    )
    val gone by remember { derivedStateOf { shown.value == 0f } }
    if (gone && !visible) return
    Box(
        modifier.graphicsLayer {
            alpha = shown.value
            // Fading it as one picture would cut the shadow off at the button's edges.
            compositingStrategy = CompositingStrategy.ModulateAlpha
            if (!reduce) { scaleX = .8f + .2f * shown.value; scaleY = scaleX }
        },
    ) { RoundCall(voice, start) { held = it } }
}

@Composable
private fun RoundCall(voice: Voice, start: () -> Unit, onHeld: (Boolean) -> Unit) {
    val context = LocalContext.current
    val face = callFace(voice.on, voice.paused)
    val colors = MaterialTheme.colorScheme
    val call by rememberUpdatedState { voice.tapFeel(strong = true); start() }
    val holding by rememberUpdatedState(onHeld)
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) .96f else 1f, MotionTokens.press(), label = "call.press")
    // Red at once with the tap; back to ink with a short fade.
    val back by animateColorAsState(
        if (face == CallFace.END) InkSaffron.CallEnd else colors.primary,
        tween(if (face == CallFace.END) 0 else MotionTokens.DurationFast, easing = MotionTokens.EnterEasing),
        label = "call.face",
    )
    Box(
        Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .elevation(Elevation.E3, CircleShape)
            .clip(CircleShape)
            .background(back)
            .size(BottomButtons.Size)
            .semantics(mergeDescendants = true) {
                isTraversalGroup = true
                role = Role.Button
                contentDescription = callLabel(face)
                onClick { if (face == CallFace.END) voice.hangUp() else call(); true }
            }
            // Never keyed by the face: it turns red under the finger that holds it.
            .pointerInput(voice) {
                awaitEachGesture {
                    awaitFirstDown()
                    val ends = callFace(voice.on, voice.paused) == CallFace.END
                    pressed = true
                    try {
                        if (ends) {
                            if (waitForUpOrCancellation() != null) voice.hangUp()
                        } else when (pressKind()) {
                            Press.TAP -> call()
                            Press.SLID_AWAY -> Unit
                            // The first time there is a page or a question to answer first, and nothing to hold.
                            Press.HOLD -> if (!voice.ready || !micAllowed(context)) call() else try {
                                holding(true)
                                talkWhileHeld(voice)
                            } finally { holding(false) }
                        }
                    } finally { pressed = false }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (face == CallFace.END) Icon(Icons.Rounded.CallEnd, null, Modifier.size(28.dp), tint = Color.White)
        else Icon(Icons.Rounded.Mic, null, Modifier.size(24.dp), tint = colors.onPrimary)
    }
}

/** TalkBack's exploring by touch: a button that comes and goes would be lost under the finger. */
@Composable
private fun rememberTouchExploring(): State<Boolean> {
    val manager = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    val on = remember(manager) { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { on.value = it }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return on
}
