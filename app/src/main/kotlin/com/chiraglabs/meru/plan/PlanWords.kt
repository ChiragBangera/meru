package com.chiraglabs.meru.plan

import com.chiraglabs.meru.data.clockRange
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.calendar.lengthWords
import com.chiraglabs.meru.ui.today.leftWords
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What the planning page says. Only facts: what's free, why something is there, and why something isn't. */
object PlanWords {

    /** "2 h 30 m free before bed." */
    fun free(day: DayRoom, minutes: Int = day.minutes, gaps: Int = day.free.size): String {
        if (day.whole != null) return "${day.whole} takes up the whole day."
        val works = day.taken.any { it.what == What.WORK && it.to > day.now && it.to <= day.from }
        val where = if (works) "after work" else if (day.today) "before bed" else "on ${weekday(day.date)}"
        if (minutes == 0) return "No time free $where."
        if (minutes >= 60) return "${lengthWords(minutes)} free $where."
        val short = when (gaps) { 0, 1 -> ""; 2 -> ", in two short gaps"; else -> ", in $gaps short gaps" }
        return "$minutes minutes free $where$short."
    }

    /** "1 h 45 m planned, 45 m left open" */
    fun stat(d: PlanDraft, today: LocalDate): String {
        val overlaps = d.clashes.count { it.with != null }
        val passed = d.clashes.size - overlaps
        return when {
            overlaps > 0 -> if (overlaps == 1) "1 thing overlaps" else "$overlaps things overlap"
            passed > 0 -> if (passed == 1) "1 time has passed" else "$passed times have passed"
            d.planned == 0 && (d.free == 0 || d.waiting.isNotEmpty()) -> "No room left ${onDay(d.day.date, today)}"
            d.planned == 0 -> "Nothing planned, ${leftWords(d.free)} open"
            else -> "${leftWords(d.planned)} planned, ${if (d.left == 0) "nothing" else leftWords(d.left)} left open"
        }
    }

    /** The line under something in the draft. */
    fun sub(d: PlanDraft, p: Placed, today: LocalDate, is24: Boolean): String {
        val t = d.thing(p.key) ?: return ""
        val clash = d.clashes.firstOrNull { it.key == p.key }
        val amount = t.amount
        return when {
            clash?.with != null -> overlap(p, clash.with, is24)
            clash != null -> "That time has passed"
            p.hand -> "You put it here"
            p.why == Why.NEXT -> "The next gap that fits"
            t.what == What.TASK -> listOfNotNull(lengthWords(p.minutes), t.due?.let { due(it, today) } ?: "high priority".takeIf { t.high }).joinToString(" · ")
            p.why == Why.USUAL -> "Around when you usually start"
            amount != null && amount.byThen -> "${amount.done} of ${amount.of} min by then"
            amount != null && (amount.per != Per.DAY || amount.done > 0) -> "${amount.done} of ${amount.of} min done ${period(amount.per)}"
            else -> "The first gap that fits"
        }
    }

    private fun overlap(p: Placed, with: Taken, is24: Boolean) =
        if (with.from > p.from) "Runs into ${with.title} at ${clockWords(with.from, is24)}" else "Same time as ${with.title}"

    /** The same in full sentences, on its own sheet. */
    fun why(d: PlanDraft, p: Placed, today: LocalDate, is24: Boolean): String {
        val t = d.thing(p.key) ?: return ""
        val clash = d.clashes.firstOrNull { it.key == p.key }
        val all = if (p.minutes < 60) "all ${p.minutes} minutes" else "the whole ${lengthWords(p.minutes)}"
        val here = when {
            clash?.with != null -> overlap(p, clash.with, is24) + "."
            clash != null -> "That time has passed."
            p.hand -> "You put it here."
            p.why == Why.NEXT -> "It’s the next gap that fits $all."
            p.why == Why.USUAL -> "It’s around when you usually start."
            else -> "It’s the first gap that fits $all."
        }
        val a = t.amount
        val more = when {
            t.due != null -> "It’s ${due(t.due, today)}."
            a == null || a.done == 0 -> null
            a.byThen -> "You’ll have done ${a.done} of ${a.of} minutes by then."
            else -> "You’ve done ${a.done} of ${a.of} minutes ${period(a.per)}."
        }
        return listOfNotNull(here, more).joinToString(" ")
    }

