package com.chiraglabs.meru.live

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** A time as it was said: minutes into twelve hours, and which half of the day when that was said too (true: after noon). */
data class SaidTime(val minute: Int, val pm: Boolean? = null) {
    fun fits(time: LocalTime): Boolean {
        val at = time.hour * 60 + time.minute
        return at % HALF == minute && (pm == null || pm == (at >= HALF))
    }

    companion object {
        const val HALF = 720
        fun of(hour: Int, minute: Int, pm: Boolean? = null) =
            SaidTime((hour % 12) * 60 + minute, if (hour >= 13 || hour == 0) hour >= 12 else pm)
    }
}

/**
 * The person's own sentence, read for what it says about an event: its name, day and time as it
 * is now, and the new ones. A request from the model is held against this. English, like the
 * other checks on words; what it can't read it doesn't hold against anyone.
 */
class SaidWords(val text: String, private val today: LocalDate) {
    /** One side of "to": what it is now, or what it becomes. */
    class Part(val times: List<SaidTime>, val days: Set<LocalDate>)

    /** [loose]: numbers that may be a time, in places where they needn't be. Never held against anyone. */
    class Reading(val old: Part, val new: Part, val names: Set<String>, val ordinal: Int?, val relative: Boolean, val length: Boolean, val loose: List<SaidTime> = emptyList()) {
        /** Nothing in it says which event, so it is the one just spoken about. */
        val pointsBack get() = ordinal == null && old.times.isEmpty() && old.days.isEmpty() && names.all { it in GENERIC }

        /** False only for a time that isn't the one said. */
        fun allows(time: LocalTime) = relative || new.times.isEmpty() || new.times.any { it.fits(time) }
        fun allows(day: LocalDate) = relative || new.days.isEmpty() || day in new.days
    }

    private val plain = text.lowercase().replace('’', '\'').replace(Regex("""\b([ap])\.\s?m\b\.?"""), "$1m")
        .replace(Regex("""\bo'? ?clock\b"""), " oclock ")
    private val short = plain.replace(Regex("""[\s,.!?…—–-]+"""), " ").trim()

    val blank get() = short.isEmpty()
    val refuses = REFUSES.matches(short)
    val agrees = AGREES.matches(short)
    val another = Regex("""\b(another|again|second one too|one more)\b""").containsMatchIn(short)

    private val clauses = plain.split(Regex("""[,.;?!]\s+|[,;?!]$|\s+and\s+(?:then\s+)?|\s+then\s+""")).map { it.trim() }.filter { it.isNotEmpty() }

    /** It asks for something to be different now. A question about the calendar doesn't. */
    val asksChange: Boolean = clauses.any { c -> CHANGE.containsMatchIn(c) && !QUESTION.containsMatchIn(c) } ||
        CORRECTS.containsMatchIn(short) && !refuses && read(plain, true).let { it.new.times.isNotEmpty() || it.new.days.isNotEmpty() }

    /** The whole sentence first, then its parts: "lunch to one and dentist to three" is two requests, "lunch and learn" one name. */
    val readings: List<Reading> = (listOf(plain) + clauses.takeIf { it.size > 1 }.orEmpty()).map { read(it, false) }

    /** The times and days in all of it, for a new event. */
    val whole: Reading get() = readings.first()

    // ---------------------------------------------------------------- reading

    private class Span(val from: Int, val until: Int, val time: SaidTime? = null, val days: Set<LocalDate>? = null)

