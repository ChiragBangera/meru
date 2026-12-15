package com.chiraglabs.meru.data

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Configuration for smart distributed reminders (target pacing).
 * Spreads reminder notifications across the user's active daytime window
 * so counter habits (e.g. 8 glasses of water) are achieved smoothly.
 */
data class DistributedReminderConfig(
    val enabled: Boolean = true,
    val startMinutes: Int = 8 * 60,    // 08:00 AM (480)
    val endMinutes: Int = 20 * 60,     // 08:00 PM (1200)
    val intervalMinutes: Int? = null,  // Specific interval in minutes, or null for auto-optimized
    val customTimes: List<Int> = emptyList(), // Explicit list of minute-of-day offsets (0..1439)
)

/**
 * Calculates evenly distributed reminder times across [startMinutes] to [endMinutes]
 * for a target of [targetCount] items or minutes.
 *
 * For smaller targets (<= 12, e.g. 8 glasses of water), creates 1 checkpoint per unit.
 * For larger targets (e.g. 50 pushups, 60 minutes, 100 reps), smartly splits the target
 * into manageable pacing intervals (e.g. 4–6 checkpoints across the daytime window)
 * so the user is reminded at a healthy cadence rather than spamming 50 notifications.
 */
fun calculateDistributedTimes(
    startMinutes: Int,
    endMinutes: Int,
    targetCount: Int,
    customIntervalMinutes: Int? = null,
): List<Int> {
    var s = startMinutes.coerceIn(0, 1439)
    var e = endMinutes.coerceIn(0, 1439)
    if (s >= e) {
        // Guarantee a valid active window of at least 60m (or wrap to evening)
        e = if (s <= 1439 - 60) (s + 720).coerceAtMost(1439) else 1439
        if (s >= e) s = (e - 120).coerceAtLeast(0)
    }
    val effectiveTarget = targetCount.coerceAtLeast(1)

    if (customIntervalMinutes != null && customIntervalMinutes > 0) {
        val result = mutableListOf<Int>()
        var curr = s
        while (curr <= e && result.size < effectiveTarget) {
            result.add(curr)
            curr += customIntervalMinutes
        }
        return if (result.isEmpty()) listOf(s) else result
    }

    // Auto pacing mode:
    // If target is 1..12, distribute 1 per target unit across the day.
    // If target > 12 (e.g. 50 pushups, 60 mins), use 4 to 6 natural checkpoints (default 5).
    val reminderCount = when {
        effectiveTarget <= 1 -> 1
        effectiveTarget in 2..12 -> effectiveTarget
        else -> {
            val totalMinutes = e - s
            when {
                totalMinutes <= 180 -> 3
                totalMinutes <= 360 -> 4
                totalMinutes <= 720 -> 5
                else -> 6
            }
        }
    }

    if (reminderCount == 1) return listOf(s)

    val totalMinutes = e - s
    val step = totalMinutes.toDouble() / (reminderCount - 1).toDouble()

    val rounded = (0 until reminderCount).map { i ->
        (s + (i * step)).roundToInt().coerceIn(0, 1439)
    }
    val deduped = mutableListOf<Int>()
    for (t in rounded) {
        var candidate = t
        while (candidate in deduped && candidate < 1439) candidate++
        if (candidate !in deduped) deduped.add(candidate)
    }
    return deduped.sorted()
}

/**
 * Splits [target] into [reminderCount] discrete whole numbers (integers).
 * Never uses fractional/float values.
 *
 * Distributes discrete integer doses so that:
 * 1. The sum of all elements is exactly [target].
 * 2. Reminders receive balanced whole numbers (e.g. for target 28 with 5 reminders,
 *    chunks are 6, 6, 6, 6 with a final reminder of 4).
 */
fun calculatePaceDoses(target: Int, reminderCount: Int): List<Int> {
    if (reminderCount <= 0 || target <= 0) return emptyList()
    if (reminderCount == 1) return listOf(target)

    val ceilChunk = kotlin.math.ceil(target.toDouble() / reminderCount.toDouble()).toInt()
    val lastChunk = target - (reminderCount - 1) * ceilChunk

    // If the ceiling chunk leaves at least 1 for the last reminder,
    // distribute as equal chunks with the remaining integer on the last reminder (e.g. 6, 6, 6, 6, 4).
    if (lastChunk >= 1) {
        val result = MutableList(reminderCount - 1) { ceilChunk }
        result.add(lastChunk)
        return result
    }

    // Otherwise, evenly distribute quotient and remainder across checkpoints
    val base = target / reminderCount
    val remainder = target % reminderCount
    return List(reminderCount) { index ->
        if (index < remainder) base + 1 else base
    }
}

