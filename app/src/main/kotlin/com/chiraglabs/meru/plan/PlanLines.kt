package com.chiraglabs.meru.plan

import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.ui.calendar.Busy
import com.chiraglabs.meru.ui.calendar.CalendarModel
import com.chiraglabs.meru.ui.calendar.Suggestion
import com.chiraglabs.meru.ui.calendar.clash
import com.chiraglabs.meru.ui.calendar.daysPhrase
import com.chiraglabs.meru.ui.calendar.lengthWords
import com.chiraglabs.meru.ui.calendar.long
import com.chiraglabs.meru.ui.calendar.untilWords
import java.time.LocalDate
import java.time.ZoneId

/** A row of the day on the planning page. */
sealed interface PlanLine {
    val key: String
    val from: Int
    val to: Int

    /** Work, or time they keep free. */
    data class Kept(override val key: String, val title: String, override val from: Int, override val to: Int) : PlanLine

    /** [from] is -1 for all day. [busy]: it takes up their time. */
    data class Event(val event: CalEvent, val title: String, val sub: String, override val from: Int, override val to: Int, val busy: Boolean) : PlanLine {
        override val key get() = event.key
    }

    /**
     * On the day already. No [thing]: it stays where it is, like a task due at that time. [late]: it keeps starting
     * later than this. [hit]: a meeting is over its usual time. [strong]: [sub] is something to look at.
     */
    data class There(
        override val key: String, val title: String, val sub: String, override val from: Int, override val to: Int,
        val thing: Thing? = null, val late: Suggestion? = null, val hit: com.chiraglabs.meru.ui.calendar.Clash? = null, val strong: Boolean = false,
    ) : PlanLine

    /** Suggested, not saved. */
    data class Draft(val placed: Placed, val title: String, val sub: String, val clash: Clash?) : PlanLine {
        override val key get() = placed.key
        override val from get() = placed.from
        override val to get() = placed.to
    }
}

/** What the page's bar runs over, and the times written under it. */
data class PlanBar(val from: Int, val to: Int, val labels: List<Int>) {
    companion object {
        fun of(seen: DaySeen): PlanBar {
            val day = seen.facts.day
            val from = if (day.today) day.now / HALF * HALF else minOf(CalendarModel.wake(seen.moments), day.taken.filter { it.what != What.GONE }.minOfOrNull { it.from } ?: DAY) / 60 * 60
            val end = maxOf(day.until, day.taken.filter { it.what == What.EVENT || it.what == What.TASK || it.what == What.HABIT }.maxOfOrNull { it.to } ?: 0, from + HALF)
            val to = minOf((end + HALF - 1) / HALF * HALF, DAY)
            val step = (to - from) / 3 / HALF.toDouble()
            val every = Math.round(step).toInt() * HALF
            return PlanBar(from, to, if (every < HALF) listOf(from, to) else listOf(from, from + every, from + 2 * every, to))
        }

        private const val HALF = 30
    }
}

/** The day in rows: what's there, and the draft among it. */
object PlanLines {

