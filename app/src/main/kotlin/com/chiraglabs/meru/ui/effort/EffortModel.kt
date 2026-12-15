package com.chiraglabs.meru.ui.effort

import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.CountEventEntity
import com.chiraglabs.meru.data.DayScore
import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitScore
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockRange
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.data.hasChecklistFeature
import com.chiraglabs.meru.ui.habits.MilestoneKind
import com.chiraglabs.meru.ui.habits.PageKind
import com.chiraglabs.meru.ui.habits.durationWords
import com.chiraglabs.meru.ui.habits.grouped
import com.chiraglabs.meru.ui.habits.milestonesFor
import com.chiraglabs.meru.ui.habits.timeVerbs
import com.chiraglabs.meru.ui.habits.weeksToGo
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

// ── Effort (board Effort): look back over a span, one number to watch ───
// Everything here is derived from PlanScore's day states, so Effort, the
// habit pages and Today always agree on what was kept and what was on plan.

enum class EffortSpan(val label: String) { WEEK("Week"), MONTH("Month"), YEAR("Year") }

enum class TrackKind(val label: String) { TIME("Time"), COUNT("Count"), CHECK("Check") }

/** The ring, its sentence and eight weekly on-plan rates, oldest first (null: nothing started that week). */
data class OnPlanUi(val percent: Int?, val line: String, val spark: List<Float?>)

/**
 * THIS YEAR: 52 weeks × 7 days, column by column, Monday on top. A cell is
 * -1 (still to come) or 0..3 (nothing, some, most, all of the day kept).
 */
data class YearUi(
    val cells: List<Int>,
    val todayIndex: Int,
    val activeDays: Int,
    val adherence: String,
    val peakWeek: String,
    val weeklyAvg: String,
)

data class TrackHead(val met: String, val big: String, val sub: String, val progress: Float)

enum class DotState { KEPT, MISSED, REST, OPEN }

data class TrackRow(
    val habit: HabitEntity,
    /** Null for a running total: no bar. */
    val progress: Float?,
    val met: Boolean,
    val value: String,
    val line: String? = null,
    /** The last seven days, oldest first; Check rows on Week only. */
    val dots: List<DotState> = emptyList(),
)

data class TrackUi(val kind: TrackKind, val head: TrackHead, val rows: List<TrackRow>)

data class StrengthRow(val habit: HabitEntity, val value: Int, val trend: Int)

data class MalaUi(val filled: Int, val number: Int, val toGo: Int)

data class MilestoneLine(val habit: HabitEntity, val title: String, val line: String)

data class DriftUi(
    val habit: HabitEntity,
    val headline: String,
    val detail: String,
    val planStart: Int,
    val planEnd: Int,
    val starts: List<Int>,
    /** The strip runs [from, to] minutes; [labels] are hour marks along it. */
    val from: Int,
    val to: Int,
    val labels: List<Pair<Int, String>>,
    val moveMinute: Int,
    val moveLabel: String,
    val keepLabel: String,
    val movedText: String,
    val keptText: String,
)

data class FocusUi(
    /** Sunday from 6 pm the card is about next week. */
    val forNextWeek: Boolean,
    val targetWeek: Long,
    val text: String,
    val soFar: String?,
    val before: String?,
)

enum class PracticeState { LIVE, PAUSED, ARCHIVED }

data class PracticeRow(val habit: HabitEntity, val line: String, val state: PracticeState)

data class EffortUi(
    val rangeKicker: String,
    val spanKicker: String,
    val onPlan: OnPlanUi,
    val year: YearUi?,
    val tracks: Map<TrackKind, TrackUi>,
    val strength: List<StrengthRow>,
    val mala: MalaUi,
    val milestone: MilestoneLine?,
    val drift: DriftUi?,
    val focus: FocusUi,
    val practices: List<PracticeRow>,
) {
    val isEmpty: Boolean get() = practices.isEmpty()
}

object EffortModel {

    private val SHORT = DateTimeFormatter.ofPattern("MMM d", Locale.US)

    /** Idea chips under the focus field (board Effort). */
    val FOCUS_IDEAS = listOf("Protect the mornings", "Two deep blocks", "Screens off by 10")