    private fun read(sentence: String, correcting: Boolean): Reading {
        // "Remind me at nine" or "an hour before" is about the reminder, not the event.
        val about = sentence.replace(Regex("""\bremind(er)?\b.*$"""), " ").replace(Regex("""\b\S+( an?)? (minutes?|mins?|hours?) before\b"""), " ")
            // "Thursday's one" is an event, not one o'clock.
            .replace(Regex("""'s one\b(?!\s+(oclock|[ap]m|oh|fifteen|twenty|thirty|forty|fifty|\d))"""), " ")
        val words = Regex("""\d{1,2}[:.]\d{2}|\d+(?:st|nd|rd|th)\b|\d+|[\p{L}\p{M}]+""").findAll(about.replace("'s", " ")).map { it.value }.toList()
        val spans = spans(words)
        fun spanAt(i: Int) = spans.firstOrNull { i in it.from until it.until }
        fun endsAt(i: Int) = spans.firstOrNull { it.until == i && it.time != null }

        val changes = correcting || CHANGE.containsMatchIn(sentence) || CORRECTS.containsMatchIn(sentence)
        var cut = words.size
        var aRange = false
        if (changes) {
            val tos = words.indices.filter { words[it] in TO && spanAt(it) == null }
            val toWhen = tos.filter { t ->
                var n = t + 1
                while (n < words.size && words[n] in setOf("the", "be", "at", "on", "around", "about", "next", "this", "start", "in") && spanAt(n) == null) n++
                spanAt(n) != null
            }
            val first = toWhen.firstOrNull()
            cut = when {
                first == null -> tos.lastOrNull { it + 1 < words.size && RENAMES.containsMatchIn(sentence) } ?: words.size
                // "The 2 to 3 meeting to four": the first "to" is inside the old time.
                endsAt(first) != null && toWhen.size > 1 -> toWhen.last()
                // "Make lunch 1 to 2" gives it both ends; "lunch from one to two" moves it.
                endsAt(first) != null && MAKES.containsMatchIn(sentence) && words.getOrNull(endsAt(first)!!.from - 1) !in OWNS -> { aRange = true; words.size }
                else -> first
            }
        }
        val owned = { s: Span -> changes && cut == words.size && !aRange && (words.getOrNull(s.from - 1) in OWNS && words.getOrNull(s.until)?.let { it !in DAYPART && it !in TO } == true) }
        val old = spans.filter { it.until <= cut && cut < words.size || owned(it) }
        val new = spans - old.toSet()
        val used = { i: Int -> spanAt(i) != null }
        fun named(range: IntRange) = range.filter { !used(it) && words[it] !in STOP && ORDINALS[words[it]] == null }.map { words[it] }.toSet()
        // What follows "to" is what it becomes. It names the event only when nothing before it does.
        val names = named(0 until cut).ifEmpty { if (cut < words.size && !RENAMES.containsMatchIn(sentence)) named(cut until words.size) else emptySet() }
        val ordinal = words.indices.firstNotNullOfOrNull { i ->
            ORDINALS[words[i]]?.takeIf { i < cut && !used(i) && (words.getOrNull(i + 1) == "one" || i + 1 == words.size || i + 1 == cut || words.size <= 3) }
        }
        val fresh = new.mapNotNull { it.time }
        val range = fresh.size > 1 && words.any { it in TO || it == "until" || it == "till" }
        return Reading(
            Part(old.mapNotNull { it.time }, old.flatMap { it.days.orEmpty() }.toSet()),
            Part(fresh, new.flatMap { it.days.orEmpty() }.toSet()), names, ordinal,
            relative = RELATIVE.containsMatchIn(about.replace("day after tomorrow", "")), length = range || LENGTH.containsMatchIn(about),
            loose = words.indices.filter { !used(it) && maybe(words, it) }.mapNotNull { hour(words[it])?.let { h -> SaidTime.of(h, 0) } },
        )
    }

    /** "Guitar at 7, packing at 9", "I work 9 to 5": the first number isn't sure to be a time, but it can be. */
    private fun maybe(w: List<String>, i: Int): Boolean {
        val next = w.getOrNull(i + 1)
        return hour(w[i]) != null && next !in UNITS && !MONTHS.containsKey(next) && !MONTHS.containsKey(w.getOrNull(i - 1)) && (w[i] != "one" || w.getOrNull(i - 1) in LEADS)
    }

    private fun spans(w: List<String>): List<Span> {
        val out = mutableListOf<Span>()
        var i = 0
        while (i < w.size) {
            val s = day(w, i) ?: time(w, i)
            if (s == null) i++ else { out += s; i = s.until }
        }
        for (n in out.indices) out[n] = out[n].halved(partOf(w, out, out[n]))
        // "From 9 to 10 in the morning" says it for both ends. "From 11 to 1 in the afternoon" doesn't.
        for (n in 1 until out.size) {
            val (a, b) = out[n - 1] to out[n]
            if (a.time == null || b.time == null || b.from != a.until + 1 || w[a.until] !in RANGE || a.time.minute >= b.time.minute) continue
            if (a.time.pm == null && partOf(w, out, b) != null) out[n - 1] = a.halved(b.time.pm)
            else if (b.time.pm == null && partOf(w, out, a) != null) out[n] = b.halved(a.time.pm)
        }
        return out
    }