    /** [settled]: usual times they keep although a meeting is there. [kept]: habits they don't want later. */
    fun of(
        seen: DaySeen, draft: PlanDraft?, is24: Boolean, zone: ZoneId = ZoneId.systemDefault(),
        settled: Set<Pair<String, Int>> = emptySet(), kept: Set<String> = emptySet(),
    ): List<PlanLine> {
        val day = seen.facts.day
        val today = seen.now.toLocalDate()
        val things = seen.facts.things.associateBy { it.key }
        val there = draft?.there ?: day.taken
        val out = ArrayList<PlanLine>()

        for (e in seen.read.events) {
            if (!e.on(day.date, zone)) continue
            if (e.long) { out += PlanLine.Event(e, e.title, listOfNotNull(e.source.name, e.untilWords(day.date, zone)).joinToString(" · "), -1, -1, false); continue }
            val start = clock(e.begin, zone)
            val end = clock(e.end, zone)
            val from = if (start.toLocalDate() < day.date) 0 else start.hour * 60 + start.minute
            val to = if (end.toLocalDate() > day.date) DAY else end.hour * 60 + end.minute
            if (to <= day.now) continue
            val minutes = ((e.end - e.begin) / 60_000L).toInt()
            out += PlanLine.Event(e, e.title, listOfNotNull(e.source.name, lengthWords(minutes).takeIf { minutes > 0 }).joinToString(" · "), from, to, !e.free && to > from)
        }

        val busy = out.filterIsInstance<PlanLine.Event>().filter { it.busy }
        val used = there.filter { it.what == What.TASK || it.what == What.HABIT || it.what == What.TIMER }.map { it.key to (it.from to it.to) } + draft?.placed.orEmpty().map { it.key to (it.from to it.to) }
        for (t in there) {
            if (t.to <= day.now) continue
            when (t.what) {
                What.WORK, What.KEPT -> out += PlanLine.Kept(t.key, t.title, t.from, t.to)
                What.TIMER -> out += PlanLine.There(t.key, t.title, "The timer is on", t.from, t.to)
                What.TASK -> {
                    val minutes = seen.tasks[t.id]?.let { it.durationMinutes ?: it.plannedMinutes.takeIf { _ -> t.set } }
                    val sub = listOfNotNull("Task", if (t.set) "already set" else minutes?.let(::lengthWords)).joinToString(" · ")
                    out += there(t, t.title, sub, things[t.key], busy)
                }
                What.HABIT -> {
                    val h = seen.habits[t.id] ?: continue
                    val line = there(t, title(h, t.to - t.from), if (t.set) "Already set" else why(h, seen, zone), things[t.key], busy)
                    if (t.set || (t.key to t.from) in settled) { out += line; continue }
                    val events = busy.map { Busy(if (it.event.busyOnly) "a busy time" else it.title, it.from, it.to) }
                    val hit = clash(t.from, t.to - t.from, events, used.filter { it.first != t.key }.map { it.second }, maxOf(CalendarModel.wake(seen.moments), day.earliest), day.until)
                        ?.let { if (seen.facts.sure) it else it.copy(start = null) }
                    val late = if (hit != null || t.key in kept) null else CalendarModel.suggestion(h, seen.scores[h.id], seen.book, millis(day.date, zone), zone)?.takeIf { it.minute >= day.earliest }
                    out += line.copy(hit = hit, late = late)
                }
                What.EVENT, What.GONE -> Unit
            }
        }
        for (p in draft?.placed.orEmpty()) {
            val t = draft!!.thing(p.key) ?: continue
            out += PlanLine.Draft(p, seen.habits[p.id]?.takeIf { t.what == What.HABIT }?.let { title(it, p.minutes) } ?: t.title, PlanWords.sub(draft, p, today, is24), draft.clashes.firstOrNull { it.key == p.key })
        }
        return out.sortedWith(compareBy({ it.from }, { it is PlanLine.Draft }, { it is PlanLine.Draft && it.clash != null }, { it.to }, { it.key }))
    }

    /** Set for this day, and a meeting landed on it that there's no other time for. */
    private fun there(t: Taken, title: String, sub: String, thing: Thing?, busy: List<PlanLine.Event>): PlanLine.There {
        val over = if (thing?.rank == Rank.SET) busy.firstOrNull { it.from < t.to && it.to > t.from } else null
        return PlanLine.There(t.key, title, over?.let { "Overlaps " + if (it.event.busyOnly) "a busy time" else it.title } ?: sub, t.from, t.to, thing, strong = over != null)
    }

    /** "Meditate · 20 min" · "Read · 20 pages" · "Digital sunset" */
    fun title(h: HabitEntity, minutes: Int): String = when (h.trackingMode) {
        TrackingMode.MINUTES.ordinal -> "${h.title} · ${lengthWords(minutes)}"
        TrackingMode.COUNT.ordinal -> "${h.title} · ${amount(h)}"
        else -> h.title
    }

    /** "20 pages", for something that is counted. */
    fun amount(h: HabitEntity): String? =
        if (h.trackingMode == TrackingMode.COUNT.ordinal) "${Schedule.formatAmount(PlanScore.dayGoal(h))} ${h.unit.ifBlank { "times" }}" else null

    /** "After coffee" · "Before bedtime" · "Weekdays" */
    private fun why(h: HabitEntity, seen: DaySeen, zone: ZoneId): String = CalendarModel.anchorWords(
        h, seen.book, millis(seen.facts.day.date, zone), seen.moments.associate { it.id to it.name }, seen.habits.mapValues { it.value.title },
    )?.replaceFirstChar { it.uppercase() } ?: daysPhrase(h)

    private val Taken.id get() = key.substringAfter(':').toLongOrNull()
    private val Placed.id get() = key.substringAfter(':').toLongOrNull()
    private fun clock(at: Long, zone: ZoneId) = java.time.Instant.ofEpochMilli(at).atZone(zone)
    private fun millis(date: LocalDate, zone: ZoneId) = date.atStartOfDay(zone).toInstant().toEpochMilli()
}