    fun build(
        habits: List<HabitEntity>,
        book: PlanBook,
        completions: List<CompletionEntity>,
        sessions: List<EffortSessionEntity>,
        moments: List<MomentEntity>,
        today: Long,
        nowMillis: Long,
        span: EffortSpan,
        focusThis: String,
        focusLast: String,
        focusNext: String,
        is24: Boolean,
        /** Habits whose drift suggestion was kept this week. */
        driftKept: Set<Long> = emptySet(),
        /** Running totals (accumulating counts) live here, not in completions. */
        countEvents: List<CountEventEntity> = emptyList(),
    ): EffortUi {
        val byHabitC = completions.groupBy { it.habitId }
        val events = countEvents.groupBy { it.habitId }
        val byHabitS = sessions.groupBy { it.habitId }
        val scores = habits.associate { h ->
            h.id to PlanScore.score(h, book, byHabitC[h.id].orEmpty(), byHabitS[h.id].orEmpty(), today)
        }
        val todayDate = book.localDate(today)
        val live = habits.filter { !it.deleted }
        val scored = live.filter { !it.isAccumulating }

        val from = when (span) {
            EffortSpan.WEEK -> todayDate.minusDays(6)
            EffortSpan.MONTH -> todayDate.minusDays(29)
            EffortSpan.YEAR -> todayDate.withDayOfYear(1)
        }
        val range = book.millis(from)..today
        val rangeKicker = when (span) {
            EffortSpan.WEEK -> "LAST 7 DAYS"
            EffortSpan.MONTH -> "LAST 30 DAYS"
            EffortSpan.YEAR -> "THIS YEAR"
        } + " · " + from.format(SHORT).uppercase() + " – " + todayDate.format(SHORT).uppercase()

        return EffortUi(
            rangeKicker = rangeKicker,
            spanKicker = "THIS " + span.name,
            onPlan = onPlan(scored, scores, book, todayDate, from, span),
            year = if (span == EffortSpan.YEAR) year(live, scores, book, todayDate) else null,
            tracks = TrackKind.entries.associateWith { track(it, live, scores, events, book, todayDate, from, range, span) },
            // Paused practices sit out, as on the board; they keep their strength for when they return.
            strength = scored.filter { it.pausedAt == null }.map { h ->
                val s = scores.getValue(h.id)
                StrengthRow(h, pct(s.strength), pct(s.strength) - pct(s.strengthWeekAgo))
            }.sortedByDescending { it.value },
            mala = mala(scores.values),
            milestone = milestone(scored, scores, today),
            drift = drift(scored.filter { it.pausedAt == null && it.id !in driftKept }, scores, book, moments, live, todayDate, is24),
            focus = focus(scored, scores, book, todayDate, nowMillis, focusThis, focusLast, focusNext),
            practices = practices(habits, scores, byHabitS, events),
        )
    }

    // ── On plan ─────────────────────────────────────────────────────────

    /**
     * On plan over [a, b]: started inside the window, of every planned session whose day
     * is settled (kept, part done or missed). Missed days count against it: before
     * 12 Nov 2026 only sessions that happened were counted, so a week of misses read 100%.
     */
    private fun rate(habits: List<HabitEntity>, scores: Map<Long, HabitScore>, book: PlanBook, a: LocalDate, b: LocalDate): Pair<Int, Int> =
        tally(habits, scores, book, a, b).let { it.on to it.done + it.missed }

    private class Tally(val on: Int, val done: Int, val missed: Int)

    private fun tally(habits: List<HabitEntity>, scores: Map<Long, HabitScore>, book: PlanBook, a: LocalDate, b: LocalDate): Tally {
        val r = book.millis(a)..book.millis(b)
        var on = 0
        var done = 0
        var missed = 0
        habits.forEach { h ->
            scores[h.id]?.days?.forEach { d ->
                if (d.day in r) {
                    if (d.isDone) {
                        done++
                        if (d.onPlan) on++
                    } else if (d.state == DayState.MISSED) {
                        missed++
                    }
                }
            }
        }
        return Tally(on, done, missed)
    }

