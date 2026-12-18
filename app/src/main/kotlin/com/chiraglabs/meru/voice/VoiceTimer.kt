package com.chiraglabs.meru.voice

import android.content.Context
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.timer.SessionTimerService
import com.chiraglabs.meru.timer.TimerStateHolder
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** A running focus session as voice needs it. */
data class VoiceTimerSnapshot(
    val habitId: Long,
    val title: String,
    val icon: String,
    val startedAt: Long,
    val limitSeconds: Int?,
    val paused: Boolean,
    val elapsedMs: Long,
)

data class VoiceTimerStop(val stopped: Boolean, val sessionId: Long? = null)

/** The app's focus timer, as much of it as voice controls. */
interface VoiceTimer {
    suspend fun current(): VoiceTimerSnapshot?
    suspend fun start(habit: HabitEntity, limitSeconds: Int?): Boolean
    suspend fun pause(): Boolean
    suspend fun resume(): Boolean
    /** Stops through the timer service, which logs; a null sessionId means under 5 s, discarded. */
    suspend fun stop(note: String = ""): VoiceTimerStop
    /** Stops without logging (when the user gave the minutes themselves). */
    suspend fun discard(): Boolean
}

/** Connects voice's timer actions to the real foreground [SessionTimerService]. */
internal class AppVoiceTimer(private val context: Context) : VoiceTimer {
    private fun state() = TimerStateHolder.state.value

    override suspend fun current(): VoiceTimerSnapshot? {
        val s = state() ?: return null
        return VoiceTimerSnapshot(
            habitId = s.habitId, title = s.habitTitle, icon = s.habitIcon,
            startedAt = s.sessionStartedAt, limitSeconds = s.limitSeconds,
            paused = s.paused, elapsedMs = s.elapsed(),
        )
    }

    override suspend fun start(habit: HabitEntity, limitSeconds: Int?): Boolean {
        SessionTimerService.start(context, habit.id, habit.title, habit.icon, limitSeconds)
        return withTimeoutOrNull(2_000) {
            while (true) {
                val s = state()
                if (s != null && s.habitId == habit.id) return@withTimeoutOrNull true
                delay(40)
            }
            @Suppress("UNREACHABLE_CODE") false
        } ?: false
    }

    override suspend fun pause(): Boolean = change(paused = true)
    override suspend fun resume(): Boolean = change(paused = false)

    private suspend fun change(paused: Boolean): Boolean {
        val before = state() ?: return false
        if (before.paused == paused) return true
        if (paused) SessionTimerService.pause(context) else SessionTimerService.resume(context)
        return withTimeoutOrNull(1_500) {
            while (true) {
                val s = state()
                if (s == null || s.sessionStartedAt != before.sessionStartedAt) return@withTimeoutOrNull false
                if (s.paused == paused) return@withTimeoutOrNull true
                delay(40)
            }
            @Suppress("UNREACHABLE_CODE") false
        } ?: false
    }

    override suspend fun stop(note: String): VoiceTimerStop {
        val before = state() ?: return VoiceTimerStop(false)
        val previous = TimerStateHolder.finished.value
        SessionTimerService.stop(context, note)
        return withTimeoutOrNull(4_000) {
            while (true) {
                val f = TimerStateHolder.finished.value
                if (f != null && f.sessionId != previous?.sessionId && f.startedAt == before.sessionStartedAt) {
                    return@withTimeoutOrNull VoiceTimerStop(true, f.sessionId)
                }
                val now = state()
                if (now == null || now.sessionStartedAt != before.sessionStartedAt) {
                    return@withTimeoutOrNull VoiceTimerStop(true, null)
                }
                delay(40)
            }
            @Suppress("UNREACHABLE_CODE") VoiceTimerStop(true)
        } ?: VoiceTimerStop(true)
    }

    override suspend fun discard(): Boolean {
        val before = state() ?: return true
        SessionTimerService.cancel(context)
        withTimeoutOrNull(1_500) {
            while (true) {
                val s = state()
                if (s == null || s.sessionStartedAt != before.sessionStartedAt) return@withTimeoutOrNull true
                delay(40)
            }
            @Suppress("UNREACHABLE_CODE") false
        }
        return state()?.sessionStartedAt != before.sessionStartedAt
    }
}