    private fun Span.halved(pm: Boolean?) = if (time == null || time.pm != null || pm == null) this else Span(from, until, time.copy(pm = pm))

    /** The part of the day beside [s]: "7 in the evening", "tomorrow morning at 9". One further off, or in a name, says nothing about it. */
    private fun partOf(w: List<String>, spans: List<Span>, s: Span): Boolean? {
        if (s.time == null) return null
        fun passes(i: Int) = w[i] in BESIDE || spans.any { it.days != null && i in it.from until it.until }
        var after = s.until
        while (after < w.size && passes(after)) after++
        var before = s.from - 1
        while (before >= 0 && passes(before)) before--
        val next = w.getOrNull(after)?.let(HALVES::get)?.takeIf { after > s.until }
        val last = w.getOrNull(before)?.let(HALVES::get)
        return (if (next != null && (last == null || after - s.until <= s.from - 1 - before)) next else last) ?: dayPart(w, spans, s)
    }

    /** "Dinner tomorrow evening at Toit at 8": the only day's own part also counts further off, for a time that can be in it and in the same clause. */
    private fun dayPart(w: List<String>, spans: List<Span>, s: Span): Boolean? {
        if (spans.filter { it.days != null }.distinctBy { it.days }.size > 1) return null
        val i = w.indices.filter { w[it] in HALVES && (w.getOrNull(it - 1) == "this" || spans.any { d -> d.days != null && d.until == it }) }.singleOrNull() ?: return null
        if ((minOf(i, s.from)..maxOf(i, s.from)).any { w[it] == "and" || w[it] == "then" }) return null
        return HALVES[w[i]]?.takeIf { s.time!!.minute in if (w[i] == "afternoon") 0 until 420 else 300 until 720 }
    }

    private fun hour(s: String?): Int? = HOURS[s] ?: s?.toIntOrNull()?.takeIf { it in 0..23 }

    private fun minutes(w: List<String>, i: Int): Pair<Int, Int>? {
        val a = w.getOrNull(i) ?: return null
        if (a == "oh") return HOURS[w.getOrNull(i + 1)]?.takeIf { it < 10 }?.let { it to 2 }
        if (a.length == 2) a.toIntOrNull()?.takeIf { it in 0..59 }?.let { return it to 1 }
        val m = MINUTES[a] ?: return null
        val unit = HOURS[w.getOrNull(i + 1)]?.takeIf { it < 10 && m % 10 == 0 && m >= 20 }
        return if (unit != null) m + unit to 2 else m to 1
    }

    private fun time(w: List<String>, at: Int): Span? {
        fun span(until: Int, h: Int, m: Int): Span {
            val said = when (w.getOrNull(until)) { "am" -> false; "pm" -> true; else -> null }
            return Span(at, if (said != null) until + 1 else until, SaidTime.of(h, m, said))
        }
        val x = w[at]
        if (x == "noon" || x == "midday") return Span(at, at + 1, SaidTime(0, true))
        if (x == "midnight") return Span(at, at + 1, SaidTime(0, false))
        Regex("""(\d{1,2})[:.](\d{2})""").matchEntire(x)?.let { m ->
            val (h, min) = m.destructured
            if (h.toInt() > 23 || min.toInt() > 59) return null
            return span(at + 1, h.toInt(), min.toInt())
        }
        // "Half past four", "quarter to five", "ten past nine".
        val part60 = when (x) { "half" -> 30; "quarter" -> 15; else -> MINUTES[x] ?: HOURS[x] ?: x.toIntOrNull()?.takeIf { it in 1..59 } }
        if (part60 != null) {
            val j = if (w.getOrNull(at + 1) in setOf("minutes", "minute")) at + 2 else at + 1
            val h = hour(w.getOrNull(j + 1))
            if (h != null) when {
                w.getOrNull(j) == "past" -> return span(j + 2, h, part60)
                w.getOrNull(j) == "to" && x in setOf("quarter") -> return span(j + 2, (h + 23) % 24, 60 - part60).let { s ->
                    Span(s.from, s.until, SaidTime((((h % 12) + 11) % 12) * 60 + 60 - part60, s.time!!.pm))
                }
            }
        }
        val h = hour(x) ?: return null
        val next = w.getOrNull(at + 1)
        val before = w.getOrNull(at - 1)
        if (next == "oclock") return span(at + 2, h, 0)
        if (next == "am" || next == "pm") return span(at + 1, h, 0)
        val led = before == null || before in LEADS
        val min = minutes(w, at + 1)
        // "The Thursday one" picks an event; "Thursday one" is a time.
        if (x == "one" && min == null && before != null && (before == "today" || before == "tomorrow" || weekday(before) != null) && w.getOrNull(at - 2) in OWNS) return null
        if (min != null && h in 1..23 && (led || HOURS[x] != null)) return span(at + 1 + min.second, h, min.first)
        if (next in UNITS || MONTHS.containsKey(next) || MONTHS.containsKey(before)) return null
        // "My 2 to 3 meeting", "from one to two".
        val range = next in TO && hour(w.getOrNull(at + 2)) != null && (before in LEADS || before in OWNS || w.any { it in setOf("make") })
        val ends = next == null || next in FOLLOWS || before in TO && hour(w.getOrNull(at - 2)) != null
        return if (range || led && ends) span(at + 1, h, 0) else null
    }

