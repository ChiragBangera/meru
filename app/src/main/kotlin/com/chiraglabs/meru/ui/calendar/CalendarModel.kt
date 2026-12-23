package com.chiraglabs.meru.ui.calendar

import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.data.DayScore
import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitScore
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.PlanOverrideEntity
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.PlanWindow
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockRange
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.data.timeOn
import com.chiraglabs.meru.data.pacedDoses
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

// Calendar (boards CalendarDay, CalendarWeekPlan, CalendarMonth, CalendarMove,
// PlanTomorrow): what each day holds and how it went. Everything here is
// pure; the screens draw it. Past days and today read the scores (so a day
// shows exactly what strength and streaks counted); later days read the plan.

/** How a practice went on a day, as the boards mark it. */
enum class Mark { KEPT, NOW, PLANNED, MISSED, REST, OFF }

/** One arc of a day ring: on plan (saffron), off plan, missed, or rest / still planned. */
enum class Arc { ON_PLAN, OFF_PLAN, MISSED, PLANNED }

/** One habit on one day. */
data class HabitDay(
    val habit: HabitEntity,
    val day: Long,
    /** The window it was (or is) planned for; null for any time. */
    val window: PlanWindow?,
    val mark: Mark,
    val onPlan: Boolean = false,
    /** Minute of the first start that day. */
    val startedMinute: Int? = null,
    val amount: Double = 0.0,
) {
    val arc: Arc
        get() = when (mark) {
            Mark.KEPT -> if (onPlan) Arc.ON_PLAN else Arc.OFF_PLAN
            Mark.MISSED -> Arc.MISSED
            else -> Arc.PLANNED
        }
}

enum class BlockLook { KEPT, NOW, PLANNED, MISSED, TASK, TASK_DONE, OVERDUE, EXTRA, EVENT }

/** A block on the Day timeline, drawn from [from] to [to] (minutes of the day). */
data class DayBlock(
    val key: String,
    val title: String,
    val from: Int,
    val to: Int,
    val look: BlockLook,
    val meta: String,
    val habit: HabitEntity? = null,
    val task: TaskEntity? = null,
    val event: CalEvent? = null,
    /** Time habits that are live get a Start button. */
    val startable: Boolean = false,
    /** What can be held and dragged to another time: planned habits, open tasks, and events Meru may change. */
    val movable: Boolean = false,
)

data class AllDayRow(
    val key: String,
    val title: String,
    val meta: String,
    val habit: HabitEntity? = null,
    val task: TaskEntity? = null,
    val event: CalEvent? = null,
    val kept: Boolean = false,
    /** 0..1 for a count's progress bar; null draws no bar. */
    val progress: Float? = null,
    /** How it is painted, the same as Week and Month. */
    val look: ItemLook = if (task != null) ItemLook.TASK else ItemLook.PLANNED,
)

data class DayMoment(val minute: Int, val name: String)

/** A stretch of the Day timeline. Day draws one, to scale; [fold] is kept for the Timeline maths. */
data class Segment(val from: Int, val to: Int, val fold: Boolean)

data class StripDay(val day: Long, val letter: String, val number: Int, val arcs: List<Arc>, val today: Boolean, val selected: Boolean)

data class LiveWindow(val from: Int, val to: Int, val habit: HabitEntity)

data class StartDot(val minute: Int, val habit: HabitEntity)

data class CalendarDayUi(
    val day: Long,
    /** "Thursday, 22 October": the date line under the switch (board Day). */
    val title: String,
    /** "3 KEPT · 4 TO GO · 1 MISSED", or "5 PLANNED" on a later day. */
    val kicker: String,
    val strip: List<StripDay>,
    val allDay: List<AllDayRow>,
    val blocks: List<DayBlock>,
    val moments: List<DayMoment>,
    val segments: List<Segment>,
    /** Only for today. */
    val nowMinute: Int?,
    val live: LiveWindow?,
    val starts: List<StartDot>,
    /** Hours with nothing in them, now or later. Empty unless every chosen Google calendar was read. */
    val free: List<Gap> = emptyList(),
)

/** Where each minute sits on the Day timeline: open stretches at [pxPerMinute], folds at [foldPx]. */
class Timeline(
    val segments: List<Segment>,
    val pxPerMinute: Float,
    val foldPx: Float,
    val topPad: Float = 10f,
    /** The shortest block (two lines of text): 36 dp, taller at large font sizes. */
    val minBlock: Float = 36f,
) {
    private val tops: List<Float> = buildList {
        var y = topPad
        segments.forEach { s -> add(y); y += if (s.fold) foldPx else (s.to - s.from) * pxPerMinute }
    }
    val height: Float = (tops.lastOrNull() ?: topPad) + (segments.lastOrNull()?.let { if (it.fold) foldPx else (it.to - it.from) * pxPerMinute } ?: 0f) + topPad

    fun top(index: Int): Float = tops[index]

    /** Y of [minute]; inside a fold, the fold's middle. */
    fun y(minute: Int): Float {
        val open = segments.indexOfFirst { !it.fold && minute >= it.from && minute <= it.to }
        if (open >= 0) return tops[open] + (minute - segments[open].from) * pxPerMinute
        val any = segments.indexOfFirst { minute >= it.from && minute <= it.to }
        if (any >= 0) return tops[any] + foldPx / 2
        return if (segments.isNotEmpty() && minute < segments.first().from) topPad else height - topPad
    }

    /** The minute at [y] inside an open stretch, or null over a fold. */
    fun minuteAt(y: Float): Int? {
        val i = tops.indexOfLast { it <= y }.coerceAtLeast(0)
        val s = segments.getOrNull(i) ?: return null
        if (s.fold) return null
        return (s.from + ((y - tops[i]) / pxPerMinute).toInt()).coerceIn(s.from, s.to)
    }
}

