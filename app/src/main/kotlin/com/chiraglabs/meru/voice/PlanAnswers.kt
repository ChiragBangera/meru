package com.chiraglabs.meru.voice

import com.chiraglabs.meru.data.clockRange
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.live.EventCard
import com.chiraglabs.meru.live.EventCard.Act
import com.chiraglabs.meru.live.EventCard.Button
import com.chiraglabs.meru.live.EventCard.Kind
import com.chiraglabs.meru.live.EventCard.Line
import com.chiraglabs.meru.plan.Facts
import com.chiraglabs.meru.plan.Held
import com.chiraglabs.meru.plan.HeldBack
import com.chiraglabs.meru.plan.Hours
import com.chiraglabs.meru.plan.Miss
import com.chiraglabs.meru.plan.NoRoom
import com.chiraglabs.meru.plan.Per
import com.chiraglabs.meru.plan.Placed
import com.chiraglabs.meru.plan.PlanDraft
import com.chiraglabs.meru.plan.PlanWords
import com.chiraglabs.meru.plan.Taken
import com.chiraglabs.meru.plan.Unfit
import com.chiraglabs.meru.plan.WeekDraft
import com.chiraglabs.meru.plan.What
import com.chiraglabs.meru.plan.Why
import com.chiraglabs.meru.ui.calendar.Gap
import com.chiraglabs.meru.ui.calendar.lengthWords
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** What [VoicePlan] answers: the facts and words for Live, and the card for the screen. An event is only ever "busy" in here. */
internal class PlanAnswers(private val is24: () -> Boolean) {

    /** What's open and what's set, day by day. */
    fun free(seen: VoicePlan.Look, today: LocalDate, turnOn: String?): JSONObject {
        val say = if (!seen.sure) unsure(seen) else seen.facts.joinToString(" ") { f -> "${day(f.day.date, today).replaceFirstChar(Char::uppercase)}: ${open(f, f.day.open)}." }
        val lines = seen.facts.flatMap { f ->
            val free = if (seen.sure) open(f, f.day.open).replaceFirstChar(Char::uppercase) else "Not counting your calendar"
            if (seen.facts.size == 1) listOf(Line(free)) else listOf(Line("${day(f.day.date, today).replaceFirstChar(Char::uppercase)} · $free"))
        }
        val card = if (turnOn != null) EventCard(Kind.ANSWER, "YOUR TIME", "Your calendar isn’t counted", listOf(Line("Voice can’t see Google Calendar yet, so Meru can’t say when you’re free.")), buttons = listOf(Button("Turn on", Act.TURN_ON, turnOn, main = true)))
        else EventCard(Kind.ANSWER, "YOUR TIME", if (seen.facts.size == 1) day(seen.facts[0].day.date, today).replaceFirstChar(Char::uppercase) else "Your days", if (seen.sure) lines else listOf(Line(cause(seen))))
        return fitting { most ->
            val o = JSONObject().put("ok", true).put("changed", false).put("say", say)
            if (!seen.sure) o.put("careful", CAREFUL)
            if (seen.first.planning.hours == null) o.put("note", "Meru doesn't know when they work, so work isn't counted. Say so.")
            o.put("days", JSONArray(seen.facts.map { day(it, null, seen.sure, today, most) })) to card
        }
    }

    /** With as much in it as an answer holds: a very full week gets shorter until it fits, and says so. */
    private fun fitting(build: (most: Int) -> Pair<JSONObject, EventCard>): JSONObject {
        var last = JSONObject()
        for (most in listOf(ALL, 12, 8, 5, 3, 2, 1)) {
            val (o, card) = build(most)
            val facts = o.toString().length
            last = o.put(EventCard.KEY, card.json())
            if (facts < MAX_FACTS && last.toString().length < MAX_ALL) return last
        }
        return last
    }

    fun askHours(again: Boolean = false): JSONObject = JSONObject().put("needs_answer", true).put("changed", false)
        .put("say", if (again) "When do they start and stop work, and when does their day end? Ask for the times. Pass them on with do hours." else "Before the first plan: on which days and from when to when do they work, and when does their day end? Pass it on with do hours.")
        .put(EventCard.KEY, EventCard(Kind.ASK, "YOUR TURN", "When do you work, and when does your day end?", listOf(Line("Meru asks once and plans around it."))).json())