    private fun day(w: List<String>, at: Int): Span? {
        val x = w[at]
        fun one(n: Int, d: LocalDate) = Span(at, at + n, days = setOf(d))
        if (x == "today" || x == "tonight") return one(1, today)
        if (x == "tomorrow") return one(1, today.plusDays(1))
        if (x == "day" && w.getOrNull(at + 1) == "after" && w.getOrNull(at + 2) == "tomorrow") return one(3, today.plusDays(2))
        weekday(x)?.let { d ->
            val next = today.with(TemporalAdjusters.nextOrSame(d))
            val also = if (w.getOrNull(at - 1) == "next" || next == today) setOf(next.plusWeeks(1)) else emptySet()
            return Span(at, at + 1, days = setOf(next) + also)
        }
        fun dated(day: Int, month: Int) = runCatching { LocalDate.of(today.year, month, day) }.getOrNull()?.let { if (it < today) it.plusYears(1) else it }
        val nth = x.last().isLetter()
        val number = x.removeSuffix("st").removeSuffix("nd").removeSuffix("rd").removeSuffix("th").toIntOrNull()?.takeIf { it in 1..31 }
        val skip = if (w.getOrNull(at + 1) == "of") 1 else 0
        if (number != null) MONTHS[w.getOrNull(at + 1 + skip)]?.let { m -> return dated(number, m)?.let { one(2 + skip, it) } }
        MONTHS[x]?.let { m ->
            val n = if (w.getOrNull(at + 1) == "the") 1 else 0
            val d = w.getOrNull(at + 1 + n)?.takeWhile { it.isDigit() }?.toIntOrNull()?.takeIf { it in 1..31 } ?: return null
            return dated(d, m)?.let { one(2 + n, it) }
        }
        if (nth && number != null) return (0L..12L).firstNotNullOfOrNull { m ->
            runCatching { today.plusMonths(m).withDayOfMonth(number) }.getOrNull()?.takeIf { it >= today }
        }?.let { one(1, it) }
        return null
    }

