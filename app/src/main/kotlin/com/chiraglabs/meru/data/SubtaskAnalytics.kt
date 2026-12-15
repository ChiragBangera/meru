package com.chiraglabs.meru.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * Metric analysis for an individual subtask in a routine habit.
 */
data class SubtaskMetric(
    val stepTitle: String,
    val completedCount: Int,
    val scheduledDays: Int,
    val completionRate: Float,        // 0.0f .. 1.0f
    val typicalHour: Int?,            // 0..23
    val typicalHourFormatted: String?, // e.g. "8:30 AM"
    val missCount: Int,
    val mostMissedDayOfWeek: String?,  // e.g. "Saturdays"
    val recommendation: String,
)

/**
 * Comprehensive routine and time-of-day analytics for habits with subtasks.
 */
data class RoutineAnalytics(
    val habitId: Long,
    val habitTitle: String,
    val subtaskMetrics: List<SubtaskMetric>,
    val overallCompletionRate: Float,
    val totalLoggedEvents: Int,
    val topRecommendation: String,
    val peakActivityWindow: String,   // e.g. "Morning (7:00 AM – 9:00 AM)"
)

object SubtaskAnalyticsCalculator {

    fun analyze(
        habit: HabitEntity,
        sessions: List<EffortSessionEntity>,
        today: Long = Schedule.startOfDayMillis(System.currentTimeMillis()),
        lookbackDays: Int = 30,
    ): RoutineAnalytics? {
        val steps = decodeSteps(habit.stepsJson, forDay = today)
        if (steps.isEmpty()) return null

        val zone = ZoneId.systemDefault()
        val startDay = today - (lookbackDays * 86_400_000L)

        // Find all scheduled days in the lookback window
        val scheduledDays = (0 until lookbackDays).map { offset ->
            today - (offset * 86_400_000L)
        }.filter { day ->
            Schedule.isScheduledOn(habit, day)
        }
        val totalScheduled = scheduledDays.size.coerceAtLeast(1)

        // All step sessions in the lookback window
        val stepSessions = sessions.filter {
            it.habitId == habit.id &&
                it.day >= startDay &&
                it.note.startsWith("Step: ")
        }

        val allCompletedHours = mutableListOf<Int>()
        var totalCompletedSubtasks = 0

        val metrics = steps.map { step ->
            val expectedNote = "Step: ${step.title}"
            val matches = stepSessions.filter { it.note == expectedNote }
            // A weekday-only step is only asked on weekdays.
            val stepDays = scheduledDays.filter { step.appliesOn(it) }
            val completedDays = matches.map { it.day }.distinct().filter { it in stepDays }
            val completedCount = completedDays.size
            totalCompletedSubtasks += completedCount

            val stepScheduled = stepDays.size.coerceAtLeast(1)
            val completionRate = (completedCount.toFloat() / stepScheduled.toFloat()).coerceIn(0f, 1f)
            val missCount = (stepScheduled - completedCount).coerceAtLeast(0)

            // Hour analysis
            val hours = matches.map {
                Instant.ofEpochMilli(it.startedAt).atZone(zone).hour
            }
            allCompletedHours.addAll(hours)

            val avgMinuteOfDay = if (matches.isNotEmpty()) {
                matches.map {
                    val zdt = Instant.ofEpochMilli(it.startedAt).atZone(zone)
                    zdt.hour * 60 + zdt.minute
                }.average().toInt()
            } else null

            val typicalHour = if (avgMinuteOfDay != null) avgMinuteOfDay / 60 else null
            val typicalHourFormatted = if (avgMinuteOfDay != null) {
                formatMinuteOfDay(avgMinuteOfDay)
            } else null

            // Day of week with most misses
            val missedDays = stepDays.filter { it !in completedDays }
            val mostMissedDayOfWeek = if (missedDays.isNotEmpty()) {
                val dayOfWeekCounts = missedDays.groupingBy {
                    Instant.ofEpochMilli(it).atZone(zone).dayOfWeek
                }.eachCount()
                dayOfWeekCounts.maxByOrNull { it.value }?.key?.getDisplayName(TextStyle.FULL, Locale.getDefault())
            } else null

            // Intelligent recommendation grounded in history and keywords
            val rec = generateStepRecommendation(
                stepTitle = step.title,
                habitIcon = habit.icon,
                completionRate = completionRate,
                typicalHour = typicalHour,
                formattedTime = typicalHourFormatted,
                mostMissedDay = mostMissedDayOfWeek,
                missCount = missCount,
            )

            SubtaskMetric(
                stepTitle = step.title,
                completedCount = completedCount,
                scheduledDays = stepScheduled,
                completionRate = completionRate,
                typicalHour = typicalHour,
                typicalHourFormatted = typicalHourFormatted,
                missCount = missCount,
                mostMissedDayOfWeek = mostMissedDayOfWeek,
                recommendation = rec,
            )
        }

        val totalPossible = totalScheduled * steps.size
        val overallRate = (totalCompletedSubtasks.toFloat() / totalPossible.toFloat()).coerceIn(0f, 1f)

        // Peak activity window
        val peakWindow = if (allCompletedHours.isNotEmpty()) {
            val morning = allCompletedHours.count { it in 5..11 }
            val afternoon = allCompletedHours.count { it in 12..16 }
            val evening = allCompletedHours.count { it in 17..21 }
            val night = allCompletedHours.count { it in 22..24 || it in 0..4 }
            val maxPeriod = maxOf(morning, afternoon, evening, night)
            when (maxPeriod) {
                morning -> "Morning (7:00 AM – 10:00 AM)"
                afternoon -> "Afternoon (12:00 PM – 4:00 PM)"
                evening -> "Evening (5:00 PM – 9:00 PM)"
                else -> "Night (9:00 PM – 11:30 PM)"
            }
        } else {
            inferDefaultWindow(habit.icon, habit.title)
        }

        // Top overall recommendation
        val lowestStep = metrics.minByOrNull { it.completionRate }
        val topRec = if (overallRate >= 0.85f) {
            "Strong routine anchor! Your subtask completion rate is ${(overallRate * 100).toInt()}% with consistent execution."
        } else if (lowestStep != null && lowestStep.completionRate < 0.6f) {
            "Focus area: “${lowestStep.stepTitle}” is completed only ${(lowestStep.completionRate * 100).toInt()}% of days. ${lowestStep.recommendation}"
        } else {
            "Routine adherence is ${(overallRate * 100).toInt()}%. Peak consistency occurs during $peakWindow."
        }

        return RoutineAnalytics(
            habitId = habit.id,
            habitTitle = habit.title,
            subtaskMetrics = metrics,
            overallCompletionRate = overallRate,
            totalLoggedEvents = stepSessions.size,
            topRecommendation = topRec,
            peakActivityWindow = peakWindow,
        )
    }

