package com.chiraglabs.meru.ui.today

import kotlin.math.floor
import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TaskTime
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.data.timeOn
import com.chiraglabs.meru.data.pacedDoses
import com.chiraglabs.meru.ui.calendar.lengthWords
import com.chiraglabs.meru.ui.habits.DialKind
import com.chiraglabs.meru.ui.habits.HabitPlanInfo
import com.chiraglabs.meru.ui.habits.HabitRowUi
import com.chiraglabs.meru.ui.habits.durationWords
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Today (boards Main, TodayDark): everything planned for today on one rail by
// time of day. Done things fold into Earlier, things past their window wait
// in Still open, anything without a time sits in All day. This file only
// decides what goes where and what each line says; TodayScreen draws it.

enum class ItemKind { TIME, COUNT, CHECK, TOTAL, TASK }

/** The parts of the day the rail and the day bar are cut into. */
enum class DayPart(val label: String) {
    MORNING("Morning"),
    AFTERNOON("Afternoon"),
    EVENING("Evening"),
    ;

    companion object {
        fun of(minute: Int): DayPart = when {
            minute < NOON -> MORNING
            minute < EVENING_STARTS -> AFTERNOON
            else -> EVENING
        }
    }
}

const val NOON = 12 * 60
const val EVENING_STARTS = 17 * 60
const val NIGHT_STARTS = 22 * 60

data class TodayItem(
    /** "h:12" or "t:40": stable across days, used to pin a row while it settles. */
    val key: String,
    val kind: ItemKind,
    val title: String,
    val habit: HabitEntity? = null,
    val task: TaskEntity? = null,
    /** The time in the rail's column: when it's planned, or when it was kept. */
    val minute: Int? = null,
    val windowEnd: Int? = null,
    val done: Boolean = false,
    val onPlan: Boolean = false,
    val line: String = "",
    val progress: Float = 0f,
    val amount: Double = 0.0,
    val target: Double = 0.0,
    val running: Boolean = false,
    /** The featured card's line, where the eyebrow already gives the length: "Before shower". */
    val planLine: String = "",
)

sealed interface RailEntry {
    data class Item(val item: TodayItem, val featured: Boolean = false) : RailEntry
    data class Moment(val minute: Int, val name: String) : RailEntry
}

data class TodaySection(val part: DayPart, val showLabel: Boolean, val note: String?, val entries: List<RailEntry>)

enum class FeatureMode { DUE_NOW, UP_NEXT }

data class Featured(val key: String, val mode: FeatureMode, val inMinutes: Int)

enum class MarkState { KEPT, OPEN, NOW, LATE }

data class DayMark(val minute: Int, val square: Boolean, val state: MarkState, val habit: HabitEntity?)

data class DayBar(
    val part: DayPart,
    val nowMinute: Int,
    val kept: Int,
    val planned: Int,
    val leftMinutes: Int,
    val startMinute: Int,
    val endMinute: Int,
    val marks: List<DayMark>,
) {
    fun fraction(minute: Int): Float =
        ((minute - startMinute).toFloat() / (endMinute - startMinute).coerceAtLeast(1)).coerceIn(0f, 1f)
}

data class TodayUi(
    val dayBar: DayBar,
    val allDay: List<TodayItem>,
    val earlier: List<TodayItem>,
    val stillOpen: List<TodayItem>,
    val featured: Featured?,
    val sections: List<TodaySection>,
) {
    /** Whether a running timer has a row in sight (Earlier only while unfolded). */
    fun showsRun(earlierOpen: Boolean): Boolean =
        allDay.any { it.running } || stillOpen.any { it.running } ||
            (earlierOpen && earlier.any { it.running }) ||
            sections.any { sec -> sec.entries.any { it is RailEntry.Item && it.item.running } }

    /** "2 kept, both on plan" · "7 kept, 6 on plan". */
    val earlierWords: String
        get() {
            val n = earlier.size
            val m = earlier.count { it.onPlan }
            val plan = when {
                m == n && n == 1 -> "on plan"
                m == n && n == 2 -> "both on plan"
                m == n -> "all on plan"
                m == 0 -> "none on plan"
                else -> "$m on plan"
            }
            return "$n kept, $plan"
        }
}

