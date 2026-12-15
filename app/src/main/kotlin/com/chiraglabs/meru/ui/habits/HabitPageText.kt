package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.data.DayScore
import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.STRENGTH_KEEP
import com.chiraglabs.meru.data.clockRange
import com.chiraglabs.meru.data.clockWords
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

// Words for the habit page, kept apart from the composables so they can be tested.

/** The three kinds of habit page (boards HabitDetail, HabitDetailCheck, HabitDetailCount). */
enum class PageKind { TIME, CHECK, COUNT }

/** "one" … "twelve", then digits. */
fun countWord(n: Int): String =
    listOf("no", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve").getOrElse(n) { "$n" }

/** Strength replayed up to and including [untilDay]. */
fun strengthUntil(days: List<DayScore>, untilDay: Long): Double {
    var s = 0.0
    for (d in days) {
        if (d.day > untilDay) break
        val credit = com.chiraglabs.meru.data.PlanScore.dayCredit(d) ?: continue
        s = s * STRENGTH_KEEP + credit * (1 - STRENGTH_KEEP)
    }
    return s
}

/** "Up 6 this month", "Down 3 this month", "Steady this month". */
fun strengthHeadline(now: Double, monthAgo: Double): String {
    val diff = Math.round(now * 100).toInt() - Math.round(monthAgo * 100).toInt()
    return when {
        diff > 0 -> "Up $diff this month"
        diff < 0 -> "Down ${-diff} this month"
        else -> "Steady this month"
    }
}

/** "half", "two thirds", "three quarters", "a third", "a quarter", else "about 40%". */
fun shareWords(share: Double): String {
    val named = listOf(0.25 to "a quarter", 1.0 / 3 to "a third", 0.5 to "half", 2.0 / 3 to "two thirds", 0.75 to "three quarters")
    return named.firstOrNull { kotlin.math.abs(it.first - share) < 0.03 }?.second ?: "about ${Math.round(share * 100)}%"
}

/**
 * One sentence about what moved strength lately. Check-off and count pages
 * talk about a recent short day first ("Saturday's 2 of 3 added two thirds");
 * otherwise the cost of the latest miss this week and whether the kept
 * days since have earned it back.
 */
fun strengthSentence(
    days: List<DayScore>,
    today: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    kind: PageKind = PageKind.TIME,
    goal: Double = 1.0,
): String {
    val weekAgo = today - 7L * 86_400_000L
    fun dayName(d: DayScore) = Instant.ofEpochMilli(d.day).atZone(zone).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
    val lastPart = days.lastOrNull {
        (it.state == DayState.PART || it.state == DayState.MISSED) && it.share > 0.0 && it.day >= weekAgo && it.day < today
    }
    if (lastPart != null && kind != PageKind.TIME) {
        val done = if (kind == PageKind.CHECK) Math.round(lastPart.share * goal).toDouble() else lastPart.amount
        val amount = "${fmt(done)} of ${fmt(goal)}"
        val added = shareWords(lastPart.share)
        return if (kind == PageKind.CHECK) {
            "A day counts once every step is ticked. ${dayName(lastPart)}'s $amount added $added."
        } else {
            "Short days count in part: ${dayName(lastPart)}'s $amount still added $added."
        }
    }
    val lastMiss = days.lastOrNull { it.state == DayState.MISSED && it.share == 0.0 && it.day >= weekAgo }
    val before = lastMiss?.let { strengthUntil(days, it.day - 1) } ?: 0.0
    if (lastMiss != null && before < 0.15) {
        return "Strength is still building. A few kept days in a row lift it fast."
    }
    if (lastMiss != null) {
        val cost = Math.round(before * (1 - STRENGTH_KEEP) * 100).toInt().coerceAtLeast(1)
        val keptSince = days.count { it.day > lastMiss.day && (it.state == DayState.KEPT || it.state == DayState.PART) }
        val now = strengthUntil(days, today)
        val back = when {
            keptSince == 0 -> "Keep the next one and it climbs again."
            Math.round(now * 100) >= Math.round(before * 100) ->
                "${countWord(keptSince).replaceFirstChar { it.uppercase() }} kept day${if (keptSince == 1) "" else "s"} earned them back."
            keptSince == 1 -> "One kept day since is winning them back."
            else -> "$keptSince kept days since are winning them back."
        }
        return "${dayName(lastMiss)}'s miss cost $cost point${if (cost == 1) "" else "s"}. $back"
    }
    if (lastPart != null) {
        return "Short days still count: a day part done adds that part of a kept day."
    }
    return "Every kept day adds a little; a miss only fades it. It never drops to zero."
}

/**
 * Time habits: "Usually 6:38–6:52 am, about 12 minutes after coffee. One
 * start at 8:10 am on Saturday, outside the window." [anchor] names what the
 * window follows; without it the window's opening stands in.
 */
fun startsSentence(
    days: List<DayScore>,
    startMinuteOf: (DayScore) -> Int?,
    is24: Boolean,
    zone: ZoneId = ZoneId.systemDefault(),
    anchor: String? = null,
): String? {
    val starts = days.mapNotNull { d -> startMinuteOf(d)?.let { d to it } }
    if (starts.isEmpty()) return null
    val inside = starts.filter { (d, m) -> d.window?.let { m in it.startMinute..it.endMinute } ?: true }
    val outside = starts - inside.toSet()
    val sb = StringBuilder()
    if (inside.isNotEmpty()) {
        val sorted = inside.map { it.second }.sorted()
        val lo = sorted[sorted.size / 4]
        val hi = sorted[(sorted.size * 3 / 4).coerceAtMost(sorted.size - 1)]
        sb.append(if (lo == hi) "Usually at ${clockWords(lo, is24)}" else "Usually ${clockRange(lo, hi, is24)}")
        val opens = inside.firstNotNullOfOrNull { it.first.window?.startMinute }
        if (opens != null) {
            val after = sorted[sorted.size / 2] - opens
            if (after > 0) sb.append(", about $after minute${if (after == 1) "" else "s"} after ${anchor ?: "the window opens"}")
        }
        sb.append(".")
    }
    when (outside.size) {
        0 -> Unit
        1 -> {
            val (d, m) = outside.single()
            val name = Instant.ofEpochMilli(d.day).atZone(zone).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            sb.append(if (sb.isEmpty()) "" else " ").append("One start at ${clockWords(m, is24)} on $name, outside the window.")
        }
        else -> sb.append(if (sb.isEmpty()) "" else " ").append("${outside.size} starts outside the window.")
    }
    return sb.toString().ifEmpty { null }
}

/**
 * Check-offs: "Usually done by 7:12 am, right after Meditate. One late
 * finish at 8:20 am on Saturday." from each day's finishing minute.
 */
fun finishSentence(
    finishes: List<Pair<DayScore, Int>>,
    is24: Boolean,
    zone: ZoneId = ZoneId.systemDefault(),
    anchor: String? = null,
): String? {
    if (finishes.isEmpty()) return null
    val late = finishes.filter { (d, m) -> d.window?.let { m > it.endMinute } ?: false }
    val onTime = finishes - late.toSet()
    val sb = StringBuilder()
    if (onTime.isNotEmpty()) {
        val sorted = onTime.map { it.second }.sorted()
        val by = sorted[(sorted.size * 3 / 4).coerceAtMost(sorted.size - 1)]
        sb.append("Usually done by ${clockWords(by, is24)}")
        if (anchor != null) sb.append(", right after $anchor")
        sb.append(".")
    }
    when (late.size) {
        0 -> Unit
        1 -> {
            val (d, m) = late.single()
            val name = Instant.ofEpochMilli(d.day).atZone(zone).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            sb.append(if (sb.isEmpty()) "" else " ").append("One late finish at ${clockWords(m, is24)} on $name.")
        }
        else -> sb.append(if (sb.isEmpty()) "" else " ").append("${late.size} late finishes.")
    }
    return sb.toString()
}

/**
 * Counts: "Mostly 7–11 am in the morning. 70% of glasses come before 2 pm,
 * so pacing now puts a dose at 2 pm and 5 pm." [minutes] are the logged
 * minutes of day (one per +1), [midMinute] splits the day, [dosesAfter]
 * are the paced doses from [midMinute] on.
 */
fun logSentence(minutes: List<Int>, unit: String, midMinute: Int, dosesAfter: List<Int>, is24: Boolean): String? {
    if (minutes.isEmpty()) return null
    val sorted = minutes.sorted()
    // The tightest stretch holding at least 60% of the logs.
    val need = Math.ceil(sorted.size * 0.6).toInt().coerceAtLeast(1)
    val start = (0..sorted.size - need).minByOrNull { sorted[it + need - 1] - sorted[it] } ?: 0
    val loH = sorted[start] / 60
    val hiH = (sorted[start + need - 1] + 59) / 60
    val median = sorted[start + need / 2]
    val part = when {
        median < 12 * 60 -> "in the morning"
        median < 17 * 60 -> "in the afternoon"
        else -> "in the evening"
    }
    val range = if (hiH <= loH) clockWords(loH * 60, is24) else clockRange(loH * 60, hiH * 60, is24)
    val share = Math.round(100.0 * sorted.count { it < midMinute } / sorted.size).toInt()
    val sb = StringBuilder("Mostly $range $part. $share% of $unit come before ${clockWords(midMinute, is24)}")
    if (dosesAfter.isNotEmpty()) {
        val times = dosesAfter.map { clockWords(it, is24) }
        val list = if (times.size == 1) times[0] else times.dropLast(1).joinToString(", ") + " and " + times.last()
        sb.append(", so pacing now puts a dose at $list")
    }
    return sb.append(".").toString()
}

/** A milestone on the habit page: done, the next one, or still ahead. */
data class Milestone(val big: String, val label: String, val reached: Boolean, val kind: MilestoneKind, val goal: Double)

enum class MilestoneKind { STREAK, TOTAL, KEPT }

/** "500", "1k", "1.5k", "12k". */
fun shortNumber(v: Double): String = when {
    v >= 1000 -> {
        val k = v / 1000
        (if (k == Math.floor(k)) "${k.toInt()}" else String.format(Locale.US, "%.1f", k)) + "k"
    }
    else -> fmt(v)
}

/** A round step near [target] × 62.5: 8 glasses → 500, 30 pages → 2,000. */
fun countStep(target: Double): Double {
    val raw = maxOf(1.0, target) * 62.5
    val mag = Math.pow(10.0, Math.floor(Math.log10(raw)))
    val nice = listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * mag >= raw * 0.8 }
    return nice * mag
}