    private fun generateStepRecommendation(
        stepTitle: String,
        habitIcon: String,
        completionRate: Float,
        typicalHour: Int?,
        formattedTime: String?,
        mostMissedDay: String?,
        missCount: Int,
    ): String {
        val titleLower = stepTitle.lowercase()
        val iconLower = habitIcon.lowercase()
        val isMorning = titleLower.contains("morning") || titleLower.contains("am") || titleLower.contains("sunrise") || titleLower.contains("wake") || iconLower in listOf("sun", "coffee")
        val isNight = titleLower.contains("night") || titleLower.contains("pm") || titleLower.contains("sleep") || titleLower.contains("bed") || iconLower in listOf("moon", "bed", "night")

        if (completionRate == 0f) {
            return when {
                isNight -> "Evening anchor: Schedule a wind-down reminder before bedtime to stay consistent."
                isMorning -> "Morning anchor: Pair with your morning alarm or coffee routine to establish momentum."
                else -> "Complete this subtask regularly to build strong routine momentum."
            }
        }

        if (completionRate >= 0.88f) {
            return if (formattedTime != null) {
                "Anchored habit! Consistently logged around $formattedTime."
            } else {
                "High consistency (${(completionRate * 100).toInt()}%) across scheduled days."
            }
        }

        if (isMorning && typicalHour != null && typicalHour >= 11) {
            return "Logged late in the day (~$formattedTime). Shifting to earlier morning (8:00 AM) improves routine completion."
        }

        if (isNight && typicalHour != null && typicalHour >= 23) {
            return "Logged late at night (~$formattedTime). Completing before 10:30 PM reduces end-of-day fatigue skips."
        }

        if (missCount > 0 && mostMissedDay != null && completionRate < 0.75f) {
            return "Frequently missed on ${mostMissedDay}s ($missCount misses in last 30d). Consider setting a dedicated reminder."
        }

        if (formattedTime != null) {
            return "Usually completed around $formattedTime. Adherence rate is ${(completionRate * 100).toInt()}%."
        }

        return "Complete this subtask regularly to build strong routine momentum."
    }

    private fun inferDefaultWindow(icon: String, title: String): String {
        val t = title.lowercase()
        return when {
            icon == "morning" || t.contains("morning") -> "Morning (7:00 AM – 9:00 AM)"
            icon == "night" || icon == "sleep" || t.contains("night") || t.contains("bed") -> "Night (9:00 PM – 11:00 PM)"
            icon == "running" || icon == "strength" || icon == "walking" -> "Afternoon / Evening"
            else -> "Flexible daytime"
        }
    }
}