/**
 * Today's times follow the phone (12 Nov 2026; before, always 24-hour by Build plan decision 3).
 * 24-hour, unpadded: 7:30 · 13:20 · 22:00. On a 12-hour phone a sentence reads "9:30 pm";
 * [short] is for the 40 dp rail column, the NOW pill and the day bar, where the part of
 * day is already on screen: 9:30 · 10:00.
 */
fun railClock(minute: Int, is24: Boolean = true, short: Boolean = false): String {
    val m = Math.floorMod(minute, 24 * 60)
    val mm = (m % 60).toString().padStart(2, '0')
    if (is24) return "${m / 60}:$mm"
    if (!short) return clockWords(m, false)
    val h12 = if ((m / 60) % 12 == 0) 12 else (m / 60) % 12
    return "$h12:$mm"
}

/** "15 h 18 m", "1 h", "40 m". */
fun leftWords(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> "$h h $m m"
        h > 0 -> "$h h"
        else -> "$m m"
    }
}

object TodayModel {

    fun build(
        rows: List<HabitRowUi>,
        plans: Map<Long, HabitPlanInfo>,
        moments: List<MomentEntity>,
        tasks: List<TaskEntity>,
        today: Long,
        nowMillis: Long,
        is24: Boolean,
        runningHabitId: Long? = null,
        /** Rows kept during this visit stay where they were until the next visit. */
        pinned: Set<String> = emptySet(),
        /** What a planned thing is in the way of, by its key: "overlaps a busy time". */
        overlaps: Map<String, String> = emptyMap(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): TodayUi {
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone).let { it.hour * 60 + it.minute }
        val tomorrow = Instant.ofEpochMilli(today).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        fun minuteOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).let { it.hour * 60 + it.minute }
        val momentById = moments.associateBy { it.id }

        val allDay = ArrayList<TodayItem>()
        val earlier = ArrayList<TodayItem>()
        val stillOpen = ArrayList<TodayItem>()
        val rail = ArrayList<TodayItem>()
        val marks = ArrayList<DayMark>()
        var kept = 0
        var planned = 0

        for (row in rows) {
            val h = row.habit
            val info = plans[h.id] ?: continue
            val state = info.today
            val weekly = h.frequencyMode == FrequencyMode.WEEKLY.ordinal || h.frequencyMode == FrequencyMode.MONTHLY.ordinal
            if (!h.isAccumulating) {
                if (state == null || (state == DayState.UNPLANNED && !(weekly && info.put)) || state == DayState.SKIPPED) continue
                // A weekly habit whose week is already met rests until Monday.
                if (weekly && info.dial == DialKind.REST && !row.doneToday) continue
            }
            val key = "h:${h.id}"
            val done = !h.isAccumulating && row.doneToday
            if (!h.isAccumulating) {
                planned++
                if (done) kept++
            }
            val dayScore = info.score.days.lastOrNull { it.day == today }
            val keptAt = dayScore?.startedAt?.takeIf { it in today until tomorrow }?.let(::minuteOf)
            val start = info.start
            val end = start?.let { s -> s + h.windowMinutes }
            val kind = when {
                h.isAccumulating -> ItemKind.TOTAL
                h.trackingMode == TrackingMode.MINUTES.ordinal -> ItemKind.TIME
                h.trackingMode == TrackingMode.COUNT.ordinal -> ItemKind.COUNT
                else -> ItemKind.CHECK
            }
            val amount = if (h.isAccumulating) info.todayAmount else row.todayEffort
            val base = TodayItem(
                key = key,
                kind = kind,
                title = h.title,
                habit = h,
                minute = start,
                windowEnd = end,
                done = done,
                onPlan = dayScore?.onPlan == true,
                progress = if (h.isAccumulating) (info.todayAmount / info.usualDay).toFloat().coerceIn(0f, 1f) else row.progress,
                amount = amount,
                target = row.effectiveTarget,
                running = runningHabitId == h.id,
                planLine = h.why.ifBlank {
                    listOfNotNull(anchorWords(info), start?.let { "on plan until " + clockWords(it + h.windowMinutes, is24) })
                        .joinToString(" · ").replaceFirstChar { it.uppercase() }
                },
            )
            val placedDone = done && key !in pinned
            val lateNow = !done && end != null && end < now
            when {
                h.isAccumulating || start == null || (weekly && !info.put) ->
                    allDay += base.copy(minute = null, line = allDayLine(row, info, is24, now))
                placedDone ->
                    earlier += base.copy(minute = keptAt ?: start, line = keptLine(row, base, keptAt ?: start, is24 = is24))
                lateNow ->
                    stillOpen += base.copy(line = stillOpenLine(row, info, is24))
                else ->
                    rail += base.copy(line = if (done) keptLine(row, base, keptAt ?: start, short = true) else railLine(row, info, is24))
            }
            if (start != null && !h.isAccumulating && (!weekly || info.put)) {
                marks += DayMark(start, square = false, state = when {
                    done -> MarkState.KEPT
                    lateNow -> MarkState.LATE
                    else -> MarkState.OPEN
                }, habit = h)
            }
        }