    private fun onPlan(habits: List<HabitEntity>, scores: Map<Long, HabitScore>, book: PlanBook, today: LocalDate, from: LocalDate, span: EffortSpan): OnPlanUi {
        val t = tally(habits, scores, book, from, today)
        val on = t.on
        val done = t.done
        val planned = t.done + t.missed
        val spark = (7 downTo 0).map { k ->
            val end = today.minusDays(7L * k)
            val (o, d) = rate(habits, scores, book, end.minusDays(6), end)
            if (d == 0) null else o.toFloat() / d
        }
        if (done == 0) {
            val none = when (span) {
                EffortSpan.WEEK -> "Nothing started in the last 7 days yet."
                EffortSpan.MONTH -> "Nothing started in the last 30 days yet."
                EffortSpan.YEAR -> "Nothing started this year yet."
            }
            return OnPlanUi(null, none, spark)
        }
        val percent = Math.round(on * 100.0 / planned).toInt()
        val first = "$on of $planned planned session${if (planned == 1) "" else "s"} started inside ${if (planned == 1) "its" else "their"} window." +
            if (t.missed > 0) " ${t.missed} missed." else ""
        val (before, words) = when (span) {
            EffortSpan.WEEK -> rate(habits, scores, book, today.minusDays(62), today.minusDays(56)) to "eight weeks ago"
            EffortSpan.MONTH -> rate(habits, scores, book, from.minusDays(30), from.minusDays(1)) to "the 30 days before"
            EffortSpan.YEAR -> rate(habits, scores, book, from.minusYears(1), today.minusYears(1)) to "this time last year"
        }
        val compare = if (before.second == 0) {
            null
        } else {
            val was = Math.round(before.first * 100.0 / before.second).toInt()
            when {
                was < percent -> "Up from $was% $words."
                was > percent -> "Down from $was% $words."
                else -> "The same as $words."
            }
        }
        return OnPlanUi(percent, listOfNotNull(first, compare).joinToString(" "), spark)
    }

    // ── This year ───────────────────────────────────────────────────────