/** How one thing on a day reads in Week and Month (the same looks Day's blocks use). */
enum class ItemLook { KEPT, NOW, PLANNED, MISSED, TASK, TASK_DONE, OVERDUE, EVENT }

/** One habit, task or event on a day, for Week's columns and Month's cells. [minute] is null for any time. */
data class CalItem(
    val key: String,
    val title: String,
    val minute: Int?,
    val look: ItemLook,
    val habit: HabitEntity? = null,
    val task: TaskEntity? = null,
    val event: CalEvent? = null,
    /** A repeating task's later day: not a task row yet, it opens the task it repeats. */
    val preview: Boolean = false,
)

/** A Week column: the day's head, a dot for each habit, then its tasks and events in time order. [nowAt] is where today's now line sits among [chips]. */
data class WeekColumn(
    val day: Long,
    val label: String,
    val number: Int,
    val today: Boolean,
    val past: Boolean,
    val items: List<CalItem>,
    val nowAt: Int?,
) {
    val habits get() = items.filter { it.habit != null }
    val chips get() = items.chips
}

/** What gets a line of its own in Week and Month: tasks and events, without the long events, which are bars. */
val List<CalItem>.chips get() = filter { it.habit == null && it.event?.long != true }

/** A long event across a week's columns [from] to [to]. */
data class EventBar(val event: CalEvent, val from: Int, val to: Int, val row: Int, val startsBefore: Boolean, val goesOn: Boolean)

data class CalendarWeekUi(val title: String, val kicker: String, val columns: List<WeekColumn>, val bars: List<EventBar> = emptyList())

data class MonthCell(
    val day: Long,
    val number: Int,
    val inMonth: Boolean,
    val today: Boolean,
    val past: Boolean,
    val items: List<CalItem>,
    /** The ring around its number: how the day's habits went. */
    val arcs: List<Arc> = emptyList(),
)

/** [bars] has one list for each week of [cells]. */
data class CalendarMonthUi(val title: String, val kicker: String, val cells: List<MonthCell>, val bars: List<List<EventBar>> = emptyList())

/** Drift check (CalendarMove): the last five planned starts against the window. */
data class Drift(val starts: List<Int>, val lastLate: Int?, val axisFrom: Int, val axisTo: Int, val window: PlanWindow?, val movedYesterday: Int?)

/** Plan tomorrow: a habit that keeps starting later than planned. */
data class Suggestion(val minute: Int, val late: Int, val of: Int, val usualStart: Int)

object CalendarModel {

    /** One habit on one day. Null when it has nothing to do with that day. */
    fun habitDay(
        habit: HabitEntity,
        day: Long,
        today: Long,
        nowMinute: Int,
        book: PlanBook,
        score: HabitScore?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): HabitDay? {
        if (habit.deleted || habit.isAccumulating) return null
        val weekly = habit.frequencyMode == FrequencyMode.WEEKLY.ordinal || habit.frequencyMode == FrequencyMode.MONTHLY.ordinal
        if (day <= today) {
            val d: DayScore = score?.days?.firstOrNull { it.day == day } ?: return null
            val started = d.startedAt?.let { minuteOf(it, day, zone) }
            val mark = when (d.state) {
                DayState.KEPT, DayState.PART -> Mark.KEPT
                DayState.MISSED -> Mark.MISSED
                DayState.SKIPPED -> Mark.REST
                DayState.OPEN -> if (day == today && d.window != null && nowMinute in d.window.startMinute..d.window.endMinute) Mark.NOW else Mark.PLANNED
                DayState.UNPLANNED -> if (weekly) Mark.PLANNED else return null
            }
            // A weekly habit has no fixed day: it shows where it was kept, or where it was put for the day.
            if (weekly && mark != Mark.KEPT) {
                val put = book.overrideFor(habit.id, day) ?: return null
                if (day < today) return null
                val w = PlanWindow(put.minute, habit.windowMinutes)
                return HabitDay(habit, day, w, if (nowMinute in w.startMinute..w.endMinute) Mark.NOW else Mark.PLANNED)
            }
            return HabitDay(habit, day, d.window, mark, d.onPlan, started, d.amount)
        }
        if (weekly) {
            val put = book.overrideFor(habit.id, day) ?: return null
            return HabitDay(habit, day, PlanWindow(put.minute, habit.windowMinutes), Mark.PLANNED)
        }
        if (!PlanScore.isPlannedOn(habit, day, book)) return null
        val paused = habit.pausedAt != null && (habit.resumeAt == null || day < habit.resumeAt)
        val rest = paused || book.isRestDay(habit.id, day)
        return HabitDay(habit, day, book.windowFor(habit, day), if (rest) Mark.REST else Mark.PLANNED)
    }

    /** How many days a monthly goal still needs in the month of [day]; 0 for any other habit. */
    fun monthLeft(habit: HabitEntity, score: HabitScore?, day: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        if (habit.frequencyMode != FrequencyMode.MONTHLY.ordinal) return 0
        fun month(at: Long) = java.time.YearMonth.from(Instant.ofEpochMilli(at).atZone(zone))
        val kept = score?.days.orEmpty().count { (it.state == DayState.KEPT || it.state == DayState.PART) && month(it.day) == month(day) }
        return maxOf(maxOf(habit.timesPerMonth, 1) - kept, 0)
    }