    /** A suggestion, or what there is to say when nothing goes in. [again]: it was heard before, so only the times are said. Several days also get a brief, for when the times are on the screen: [was] is what it changes. */
    fun suggestion(w: WeekDraft, seen: VoicePlan.Look, today: LocalDate, yes: String, no: String, turnOn: String?, first: String?, problems: List<String>, fix: Boolean, again: Boolean, was: WeekDraft?, beside: List<Pair<String, String>> = emptyList(), retold: Boolean = false): JSONObject {
        val placed = w.placed
        val unsized = if (fix) emptyList() else w.unsized
        val unfit = if (fix) emptyList() else w.unfit
        val asks = when {
            placed.isEmpty() && unsized.isEmpty() -> null
            placed.isEmpty() -> "How long ${takes(unsized.map { it.title })}?"
            fix -> "Okay?"
            placed.size > NAMED -> "Shall I set all ${placed.size}?"
            else -> "Shall I set that?"
        }
        // One question at a time: a yes is for the plan. How long the others take is only said to be missing.
        val sizeless = "Meru doesn't know how long ${takes(unsized.map { it.title }, ask = false)}.".takeIf { placed.isNotEmpty() && unsized.isNotEmpty() }
        val left = beside.takeIf { it.isNotEmpty() && placed.isNotEmpty() }?.let { l -> "${and(l.take(NAMED).map { it.second } + if (l.size > NAMED) listOf("${l.size - NAMED} more") else emptyList())} ${if (l.size == 1) "isn't" else "aren't"} in it, but can be." }
        val stuck = stuck(w, today)
        return fitting { most ->
            val o = JSONObject().put("changed", false)
            if (asks != null) o.put("needs_answer", true) else o.put("ok", true)
            val times = if (fix && first != null && !retold) null else said(w, seen, today, most, again)
            val nothing = if (placed.isEmpty()) if (unfit.isNotEmpty() || stuck.isNotEmpty()) "Nothing more fits." else if (unsized.isEmpty()) "Nothing is waiting for a time." else null else null
            val out = if (again && placed.isNotEmpty()) "" else unfit.take(most).joinToString(" ") { noRoom(it, seen.sure) }
            o.put("say", listOfNotNull(first, (problems + stuck.take(most)).joinToString(" ").ifEmpty { null }, unsure(seen).takeIf { !seen.sure }, times, nothing, out.ifEmpty { null }, sizeless, left, asks).joinToString(" "))
            if (!fix && placed.isNotEmpty() && (w.days.size > 1 || placed.size > NAMED)) o.put("brief", listOfNotNull(first, (problems + (stuck - was?.let { stuck(it, today) }.orEmpty().toSet()).take(3)).joinToString(" ").ifEmpty { null }, unsure(seen).takeIf { !seen.sure }, was?.let { changed(it, w, today, seen.sure) } ?: start(w, today), sizeless, left, asks).joinToString(" "))
            if (!seen.sure) o.put("careful", CAREFUL)
            o.put("days", JSONArray(w.days.map { day(seen.facts.first { f -> f.day.date == it.day.date }, it, seen.sure, today, most) }))
            if (unsized.isNotEmpty()) o.put("ask_minutes", list(unsized.map { "${it.title} (${id(it.key)})" }, most))
            if (unfit.isNotEmpty()) o.put("no_room", list(unfit.map { "${it.thing.title} (${id(it.thing.key)}), ${it.minutes} min" + (it.day?.let { d -> ", ${day(d, today)}" } ?: "") + if (it.times > 1) ", ${it.times} times" else "" }, most))
            val card = when {
                placed.isNotEmpty() -> EventCard(
                    Kind.ASK, "YOUR TURN", if (fix) first?.let { short(it) } ?: "Another time" else title(w, today), rows(w, today, most) + missing(unsized.map { it.title }, w.stuck.map { it.second.title } + unfit.map { it.thing.title }) + listOfNotNull(cause(seen).takeIf { !seen.sure }?.let { Line(it) }),
                    buttons = listOfNotNull(Button("Set it", Act.ANSWER, yes, main = true), Button("Not now", Act.ANSWER, no), turnOn?.let { Button("Count my calendar", Act.TURN_ON, it) }),
                )
                asks != null -> EventCard(Kind.ASK, "YOUR TURN", asks)
                else -> EventCard(Kind.ANSWER, "YOUR PLAN", nothing.orEmpty().removeSuffix("."), missing(emptyList(), w.stuck.map { it.second.title } + unfit.map { it.thing.title }) + seen.facts.filter { seen.sure }.take(7).map { f -> Line("${day(f.day.date, today).replaceFirstChar(Char::uppercase)} · ${open(f)}") })
            }
            o to card
        }
    }

