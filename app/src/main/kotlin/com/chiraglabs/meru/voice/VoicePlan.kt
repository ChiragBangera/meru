package com.chiraglabs.meru.voice

import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.SetPlan
import com.chiraglabs.meru.live.EventCard
import com.chiraglabs.meru.live.Outcome
import com.chiraglabs.meru.live.SaidTime
import com.chiraglabs.meru.live.SaidWords
import com.chiraglabs.meru.live.SentDay
import com.chiraglabs.meru.live.Tools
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
import com.chiraglabs.meru.plan.Planning
import com.chiraglabs.meru.plan.Put
import com.chiraglabs.meru.plan.QUARTER
import com.chiraglabs.meru.plan.Rank
import com.chiraglabs.meru.plan.WeekDraft
import com.chiraglabs.meru.plan.What
import com.chiraglabs.meru.plan.Why
import org.json.JSONArray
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

    /** What waits for a yes. [said]: the sentence it was made or last changed in. [fix]: only another time for what they moved. [told]: lengths they gave. [moves]: what a yes to this takes out of the suggestion [under] it. [rules]: what they asked of it, which every later version keeps. [from]: how much Meru had said when it was made. */
    private inner class Open(val draft: WeekDraft, val said: String, val sure: Boolean, val fix: Boolean = false, val told: Set<String> = emptySet(), var under: Open? = null, val moves: List<Change> = emptyList(), val rules: Rules = Rules(), val from: Int = replies) {
        val at: LocalDateTime = desk.now()
        val yes = "p${tap++}"
        val no = "p${tap++}"
        /** What Live was given to say about all of it, and the short way for beside the card. */
        var full = ""
        var short = ""

        fun with(draft: WeekDraft = this.draft, said: String = this.said, told: Set<String> = this.told, sure: Boolean = this.sure, rules: Rules = this.rules) =
            Open(draft, said, sure, fix, told, under, moves, rules, from).also { if (draft.placed == this.draft.placed) { it.full = full; it.short = short } }
        /** The draft on what the days look like now. Meru still picks only in its own part of them. */
        fun on(seen: Look, draft: WeekDraft = this.draft) = draft.with(rules.on(seen))
        /** Whether [key] is part of what was suggested. */
        fun has(key: String) = draft.placed.any { it.second.key == key } ||
            !fix && (draft.unsized.any { it.key == key } || draft.unfit.any { it.thing.key == key } || draft.days.any { key in it.out })
        /** Something in it is what they asked for, not only Meru's own pick. */
        val theirs get() = fix || told.isNotEmpty() || draft.days.any { d -> d.out.isNotEmpty() || d.placed.any { it.hand } }
    }

    /**
     * What they asked of a suggestion. [part] of the day, [only] these things, [most] so many, [gone]: left out by them (on a
     * day, or everywhere), [less]: so many on a day, [skip]: days they don't want planned, [turn]: which version, and [shown]: the ones they had.
     */
    private data class Rules(
        val part: Pair<Int, Int>? = null, val only: Set<String>? = null, val most: Int? = null, val gone: Set<Pair<String, LocalDate?>> = emptySet(),
        val less: Map<LocalDate, Int> = emptyMap(), val skip: Set<LocalDate> = emptySet(), val turn: Int = 0, val shown: Set<Set<Triple<LocalDate, String, Int>>> = emptySet(),
    ) {
        fun on(seen: Look) = seen.facts.map { it.within(part).want(only) }
        fun without(facts: List<Facts>): Map<LocalDate, Set<String>> = facts.associate { f ->
            val day = f.day.date
            day to gone.filter { it.second == null || it.second == day || it.first.startsWith("t:") }.map { it.first }.toSet() + (if (only == null) emptyList() else f.things.map { it.key }.filter { it !in only })
        }
    }

    /** What they asked to plan before Meru knew their hours. */
    private class Asked(val at: LocalDateTime, val days: List<LocalDate>, val first: String?, val wish: Wish)

    /** What a suggestion is asked to be this time. [on]: only this day of it. [gone]: without these. [each]: so many on every day. */
    private class Wish(val part: Pair<Int, Int>? = null, val only: Set<String>? = null, val most: Int? = null, val lighter: Boolean = false, val other: Boolean = false, val skip: Set<LocalDate> = emptySet(), val seen: Boolean = true, val on: LocalDate? = null, val gone: Set<Pair<String, LocalDate?>> = emptySet(), val each: Boolean = false)

    /** What a yes saved. [left] and [lengths] put back what is taken out of it again. */
    private class Done(val at: LocalDateTime, val yes: String, var sets: List<SetPlan> = emptyList(), val titles: Map<String, String> = emptyMap(), val lengths: Map<Long, Int> = emptyMap())

    private val words = PlanAnswers(is24)
    private var tap = 1
    private var open: Open? = null
    private var done: Done? = null
    private var asked: Asked? = null
    /** Told in this conversation. */
    private var busy: List<Busy> = emptyList()
    /** The part of it that is only kept free, because they said so. */
    private var spared: Set<Busy> = emptySet()
    /** The buttons that carry on once voice may see the calendar. */
    private var turnOn: Pair<String, suspend () -> Outcome>? = null
    /** How much Meru has said in this conversation. */
    private var replies = 0
    /** The sentences before this one. */
    private var earlier = ""
    /** What a lookup gave for this sentence, or null. */
    private var web: WebFacts? = null
    /** A length that was taken from it: Meru says where it is from. */
    private val sized = linkedMapOf<String, Int>()
    /** The sentence Live was told it had missed a part of. Once is enough. */
    private var nudged = ""

    private val today: LocalDate get() = desk.now().toLocalDate()

    /** A new conversation: nothing from the last one counts. */
    fun end() { open = null; done = null; asked = null; busy = emptyList(); spared = emptySet(); turnOn = null; nudged = ""; earlier = ""; replies = 0 }

    /** The suggestion that still waits for a yes or a no, for a conversation that starts anew. */
    fun waiting(): String = open?.takeIf { !old(it.at, desk.now()) }?.let {
        "Open suggestion, not set yet, waiting for their yes, a change or a no: ${words.brief(it.draft, today)}"
    }.orEmpty()

    suspend fun run(sent: JSONObject, heard: List<String>): Outcome {
        web = WebFacts.of(sent)
        sized.clear()
        return ran(sent, heard).also { o ->
            if (sized.isNotEmpty() && !o.json.has("error")) {
                // Said first, so that a question stays last.
                val from = sized.entries.joinToString(" ") { (title, m) -> "$title takes ${Reports.duration(m.toDouble())}, from the web." }
                for (k in listOf("say", "brief")) if (o.json.optString(k).isNotBlank()) o.json.put(k, "$from ${o.json.getString(k)}")
            }
        }
    }

    private suspend fun ran(sent: JSONObject, heard: List<String>): Outcome {
        val now = desk.now()
        if (open?.let { old(it.at, now) } == true) open = null
        if (done?.let { old(it.at, now) } == true) done = null
        if (asked?.let { old(it.at, now) } == true) asked = null
        val text = heard.lastOrNull().orEmpty().trim()
        val a = backed(sent, text)
        earlier = heard.dropLast(1).joinToString(". ").lowercase()
        replies = ToldPlan.count(a)
        val said = SaidWords(text, today)
        val what = a.optString("do").trim().lowercase()
        open?.let { o ->
            // A no they said meanwhile counts, also when Live didn't pass it on.
            if (heard.drop(place(o, heard) + 1).dropLast(1).any { SaidWords(it, today).refuses }) open = null
            else if (what in ANSWERS && said.refuses) return drop(text)
            else if (what in ANSWERS && plainYes(text, said)) return set(o, text, heard, ToldPlan.of(a, o.from))
        }
        if (open == null) {
            // "Yes" to "when do you work?" answers nothing.
            if (asked != null && what in ANSWERS && plainYes(text, said)) return Outcome(words.askHours(again = true))
            done?.takeIf { what in ANSWERS && Duration.between(it.at, now).toMinutes() < BACK_MINUTES }?.let { d -> takeBack(d, a, text, said)?.let { return it } }
        }
        open?.takeIf { !it.fix && what in ANSWERS }?.let { o -> plainly(o, a, text, said) }?.let { b ->
            return when (b.optString("do")) { "set" -> set(open!!, text, heard, ToldPlan.of(a, open!!.from)); "change" -> change(b, text, said); else -> asks(b, text, said) }
        }
        if (what in listOf("change", "drop", "set") && items(a).isEmpty() && a.optJSONArray("busy") == null && open?.let { spares(it, text.lowercase().replace('’', '\'')) } == true) return asks(a, text, said)
        // "Not tonight", to a plan for today, is a no and nothing more.
        if (what in ANSWERS && open?.draft?.dates?.singleOrNull() == today && NOT_NOW.matches(plain(text))) return drop(text)
        return when (what) {
            "free" -> free(a, said)
            "suggest" -> if (items(a).isEmpty()) asks(a, text, said) else both(a, text, said, heard)
            "change" -> if (open?.fix != false || WISHES.none(a::has)) change(a, text, said) else if (items(a).isEmpty()) asks(a, text, said) else both(a, text, said, heard)
            "set" -> notYet(text, said)
            // "Leave the shelf out" is about the shelf, not a no to all of it.
            "drop" -> when {
                open?.let { oneOf(it, text) } == true -> fail("they said more than no, so the suggestion is still open. Use change with items: out for what to leave out, day and time for what moves")
                open == null && done != null -> fail("the plan is set, and this changed nothing. If they want one thing out of it, use change with out. If they want all of it back, use undo. Else ask")
                open != null && TOO_MUCH.containsMatchIn(text.lowercase()) -> fail("that isn't a no: they want less. The suggestion is still open. Use suggest with lighter")
                open != null && !clearNo(text, said) -> fail("that isn't a clear no, so the suggestion is still open. Use change or suggest for what they want different, or ask whether to leave all of it")
                else -> drop(text)
            }
            "hours" -> hours(a, text, said)
            else -> fail("do must be free, suggest, change, set, drop or hours")
        }
    }

    /** [sent] without what Live made up. "Plan my evening" moves nothing by itself, and "keep Friday free" asks for nothing lighter. */
    private suspend fun backed(sent: JSONObject, text: String): JSONObject {
        val low = text.lowercase().replace('’', '\'')
        val a = JSONObject(sent.toString())
        val does = a.optString("do").trim().lowercase()
        if (does !in ACTIONS && (open?.fix == false || PLANS.containsMatchIn(low))) { a.put("do", "suggest"); if (does in WISHES) a.put(does, true) }
        // "Sun 2026-12-27" is a day too.
        for (i in items(a)) for (k in listOf("day", "on")) DATE.find(i.optString(k))?.let { i.put(k, it.value) }
        if (items(a).isNotEmpty() && !DIFFERENT.containsMatchIn(low)) a.remove("other")
        // "At most two", with one thing named and no number said.
        if (items(a).isNotEmpty() && Tools.numbers(low).isEmpty() && !FEW.containsMatchIn(low)) a.remove("most")
        // "Plan it for tomorrow evening" is about that one thing, not a plan for the whole day.
        if (does == "suggest" && open?.fix != false && items(a).isNotEmpty() && WISHES.none(a::has) && ONE_THING.containsMatchIn(low) && !PLANS.containsMatchIn(low.replace(ONE_THING, " "))) items(a).mapNotNull { i -> i.optString("item").ifBlank { null } }.takeIf { it.size == items(a).size }?.let { a.put("only", JSONArray(it)) }
        // A time they finish work, in a sentence that is about no such thing.
        if (does != "hours" && !WORKING.containsMatchIn(low)) SaidWords(text, today).let { said -> for (k in listOf("work_start", "work_end")) if (clock(a, k)?.let { heard(said, it) } == false) a.remove(k) }
        if (a.optString("do").trim().equals("suggest", true) && items(a).isNotEmpty() && PLANS.containsMatchIn(low) && !POINTS.containsMatchIn(low)) {
            val seen = look(listOf(today)).first
            // What Meru doesn't know is told to Live, and not left out in silence.
            // "Workout at seven" can be the gym: a time they said is kept.
            val words = SaidWords(text, today)
            val said = items(a).filter { i -> i.optBoolean("out") || AT.containsMatchIn(low) && clock(i, "time")?.let { heard(words, it) } == true || (which(i.optString("item"), seen) as? Pair<*, *>)?.let { names(it.second as String, text) } != false }
            if (said.isEmpty()) a.remove("items") else a.put("items", JSONArray(said))
        }
        val o = open?.takeIf { !it.fix }
        // "Only two things", and nobody passed it on.
        AT_MOST.find(low)?.let { m -> Tools.numbers(m.groupValues[1]).singleOrNull()?.toInt() }?.takeIf { it > 0 && !a.has("most") && !a.has("only") && items(a).isEmpty() && (o != null || PLANS.containsMatchIn(low)) }
            ?.let { a.put("most", it); if (does != "free" && does != "hours") a.put("do", "suggest") }
        if (o == null) return a
        if (spares(o, low)) { RANGE.forEach(a::remove); if (!LESS.containsMatchIn(low)) a.remove("lighter"); if (!AGAIN.containsMatchIn(low)) a.remove("other") }
        return a
    }

    /**
     * "Yes, but not the shelf", "just the guitar then": Gemini calls these a yes, and doesn't get over the refusal.
     * Sentences that are only about things Meru knows by name are read here. Null for all others.
     */
    private suspend fun plainly(o: Open, a: JSONObject, text: String, said: SaidWords): JSONObject? {
        val low = text.lowercase().replace('’', '\'').trim().trimEnd('.', '!', ' ')
        if (PLANS.containsMatchIn(low) || said.whole.let { it.old.times + it.new.times }.isNotEmpty()) return null
        val body = low.replaceFirst(LEAD_IN, "")
        val but = ALL_BUT.matchEntire(body)?.groupValues?.get(1)
        val not = if (but != null) null else (NOT_IT.matchEntire(body) ?: IT_OUT.matchEntire(body))?.groupValues?.get(1)
        val rest = but ?: not ?: JUST_IT.matchEntire(body)?.groupValues?.get(1) ?: return null
        val seen = look(listOf(today)).first
        val all = seen.habits.values.map { "h:${it.id}" to it.title } + seen.tasks.values.filter { !it.done }.map { "t:${it.id}" to it.title }
        val inIt = o.draft.placed.map { it.second.key }.toSet() + o.draft.unsized.map { it.key }
        val w = (wordsOf(rest) - FILLING).ifEmpty { return null }
        val hits = all.associate { (k, t) -> k to w.filter { x -> telling(t).any { close(x, it) } }.toSet() }.filterValues { it.isNotEmpty() }
        // Of two that a word fits, the one in the suggestion is meant, or the one more of the words fit.
        val keys = w.map { x ->
            val fit = hits.filterValues { x in it }.ifEmpty { return null }
            val best = fit.filterKeys { it in inIt }.ifEmpty { fit }.let { l -> l.filterValues { v -> v.size == l.values.maxOf { it.size } } }
            best.keys.singleOrNull() ?: return null
        }.toSet()
        // Live passed it on, perhaps with a day.
        val sent = items(a).mapNotNull { (which(it.optString("item"), seen) as? Pair<*, *>)?.first }
        if (not != null && sent.any { it in keys } || not == null && a.has("only")) return null
        fun ids(l: Collection<String>) = l.map { it.replace(":", "") }
        (WISHES + RANGE + "items" + "busy").let { l -> l.forEach(a::remove) }
        if (not == null) return JSONObject(a.toString()).put("do", "suggest").put("only", JSONArray(ids(keys)))
        val out = keys.filter { it in inIt }
        if (out.isNotEmpty()) return JSONObject(a.toString()).put("do", "change").put("items", JSONArray(ids(out).map { JSONObject().put("item", it).put("out", true) }))
        // It wasn't in it, so the yes is for all of it.
        return if (AGREES.containsMatchIn(low)) JSONObject().put("do", "set") else null
    }

    /** Whether [text] names one of several things in [o], and so isn't a no to all of it. */
    private fun oneOf(o: Open, text: String): Boolean {
        val keys = o.draft.placed.map { it.second.key } + o.draft.unsized.map { it.key }
        if (keys.size < 2) return false
        val w = wordsOf(text) - NO_TO_ALL - PLAIN
        return keys.any { k -> telling(o.draft.thing(k)?.title.orEmpty()).any { t -> w.any { close(it, t) } } }
    }

    /** A no in other words: it begins with one or is made of nothing else, and asks for nothing different. */
    private fun clearNo(text: String, said: SaidWords): Boolean {
        val w = wordsOf(text)
        if (w.all { it in NO_TO_ALL || it in PLAIN || it in NO_WORDS }) return w.any { it in NO_WORDS || it in NO_START }
        val rest = text.lowercase().replaceFirst(Regex("""^\W*\w+"""), "").replace(LEAVE_BE, " ")
        return w.firstOrNull() in NO_START && (!said.asksChange || rest.isBlank()) && !ASKS.containsMatchIn(rest) && said.whole.let { it.old.times + it.new.times }.isEmpty()
    }

    fun owns(id: String) = TAP.matches(id)

    /** A tap on the card. It is its own request, so no words are read for it. */
    suspend fun answer(id: String): Outcome {
        turnOn?.takeIf { it.first == id }?.let { turnOn = null; return it.second() }
        val o = open?.takeIf { !old(it.at, desk.now()) }
        return when (id) {
            o?.yes -> store(o!!, "", tapped = true)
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

    /** The days to plan or look at, without the ones they don't want. */
    private fun range(a: JSONObject, said: SaidWords): Range {
        val low = said.text.lowercase()
        val sent = a.optJSONArray("days").let { l -> (0 until (l?.length() ?: 0)).map { SentDay.of(l!!.optString(it)) ?: return Range.No("days must be YYYY-MM-DD") } }.toSortedSet()
        val not = skipped(low)
        if (WEEK.containsMatchIn(low) && !NEXT_WEEK.containsMatchIn(low) && !SOME_WEEK.containsMatchIn(low) && (asked(said).let { it.old.days + it.new.days } - not).isEmpty()) return stretch(a, said, not).let { r -> if (r is Range.Days) (r.all - not).let { if (it.isNotEmpty()) Range.Days(it) else Range.No("they don't want that day planned. Ask which day") } else r }
        val spoken = (asked(said).let { it.old.days + it.new.days } - not).let { all -> all.filter { d -> d.minusWeeks(1) !in all || d in sent }.toSortedSet() }
        // "Monday and Saturday" are two days, also when Live sends one of them or all from the one to the other.
        val listed = spoken.size > 1 && LISTED.containsMatchIn(low) && !STRETCH.containsMatchIn(low)
        val some = if (sent.isNotEmpty()) sent.toList() else if (listed && SentDay.of(a.optString("from")).let { it == null || it in spoken }) spoken.toList() else emptyList()
        if (listed && sent.isNotEmpty() && spoken.any { it !in sent }) return Range.No("they also said ${(spoken - sent).joinToString(" and ")}. Pass all of the days")
        val r = if (some.isNotEmpty()) some.filter { it >= today }.take(7).let { if (it.isEmpty()) Range.No("that day has passed") else Range.Days(it) } else stretch(a, said, not)
        return if (r !is Range.Days || not.isEmpty()) r else (r.all - not).let { if (it.isNotEmpty()) Range.Days(it) else Range.No("they don't want that day planned. Ask which day") }
    }

    /** The sentence without the days that are about something else: "keep Friday evening free", "I finish at four today". */
    private fun asked(said: SaidWords) = said.text.lowercase().replace('’', '\'').let { t -> if (keptFree(t) == null) t else dated(t) }.let { low -> (listOf(KEEP_DAY, KEEP_FREE, KEEP_PART, WORK_DAY) + (if (WEEK.containsMatchIn(low)) listOf(NO_THING, OFF_DAY) else emptyList()) + if (WEEK.containsMatchIn(low) || open?.let { !it.fix && it.draft.dates.size > 1 } == true && !PLANS.containsMatchIn(low)) listOf(LATE) else emptyList()).fold(low) { t, r -> t.replace(r, " ") } }.let { SaidWords(it, today).whole }

    /** "Tonight" is today's evening. */
    private fun dated(low: String) = low.replace(Regex("""\btonight\b"""), "today evening").replace(Regex("""\bthis (morning|afternoon|evening)\b"""), "today $1")
    /** "Keep Friday evening free", "nothing tonight": the day, or none, and the part of it. */
    private fun keptFree(low: String): Pair<String, String>? = dated(low).let { KEEP_FREE.find(it) ?: KEEP_PART.find(it) }?.let { it.groupValues[1] to it.groupValues[2] }

    /** The days in "except Friday", "but not on Friday", "keep Friday free". */
    private fun skipped(all: String): Set<LocalDate> = all.replace(LATE, " ").let { low -> EXCEPT.findAll(low) + NOT_DAY.findAll(low) + KEEP_DAY.findAll(low) }.flatMap { m -> SaidWords(m.value, today).whole.let { it.old.days + it.new.days }.flatMap { d -> if (WEEKDAY.containsMatchIn(m.value)) any(d) else listOf(d) } }.toSet()

    /** A weekday's name is about whichever of them is being planned. */
    private fun any(d: LocalDate) = listOf(d.minusWeeks(1), d, d.plusWeeks(1)).filter { it >= today }

    /** "My week" is what's left of it up to Sunday, whatever days were sent. */
    private fun stretch(a: JSONObject, said: SaidWords, not: Set<LocalDate>): Range {
        val from = SentDay.of(a.optString("from")); val to = SentDay.last(a.optString("to"), from ?: today)
        if (a.optString("from").isNotBlank() && from == null || a.optString("to").isNotBlank() && to == null) return Range.No("from and to must be YYYY-MM-DD")
        val days = asked(said).let { it.old.days + it.new.days } - not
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

    private fun items(a: JSONObject): List<JSONObject> = a.optJSONArray("items").let { l -> (0 until (l?.length() ?: 0)).mapNotNull { l!!.optJSONObject(it) } }

    /** "Only two things, and guitar at eight": what changes in the open suggestion first, and then the rest of it. In a new one it's the other way round. */
    private suspend fun both(a: JSONObject, text: String, said: SaidWords, heard: List<String>): Outcome {
        fun part(items: Boolean) = JSONObject(a.toString()).apply { if (items) (WISHES + RANGE).forEach(::remove) else remove("items") }
        val o = open?.takeIf { !it.fix }
        val (gone, moved) = items(a).partition { it.optBoolean("out") }
        val days = when (val r = range(a, said)) { is Range.Days -> r.all; is Range.No -> return fail(r.why) }
        val (first, then) = if (o != null && (again(o, a, text.lowercase(), said) || o.draft.dates.containsAll(days) && WISHES.any(a::has))) {
            val one = change(part(true), text, said)
            if (one.json.has("error") || open?.fix != false) return one
            one to asks(part(false), text, said)
        } else {
            val seen = look(listOf(today)).first
            val out = gone.map { i ->
                val (key, title) = when (val w = which(i.optString("item"), seen)) { is Pair<*, *> -> w.first as String to w.second as String; else -> return fail("$w") }
                if (!names(title, text)) return fail("they didn't say to leave $title out")
                // "No guitar on Friday": only Friday's goes.
                val said1 = NO_THING.findAll(text.lowercase()).firstOrNull { names(title, it.value) }?.let { m -> SaidWords(m.value, today).whole.let { it.old.days + it.new.days }.flatMap(::any).firstOrNull { it in days } }
                key to (said1 ?: (date(i, "on") ?: date(i, "day"))?.takeIf { days.size > 1 && it in days })
            }.toSet()
            val one = asks(part(false), text, said, out)
            if (one.json.has("error") || moved.isEmpty() || open?.fix != false) return one
            val two = change(part(true).put("items", JSONArray(moved)), text, said)
            // "Only two things, and guitar at eight" is two with guitar. The hours are saved already.
            if (two.json.has("error") || open?.fix != false || !a.has("most")) one to two
            else (if (one.undo != null) one else two) to asks(part(false).apply { remove("work_start"); remove("work_end"); remove("busy") }, text, said)
        }
        if (then.json.has("error")) return then
        // One of them was saved: that is said first, and can be undone.
        val saved = listOf(first, then).firstOrNull { it.undo != null } ?: return then
        return if (saved === then) then else Outcome(then.json.after(saved.json.optString("say")).put("changed", true), saved.undo)
    }

    /** Whether they want another version of [o], and not a new plan. */
    private fun again(o: Open, a: JSONObject, low: String, said: SaidWords) = (AGAIN.containsMatchIn(low) || WISHES.any(a::has) || spares(o, low)) && a.optJSONArray("days") == null && (asked(said).let { it.old.days + it.new.days } - skipped(low)).isEmpty() &&
        // "Make the week lighter" is about the one that is open.
        (!WEEK.containsMatchIn(low) || o.draft.dates.size > 1 && WISHES.any(a::has) && !PLANS.containsMatchIn(low)) &&
        SentDay.of(a.optString("from")).let { it == null || it in o.draft.dates }

    /** "Keep Friday free", "nothing tonight": about days of what is open, and no new plan. */
    private fun spares(o: Open, low: String) = !o.fix && !PLANS.containsMatchIn(low.replace("don't plan", " ")) && (o.draft.dates.size > 1 && skipped(low).any { it in o.draft.dates } || keptFree(low) != null || lateFrom(low) != null)

    /** A suggestion, or another version of the one that is open, as they want it. */
    private suspend fun asks(a: JSONObject, text: String, said: SaidWords, gone: Set<Pair<String, LocalDate?>> = emptySet()): Outcome {
        val low = text.lowercase().replace('’', '\'')
        val o = open?.takeIf { !it.fix }
        val r = range(a, said)
        // "Make Friday lighter", with the week open: Friday changes, and the other days stay.
        val on = (r as? Range.Days)?.all?.singleOrNull()?.takeIf { d -> o != null && o.draft.dates.size > 1 && d in o.draft.dates && WISHES.any(a::has) && a.optJSONArray("only") == null && !PLANS.containsMatchIn(low) && d !in skipped(low) &&
            (d in asked(said).let { it.old.days + it.new.days } || SentDay.of(a.optString("from")) == d) }
        if (on != null && a.optBoolean("other")) return fail("another version is always of all the days. Ask what they want different on that day, and use change")
        val again = o != null && again(o, a, low, said)
        val skip = skipped(low)
        val days = when {
            // The whole of it, without what they leave out now.
            again || on != null -> o!!.draft.dates.filter { it >= today && it !in skip }
            r is Range.No -> return fail(r.why)
            else -> (r as Range.Days).all.let { all -> (all - o?.rules?.skip.orEmpty().filter { it !in said.whole.let { w -> w.old.days + w.new.days } }.toSet()).ifEmpty { all } }
        }
        if (days.isEmpty()) return fail("that day has passed. Ask which day to plan")
        a.optJSONArray("busy")?.let { l -> for (n in 0 until l.length()) l.optJSONObject(n)?.let { b -> if (b.optString("day").isBlank() && days.size == 1) b.put("day", days[0].toString()) } }
        readBusy(a, said)?.let { return it }
        val part = sentPart(a, days, said)
        val keep = keptFree(low)
        val kept = keep?.let { stretchOf(it.second) }
        // They ask for that part after all.
        if (keep == null) (part ?: PART.find(low.replace(GREETING, " "))?.let { stretchOf(it.value) } ?: (0 to DAY).takeIf { days.size == 1 && PLANS.containsMatchIn(low) })?.let { (from, to) -> days.forEach { use(it, from, to) } }
        // "Nothing after nine".
        lateFrom(low)?.let { t -> for (d in lateOn(low, days)) if (d != today || desk.now().let { it.hour * 60 + it.minute } < t) Busy(d, t, DAY).let { if (it !in busy) { busy = busy + it; spared = spared + it } } }
        val free = keep?.first.orEmpty().let { d -> if (d.isEmpty()) days else SaidWords(d, today).whole.let { it.old.days + it.new.days }.flatMap { x -> if (WEEKDAY.containsMatchIn(d)) any(x) else listOf(x) }.filter { it in days } }
        kept?.let { (from, to) -> for (d in free) if (busy.none { it.day == d && it.from <= from && it.to >= to }) Busy(d, from, to).let { busy = busy + it; spared = spared + it } }
        // What they said and Live didn't pass on would be planned as if they hadn't.
        val seen = look(listOf(today)).first
        missed(a, low, said, part, seen, gone.isNotEmpty() || a.has("only"), days)?.let { return fail(it) }
        val only = a.optJSONArray("only")?.let { l -> (0 until l.length()).map { i -> when (val w = which(l.optString(i), seen)) { is Pair<*, *> -> w.first as String; else -> return fail("$w. If it is new, add it with add_task first") } } }?.toSet()?.ifEmpty { null }
        val most = if (a.has("most")) a.optInt("most").takeIf { it > 0 } ?: return fail("most must be 1 or more") else null
        // Live sends "two" again from "two things a day", said before.
        val repeated = most != null && again && Tools.numbers(low).none { it.toInt() == most } && o!!.rules.less.values.any { it == most }
        val numbers = COUNTS.findAll(low).flatMap { Tools.numbers(it.groupValues[1]) }.map { it.toInt() }.toList()
        // "Five things is too much, just two" says both.
        if (most != null && numbers.isNotEmpty() && most !in numbers && Tools.numbers(low).none { it.toInt() == most }) return fail("they said ${numbers.joinToString(" or ")}, not $most")
        val was = desk.hours.state.value
        val shift = if (a.optString("work_start").isBlank() && a.optString("work_end").isBlank()) null else when (val h = oneDay(a, workDay(low)?.let(::listOf) ?: days, said)) { is String -> h; else -> return h as Outcome }
        val wish = Wish(part?.takeUnless { p -> kept != null && p.first >= kept.first && p.second <= kept.second }, only, most.takeUnless { repeated }, a.optBoolean("lighter"), a.optBoolean("other"), skip.filter { d -> days.first().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).let { d >= it && d <= days.last().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)) } }.toSet(), a.optBoolean("seen", true), on, gone, each = days.size > 1 && A_DAY.containsMatchIn(low))
        val out = suggest(days, text, wish, listOfNotNull(shift, weekOver(text, days)).joinToString(" ").ifEmpty { null })
        return if (shift == null || out.undo != null) out else Outcome(out.json) { desk.hours.back(was); JSONObject().put("ok", true).put("say", "Undone. Your hours are as before.") }
    }

    /** The day in "I finish at four today", which needn't be the day to plan. */
    private fun workDay(low: String): LocalDate? = WORK_DAY.find(low)?.let { m -> SaidWords(m.value, today).whole.let { it.old.days + it.new.days }.filter { it >= today }.minOrNull() }

    /** They want something in a part of [day] they had kept free. */
    private fun use(day: LocalDate, from: Int, to: Int) {
        val back = spared.filter { it.day == day && it.from < to && it.to > from }.toSet()
        spared = spared - back; busy = busy - back
    }

    /** The time in "not before eleven". */
    private fun notBefore(low: String) = NOT_BEFORE.find(low)?.let { m -> SaidWords("at " + low.substring(m.range.last + 1).trim().substringBefore(",").substringBefore("."), today).whole.let { it.old.times + it.new.times + it.loose } }.orEmpty()

    /** The time in "nothing after nine", which is in the evening unless they say otherwise. */
    private fun lateFrom(low: String): Int? = LATE.find(low)?.let { m ->
        val t = SaidWords("at " + m.groupValues[3], today).whole.let { it.old.times + it.new.times + it.loose }
        ((12 * 60 until DAY step 5) + (5 until 12 * 60 step 5)).firstOrNull { n -> t.any { it.fits(LocalTime.of(n / 60, n % 60)) } }
    }

    /** The days of "nothing after eight on Friday", or all of [days]. */
    private fun lateOn(low: String, days: List<LocalDate>): List<LocalDate> = LATE.find(low)?.let { m -> listOf(1, 2, 4).map { m.groupValues[it] }.firstOrNull { it.isNotEmpty() } }
        ?.let { d -> SaidWords(d, today).whole.let { it.old.days + it.new.days }.flatMap { x -> if (WEEKDAY.containsMatchIn(d)) any(x) else listOf(x) }.filter { it in days } } ?: days

    /** The hours before it were sent as busy, which says the same. */
    private fun SaidWords.asksBusy(a: JSONObject) = a.optJSONArray("busy")?.let { l -> (0 until l.length()).any { i -> l.optJSONObject(i)?.optString("to")?.let { clockOf(it) }?.let { m -> heard(this, m) } == true } } == true

    /** Something they asked for that isn't in what Live sent, said once for each sentence. */
    private fun missed(a: JSONObject, low: String, said: SaidWords, part: Pair<Int, Int>?, seen: DaySeen, gone: Boolean, days: List<LocalDate>): String? {
        if (same(nudged, low)) return null
        // "Plan my evening without guitar": it's one of theirs, and nobody passed it on.
        val without = WITHOUT.findAll(low).map { it.groupValues[1].replace(Regex(DAY_NAME), " ") }.toList()
        val left = if (without.isEmpty() || gone) null else (seen.habits.values.map { "h:${it.id}" to it.title } + seen.tasks.values.filter { !it.done }.map { "t:${it.id}" to it.title })
            .firstOrNull { (k, t) -> without.any { names(t, it) } && open?.rules?.gone.orEmpty().none { it.first == k } }?.second
        val why = when {
            notBefore(low).let { l -> l.isNotEmpty() && l.none { it.fits((part?.first ?: 0).let { m -> java.time.LocalTime.of(m / 60 % 24, m % 60) }) } } && !said.asksBusy(a) -> "they said not before a time. Pass it in from, as YYYY-MM-DDTHH:MM"
            left != null -> "they don't want $left in it. Pass it in items, with out"
            WORK_ENDS.containsMatchIn(low) && a.optString("work_end").isBlank() && (days.size == 1 || workDay(low) != null) -> "they said when they finish work. Pass it as work_end"
            else -> return null
        }
        nudged = low
        return why
    }

    private suspend fun suggest(days: List<LocalDate>, text: String, wish: Wish, first: String? = weekOver(text, days)): Outcome {
        val seen = look(days)
        if (seen.first.planning.hours == null) {
            asked = Asked(desk.now(), days, first, wish)
            return Outcome(words.askHours())
        }
        val low = text.lowercase()
        // Another version of what is open keeps what they changed, unless they want everything after all.
        val was = open?.takeIf { !it.fix && it.draft.dates.containsAll(days) && (!AFRESH.containsMatchIn(low) || wish.most != null || wish.lighter || wish.other || TOO_MUCH.containsMatchIn(low) || CANT.containsMatchIn(low)) }
        val old = was?.rules ?: Rules()
        val named = wish.only.orEmpty()
        val on = wish.on
        // All of what Meru may fill is no part of it.
        // "Plan my evening", and then "plan my week", is about all of the week.
        val afresh = !AGAIN.containsMatchIn(low) && was?.let { spares(it, low) } != true && (ALL_DAY.containsMatchIn(low) || WEEK.containsMatchIn(low) || DAY_PART.containsMatchIn(low) || SaidWords(text, today).whole.let { it.old.days + it.new.days }.isNotEmpty())
        val part = (wish.part ?: old.part.takeUnless { afresh })?.takeUnless { (from, to) -> seen.facts.all { from <= it.day.from && to >= it.day.until } }
        val whole = afresh && on == null
        val base = old.copy(
            part = part, only = wish.only ?: old.only.takeUnless { whole }, most = wish.most.takeIf { on == null && !wish.each } ?: old.most.takeUnless { whole || wish.each }, less = if (wish.each && wish.most != null) days.associateWith { wish.most } else if (whole) emptyMap() else if (on != null && wish.most != null) old.less + (on to wish.most) else old.less,
            gone = old.gone.filter { it.first !in named }.toSet() + wish.gone, skip = old.skip + wish.skip,
        )
        val sizes = was?.let { o -> o.draft.days.flatMap { it.sizes.entries }.filter { it.key in o.told }.associate { it.key to it.value } }.orEmpty()
        val (puts, anyway) = was?.draft?.theirs() ?: (emptyList<Put>() to emptySet<String>())
        val facts = base.on(seen)
        var less = base.less
        fun made(turn: Int, most: Int?): WeekDraft {
            val keep = puts.filter { p -> p.to in days && wish.gone.none { it.first == p.key && (it.second == null || it.second == p.to) } && (base.only == null || p.key in base.only) && (wish.part == null || p.at!! >= wish.part.first && p.at + (p.minutes ?: 0) <= wish.part.second) }
                // Its time has passed: it gets the next one, and isn't lost.
                .map { p -> if (p.at!! + QUARTER > facts.first { it.day.date == p.to }.day.now) p else p.copy(at = null) }
            val out = base.without(facts).mapValues { (d, keys) -> keys + keep.filter { it.to == d || it.key.startsWith("t:") }.map { it.key } }
            val w = WeekDraft.make(facts, out, sizes, turn).let { if (keep.isEmpty()) it else it.put(keep, anyway).first }
            return less.entries.fold(if (most == null) w else w.limit(most)) { all, (d, n) -> all.limit(n, d) }
        }
        var turn = old.turn
        var most = base.most
        val notes = ArrayList<String>()
        var w = made(turn, most)
        if (wish.lighter) {
            val n = (was?.draft ?: w).placed.count { if (on == null) it.first in days else it.first == on }
            if (n < 2) notes += "That is only one thing already."
            else {
                val fewer = maxOf(1, n / 2)
                if (on == null) most = minOf(most ?: n, fewer) else less = less + (on to minOf(less[on] ?: n, fewer))
                w = made(turn, most)
            }
        }
        if (wish.other) {
            val next = (1..OTHERS).map { old.turn + it }.firstOrNull { made(it, most).seen() !in old.shown + setOfNotNull(was?.draft?.seen()) }
            if (next == null) { notes += "There is no other way that fits."; was?.let { w = it.on(seen) } } else { turn = next; w = made(turn, most) }
        }
        if (wish.most != null && on == null && !wish.each && w.placed.size < wish.most && w.unsized.isEmpty()) notes += when (w.placed.size) { 0 -> ""; 1 -> "There is only one thing that fits."; else -> "There are only ${w.placed.size} things that fit." }
        // A long list nobody can look at is too much to listen to.
        val more = if (wish.seen) 0 else (w.placed.size - ALOUD).coerceAtLeast(0)
        if (more > 0) { w = w.limit(ALOUD); most = ALOUD; notes += "$more more could go in after these." }
        val o = Open(w, text, seen.sure, told = was?.told.orEmpty(), from = was?.from ?: replies, rules = base.copy(most = most, less = less, turn = turn, shown = old.shown + setOf(w.seen()) + setOfNotNull(was?.draft?.seen())))
        // "No room" is about that part, not about the free day beside it.
        val narrow = "Meru planned only the part of the day they named.".takeIf { part != null && o.draft.unfit.isNotEmpty() }
        return offered(o, seen, (listOfNotNull(first, narrow) + notes.filter { it.isNotEmpty() }).joinToString(" ").ifEmpty { null }, plain = was == null && base.only == null && most == null && less.isEmpty())
    }

    /** What goes where, to tell one version from another. */
    private fun WeekDraft.seen() = placed.map { (d, p) -> Triple(d, p.key, p.from) }.toSet()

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
        if (days.size > 1 && notBefore(low).isEmpty() && (!EVERY.containsMatchIn(low) || from in now - 5..now)) return null
        if (listOf(from, to).any { it in 1 until DAY && heard(said, it) }) return from to to
        val waking = from <= (if (days.size == 1) maxOf(now, WAKING.first) else WAKING.first) && to >= WAKING.last
        return if (waking || !DAY_PART.containsMatchIn(low.replace(GREETING, " "))) null else from to to
    }

    /** [o] is what waits for a yes from now on. Nothing in it: then nothing waits, unless a length would help. [was]: what they heard before, when this only changes it. */
    private fun offered(o: Open, seen: Look, first: String? = null, problems: List<String> = emptyList(), again: Boolean = false, was: WeekDraft? = null, plain: Boolean = false, retold: Boolean = false): Outcome {
        done = null
        open = o.takeIf { it.draft.placed.isNotEmpty() || it.draft.unsized.isNotEmpty() } ?: o.under
        val say = words.suggestion(o.draft, seen, today, o.yes, o.no, offer(seen) { counted(o) }, first, problems, o.fix, again, was, if (plain) beside(o.draft) else emptyList(), retold)
        // Read out as it was given, it is all told, whatever the things are called.
        val names = o.draft.placed.map { o.draft.thing(it.second.key)?.title.orEmpty() }
        fun own(text: String) = if (o.fix) text else text.removePrefix(first.orEmpty()).trim()
        o.full = own(say.optString("say")).takeIf { t -> names.all { it in t } }.orEmpty()
        // "The rest is as before" is enough beside the card, which shows it.
        o.short = own(say.optString("brief"))
        return Outcome(say)
    }

    /** What Meru didn't count: it has no date, or no length that says how much of the day it needs. */
    private fun beside(w: WeekDraft): List<Pair<String, String>> = w.days.flatMap { it.things }.filter { t -> t.rank == Rank.LATER && t.at == null && (t.due == null || t.what == What.HABIT) && w.placed.none { it.second.key == t.key } }.distinctBy { it.key }.map { it.key to it.title }

    /** Voice may see the calendar now. What they asked for stays, unless an event is in the way of it. */
    private suspend fun counted(o: Open): Outcome {
        if (!o.theirs) return suggest(o.draft.dates, o.said, Wish(), null)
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
        for (i in items) if (!i.optBoolean("out")) (clock(i, "time")?.let { it to it + 1 } ?: clock(i, "after")?.let { it to (clock(i, "before") ?: DAY) })?.let { (from, to) -> use(date(i, "day") ?: today, from, to) }
        val seen = look(listOf(today))
        val own = open
        val all = ArrayList<Change>()
        for (i in items) when (val c = read(i, seen.first, text, said, items.size, own)) { is String -> { busy = had; return fail(c) }; is Change -> all += c }
        // A second session on a day would take the place of the one that is there.
        all.firstOrNull { c -> c.leaves != null && c.put!!.to in c.has && all.none { o -> o !== c && o.key == c.key && (o.leaves == c.put.to || o.out && o.on == c.put.to) } }
            ?.let { c -> busy = had; return fail("${c.title} has a time ${words.onDay(c.put!!.to, today)} already. Nothing was changed. Ask whether to change that one, or which other day") }
        val (inside, beside) = all.partition { c ->
            own != null && joins(own, c, said) || own != null && own.has(c.key) && when {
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

    /** "Add stretching too": something for one of these days that has no time yet goes into the suggestion, unless they say when. */
    private fun joins(o: Open, c: Change, said: SaidWords): Boolean = !o.fix && !o.has(c.key) && c.put != null && c.has.isEmpty() &&
        (c.put.at == null || said.whole.let { it.old.times + it.new.times }.isEmpty()) && o.draft.day(c.put.to)?.thing(c.key)?.let { it.at == null } == true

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
        val sent = if (i.has("minutes")) i.optInt("minutes").takeIf { it in 5..720 } ?: return "minutes must be 5 to 720" else null
        val known = length(key, seen, own)
        val minutes = when {
            sent != null && sent in web?.lengths.orEmpty() -> sent.also { if (it != known && Tools.numbers(low).none { n -> n.toInt() == it }) sized[title] = it }
            sent == null || lengthSaid(low) && (sent != known || TIMED.containsMatchIn(low)) -> sent
            // It has a length already, and they said nothing about another.
            known != null -> null
            TIMED.containsMatchIn(earlier) -> sent
            else -> return "they didn't say how long $title takes. A yes is no length. Ask again, shorter: how many minutes?"
        }
        val out = i.optBoolean("out")
        if (time == null && after == null && before == null && day == null && minutes == null && !out && !ASKS.containsMatchIn(low) && !JOIN.containsMatchIn(low)) return "say what changes for $title"
        // Something in the sentence has to ask for it. Of what is only suggested, anything may change: it needs a yes.
        if (own?.has(key) != true && !said.asksChange && !ASKS.containsMatchIn(low) && !names(title, low) && said.whole.let { it.new.times + it.old.times }.isEmpty() && said.whole.let { it.new.days + it.old.days }.isEmpty()) return "they didn't ask for a change. Nothing was changed"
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
        return stretchOf(part)
    }

    private fun stretchOf(part: String) = when (part) { "morning" -> 0 to 12 * 60; "afternoon" -> 12 * 60 to 18 * 60; else -> 17 * 60 to DAY }

    /** Whether they said [minute], also in a place where a number needn't be a time. */
    private fun heard(said: SaidWords, minute: Int) = LocalTime.of(minute / 60 % 24, minute % 60).let { t -> said.whole.run { (old.times + new.times + loose).any { it.fits(t) } } }

    /** How long [key] takes, as far as Meru knows. */
    private fun length(key: String, seen: DaySeen, own: Open?): Int? = own?.draft?.placed?.firstOrNull { it.second.key == key }?.second?.minutes
        ?: (own?.draft?.thing(key) ?: seen.facts.things.firstOrNull { it.key == key })?.minutes
        ?: seen.tasks[key.substringAfter(':').toLong()]?.takeIf { key.startsWith("t:") }?.durationMinutes

    /** Whether [low] says a length at all. */
    private fun lengthSaid(low: String) = Tools.numbers(low).isNotEmpty() || LONG.containsMatchIn(low)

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
        val back = changes.filter { !it.out }.map { it.key }.toSet()
        val rules = o.rules.copy(gone = o.rules.gone.filter { it.first !in back }.toSet() + changes.filter { it.out }.map { c -> c.key to c.on }, only = o.rules.only?.plus(back), most = o.rules.most?.let { maxOf(it, next.placed.size) })
        return offered(o.with(next, text, o.told + changes.filter { it.minutes != null }.map { it.key }, seen.sure, rules), seen, (first + changes.mapNotNull { it.note }).joinToString(" ").ifEmpty { null }, problems, again = true, was = o.draft)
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
            // Something found on the web that day, with no time given: the day isn't taken by it.
            if (web?.timeless(day) == true && b.optString("from").isBlank() && b.optString("to").isBlank() && !b.optBoolean("out") && !TAKEN.containsMatchIn(said.text.lowercase())) continue
            // Left out means from now, or until midnight. Something else than a time doesn't.
            for (key in listOf("from", "to")) if (b.optString(key).isNotBlank() && clock(b, key) == null) return fail("$key must be HH:MM or +minutes")
            var found = false
            val from = clock(b, "from") ?: if (day == today) desk.now().let { it.hour * 60 + it.minute } else 0
            val ends = web?.takeUnless { b.optBoolean("out") }?.end(day, from)
            // What was found may end after midnight, or its end was left out.
            val to = clock(b, "to")?.let { if (it == 0 || it <= from && ends == DAY) DAY else it } ?: ends ?: DAY
            web?.takeUnless { b.optBoolean("out") || said.whole.relative }?.let { w ->
                val theirs = listOf("from" to from, "to" to to).filter { b.optString(it.first).isNotBlank() }.all { heard(said, it.second) }
                if (w.holds(day, from, to)) found = true
                else if (w.endless(day, from) && !(theirs && b.optString("to").isNotBlank())) return fail("the lookup doesn't say when it ends. Ask how long they'll be there")
                else if (!theirs) return fail("neither they nor the lookup gave those times. Pass the times that were found, or leave busy out")
            }
            if (to <= from || day < today) return fail("that stretch has passed, or ends before it starts")
            if (!found && times.isNotEmpty() && listOf(from, to).none { heard(said, it) } && !said.whole.relative) return fail("those aren't the times they said")
            busy = if (b.optBoolean("out")) busy.filterNot { it.day == day && it.from < to && it.to > from } else (busy + Busy(day, from, to)).distinct()
        }
        return null
    }

    // ── Setting ──────────────────────────────────────────────────────────

    private suspend fun set(o: Open, text: String, heard: List<String>, told: ToldPlan?): Outcome {
        val named = plain(text).let { t -> SETS.matches(t) || behindYes(t).any(SETS::matches) } && !same(text, o.said)
        if (!named && place(o, heard) !in 0 until heard.size - 1) {
            open = o.with(said = text)
            return fail("their yes may be for something else, so nothing is set. Ask: shall I set the plan?")
        }
        // Only a length was asked for: a yes is none.
        if (o.draft.placed.isEmpty()) { open = o.with(said = text); return Outcome(words.howLong(o.draft)) }
        // They can only agree to what they heard.
        if (told != null && !told.says(o.full) && !(told.seen && told.says(o.short)) && !told.matches(o.draft, today)) return offered(o.with(said = text), look(o.draft.dates), "Nothing is set yet, because that wasn't all of it.", retold = true)
        return store(o, text, aloud = told?.seen ?: true)
    }

    /** Right after a yes: "but not the shelf" takes only that back out. Null when it is about something else. */
    private suspend fun takeBack(d: Done, a: JSONObject, text: String, said: SaidWords): Outcome? {
        val low = text.lowercase().replace('’', '\'')
        // "Now plan tomorrow, but without guitar" is a new plan.
        if (!BUT_NOT.containsMatchIn(low) || PLANS.containsMatchIn(low) || (WISHES + RANGE).any(a::has) || said.whole.let { it.old.times + it.new.times }.isNotEmpty()) return null
        val sent = items(a)
        // Something else is wanted of one of them, such as another day.
        if (sent.any { i -> listOf("time", "after", "before", "day", "minutes").any { i.optString(it).isNotBlank() } && !i.optBoolean("out") }) return null
        val days = said.whole.let { it.old.days + it.new.days }.ifEmpty { d.sets.map { it.day }.toSet() }
        val there = d.sets.filter { it.day in days }.flatMap { s -> s.items.map { it.key } }.toSet()
        // "Not the shelf, just pack": only what the "not" is about.
        val w = low.split(ONLY_NOT).filter { BUT_NOT.containsMatchIn(it) }.flatMap(::wordsOf)
        val hits = there.associateWith { k -> telling(d.titles[k].orEmpty()).filter { t -> w.any { close(it, t) } }.toSet() }.filterValues { it.isNotEmpty() }
        fun whole(k: String, l: Set<String>) = l.size == telling(d.titles.getValue(k)).toSet().size
        // "Call mum" isn't the other call as well.
        val full = hits.filter { (k, l) -> whole(k, l) || hits.none { (o, m) -> o != k && whole(o, m) && l.all { x -> m.any { close(x, it) } } } }
        val meant = sent.filter { it.optBoolean("out") }.mapNotNull { i -> Regex("""([ht]):?(\d+)""").matchEntire(i.optString("item").trim().lowercase())?.let { "${it.groupValues[1]}:${it.groupValues[2]}" } }.filter { it in there }.toSet()
        // "The call" can be either of two calls, whichever one Live picked.
        full.entries.firstOrNull { (k, l) -> !whole(k, l) && full.any { it.key != k && it.value == l } }?.takeIf { !ALL_BUT.containsMatchIn(low) && !SEVERAL.containsMatchIn(low) }?.let { (_, l) ->
            return fail("they could mean ${full.filterValues { it == l }.keys.joinToString(" or ") { d.titles.getValue(it) }}. Nothing was changed. Ask which one")
        }
        // "Everything except guitar", "leave guitar in, take the rest out": what is named stays.
        val named = there.filter { k -> (ALL_BUT.find(low)?.groupValues?.get(1) ?: low.takeIf(TAKE_REST::containsMatchIn))?.let { names(d.titles[k].orEmpty(), it) } == true }.toSet().takeIf { l -> l.none { it in meant } }.orEmpty()
        if (named.isEmpty() && full.isNotEmpty() && meant.isNotEmpty() && full.keys.none { it in meant }) return fail("they said ${full.keys.joinToString(" and ") { d.titles.getValue(it) }}, not what you sent. Nothing was changed. Ask which one to take out")
        val keys = if (named.isNotEmpty()) there - named else if (full.isEmpty()) meant else full.keys.intersect(meant).ifEmpty { full.keys }
        if (keys.isEmpty()) return null
        val out = d.sets.filter { it.day in days }.map { it.only { k -> k in keys } }
        val stay = d.sets.map { s -> if (s.day in days) s.only { k -> k !in keys } else s }
        val u = desk.undo(out)
        val kept = PlanWords.undone(u)?.second
        if (u.back == 0) return kept?.let { Outcome(JSONObject().put("ok", true).put("changed", false).put("say", it)) }
        d.sets = stay.filter { it.items.isNotEmpty() || it.changes.isNotEmpty() }
        val gone = keys.map { d.titles[it].orEmpty() }.filter { t -> u.stays.none { it.title == t } }.ifEmpty { keys.map { d.titles[it].orEmpty() } }
        val say = words.takenBack(gone, d.sets.flatMap { s -> s.items.map { Triple(s.day, d.titles[it.key].orEmpty(), it.minute) } }, today, kept)
        return Outcome(say) {
            val lefts = out.flatMap { s -> s.changes.filterIsInstance<SetPlan.LeftHabit>().map { it.before.habitId to s.day } }
            val back = out.map { s -> s.only { k -> u.stays.none { it.title == d.titles[k] } } }
            val again = desk.save(back.filter { it.items.isNotEmpty() }.map { s -> s.day to s.items.map { Placed(it.key, it.minute, it.minutes, Why.GAP) } }, lefts, d.lengths.filterKeys { "t:$it" in keys })
            d.sets = d.sets + again
            JSONObject().put("ok", true).put("say", "Undone. ${if (gone.size == 1) "It is" else "They are"} set again.")
        }
    }

    /** The part of what was stored that is about some things only. */
    private fun SetPlan.only(which: (String) -> Boolean) = copy(items = items.filter { which(it.key) }, changes = changes.filter { c -> which(when (c) { is SetPlan.OfTask -> "t:${c.before.id}"; is SetPlan.OfHabit -> "h:${c.after.habitId}"; is SetPlan.LeftHabit -> "h:${c.before.habitId}" }) })

    /** "set", without a plain yes to a suggestion that is open. */
    private fun notYet(text: String, said: SaidWords): Outcome {
        val o = open
        if (o == null) return if (done != null && (said.agrees || plainYes(text, said))) already() else fail("no suggestion is open, so nothing was set. Use suggest first")
        return fail(if (same(text, o.said)) "nothing is set until they say yes to it. Say the suggestion and ask" else "they said more than yes, so nothing is set. Use change for what they want different")
    }

    private suspend fun store(o: Open, text: String, tapped: Boolean = false, aloud: Boolean = true): Outcome {
        val seen = look(o.draft.dates)
        if (o.sure && !seen.sure) {
            open = o.with(said = text.ifEmpty { o.said }, sure = false)
            return Outcome(words.unsure(seen, open!!.yes, open!!.no))
        }
        val check = o.draft.check(seen.facts)
        // Its time went by while they thought about it. It gets the next one, and they hear which.
        val late = if (tapped) emptyList() else check.held.filter { it.second.why == Held.PASSED }
        if (late.isNotEmpty() && !o.fix) {
            val was = words.passed(late.map { it.second.title to it.second.placed.from })
            return suggest(o.draft.dates.filter { it >= today }.ifEmpty { listOf(today) }, text, Wish(seen = aloud), was)
        }
        if (late.isNotEmpty()) {
            val w = o.on(seen)
            val (next, first, problems) = place(w, late.map { (d, h) -> Change(h.placed.key, h.title, Put(h.placed.key, d, h.placed.from, minutes = h.placed.minutes, from = d), null) })
            return offered(o.with(next, text, sure = seen.sure), seen, (first + problems).joinToString(" ").ifEmpty { "${late[0].second.title}'s time has passed." }, plain = false)
        }
        val sets = if (check.fits.isEmpty()) emptyList() else desk.save(check.fits, check.left, check.lengths.filterKeys { "t:$it" in o.told })
        val stored = sets.flatMap { s -> s.items.map { s.day to it.key } }.toSet()
        val lost = check.fits.flatMap { (day, all) -> all.filter { (day to it.key) !in stored }.map { day to HeldBack(it, o.draft.thing(it.key)?.title.orEmpty(), Held.GONE, null) } }
        val fits = check.fits.map { (day, all) -> day to all.filter { (day to it.key) in stored } }.filter { it.second.isNotEmpty() }
        keepOver(o.draft, fits, seen)
        open = o.next(stored.map { it.second }.toSet(), text)
        val d = Done(desk.now(), o.yes, sets, stored.associate { it.second to o.draft.thing(it.second)?.title.orEmpty() }, check.lengths)
        done = d
        val behind = open?.let { "The suggestion from before is still open: ${words.brief(it.draft, today)}. Ask whether to set that too." }
        return Outcome(words.set(fits, check.held + lost, { o.draft.thing(it)?.title.orEmpty() }, today, behind), if (fits.isEmpty()) null else suspend { back(d.sets)() })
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
        val some = listOf("work_days", "work_start", "work_end", "day_ends").filter { a.optString(it).isNotBlank() }
        val low = text.lowercase()
        val spoken = said.whole.let { it.old.days + it.new.days }.filter { it >= today }.sorted()
        val times1 = some.isNotEmpty() && some.all { it == "work_start" || it == "work_end" } && was.hours != null
        if (times1 && ONE_WEEKDAY.containsMatchIn(low)) return fail("Meru keeps one time for all work days. Say so, and ask whether to change it for all of them, or only for the next one")
        // "I finish at four today", and "I work until four today", are about today.
        if (times1 && !FROM_ON.containsMatchIn(low) && (spoken.isNotEmpty() || !EVERY_DAY.containsMatchIn(low))) {
            val on = (SentDay.of(a.optString("from"))?.takeIf { it in spoken } ?: spoken.firstOrNull()) ?: return fail("ask whether that is only for today, or for every day. Then pass their answer")
            when (val h = oneDay(a, listOf(on), said)) { is String -> changed += h; else -> return h as Outcome }
        } else if (some.isNotEmpty()) {
            val old = was.hours
            val none = NONE.matches(a.optString("work_days").trim().lowercase())
            if (none && !NO_WORK.containsMatchIn(low.replace('’', '\''))) return fail("they didn't say that they don't work. Pass the days they said, or ask")
            val days = if (none) emptySet() else weekdays(a.optString("work_days")) ?: return fail("work_days must be names of days, or none")
            val start = clock(a, "work_start") ?: old?.start; val end = clock(a, "work_end") ?: old?.end
            if (!none && (start == null || end == null || start == end)) return fail("ask when they start and stop work, or pass work_days none if they don't work")
            val until = clock(a, "day_ends") ?: old?.until ?: look(listOf(today)).first.book.dayEnds(today.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()).bed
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
                return suggest(q.days, text, q.wish, q.first).let { o -> Outcome(o.json.after(say)) }
            }
        }
        return Outcome(words.hoursSaved(say, behind(text))) { desk.hours.back(was); JSONObject().put("ok", true).put("say", "Undone. Your hours are as before.") }
    }

    /** Other work hours on one of [days] only: what is so now, or an [Outcome] that says why not. */
    private fun oneDay(a: JSONObject, days: List<LocalDate>, said: SaidWords): Any {
        val spoken = said.whole.let { it.old.days + it.new.days }
        val day = days.singleOrNull() ?: days.filter { it in spoken }.singleOrNull() ?: return fail("ask which day they mean")
        val now = desk.hours.state.value
        // After midnight on a night shift, "today" ends the one that began yesterday.
        val minute = desk.now().let { it.hour * 60 + it.minute }
        val night = day == today && a.optString("work_start").isBlank() && now.on(today.minusDays(1))?.let { (from, to) -> to < from && minute < to } == true
        if (night) return shift(a, today.minusDays(1), said, now)
        return shift(a, day, said, now)
    }

    private fun shift(a: JSONObject, day: LocalDate, said: SaidWords, now: Planning): Any {
        val usual = now.on(day) ?: now.hours?.let { it.start to it.end }?.takeIf { it.first != it.second }
        for (k in listOf("work_start", "work_end")) if (a.optString(k).isNotBlank()) { val at = clock(a, k) ?: return fail("$k must be HH:MM"); if (!heard(said, at)) return fail("$k isn't a time they said") }
        val start = clock(a, "work_start") ?: usual?.first ?: return fail("ask when they start work")
        val end = clock(a, "work_end") ?: usual?.second ?: return fail("ask when they finish work")
        if (start == end) return fail("work starts and ends at the same time. Ask again")
        // They are asked for their hours first; until then there is nothing to change for a day.
        desk.hours.shift(day, start, end)
        return words.shift(maxOf(day, today), start, end, today)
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
            return hits.singleOrNull() ?: if (hits.isEmpty()) (if (r.isEmpty()) "say which item" else "no task or habit called \"$r\". Use find") + ". Something new: add_task first, then plan it" else "\"$r\" could be ${hits.take(5).joinToString { "${it.first.replace(":", "")} ${it.second}" }}. Ask which one"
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
    private fun clockOf(s: String): Int? = VoiceActions.clock(s)?.let { it.hour * 60 + it.minute }
    private fun fail(why: String) = Outcome(JSONObject().put("error", why))

    private companion object {
        /** They say themselves that the day, or a part of it, is taken. */
        val TAKEN = Regex("""\b(busy|out|away|gone|travel\w*|off|taken|unavailable|(?:i|we) have|(?:i|we)'ve got|there's (?:a|my)|not (?:here|home|free|there)|all day|whole day|i(?:'m| am|'ll be) (?:at|in|on|with)|block)\b""")
        /** A call can be paused for hours and gone on with. What was asked meanwhile decides whether a yes is for it, not the clock. */
        const val OPEN_MINUTES = 12 * 60L
        val TAP = Regex("""p\d+""")
        /** How long after a yes "but not that one" is about it. */
        const val BACK_MINUTES = 10L
        /** So many things can be listened to. */
        const val ALOUD = 5
        /** So many other versions are tried. */
        const val OTHERS = 12
        /** What a suggestion can be asked to be. */
        val FEW = Regex("""\b(couple|pair|few|both|less|fewer|only|just|most)\b""")
        val ONE_THING = Regex("""\bplan (it|that|this)\b(?! (?:day|week|weekend|morning|afternoon|evening|night)\b)""")
        val WISHES = listOf("most", "only", "lighter", "other")
        private const val DAY_NAME = """(?:today|tomorrow|(?:mon|tues|wednes|thurs|fri|satur|sun)days?)"""
        /** "Friday evening" is only a part of it. */
        private const val NO_PART = """\b(?!(?:'s)? (?:morning|afternoon|evening|night))"""
        val EXCEPT = Regex("""\b(except|excluding|apart from|other than|without|skip|leave out)( for)?( on)?( my| this| next)? $DAY_NAME(( and|,| or) (on )?$DAY_NAME)*$NO_PART""")
        /** "Not today, tomorrow" is about two days. */
        val NOT_DAY = Regex("""\bnot( for)?( on)?( my| this| next)? $DAY_NAME(( and| or) (on )?$DAY_NAME)*$NO_PART""")
        val WEEKDAY = Regex("""\b(mon|tues|wednes|thurs|fri|satur|sun)days?\b""")
        /** "Nothing on Friday evening", "except Friday evening". */
        val KEEP_PART = Regex("""\b(?:except|excluding|but not|(?<!why )not|without|skip|(?<!have |got |'ve |is |had |'s )nothing|leave out)(?: planned| at all)?(?: for)?(?: on)?(?: this| next)? ($DAY_NAME)(?:'s)? (morning|afternoon|evening|night)s?\b""")
        /** "No guitar on Friday" is about guitar. */
        val NO_THING = Regex("""\b(?:no|without|not|skip|leave out) (?:(?!on |plan)\w+ ){1,4}on $DAY_NAME\b""")
        val OFF_DAY = Regex("""\bi(?:'ve got| have| got|'m| am) (?:$DAY_NAME off|off (?:on )?$DAY_NAME|(?:nothing|free)[^,.;]*?$DAY_NAME)\b""")
        /** "Two things a day". */
        val A_DAY = Regex("""\b(a|per|each|every) day\b""")
        val CANT = Regex("""\b(can't|cannot|not|don't|won't)\b""")
        val LISTED = Regex("""\b$DAY_NAME(,? and|,)( on| for| also)? $DAY_NAME\b""")
        val STRETCH = Regex("""\b(to|through|thru|till|until|between)\b""")
        val KEEP_FREE = Regex("""\b(?:keep|leave|with) (?:the |my )?(?:whole )?(?:($DAY_NAME)(?:'s)? )?(morning|afternoon|evening|night)s? (?:free|open|clear|empty)\b""")
        val KEEP_DAY = Regex("""\b(?:(?:keep|leave) (?:all of |the whole of |my )?$DAY_NAME(?: (?:and|or) $DAY_NAME)* (?:free|open|clear|empty|out|alone|off)|(?:(?<!have |got |'ve |is |had |'s )nothing|don't (?:plan|put|do) anything|don't plan)(?: planned| at all)? (?:(?:on|for) )?$DAY_NAME(?: (?:and|or) (?:on )?$DAY_NAME)*)$NO_PART""")
        /** The day of other work hours isn't a day to plan. */
        val WORK_DAY = Regex("""\bi(?:'m| am| will|'ll)? (?:\w+ )?(?:finish|stop|start|get off|done|leave|work|working)\b[^,.;]*?\b$DAY_NAME\b""")
        val PLANS = Regex("""\b(re)?plan(ning)?\b(?! (?:is|was|looks|sounds)\b)""")
        /** The part of the day and the days to plan. */
        val RANGE = listOf("from", "to", "days")
        val WITHOUT = Regex("""\b(?:without|except(?: for)?|leave out|leaving out|but not|skip(?:ping)?) ((?:\w+\W+){0,4}\w+)""")
        /** Where what is not wanted ends. */
        val ONLY_NOT = Regex("""[,;.]|\b(?:just|only|but|keep)\b""")
        private const val REMOVE = """(?:take|remove|cancel|drop|clear|delete|skip|scrap|undo)"""
        /** "Take everything out except …". Not "keep everything except …", nor "all good, but take out …". */
        val ALL_BUT = Regex("""(?<!\bbut )(?<!\bjust )\b$REMOVE (?:out )?(?:everything|all(?: of (?:it|them))?|both|the lot)\b[^.;]*?\b(?:except(?: for)?|but|apart from|other than|besides)\b((?:(?!\b$REMOVE\b).)*)$""")
        val TAKE_REST = Regex("""\b$REMOVE (?:out )?(?:the rest|the others?|everything else)\b""")
        val SEVERAL = Regex("""\b(both|all|them|those|\w+ing|calls|things|tasks)\b""")
        /** A length with its unit. */
        val TIMED = Regex("""\b(\d+|an?|half|quarter|\w+(een|ty|en|ve)|one|two|three|four|six|seven|eight|nine)[ -]?(an |a |of an )?(minutes?|mins?|hours?|hrs?)\b""")
        val ONE_WEEKDAY = Regex("""\b(on |every |each )(mon|tues|wednes|thurs|fri|satur|sun)days\b|\b(every|each) (mon|tues|wednes|thurs|fri|satur|sun)day\b""")
        val FROM_ON = Regex("""\bfrom (\w+ ){1,3}on(wards?)?\b""")
        val NOT_BEFORE = Regex("""\b(not|nothing|don't start|never|no earlier than)( \w+)? before\b|\bnot (earlier|sooner) than\b""")
        val WORK_ENDS = Regex("""\bi('m| am| will|'ll)? (finish|stop|get off|done|done with|leave)( with)? (work|working|the office)( \w+){0,2} at\b""")
        /** About work on every day, not only one. */
        val EVERY_DAY = Regex("""\b(every ?day|always|usually|normally|generally|from now on|for good|weekdays|(mon|tues|wednes|thurs|fri|satur|sun)days|each day|all days|my (work|working) hours|i work)\b""")
        val AGAIN = Regex("""\b(again|another|version|lighter|less|fewer|only|just|more|different|differently|instead|too|other)\b""")
        /** The rest of what they asked for before no longer counts. */
        val AFRESH = Regex("""\b(everything|all of (it|them)|start over|from scratch|afresh|from the beginning)\b""")
        val ALL_DAY = Regex("""\b(my|the|whole|rest of the) day\b""")
        val TOO_MUCH = Regex("""\b(tired|exhausted|too (much|many|full|busy)|less|fewer|lighter|worn out|a lot)\b""")
        val BUT_NOT = Regex("""\b(not|without|except|leave|skip|drop|remove|out|cancel|take)\b""")
        val JOIN = Regex("""\b(include|too|also|as well|with|in|both|them|those)\b""")
        val LONG = Regex("""\b(longer|shorter|half|double|twice|quarter|hour|minutes?|couple|whole|less|more)\b""")
        val COUNTS = Regex("""\b(\d+|one|two|three|four|five|six|seven|eight|nine|ten)\b(?= (?:\w+ )?(?:things?|tasks?|of|items?|at most|max|habits?)\b)""")
        val LEAVE_BE = Regex("""\b(leave|keep) (\S+ ){1,6}(where|as|how|when) (it|they) (is|was|are|were)\b""")
        val NO_START = setOf("no", "nope", "nah", "cancel", "forget", "scrap", "drop", "never", "nevermind", "skip", "stop", "don", "dont")
        val NO_WORDS = setOf("scrap", "nope", "nah", "nothing", "none", "i", "it", "of", "to", "do", "don", "t", "really", "just", "please", "a", "is", "s", "let", "ll", "actually", "sorry", "today", "me", "after", "rather", "wouldn")
        /** What a yes or a no can come in as. */
        /** "Plan them for tonight": things said before. */
        val POINTS = Regex("""\b(it|that|this(?! (?:morning|afternoon|evening|week))|them|these|those|both|too|also|include)\b""")
        val LESS = Regex("""\b(light(er)?|less|fewer|tired|exhausted|too (much|many|full|busy)|easy|easier|relaxed|calm(er)?|short(er)?|slow(er)?|a lot)\b""")
        /** What comes before "just the guitar" and "not the shelf". */
        val LEAD_IN = Regex("""^(?:(?:yes|yeah|yep|no|okay|ok|sure|fine|well|actually|then|and|but|maybe|please|right|good|great|perfect|that's|let's|do)\b[\s,.;!]*)+""")
        val AGREES = Regex("""^(yes|yeah|yep|okay|ok|sure|fine|right|good|great|perfect)\b""")
        val NOT_IT = Regex("""(?:just |only )?(?:not|without|leave out|leaving out|skip|except(?: for)?|drop) (.+)""")
        val IT_OUT = Regex("""(?:just |only )?(?:leave|take) (.+) out""")
        val JUST_IT = Regex("""(?:just|only) (.+)""")
        val FILLING = setOf("the", "my", "a", "an", "and", "then", "please", "for", "now", "today", "tonight", "though", "instead", "thanks", "one", "that", "this", "evening")
        /** "Nothing after nine". */
        val LATE = Regex("""(?:\bon ($DAY_NAME),? )?\b(?:(?:(?<!have |got |'ve |is |had |'s )nothing|not|(?:plan|put|do|want|schedule) anything)(?: on)?(?: ($DAY_NAME))? (?:after|past|later than|beyond)|no later than) (?:about |around )?((?:half past |quarter past |quarter to )?\w+(?:[:.]\d{2})?(?: ?(?:thirty|fifteen|forty[- ]five|o'clock|am|pm|a\.m|p\.m)\b)*)(?: (?:on |this )*($DAY_NAME))?""")
        /** Only a part of the week, or another one. */
        val SOME_WEEK = Regex("""\b(weekdays?|week days?|work ?days?|working days?|weekends?|after next|coming week|in (a|two) weeks?)\b""")
        val ACTIONS = setOf("free", "suggest", "change", "set", "drop", "hours")
        val WORKING = Regex("""\b(work\w*|office|job|shift|finish\w*|start\w*|stop\w*|done|off|home|leave)\b""")
        val AT_MOST = Regex("""\b(?:only|just|at most|no more than|max(?:imum)?(?: of)?|not more than) (\w+) (?:things?|tasks?|items?)\b""")
        val AT = Regex("""\bat\b""")
        val DATE = Regex("""\b\d{4}-\d{2}-\d{2}\b""")
        val DIFFERENT = Regex("""\b(another|other|version|different\w*|else|again|instead|new)\b""")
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
        val NOT_NOW = Regex("""(?:(?:no|nope|sorry|actually|hmm|well|maybe) )*not (?:tonight|today|now|this (?:morning|afternoon|evening))(?: (?:thanks|thank you|please|sorry|though|meru))*""")
        val REMIND = Regex("""\bremind(er)?\b.*$""")
        val CLAUSE = Regex("""[,;]\s*|\s+and\s+(?:then\s+)?|\s+then\s+""")
        /** "To Thursday" is where something goes. */
        val INTO_DAY = Regex("""\bto (the |next |this )?(monday|tuesday|wednesday|thursday|friday|saturday|sunday|today|tonight|tomorrow|day after|\d+(st|nd|rd|th))\b""")
        val NO_WORK = Regex("""\b(no|not|none|never|don't|dont|without|retired|unemployed|stopped|quit|off)\b""")
        val NONE = Regex("""(none|no|never|no days|i don't work)""")
        /** Too common to tell one thing from another. */
        val PLAIN = setOf("the", "and", "for", "with", "put", "set", "get", "make", "take", "move", "plan", "add", "day", "week", "time", "today", "tomorrow", "morning", "afternoon", "evening", "tonight", "night", "minutes", "hours", "hour")
    }
}