    fun habitDays(
        habits: List<HabitEntity>,
        day: Long,
        today: Long,
        nowMinute: Int,
        book: PlanBook,
        scores: Map<Long, HabitScore>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<HabitDay> = habits.mapNotNull { habitDay(it, day, today, nowMinute, book, scores[it.id], zone) }
        .sortedWith(compareBy({ it.window?.startMinute ?: Int.MAX_VALUE }, { it.habit.sortOrder }, { it.habit.title.lowercase() }))

    /** A day's ring: one arc per practice planned (rest days count as still planned). */
    fun arcs(days: List<HabitDay>): List<Arc> = days.map { it.arc }

    // ── Day ──────────────────────────────────────────────────────────────

    fun day(
        habits: List<HabitEntity>,
        scores: Map<Long, HabitScore>,
        book: PlanBook,
        moments: List<MomentEntity>,
        tasks: List<TaskEntity>,
        day: Long,
        today: Long,
        nowMillis: Long,
        is24: Boolean,
        /** Today's amount per habit, for all-day lines (Water: 3 of 8). */
        todayAmounts: Map<Long, Double> = emptyMap(),
        zone: ZoneId = ZoneId.systemDefault(),
        google: CalendarRead = CalendarRead(Access.NONE),
    ): CalendarDayUi {
        val nowMinute = minuteOf(nowMillis, today, zone)
        val isToday = day == today
        val list = habitDays(habits, day, today, nowMinute, book, scores, zone)
        val momentName = moments.associate { it.id to it.name }
        val titles = habits.associate { it.id to it.title }

        val allDay = ArrayList<AllDayRow>()
        val blocks = ArrayList<DayBlock>()
        val starts = ArrayList<StartDot>()
        var live: LiveWindow? = null
        for (hd in list) {
            val h = hd.habit
            val w = hd.window
            if (hd.mark == Mark.REST) continue
            if (w == null) {
                val amount = if (isToday) todayAmounts[h.id] ?: hd.amount else hd.amount
                allDay += AllDayRow(
                    key = "h:${h.id}",
                    title = h.title,
                    meta = allDayMeta(h, amount, hd.mark, if (isToday) nowMinute else null, is24),
                    habit = h,
                    kept = hd.mark == Mark.KEPT,
                    progress = if (h.trackingMode != TrackingMode.DONE.ordinal) (amount / PlanScore.dayGoal(h)).toFloat().coerceIn(0f, 1f) else null,
                    look = when (hd.mark) {
                        Mark.KEPT -> ItemLook.KEPT
                        Mark.MISSED -> ItemLook.MISSED
                        else -> ItemLook.PLANNED
                    },
                )
                continue
            }
            val from = w.startMinute
            val put = book.overrideFor(h.id, day)
            val to = minOf(from + blockMinutes(h, put), 24 * 60)
            val look = when (hd.mark) {
                Mark.KEPT -> BlockLook.KEPT
                Mark.NOW -> BlockLook.NOW
                Mark.MISSED -> BlockLook.MISSED
                else -> BlockLook.PLANNED
            }
            if (hd.mark == Mark.KEPT) hd.startedMinute?.takeIf { it in 0 until 24 * 60 }?.let { starts += StartDot(it, h) }
            if (hd.mark == Mark.NOW) live = LiveWindow(w.startMinute, w.endMinute, h)
            blocks += DayBlock(
                key = "h:${h.id}",
                title = h.title,
                from = from,
                to = to,
                look = look,
                meta = blockMeta(h, hd, w, book, momentName, titles, if (isToday) nowMinute else null, isToday && hd.mark == Mark.PLANNED && w.endMinute < nowMinute, is24),
                habit = h,
                startable = hd.mark == Mark.NOW && h.trackingMode == TrackingMode.MINUTES.ordinal,
                movable = hd.mark == Mark.PLANNED || hd.mark == Mark.NOW,
            )
        }
        // Second sessions added from the calendar.
        val habitsById = habits.associateBy { it.id }
        for (x in book.extrasOn(day)) {
            val h = habitsById[x.habitId] ?: continue
            if (h.deleted) continue
            blocks += DayBlock(
                key = "x:${h.id}",
                title = h.title,
                from = x.minute,
                to = x.minute + x.durationMinutes.coerceAtLeast(10),
                look = BlockLook.EXTRA,
                meta = clockRange(x.minute, x.minute + x.durationMinutes.coerceAtLeast(10), is24) + " · second session",
                habit = h,
            )
        }

        val tomorrow = nextDay(day, zone)
        val date = localDate(day, zone)
        val thisDay = localDate(today, zone)
        for (t in tasks) {
            val due = t.dueAt
            val time = t.timeOn(date, thisDay, zone)
            val preview = time == null
            // A repeating task's later days show as previews of the task itself.
            if (preview && (due == null || t.done || due >= day || day < today || !repeatsOn(t, date, zone))) continue
            val key = if (preview) "r:${t.id}:$day" else "t:${t.id}"
            val overdue = !preview && !t.done && day < today
            // A preview comes at the time it's due.
            val m = if (time != null) time.minute else if (t.allDay || due == null) null else Instant.ofEpochMilli(due).atZone(zone).let { it.hour * 60 + it.minute }
            if (m == null) {
                allDay += AllDayRow(
                    key = key,
                    title = t.title,
                    meta = when {
                        t.done -> "Task · done"
                        overdue -> "Task · overdue"
                        preview -> "Task · repeats"
                        else -> "Task · any time"
                    },
                    task = t,
                    kept = t.done && !preview,
                    look = when {
                        preview -> ItemLook.TASK
                        t.done -> ItemLook.TASK_DONE
                        overdue -> ItemLook.OVERDUE
                        else -> ItemLook.TASK
                    },
                )
                continue
            }
            val len = time?.minutes ?: t.durationMinutes ?: DEFAULT_TASK_MINUTES
            blocks += DayBlock(
                key = key,
                title = t.title,
                from = m,
                to = minOf(m + len, 24 * 60),
                look = when {
                    preview -> BlockLook.TASK
                    t.done -> BlockLook.TASK_DONE
                    overdue -> BlockLook.OVERDUE
                    else -> BlockLook.TASK
                },
                meta = taskMeta(t, m, len, is24) + if (overdue) " · overdue" else "",
                task = t,
                movable = !preview && !t.done,
            )
        }
        val events = google.events.filter { it.on(date, zone) }
        for (e in events) {
            if (e.long) {
                allDay += AllDayRow(e.key, e.title, e.untilWords(date, zone) ?: e.source.name, event = e, look = ItemLook.EVENT)
                continue
            }
            val from = if (e.firstDate(zone) < date) 0 else minuteOf(e.begin, day, zone)
            blocks += DayBlock(
                key = e.key,
                title = e.title,
                from = from,
                // The clock going back can put an end before its start.
                to = maxOf(from, if (e.lastDate(zone) > date || e.end >= tomorrow) 24 * 60 else minuteOf(e.end, day, zone)),
                look = BlockLook.EVENT,
                meta = e.timeWords(is24, zone) + " · " + e.source.name,
                event = e,
                movable = e.source.canEdit && !e.busyOnly && e.rule.isNullOrBlank() && e.firstDate(zone) == e.lastDate(zone),
            )
        }
        blocks.sortWith(compareBy({ it.from }, { it.title.lowercase() }))

        // Moments the day's habits are planned around, like Today's rail.
        val usedMoments = list.mapNotNull { hd ->
            val v = book.versionFor(hd.habit, day)
            v.momentId.takeIf { v.planKind == PlanKind.MOMENT.ordinal && hd.mark != Mark.REST }
        }.toSet()
        val dayMoments = moments.filter { it.id in usedMoments }.map { DayMoment(it.minuteOfDay, it.name) }.sortedBy { it.minute }

        val segments = segments(
            blocks = blocks.map { it.from to it.to } + listOfNotNull(live?.let { it.from to it.to }),
            moments = dayMoments.map { it.minute },
            now = nowMinute.takeIf { isToday },
            // 5 am to midnight, earlier if a moment is (Day board).
            dayStart = minOf(DAY_START, moments.minOfOrNull { (it.minuteOfDay / 60) * 60 } ?: DAY_START),
            dayEnd = 24 * 60,
        )

        val kicker = dayKicker(list, day, today, tasks.count { it.timeOn(date, thisDay, zone) != null }, events.size)

        // Free time is said only when nothing is missing, so it's never a guess.
        val awayAllDay = events.any { it.long && !it.free }
        val free = if (google.access != Access.ON || !google.complete || awayAllDay || day < today) emptyList() else freeGaps(
            busy = blocks.filter { it.event?.free != true }.map { it.from to it.to },
            from = maxOf(wake(moments), if (isToday) (nowMinute + 14) / 15 * 15 else 0),
            until = bed(moments),
        )

        return CalendarDayUi(
            day = day,
            title = longDate(day, zone),
            kicker = kicker,
            strip = strip(habits, scores, book, day, today, nowMinute, zone),
            allDay = allDay.sortedWith(compareBy({ if (it.habit != null) 0 else if (it.event != null) 1 else 2 }, { it.title.lowercase() })),
            blocks = blocks,
            moments = dayMoments,
            segments = segments,
            nowMinute = nowMinute.takeIf { isToday },
            live = live,
            starts = starts,
            free = free,
        )
    }

    /** The day runs from the first moment to the last: waking up to bedtime, unless someone has set neither. */
    fun wake(moments: List<MomentEntity>): Int = minOf(moments.minOfOrNull { it.minuteOfDay } ?: (7 * 60), 9 * 60)
    fun bed(moments: List<MomentEntity>): Int = maxOf(moments.maxOfOrNull { it.minuteOfDay } ?: (22 * 60), 21 * 60)

    private fun eventCount(n: Int) = when (n) { 0 -> null; 1 -> "1 event"; else -> "$n events" }

    /**
     * The Day kicker: "3 KEPT · 4 TO GO · 1 MISSED" (and tasks) for today and
     * past days, "5 PLANNED" for later ones, "NOTHING PLANNED" for an empty day.
     */
    fun dayKicker(list: List<HabitDay>, day: Long, today: Long, tasks: Int, events: Int = 0): String {
        val live = list.filter { it.mark != Mark.REST && it.mark != Mark.OFF }
        val kept = live.count { it.mark == Mark.KEPT }
        val missed = live.count { it.mark == Mark.MISSED }
        val toGo = live.count { it.mark == Mark.PLANNED || it.mark == Mark.NOW }
        val taskWords = when (tasks) { 0 -> null; 1 -> "1 task"; else -> "$tasks tasks" }
        val parts = if (day > today) {
            listOfNotNull(if (live.isNotEmpty()) "${live.size} planned" else null, taskWords, eventCount(events))
        } else {
            listOfNotNull(
                if (kept > 0 || day < today) "$kept kept" else null,
                if (toGo > 0 && day == today) "$toGo to go" else null,
                if (missed > 0) "$missed missed" else null,
                taskWords,
                eventCount(events),
            )
        }
        return parts.ifEmpty { listOf("nothing planned") }.joinToString(" · ").uppercase(Locale.getDefault())
    }

    /** "Thu 22 October", for the small top. */
    fun barDate(day: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        localDate(day, zone).format(DateTimeFormatter.ofPattern("EEE d MMMM", Locale.getDefault()))

    /** "Thursday, 22 October" (the year too when it isn't this one). */
    fun longDate(day: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val d = localDate(day, zone)
        val pattern = if (d.year == LocalDate.now(zone).year) "EEEE, d MMMM" else "EEEE, d MMMM yyyy"
        return d.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
    }

    /** "both on plan" · "all on plan" · "3 on plan" · "none on plan". */
    fun onPlanWords(kept: Int, onPlan: Int): String = when {
        onPlan == kept && kept == 1 -> "on plan"
        onPlan == kept && kept == 2 -> "both on plan"
        onPlan == kept -> "all on plan"
        onPlan == 0 -> "none on plan"
        else -> "$onPlan on plan"
    }

    /**
     * The Day timeline's span: one stretch drawn to scale, every hour the same
     * height, so any time can be tapped. It runs from [dayStart] (or the hour
     * before anything earlier) to [dayEnd] (or the hour after anything later).
     */
    fun segments(blocks: List<Pair<Int, Int>>, moments: List<Int>, now: Int?, dayStart: Int, dayEnd: Int): List<Segment> {
        val starts = blocks.map { it.first } + moments + listOfNotNull(now)
        val ends = blocks.map { it.second } + moments + listOfNotNull(now)
        val start = minOf(dayStart, starts.minOrNull()?.let { ((it - 10).coerceAtLeast(0) / 60) * 60 } ?: dayStart).coerceAtLeast(0)
        val end = maxOf(dayEnd, ends.maxOrNull()?.let { ((it + 10 + 59) / 60) * 60 } ?: dayEnd).coerceAtMost(24 * 60)
        return listOf(Segment(start, end, fold = false))
    }

    private fun allDayMeta(h: HabitEntity, amount: Double, mark: Mark, nowMinute: Int?, is24: Boolean): String {
        val unit = h.unit.ifBlank { "times" }
        val goal = PlanScore.dayGoal(h)
        return when (h.trackingMode) {
            TrackingMode.COUNT.ordinal -> {
                val head = "${Schedule.formatAmount(amount)} of ${Schedule.formatAmount(goal)} $unit"
                if (mark == Mark.KEPT) return "All ${Schedule.formatAmount(goal)} $unit · goal met"
                if (nowMinute == null) return if (mark == Mark.MISSED) "$head · missed" else head
                // "+2 by 11 am": what the pace asks for by the next dose time.
                var due = 0
                val next = pacedDoses(h).firstOrNull { (minute, dose) -> due += dose; minute > nowMinute }
                if (next != null && due > amount) "$head · +${Schedule.formatAmount(due - amount)} by ${clockWords(next.first, is24)}" else head
            }
            TrackingMode.MINUTES.ordinal ->
                if (mark == Mark.KEPT) "${Schedule.formatAmount(amount)} min · goal met" else "${Schedule.formatAmount(Math.floor(amount))} of ${Schedule.formatAmount(goal)} min · any time"
            else -> when (mark) {
                Mark.KEPT -> "Kept"
                Mark.MISSED -> "Missed"
                else -> h.why.ifBlank { "Any time" }
            }
        }
    }

    /** "6:40–7 am · started 6:42 · on plan" · "9:30–10:20 am · hold to move" · "10 pm · before bed". */
    private fun blockMeta(
        h: HabitEntity,
        hd: HabitDay,
        w: PlanWindow,
        book: PlanBook,
        momentName: Map<Long, String>,
        titles: Map<Long, String>,
        nowMinute: Int?,
        late: Boolean,
        is24: Boolean,
    ): String {
        val len = blockMinutes(h, book.overrideFor(h.id, hd.day))
        val span = clockRange(w.startMinute, w.startMinute + len, is24)
        return when (hd.mark) {
            Mark.KEPT -> listOfNotNull(span, hd.startedMinute?.let { "started " + shortClock(it, is24) }, if (hd.onPlan) "on plan" else "off plan").joinToString(" · ")
            Mark.NOW -> listOfNotNull(
                lengthWords(h),
                "on plan until " + shortClock(w.endMinute, is24),
                nowMinute?.let { "${(w.endMinute - it).coerceAtLeast(0)} min left" },
            ).joinToString(" · ")
            Mark.MISSED -> "$span · missed"
            else -> when {
                late -> "$span · still open"
                h.trackingMode == TrackingMode.MINUTES.ordinal -> "$span · hold to move"
                h.trackingMode == TrackingMode.COUNT.ordinal -> "$span · ${Schedule.formatAmount(PlanScore.dayGoal(h))} ${h.unit.ifBlank { "times" }}"
                else -> clockWords(w.startMinute, is24) + " · " + (anchorWords(h, book, hd.day, momentName, titles) ?: h.why.ifBlank { "hold to move" })
            }
        }
    }

    /** "after coffee" · "before bedtime" · "after Meditate"; null for a clock plan. */
    fun anchorWords(h: HabitEntity, book: PlanBook, day: Long, momentName: Map<Long, String>, titles: Map<Long, String> = emptyMap()): String? {
        val v = book.versionFor(h, day)
        return when (v.planKind) {
            PlanKind.MOMENT.ordinal -> v.momentId?.let { momentName[it] }?.let { (if ((v.planMinute ?: 0) < 0) "before " else "after ") + it.lowercase() }
            PlanKind.AFTER_HABIT.ordinal -> v.afterHabitId?.let { titles[it] }?.let { "after $it" }
            else -> null
        }
    }

    private fun lengthWords(h: HabitEntity): String? = when (h.trackingMode) {
        TrackingMode.MINUTES.ordinal -> "${PlanScore.dayGoal(h).toInt()} min"
        TrackingMode.COUNT.ordinal -> "${Schedule.formatAmount(PlanScore.dayGoal(h))} ${h.unit.ifBlank { "times" }}"
        else -> null
    }

    /** "6 pm · task · monthly" · "7:30 pm · task". */
    fun taskMeta(t: TaskEntity, minute: Int, len: Int, is24: Boolean): String = listOfNotNull(
        if (len > DEFAULT_TASK_MINUTES) clockRange(minute, minute + len, is24) else clockWords(minute, is24),
        if (t.done) "task · done" else "task",
        repeatWords(t),
    ).joinToString(" · ")

    private fun repeatWords(t: TaskEntity): String? {
        t.recurAfterDays?.let { return "every $it days" }
        val r = t.recurrence ?: return null
        return when {
            "FREQ=DAILY" in r -> "daily"
            "FREQ=WEEKLY" in r -> "weekly"
            "FREQ=MONTHLY" in r -> "monthly"
            "FREQ=YEARLY" in r -> "yearly"
            else -> null
        }
    }

    // ── Week and Month: every habit and task, named ─────────────────────

    /** Everything on [day] in time order, any-time things first. Rest days are left out. */
    fun items(
        habits: List<HabitEntity>,
        scores: Map<Long, HabitScore>,
        book: PlanBook,
        tasks: List<TaskEntity>,
        day: Long,
        today: Long,
        nowMinute: Int,
        zone: ZoneId = ZoneId.systemDefault(),
        google: CalendarRead = CalendarRead(Access.NONE),
    ): List<CalItem> {
        val out = ArrayList<CalItem>()
        for (hd in habitDays(habits, day, today, nowMinute, book, scores, zone)) {
            val look = when (hd.mark) {
                Mark.KEPT -> ItemLook.KEPT
                Mark.NOW -> ItemLook.NOW
                Mark.MISSED -> ItemLook.MISSED
                Mark.REST, Mark.OFF -> continue
                Mark.PLANNED -> ItemLook.PLANNED
            }
            out += CalItem("h:${hd.habit.id}", hd.habit.title, hd.window?.startMinute, look, habit = hd.habit)
        }
        val byId = habits.associateBy { it.id }
        for (x in book.extrasOn(day)) {
            val h = byId[x.habitId]?.takeIf { !it.deleted } ?: continue
            out += CalItem("x:${h.id}", h.title, x.minute, ItemLook.PLANNED, habit = h)
        }
        val date = localDate(day, zone)
        val thisDay = localDate(today, zone)
        for (t in tasks) {
            val time = t.timeOn(date, thisDay, zone)
            val due = t.dueAt
            if (time != null) {
                val look = when {
                    t.done -> ItemLook.TASK_DONE
                    day < today -> ItemLook.OVERDUE
                    else -> ItemLook.TASK
                }
                out += CalItem("t:${t.id}", t.title, time.minute, look, task = t)
            } else if (due != null && !t.done && due < day && day >= today && repeatsOn(t, date, zone)) {
                // A repeating task's later days: the next copy only exists once this one is ticked,
                // so they show as previews that open the task itself.
                val at = Instant.ofEpochMilli(due).atZone(zone)
                out += CalItem("r:${t.id}:$day", t.title, if (t.allDay) null else at.hour * 60 + at.minute, ItemLook.TASK, task = t, preview = true)
            }
        }
        for (e in google.events) if (e.on(date, zone)) {
            out += CalItem(e.key, e.title, if (e.long) null else if (e.firstDate(zone) < date) 0 else minuteOf(e.begin, day, zone), ItemLook.EVENT, event = e)
        }
        return out.sortedWith(compareBy({ it.minute ?: -1 }, { it.task != null }, { it.title.lowercase() }))
    }

    /** Whether open task [t] (due before [date]) comes round again on [date] by its repeat. */
    fun repeatsOn(t: TaskEntity, date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val due = t.dueAt ?: return false
        val repeat = com.chiraglabs.meru.data.TaskRepeat.of(t) ?: return false
        if (repeat.freq == com.chiraglabs.meru.data.TaskRepeat.Freq.AFTER) return false
        val anchor = Instant.ofEpochMilli(due).atZone(zone).toLocalDate()
        if (!date.isAfter(anchor) || !repeat.matches(date, anchor)) return false
        // COUNT is how many are left, this one included.
        val left = repeat.count ?: return true
        if (left <= 1) return false
        return date in repeat.copy(count = null).upcoming(anchor, anchor.plusDays(1), left - 1)
    }

    /** The long events of seven [days], as bars. */
    private fun bars(days: List<LocalDate>, google: CalendarRead, zone: ZoneId): List<EventBar> {
        val first = days.first()
        val last = days.last()
        val long = google.events.filter { it.long && it.firstDate(zone) <= last && it.lastDate(zone) >= first }.associateBy { it.key }
        val spans = long.map { (key, e) -> Span(key, days.indexOf(maxOf(e.firstDate(zone), first)), days.indexOf(minOf(e.lastDate(zone), last))) }
        val rows = bars(spans)
        return spans.map { s ->
            val e = long.getValue(s.key)
            EventBar(e, s.from, s.to, rows.getValue(s.key), e.firstDate(zone) < first, e.lastDate(zone) > last)
        }.sortedWith(compareBy({ it.row }, { it.from }))
    }

    /** "12 of 14 kept · 3 tasks · 5 events" over (day, item) pairs; what's to go only while nothing is due yet. */
    private fun countWords(items: List<Pair<Long, CalItem>>, today: Long): String {
        val habitsOnly = items.filter { it.second.habit != null }
        val kept = habitsOnly.count { it.second.look == ItemLook.KEPT }
        val due = kept + habitsOnly.count { it.second.look == ItemLook.MISSED }
        val toGo = habitsOnly.count { (d, i) -> (i.look == ItemLook.PLANNED || i.look == ItemLook.NOW) && d >= today }
        val tasks = items.count { it.second.task != null }
        // A holiday across the week is one event.
        val events = items.mapNotNull { it.second.event?.key }.toSet().size
        return listOfNotNull(
            if (due > 0) "$kept of $due kept" else null,
            if (toGo > 0 && due == 0) "$toGo to go" else null,
            when (tasks) { 0 -> null; 1 -> "1 task"; else -> "$tasks tasks" },
            eventCount(events),
        ).joinToString(" · ").uppercase(Locale.getDefault())
    }

    /** "19 – 25 October" · "28 September – 4 October" · "29 December 2026 – 4 January 2027". */
    fun weekRange(first: LocalDate, last: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String {
        fun month(d: LocalDate) = d.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())
        val thisYear = LocalDate.now(zone).year
        return when {
            first.year != last.year -> "${first.dayOfMonth} ${month(first)} ${first.year} – ${last.dayOfMonth} ${month(last)} ${last.year}"
            first.month != last.month -> "${first.dayOfMonth} ${month(first)} – ${last.dayOfMonth} ${month(last)}" + if (last.year != thisYear) " ${last.year}" else ""
            else -> "${first.dayOfMonth} – ${last.dayOfMonth} ${month(last)}" + if (last.year != thisYear) " ${last.year}" else ""
        }
    }

    /** Week (board Week A): seven columns, Monday first, each listing its day. */
    fun week(
        habits: List<HabitEntity>,
        scores: Map<Long, HabitScore>,
        book: PlanBook,
        tasks: List<TaskEntity>,
        selected: Long,
        today: Long,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        google: CalendarRead = CalendarRead(Access.NONE),
    ): CalendarWeekUi {
        val nowMinute = minuteOf(nowMillis, today, zone)
        val days = weekDays(selected, zone)
        val columns = days.map { d ->
            val list = items(habits, scores, book, tasks, d, today, nowMinute, zone, google)
            val nowAt = if (d == today) list.chips.indexOfFirst { it.minute != null && it.minute >= nowMinute }.let { if (it < 0) list.chips.size else it } else null
            val date = localDate(d, zone)
            WeekColumn(d, date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), date.dayOfMonth, d == today, d < today, list, nowAt)
        }
        val first = localDate(days.first(), zone)
        val last = localDate(days.last(), zone)
        val words = countWords(columns.flatMap { c -> c.items.map { c.day to it } }, today)
        return CalendarWeekUi(weekRange(first, last, zone), words.ifEmpty { "NOTHING PLANNED" }, columns, bars(days.map { localDate(it, zone) }, google, zone))
    }

    /** Month (board Month A): Monday-first weeks, each day listing everything on it. */
    fun month(
        habits: List<HabitEntity>,
        scores: Map<Long, HabitScore>,
        book: PlanBook,
        tasks: List<TaskEntity>,
        monthOf: Long,
        today: Long,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        google: CalendarRead = CalendarRead(Access.NONE),
    ): CalendarMonthUi {
        val nowMinute = minuteOf(nowMillis, today, zone)
        val first = localDate(monthOf, zone).withDayOfMonth(1)
        val gridStart = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val last = first.with(TemporalAdjusters.lastDayOfMonth())
        val gridEnd = last.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        val cells = ArrayList<MonthCell>()
        var d = gridStart
        while (!d.isAfter(gridEnd)) {
            val day = d.atStartOfDay(zone).toInstant().toEpochMilli()
            val inMonth = d.month == first.month
            val list = if (inMonth) items(habits, scores, book, tasks, day, today, nowMinute, zone, google) else emptyList()
            cells += MonthCell(day, d.dayOfMonth, inMonth, day == today, day < today, list, if (inMonth) arcs(habitDays(habits, day, today, nowMinute, book, scores, zone)) else emptyList())
            d = d.plusDays(1)
        }
        val monthName = first.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault()) + " " + first.year
        val all = cells.flatMap { c -> c.items.map { c.day to it } }
        // A month's tasks and events are too many to be news: how the habits went is.
        val words = countWords(all.filter { it.second.habit != null }, today).ifEmpty { countWords(all, today) }
        val bars = cells.chunked(7).map { week -> bars(week.map { localDate(it.day, zone) }, google, zone) }
        return CalendarMonthUi(monthName, words.ifEmpty { "NOTHING PLANNED" }, cells, bars)
    }