    /** The first three, and how many more there are. */
    private fun start(w: WeekDraft, today: LocalDate): String {
        val first = w.placed.take(NAMED)
        val more = w.placed.size - first.size
        return first.groupBy({ it.first }, { it.second }).entries.joinToString(" ") { (d, l) -> "${day(d, today).replaceFirstChar(Char::uppercase)}: ${l.joinToString(", ") { "${w.thing(it.key)?.title} at ${clock(it.from)}" }}." } +
            (if (more > 0) " $more more on their screen." else "") + if (w.unfit.isEmpty()) "" else " No room for ${short(w.unfit.map { it.thing.title }, 3)}."
    }

    /** "7 pm has passed for Paint the shelf, so these are new times." */
    fun passed(l: List<Pair<String, Int>>): String = (if (l.size == 1) "${clock(l[0].second)} has passed for ${l[0].first}" else "The time has passed for ${and(l.map { it.first })}") + ", so these are new times."

    /** Only a length is missing, and yes is none. */
    fun howLong(w: WeekDraft): JSONObject = w.unsized.map { it.title }.let { l ->
        val ask = "How many minutes ${takes(l)}?"
        JSONObject().put("needs_answer", true).put("changed", false).put("say", ask).put("ask_minutes", list(w.unsized.map { "${it.title} (${id(it.key)})" }, 6))
            .put("days", JSONArray()).put(EventCard.KEY, EventCard(Kind.ASK, "YOUR TURN", ask).json())
    }

    /** "Paint the shelf is out again. Pack at 9 pm stays." */
    fun takenBack(out: List<String>, stay: List<Triple<LocalDate, String, Int>>, today: LocalDate, kept: String? = null): JSONObject {
        val rest = when {
            stay.isEmpty() -> if (kept == null) "Nothing else was set." else null
            stay.size > NAMED -> "The other ${stay.size} stay."
            else -> and(stay.map { (d, t, at) -> "$t at ${clock(at)}${if (d == today) "" else " ${onDay(d, today)}"}" }) + if (stay.size == 1) " stays." else " stay."
        }.let { listOfNotNull(kept, it).joinToString(" ") }
        val gone = "${and(out)} ${if (out.size == 1) "is" else "are"} out again."
        return JSONObject().put("ok", true).put("changed", true).put("say", "$gone $rest").put("problems", JSONArray(listOf(rest)))
            .put(EventCard.KEY, EventCard(Kind.DONE, "PLANNED", gone.removeSuffix("."), listOf(Line(rest)), undo = true, notice = "Plan changed").json())
    }

    fun shift(day: LocalDate, start: Int, end: Int, today: LocalDate): String = "${day(day, today).replaceFirstChar(Char::uppercase)} you work ${clock(start)} to ${clock(end)}. Other days stay as they are."

    private fun stuck(w: WeekDraft, today: LocalDate) = w.stuck.map { (d, t) -> "${t.title} at ${clock(t.at!!)} is in the way of something and fits nowhere else ${onDay(d, today)}." }

