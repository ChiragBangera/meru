package com.chiraglabs.meru.live

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/**
 * The mic: tap for hands-free (tap again to mute), or press and hold to talk and let go for
 * Meru to answer. Holding needs no setup of its own: the first hold starts the session.
 */
@Composable
internal fun HoldMic(call: LiveCall, talk: () -> Unit) {
    val context = LocalContext.current
    var held by remember { mutableStateOf(false) }
    val side by animateDpAsState(if (held) 106.dp else 96.dp, label = "mic")
    val mute = call.muted && !call.holdMode
    val waiting = call.holdMode && !held
    fun ready() = call.active || (call.configured &&
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    val tap = {
        LiveHaptics.tap(context, strong = true)
        if (call.active) call.toggleMute() else talk()
    }
    Box(
        Modifier.size(side).clip(CircleShape)
            .background(if (mute) White else if (waiting) Gold.copy(alpha = .62f) else Gold)
            .semantics {
                role = Role.Button
                contentDescription = when {
                    !call.active -> "Start talking. Hold to talk while holding."
                    mute -> "Unmute"
                    call.holdMode -> "Hold to talk"
                    else -> "Mute"
                }
                onClick { tap(); true }
            }
            .pointerInput(call) {
                awaitEachGesture {
                    awaitFirstDown()
                    // 0: still down after a moment (a hold), 1: let go (a tap), 2: slid away.
                    var outcome = 0
                    withTimeoutOrNull(280) { outcome = if (waitForUpOrCancellation() != null) 1 else 2 }
                    when (outcome) {
                        1 -> tap()
                        0 -> {
                            LiveHaptics.tap(context, strong = true)
                            if (!ready()) { talk(); return@awaitEachGesture }
                            held = true
                            call.holdStart()
                            do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed })
                            held = false
                            call.holdEnd()
                            LiveHaptics.tap(context, strong = false)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (mute) LiveIcons.MicOff else LiveIcons.Mic, null, tint = Ink, modifier = Modifier.size(42.dp))
    }
}