    private fun year(habits: List<HabitEntity>, scores: Map<Long, HabitScore>, book: PlanBook, today: LocalDate): YearUi {
        val done = HashMap<Long, Int>()
        val decided = HashMap<Long, Int>()
        val active = HashSet<Long>()
        var minutes = 0.0
        val yearStart = book.millis(today.withDayOfYear(1))
        habits.forEach { h ->
            scores[h.id]?.days?.forEach { d ->
                if (d.amount > 0) active += d.day
                if (h.isAccumulating) return@forEach
                if (d.isDone) done[d.day] = (done[d.day] ?: 0) + 1
                if (d.isDone || d.state == DayState.MISSED) decided[d.day] = (decided[d.day] ?: 0) + 1
                if (h.trackingMode == TrackingMode.MINUTES.ordinal && d.day >= yearStart) minutes += d.amount
            }
        }
        val firstMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(51)
        var todayIndex = 0
        val cells = (0 until 52 * 7).map { i ->
            val date = firstMonday.plusDays(i.toLong())
            if (date == today) todayIndex = i
            if (date.isAfter(today)) return@map -1
            val day = book.millis(date)
            val d = done[day] ?: 0
            val p = decided[day] ?: 0
            when {
                day !in active && d == 0 -> 0
                p == 0 -> 1
                d * 2 < p -> 1
                d < p -> 2
                else -> 3
            }
        }
        val yearDays = active.count { it >= yearStart }
        val yDone = done.filterKeys { it >= yearStart }.values.sum()
        val yDecided = decided.filterKeys { it >= yearStart }.values.sum()
        val adherence = if (yDecided == 0) "—" else "${Math.round(yDone * 100.0 / yDecided)}%"
        val peak = done.filterKeys { it >= yearStart }.entries
            .groupBy { book.localDate(it.key).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
            .mapValues { (_, v) -> v.sumOf { it.value } }
            .maxWithOrNull(compareBy<Map.Entry<LocalDate, Int>> { it.value }.thenBy { it.key })
        val weeks = maxOf(1.0, (ChronoUnit.DAYS.between(today.withDayOfYear(1), today) + 1) / 7.0)
        val avg = if (minutes > 0) compact(minutes / weeks) else "${Schedule.formatAmount(Math.round(yDone / weeks * 10) / 10.0)} kept"
        return YearUi(
            cells = cells,
            todayIndex = todayIndex,
            activeDays = yearDays,
            adherence = adherence,
            peakWeek = peak?.key?.format(SHORT) ?: "—",
            weeklyAvg = avg,
        )
    }

    // ── By how you track ────────────────────────────────────────────────

    private fun track(
        kind: TrackKind,
        live: List<HabitEntity>,
        scores: Map<Long, HabitScore>,
        events: Map<Long, List<CountEventEntity>>,
        book: PlanBook,
        today: LocalDate,
        from: LocalDate,
        range: LongRange,
        span: EffortSpan,
    ): TrackUi {
        val current = live.filter { it.pausedAt == null }
        val spanDays = ChronoUnit.DAYS.between(from, today) + 1
        return when (kind) {
            TrackKind.TIME -> {
                val rows = current.filter { it.trackingMode == TrackingMode.MINUTES.ordinal }.map { h ->
                    val days = scores.getValue(h.id).days.filter { it.day in range }
                    val done = days.sumOf { it.amount }
                    val goal = goalFor(h, days, spanDays)
                    TrackRow(h, ratio(done, goal), goal > 0 && done >= goal - 1e-9, compact(done) + " / " + compact(goal))
                }
                val done = rows.sumOf { r -> scores.getValue(r.habit.id).days.filter { it.day in range }.sumOf { it.amount } }
                val goal = current.filter { it.trackingMode == TrackingMode.MINUTES.ordinal }
                    .sumOf { h -> goalFor(h, scores.getValue(h.id).days.filter { it.day in range }, spanDays) }
                TrackUi(
                    kind,
                    TrackHead(
                        "${rows.count { it.met }} OF ${rows.size} GOAL${if (rows.size == 1) "" else "S"} MET",
                        durationWords(done),
                        "of ${durationWords(goal)} planned",
                        ratio(done, goal) ?: 0f,
                    ),
                    rows,
                )
            }
            TrackKind.COUNT -> {
                var sumDone = 0.0
                var sumGoal = 0.0
                val counts = current.filter { it.trackingMode == TrackingMode.COUNT.ordinal }
                val rows = counts.map { h ->
                    val days = scores.getValue(h.id).days.filter { it.day in range }
                    val done = days.sumOf { it.amount }
                    if (h.isAccumulating) {
                        val mine = events[h.id].orEmpty()
                        val added = mine.filter { it.day in range }.sumOf { it.amount }
                        val total = mine.sumOf { it.amount }
                        TrackRow(h, null, false, "+${Schedule.formatAmount(added)} · ${grouped(total)} total", line = "Running total · no target, no streak")
                    } else {
                        val goal = goalFor(h, days, spanDays)
                        sumDone += minOf(done, goal)
                        sumGoal += goal
                        TrackRow(h, ratio(done, goal), goal > 0 && done >= goal - 1e-9, "${Schedule.formatAmount(done)} / ${Schedule.formatAmount(goal)} ${h.unit.ifBlank { "times" }}")
                    }
                }
                val targeted = rows.filter { it.progress != null }
                TrackUi(
                    kind,
                    TrackHead(
                        "${targeted.count { it.met }} OF ${targeted.size} GOAL${if (targeted.size == 1) "" else "S"} MET",
                        if (sumGoal > 0) "${Math.round(sumDone * 100 / sumGoal)}%" else "—",
                        "of targets counted",
                        ratio(sumDone, sumGoal) ?: 0f,
                    ),
                    rows,
                )
            }
            TrackKind.CHECK -> {
                var kept = 0
                var owed = 0
                val rows = current.filter { it.trackingMode == TrackingMode.DONE.ordinal }.map { h ->
                    val score = scores.getValue(h.id)
                    val days = score.days.filter { it.day in range }
                    val k = days.count { it.isDone }
                    val periodic = h.frequencyMode == FrequencyMode.WEEKLY.ordinal || h.frequencyMode == FrequencyMode.MONTHLY.ordinal
                    val o = if (periodic) owedFor(h, spanDays) else days.count { it.isDone || it.state == DayState.MISSED }
                    kept += minOf(k, o)
                    owed += o
                    val left = weekLeft(h, score.days, book, today)
                    val onTrack = if (h.frequencyMode == FrequencyMode.WEEKLY.ordinal) {
                        left <= ChronoUnit.DAYS.between(today, today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))) + (if (keptOn(score.days, book.millis(today))) 0 else 1)
                    } else {
                        o == 0 || k >= o * 0.8
                    }
                    TrackRow(
                        habit = h,
                        progress = ratio(k.toDouble(), o.toDouble()),
                        met = onTrack,
                        value = "$k/$o",
                        line = checkRule(h, score.days, book, today, left),
                        dots = if (span == EffortSpan.WEEK) dots(score.days, book, today) else emptyList(),
                    )
                }
                TrackUi(
                    kind,
                    TrackHead(
                        "${rows.count { it.met }} OF ${rows.size} ON TRACK",
                        "$kept / $owed",
                        "check-ins kept so far",
                        ratio(kept.toDouble(), owed.toDouble()) ?: 0f,
                    ),
                    rows,
                )
            }
        }
    }

    /** The span's goal: target × planned days (so far), or the per-period count for N-times habits. */
    private fun goalFor(h: HabitEntity, days: List<DayScore>, spanDays: Long): Double {
        val target = maxOf(h.target, 1.0)
        val periodic = h.frequencyMode == FrequencyMode.WEEKLY.ordinal || h.frequencyMode == FrequencyMode.MONTHLY.ordinal
        val planned = if (periodic) {
            owedFor(h, spanDays)
        } else {
            days.distinctBy { it.day }.count { it.isDone || it.state == DayState.MISSED || it.state == DayState.OPEN }
        }
        return planned * target
    }

    private fun owedFor(h: HabitEntity, spanDays: Long): Int = when (h.frequencyMode) {
        FrequencyMode.WEEKLY.ordinal -> Math.ceil(maxOf(h.timesPerWeek, 1) * spanDays / 7.0).toInt()
        else -> Math.ceil(maxOf(h.timesPerMonth, 1) * spanDays / 30.44).toInt()
    }

    /** Check-ins still owed this calendar week, for an N-times-a-week habit. */
    private fun weekLeft(h: HabitEntity, days: List<DayScore>, book: PlanBook, today: LocalDate): Int {
        if (h.frequencyMode != FrequencyMode.WEEKLY.ordinal) return 0
        val monday = book.millis(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
        val kept = days.filter { it.day >= monday && it.isDone }.distinctBy { it.day }.size
        return (maxOf(h.timesPerWeek, 1) - kept).coerceAtLeast(0)
    }

    private fun keptOn(days: List<DayScore>, day: Long) = days.any { it.day == day && it.isDone }

    /** "Daily · 3 steps", "Daily · tonight still to come", "3 times a week · 1 left". */
    private fun checkRule(h: HabitEntity, days: List<DayScore>, book: PlanBook, today: LocalDate, left: Int): String {
        val base = frequencyWords(h)
        val todayMillis = book.millis(today)
        val open = days.any { it.day == todayMillis && it.state == DayState.OPEN }
        val suffix = when {
            h.frequencyMode == FrequencyMode.WEEKLY.ordinal -> if (left > 0) "$left left" else "done this week"
            open -> {
                val start = book.windowFor(h, todayMillis)?.startMinute
                if (start != null && start >= 17 * 60) "tonight still to come" else "still to come today"
            }
            hasChecklistFeature(h.stepsJson) -> {
                val n = com.chiraglabs.meru.data.decodeSteps(h.stepsJson).size
                "$n step${if (n == 1) "" else "s"}"
            }
            else -> null
        }
        return listOfNotNull(base, suffix).joinToString(" · ")
    }

    private fun frequencyWords(h: HabitEntity): String = when (h.frequencyMode) {
        FrequencyMode.WEEKDAYS.ordinal -> {
            val days = h.weekdays.split(",").mapNotNull { it.trim().toIntOrNull() }.sorted()
            when (days) {
                listOf(1, 2, 3, 4, 5) -> "Weekdays"
                listOf(6, 7) -> "Weekends"
                (1..7).toList() -> "Daily"
                else -> days.joinToString(", ") { DayOfWeek.of(it).getDisplayName(java.time.format.TextStyle.SHORT, Locale.US) }
            }
        }
        FrequencyMode.INTERVAL.ordinal -> "Every ${maxOf(h.intervalDays, 1)} days"
        FrequencyMode.WEEKLY.ordinal -> if (h.timesPerWeek <= 1) "Once a week" else "${h.timesPerWeek} times a week"
        FrequencyMode.MONTHLY.ordinal -> if (h.timesPerMonth <= 1) "Once a month" else "${h.timesPerMonth} times a month"
        else -> "Daily"
    }

    private fun dots(days: List<DayScore>, book: PlanBook, today: LocalDate): List<DotState> =
        (6 downTo 0).map { back ->
            val day = book.millis(today.minusDays(back.toLong()))
            val on = days.filter { it.day == day }
            when {
                on.any { it.isDone } -> DotState.KEPT
                on.any { it.state == DayState.MISSED } -> DotState.MISSED
                on.any { it.state == DayState.SKIPPED } -> DotState.REST
                else -> DotState.OPEN
            }
        }

    // ── Mala and milestone ──────────────────────────────────────────────

    /** Every kept or part-done day, archived habits too, is a bead; nothing is ever taken off. */
    private fun mala(scores: Collection<HabitScore>): MalaUi {
        val kept = scores.sumOf { s -> s.days.filter { it.isDone }.distinctBy { it.day }.size }
        val filled = kept % 108
        return MalaUi(filled = filled, number = kept / 108 + 1, toGo = 108 - filled)
    }

    /** The nearest milestone across practices: the one furthest along toward its next mark. */
    private fun milestone(habits: List<HabitEntity>, scores: Map<Long, HabitScore>, today: Long): MilestoneLine? {
        data class Candidate(val line: MilestoneLine, val progress: Double)
        val monthAgo = today - 27L * 86_400_000L
        return habits.mapNotNull { h ->
            val s = scores.getValue(h.id)
            val kind = pageKind(h)
            val kept = s.days.filter { it.isDone }.distinctBy { it.day }.size
            val total = if (kind == PageKind.CHECK) kept.toDouble() else s.days.sumOf { it.amount }
            val unit = h.unit.ifBlank { "times" }
            val list = milestonesFor(kind, s.best, kept, total, unit, h.target)
            val i = list.indexOfFirst { !it.reached }
            val next = list.getOrNull(i) ?: return@mapNotNull null
            val now = when (next.kind) {
                MilestoneKind.STREAK -> s.streak.toDouble()
                MilestoneKind.KEPT -> kept.toDouble()
                MilestoneKind.TOTAL -> total
            }
            val prev = if (next.kind == MilestoneKind.STREAK) 0.0 else list.take(i).filter { it.kind == next.kind }.maxOfOrNull { it.goal } ?: 0.0
            val last28 = s.days.filter { it.day >= monthAgo }
            val remaining = next.goal - now
            val (title, line) = when (next.kind) {
                MilestoneKind.STREAK -> {
                    val more = remaining.toInt()
                    "${next.big}-day streak" to "Now at ${s.streak}, $more more day${if (more == 1) "" else "s"} in a row"
                }
                MilestoneKind.KEPT -> {
                    val more = remaining.toInt()
                    val weeks = weeksToGo(remaining, last28.count { it.isDone } / 4.0)
                    "${next.big} days kept" to listOfNotNull("$more more day${if (more == 1) "" else "s"}", weeks).joinToString(", ")
                }
                MilestoneKind.TOTAL -> if (kind == PageKind.TIME) {
                    val sits = Math.ceil(remaining / maxOf(h.target, 1.0)).toInt()
                    "${(next.goal / 60).toInt()} hours" to
                        durationWords(remaining) + " to go" + if (sits > 0) ", about $sits more ${timeVerbs(h.icon, h.title).sessions}" else ""
                } else {
                    val weeks = weeksToGo(remaining, last28.sumOf { it.amount } / 4.0)
                    "${grouped(next.goal)} $unit" to listOfNotNull("${grouped(remaining)} to go", weeks?.removeSuffix(" to go")).joinToString(", ")
                }
            }
            Candidate(MilestoneLine(h, "${h.title} · $title", line), ((now - prev) / (next.goal - prev)).coerceIn(0.0, 1.0))
        }.maxByOrNull { it.progress }?.line
    }

    private fun pageKind(h: HabitEntity) = when (h.trackingMode) {
        TrackingMode.MINUTES.ordinal -> PageKind.TIME
        TrackingMode.COUNT.ordinal -> PageKind.COUNT
        else -> PageKind.CHECK
    }

    // ── What drifted ────────────────────────────────────────────────────

    /**
     * One suggestion: the practice whose starts, over the last 14 days, fell
     * outside its window on the same side at least three times, by 45 minutes
     * or more. A plan that already covers where it drifted to says nothing.
     */
    private fun drift(
        habits: List<HabitEntity>,
        scores: Map<Long, HabitScore>,
        book: PlanBook,
        moments: List<MomentEntity>,
        all: List<HabitEntity>,
        today: LocalDate,
        is24: Boolean,
    ): DriftUi? {
        val since = book.millis(today.minusDays(13))
        val tomorrow = book.millis(today.plusDays(1))
        data class Found(val h: HabitEntity, val starts: List<Int>, val late: Boolean)
        val found = habits.mapNotNull { h ->
            val plan = book.plannedWindowFor(h, tomorrow) ?: return@mapNotNull null
            val off = scores.getValue(h.id).days.filter { it.day >= since && it.isDone && it.startedAt != null && it.window != null }
                .mapNotNull { d ->
                    val m = book.minuteOf(d.startedAt!!, d.day)
                    val w = d.window!!
                    when {
                        m > w.endMinute -> m to true
                        m < w.startMinute -> m to false
                        else -> null
                    }
                }
            val late = off.count { it.second } >= off.count { !it.second }
            val side = off.filter { it.second == late }.map { it.first }.sorted()
            if (side.size < 3) return@mapNotNull null
            val median = side[side.size / 2]
            val away = if (late) median - plan.endMinute else plan.startMinute - median
            if (away < 45) return@mapNotNull null
            Found(h, side, late)
        }.maxByOrNull { it.starts.size } ?: return null

        val h = found.h
        val plan = book.plannedWindowFor(h, tomorrow)!!
        val lo = found.starts.first()
        val hi = found.starts.last()
        val median = found.starts[found.starts.size / 2]
        val headline = if (found.late) {
            "${h.title} slid to ${partOfDay(median)} on ${found.starts.size} days."
        } else {
            "${h.title} moved up to ${partOfDay(median)} on ${found.starts.size} days."
        }
        val between = if (lo == hi) "at ${clockWords(lo, is24)}" else "between " + clockRange(lo, hi, is24).replace("–", " and ")
        val detail = "Planned ${clockWords(plan.startMinute, is24)}; you started $between."
        val from = (minOf(plan.startMinute, lo) / 60 - 1).coerceAtLeast(0) * 60
        val to = ((maxOf(plan.endMinute, hi) + 59) / 60 + 1).coerceAtMost(24) * 60
        val labels = (0..3).map { i ->
            val m = ((from + (to - from) * i / 3.0) / 60).toInt() * 60
            m to clockWords(m, is24)
        }
        val move = lo / 30 * 30
        val words = planWords(h, book, moments, all, tomorrow, is24)
        return DriftUi(
            habit = h,
            headline = headline,
            detail = detail,
            planStart = plan.startMinute,
            planEnd = plan.endMinute,
            starts = found.starts,
            from = from,
            to = to,
            labels = labels,
            moveMinute = move,
            moveLabel = "Move ${h.title} to ${clockWords(move, is24)}",
            keepLabel = "Keep $words",
            movedText = "Done. From tomorrow, ${h.title} is planned at ${clockWords(move, is24)}.",
            keptText = "Kept $words. Meru won’t suggest this again this week.",
        )
    }

    private fun partOfDay(minute: Int) = when {
        minute < 5 * 60 -> "late night"
        minute < 12 * 60 -> "the morning"
        minute < 17 * 60 -> "the afternoon"
        minute < 21 * 60 -> "the evening"
        else -> "late night"
    }

    /** "after lunch", "before bedtime", "at 1:20 pm", "after Meditate". */
    private fun planWords(h: HabitEntity, book: PlanBook, moments: List<MomentEntity>, all: List<HabitEntity>, day: Long, is24: Boolean): String {
        val v = book.versionFor(h, day)
        return when (v.planKind) {
            PlanKind.MOMENT.ordinal -> {
                val name = moments.firstOrNull { it.id == v.momentId }?.name?.lowercase()
                when {
                    name == null -> "at ${clockWords(book.plannedWindowFor(h, day)?.startMinute ?: 0, is24)}"
                    (v.planMinute ?: 0) < 0 -> "before $name"
                    else -> "after $name"
                }
            }
            PlanKind.AFTER_HABIT.ordinal -> all.firstOrNull { it.id == v.afterHabitId }?.let { "after ${it.title}" }
                ?: "at ${clockWords(book.plannedWindowFor(h, day)?.startMinute ?: 0, is24)}"
            else -> "at ${clockWords(v.planMinute ?: book.plannedWindowFor(h, day)?.startMinute ?: 0, is24)}"
        }
    }

    // ── Weekly focus ────────────────────────────────────────────────────

    private fun focus(
        habits: List<HabitEntity>,
        scores: Map<Long, HabitScore>,
        book: PlanBook,
        today: LocalDate,
        nowMillis: Long,
        focusThis: String,
        focusLast: String,
        focusNext: String,
    ): FocusUi {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val minute = book.minuteOf(nowMillis, book.millis(today))
        val forNext = today.dayOfWeek == DayOfWeek.SUNDAY && minute >= 18 * 60
        fun weekWords(a: LocalDate, b: LocalDate): String? {
            val (on, done) = rate(habits, scores, book, a, b)
            return if (done == 0) null else "${Math.round(on * 100.0 / done)}% of planned sessions started on plan."
        }
        fun quoted(t: String) = "“" + t.trim().let { if (it.last() in ".!?") it else "$it." } + "”"
        val thisWeek = weekWords(monday, today)
        val lastWeek = weekWords(monday.minusWeeks(1), monday.minusDays(1))
        return if (forNext) {
            FocusUi(
                forNextWeek = true,
                targetWeek = book.millis(monday.plusWeeks(1)),
                text = focusNext,
                soFar = thisWeek?.let { "This week: $it" },
                before = listOfNotNull(focusThis.takeIf { it.isNotBlank() }?.let(::quoted), thisWeek).takeIf { it.isNotEmpty() }
                    ?.joinToString(" ", prefix = "This week: "),
            )
        } else {
            FocusUi(
                forNextWeek = false,
                targetWeek = book.millis(monday),
                text = focusThis,
                soFar = thisWeek?.let { "So far: $it" },
                before = listOfNotNull(focusLast.takeIf { it.isNotBlank() }?.let(::quoted), lastWeek).takeIf { it.isNotEmpty() }
                    ?.joinToString(" ", prefix = "Last week: "),
            )
        }
    }

    // ── Practices and history ───────────────────────────────────────────

    private fun practices(
        habits: List<HabitEntity>,
        scores: Map<Long, HabitScore>,
        sessions: Map<Long?, List<EffortSessionEntity>>,
        events: Map<Long, List<CountEventEntity>>,
    ): List<PracticeRow> {
        fun state(h: HabitEntity) = when {
            h.deleted -> PracticeState.ARCHIVED
            h.pausedAt != null -> PracticeState.PAUSED
            else -> PracticeState.LIVE
        }
        return habits.sortedWith(compareBy<HabitEntity> { state(it).ordinal }.thenBy { it.sortOrder }.thenBy { it.id }).map { h ->
            val days = scores.getValue(h.id).days
            val mine = events[h.id].orEmpty()
            val logged = if (h.isAccumulating) mine.filter { it.amount > 0 }.distinctBy { it.day }.size else days.filter { it.amount > 0 }.distinctBy { it.day }.size
            val metric = when {
                h.trackingMode == TrackingMode.MINUTES.ordinal -> {
                    val n = sessions[h.id].orEmpty().size.coerceAtLeast(logged)
                    "$n session${if (n == 1) "" else "s"} · ${durationWords(days.sumOf { it.amount })}"
                }
                h.trackingMode == TrackingMode.COUNT.ordinal ->
                    "${grouped(if (h.isAccumulating) mine.sumOf { it.amount } else days.sumOf { it.amount })} ${(h.unitLabel ?: h.unit).ifBlank { "times" }} · $logged day${if (logged == 1) "" else "s"}"
                else -> {
                    val kept = days.filter { it.isDone }.distinctBy { it.day }.size
                    "$kept day${if (kept == 1) "" else "s"} kept"
                }
            }
            val line = when (state(h)) {
                PracticeState.ARCHIVED -> "Archived · $logged day${if (logged == 1) "" else "s"} of history"
                PracticeState.PAUSED -> "Paused " + java.time.Instant.ofEpochMilli(h.pausedAt!!).atZone(java.time.ZoneId.systemDefault()).format(SHORT) + " · " + metric
                PracticeState.LIVE -> metric
            }
            PracticeRow(h, line, state(h))
        }
    }

    // ── Small words ─────────────────────────────────────────────────────

    /** "3h 30m", "45m", "2h": the board's compact form where a row has no room. */
    fun compact(minutes: Double): String {
        val total = Math.round(minutes).toInt()
        val h = total / 60
        val m = total % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    private fun pct(v: Double) = Math.round(v * 100).toInt()

    private fun ratio(a: Double, b: Double): Float? = if (b <= 0) null else (a / b).coerceIn(0.0, 1.0).toFloat()

    private val DayScore.isDone get() = state == DayState.KEPT || state == DayState.PART
}