    /** Only what is different from what they heard before. */
    private fun changed(was: WeekDraft, w: WeekDraft, today: LocalDate, sure: Boolean): String {
        val new = w.placed.filter { (d, p) -> was.placed.none { (e, q) -> e == d && q.key == p.key && q.from == p.from && q.minutes == p.minutes } }
        val lost = was.placed.filter { (d, p) -> w.placed.none { (e, q) -> e == d && q.key == p.key } }
        // It went to another day, which is said already. A day it had anyway doesn't make up for one it lost.
        val gone = lost.filter { (_, p) -> new.count { (d, q) -> q.key == p.key && was.placed.none { (e, r) -> e == d && r.key == q.key } }.let { it == 0 || it < lost.count { l -> l.second.key == p.key } } }
        val full = w.unfit.filter { u -> was.unfit.none { it.thing.key == u.thing.key } }
        val lines = new.map { (d, p) -> "${w.thing(p.key)?.title} at ${clock(p.from)} ${onDay(d, today)}." } +
            gone.groupBy { it.second.key }.map { (key, all) -> "${was.thing(key)?.title} is out" + (if (w.placed.any { it.second.key == key }) " ${all.joinToString(" and ") { onDay(it.first, today) }}" else "") + "." } +
            full.map { noRoom(it, sure) }
        return (if (lines.size > NAMED) lines.take(NAMED) + "And ${lines.size - NAMED} more changes." else lines).joinToString(" ") + if (lines.isEmpty()) "Nothing else is different, ${w.placed.size} in all." else " The rest is as before, ${w.placed.size} in all."
    }

    /** The times of a suggestion that waits, in one breath. */
    fun brief(w: WeekDraft, today: LocalDate): String =
        if (w.placed.size > 6) "${w.placed.size} things" else w.placed.joinToString(", ") { (d, p) -> "${w.thing(p.key)?.title} at ${clock(p.from)}" + if (d == today) "" else " ${onDay(d, today)}" }

    fun closed() = EventCard(Kind.FAIL, "NOT CHANGED", "That suggestion has closed. Ask Meru again")

    /** A calendar that counted when it was suggested doesn't now: it can't be read, or they turned voice's switch off. */
    fun unsure(seen: VoicePlan.Look, yes: String, no: String): JSONObject = JSONObject().put("needs_answer", true).put("changed", false)
        .put("say", (if (seen.counted) "A calendar can't be read right now" else "Google Calendar isn't counted now, because voice isn't allowed to see it") + ", so something may be there already. Nothing is set yet. Set it anyway?")
        .put(EventCard.KEY, EventCard(Kind.ASK, "YOUR TURN", if (seen.counted) "A calendar can’t be read right now" else "Your Google Calendar isn’t counted", listOf(Line("Something may be there already. Nothing is set yet.")), buttons = listOf(Button("Set it anyway", Act.ANSWER, yes, main = true), Button("Not now", Act.ANSWER, no))).json())

    /** What was stored after a yes, and what wasn't and why. */
    fun set(fits: List<Pair<LocalDate, List<Placed>>>, held: List<Pair<LocalDate, HeldBack>>, title: (String) -> String, today: LocalDate, behind: String?): JSONObject {
        val n = fits.sumOf { it.second.size }
        val back = held.map { (d, h) -> "${h.title.ifEmpty { "Something" }} wasn’t set: ${why(h)}${if (d == today) "" else " on ${day(d, today)}"}" }
        val single = fits.singleOrNull()
        val line = when {
            n == 0 -> "Nothing is set"
            single != null -> PlanWords.set(single.second.map { it.from }, single.first, today)
            else -> "$n things have a time"
        }
        val times = if (n in 1..6) fits.joinToString(" ") { (d, all) -> all.joinToString(", ") { "${title(it.key)} at ${clock(it.from)}" } + (if (d == today) "" else " ${onDay(d, today)}") + "." } else if (n > 0) "$line." else "Nothing is set."
        return JSONObject().put("ok", true).put("changed", n > 0).put("set", n)
            .put("say", listOfNotNull(if (n > 0) "Set. $times" else times, back.take(8).joinToString(" ") { it.replace('’', '\'') + "." }.ifEmpty { null }, behind).joinToString(" "))
            .apply { if (back.isNotEmpty()) put("problems", list(back.map { it.replace('’', '\'') }, 8)) }
            .put(EventCard.KEY, EventCard(if (n > 0) Kind.DONE else Kind.FAIL, if (n > 0) "PLANNED" else "NOT SET", line, back.take(8).map { Line(it) }, undo = n > 0, notice = when { n == 0 -> "Nothing set"; back.isEmpty() -> "Plan set"; else -> "$n of ${n + held.size} set" }).json())
    }