        val date = Instant.ofEpochMilli(today).atZone(zone).toLocalDate()
        for (t in tasks) {
            val time = t.timeOn(date, date, zone) ?: continue
            if (t.done && (t.completedAt ?: 0L) !in today until tomorrow) continue
            val key = "t:${t.id}"
            val minute = time.minute
            val base = TodayItem(
                key = key,
                kind = ItemKind.TASK,
                title = t.title,
                task = t,
                minute = minute,
                done = t.done,
                onPlan = true,
                line = if (time.planned) plannedLine(t, time, date, zone) else taskLine(t),
            )
            val doneAt = t.completedAt?.let(::minuteOf)
            when {
                minute == null -> allDay += base
                t.done && key !in pinned -> earlier += base.copy(minute = doneAt ?: minute, line = "Done " + railClock(doneAt ?: minute, is24))
                !t.done && minute < now -> stillOpen += base
                else -> rail += base
            }
            if (minute != null) {
                marks += DayMark(minute, square = true, state = when {
                    t.done -> MarkState.KEPT
                    minute < now -> MarkState.LATE
                    else -> MarkState.OPEN
                }, habit = null)
            }
        }

        // What it overlaps matters more than the rest of its line, and the line is short.
        fun with(line: String, more: String) = line.substringBefore(" · ").let { if (it.isBlank()) more.replaceFirstChar { c -> c.uppercase() } else "$it · $more" }
        rail.replaceAll { item -> overlaps[item.key]?.takeIf { !item.done }?.let { item.copy(line = with(item.line, it), planLine = with(item.line, it)) } ?: item }

        // The featured card: what's due right now, else the next thing up.
        rail.sortWith(compareBy({ it.minute ?: Int.MAX_VALUE }, { it.title.lowercase() }))
        val open = rail.filter { !it.done }
        val dueNow = open.firstOrNull { val s = it.minute ?: return@firstOrNull false; s <= now && now <= (it.windowEnd ?: s) }
        val featured = when {
            dueNow != null -> Featured(dueNow.key, FeatureMode.DUE_NOW, 0)
            else -> open.firstOrNull { (it.minute ?: -1) > now }?.let { Featured(it.key, FeatureMode.UP_NEXT, it.minute!! - now) }
        }
        // A pinned, just-kept card keeps its place as the featured one.
        val shownFeatured = featured ?: rail.firstOrNull { it.done && it.key in pinned }?.let { Featured(it.key, FeatureMode.DUE_NOW, 0) }

        // The featured card leads the rail; anything else still in its window follows.
        val ordered = buildList {
            shownFeatured?.let { f -> rail.firstOrNull { it.key == f.key }?.let(::add) }
            rail.filter { it.key != shownFeatured?.key }.forEach(::add)
        }

        val usedMoments = rows.mapNotNull { r -> plans[r.habit.id]?.momentId?.takeIf { _ -> ordered.any { it.key == "h:${r.habit.id}" } } }
            .toSet()
            .mapNotNull { momentById[it] }
            .filter { it.minuteOfDay > now }

