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
    /** [key] was named, with the words that belong to it when the time follows the name, and when it comes before. */
    private class Mention(val key: String, val behind: Clause, val ahead: Clause)
    private class Clause(val times: List<SaidTime>, val days: Set<LocalDate>) {
        fun fits(minute: Int) = LocalTime.of(minute / 60 % 24, minute % 60).let { t -> times.any { it.fits(t) } }
    }

    fun matches(w: WeekDraft, today: LocalDate): Boolean {
        // Nothing was said beside the card, and the card shows all of it.
        if (replies.all { it.isBlank() }) return seen
        val titles = w.days.flatMap { d -> d.things.map { it.key to it.title } }.toMap()
        val told = replies.map { mentions(plain(it), titles, today) }
        if (fresh > 0 && told.takeLast(fresh).flatten().any { m -> strays(m, w) }) return false
        return listOf(true, false).any { behind -> all(w, told, behind, today) }
    }

    private fun all(w: WeekDraft, told: List<List<Mention>>, behind: Boolean, today: LocalDate): Boolean {
        val placed = w.placed
        fun Mention.clause() = (if (behind) this.behind to this.ahead else this.ahead to this.behind).let { (a, b) -> if (a.times.isEmpty()) b else a }
        var silent = 0
        for ((day, p) in placed) {
            val mine = told.map { l -> l.filter { it.key == p.key } }
            val timed = mine.map { l -> l.map { it.clause() }.filter { it.times.isNotEmpty() } }.filter { it.isNotEmpty() }
            fun right(c: Clause) = c.fits(p.from) && (w.days.size == 1 || c.days.isEmpty() || day in c.days)
            when {
                // On several days, a change tells only the one that changed. Otherwise what was said last counts.
                timed.isNotEmpty() -> if ((if (placed.count { it.second.key == p.key } > 1) timed.flatten() else timed.last()).none(::right)) return false
                mine.any { it.isNotEmpty() } -> if (!seen) return false
                !garbled(p, placed, today) -> silent++
            }
        }
        return silent == 0 || seen && counted(silent, placed.size)
    }

    /** The name was written down wrong, but its time was said, and it is nobody else's. */
    private fun garbled(p: Placed, all: List<Pair<LocalDate, Placed>>, today: LocalDate): Boolean {
        if (all.any { it.second !== p && it.second.from % SaidTime.HALF == p.from % SaidTime.HALF }) return false
        val at = LocalTime.of(p.from / 60, p.from % 60)
        return p.from % 60 != 0 && replies.any { r -> times(plain(r), today).any { it.fits(at) } }
    }

    /** "Two more", "all five": how many there are beside what was named. */
    private fun counted(silent: Int, all: Int): Boolean {
        val said = replies.asReversed().map { r -> COUNT.findAll(LENGTH.replace(plain(r), " ")).flatMap { Tools.numbers(it.groupValues[1].ifEmpty { it.groupValues[2] }).ifEmpty { listOf(1.0) } }.map { it.toInt() }.toList() }
        return said.firstOrNull { it.isNotEmpty() }?.all { it == silent || it == all } == true
    }

    /** Something with a time that isn't in the suggestion, and wasn't said to be left out. */
    private fun strays(m: Mention, w: WeekDraft): Boolean =
        w.placed.none { it.second.key == m.key } && w.days.mapNotNull { it.thing(m.key) }.none { it.at != null } && w.days.isNotEmpty() && m.behind.times.isNotEmpty()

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
            val behind = text.substring(h.until, hits.getOrNull(i + 1)?.from ?: text.length).split(END).first()
            val ahead = text.substring(hits.getOrNull(i - 1)?.until ?: 0, h.from).split(END).last()
            // "Thursday: run at 8, guitar at 9": the day said last before it holds, unless its own words name one.
            val before = text.substring(0, h.from).split(PARTS).asReversed().firstNotNullOfOrNull { days(it, today).ifEmpty { null } }.orEmpty()
            Mention(h.key, Clause(if (LEFT_OUT.containsMatchIn(behind)) emptyList() else times(behind, today), days(behind, today) + before), Clause(times(ahead, today), days(ahead, today) + before))
        }
    }

    private fun times(s: String, today: LocalDate) = SaidWords(LENGTH.replace(s, " ").replace(ON_DAY, " "), today).whole.let { it.old.times + it.new.times + it.loose }
    private fun days(s: String, today: LocalDate) = SaidWords(s, today).whole.let { it.old.days + it.new.days }
    private fun plain(s: String) = s.lowercase().replace('’', '\'').replace(Regex("""\b([ap])\.\s?m\b\.?"""), "$1m")
    private fun close(a: String, b: String) = a == b || a.length >= 3 && b.length >= 3 && (a.startsWith(b.take(5)) || b.startsWith(a.take(5)))

    companion object {
        /** What Live passes along with a plan. Null: it tells nothing about it, so nothing can be checked. */
        fun of(a: JSONObject): ToldPlan? = a.optJSONObject("told")?.let { t ->
            val replies = t.optJSONArray("replies") ?: JSONArray()
            ToldPlan((0 until replies.length()).map { replies.getString(it) }, t.optInt("fresh"), a.optBoolean("seen", true))
        }

        private val WORD = Regex("""[\p{L}\p{M}\p{N}]+""")
        private val COLON = Regex("""(?<!\d):|:(?!\d)""")
        private val END = Regex("""[.!?;](?=\s|$)|\n""")
        private val PARTS = Regex("(?:${END.pattern})|(?:${COLON.pattern})")
        private val LENGTH = Regex("""\b(for )?(about )?(an?|half an|[\d.]+|[a-z]+)[ -]?(and a half )?(hours?|hrs?|h|minutes?|mins?)\b( (and )?\d+ ?(minutes?|mins?|min)\b)?""")
        /** "On the 24th" is no time. */
        private val ON_DAY = Regex("""\b(\d{1,2} (january|february|march|april|may|june|july|august|september|october|november|december))\b""")
        private val LEFT_OUT = Regex("""\b(out|without|isn't|aren't|not|no room|doesn't|won't|was)\b""")
        private const val N = """(\d+|an?other|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty)"""
        private val COUNT = Regex("""\b$N (?:more|others?|things|tasks|of them|in all|in total)\b|\ball (?:of the )?$N\b""")
        /** Too common to tell one thing from another. */
        private val COMMON = setOf("the", "and", "for", "with", "that", "this", "set", "put", "all", "one", "two", "more", "day", "today", "tomorrow", "morning", "afternoon", "evening", "tonight", "night", "time", "plan")
    }
}
