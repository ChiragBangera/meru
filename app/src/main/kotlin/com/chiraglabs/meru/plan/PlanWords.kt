package com.chiraglabs.meru.plan

import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.calendar.lengthWords
import com.chiraglabs.meru.ui.today.leftWords
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What planning says, on screen and by voice. Only facts: what's free, why something is there, and why something isn't. */
object PlanWords {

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
            t.what == What.TASK -> listOfNotNull(lengthWords(p.minutes), t.due?.let { due(it, today, d.day.date) } ?: "high priority".takeIf { t.high }).joinToString(" · ")
            p.why == Why.USUAL -> "Around when you usually start"
            amount != null && amount.byThen -> "${amount.done} of ${amount.of} min by then"
            amount != null && (amount.per != Per.DAY || amount.done > 0) -> "${amount.done} of ${amount.of} min done ${period(amount.per)}"
            else -> "The first gap that fits"
        }
    }

    private fun overlap(p: Placed, with: Taken, is24: Boolean) =
        if (with.from > p.from) "Runs into ${with.title} at ${clockWords(with.from, is24)}" else "Same time as ${with.title}"

    /** "3 things have a time this evening" */
    fun set(starts: List<Int>, date: LocalDate, today: LocalDate): String {
        val on = if (date == today && starts.all { it >= EVENING }) "this evening" else onDay(date, today)
        return (if (starts.size == 1) "1 thing has" else "${starts.size} things have") + " a time $on"
    }

    /** After "Find another time". */
    fun another(a: Another, date: LocalDate, today: LocalDate, is24: Boolean): String = when (a) {
        is Another.At -> "${a.title} moved to ${clockWords(a.at, is24)}"
        is Another.NoRoom -> "No other time left ${onDay(date, today)} for ${a.title}."
        Another.Unread -> "Meru can’t read all your calendars, so it can’t tell what’s free."
        Another.Gone -> "It’s done or has changed."
    }

    /** "Monday to Friday" · "Monday and Thursday" · "every day" */
    fun days(all: Set<DayOfWeek>): String {
        val days = all.sorted()
        fun name(d: DayOfWeek) = d.getDisplayName(TextStyle.FULL, Locale.getDefault())
        return when {
            days.size == 7 -> "every day"
            days.size > 2 && days.last().value - days.first().value == days.size - 1 -> "${name(days.first())} to ${name(days.last())}"
            days.size == 1 -> name(days[0])
            else -> days.dropLast(1).joinToString(", ", transform = ::name) + " and " + name(days.last())
        }
    }

    /** Their hours in Settings. */
    fun hours(h: Hours?, is24: Boolean): String = when {
        h == null -> "Not set yet. Meru asks the first time it plans"
        h.days.isEmpty() -> "No set hours"
        else -> "${days(h.days).replaceFirstChar(Char::uppercase)}, ${clockWords(h.start, is24)} to ${clockWords(h.end, is24)}"
    }

    /** What Undo says when not everything went back, or null when it all did. */
    fun undone(u: com.chiraglabs.meru.data.Undone): Pair<String, String>? {
        if (u.stays.isEmpty()) return null
        val names = u.stays.map { it.title }.let { if (it.size == 1) "${it[0]} stays." else "${it.dropLast(1).joinToString(", ")} and ${it.last()} stay." }
        val why = when {
            u.stays.all { it.done } -> if (u.stays.size == 1) "It’s done." else "They’re done."
            u.stays.size == 1 -> "You moved it yourself after."
            else -> "You changed them yourself after."
        }
        return "${u.back} of ${u.back + u.stays.size} undone" to "$names $why"
    }

    /** "due tomorrow" · "due Thursday" · "due 29 Dec" · "2 days late". On the page of another day, [on], tomorrow has its name. */
    fun due(date: LocalDate, today: LocalDate, on: LocalDate = today): String = when (val days = ChronoUnit.DAYS.between(today, date)) {
        0L -> "due today"
        1L -> if (on == today) "due tomorrow" else "due ${weekday(date)}"
        -1L -> "1 day late"
        in 2L..6L -> "due ${weekday(date)}"
        else -> if (days < 0) "${-days} days late" else "due ${date.format(SHORT)}"
    }

    fun weekday(date: LocalDate): String = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())

    /** "today", "on Wednesday", "on 6 January" */
    fun onDay(date: LocalDate, today: LocalDate): String = if (date == today) "today" else "on ${name(date, today)}"

    /** "Wednesday" within a week, "6 January" after that. */
    fun name(date: LocalDate, today: LocalDate): String =
        if (ChronoUnit.DAYS.between(today, date) in 0L..6L) weekday(date) else date.format(LONG)

    /** What a plan made anyway leaves out: "Personal isn’t counted." */
    fun uncounted(read: CalendarRead): String? {
        fun names(all: List<String>) = when { all.size == 1 -> all[0]; all.size > 3 -> "${all.size} calendars"; else -> all.dropLast(1).joinToString(", ") + " and " + all.last() }
        val asleep = read.asleep.filter { it.takesUp }.map { it.name }
        return when {
            read.complete -> null
            read.missing.isNotEmpty() -> names(read.missing) + (if (read.missing.size == 1) " isn’t counted." else " aren’t counted.")
            read.access != Access.OFF && asleep.isNotEmpty() -> names(asleep) + " may be out of date."
            else -> "Your calendars aren’t counted."
        }
    }

    /** On Today, about the rest of it. Null when there is nothing that could be planned. */
    fun today(seen: DaySeen): String? {
        val waiting = seen.facts.waiting
        val known = seen.planning.hours != null && seen.facts.sure
        val free = seen.facts.day.left
        if (waiting == 0 || known && free == 0) return null
        return listOfNotNull("${leftWords(free)} free".takeIf { known }, if (waiting == 1) "1 thing has no time" else "$waiting things have no time").joinToString(" · ")
    }

    private fun period(per: Per) = when (per) { Per.DAY -> "today"; Per.WEEK -> "this week"; Per.MONTH -> "this month" }

    const val EVENING = 17 * 60
    private val LONG get() = DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault())
    private val SHORT get() = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
}
