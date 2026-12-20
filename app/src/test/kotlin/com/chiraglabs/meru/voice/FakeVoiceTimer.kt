package com.chiraglabs.meru.voice

import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.Schedule

/** In-memory focus timer for VoiceActions tests: logs through the real Repository like the service does. */
internal class FakeVoiceTimer(private val repo: Repository, private val clock: () -> Long) : VoiceTimer {
    var running: VoiceTimerSnapshot? = null
    var startFails = false

    private fun elapsed(s: VoiceTimerSnapshot) = if (s.paused) s.elapsedMs else s.elapsedMs + (clock() - s.startedAt).coerceAtLeast(0L)

    override suspend fun current(): VoiceTimerSnapshot? = running?.let { it.copy(elapsedMs = elapsed(it)) }

    override suspend fun start(habit: HabitEntity, limitSeconds: Int?): Boolean {
        if (startFails) return false
        // Like the service: one timer at a time, and the one it replaces is logged first.
        if (running != null) stop("")
        running = VoiceTimerSnapshot(habit.id, habit.title, habit.icon, clock(), limitSeconds, false, 0L)
        return true
    }

    override suspend fun pause(): Boolean {
        val s = running ?: return false
        if (!s.paused) running = s.copy(paused = true, elapsedMs = elapsed(s))
        return true
    }

    override suspend fun resume(): Boolean {
        val s = running ?: return false
        if (s.paused) running = s.copy(paused = false, startedAt = clock() - s.elapsedMs, elapsedMs = 0L)
        return true
    }

    override suspend fun stop(note: String): VoiceTimerStop {
        val s = current() ?: return VoiceTimerStop(false)
        running = null
        val session = repo.completeTimerSession(
            habitId = s.habitId, title = s.title, icon = s.icon,
            day = Schedule.startOfDayMillis(s.startedAt), startedAt = s.startedAt, endedAt = clock(),
            elapsedMs = s.elapsedMs, note = note,
        )
        return VoiceTimerStop(true, session?.id)
    }

    override suspend fun discard(): Boolean {
        if (running == null) return true
        running = null
        return true
    }
}
