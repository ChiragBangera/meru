package com.chiraglabs.meru.timer

import android.content.Context
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dailyGoalStore by preferencesDataStore(name = "daily_goal_extensions")

/**
 * Stores day-specific target minutes for timer habits.
 *
 * When a user completes their daily focus goal and wants to practice more today,
 * they can extend today's target (e.g. from 20m to 30m). This pushes the goal forward
 * for today only — the habit moves back into "Today's Practices" with the extra time
 * due, allowing the user to start and run the timer for that remaining duration.
 * When today's effort reaches the extended target, the habit moves back to "Completed Today".
 *
 * On subsequent days, the habit reverts to its standard base target.
 */
class DailyGoalStore(private val context: Context) {

    private fun targetKey(habitId: Long, day: Long) = doublePreferencesKey("target_${habitId}_$day")
    private fun legacyExtKey(habitId: Long, day: Long) = doublePreferencesKey("ext_${habitId}_$day")

    fun observeTargetsForDay(day: Long): Flow<Map<Long, Double>> {
        val targetPrefix = "target_"
        val extPrefix = "ext_"
        val suffix = "_$day"
        return context.dailyGoalStore.data.map { prefs ->
            val result = mutableMapOf<Long, Double>()
            for (key in prefs.asMap().keys) {
                val name = key.name
                if (name.startsWith(targetPrefix) && name.endsWith(suffix)) {
                    val habitIdStr = name.removePrefix(targetPrefix).removeSuffix(suffix)
                    val habitId = habitIdStr.toLongOrNull()
                    val value = prefs[key] as? Double
                    if (habitId != null && value != null && value > 0.0) {
                        result[habitId] = value
                    }
                } else if (name.startsWith(extPrefix) && name.endsWith(suffix)) {
                    val habitIdStr = name.removePrefix(extPrefix).removeSuffix(suffix)
                    val habitId = habitIdStr.toLongOrNull()
                    val value = prefs[key] as? Double
                    if (habitId != null && value != null && value > 0.0 && !result.containsKey(habitId)) {
                        result[habitId] = value
                    }
                }
            }
            result
        }
    }

    suspend fun setTarget(habitId: Long, day: Long, targetMinutes: Double) {
        context.dailyGoalStore.edit { prefs ->
            prefs.remove(legacyExtKey(habitId, day))
            if (targetMinutes <= 0.0) {
                prefs.remove(targetKey(habitId, day))
            } else {
                prefs[targetKey(habitId, day)] = targetMinutes
            }
        }
    }

}
