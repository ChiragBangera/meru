package com.chiraglabs.meru.voice

import com.chiraglabs.meru.live.SaidTime
import com.chiraglabs.meru.live.SaidWords
import com.chiraglabs.meru.live.Tools
import com.chiraglabs.meru.plan.Placed
import com.chiraglabs.meru.plan.WeekDraft
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

/**
 * What they really heard about a suggestion, held against it before a spoken yes saves it. [replies]: since it was made,
 * newest last, and the last [fresh] of them since it changed. [seen]: the card is on their screen.
 * English, like the other checks on words. What can't be told apart isn't a match: then Meru says it again.
 */
internal class ToldPlan(private val replies: List<String>, private val fresh: Int, val seen: Boolean) {

    private class Token(val word: String, val at: Int)
    /** [key] was named, with the words that belong to it when the time follows the name, and when it comes before. [out]: said to be left out. */
    private class Mention(val key: String, val behind: Clause, val ahead: Clause, val out: Boolean)
    private class Clause(val times: List<SaidTime>, val days: Set<LocalDate>) {
        fun fits(minute: Int) = times.fit(minute)
        fun about(day: LocalDate) = days.isEmpty() || day in days
    }

    fun matches(w: WeekDraft, today: LocalDate): Boolean {
        // Nothing was said beside the card, and the card shows all of it.
        if (replies.all { it.isBlank() }) return seen
        val all = w.days.flatMap { d -> d.things.map { it.key to it.title } }.toMap()
        // Two with one name are told as one name with two times.
        val one = all.entries.groupBy { it.value.trim().lowercase() }.values.flatMap { l -> l.map { it.key to l.first().key } }.toMap()
        val told = replies.map { mentions(plain(it), all.filterKeys { k -> one[k] == k }, today) }
        if (told.takeLast(fresh.coerceIn(0, told.size)).flatten().any { m -> strays(m, w, one) }) return false
        return listOf(true, false).any { behind -> all(w, told, one, behind, today) }
    }

    private fun all(w: WeekDraft, told: List<List<Mention>>, one: Map<String, String>, behind: Boolean, today: LocalDate): Boolean {
        val placed = w.placed
        fun Mention.clause() = (if (behind) this.behind to this.ahead else this.ahead to this.behind).let { (a, b) -> if (a.times.isEmpty()) b else a }
        // "Eight is taken, how about ten to seven?" needs no name when there is only one thing.
        if (placed.size == 1 && told.all { it.isEmpty() }) return replies.lastOrNull { it.isNotBlank() }?.let { offer(plain(it), today) }.orEmpty().fit(placed[0].second.from)
        var silent = 0
        for ((day, p) in placed) {
            val group = placed.filter { one[it.second.key] == one[p.key] }
            val mine = told.map { l -> l.filter { it.key == one[p.key] } }
            if (mine.lastOrNull { it.isNotEmpty() }?.last()?.out == true) return false
            val timed = mine.map { l -> l.filter { !it.out }.map { it.clause() }.filter { it.times.isNotEmpty() } }.filter { it.isNotEmpty() }.asReversed()
            fun right(c: Clause) = c.fits(p.from) && c.about(day)
            // The one that was meant, when it isn't this one.
            fun other(c: Clause) = group.any { (d, q) -> (d != day || q !== p) && c.about(d) && c.fits(q.from) }
            val last = if (group.size == 1) timed.firstOrNull() else timed.firstOrNull { l -> l.any(::right) || l.any { !other(it) } }
            when {
                // What was said last counts.
                last != null -> if (last.none(::right)) return false
                timed.isEmpty() && mine.any { it.isNotEmpty() } -> if (!seen) return false
                !garbled(p, placed, today) -> silent++
            }
        }
        return silent == 0 || seen && counted(silent, placed.size)
    }