/**
 * Six milestones per page kind, in the boards' order. Time: streaks with
 * 10 and 25 hours and 66 days kept. Check: streaks with 50, 100 and 365
 * days kept. Count: streaks with four totals in steps of [countStep].
 */
fun milestonesFor(kind: PageKind, best: Int, kept: Int, total: Double, unit: String, target: Double): List<Milestone> {
    fun streak(n: Int) = Milestone("$n", "day streak", best >= n, MilestoneKind.STREAK, n.toDouble())
    fun keptDays(n: Int) = Milestone("$n", "days kept", kept >= n, MilestoneKind.KEPT, n.toDouble())
    return when (kind) {
        PageKind.TIME -> listOf(
            streak(7),
            Milestone("10h", "total", total >= 600, MilestoneKind.TOTAL, 600.0),
            streak(21),
            Milestone("25h", "total", total >= 1500, MilestoneKind.TOTAL, 1500.0),
            streak(30),
            keptDays(66),
        )
        PageKind.CHECK -> listOf(streak(7), streak(21), keptDays(50), keptDays(100), streak(30), keptDays(365))
        PageKind.COUNT -> {
            val s = countStep(target)
            fun tot(n: Int) = Milestone(shortNumber(s * n), unit, total >= s * n, MilestoneKind.TOTAL, s * n)
            listOf(streak(7), tot(1), tot(2), tot(3), streak(30), tot(4))
        }
    }
}