        val nowPart = DayPart.of(now)
        val sections = DayPart.entries.mapNotNull { part ->
            val items = ordered.filter { DayPart.of(it.minute ?: now) == part }
            if (items.isEmpty()) return@mapNotNull null
            val anchors = usedMoments.filter { DayPart.of(it.minuteOfDay) == part }
            val entries = buildList<RailEntry> {
                val leading = items.firstOrNull()?.takeIf { it.key == shownFeatured?.key }
                if (leading != null) add(RailEntry.Item(leading, featured = true))
                val rest = items.filter { it !== leading }
                val merged = (rest.map { (it.minute ?: 0) to RailEntry.Item(it) } + anchors.map { it.minuteOfDay to RailEntry.Moment(it.minuteOfDay, it.name) })
                    .sortedWith(compareBy({ it.first }, { if (it.second is RailEntry.Moment) 0 else 1 }))
                merged.forEach { add(it.second) }
            }
            val habitAnchors = items.map { it.habit?.let { h -> plans[h.id] } }
            val note = if (items.all { it.habit != null } && habitAnchors.all { it?.anchor != null && it.afterHabitId == null } &&
                habitAnchors.map { it!!.anchor to it.anchorBefore }.distinct().size == 1
            ) {
                val a = habitAnchors.first()!!
                "· " + (if (a.anchorBefore) "before " else "after ") + a.anchor
            } else {
                null
            }
            TodaySection(part, showLabel = part != nowPart, note = note, entries = entries)
        }

        val startMinute = moments.minOfOrNull { it.minuteOfDay }?.let { (it / 60) * 60 } ?: (6 * 60)
        val endMinute = moments.maxOfOrNull { it.minuteOfDay }?.let { ((it + 59) / 60) * 60 }?.coerceAtLeast(startMinute + 60) ?: (23 * 60)
        val bar = DayBar(
            part = nowPart,
            nowMinute = now,
            kept = kept,
            planned = planned,
            leftMinutes = (endMinute - now).coerceAtLeast(0),
            startMinute = startMinute,
            endMinute = endMinute,
            marks = emptyList(),
        )
        val dueKey = featured?.takeIf { it.mode == FeatureMode.DUE_NOW }?.key
        val placedMarks = marks.map { m ->
            val isDue = dueKey != null && m.habit != null && "h:${m.habit.id}" == dueKey
            m.copy(state = if (isDue) MarkState.NOW else m.state)
        }