    /** The name was written down wrong, "the shell at 8:45", but its time was said with it, and it is nobody else's. */
    private fun garbled(p: Placed, all: List<Pair<LocalDate, Placed>>, today: LocalDate): Boolean {
        if (p.from % 60 == 0 || all.any { it.second !== p && it.second.from % SaidTime.HALF == p.from % SaidTime.HALF }) return false
        return replies.lastOrNull { it.isNotBlank() }.orEmpty().let(::plain).split(PIECE).any { s ->
            val name = NAMED.find(starts(s))?.groupValues?.let { it[1] + it[2] }.orEmpty()
            val words = WORD.findAll(name).map { it.value }.filter { it.length > 2 && it !in COMMON }.toList()
            words.isNotEmpty() && words.none { it in NO_NAME } && times(s, today).fit(p.from)
        }
    }

    /** "Two more", "all five": how many there are beside what was named. How many have no room or no length is something else. */
    private fun counted(silent: Int, all: Int): Boolean {
        val said = replies.asReversed().map { r ->
            plain(r).split(END).flatMap { it.split(BUT) }.filterNot { BESIDE.containsMatchIn(it) }.flatMap { s -> COUNT.findAll(LENGTH.replace(s, " ")).flatMap { Tools.numbers(it.groupValues[1].ifEmpty { it.groupValues[2] }).ifEmpty { listOf(1.0) } } }.map { it.toInt() }
        }
        return said.firstOrNull { it.isNotEmpty() }?.all { it == silent || it == all } == true
    }

    /** Something with a time that isn't in the suggestion, and wasn't said to be left out. */
    private fun strays(m: Mention, w: WeekDraft, one: Map<String, String>): Boolean =
        !m.out && m.behind.times.isNotEmpty() && w.placed.none { one[it.second.key] == m.key } && w.days.flatMap { it.things }.none { one[it.key] == m.key && it.at != null }

    /** Where the things of these days are named in [text], and the times and days said with each. */
    private fun mentions(text: String, titles: Map<String, String>, today: LocalDate): List<Mention> {
        val tokens = WORD.findAll(text).map { Token(it.value, it.range.first) }.toList()
        val words = titles.mapValues { (_, t) -> WORD.findAll(t.lowercase()).map { it.value }.filter { it.length > 2 && it !in COMMON }.toList().ifEmpty { WORD.findAll(t.lowercase()).map { it.value }.toList() } }
        class Hit(val key: String, val from: Int, var until: Int)
        val hits = ArrayList<Hit>()
        // The whole name says which one it is, also when another one has some of the same words.
        val whole = HashMap<Int, String>()
        for ((k, t) in titles.entries.sortedByDescending { it.value.length }) {
            val name = WORD.findAll(t.lowercase()).map { it.value }.toList().ifEmpty { continue }
            for (i in 0..tokens.size - name.size) if (name.indices.all { tokens[i + it].word == name[it] && i + it !in whole }) name.indices.forEach { whole[i + it] = k }
        }
        for ((i, t) in tokens.withIndex()) {
            val keys = whole[i]?.let { setOf(it) } ?: words.filterValues { l -> l.any { close(it, t.word) } }.keys
            // "Call" is in two names: the word beside it says which one it is.
            val key = keys.singleOrNull() ?: keys.firstOrNull { k -> words.getValue(k).let { l -> l.size > 1 && tokens.subList(maxOf(0, i - 3), minOf(tokens.size, i + 4)).count { x -> l.any { close(it, x.word) } } >= l.size } } ?: keys.firstOrNull { words.getValue(it).size == 1 } ?: continue
            val last = hits.lastOrNull()
            if (last?.key == key && !text.substring(last.until, t.at).contains(END)) last.until = t.at + t.word.length else hits += Hit(key, t.at, t.at + t.word.length)
        }
        return hits.mapIndexed { i, h ->
            val next = hits.getOrNull(i + 1)
            val rest = text.substring(h.until, next?.from ?: text.length).split(END)
            // "Run at 8, in the afternoon yoga at 2": the afternoon is yoga's.
            val own = rest.first().let { if (next != null && rest.size == 1) it.replace(LEADS, " ") else it }
            val ahead = text.substring(hits.getOrNull(i - 1)?.until ?: 0, h.from).split(END).last()
            val out = TAKEN_OUT.containsMatchIn(ahead) || IS_OUT.containsMatchIn(own)
            // Only what is said about this one: "at 7, but there's no room for…" isn't.
            val no = LEFT_OUT.containsMatchIn(own.split(BUT).first())
            // "Pack can't go at 8. How about ten to seven?", and "run, yoga and guitar, all at 6".
            val behind = when {
                out -> emptyList()
                !no && times(own, today).isNotEmpty() -> times(own, today)
                next == null && rest.size > 1 && !LEFT_ALONE.containsMatchIn(own) && !LEFT_ALONE.containsMatchIn(ahead) -> offer(rest.drop(1).joinToString(". "), today)
                no -> emptyList()
                else -> ALL_AT.find(text.substring(h.until).split(END).first())?.let { times(it.value, today) }.orEmpty()
            }
            // "Thursday: run at 8, guitar at 9": the day said last before it holds, unless its own words name one.
            val before = text.substring(0, h.from).split(PARTS).asReversed().firstNotNullOfOrNull { days(it, today).ifEmpty { null } }.orEmpty()
            Mention(h.key, Clause(behind, days(own, today) + before), Clause(if (out || no) emptyList() else times(ahead, today), days(ahead, today) + before), out)
        }
    }

