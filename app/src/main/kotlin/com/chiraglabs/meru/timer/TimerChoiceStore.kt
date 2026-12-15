package com.chiraglabs.meru.timer

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.timerChoiceStore by preferencesDataStore(name = "timer_choices")

/**
 * Remembers the last focus-timer choice per habit (goal, open-ended, or a
 * fixed preset), so the habit card can start exactly what the user selected.
 *
 * Goal mode is not a stored number: it means "run until today's remaining
 * target is reached", recomputed from the habit's live progress.
 */
data class TimerChoice(
    val mode: Mode,
    /** Fixed length in minutes; only meaningful for [Mode.PRESET]. */
    val presetMinutes: Int? = null,
) {
    enum class Mode { GOAL, SIMPLE, PRESET }

    companion object {
        val GOAL = TimerChoice(Mode.GOAL)
        val SIMPLE = TimerChoice(Mode.SIMPLE)
    }
}

class TimerChoiceStore(private val context: Context) {

    private fun modeKey(habitId: Long) = stringPreferencesKey("mode_$habitId")
    private fun minutesKey(habitId: Long) = intPreferencesKey("minutes_$habitId")

    suspend fun choiceFor(habitId: Long): TimerChoice? {
        val prefs = context.timerChoiceStore.data.first()
        return decode(prefs, habitId)
    }

    private fun decode(
        prefs: androidx.datastore.preferences.core.Preferences,
        habitId: Long,
    ): TimerChoice? = when (prefs[modeKey(habitId)]) {
        "goal" -> TimerChoice.GOAL
        "simple" -> TimerChoice.SIMPLE
        "custom" -> TimerChoice(
            TimerChoice.Mode.PRESET,
            prefs[minutesKey(habitId)]?.takeIf { it > 0 },
        )
        // "preset" is the pre-goal-mode store value. The old UI wrote it
        // both when a user tapped Goal (snapshotting the remaining value)
        // and when they set a custom duration, so it cannot be trusted as
        // a custom choice. Migrate it to Goal — the default — instead of
        // silently flipping habits to "Custom" after an upgrade.
        "preset" -> TimerChoice.GOAL
        else -> null
    }

    suspend fun save(habitId: Long, choice: TimerChoice) {
        context.timerChoiceStore.edit {
            it[modeKey(habitId)] = when (choice.mode) {
                TimerChoice.Mode.GOAL -> "goal"
                TimerChoice.Mode.SIMPLE -> "simple"
                TimerChoice.Mode.PRESET -> "custom"
            }
            choice.presetMinutes?.let { min -> it[minutesKey(habitId)] = min }
        }
    }
}
