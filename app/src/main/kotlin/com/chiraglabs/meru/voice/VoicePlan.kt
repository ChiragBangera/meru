package com.chiraglabs.meru.voice

import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.SetPlan
import com.chiraglabs.meru.live.EventCard
import com.chiraglabs.meru.live.Outcome
import com.chiraglabs.meru.live.SaidTime
import com.chiraglabs.meru.live.SaidWords
import com.chiraglabs.meru.live.SentDay
import com.chiraglabs.meru.plan.Busy
import com.chiraglabs.meru.plan.DAY
import com.chiraglabs.meru.plan.DaySeen
import com.chiraglabs.meru.plan.Facts
import com.chiraglabs.meru.plan.Held
import com.chiraglabs.meru.plan.HeldBack
import com.chiraglabs.meru.plan.Hours
import com.chiraglabs.meru.plan.Miss
import com.chiraglabs.meru.plan.PlanDesk
import com.chiraglabs.meru.plan.PlanWords
import com.chiraglabs.meru.plan.Placed
import com.chiraglabs.meru.plan.Put
import com.chiraglabs.meru.plan.WeekDraft
import com.chiraglabs.meru.plan.What
import com.chiraglabs.meru.ui.calendar.CalendarModel
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Whether planning may count their events. NONE: Meru shows no calendar, so there is nothing to leave out. */
enum class PlanCalendar { READY, OFF, NONE }

/**
 * Planning by voice. Live asks for free time, a suggestion or a change; this works it out with the
 * plan package, holds the suggestion, and holds every request against what the person said. Only a
 * plain yes, in a later sentence than the one the suggestion was made or changed in, sets it. A
 * clear move of something else is saved at once. Events are only ever "busy", and with voice's
 * calendar switch off they aren't read at all.
 */
class VoicePlan(private val desk: PlanDesk, private val calendar: () -> PlanCalendar, is24: () -> Boolean) {
    /** Up to a week, looked at together. Not [sure]: something that takes up time may be missing. */
    internal class Look(val days: List<DaySeen>, val facts: List<Facts>, val counted: Boolean) {
        val sure = counted && facts.all { it.sure }
        val first get() = days.first()
    }

    /** What waits for a yes. [said]: the sentence it was made or last changed in. [fix]: only another time for what they moved. [told]: lengths they gave. [moves]: what a yes to this takes out of the suggestion [under] it. [part]: of the day, when only that is planned. */
    private inner class Open(val draft: WeekDraft, val said: String, val sure: Boolean, val fix: Boolean = false, val told: Set<String> = emptySet(), var under: Open? = null, val moves: List<Change> = emptyList(), val part: Pair<Int, Int>? = null) {
        val at: LocalDateTime = desk.now()
        val yes = "p${tap++}"
        val no = "p${tap++}"

        fun with(draft: WeekDraft = this.draft, said: String = this.said, told: Set<String> = this.told, sure: Boolean = this.sure) = Open(draft, said, sure, fix, told, under, moves, part)
        /** The draft on what the days look like now. Meru still picks only in its own part of them. */
        fun on(seen: Look, draft: WeekDraft = this.draft) = draft.with(seen.facts.map { it.within(part) })
        /** Whether [key] is part of what was suggested. */
        fun has(key: String) = draft.placed.any { it.second.key == key } ||
            !fix && (draft.unsized.any { it.key == key } || draft.unfit.any { it.thing.key == key } || draft.days.any { key in it.out })
        /** Something in it is what they asked for, not only Meru's own pick. */
        val theirs get() = fix || told.isNotEmpty() || draft.days.any { d -> d.out.isNotEmpty() || d.placed.any { it.hand } }
    }

    /** What they asked to plan before Meru knew their hours. */
    private class Asked(val at: LocalDateTime, val days: List<LocalDate>, val part: Pair<Int, Int>?, val first: String?)

    private class Done(val at: LocalDateTime, val yes: String)

    private val words = PlanAnswers(is24)
    private var tap = 1
    private var open: Open? = null
    private var done: Done? = null
    private var asked: Asked? = null
    /** Told in this conversation. */
    private var busy: List<Busy> = emptyList()
    /** The buttons that carry on once voice may see the calendar. */
    private var turnOn: Pair<String, suspend () -> Outcome>? = null

    private val today: LocalDate get() = desk.now().toLocalDate()

    /** A new conversation: nothing from the last one counts. */
    fun end() { open = null; done = null; asked = null; busy = emptyList(); turnOn = null }

    /** The suggestion that still waits for a yes or a no, for a conversation that starts anew. */
    fun waiting(): String = open?.takeIf { !old(it.at, desk.now()) }?.let {
        "Open suggestion, not set yet, waiting for their yes, a change or a no: ${words.brief(it.draft, today)}"
    }.orEmpty()

    suspend fun run(a: JSONObject, heard: List<String>): Outcome {
        val now = desk.now()
        if (open?.let { old(it.at, now) } == true) open = null
        if (done?.let { old(it.at, now) } == true) done = null
        if (asked?.let { old(it.at, now) } == true) asked = null
        val text = heard.lastOrNull().orEmpty().trim()
        val said = SaidWords(text, today)
        val what = a.optString("do").trim().lowercase()
        open?.let { o ->
            // A no they said meanwhile counts, also when Live didn't pass it on.
            if (heard.drop(place(o, heard) + 1).dropLast(1).any { SaidWords(it, today).refuses }) open = null
            else if (what in ANSWERS && said.refuses) return drop(text)
            else if (what in ANSWERS && plainYes(text, said)) return set(o, text, heard)
        }
        return when (what) {
            "free" -> free(a, said)
            "suggest" -> { val days = range(a, said); if (days is Range.No) fail(days.why) else { readBusy(a, said)?.let { return it }; suggest((days as Range.Days).all, text, sentPart(a, days.all, said)) } }
            "change" -> change(a, text, said)
            "set" -> notYet(text, said)
            // "Leave the shelf out" is about the shelf, not a no to all of it.
            "drop" -> if (open?.let { oneOf(it, text) } == true) fail("they said more than no, so the suggestion is still open. Use change with items: out for what to leave out, day and time for what moves") else drop(text)
            "hours" -> hours(a, text, said)
            else -> fail("do must be free, suggest, change, set, drop or hours")
        }
    }

    /** Whether [text] names one of several things in [o], and so isn't a no to all of it. */
    private fun oneOf(o: Open, text: String): Boolean {
        val keys = o.draft.placed.map { it.second.key } + o.draft.unsized.map { it.key }
        if (keys.size < 2) return false
        val w = wordsOf(text) - NO_TO_ALL - PLAIN
        return keys.any { k -> telling(o.draft.thing(k)?.title.orEmpty()).any { t -> w.any { close(it, t) } } }
    }

    fun owns(id: String) = TAP.matches(id)