    /** "Busy now starts at 8:15 pm, over Guitar practice.", when a meeting landed on the draft while it was open. */
    fun changed(d: PlanDraft, is24: Boolean): String? = d.clashes.firstOrNull { it.with?.what == What.EVENT }?.let { c ->
        "${c.with!!.title} now starts at ${clockWords(c.with.from, is24)}, over ${d.thing(c.key)?.title}."
    }

    /** Why it isn't in the plan, with the length it needs and the longest gap. */
    fun noRoom(w: Waiting, d: PlanDraft, today: LocalDate, is24: Boolean): String {
        val length = lengthWords(w.minutes)
        val pressing = w.thing.due?.takeIf { w.thing.rank == Rank.DUE }?.let { due(it, today).replaceFirstChar(Char::uppercase) }
        val needs = when {
            pressing != null -> "$pressing and needs $length."
            w.why == NoRoom.LONG && d.free >= w.minutes -> "Needs $length in one go."
            else -> "Needs $length."
        }
        val gap = when {
            w.why == NoRoom.OPEN -> "There’s room, but Meru leaves a quarter of your time open."
            w.gap == 0 -> if (w.why == NoRoom.LONG) "There’s no gap." else "There’s no gap left."
            w.why == NoRoom.LONG -> "The longest gap is ${lengthWords(w.gap)}."
            else -> "The longest gap left is ${lengthWords(w.gap)}."
        }
        val keeps = w.use?.let { "You keep ${clockRange(it.from, it.to, is24).replace("–", " to ")} free." }
        return listOfNotNull(needs, gap, keeps).joinToString(" ")
    }

    /** What can be done about it, the first being the best. */
    fun actions(w: Waiting, is24: Boolean): List<String> = listOfNotNull(
        when {
            w.use != null -> "Use ${clockWords(w.use.from, is24)}"
            w.why == NoRoom.OPEN -> "Plan it anyway"
            w.canAdd -> "Put it in first"
            w.part != null -> "Plan ${lengthWords(w.part)}" + if (w.thing.what == What.TASK) " of it" else ""
            else -> null
        },
    )

    /** "3 things have a time this evening" */
    fun set(placed: List<Placed>, date: LocalDate, today: LocalDate): String {
        val on = if (date == today && placed.all { it.from >= EVENING }) "this evening" else onDay(date, today)
        return (if (placed.size == 1) "1 thing has" else "${placed.size} things have") + " a time $on"
    }

    fun held(h: HeldBack, is24: Boolean): String = when (h.why) {
        Held.CLASH -> h.with?.let { if (it.what == What.EVENT) "${it.title} now starts at ${clockWords(it.from, is24)}" else "${it.title} is there now" }.orEmpty()
        Held.PASSED -> "${clockWords(h.placed.from, is24)} has passed"
        Held.GONE -> "It’s done or has changed"
    }

    /** Under "Add something". [amount] is what a counted habit is about, like "20 pages". */
    fun add(t: Thing, amount: String?, today: LocalDate): String {
        if (t.what == What.HABIT) return "Takes ${lengthWords(t.minutes ?: 0)} in a plan".let { if (amount == null) it else "$amount · " + it.replaceFirstChar(Char::lowercase) }
        return listOf(t.due?.format(DATE) ?: "No date", t.minutes?.let(::lengthWords) ?: "no length yet").joinToString(" · ")
    }

    /** Beside a task without a length. */
    fun unsized(t: Thing, today: LocalDate): String = t.due?.let { due(it, today).replaceFirstChar(Char::uppercase) } ?: if (t.high) "High priority" else "No date"

    /** "due tomorrow" · "due Thursday" · "due 29 Dec" · "2 days late" */
    fun due(date: LocalDate, today: LocalDate): String = when (val days = ChronoUnit.DAYS.between(today, date)) {
        0L -> "due today"
        1L -> "due tomorrow"
        -1L -> "1 day late"
        in 2L..6L -> "due ${weekday(date)}"
        else -> if (days < 0) "${-days} days late" else "due ${date.format(SHORT)}"
    }

    fun weekday(date: LocalDate): String = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())

    /** "today", "on Wednesday" */
    fun onDay(date: LocalDate, today: LocalDate): String = if (date == today) "today" else "on ${weekday(date)}"

    private fun period(per: Per) = when (per) { Per.DAY -> "today"; Per.WEEK -> "this week"; Per.MONTH -> "this month" }

    const val EVENING = 17 * 60
    private val DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())
    private val SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
}