    // ── Strip (the week of rings above the Day timeline) ────────────────

    fun strip(
        habits: List<HabitEntity>,
        scores: Map<Long, HabitScore>,
        book: PlanBook,
        selected: Long,
        today: Long,
        nowMinute: Int,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<StripDay> = weekDays(selected, zone).map { d ->
        StripDay(d, letter(d, zone), localDate(d, zone).dayOfMonth, arcs(habitDays(habits, d, today, nowMinute, book, scores, zone)), d == today, d == selected)
    }

    // ── Move: drift check ────────────────────────────────────────────────

    /**
     * The last five planned days before [day] that had a start, against the
     * current window, on an axis around them; and whether yesterday was moved
     * too (a one-day override), and to when.
     */
    fun drift(habit: HabitEntity, score: HabitScore?, book: PlanBook, day: Long, proposed: Int, zone: ZoneId = ZoneId.systemDefault()): Drift {
        val past = score?.days.orEmpty()
            .filter { it.day < day && it.startedAt != null && (it.state == DayState.KEPT || it.state == DayState.PART) }
            .distinctBy { it.day }
            .takeLast(5)
        val starts = past.map { minuteOf(it.startedAt!!, it.day, zone) }
        val window = book.plannedWindowFor(habit, day)
        // The axis is about the window and the new start; a far-off start
        // (an evening session) widens it by an hour at most and is drawn at its edge.
        val core = listOfNotNull(window?.startMinute, window?.endMinute, proposed)
        val lo = minOf(core.min(), starts.minOrNull()?.coerceAtLeast(core.min() - 60) ?: core.min())
        val hi = maxOf(core.max(), starts.maxOrNull()?.coerceAtMost(core.max() + 60) ?: core.max())
        val from = (lo - 30).let { (it / 30) * 30 }.coerceAtLeast(0)
        val to = ((hi + 30 + 29) / 30 * 30).coerceAtMost(24 * 60)
        val yesterday = previousDay(day, zone)
        val moved = book.overrideFor(habit.id, yesterday)?.minute
        val lastLate = starts.lastOrNull()?.takeIf { s -> window != null && s > window.endMinute }
        return Drift(starts, lastLate, from, maxOf(to, from + 60), window, moved)
    }

    // ── Plan tomorrow ────────────────────────────────────────────────────

    /**
     * A habit that started after its window on most recent days: of the last
     * six planned days with a start, four or more began late. Suggests the
     * usual start, rounded to the quarter hour.
     */
    fun suggestion(habit: HabitEntity, score: HabitScore?, book: PlanBook, day: Long, zone: ZoneId = ZoneId.systemDefault()): Suggestion? {
        val window = book.plannedWindowFor(habit, day) ?: return null
        val recent = score?.days.orEmpty()
            .filter { it.day < day && it.startedAt != null && it.window != null && (it.state == DayState.KEPT || it.state == DayState.PART) }
            .distinctBy { it.day }
            .takeLast(6)
        if (recent.size < 6) return null
        val late = recent.filter { minuteOf(it.startedAt!!, it.day, zone) > it.window!!.endMinute }
        if (late.size < 4) return null
        val lateStarts = late.map { minuteOf(it.startedAt!!, it.day, zone) }.sorted()
        val usual = lateStarts[lateStarts.size / 2]
        // The quarter hour at or before the usual start, so starting then lands inside the new window.
        val rounded = (usual / 15) * 15
        if (rounded <= window.endMinute) return null
        // "after 9:30 pm": the earliest of the late starts, to the quarter hour below.
        val after = (lateStarts.first() / 15) * 15
        return Suggestion(minute = rounded.coerceAtMost(24 * 60 - 15), late = late.size, of = recent.size, usualStart = after)
    }

    // ── Words and dates ──────────────────────────────────────────────────

    /** Where the Day timeline starts unless something is earlier. */
    const val DAY_START = 5 * 60

    /**
     * How long a habit's block is drawn: its goal for time habits, 20 minutes
     * for counts and check-offs (the boards' Read 1:20–1:40, Digital sunset
     * 10–10:20). Plans still chain on PlanBook.lengthMinutes.
     */
    fun displayMinutes(h: HabitEntity): Int =
        if (h.trackingMode == TrackingMode.MINUTES.ordinal) PlanScore.dayGoal(h).toInt().coerceAtLeast(5) else DEFAULT_TASK_MINUTES

    /** [displayMinutes], or the length [put] has for this one day. */
    fun blockMinutes(h: HabitEntity, put: PlanOverrideEntity?): Int =
        put?.durationMinutes?.takeIf { it >= 5 && (h.trackingMode == TrackingMode.MINUTES.ordinal || it != MOVED_BY_HAND) } ?: displayMinutes(h)

    /** What a check-off or count gets when it's dragged (PlanBook.lengthMinutes): no length anyone chose. */
    private const val MOVED_BY_HAND = 10
    const val DEFAULT_TASK_MINUTES = 20

    /** "6:42" on a 12-hour phone, "06:42" on a 24-hour one (meta lines drop am/pm, as the boards do). */
    fun shortClock(minute: Int, is24: Boolean): String =
        if (is24) clockWords(minute, true) else clockWords(minute).removeSuffix(" am").removeSuffix(" pm").let { if (it == "noon") "12" else it }

    fun dayLabel(day: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        localDate(day, zone).format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))