    /** One clear move, or several in one step. */
    fun moved(fits: List<Pair<LocalDate, List<Placed>>>, away: List<Pair<String, LocalDate>>, title: (String) -> String, today: LocalDate, notes: List<String>): JSONObject {
        val put = fits.flatMap { (d, all) -> all.map { "${title(it.key)} · ${day(d, today)}, ${clock(it.from)}" } }
        val off = away.map { (t, d) -> "$t · no time ${onDay(d, today)}" }
        val all = put + off
        val say = fits.flatMap { (d, l) -> l.map { "${title(it.key)} is at ${clock(it.from)} ${onDay(d, today)}." } } + away.map { (t, d) -> "$t has no time ${onDay(d, today)} any more." } + notes
        return JSONObject().put("ok", true).put("changed", true).put("say", say.joinToString(" "))
            .apply { if (notes.isNotEmpty()) put("problems", JSONArray(notes)) }
            .put(EventCard.KEY, EventCard(Kind.DONE, "PLANNED", all.singleOrNull() ?: "${all.size} things changed", if (all.size == 1) emptyList() else all.take(12).map { Line(it) }, undo = true, notice = "Plan set").json())
    }

    fun hoursSaved(say: String, behind: String?): JSONObject = JSONObject().put("ok", true).put("changed", true).put("say", listOfNotNull(say, behind).joinToString(" "))
        .put(EventCard.KEY, EventCard(Kind.DONE, "YOUR HOURS", "Saved", listOf(Line(say)), undo = true, notice = "Hours saved").json())

    fun hours(h: Hours): String {
        val ends = "your day ends at ${clock(h.until)}"
        if (h.days.isEmpty()) return "No work hours, and $ends."
        return "You work ${PlanWords.days(h.days)}, ${clock(h.start)} to ${clock(h.end)}, and $ends."
    }

    /** "9 pm is busy, so Pack would go to 9:30 pm." */
    fun instead(m: Miss, today: LocalDate): String {
        val at = m.put.at
        val on = if (m.put.to == today) "" else " ${onDay(m.put.to, today)}"
        val why = when {
            at == null -> "There’s no room then$on"
            m.passed || m.with == null -> "${clock(at)} has passed"
            else -> "${clock(at)}$on is ${taken(m.with)}"
        }
        return "$why, so ${m.title} would go to ${clock(m.next!!)}."
    }

    fun noPlace(m: Miss, today: LocalDate): String {
        val at = m.put.at
        val why = if (at == null || m.with == null && !m.passed) "" else if (m.with == null) "${clock(at)} has passed. " else "${clock(at)} is ${taken(m.with)}. "
        return "$why${m.title} doesn't fit anywhere else ${onDay(m.put.to, today)}, so it wasn't moved."
    }

    /** "today", "tomorrow", "Thursday" or "6 January" */
    fun day(date: LocalDate, today: LocalDate): String = when (date) { today -> "today"; today.plusDays(1) -> "tomorrow"; else -> PlanWords.name(date, today) }
    fun onDay(date: LocalDate, today: LocalDate): String = day(date, today).let { if (date <= today.plusDays(1)) it else "on $it" }

    // ── The parts ────────────────────────────────────────────────────────