    /** The last times in [s] that something could go to. */
    private fun offer(s: String, today: LocalDate): List<SaidTime> = s.split(END).filterNot { REFUSED.containsMatchIn(it) }.map { times(it, today) }.lastOrNull { it.isNotEmpty() }.orEmpty()

    /** Only where things start: not when they end, nor when the person is busy. "From 7 to 8" is where a move goes to, though. */
    private fun starts(s: String) = MOVED.replace(s, " at $1").let { BUSY.replace(it, " ") }.let { RANGE.replace(it, "$1") }.let { UNTIL.replace(it, " ") }
    private fun times(s: String, today: LocalDate) = SaidWords(COUNT.replace(LENGTH.replace(starts(s), " "), " ").replace(ON_DAY, " "), today).whole.let { it.old.times + it.new.times + it.loose }
    /** "Due Friday" isn't when it goes. */
    private fun days(s: String, today: LocalDate) = SaidWords(DUE.replace(s, " "), today).whole.let { it.old.days + it.new.days }
    private fun plain(s: String) = s.lowercase().replace('’', '\'').replace(Regex("""\b([ap])\.\s?m\b\.?"""), "$1m")
    private fun close(a: String, b: String) = a == b || a.length >= 3 && b.length >= 3 && (a.startsWith(b.take(5)) || b.startsWith(a.take(5)))

