package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.clockWords

/** When a logged amount counts (board LogAmount): the three chips. */
internal enum class LogWhen { NOW, EARLIER, YESTERDAY }

/** The Log an amount sheet's words, kept pure so they can be tested. */
internal object LogAmountText {

    /** "glass" for one, "glasses" for more; a blank unit reads "time(s)". */
    fun unitWord(unit: String, n: Int): String {
        val many = unit.trim().ifBlank { "times" }
        if (n == 1) return singular(many)
        return many
    }

    private fun singular(word: String): String = when {
        word.length > 4 && (word.endsWith("sses") || word.endsWith("shes") || word.endsWith("ches") || word.endsWith("xes")) -> word.dropLast(2)
        word.length > 3 && word.endsWith("ies") -> word.dropLast(3) + "y"
        word.length > 1 && word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)
        else -> word
    }

    /** "3 of 8 today → 5 after this"; no goal: "3 today → 5 after this". */
    fun subtitle(current: Double, goal: Double?, after: Double, yesterday: Boolean): String {
        val dayWord = if (yesterday) "yesterday" else "today"
        val now = Schedule.formatAmount(current) + (goal?.let { " of " + Schedule.formatAmount(it) } ?: "")
        return "$now $dayWord → ${Schedule.formatAmount(after)} after this"
    }

    /** The next planned dose after [nowMinute]: (minute, amount), or null. */
    fun nextDose(doses: List<Pair<Int, Int>>, nowMinute: Int): Pair<Int, Int>? =
        doses.firstOrNull { it.first > nowMinute }

    /** How much the plan has due by [minute], that dose included. */
    fun dueBy(doses: List<Pair<Int, Int>>, minute: Int): Int =
        doses.filter { it.first <= minute }.sumOf { it.second }

    fun hint(
        add: Boolean,
        accumulating: Boolean,
        doses: List<Pair<Int, Int>>,
        current: Double,
        goal: Double,
        nowMinute: Int,
        unit: String,
        is24: Boolean,
        yesterday: Boolean = false,
    ): String {
        if (!add) return "For a mistaken tap. It stays in the log as a correction, so your history never changes silently."
        if (accumulating) return "Every +1 adds up. No goal, no streak."
        val dayWord = if (yesterday) "yesterday" else "today"
        val left = goal - current
        if (left <= 0) return "Goal met $dayWord. Extra ${unitWord(unit, 2)} still count."
        if (!yesterday) nextDose(doses, nowMinute)?.let { (minute, amount) ->
            return "Your next planned dose is +$amount at ${clockWords(minute, is24)}. Logging it now keeps you on pace."
        }
        val n = kotlin.math.ceil(left).toInt()
        return "${Schedule.formatAmount(left)} more ${unitWord(unit, n)} reaches $dayWord's goal."
    }

    fun whenNote(
        add: Boolean,
        whenAt: LogWhen,
        n: Int,
        after: Double,
        doses: List<Pair<Int, Int>>,
        nowMinute: Int,
        earlierMinute: Int,
        yesterdayWords: String,
        is24: Boolean,
        /** Now, and still yesterday's. */
        lastNight: Boolean = false,
    ): String = if (add) {
        if (lastNight) "Counts at ${clockWords(nowMinute, is24)}, for yesterday."
        else when (whenAt) {
            LogWhen.NOW -> {
                val next = nextDose(doses, nowMinute)
                "Counts at ${clockWords(nowMinute, is24)}" +
                    if (next != null && after >= dueBy(doses, next.first)) ", on pace for your ${clockWords(next.first, is24)} dose." else "."
            }
            LogWhen.EARLIER -> "At ${clockWords(earlierMinute, is24)}." + if (doses.isNotEmpty()) " Your pace line is redrawn from there." else ""
            LogWhen.YESTERDAY -> "Counts toward $yesterdayWords. Marked as logged later."
        }
    } else {
        if (lastNight || whenAt == LogWhen.YESTERDAY) "Takes $n off $yesterdayWords." else "Takes it off today's count."
    }

    fun cta(add: Boolean, n: Int, unit: String): String =
        if (add) "Log +$n ${unitWord(unit, n)}" else "Deduct $n as a correction"

    /** The four quick amounts: 1–4 for small goals, wider steps for big ones. */
    fun quickAmounts(goal: Double, accumulating: Boolean): List<Int> =
        if (accumulating || goal > 12) listOf(1, 5, 10, 25) else listOf(1, 2, 3, 4)
}