    private fun clock(m: Int) = clockWords(m, is24())
    private fun hm(m: Int) = "%02d:%02d".format(Locale.US, m / 60, m % 60)
    private fun span(a: Int, b: Int) = "${hm(a)}-${hm(b)}"
    private fun id(key: String) = key.replace(":", "")
    private fun name(d: DayOfWeek) = d.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    private fun and(l: List<String>) = if (l.size < 2) l.joinToString() else l.dropLast(1).joinToString(", ") + " and " + l.last()
    private fun takes(l: List<String>, ask: Boolean = true) = if (l.size == 1) (if (ask) "does ${l[0]} take" else "${l[0]} takes") else (if (ask) "do " else "") + "${and(l.take(6) + if (l.size > 6) listOf("${l.size - 6} more") else emptyList())} take"
    private fun list(l: List<String>, most: Int) = JSONArray(if (l.size <= most) l else l.take(most) + "and ${l.size - most} more")
    private fun taken(t: Taken) = if (t.what == What.EVENT) "busy" else "taken by ${t.title}"
    private fun short(s: String) = s.removeSuffix(".").replace(", so ", ". ")

    /** [gaps]: where Meru may put something, unless they asked when they're free. */
    private fun open(f: Facts, gaps: List<Gap> = f.day.gaps { true }): String {
        if (f.day.whole != null) return "busy all day"
        return if (gaps.isEmpty()) "no time free" else "free " + and(gaps.map { clockRange(it.from, it.to, is24()) })
    }

    private fun unsure(seen: VoicePlan.Look) = if (seen.counted) "A calendar can't be read right now, so Meru can't say what is free." else "Google Calendar isn't counted, because voice isn't allowed to see it. They can turn that on in Settings, Voice."
    /** On the screen the calendar has its name. */
    private fun cause(seen: VoicePlan.Look) = if (seen.counted) PlanWords.uncounted(seen.first.read) ?: "A calendar can’t be read right now." else "Your Google Calendar isn’t counted."

    private fun day(f: Facts, d: PlanDraft?, sure: Boolean, today: LocalDate, most: Int): JSONObject {
        val now = f.day.now
        val o = JSONObject().put("day", f.day.date.format(DAY) + if (f.day.date == today) " (today)" else "")
        val taken = (d?.there ?: f.day.taken).filter { it.to > now }
        if (f.day.whole != null) o.put("busy", "all day")
        else {
            if (sure) o.put("free", JSONArray((if (d == null) f.day.open else f.day.gaps { true }).map { span(it.from, it.to) }))
            val busy = taken.filter { it.what == What.EVENT }.fold(emptyList<Pair<Int, Int>>()) { all, t -> if (all.isNotEmpty() && t.from <= all.last().second) all.dropLast(1) + (all.last().first to maxOf(all.last().second, t.to)) else all + (t.from to t.to) }
            if (busy.isNotEmpty()) o.put("busy", list(busy.map { span(it.first, it.second) }, maxOf(most, 6)))
        }
        taken.firstOrNull { it.what == What.WORK }?.let { o.put("work", span(it.from, it.to)) }
        val set = taken.filter { it.what == What.TASK || it.what == What.HABIT || it.what == What.TIMER }
        if (set.isNotEmpty()) o.put("set", list(set.map { "${span(it.from, it.to)} ${it.title} (${id(it.key).removePrefix("x").let { k -> if (k.first().isDigit()) "h$k" else k }})" }, most))
        if (d != null && d.placed.isNotEmpty()) o.put("suggested", list(d.placed.map { p -> "${span(p.from, p.to)} ${d.thing(p.key)?.title} (${id(p.key)})" + (if (most == ALL) reason(d, p, today) else "") }, most))
        return o
    }

    private fun reason(d: PlanDraft, p: Placed, today: LocalDate): String {
        if (p.hand || p.why == Why.GAP && d.thing(p.key)?.let { it.what == What.HABIT && (it.amount == null || it.amount.per == Per.DAY && it.amount.done == 0) } == true || d.clashes.any { it.key == p.key }) return ""
        return PlanWords.sub(d, p, today, is24()).takeIf { it.isNotEmpty() }?.let { ", ${it.replaceFirstChar(Char::lowercase)}" }.orEmpty()
    }