    companion object {
        private fun weekday(s: String): DayOfWeek? = DayOfWeek.entries.firstOrNull { d ->
            val n = d.name.lowercase()
            s == n || s == n + "s" || s == n.take(3) || s in ABBREVIATED && n.startsWith(s)
        }

        private val ABBREVIATED = setOf("tues", "thur", "thurs", "weds")
        private val TO = setOf("to", "into")
        private val RANGE = TO + setOf("until", "till")
        private val HALVES = mapOf("morning" to false, "afternoon" to true, "evening" to true)
        /** Words that can stand between a time and its part of the day. */
        private val BESIDE = setOf("in", "the", "on", "this", "at", "around", "about", "from", "by")
        private val HOURS = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")
            .mapIndexed { i, w -> w to i + 1 }.toMap()
        private val MINUTES = mapOf("five" to 5, "ten" to 10, "fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50)
        private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
            .flatMapIndexed { i, m -> listOf(m to i + 1, m.take(3) to i + 1) }.toMap() + ("sept" to 9)
        private val ORDINALS = mapOf("first" to 0, "second" to 1, "third" to 2, "fourth" to 3, "fifth" to 4, "last" to -1)
        /** Words a time comes after, and words it can stand before. A bare number anywhere else is only a number. */
        private val LEADS = setOf("to", "at", "from", "until", "till", "by", "around", "about", "say", "it", "no", "actually", "for", "sorry", "meant", "between", "starts", "start", "be", "yes", "today", "tomorrow", "and") +
            DayOfWeek.entries.map { it.name.lowercase() }
        private val FOLLOWS = setOf("to", "until", "till", "on", "today", "tomorrow", "tonight", "in", "instead", "please", "for", "and", "this", "next", "at", "with", "then", "the") +
            DayOfWeek.entries.map { it.name.lowercase() }
        private val UNITS = setOf("hour", "hours", "hr", "hrs", "minute", "minutes", "min", "mins", "day", "days", "week", "weeks", "month", "months", "people", "times", "of")
        /** "My two o'clock", "the three to four one": the time is what the event is known by. */
        private val OWNS = setOf("my", "the", "that", "this", "our")
        private val DAYPART = setOf("today", "tomorrow", "please", "instead", "on", "at", "for")
        val GENERIC = setOf("event", "events", "meeting", "appointment", "one", "thing", "call")

        private val CHANGE = Regex("""\b(move|moved|change|reschedule|push|shift|rename|make|bring|set|delay|postpone|extend|shorten|cancel|delete|remove|update|switch|swap|edit|correct|instead|earlier|later|remind|reminder|call it|put it|clear)\b""")
        private val QUESTION = Regex("""^(what|when|where|who|which|why|how|do|does|did|is|are|was|were|should|have|has|am)\b""")
        private val CORRECTS = Regex("""^(no|nope|sorry|actually|i meant|i mean|wait|not)\b""")
        private val RENAMES = Regex("""\b(rename|change|call|set|move|make|update|edit|switch)\b""")
        private val MAKES = Regex("""\b(make|should be|set)\b""")
        private val REFUSES = Regex("""(no|nope|nah|no thanks|no thank you|cancel|cancel (that|it)|never ?mind|forget (it|that)|leave (it|them)|don't|do not|stop)( (no|please|thanks|leave it|never ?mind|forget it|cancel|don't))*""")
        private val AGREES = Regex("""(yes|yeah|yep|yup|sure|ok|okay|please do|go ahead|do it|correct|right|that's right)( (yes|please|do it|do that|go ahead|move it|change it|still|thanks|that one|sure))*""")
        private val RELATIVE = Regex("""\b(later|earlier|sooner|after|before|forward|back|delay|postpone|extend|shorten|longer|shorter|same|half an hour (on|from now)|in (an?|\w+) (hours?|minutes?|days?|weeks?)|by (an?|half|\w+) (an )?(hours?|minutes?))\b""")
        private val LENGTH = Regex("""\b(until|till|ends?|(an?|half an?|\d+|one|two|three|four|five|six|ten|fifteen|twenty|thirty|forty|forty five|ninety|couple of)[ -]?(and a half )?(hours?|hrs?|minutes?|mins?)( long)?)\b(?! (before|later|earlier|from now))""")
        private val STOP = setOf(
            "a", "an", "the", "my", "our", "me", "i", "you", "to", "for", "of", "on", "in", "at", "from", "with", "and", "it", "that", "this", "is", "be", "s", "please", "can", "could", "would", "will",
            "move", "moved", "change", "reschedule", "push", "shift", "rename", "make", "bring", "set", "delay", "postpone", "extend", "shorten", "cancel", "delete", "remove", "update", "switch", "swap", "edit",
            "correct", "instead", "earlier", "later", "forward", "back", "up", "by", "no", "nope", "yes", "actually", "sorry", "meant", "mean", "wait", "not", "then", "just", "now", "also", "so", "ok", "okay",
            "calendar", "google", "today", "tomorrow", "next", "hour", "hours", "minute", "minutes", "half", "oclock", "am", "pm", "morning", "afternoon", "evening", "until", "till", "its", "time", "start", "starts",
            "end", "ends", "day", "place", "name", "clear", "reminder", "into", "let", "us", "long", "longer", "shorter", "hey", "meru", "after", "before",
        )
    }
}