    companion object {
        /** How much had been said when [a] was sent. */
        fun count(a: JSONObject): Int = a.optJSONObject("told")?.optJSONArray("replies")?.length() ?: 0

        /** What Live passes along with a plan: all it said in this conversation. The suggestion was made after [from] replies, and changed last after [since]. Null: it tells nothing about it, so nothing can be checked. */
        fun of(a: JSONObject, from: Int, since: Int): ToldPlan? = a.optJSONObject("told")?.let { t ->
            val replies = t.optJSONArray("replies") ?: JSONArray()
            ToldPlan((0 until replies.length()).map { replies.getString(it) }.drop(from), replies.length() - since, a.optBoolean("seen", true))
        }

        private fun List<SaidTime>.fit(minute: Int) = LocalTime.of(minute / 60 % 24, minute % 60).let { t -> any { it.fits(t) } }

        private val WORD = Regex("""[\p{L}\p{M}\p{N}]+""")
        private val COLON = Regex("""(?<!\d):|:(?!\d)""")
        private val END = Regex("""[.!?;](?=\s|$)|\n""")
        private val PARTS = Regex("(?:${END.pattern})|(?:${COLON.pattern})")
        private val LENGTH = Regex("""\b(for )?(about )?(an?|half an|[\d.]+|[a-z]+)[ -]?(and a half )?(hours?|hrs?|h|minutes?|mins?)\b( (and )?\d+ ?(minutes?|mins?|min)\b)?""")
        /** "On the 24th" is no time. */
        private val ON_DAY = Regex("""\b(\d{1,2} (january|february|march|april|may|june|july|august|september|october|november|december))\b""")
        private val LEFT_OUT = Regex("""\b(out|without|isn't|aren't|not|no room|doesn't|won't|was|can't|cannot|couldn't)\b""")
        /** "I took out …", "without …". */
        private val TAKEN_OUT = Regex("""\b(?:(?:took|taken|take|taking|left|leave|leaving|dropped|removed|skipped)(?: out)?|without)(?: the| your)?\s*$""")
        private val IS_OUT = Regex("""^\s*(?:is |was |has been )?(?:left |taken |now )?out\b""")
        /** It has no time, and what follows is about something else. */
        private val LEFT_ALONE = Regex("""\b(out|without|isn't in|aren't in|no room|won't)\b""")
        private val REFUSED = Regex("""\b(can't|cannot|couldn't|taken|passed|busy|gone)\b""")
        private val BUT = Regex(""",? \b(?:but|because|since|so|as)\b """)
        private val PIECE = Regex("""[,.;!?](?=\s|$)|\band\b|\bthen\b""")
        private val BESIDE = Regex("""\b(no room|no space|(is|are)n't in|not in it|how long|(do|does|did|could|can|would)(n't| not) fit|won't fit|could go in|can go in)\b""")
        private const val CLOCK = """\d{1,2}(?:[:.]\d{2})?(?: ?[ap]m)?"""
        private const val DAYNAME = """(?:mon|tues|wednes|thurs|fri|satur|sun)day|today|tomorrow"""
        private val RANGE = Regex("""\b($CLOCK) ?(?:to|until|till|–|-) ?$CLOCK(?![\d:])""")
        private val UNTIL = Regex("""\b(?:until|till|ends at|ending at|done by|to finish at) (?:about )?(?:$CLOCK|quarter (?:to|past) \w+|half past \w+|\w+)""")
        private val BUSY = Regex("""\b(?:busy|free|meeting|event|appointment)(?: \w+)? (?:from|until|till|at|between)\b[^,.;]*?(?=$|[,;]|[.!?](?:\s|$)|\bso\b|\band\b)""")
        private val MOVED = Regex("""(?<=\bmove |\bmoved |\bmoving |\bshift |\bshifted )from $CLOCK to ($CLOCK)""")
        private val LEADS = Regex("""(?:[,;]\s*(?:and |then )*|\b(?:and|then) (?=in |this |on ))(?:(?:in the|this|on|for the|by) )?(?:morning|afternoon|evening|tonight|night|$DAYNAME)\s*$""")
        private val DUE = Regex("""\b(?:due|by|since|before|overdue)(?: since| on| this| next| the| from)* \w+""")
        private val ALL_AT = Regex("""\b(?:all|both|each)(?: of (?:them|those))? at .*""")
        /** "The shell at 8:45", "at 8:45 the shell". */
        private val NAMED = Regex("""^\W*((?:[\p{L}']+ ){1,5})(?:at|from) \d|^\W*(?:at|from) \d[\d:. apm]*((?: ?[\p{L}']+){1,5})""")
        /** A piece with one of these is about a time, not about a thing with another name. */
        private val NO_NAME = setOf("how", "about", "what", "instead", "free", "busy", "until", "now", "start", "starts", "finish", "work", "ends", "end", "room", "open", "taken", "passed", "can", "could", "would", "okay", "how's", "you're", "your", "you", "it's", "there", "there's")
        private const val N = """(\d+|an?other|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty)"""
        private val COUNT = Regex("""\b$N (?:more|others?|things|tasks|of them|in all|in total)\b|\ball (?:of the )?$N\b""")
        /** Too common to tell one thing from another. */
        private val COMMON = setOf("the", "and", "for", "with", "that", "this", "set", "put", "all", "one", "two", "more", "day", "today", "tomorrow", "morning", "afternoon", "evening", "tonight", "night", "time", "plan")
    }
}