    /** The suggestion in sentences. For several days only the times, day by day. */
    private fun said(w: WeekDraft, seen: VoicePlan.Look, today: LocalDate, most: Int, again: Boolean): String? {
        if (w.placed.isEmpty()) return if (seen.sure && seen.facts.size == 1) "${day(seen.facts[0].day.date, today).replaceFirstChar(Char::uppercase)}: ${open(seen.facts[0])}." else null
        if (w.days.size == 1) {
            val d = w.days[0]
            return (if (again || d.day.date == today) "" else "${day(d.day.date, today).replaceFirstChar(Char::uppercase)}: ") + short(d.placed.map { "${d.thing(it.key)?.title} at ${clock(it.from)} for ${lengthWords(it.minutes)}" }, most) + "."
        }
        return w.days.filter { it.placed.isNotEmpty() }.joinToString(" ") { d -> "${day(d.day.date, today).replaceFirstChar(Char::uppercase)}: ${short(d.placed.map { "${d.thing(it.key)?.title} at ${clock(it.from)}" }, most)}." }
    }

    private fun short(l: List<String>, most: Int) = if (l.size <= most) l.joinToString(", ") else l.take(most).joinToString(", ") + " and ${l.size - most} more"

    private fun noRoom(u: Unfit, sure: Boolean): String {
        val what = "${u.thing.title} needs ${lengthWords(u.minutes)}" + if (u.times > 1) ", ${u.times} more times" else ""
        return when {
            u.why == NoRoom.DAYS -> "$what; there are no more days for it in this plan."
            u.why == NoRoom.OPEN -> "$what; there is room, but Meru leaves some time open."
            !sure || u.gap == 0 -> "$what; there is no room left."
            u.why == NoRoom.LONG -> "$what; the longest gap is ${lengthWords(u.gap)}."
            else -> "$what; the longest gap left is ${lengthWords(u.gap)}."
        }
    }

    private fun why(h: HeldBack) = when (h.why) {
        Held.CLASH -> if (h.with?.what == What.EVENT) "you’re busy at ${clock(h.placed.from)} now" else "${h.with?.title} is at ${clock(h.placed.from)} now"
        Held.PASSED -> "${clock(h.placed.from)} has passed"
        Held.GONE -> "it’s done or has changed"
    }

    private fun title(w: WeekDraft, today: LocalDate): String = when {
        w.days.size == 1 -> "A plan for ${day(w.dates[0], today)}"
        w.dates.zipWithNext().any { (a, b) -> a.plusDays(1) != b } -> if (w.days.size > 3) "A plan for ${w.days.size} days" else "A plan for ${and(w.dates.map { day(it, today) })}"
        w.dates.last().dayOfWeek == DayOfWeek.SUNDAY && w.dates.first() == today -> "A plan for this week"
        else -> "A plan for ${day(w.dates.first(), today)} ${if (w.days.size == 2) "and" else "to"} ${day(w.dates.last(), today)}"
    }

    private fun rows(w: WeekDraft, today: LocalDate, most: Int): List<Line> = w.days.filter { it.placed.isNotEmpty() }.flatMap { d ->
        val lines = d.placed.map { Line("${clock(it.from)} · ${d.thing(it.key)?.title} · ${lengthWords(it.minutes)}", task = it.key.startsWith("t:")) }
        (if (w.days.size == 1) emptyList() else listOf(Line(day(d.day.date, today).replaceFirstChar(Char::uppercase), strong = true))) +
            if (lines.size <= most) lines else lines.take(most) + Line("and ${lines.size - most} more")
    }

    private fun missing(unsized: List<String>, unfit: List<String>): List<Line> = listOfNotNull(
        unsized.takeIf { it.isNotEmpty() }?.let { Line("No length yet: " + short(it, 4)) },
        unfit.takeIf { it.isNotEmpty() }?.let { Line("No room: " + short(it, 4)) },
    )

    private companion object {
        const val ALL = 99
        /** So many things are named aloud. The others are on the screen. */
        const val NAMED = 3
        const val MAX_FACTS = 5_500
        const val MAX_ALL = 7_800
        const val CAREFUL = "Never call a time free."
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE yyyy-MM-dd", Locale.ENGLISH)
    }
}