/**
 * Returns the pace step (increment amount) for a count habit.
 * If the habit has smart distributed reminders enabled and produces a pace chunk > 1,
 * returns that pace chunk (e.g. 10 for 50 pushups over 5 checkpoints).
 * Otherwise returns 1.0.
 */
fun getHabitPaceStep(habit: HabitEntity): Double =
    getHabitPaceStep(
        trackingMode = habit.trackingMode,
        target = habit.target,
        distributedReminderJson = habit.distributedReminderJson,
    )

fun getHabitPaceStep(
    trackingMode: Int,
    target: Double,
    distributedReminderJson: String?,
): Double {
    if (trackingMode != TrackingMode.COUNT.ordinal) return 1.0
    val distConfig = decodeDistributedReminders(distributedReminderJson) ?: return 1.0
    if (!distConfig.enabled) return 1.0
    val targetInt = target.roundToInt()
    if (targetInt <= 1) return 1.0
    val times = if (distConfig.customTimes.isNotEmpty()) {
        distConfig.customTimes.distinct()
    } else {
        calculateDistributedTimes(
            startMinutes = distConfig.startMinutes,
            endMinutes = distConfig.endMinutes,
            targetCount = targetInt,
            customIntervalMinutes = distConfig.intervalMinutes,
        )
    }
    val reminderCount = times.size
    if (reminderCount <= 1) return 1.0
    // The first checkpoint's dose (e.g. 50 over 5 checkpoints = 10).
    val pace = calculatePaceDoses(targetInt, reminderCount).firstOrNull() ?: 1
    return pace.coerceAtLeast(1).toDouble()
}

fun formatMinuteOfDay(minutes: Int, is24Hour: Boolean = false): String {
    val m = minutes.coerceIn(0, 1439)
    val hour24 = m / 60
    val min = m % 60
    if (is24Hour) {
        return String.format(java.util.Locale.US, "%02d:%02d", hour24, min)
    }
    val period = if (hour24 >= 12) "PM" else "AM"
    val hour12 = when (hour24) {
        0 -> 12
        in 1..12 -> hour24
        else -> hour24 - 12
    }
    return if (min == 0) "$hour12:00 $period" else String.format(java.util.Locale.US, "%d:%02d %s", hour12, min, period)
}

fun encodeDistributedReminders(config: DistributedReminderConfig?): String? {
    if (config == null) return null
    val o = JSONObject()
    o.put("enabled", config.enabled)
    o.put("startMinutes", config.startMinutes)
    o.put("endMinutes", config.endMinutes)
    if (config.intervalMinutes != null) {
        o.put("intervalMinutes", config.intervalMinutes)
    }
    if (config.customTimes.isNotEmpty()) {
        val arr = JSONArray()
        config.customTimes.forEach { arr.put(it) }
        o.put("customTimes", arr)
    }
    return o.toString()
}

fun decodeDistributedReminders(json: String?): DistributedReminderConfig? {
    if (json.isNullOrBlank() || json == "null" || json == "{}") return null
    return try {
        val o = JSONObject(json)
        val enabled = o.optBoolean("enabled", true)
        val startMinutes = o.optInt("startMinutes", 8 * 60).coerceIn(0, 1439)
        val endMinutes = o.optInt("endMinutes", 20 * 60).coerceIn(0, 1439)
        val intervalMinutes = if (o.has("intervalMinutes") && !o.isNull("intervalMinutes")) {
            o.optInt("intervalMinutes").takeIf { it > 0 }
        } else null

        val customTimes = if (o.has("customTimes")) {
            val arr = o.optJSONArray("customTimes")
            if (arr != null) {
                (0 until arr.length()).mapNotNull { i ->
                    arr.optInt(i).takeIf { it in 0..1439 }
                }
            } else emptyList()
        } else emptyList()

        DistributedReminderConfig(
            enabled = enabled,
            startMinutes = startMinutes,
            endMinutes = endMinutes,
            intervalMinutes = intervalMinutes,
            customTimes = customTimes,
        )
    } catch (_: Exception) {
        null
    }
}

/**
 * A paced count's day as planned doses: (minute of day, amount), in time
 * order, summing to the goal. Empty when the habit isn't paced.
 */
fun pacedDoses(habit: HabitEntity): List<Pair<Int, Int>> {
    if (habit.trackingMode != TrackingMode.COUNT.ordinal || habit.isAccumulating) return emptyList()
    val config = decodeDistributedReminders(habit.distributedReminderJson) ?: return emptyList()
    if (!config.enabled) return emptyList()
    val target = habit.target.roundToInt()
    if (target <= 1) return emptyList()
    val times = if (config.customTimes.isNotEmpty()) {
        config.customTimes.distinct().sorted()
    } else {
        calculateDistributedTimes(config.startMinutes, config.endMinutes, target, config.intervalMinutes)
    }
    if (times.size <= 1) return emptyList()
    return times.zip(calculatePaceDoses(target, times.size))
}