    fun dayLabelMixed(day: Long, zone: ZoneId = ZoneId.systemDefault()): String = dayLabel(day, zone)

    fun weekDays(day: Long, zone: ZoneId = ZoneId.systemDefault()): List<Long> {
        val monday = localDate(day, zone).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return (0L..6L).map { monday.plusDays(it).atStartOfDay(zone).toInstant().toEpochMilli() }
    }

    fun letter(day: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        localDate(day, zone).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault())

    fun localDate(day: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(day).atZone(zone).toLocalDate()

    fun nextDay(day: Long, zone: ZoneId = ZoneId.systemDefault()): Long = localDate(day, zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    fun previousDay(day: Long, zone: ZoneId = ZoneId.systemDefault()): Long = localDate(day, zone).minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    fun plusDays(day: Long, n: Long, zone: ZoneId = ZoneId.systemDefault()): Long = localDate(day, zone).plusDays(n).atStartOfDay(zone).toInstant().toEpochMilli()

    fun plusMonths(day: Long, n: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        localDate(day, zone).plusMonths(n).withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()

    fun minuteOf(epochMillis: Long, day: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        val at = Instant.ofEpochMilli(epochMillis).atZone(zone)
        val d = localDate(day, zone)
        if (at.toLocalDate() != d) return if (at.toLocalDate().isBefore(d)) 0 else 24 * 60 - 1
        return at.hour * 60 + at.minute
    }
}