        return TodayUi(
            dayBar = bar.copy(marks = placedMarks),
            allDay = allDay.sortedWith(compareBy({ it.done }, { it.title.lowercase() })),
            earlier = earlier.sortedBy { it.minute ?: 0 },
            stillOpen = stillOpen.sortedBy { it.minute ?: 0 },
            featured = shownFeatured,
            sections = sections,
        )
    }

    private fun unit(h: HabitEntity) = h.unit.ifBlank { "times" }

    private fun anchorWords(info: HabitPlanInfo): String? = info.anchor?.let { (if (info.anchorBefore) "before " else "after ") + it }

    /** "6 of 20": minutes read whole (a 6 m 15 s sit is 6), counts as logged. */
    private fun amountOf(row: HabitRowUi): String {
        val done = if (row.habit.trackingMode == TrackingMode.MINUTES.ordinal) floor(row.todayEffort) else row.todayEffort
        return "${Schedule.formatAmount(done)} of ${Schedule.formatAmount(row.effectiveTarget)}"
    }

    /** Water: "3 of 8 glasses · next around 9 am" · "All 8 glasses · goal met". */
    fun allDayLine(row: HabitRowUi, info: HabitPlanInfo, is24: Boolean, now: Int): String {
        val h = row.habit
        if (h.isAccumulating) {
            return "${Schedule.formatAmount(info.todayAmount)} today · ${Schedule.formatAmount(info.lifetime)} total"
        }
        val weekly = h.frequencyMode == FrequencyMode.WEEKLY.ordinal
        return when (h.trackingMode) {
            TrackingMode.COUNT.ordinal -> if (row.doneToday) {
                "All ${Schedule.formatAmount(row.effectiveTarget)} ${unit(h)} · goal met"
            } else {
                val next = pacedDoses(h).firstOrNull { it.first > now }?.first
                listOfNotNull(
                    "${amountOf(row)} ${unit(h)}",
                    next?.let { "next around " + clockWords(it, is24) },
                    if (weekly) "${info.keptThisWeek} of ${info.plannedThisWeek} this week" else null,
                ).joinToString(" · ")
            }
            TrackingMode.MINUTES.ordinal -> if (row.doneToday) {
                "${durationWords(row.todayEffort)} · goal met"
            } else {
                "${amountOf(row)} min" + if (weekly) " · ${info.keptThisWeek} of ${info.plannedThisWeek} this week" else " · any time today"
            }
            else -> when {
                row.doneToday -> "Kept today"
                weekly -> "${info.keptThisWeek} of ${info.plannedThisWeek} this week"
                else -> h.why.ifBlank { "Any time today" }
            }
        }
    }

    /** Deep work: "50 min · on plan until 10:10 am"; Read: "0 of 20 pages · after lunch"; Sunset: its why. */
    fun railLine(row: HabitRowUi, info: HabitPlanInfo, is24: Boolean): String {
        val h = row.habit
        val until = info.start?.let { "on plan until " + clockWords(it + h.windowMinutes, is24) }
        return when (h.trackingMode) {
            TrackingMode.MINUTES.ordinal -> listOfNotNull(
                if (row.todayEffort > 0) "${amountOf(row)} min" else durationWords(row.effectiveTarget),
                until,
            ).joinToString(" · ")
            TrackingMode.COUNT.ordinal -> listOfNotNull("${amountOf(row)} ${unit(h)}", anchorWords(info) ?: until).joinToString(" · ")
            else -> h.why.ifBlank {
                listOfNotNull(
                    anchorWords(info)?.replaceFirstChar { it.uppercase() },
                    row.steps.takeIf { it.isNotEmpty() }?.let { s -> "${s.count { it.done }} of ${s.size} steps" },
                ).joinToString(" · ").ifBlank { until?.replaceFirstChar { it.uppercase() } ?: "" }
            }
        }
    }

    /** Read: "6 of 20 pages · planned after lunch". */
    fun stillOpenLine(row: HabitRowUi, info: HabitPlanInfo, is24: Boolean = true): String {
        val h = row.habit
        val planned = "planned " + (anchorWords(info) ?: info.start?.let { railClock(it, is24) } ?: "today")
        return when (h.trackingMode) {
            TrackingMode.MINUTES.ordinal -> "${amountOf(row)} min · $planned"
            TrackingMode.COUNT.ordinal -> "${amountOf(row)} ${unit(h)} · $planned"
            else -> planned.replaceFirstChar { it.uppercase() }
        }
    }

    /** "Kept 6:42 · on plan · 20 min" · "Kept 7:04 · on plan · 3 of 3 steps". */
    fun keptLine(row: HabitRowUi, item: TodayItem, at: Int?, short: Boolean = false, is24: Boolean = true): String {
        val h = row.habit
        val what = when (h.trackingMode) {
            TrackingMode.MINUTES.ordinal -> durationWords(row.todayEffort)
            TrackingMode.COUNT.ordinal -> "${Schedule.formatAmount(row.todayEffort)} ${unit(h)}"
            else -> row.steps.takeIf { it.isNotEmpty() }?.let { s -> "${s.count { it.done }} of ${s.size} steps" }
        }
        val plan = if (item.onPlan) "on plan" else "off plan"
        return if (short) {
            listOfNotNull(what, "kept, $plan").joinToString(" · ")
        } else {
            listOfNotNull(at?.let { "Kept " + railClock(it, is24) } ?: "Kept", plan, what).joinToString(" · ")
        }
    }

    /** "Task · ask about the trip dates": the first line of the notes, if any. */
    fun plannedLine(t: TaskEntity, time: TaskTime, today: LocalDate, zone: ZoneId): String {
        val due = t.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        return listOfNotNull(
            "Task",
            time.minutes?.let(::lengthWords),
            due?.let { d ->
                when (d) {
                    today -> "due today"
                    today.plusDays(1) -> "due tomorrow"
                    else -> "due " + d.format(java.time.format.DateTimeFormatter.ofPattern(if (kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(today, d)) < 7) "EEE" else "d MMM", java.util.Locale.getDefault()))
                }
            },
        ).joinToString(" · ")
    }

    fun taskLine(t: TaskEntity): String =
        listOfNotNull("Task", t.notes.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: t.durationMinutes?.let(::lengthWords)).joinToString(" · ")
}