    /** A tap on the card. It is its own request, so no words are read for it. */
    suspend fun answer(id: String): Outcome {
        turnOn?.takeIf { it.first == id }?.let { turnOn = null; return it.second() }
        val o = open?.takeIf { !old(it.at, desk.now()) }
        return when (id) {
            o?.yes -> store(o!!, "")
            o?.no -> drop("")
            done?.yes -> already()
            else -> Outcome(JSONObject().put("error", "that suggestion is closed").put(EventCard.KEY, words.closed().json()))
        }
    }

    // ── Looking ──────────────────────────────────────────────────────────

    /** What an event is called never gets past here. */
    private suspend fun look(dates: Collection<LocalDate>): Look {
        val counted = calendar() != PlanCalendar.OFF
        val days = desk.look(dates.distinct().sorted(), counted, busy)
        return Look(days, days.map { s -> s.facts.copy(day = s.facts.day.copy(whole = s.facts.day.whole?.let { "Busy" }, taken = s.facts.day.taken.map { if (it.what == What.EVENT) it.copy(title = "Busy") else it })) }, counted)
    }

    private sealed interface Range { class Days(val all: List<LocalDate>) : Range; class No(val why: String) : Range }

    /** "My week" is what's left of it up to Sunday, whatever days were sent. */
    private fun range(a: JSONObject, said: SaidWords): Range {
        val from = SentDay.of(a.optString("from")); val to = SentDay.last(a.optString("to"), from ?: today)
        if (a.optString("from").isNotBlank() && from == null || a.optString("to").isNotBlank() && to == null) return Range.No("from and to must be YYYY-MM-DD")
        val days = said.whole.let { it.old.days + it.new.days }
        val week = WEEK.containsMatchIn(said.text.lowercase()) && days.isEmpty()
        val sunday = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        val first: LocalDate; val last: LocalDate
        if (week) {
            first = if (NEXT_WEEK.containsMatchIn(said.text.lowercase())) sunday.plusDays(1) else from?.takeIf { it > sunday }?.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) ?: today
            last = first.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        } else {
            first = from ?: days.singleOrNull() ?: today
            last = to ?: first
            if (last < today || last < first) return Range.No("that day has passed")
            if (first == last && days.isNotEmpty() && first !in days && !said.whole.relative) return Range.No("they said ${days.sorted().joinToString(" or ")}, not $first")
        }
        return Range.Days(generateSequence(maxOf(first, today)) { it.plusDays(1) }.takeWhile { it <= last }.take(7).toList())
    }

    private suspend fun free(a: JSONObject, said: SaidWords): Outcome {
        val days = when (val r = range(a, said)) { is Range.No -> return fail(r.why); is Range.Days -> r.all }
        val seen = look(days)
        return Outcome(words.free(seen, today, offer(seen) { free(a, said) }))
    }

    /** The button that lets voice see the calendar, and what happens then. */
    private fun offer(seen: Look, then: suspend () -> Outcome): String? = if (seen.counted) null else "p${tap++}".also { turnOn = it to then }

    // ── Suggesting ───────────────────────────────────────────────────────

    private suspend fun suggest(days: List<LocalDate>, text: String, sent: Pair<Int, Int>?, first: String? = weekOver(text, days)): Outcome {
        val seen = look(days)
        if (seen.first.planning.hours == null) {
            asked = Asked(desk.now(), days, sent, first)
            return Outcome(words.askHours())
        }
        // All of what Meru may fill is no part of it.
        val part = sent?.takeUnless { (from, to) -> seen.facts.all { from <= it.day.from && to >= it.day.until } }
        val o = Open(WeekDraft.make(seen.facts.map { it.within(part) }), text, seen.sure, part = part)
        // "No room" is about that part, not about the free day beside it.
        val only = "Meru planned only the part of the day they named.".takeIf { part != null && o.draft.unfit.isNotEmpty() }
        return offered(o, seen, listOfNotNull(first, only).joinToString(" ").ifEmpty { null })
    }

    /** "Plan my week" on its last day is about today, and says so. */
    private fun weekOver(text: String, days: List<LocalDate>): String? = text.lowercase().let { low ->
        "This week ends today. I can plan next week too.".takeIf { days.singleOrNull() == today && today.dayOfWeek == DayOfWeek.SUNDAY && WEEK.containsMatchIn(low) && !NEXT_WEEK.containsMatchIn(low) }
    }

    /**
     * The part of the day to plan, as Gemini sent it in from and to, or null for all of it. Gemini understood the
     * sentence; here it only has to name a part of the day, or one of those times. Several days have a part when they
     * said every one of them, and "from now on" isn't one.
     */
    private fun sentPart(a: JSONObject, days: List<LocalDate>, said: SaidWords): Pair<Int, Int>? {
        val from = SentDay.minute(a.optString("from")) ?: 0
        val to = SentDay.minute(a.optString("to"))?.takeIf { it != 0 && it != DAY - 1 } ?: DAY
        if (to <= from) return null
        val low = said.text.lowercase()
        val now = desk.now().let { it.hour * 60 + it.minute }.takeIf { days.first() == today } ?: -1
        if (days.size > 1 && (!EVERY.containsMatchIn(low) || from in now - 5..now)) return null
        if (listOf(from, to).any { it in 1 until DAY && heard(said, it) }) return from to to
        val waking = from <= (if (days.size == 1) maxOf(now, WAKING.first) else WAKING.first) && to >= WAKING.last
        return if (waking || !DAY_PART.containsMatchIn(low.replace(GREETING, " "))) null else from to to
    }

    /** [o] is what waits for a yes from now on. Nothing in it: then nothing waits, unless a length would help. [was]: what they heard before, when this only changes it. */
    private fun offered(o: Open, seen: Look, first: String? = null, problems: List<String> = emptyList(), again: Boolean = false, was: WeekDraft? = null): Outcome {
        done = null
        open = o.takeIf { it.draft.placed.isNotEmpty() || it.draft.unsized.isNotEmpty() } ?: o.under
        return Outcome(words.suggestion(o.draft, seen, today, o.yes, o.no, offer(seen) { counted(o) }, first, problems, o.fix, again, was))
    }

    /** Voice may see the calendar now. What they asked for stays, unless an event is in the way of it. */
    private suspend fun counted(o: Open): Outcome {
        if (!o.theirs) return suggest(o.draft.dates, o.said, o.part, null)
        val seen = look(o.draft.dates)
        val w = o.on(seen)
        val hit = w.days.flatMap { d -> d.clashes.filter { it.with?.what == What.EVENT }.map { c -> Change(c.key, w.thing(c.key)?.title.orEmpty(), Put(c.key, d.day.date, at = w.start(c.key, d.day.date), from = d.day.date), null) } }
        val (next, first, problems) = place(w, hit)
        return offered(o.with(next, sure = seen.sure), seen, first.joinToString(" ").ifEmpty { null }, problems, again = true, was = o.draft)
    }

    // ── Changing ─────────────────────────────────────────────────────────

    /** One thing to change, once it's clear which and where. [on]: the day it's on now, which they [named] or not. [has]: every day it has a time on. [sits]: its day in the open suggestion, and [origin] the day it was set for before that. */
    private class Change(
        val key: String, val title: String, val put: Put?, val minutes: Int?, val out: Boolean = false, val on: LocalDate? = null, val anyway: Boolean = false, val note: String? = null,
        val named: Boolean = false, val has: List<LocalDate> = emptyList(), val sits: LocalDate? = null, val origin: LocalDate? = null,
    ) {
        /** Only its length changes, so it keeps the time it has that day. */
        val stays get() = minutes != null && put != null && put.at == null && put.after == 0 && put.before == DAY && (put.from == null || put.from == put.to)
        /** Its day in the suggestion loses it. A daily habit put on another day keeps this one. */
        val moves get() = out || key.startsWith("t:") || leaves != null
        /** It leaves a day of its own for another. */
        val leaves get() = put?.from?.takeIf { it != put.to }
        fun with(put: Put?, on: LocalDate? = this.on) = Change(key, title, put, minutes, out, on, anyway, note, named, has, sits, origin)
        /** Outside the suggestion only what is really set counts: it leaves the day it was set for, not the one it was suggested on. */
        fun stored() = if (origin == null) this else with(put?.let { if (it.from == sits) it.copy(from = origin) else it }, if (on == sits) origin else on)
    }

    /** What came of a change that isn't part of the suggestion. */
    private enum class How { SAVED, OFFERED, NOTHING }
    private class Direct(val how: How, val outcome: Outcome)

    private suspend fun change(a: JSONObject, text: String, said: SaidWords): Outcome {
        if (said.blank) return fail("Meru didn't hear what they said. Ask them to say it again")
        if (said.agrees) return fail("a plain yes changes nothing, and no suggestion is open. Ask what they want")
        val items = a.optJSONArray("items").let { l -> (0 until (l?.length() ?: 0)).mapNotNull { l!!.optJSONObject(it) } }
        val had = busy
        readBusy(a, said)?.let { return it }
        if (items.isEmpty()) return if (busy != had) around(text, busy - had.toSet()) else fail("say which items change, and to what")
        val seen = look(listOf(today))
        val own = open
        val all = ArrayList<Change>()
        for (i in items) when (val c = read(i, seen.first, text, said, items.size, own)) { is String -> { busy = had; return fail(c) }; is Change -> all += c }
        // A second session on a day would take the place of the one that is there.
        all.firstOrNull { c -> c.leaves != null && c.put!!.to in c.has && all.none { o -> o !== c && o.key == c.key && (o.leaves == c.put.to || o.out && o.on == c.put.to) } }
            ?.let { c -> busy = had; return fail("${c.title} has a time ${words.onDay(c.put!!.to, today)} already. Nothing was changed. Ask whether to change that one, or which other day") }
        val (inside, beside) = all.partition { c ->
            own != null && own.has(c.key) && when {
                c.put != null -> c.put.to in own.draft.dates
                // Only suggested: it leaves the suggestion. Really set: that day's time goes.
                c.out && c.sits == null -> c.on == null || c.on !in c.has
                else -> c.on == null || c.on in own.draft.dates
            }
        }
        val other = beside.map { it.stored() }
        if (other.isEmpty()) return revise(own!!, inside, text)
        if (inside.isEmpty() || own == null) return directly(other, text).outcome
        // Both in one sentence: the one is saved and the other changes the suggestion, or neither.
        astray(own, inside)?.let { busy = had; return fail(it) }
        val first = directly(other, text, alone = false)
        return when (first.how) {
            How.NOTHING -> first.outcome.also { o -> if (o.json.has("error")) o.json.put("error", o.json.getString("error") + ". Nothing was changed, also not the suggestion") else o.json.put("say", o.json.optString("say") + " Nothing else was changed either.") }
            How.SAVED -> revise(own.with(without(own.draft, other, own.fix)), inside, text).let { next -> Outcome(next.json.after(first.outcome.json.optString("say")).put("changed", true), first.outcome.undo) }
            // One question at a time. What they changed is heard once this one is answered.
            How.OFFERED -> {
                val (fix, button) = open!! to turnOn
                revise(own, inside, text)
                fix.under = open; open = fix; turnOn = button
                Outcome(first.outcome.json.put("next", "Ask only this. The suggestion was changed as they said, and waits for the answer."))
            }
        }
    }

    /** With what was just saved said first, also in the short version. */
    private fun JSONObject.after(saved: String) = apply { for (k in listOf("say", "brief")) if (k == "say" || has(k)) put(k, "$saved ${optString(k)}".trim()) }

    /** Why one of [changes] can't go into the suggestion at all, or null. */
    private suspend fun astray(o: Open, changes: List<Change>): String? {
        val w = o.draft.with(look(o.draft.dates).facts)
        return changes.firstNotNullOfOrNull { c -> c.put?.let { misplaced(c, it, w) } }
    }

    /** A habit has its own days, unless it moves from one of them. */
    private fun misplaced(c: Change, put: Put, w: WeekDraft): String? =
        "${c.title} doesn't belong to ${words.day(put.to, today)}: it is done, resting or not one of its days. Say so"
            .takeIf { c.key.startsWith("h:") && c.leaves == null && w.day(put.to)?.thing(c.key) == null }

    /** What [i] asks for, or why it can't be. */
    private suspend fun read(i: JSONObject, seen: DaySeen, text: String, said: SaidWords, many: Int, own: Open?): Any {
        val (key, title) = when (val r = which(i.optString("item"), seen)) { is Pair<*, *> -> r.first as String to r.second as String; else -> return r }
        otherNamed(key, title, seen, text)?.let { return "they said \"$it\", not \"$title\". Use that one's id, or ask which they mean" }
        val low = text.lowercase()
        var time = clock(i, "time"); val after = clock(i, "after"); val before = clock(i, "before")
        if (listOf("time", "after", "before").any { i.optString(it).isNotBlank() && clock(i, it) == null }) return "time, after and before must be HH:MM"
        var day = date(i, "day"); val from = date(i, "on")
        if (i.optString("day").isNotBlank() && day == null || i.optString("on").isNotBlank() && from == null) return "day and on must be YYYY-MM-DD"
        val minutes = if (i.has("minutes")) i.optInt("minutes").takeIf { it in 5..720 } ?: return "minutes must be 5 to 720" else null
        val out = i.optBoolean("out")
        if (time == null && after == null && before == null && day == null && minutes == null && !out && !ASKS.containsMatchIn(low)) return "say what changes for $title"
        // Something in the sentence has to ask for it.
        if (!said.asksChange && !ASKS.containsMatchIn(low) && !names(title, low) && said.whole.let { it.new.times + it.old.times }.isEmpty() && said.whole.let { it.new.days + it.old.days }.isEmpty()) return "they didn't ask for a change. Nothing was changed"
        val times = said.whole.let { it.old.times + it.new.times }
        if (time != null && times.isNotEmpty() && !said.whole.relative && !heard(said, time)) return "that isn't the time they said. Pass the time they said, or ask"
        val drafted = own?.takeIf { it.has(key) }?.draft
        // Where it stands in the suggestion, and what is really set besides that.
        val sits = drafted?.sits(key).orEmpty()
        val on = if (key.startsWith("t:")) sits.keys.toList().ifEmpty { desk.days(key) } else (sits.keys + (desk.days(key) - sits.values.filterNotNull().toSet())).sorted()
        val days = said.whole.let { it.old.days + it.new.days }
        if (day != null && days.isNotEmpty() && day !in days && !said.whole.relative && !(day == today && THIS_DAY.containsMatchIn(low))) {
            // In "leave the shelf out and put guitar on Friday" the shelf's day is only where it is, or where it would be anyway.
            val its = low.split(CLAUSE).filter { names(title, it) }
            val unsaid = many > 1 && its.isNotEmpty() && its.all { c -> SaidWords(c, today).whole.let { it.old.days + it.new.days }.isEmpty() }
            if (!unsaid || day !in on && !out && (on.isNotEmpty() || day != today)) return "for $title they said ${days.sorted().joinToString(" or ")}, not $day. Pass that day, or no day if it wasn't for $title"
            if (day !in on) day = null
        }
        if (day != null && day < today) return "$day has passed. Ask for another day"
        val anyway = i.optBoolean("anyway") && ANYWAY.containsMatchIn(low)

        val habit = seen.habits[key.substringAfter(':').toLong()]?.takeIf { key.startsWith("h:") }
        val period = habit != null && (habit.frequencyMode == FrequencyMode.WEEKLY.ordinal || habit.frequencyMode == FrequencyMode.MONTHLY.ordinal)
        val wanted = day ?: said.whole.new.days.singleOrNull()?.takeIf { many == 1 }
        val base = drafted?.dates?.singleOrNull() ?: today
        // Nothing said about a day: it's the one in the suggestion they are looking at.
        val near = if (wanted == null && sits.isNotEmpty() && said.whole.let { it.old.days + it.new.days }.isEmpty()) sits.keys.sorted() else on
        if (out && from == null && near !== on) return Change(key, title, null, null, out = true, has = on)
        fun several() = "$title has a time on ${on.joinToString { words.day(it, today) }}. Ask which one, and pass it as on"
        val now: LocalDate? = when {
            // The day it was set for, also when the suggestion has moved it since.
            from != null -> sits.entries.firstOrNull { it.value == from && from !in sits }?.key ?: from
            habit != null && !period -> wanted ?: near.firstOrNull { it == base } ?: near.singleOrNull() ?: if (on.size > 1) return several() else null
            // "Push Thursday's run an hour later" is about that one. "Move it to Thursday" says where it goes.
            habit != null && wanted != null && wanted in on && !INTO_DAY.containsMatchIn(low) -> wanted
            habit != null && (MOVES.containsMatchIn(low) || wanted == null) -> (near - setOfNotNull(wanted)).let { left ->
                left.singleOrNull { it in said.whole.old.days } ?: left.singleOrNull() ?: left.singleOrNull { it in sits } ?: if (left.isEmpty()) null else return several()
            }
            // "Put a run on Thursday" adds one; only a move takes the other away.
            habit != null -> null
            else -> on.singleOrNull()
        }
        if (out) return (wanted ?: now).let { d -> Change(key, title, null, null, out = true, on = d, has = on, sits = d?.takeIf { it in sits }, origin = sits[d]) }
        val to = wanted ?: now ?: base
        if (to < today) return "that day has passed. Ask for another day"
        // "A quarter to ten", said at noon: the morning's has passed, so it's tonight's. They hear which one it became.
        val minute = desk.now().let { it.hour * 60 + it.minute }
        if (time != null && to == today && time < minute && time + SaidTime.HALF in minute until DAY && times.any { it.pm == null && it.minute == time }) time += SaidTime.HALF
        val open = time == null && after == null && before == null
        val part = if (!open) null else when (val p = part(key, title, low, seen)) { is String -> return p; is Pair<*, *> -> p.first as Int to p.second as Int; else -> null }
        // Already then, or on several days: only its length is new, and nothing is set before they have heard it.
        val then = part == null || near !== on && (sits.size > 1 || drafted!!.start(key, sits.keys.first())!! in part.first until part.second)
        if (minutes != null && open && then && (wanted == null || wanted in on)) return (wanted ?: now).let { d -> Change(key, title, null, minutes, on = d, anyway = anyway, named = wanted != null || from != null, has = on, sits = d?.takeIf { it in sits }, origin = sits[d]) }
        val own1 = habit != null && !period
        val stays = if (own1 && MOVES.containsMatchIn(low)) on.firstOrNull { it != to && (from == null || it == from) } else null
        return Change(
            key, title, Put(key, to, time, after ?: part?.first ?: 0, before ?: part?.second ?: DAY, minutes, if (own1) to else if (habit != null) now ?: to else null),
            minutes, false, now, anyway, stays?.let { "$title belongs to each of its days, so ${words.day(it, today)}'s stays." }, has = on, sits = now?.takeIf { it in sits }, origin = sits[now],
        )
    }

    /**
     * Morning, afternoon or evening, when that is where [title] should go: from and to, or null when none was said for it.
     * One in its name isn't, nor is where it is now or shouldn't be. A sentence that can be read two ways gives the question to ask back.
     */
    private fun part(key: String, title: String, low: String, seen: DaySeen): Any? {
        // Only beside the word it stands with in the name: "the walk this evening" says when, also for an evening walk.
        val name = title.lowercase().split(Regex("""\s+"""))
        val pairs = name.zipWithNext().filter { (a, b) -> PART.matches(a) || PART.matches(b) }
        fun bare(s: String) = pairs.fold(s) { all, (a, b) -> all.replaceFirst(Regex("(?<!\\w)${Regex.escape(a)}\\s+${Regex.escape(b)}(?!\\w)"), " ") }
        fun parts(s: String) = PART.findAll(s).map { it.value.let { p -> if (p == "tonight" || p == "night") "evening" else p } }.toSet()
        fun one(s: String) = TO_PART.find(s)?.groupValues?.get(1)?.let { parts(it).single() } ?: parts(s).singleOrNull()
        val clauses = bare(low.replace('’', '\'').replace(REMIND, " ")).replace(NOT_THEN, " ").split(CLAUSE)
        val at = clauses.indexOfFirst { names(title, it) }
        val own = clauses.getOrNull(at).orEmpty()
        val others = (seen.habits.values.map { "h:${it.id}" to it.title } + seen.tasks.values.map { "t:${it.id}" to it.title }).filter { it.first != key }.map { it.second }
        // What is said about another one of theirs isn't about this one.
        val rest = clauses.filterIndexed { i, c -> i != at && parts(c).isNotEmpty() && others.none { names(it, c) } }
        val part = when {
            parts(own).isNotEmpty() -> one(own)
            // "Move guitar and packing to the evening" says it for both.
            SaidWords(own, today).whole.let { it.new.days + it.old.days }.isEmpty() && !SaidWords(own, today).whole.let { it.new.times + it.old.times }.any() -> clauses.joinToString(", ").let { if (parts(it).isEmpty()) return null else one(it) }
            rest.isEmpty() -> return null
            else -> null
        } ?: return "they said ${parts(clauses.joinToString(" ")).joinToString(" and ")}. If that is when $title should be, pass after and before for it (morning 00:00-12:00, afternoon 12:00-18:00, evening 17:00-24:00). If not, pass after 00:00"
        return when (part) { "morning" -> 0 to 12 * 60; "afternoon" -> 12 * 60 to 18 * 60; else -> 17 * 60 to DAY }
    }

    /** Whether they said [minute], also in a place where a number needn't be a time. */
    private fun heard(said: SaidWords, minute: Int) = LocalTime.of(minute / 60 % 24, minute % 60).let { t -> said.whole.run { (old.times + new.times + loose).any { it.fits(t) } } }

    /** Something in the open suggestion. It changes, and needs a new yes. */
    private suspend fun revise(o: Open, changes: List<Change>, text: String): Outcome {
        val seen = look(o.draft.dates)
        var w = o.on(seen)
        changes.firstNotNullOfOrNull { c -> c.put?.let { misplaced(c, it, w) } }?.let { return fail(it) }
        val puts = changes.map { c ->
            if (c.out) w = w.leave(c.key, c.on?.takeIf { it in w.dates })
            // The one on the day they named, or the thing wherever it is.
            val at = c.on?.takeIf { c.named && c.minutes != null && c.put == null }?.let { w.start(c.key, it) }
            if (at != null) return@map c.with(Put(c.key, c.on!!, at, minutes = c.minutes, from = c.on))
            if (c.put == null && c.minutes != null) w = w.size(c.key, c.minutes)
            timed(c, w)
        }
        val (next, first, problems) = place(w, puts)
        return offered(o.with(next, text, o.told + changes.filter { it.minutes != null }.map { it.key }, seen.sure), seen, (first + changes.mapNotNull { it.note }).joinToString(" ").ifEmpty { null }, problems, again = true, was = o.draft)
    }

    /** [c] with the time it has now: kept when only its length changes, and stayed near when it goes to another day. */
    private fun timed(c: Change, w: WeekDraft): Change {
        val p = c.put?.takeIf { it.at == null } ?: return c
        if (c.stays || c.minutes != null && c.leaves == null) w.start(c.key, p.to)?.takeIf { it in p.after until p.before }?.let { return c.with(p.copy(at = it)) }
        val was = c.on?.takeIf { it != p.to }?.let { w.start(c.key, it) } ?: return c
        return if (was in p.after until p.before) c.with(p.copy(near = was)) else c
    }

    private class Placing(val draft: WeekDraft, val said: List<String>, val problems: List<String>) {
        operator fun component1() = draft
        operator fun component2() = said
        operator fun component3() = problems
    }

    /** [changes] put into [w]. What can't go where they said goes to the nearest time that fits, and is said. */
    private fun place(w: WeekDraft, changes: List<Change>): Placing {
        val puts = changes.mapNotNull { it.put }
        if (puts.isEmpty()) return Placing(w, emptyList(), emptyList())
        val sure = changes.filter { it.anyway }.map { it.key }.toSet()
        val (first, misses) = w.put(puts, sure)
        if (misses.isEmpty()) return Placing(first, emptyList(), emptyList())
        val next = puts.mapNotNull { p -> misses.firstOrNull { it.put == p }.let { m -> if (m == null) p else m.next?.let { p.copy(at = it) } } }
        val (moved, still) = if (next.isEmpty()) w to emptyList() else w.put(next, sure)
        val lost = misses.filter { it.next == null || still.any { s -> s.put.key == it.put.key } }
        val kept = if (still.isEmpty()) moved else w.put(next.filter { p -> still.none { it.put.key == p.key } }, sure).first
        return Placing(kept, (misses - lost.toSet()).map { words.instead(it, today) }, lost.map { words.noPlace(it, today) })
    }

    /** Not part of a suggestion: saved now, all of it in one step, or not at all when something is in the way. */
    private suspend fun directly(changes: List<Change>, text: String, alone: Boolean = true): Direct {
        fun nothing(why: String) = Direct(How.NOTHING, fail(why))
        val away = changes.filter { it.out }
        for (c in away) if (c.on == null || c.on !in desk.days(c.key)) return nothing("${c.title} has no time of its own ${c.on?.let { words.onDay(it, today) } ?: "on any day"}, so there is nothing to take off")
        val puts = changes.filter { !it.out }
        for (c in puts) if (c.put == null && c.on == null) return nothing("${c.title} has no time yet. Suggest a plan, or ask when it should be")
        val dates = puts.flatMap { listOfNotNull(it.put?.to, it.put?.from, it.on) } + away.mapNotNull { it.on } + puts.flatMap { if (it.key.startsWith("t:")) desk.days(it.key) else emptyList() }
        var seen = look(dates)
        // Due at a time today, it belongs to today until it's moved.
        if (puts.any { c -> c.key.startsWith("t:") && c.put != null && seen.facts.first { it.day.date == c.put.to }.things.none { it.key == c.key } }) seen = look(dates + today)
        val base = WeekDraft.of(seen.facts)
        val all = puts.map { c -> if (c.put != null) timed(c, base) else c.with(Put(c.key, c.on!!, base.start(c.key, c.on), minutes = c.minutes, from = c.on)) }
        all.firstNotNullOfOrNull { misplaced(it, it.put!!, base) }?.let { return nothing(it) }
        val told = all.filter { it.minutes != null }.map { it.key }.toSet()
        val (draft, instead, problems) = place(base, all)
        if (instead.isNotEmpty() || problems.isNotEmpty()) {
            if (instead.isEmpty()) return Direct(How.NOTHING, Outcome(JSONObject().put("ok", true).put("changed", false).put("say", problems.joinToString(" "))))
            // The other times wait for a yes. A suggestion that was open waits behind it.
            val was = open?.takeIf { it.fix }
            val moves = changes.filter { it.sits != null && it.moves } + was?.moves.orEmpty().filter { m -> all.any { it.key == m.key } }
            return Direct(How.OFFERED, offered(Open(draft, text, seen.sure, fix = true, told = told, under = if (was != null) was.under else open, moves = moves), seen, instead.joinToString(" "), problems))
        }
        val check = draft.check(seen.facts)
        // All of it or nothing: what can't be stored is said, never passed over.
        all.firstOrNull { c -> check.fits.none { (day, p) -> day == c.put!!.to && p.any { it.key == c.key } } }
            ?.let { return nothing("${it.title} can't go to ${words.day(it.put!!.to, today)}: it is done, resting or has changed. Nothing was changed. Say so") }
        val left = check.left + away.filter { it.key.startsWith("h:") }.map { it.key.substringAfter(':').toLong() to it.on!! }
        val sets = desk.save(check.fits, left, check.lengths.filterKeys { "t:$it" in told }, away.filter { it.key.startsWith("t:") }.map { it.key.substringAfter(':').toLong() })
        keepOver(draft, check.fits, seen)
        val also = if (alone) behind(text, changes) else null
        return Direct(How.SAVED, Outcome(words.moved(check.fits, away.map { it.title to it.on!! }, { k -> all.first { it.key == k }.title }, today, all.mapNotNull { it.note } + listOfNotNull(also)), back(sets)))
    }

    /** [draft] without what [changes] took from its days: planned elsewhere or taken off, it isn't suggested here as well. */
    private fun without(draft: WeekDraft, changes: List<Change>, fix: Boolean = false) = changes.fold(draft) { w, c ->
        (c.sits.takeIf { fix || c.moves } ?: c.on?.takeIf { c.out })?.takeIf { it in w.dates }?.let { w.leave(c.key, it) } ?: w
    }

    /** What waits under this one, now that [keys] are really set. */
    private suspend fun Open.next(keys: Set<String>, text: String): Open? =
        under?.let { u -> u.with(u.on(look(u.draft.dates), without(u.draft, moves.filter { it.key in keys })), text) }?.takeIf { it.draft.placed.isNotEmpty() }

    /** The open suggestion on the days as they are now. When that changed it, it needs a new yes. Says so, or null. */
    private suspend fun behind(text: String, moved: List<Change> = emptyList()): String? {
        val o = open ?: return null
        val seen = look(o.draft.dates)
        val left = without(o.draft, moved, o.fix)
        // They answered the question about another time with something else, and that is done.
        if (o.fix && left.placed.isEmpty()) {
            open = o.next(moved.map { it.key }.toSet(), text)
            return if (open == null) null else "The suggestion from before is still open."
        }
        val next = o.on(seen, left)
        if (next.placed == o.draft.placed) { open = o.with(draft = next); return "The suggestion from before is still open." }
        open = o.with(draft = next, said = text).takeIf { next.placed.isNotEmpty() }
        return if (open == null) null else "That changed the suggestion from before. Ask again before setting it."
    }

    /** Busy, and what now? What was set there gets another time, as a suggestion. */
    private suspend fun around(text: String, more: List<Busy>): Outcome {
        open?.takeIf { o -> more.any { it.day in o.draft.dates } }?.let { o ->
            val seen = look(o.draft.dates)
            var w = o.on(seen)
            // Also what they put there themselves: they said it doesn't suit any more.
            val hit = w.days.flatMap { d -> d.clashes.filter { it.with?.key?.startsWith("busy:") == true }.map { Put(it.key, d.day.date, from = d.day.date) } }
            if (hit.isNotEmpty()) w = w.put(hit).first
            return offered(o.with(w, text, sure = seen.sure), seen, again = true, was = o.draft)
        }
        val seen = look(more.map { it.day })
        val w = WeekDraft.mending(seen.facts)
        if (w.placed.isEmpty() && w.stuck.isEmpty()) return Outcome(JSONObject().put("ok", true).put("changed", false).put("say", "Nothing planned is in the way of that. Meru counts it as busy in this conversation."))
        return offered(Open(w, text, seen.sure, fix = true, under = open), seen)
    }

    /** Adds the stretches they're busy to what this conversation knows. What went wrong, or null. */
    private fun readBusy(a: JSONObject, said: SaidWords): Outcome? {
        val l = a.optJSONArray("busy") ?: return null
        val times = said.whole.let { it.old.times + it.new.times }
        for (n in 0 until l.length()) {
            val b = l.optJSONObject(n) ?: continue
            val day = date(b, "day") ?: today
            // Left out means from now, or until midnight. Something else than a time doesn't.
            for (key in listOf("from", "to")) if (b.optString(key).isNotBlank() && clock(b, key) == null) return fail("$key must be HH:MM or +minutes")
            val from = clock(b, "from") ?: if (day == today) desk.now().let { it.hour * 60 + it.minute } else 0
            val to = clock(b, "to")?.let { if (it == 0) DAY else it } ?: DAY
            if (to <= from || day < today) return fail("that stretch has passed, or ends before it starts")
            if (times.isNotEmpty() && listOf(from, to).none { heard(said, it) } && !said.whole.relative) return fail("those aren't the times they said")
            busy = if (b.optBoolean("out")) busy.filterNot { it.day == day && it.from < to && it.to > from } else (busy + Busy(day, from, to)).distinct()
        }
        return null
    }

    // ── Setting ──────────────────────────────────────────────────────────

    private suspend fun set(o: Open, text: String, heard: List<String>): Outcome {
        val named = plain(text).let { t -> SETS.matches(t) || behindYes(t).any(SETS::matches) } && !same(text, o.said)
        if (!named && place(o, heard) !in 0 until heard.size - 1) {
            open = o.with(said = text)
            return fail("their yes may be for something else, so nothing is set. Ask: shall I set the plan?")
        }
        return store(o, text)
    }

    /** "set", without a plain yes to a suggestion that is open. */
    private fun notYet(text: String, said: SaidWords): Outcome {
        val o = open
        if (o == null) return if (done != null && (said.agrees || plainYes(text, said))) already() else fail("no suggestion is open, so nothing was set. Use suggest first")
        return fail(if (same(text, o.said)) "nothing is set until they say yes to it. Say the suggestion and ask" else "they said more than yes, so nothing is set. Use change for what they want different")
    }

    private suspend fun store(o: Open, text: String): Outcome {
        val seen = look(o.draft.dates)
        if (o.sure && !seen.sure) {
            open = o.with(said = text.ifEmpty { o.said }, sure = false)
            return Outcome(words.unsure(seen, open!!.yes, open!!.no))
        }
        val check = o.draft.check(seen.facts)
        val sets = if (check.fits.isEmpty()) emptyList() else desk.save(check.fits, check.left, check.lengths.filterKeys { "t:$it" in o.told })
        val stored = sets.flatMap { s -> s.items.map { s.day to it.key } }.toSet()
        val lost = check.fits.flatMap { (day, all) -> all.filter { (day to it.key) !in stored }.map { day to HeldBack(it, o.draft.thing(it.key)?.title.orEmpty(), Held.GONE, null) } }
        val fits = check.fits.map { (day, all) -> day to all.filter { (day to it.key) in stored } }.filter { it.second.isNotEmpty() }
        keepOver(o.draft, fits, seen)
        open = o.next(stored.map { it.second }.toSet(), text)
        done = Done(desk.now(), o.yes)
        val behind = open?.let { "The suggestion from before is still open: ${words.brief(it.draft, today)}. Ask whether to set that too." }
        return Outcome(words.set(fits, check.held + lost, { o.draft.thing(it)?.title.orEmpty() }, today, behind), if (fits.isEmpty()) null else back(sets))
    }

    /** Put over a meeting on purpose: that's settled for this day. */
    private fun keepOver(w: WeekDraft, fits: List<Pair<LocalDate, List<Placed>>>, seen: Look) {
        for ((day, all) in fits) {
            val taken = seen.facts.first { it.day.date == day }.day.let { listOfNotNull(it.away) + it.taken }
            all.filter { p -> w.day(day) != null && taken.any { it.what == What.EVENT && p.meets(it) } }.forEach { desk.hours.keep(day, it.key) }
        }
    }

    private fun back(sets: List<SetPlan>): suspend () -> JSONObject = {
        val u = desk.undo(sets)
        done = null
        JSONObject().put("ok", true).put("say", PlanWords.undone(u)?.let { "${it.first}. ${it.second}" } ?: "Undone. ${if (u.back == 1) "It is" else "They are"} as before.")
    }

    private fun drop(text: String): Outcome {
        val o = open
        open = o?.under?.with(said = text)
        asked = null
        done = null
        return Outcome(JSONObject().put("ok", true).put("changed", false).put("say", if (o == null) "Okay. Nothing was set." else "Okay. Nothing changed."))
    }

    private fun already() = Outcome(JSONObject().put("ok", true).put("changed", false).put("say", "That is already set."))

    // ── Their hours ──────────────────────────────────────────────────────

    private suspend fun hours(a: JSONObject, text: String, said: SaidWords): Outcome {
        if (said.blank) return fail("Meru didn't hear what they said. Ask them to say it again")
        val was = desk.hours.state.value
        val times = said.whole.let { it.old.times + it.new.times }
        for (k in listOf("work_start", "work_end", "day_ends")) {
            if (a.optString(k).isBlank()) continue
            val at = clock(a, k) ?: return fail("$k must be HH:MM")
            if (times.isNotEmpty() && !heard(said, at)) return fail("$k isn't a time they said")
        }
        val changed = ArrayList<String>()
        for ((k, works) in listOf("day_off" to false, "day_on" to true)) {
            if (a.optString(k).isBlank()) continue
            val day = date(a, k) ?: return fail("$k must be YYYY-MM-DD")
            if (day < today || !said.whole.allows(day)) return fail("that isn't the day they said")
            desk.hours.work(day, works)
            changed += "${words.day(day, today).replaceFirstChar(Char::uppercase)} is ${if (works) "a work day" else "off"}."
        }
        if (a.has("remind")) { desk.hours.remind(a.optBoolean("remind")); changed += if (a.optBoolean("remind")) "Meru reminds them when something planned starts." else "No reminders for planned things." }
        if (listOf("work_days", "work_start", "work_end", "day_ends").any { a.optString(it).isNotBlank() }) {
            val old = was.hours
            val none = NONE.matches(a.optString("work_days").trim().lowercase())
            val days = if (none) emptySet() else weekdays(a.optString("work_days")) ?: return fail("work_days must be names of days, or none")
            val start = clock(a, "work_start") ?: old?.start; val end = clock(a, "work_end") ?: old?.end
            if (!none && (start == null || end == null || start == end)) return fail("ask when they start and stop work, or pass work_days none if they don't work")
            val until = clock(a, "day_ends") ?: old?.until ?: CalendarModel.bed(look(listOf(today)).first.moments)
            val h = Hours(if (none) emptySet() else days.ifEmpty { old?.days?.ifEmpty { null } ?: DayOfWeek.entries.take(5).toSet() }, if (none) 0 else start!!, if (none) 0 else end!!, if (none) 0 else old?.after ?: 0, until, old?.before ?: 0)
            desk.hours.save(h)
            changed += words.hours(h)
        }
        if (changed.isEmpty()) return fail("say which hours, or which day off")
        val say = changed.joinToString(" ")
        // They were asked so that a plan could be made: here it is.
        asked?.let { q ->
            if (desk.hours.state.value.hours != null) {
                asked = null
                return suggest(q.days, text, q.part, q.first).let { o -> Outcome(o.json.after(say)) }
            }
        }
        return Outcome(words.hoursSaved(say, behind(text))) { desk.hours.back(was); JSONObject().put("ok", true).put("say", "Undone. Your hours are as before.") }
    }

    /** Empty when none were named, null when they can't be read. */
    private fun weekdays(raw: String): Set<DayOfWeek>? {
        val low = raw.trim().lowercase()
        if (low.isEmpty()) return emptySet()
        if (Regex("""\b(every ?day|daily|all)\b""").containsMatchIn(low)) return DayOfWeek.entries.toSet()
        if (low.startsWith("weekday")) return DayOfWeek.entries.take(5).toSet()
        fun one(s: String) = DayOfWeek.entries.firstOrNull { s.length >= 3 && it.name.lowercase().startsWith(s.take(3)) }
        Regex("""^(\w+)\s*(?:-|–|to)\s*(\w+)$""").matchEntire(low)?.let { m ->
            val (from, to) = m.destructured.let { (x, y) -> (one(x) ?: return null) to (one(y) ?: return null) }
            return generateSequence(from) { it.plus(1) }.take(7).toList().let { it.take(it.indexOf(to) + 1) }.toSet()
        }
        return low.split(Regex("[^a-z]+")).filter { it.isNotEmpty() && it != "and" }.map { one(it) ?: return null }.toSet()
    }

    // ── What they said ───────────────────────────────────────────────────

    private fun plain(text: String) = text.lowercase().replace('’', '\'').replace(Regex("""[\s,.!?…—–-]+"""), " ").trim()
    private fun plainYes(text: String, said: SaidWords) = said.agrees || plain(text).let { t -> YES.matches(t) || SETS.matches(t) || behindYes(t).any { SETS.matches(it) || SaidWords(it, today).agrees } }

    /** "Looks good, set it": what stands behind an approval at the start. */
    private fun behindYes(t: String) = t.indices.filter { t[it] == ' ' && YES.matches(t.take(it)) }.map { t.drop(it + 1) }

    /** The same sentence, also when more of it has been written down since. */
    private fun same(a: String, b: String): Boolean {
        val x = plain(a); val y = plain(b)
        return x == y || x.isNotEmpty() && y.startsWith("$x ") || y.isNotEmpty() && x.startsWith("$y ")
    }

    /** Where in [heard] the sentence stands that made or last changed [o], or -1. */
    private fun place(o: Open, heard: List<String>) = if (o.said.isBlank()) -1 else heard.dropLast(1).indexOfLast { same(it, o.said) }

    /** Id and title, or why not. */
    private fun which(ref: String, seen: DaySeen): Any {
        val r = ref.trim()
        val all = seen.habits.values.map { "h:${it.id}" to it.title } + seen.tasks.values.filter { !it.done }.map { "t:${it.id}" to it.title }
        val key = Regex("""([ht]):?(\d+)""").matchEntire(r.lowercase())?.let { "${it.groupValues[1]}:${it.groupValues[2]}" }
        all.firstOrNull { it.first == key }?.let { return it }
        if (key != null) return "there is no open task or habit $r. Use find"
        all.filter { it.second.equals(r, true) }.ifEmpty { all.filter { r.isNotEmpty() && names(it.second, r.lowercase()) } }.let { hits ->
            return hits.singleOrNull() ?: if (hits.isEmpty()) "no task or habit called \"$r\". Use find" else "\"$r\" could be ${hits.take(5).joinToString { "${it.first.replace(":", "")} ${it.second}" }}. Ask which one"
        }
    }

    private fun wordsOf(s: String) = s.lowercase().split(Regex("""[^\p{L}\p{M}\p{N}]+""")).filter { it.isNotEmpty() }
    private fun close(a: String, b: String) = a == b || a.length >= 3 && b.length >= 3 && (a.startsWith(b.take(5)) || b.startsWith(a.take(5)))
    private fun telling(title: String) = wordsOf(title).filter { it.length > 2 && it !in PLAIN }.ifEmpty { wordsOf(title) }
    private fun names(title: String, text: String) = wordsOf(text).let { w -> telling(title).any { t -> w.any { close(it, t) } } }

    /** Another thing the sentence names in full, when it doesn't name this one at all. */
    private fun otherNamed(key: String, title: String, seen: DaySeen, text: String): String? {
        if (names(title, text)) return null
        val w = wordsOf(text)
        val all = seen.habits.values.map { "h:${it.id}" to it.title } + seen.tasks.values.filter { !it.done }.map { "t:${it.id}" to it.title }
        return all.firstOrNull { (k, t) -> k != key && telling(t).all { x -> w.any { close(it, x) } } }?.second
    }

    private fun old(at: LocalDateTime, now: LocalDateTime) = Duration.between(at, now).toMinutes() >= OPEN_MINUTES
    private fun date(a: JSONObject, key: String): LocalDate? = a.optString(key).trim().ifEmpty { null }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    private fun clock(a: JSONObject, key: String): Int? = a.optString(key).trim().let { if (it == "24:00") DAY else VoiceActions.clock(it)?.let { t -> t.hour * 60 + t.minute } }
    private fun fail(why: String) = Outcome(JSONObject().put("error", why))

    private companion object {
        /** A call can be paused for hours and gone on with. What was asked meanwhile decides whether a yes is for it, not the clock. */
        const val OPEN_MINUTES = 12 * 60L
        val TAP = Regex("""p\d+""")
        /** What a yes or a no can come in as. */
        val ANSWERS = setOf("set", "suggest", "change", "drop")
        /** Words of a no to the whole suggestion. They don't point at a thing in it that has one in its name. */
        val NO_TO_ALL = setOf("no", "not", "now", "never", "mind", "leave", "cancel", "forget", "drop", "skip", "stop", "thanks", "thank", "that", "this", "plan", "whole", "all", "everything", "any", "suggestion", "don", "want", "out", "but", "you", "can", "them")
        val WEEK = Regex("""\bweek\b""")
        val NEXT_WEEK = Regex("""\bnext week\b""")
        val YES = Regex("""((yes|yeah|yep|sure|ok|okay|right|great|perfect|good|nice|cool|lovely|fine) )*((that |this |it )?(sounds|looks|works|is|'s)( (good|great|fine|right|perfect|ok|okay|for me))*|that's (good|great|fine|right|perfect|okay|ok)|great|perfect|good|fine|i like it|let's do (it|that|this))( (yes|please|thanks|thank you|meru))*""")
        val SETS = Regex("""((yes|yeah|yep|sure|ok|okay|great|perfect|good|please) )*(can you )?((set|save|keep|confirm|use|lock in)( up)? (it|that|this|them|(the|this|that|my) (plan|week|day|suggestion)|everything|all( of (it|that|them))?)|lock (it|that|this|them) in)( (please|thanks|thank you|meru|now|then))*""")
        val ASKS = Regex("""\b(first|last|earlier|later|before|after|busy|free|skip|leave|out|without|drop|off|add|plan|put|do|longer|shorter|minutes?|hours?|swap|switch|instead|anyway|another|different|not|no|clear|find|takes?|needs?|morning|afternoon|evening|tonight)\b""")
        val MOVES = Regex("""\b(move|moved|shift|push|instead|reschedule|swap|switch|change|bring|postpone|delay)\b""")
        val ANYWAY = Regex("""\b(anyway|anyways|still|regardless|even so|even though|doesn't matter|don't care|on top|overlap|that's fine|same time)\b""")
        val THIS_DAY = Regex("""\bthis (morning|afternoon|evening)\b""")
        val PART = Regex("""\b(morning|afternoon|evening|tonight|night)\b""")
        /** "Good morning, plan my day" names no part of it. */
        val GREETING = Regex("""\bgood (morning|afternoon|evening|night)\b""")
        val DAY_PART = Regex("""\b(tonight|(morning|afternoon|evening|night)s?)\b""")
        /** "My evenings", "every morning", "every day from five". */
        val EVERY = Regex("""\b(mornings|afternoons|evenings|nights|(every|each) (\w+ )?(morning|afternoon|evening|night|day))\b""")
        /** A stretch as long as this, and not said, is only a day. */
        val WAKING = 9 * 60..21 * 60
        /** "To tomorrow evening" is where it goes. */
        val TO_PART = Regex("""\b(?:in)?to\s+(?:(?:the|this|next|today|tomorrow|\w+day)\s+){0,3}(morning|afternoon|evening|tonight|night)\b(?!'s)""")
        /** "Not in the morning", "instead of the morning", and "this morning's", which is where it is now. */
        val NOT_THEN = Regex("""(?:\b(?:instead of|rather than|(?<!why )not)|n't(?!\s+(?:we|you|i)\b))\s+(?:\w+\s+){0,4}?(?:morning|afternoon|evening|tonight|night)\b|\b(?:morning|afternoon|evening|tonight|night)'s\b""")
        val REMIND = Regex("""\bremind(er)?\b.*$""")
        val CLAUSE = Regex("""[,;]\s*|\s+and\s+(?:then\s+)?|\s+then\s+""")
        /** "To Thursday" is where something goes. */
        val INTO_DAY = Regex("""\bto (the |next |this )?(monday|tuesday|wednesday|thursday|friday|saturday|sunday|today|tonight|tomorrow|day after|\d+(st|nd|rd|th))\b""")
        val NONE = Regex("""(none|no|never|no days|i don't work)""")
        /** Too common to tell one thing from another. */
        val PLAIN = setOf("the", "and", "for", "with", "put", "set", "get", "make", "take", "move", "plan", "add", "day", "week", "time", "today", "tomorrow", "morning", "afternoon", "evening", "tonight", "night", "minutes", "hours", "hour")
    }
}