/** "about three weeks to go", "about a week to go"; null when there's no pace to go on. */
fun weeksToGo(remaining: Double, perWeek: Double): String? {
    if (perWeek <= 0.0) return null
    val weeks = Math.floor(remaining / perWeek).toInt()
    return when {
        remaining / perWeek < 1.0 -> "under a week to go"
        weeks == 1 -> "about a week to go"
        else -> "about ${countWord(weeks)} weeks to go"
    }
}

/**
 * The line under milestones: the bold "Next: 25 hours." and the rest,
 * "16 h 40 m so far, about 25 more sits."
 */
fun nextMilestoneWords(
    next: Milestone,
    kind: PageKind,
    total: Double,
    kept: Int,
    streak: Int,
    best: Int,
    perWeek: Double,
    keptPerWeek: Double,
    sessionMinutes: Double,
    sitsWord: String,
): Pair<String, String> = when (next.kind) {
    MilestoneKind.STREAK -> "Next: a ${next.big}-day streak." to (if (best > streak) "Now at $streak, best $best." else "Now at $streak.")
    MilestoneKind.KEPT -> "Next: ${next.big} days kept." to
        listOfNotNull("$kept so far", weeksToGo(next.goal - kept, keptPerWeek)).joinToString(", ") + "."
    MilestoneKind.TOTAL -> if (kind == PageKind.TIME) {
        val hours = (next.goal / 60).toInt()
        val sits = if (sessionMinutes > 0) Math.ceil((next.goal - total) / sessionMinutes).toInt() else 0
        "Next: $hours hours." to durationWords(total) + " so far" + (if (sits > 0) ", about $sits more $sitsWord." else ".")
    } else {
        "Next: ${grouped(next.goal)} ${next.label}." to
            listOfNotNull("${grouped(total)} so far", weeksToGo(next.goal - total, perWeek)).joinToString(", ") + "."
    }
}

