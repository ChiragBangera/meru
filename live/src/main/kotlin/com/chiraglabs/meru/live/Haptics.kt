package com.chiraglabs.meru.live

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What you feel during a session, so the phone at your ear or in a pocket still tells you
 * where things stand: your turn to answer, saved, undone, ended, failed.
 * Follows the call's state, not the screen, so it works with the screen off. Uses the
 * phone's touch-feedback setting: if the user turned haptics off, this is silent.
 */
internal class LiveHaptics(context: Context) {
    private val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator

    companion object {
        /** A button press you can feel: heavy for the mic, a firm click for the rest. */
        fun tap(context: Context, strong: Boolean) = LiveHaptics(context).play(
            if (strong) VibrationEffect.EFFECT_HEAVY_CLICK else VibrationEffect.EFFECT_CLICK)
    }

    private fun play(effect: Int) {
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return
        val e = VibrationEffect.createPredefined(effect)
        if (Build.VERSION.SDK_INT >= 33) v.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        else @Suppress("DEPRECATION") v.vibrate(e, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
    }

    private data class Moment(val chat: Conversation, val phase: Phase, val saved: Int, val undone: Int, val error: String?)

    fun follow(call: LiveCall, scope: CoroutineScope) = scope.launch {
        var last: Moment? = null
        snapshotFlow {
            val c = call.chat
            Moment(c, call.phase, c.turns.count { it.change && !it.undone }, c.turns.count { it.undone }, c.error)
        }.collect { now ->
            val was = last?.takeIf { it.chat === now.chat }
            last = now
            when {
                now.error != null && was?.error == null && (was != null || now.phase == Phase.Done) -> play(VibrationEffect.EFFECT_HEAVY_CLICK)
                was == null -> Unit
                now.undone > was.undone -> play(VibrationEffect.EFFECT_TICK)
                now.saved > was.saved -> play(VibrationEffect.EFFECT_CLICK)
                now.phase == was.phase -> Unit
                now.phase == Phase.Asking -> play(VibrationEffect.EFFECT_TICK)
                // Two short ones: it has stopped listening.
                now.phase == Phase.Paused && now.error == null -> play(VibrationEffect.EFFECT_DOUBLE_CLICK)
                was.phase == Phase.Paused -> Unit
                now.phase == Phase.Done && now.error == null -> play(VibrationEffect.EFFECT_DOUBLE_CLICK)
            }
        }
    }
}