/** 1204 → "1,204". */
fun grouped(v: Double): String = if (v == Math.floor(v)) String.format(Locale.US, "%,d", v.toLong()) else fmt(v)

/** "glasses" → "glass", "pages" → "page"; null for "times" and other words with no singular here. */
fun singularUnit(unit: String): String? {
    val u = unit.trim().lowercase()
    return when {
        u.isEmpty() || u == "times" -> null
        u.endsWith("sses") || u.endsWith("shes") || u.endsWith("ches") || u.endsWith("xes") -> u.dropLast(2)
        u.endsWith("s") -> u.dropLast(1)
        else -> u
    }
}

/**
 * The words a time habit speaks in: Meditate sits ("sat", "Sit again",
 * "sits"), anything else practises.
 */
data class TimeVerbs(val past: String, val again: String, val sessions: String)

fun timeVerbs(icon: String, title: String): TimeVerbs =
    if (icon.contains("medit", ignoreCase = true) || title.contains("medit", ignoreCase = true)) {
        TimeVerbs("sat", "Sit again", "sits")
    } else {
        TimeVerbs("practised", "Go again", "sessions")
    }

private fun fmt(v: Double): String = com.chiraglabs.meru.data.Schedule.formatAmount(v)


/** Undo board: "Read paused until Mon, Oct 12" (or just "Read paused" with no end). */
fun pausedWords(title: String, until: Long?): String =
    if (until == null) "$title paused"
    else "$title paused until " + java.time.Instant.ofEpochMilli(until).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))

const val PAUSED_DETAIL = "Paused days don’t count against strength"
const val ARCHIVED_DETAIL = "History stays in Effort"
