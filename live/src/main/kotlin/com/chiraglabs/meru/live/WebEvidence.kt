package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

/**
 * What a lookup may lead to. A web page is not the person. In the sentence that read one, a change has to be
 * asked for plainly in their own words, about what they name. In the ones after it their words count as always,
 * but a bare "okay" is a yes only to what Meru itself offered aloud. What they did ask for may use what was
 * found: steps, a link, a date they asked for, how long something takes.
 *
 * The lookup is tied to the sentence's number and not to its text, which can still grow after it began.
 */
internal class WebEvidence(
    private val heard: () -> List<String>,
    /** This sentence, and the ones before it that Live's own questions followed. */
    private val counts: () -> List<String>,
    private val turn: () -> Int,
    /** What Meru said aloud, newest last. Null: not known here. */
    private val spoken: (() -> List<String>)?,
    /** The name of a habit or task, by its id. */
    private val title: (String) -> String?,
    private val desk: EventPreparation,
) {
    /** One search or page, what it was for and the addresses it gave. */
    private class Source(val need: String, val links: List<String>, val page: Boolean)
    private class Look(val sentence: Int, val words: String) {
        val sources = mutableListOf<Source>()
        val lengths = sortedSetOf<Int>()
        val lists = mutableListOf<String>()
        /** How much was added in the sentence [counting]. */
        var added = 0
        var counting = Int.MIN_VALUE
        /** What Meru saved or changed since. */
        var last = emptySet<String>()
        /** Meru waits for an answer about a plan it spoke of since. */
        var waits = false
    }

    private var look: Look? = null

    /** They looked something up. More than once in a sentence is one lookup: true for the first. */
    fun began(): Boolean = !same().also { if (!it) look = Look(turn(), last()) }

    /** What came back for [need]: the answer the voice was given, and the pages it is from. */
    fun found(need: String, answer: String, links: List<String>, page: Boolean = false) {
        if (answer.isBlank() || answer.startsWith("NOT FOUND")) return
        look?.let { it.sources += Source(need, links, page); it.lengths += lengths(answer) }
    }
    fun listed(id: String) { if (id.isNotEmpty()) look?.let { it.lists += id } }

    private fun last() = plainly(heard().lastOrNull().orEmpty())
    private fun plainly(t: String) = t.lowercase().replace('’', '\'').trim()

    /** This is the sentence that looked something up. */
    private fun same(): Boolean = look?.let { if (turn() >= 0) turn() == it.sentence else it.words.isNotEmpty() && last().startsWith(it.words) } == true
    private fun after(): Boolean = look?.let { l -> if (turn() >= 0) turn() - l.sentence in 1..WHILE else l.words.isNotEmpty() && heard().dropLast(1).any { plainly(it).startsWith(l.words) } } == true
    private fun near() = same() || after()

    /** Their words are the lookup's own sentence. Also with a yes to a question of Meru's that offered nothing. */
    private fun tight() = same() || nods() && offer().isEmpty()

    /** A yes or a thank you, and nothing more. */
    private fun nods() = last().trimEnd('.', '!', ',').let { TalkBackRules.isNod(it) || GO.matches(it) }

    /** What Meru's own last question offers to do, or empty: "shall I add a task for that?" */
    private fun offer(): String = spoken?.invoke()?.lastOrNull { it.isNotBlank() }.orEmpty().let { plainly(it).split(Regex("(?<=[.!?])\\s+")).lastOrNull().orEmpty() }
        .takeIf { it.trimEnd().endsWith("?") }?.let { q -> OFFERS.find(q)?.let { q.substring(it.range.last + 1).trim(' ', '?') } ?: OFFERS_ONE.find(q)?.let { "add " + q.substring(it.range.last + 1).trim(' ', '?') } }.orEmpty()

    /** The sentences that make up what they ask for now: "add a task", "for which day?", "tomorrow". A yes asks for what Meru offered. */
    private fun asked(): List<String> {
        val all = counts().map(::plainly).ifEmpty { listOf(last()) }
        if (!after() || !YES.containsMatchIn(last())) return all
        val offer = offer().ifEmpty { return all }
        return if (nods()) listOf(offer) else (all + offer).distinct()
    }

    // ---------------------------------------------------------------- may it be done

    /** Null: a lookup has nothing to do with it, or they asked for it. */
    fun check(name: String, args: JSONObject, listQuestion: Boolean): JSONObject? {
        if (!near() || heard().isEmpty()) return null
        // Meru holds an answer to its own question about the day log against that question.
        if (name == "log" && args.optString("kind").lowercase() in setOf("reply", "correct", "convert")) return null
        if (name == PlanActions.NAME) return plan(args)
        // "Which calendar?", "Work": Meru holds the request that belongs to.
        if (name == EventActions.ADD && after() && (listQuestion || !args.has("events") && !args.has("from_list"))) return null
        // Nobody knows here what Meru asked, only that it did.
        if (after() && nods() && spoken == null) return if (counts().size > 1) null else notAsked()
        val strict = tight()
        val words = asked()
        val way = KINDS[name] ?: return notAsked()
        val asking = requests(way, words, strict) + if (way.tells) told(words) else emptyList()
        // After the lookup's own sentence their words count as always. No list of verbs knows them all, so what they name is enough.
        val loose = if (strict || nods() || asking.isNotEmpty()) emptyList() else plainlySaid(name, args, words)
        ordinary = name == "log" && asking.isEmpty()
        if (asking.isEmpty() && loose.isEmpty()) return notAsked()
        if (name == "log" && args.optString("kind").equals("note", true)) {
            if (words.none { w -> clauses(w).any { it.text.replace(FILL, "").replace(WANT, "").let { t -> NOTE.containsMatchIn(t) && NOTES_IT.containsMatchIn(t) } } }) return notAsked()
            for (k in listOf("what", "label")) if (args.has(k)) args.put(k, clean(args.optString(k)))
        } else if (name == "log" && strict && args.optString("what").ifBlank { args.optString("label") }.let { it.isNotBlank() && words.none { w -> named(it, w) } }) return notAsked()
        if (way.existing) {
            val about = asking + loose
            val whole = name in WHOLE
            val refs = listOf("task", "habit", "for").map { args.optString(it).trim() }.filter { it.isNotEmpty() }
            val parts = listOf("step", "item").map { args.optString(it).trim() }.filter { it.isNotEmpty() }
            // Of a list, the item itself has to be named, and not only the list.
            if (parts.any { if (it.toIntOrNull() != null) strict && it.toDouble() !in words.flatMap(Tools::numbers) else !meant(it, about, words, whole = false) }) return unnamed()
            if (parts.isEmpty() && refs.isNotEmpty() && refs.none { meant(it, about.map { a -> if (whole) a.replace(FROM_LIST, "") else a }, words, whole) } && !(name in REPORTS && loose.isNotEmpty())) return unnamed()
        }
        return if (name in ADDS) adds(name, args, asking, words) else null
    }

    /** [ref], a name or an id, is what [asking] is about. */
    private fun meant(ref: String, asking: List<String>, words: List<String>, whole: Boolean = false): Boolean {
        val name = title(ref.replace(":", "")) ?: ref
        if (name == ref && ID.matches(ref)) return !same()
        fun names(text: String) = if (whole && tight()) fully(name, text) else named(name, text) || brief(name, text)
        return asking.any { a -> names(a) || IT.containsMatchIn(a) && (ref in look!!.last || words.any(::names) || !same() && heard().dropLast(1).any { named(name, plainly(it)) }) }
    }

    /** All of the name, but for the verb it may begin with: "paid the electricity bill" is "Pay electricity bill", "call mom" isn't "Call the bank". */
    private fun fully(name: String, text: String): Boolean {
        val n = content(name).toList().let { if (it.size > 1) it.drop(1) else it }
        return named(name, text) && n.all { a -> content(text).any { VoiceNames.same(a, it) } }
    }

    /** "The dentist" is enough for "Book a dentist appointment", but "call" isn't for "Call mom". */
    private fun brief(name: String, text: String): Boolean {
        val n = content(name).toList().let { if (it.size > 1) it.drop(1) else it }
        return n.any { a -> content(text).any { VoiceNames.same(a, it) } }
    }

    /** Only what they asked to add, as often as they asked, called what they called it. */
    private fun adds(name: String, args: JSONObject, asking: List<String>, words: List<String>): JSONObject? {
        val l = look!!
        if (l.counting != turn() && !(nods() && offer().isEmpty())) { l.counting = turn(); l.added = 0 }
        val many = asking.any { MANY.containsMatchIn(it) }
        val most = if (many) MOST else asking.sumOf { it.count { c -> c == JOIN } + 1 }
        // Later on, their own words are held against each name below.
        val counted = same() || nods()
        for (key in listOf("steps")) args.optJSONArray(key)?.let { c -> args.put(key, JSONArray((0 until c.length()).map { clean(c.optString(it)) }.filter { it.isNotEmpty() })) }
        if (counted && l.added >= most) return error("what they asked for is added already. Ask before adding more.")
        val days = words.flatMap { said(it).let { r -> r.old.days + r.new.days } }.toSet()
        val vague = words.any(::vague)
        val list = args.optString("from_list").trim()
        if (name != EventActions.ADD) return own(args.optString("title"), words)
        if (list.isEmpty()) {
            val e = args.optJSONArray("events") ?: return null
            if (counted && e.length() + l.added > most) return error("they asked for one. Add only that.")
            for (i in 0 until e.length()) {
                val one = e.optJSONObject(i) ?: continue
                own(one.optString("title"), words)?.let { return it }
                for (k in listOf("place", "note")) if (one.has(k)) one.put(k, clean(one.optString(k)))
                if (day(one.optString("date")) !in days && !vague) return error("they didn't say that date. Use from_list if the lookup gave one, or add_task without a day.")
            }
            return null
        }
        val all = desk.found.lists[list]?.rows ?: return null
        val rows = desk.found.pickRows(all, args.optString("pick").ifBlank { "all" }) ?: return null
        if (!vague && days.isNotEmpty() && rows.any { it.date !in days && here(it).date !in days }) return error("they said ${days.sorted().joinToString(" or ")}. Pick only the rows of that day.")
        if (many) return null
        val row = rows.singleOrNull() ?: return error("they asked for one, and this is ${rows.size}. Pick the row they mean, or ask which.")
        // "The second one": they heard the list.
        if (!counted) return null
        val first = all.minWith(compareBy({ it.date }, { it.time ?: LocalTime.MIN }))
        return if (all.size == 1 || row == first || (words + l.words).any { named(row.title, it) }) null else error("that isn't the one they named. Pick the row they mean, or ask which.")
    }

    /** [check] has found that they asked for it. */
    fun asked(name: String) = near() && name in KINDS && !ordinary
    /** It is held against their words as if nothing had been looked up. */
    private var ordinary = false

    private fun plan(a: JSONObject): JSONObject? {
        val does = a.optString("do").trim().lowercase()
        // Looking at free time changes nothing, and Meru takes a no for a no.
        if (does == "free" || does == "drop") return null
        val strict = same()
        if (does == "hours") {
            if (NO_WORK.find(last()) == null && a.optString("work_days").trim().lowercase() in setOf("none", "no", "never")) return notAsked()
            if (!last().contains("remind")) a.remove("remind")
        }
        if (!strict && nods()) return if (does == "set" && look!!.waits || does == "suggest" && requests(PLANS, asked(), false).isNotEmpty()) null else notAsked()
        // Meru holds a plan against their words itself.
        if (!strict) return null
        val way = when (does) { "set" -> SET; "hours" -> HOURS; "change" -> CHANGES; else -> PLANS }
        val words = asked()
        val asking = requests(way, words, strict).ifEmpty { return notAsked() }
        val items = a.optJSONArray("items").let { l -> (0 until (l?.length() ?: 0)).map { l!!.optJSONObject(it)?.optString("item").orEmpty() } }.filter { it.isNotBlank() }
        return if (asking.any { MANY.containsMatchIn(it) || ALL.containsMatchIn(it) } || items.all { meant(it, asking, words) }) null else unnamed()
    }

    /** What Meru answered about a plan. */
    fun planned(result: JSONObject) { if (near()) look!!.waits = result.optBoolean("needs_answer") }

    /** What is added is called after what they said, or after a dated result of the lookup. */
    private fun own(name: String, words: List<String>): JSONObject? {
        if (ADDRESS.containsMatchIn(name)) return error("no addresses in a name. Use the words they said.")
        if ((words + look!!.words).any { named(name, it) } || rows().any { named(name, it.title) && named(it.title, name) }) return null
        return error("name it after what they said, in their own words, and put what was found in notes or checklist.")
    }

    // ---------------------------------------------------------------- with what

    /** A new task, or a change to something they have, keeps what they said and what was found for it, and nothing else. First why it can't be, second what was left out. [counted]: its time was counted from now. */
    fun fields(name: String, a: JSONObject, counted: Boolean): Pair<JSONObject?, String?> {
        if (!near() || heard().isEmpty()) return null to null
        val l = look!!
        val words = asked()
        val all = words.joinToString(". ")
        val left = mutableListOf<String>()
        // Not the "next" of "when is the next match".
        val asks = words.flatMap(::clauses).filter { !question(it.text) }.joinToString(". ") { it.text }
        for ((keys, says) in ONLY_SAID) for (k in keys) if (a.has(k) && !says.containsMatchIn(asks)) { a.remove(k); left += "no $k was saved: they gave none" }
        val fresh = name == "add_task"
        if (!fresh) {
            // Of what they have, only what they said changes.
            if (a.has("title") && words.none { named(a.optString("title"), it) }) a.remove("title")
            for ((keys, says) in CHANGED) for (k in keys) if (a.has(k) && !says.containsMatchIn(asks)) a.remove(k)
            val stage = a.optString("stage").lowercase()
            if (stage == "done" && !Regex("\\b(?:done|finished|completed?)\\b").containsMatchIn(asks)) a.remove("stage")
            // Only what they named is taken out.
            for (k in listOf("remove_checklist", "remove_steps", "remove_tags")) a.optJSONArray(k)?.let { c ->
                a.put(k, JSONArray((0 until c.length()).map { c.optString(it) }.filter { x -> x.toDoubleOrNull()?.let { it in Tools.numbers(asks) } ?: (named(x, asks) || ALL.containsMatchIn(asks)) }))
            }
        }
        for (key in listOf("checklist", "add_checklist", "add_steps")) a.optJSONArray(key)?.let { c -> a.put(key, JSONArray((0 until c.length()).map { clean(c.optString(it)) }.filter { it.isNotEmpty() })) }
        if (name == "update_habit") {
            if (a.has("target") && words.flatMap(Tools::numbers).none { it == a.optDouble("target") }) { a.remove("target"); left += "no target was saved: they gave none" }
            return null to left.joinToString("; ").ifEmpty { null }
        }
        val read = words.map(::said)
        val days = read.flatMap { it.old.days + it.new.days }.toSet()
        val times = read.flatMap { it.old.times + it.new.times + it.loose }
        val vague = counted || words.any(::vague)
        val due = day(a.optString("due_date"))
        val at = VoiceNames.clock(a.optString("due_time"))
        val row = if (ASKS_WHEN.containsMatchIn(all + " " + l.words)) row(a.optString("title").ifBlank { title(a.optString("task")).orEmpty() }, days, due, at, requests(KINDS.getValue(name), words, same())) else null
        val theirs = at != null && (times.any { it.fits(at) } || PARTS.any { (part, hours) -> at.hour in hours && part.containsMatchIn(all) })
        when {
            days.isNotEmpty() && due != null && due !in days && !vague && row?.let { here(it).date } != due -> return error("they said ${days.sorted().joinToString(" or ")}, not $due. Use the day they said.") to null
            row != null && (due != null || at != null) && !theirs -> here(row).let { e ->
                a.put("due_date", e.date.toString())
                e.time?.let { a.put("due_time", it.toString()) } ?: a.remove("due_time")
            }
            vague -> Unit
            days.isEmpty() -> if (theirs) {
                // "Remind me at six": that is today, or tomorrow when it has passed.
                val today = desk.currentDate()
                if (fresh && (due == null || due !in today..today.plusDays(1))) a.put("due_date", (if (at!! > desk.current().toLocalTime()) today else today.plusDays(1)).toString())
            } else if (due != null || at != null) { a.remove("due_date"); a.remove("due_time"); left += "no day was saved: they gave none" }
            at != null && !theirs -> { a.remove("due_time"); left += "no time was saved: they gave none" }
        }
        val minutes = a.optInt("minutes")
        if (minutes > 0 && minutes !in lengths() && Tools.numbers(all).none { it.toInt() == minutes || (it * 60).toInt() == minutes || "half" in all && (it * 60).toInt() + 30 == minutes } && !LONG_WORDS.containsMatchIn(all) && minutes !in lengths(all) && times.size < 2) {
            a.remove("minutes"); left += "no length was saved: ${if (lengths().isEmpty()) "ask how long it takes" else "the lookup said ${lengths().joinToString(" or ")} minutes"}"
        }
        if (a.has("notes")) a.put("notes", clean(a.optString("notes")).take(NOTES))
        if (fresh) {
            val notes = a.optString("notes")
            val e = row?.let(::here)
            val link = row?.link?.ifBlank { null } ?: link(a.optString("title"), requests(KINDS.getValue(name), words, same()))
            (listOf(notes) + listOfNotNull(e?.place?.ifBlank { null }?.takeIf { it !in notes }?.let { "At $it" }, e?.end?.let { "until $it" }, link?.takeIf { it !in notes }))
                .filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { a.put("notes", it.joinToString("\n")) } ?: a.remove("notes")
        }
        return null to left.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    /** The dated result a task is for, or null when it could be more than one. */
    private fun row(name: String, days: Set<LocalDate>, due: LocalDate?, at: LocalTime?, asking: List<String>): Row? {
        fun on(r: Row, d: LocalDate) = r.date == d || here(r).date == d
        var left = rows().filter { r -> (days.isEmpty() || days.any { on(r, it) }) && (due == null || on(r, due)) }
        fun score(r: Row) = if (VoiceNames.norm(r.title) == VoiceNames.norm(name)) Int.MAX_VALUE else content(name).count { a -> content(r.title).any { it == a } }
        left.maxOfOrNull(::score)?.let { best ->
            // "Call mom" has nothing to do with the run they asked about.
            if (best == 0 && !aboutIt(name, asking)) return null
            left = left.filter { score(it) == best }
        }
        if (left.size > 1 && at != null) left = left.filter { it.time == at || here(it).time == at }.ifEmpty { left }
        return left.takeIf { r -> r.map { here(it).let { e -> e.date to e.time } }.distinct().size == 1 }?.first()
    }

    /** [name] is what they looked up, or they point back to it. */
    private fun aboutIt(name: String, asking: List<String>): Boolean {
        val asked = clauses(look!!.words).filter { question(it.text) }.joinToString(" ") { it.text }.ifEmpty { look!!.words }
        // "Add a task to fix the chain. Look up how": the question itself names nothing.
        return named(name, asked) || same() && (IT.containsMatchIn(asked) || content(asked).all { it in SEEKS }) || asking.any { IT.containsMatchIn(it) && !named(name, it) }
    }

    /** The page for what [name] is about. None when it isn't about a lookup, or could be about several. */
    private fun link(name: String, asking: List<String>): String? {
        val l = look!!
        if (!aboutIt(name, asking)) return null
        val from = l.sources.filter { it.links.isNotEmpty() }
        val n = content(name)
        fun score(s: Source) = content(s.need).let { w -> n.count { a -> w.any { VoiceNames.same(a, it) } } }
        val best = from.maxOfOrNull(::score) ?: return null
        val left = from.filter { score(it) == best }
        return (left.lastOrNull { it.page } ?: left.takeIf { s -> s.map { it.need }.distinct().size == 1 }?.first())?.links?.first()
    }

    /** What Meru may take from the lookup though they didn't say it. Null: there was none. */
    fun facts(): JSONObject? = if (!near()) null else JSONObject()
        .put("same", same())
        .put("lengths", JSONArray(lengths().toList()))
        .put("untimed", JSONArray(rows().filter { it.time == null }.map { it.date.toString() }.distinct()))
        .put("times", JSONArray(rows().map(::here).filter { it.time != null }.distinctBy { it.date to it.time }.map { e ->
            JSONObject().put("day", e.date.toString()).put("from", e.time.toString()).apply { e.end?.let { put("to", it.toString()) } }
        }))

    fun saved(name: String, args: JSONObject, result: JSONObject) {
        if (!near() || !Brain.changed(name, result)) return
        val l = look!!
        if (name == "undo") { l.added = 0; return }
        l.last = (listOf(result.optString("id")) + listOf("task", "habit", "for").map { args.optString(it) } + result.optJSONArray("task_ids").let { t -> (0 until (t?.length() ?: 0)).map { t!!.optString(it) } }).filter { ID.matches(it) }.toSet().ifEmpty { l.last }
        if (name !in ADDS) return
        l.added += maxOf(1, result.optJSONArray("task_ids")?.length() ?: 0)
        if (name == "add_task" && args.optInt("minutes").let { it > 0 && it in lengths() && asked().none { t -> Tools.numbers(t).any { n -> n.toInt() == it } } }) result.put("say", result.optString("say").trim() + " How long it takes is from the web.")
    }

    /** How long it takes, for whoever asked that. */
    private fun lengths(): Set<Int> = look?.takeIf { l -> ASKS_LONG.containsMatchIn(l.words) || same() && ASKS_LONG.containsMatchIn(last()) }?.lengths.orEmpty()
    private fun rows(): List<Row> = look?.lists.orEmpty().flatMap { desk.found.lists[it]?.rows.orEmpty() }.sortedBy { it.time == null }.distinctBy { it.date to VoiceNames.norm(it.title) }
    /** As it is on this phone's clock. */
    private fun here(r: Row): Event = desk.events(listOf(r)).single()

    /** Without addresses the lookup didn't return. */
    private fun clean(text: String): String = ADDRESS.replace(text) { m -> if (look!!.sources.any { s -> s.links.any { bare(it) == bare(m.value.trimEnd('.', ',', ')')) } }) m.value else "" }.replace(Regex("[ \\t]{2,}"), " ").trim()
    private fun bare(address: String) = address.substringAfter("://").removePrefix("www.").substringBefore('#').trimEnd('/')

    private fun said(words: String) = SaidWords(words.replace(REMINDS, "tell"), desk.currentDate()).whole
    private fun vague(words: String) = said(words).relative || ANOTHER_DAY.containsMatchIn(words) || A_DATE.containsMatchIn(words)
    private fun day(text: String) = runCatching { LocalDate.parse(text.trim()) }.getOrNull()
    private fun notAsked() = error("the user didn't ask for this. Only change Meru when the user's own words ask for it; ask them first.")
    private fun unnamed() = error("they didn't name that one. After a lookup, only change what their own words name; ask them first.")
    private fun error(why: String) = JSONObject().put("error", why)

    // ---------------------------------------------------------------- reading their words

    /** Part of a sentence. [how]: "how to …" came before it, so it may still say how. */
    private class Clause(val text: String, val how: Boolean)

    private fun clauses(text: String): List<Clause> = FORGET.replace(text.replace(WHEN_I, ""), "remind me to ").replace(MISS, "to $1").split(Regex("[.;?!]+\\s*")).flatMap { s ->
        var how = false
        s.split(Regex(",\\s*|\\b(?:and|then|also|but|so|plus)\\b")).map { it.trim() }.filter { it.isNotEmpty() }.map { c -> Clause(c, how).also { how = how || HOW.containsMatchIn(c) } }
    }

    private fun question(t: String) = t.replace(FILL, "").let { QUESTION.containsMatchIn(it) || QUESTION.containsMatchIn(it.replace(WANT, "")) }

    /** Verbs that ask for something. [strictly]: the ones that count in the sentence of the lookup itself; [needs]: what else has to be in it there. */
    private class Way(vararg patterns: String, val existing: Boolean = false, val tells: Boolean = false, val order: Boolean = false, val not: Regex? = null, val needs: Regex? = null, private val later: String? = null) {
        private val verbs = patterns.map { Regex("\\b(?:$it)(?![\\p{L}'])") }
        private val more = verbs + listOfNotNull(later?.let { Regex("\\b(?:$it)(?![\\p{L}'])") })
        fun verb(t: String, strict: Boolean) = (if (strict) verbs else more).mapNotNull { it.find(t)?.range?.first }.minOrNull()
    }

    /** The clause asks for it: it is no question or search, and no "don't" comes before the verb. */
    private fun asks(way: Way, c: Clause, strict: Boolean): Boolean {
        val filled = c.text.replace(FILL, "")
        if (QUESTION.containsMatchIn(filled)) return false
        val t = filled.replace(WANT, "")
        if (QUESTION.containsMatchIn(t) || way.not?.containsMatchIn(t) == true) return false
        if (strict && way.needs != null && !way.needs.containsMatchIn(t)) return false
        // "I want to cancel my membership" is about their life. What changes or ends something they have is said to Meru as an order.
        val at = way.verb(if (strict && way.order) filled else t, strict) ?: return false
        if (strict && (way.order || way.existing) && at > 0 && way.verb(t.replace(NEED, ""), true) != 0) return false
        if (strict && way.order && at > 0) return false
        return !NOT.containsMatchIn(t.substring(0, at)) && (!c.how || THING.containsMatchIn(t))
    }

    /** What they ask for: each clause that does, with the ones after it that only name more, as in "add milk and eggs". */
    private fun requests(way: Way, words: List<String>, strict: Boolean) = words.flatMap { w -> joined(clauses(w), way === KINDS["add_task"]) { asks(way, it, strict) } }
    private fun told(words: List<String>) = words.flatMap { w -> joined(clauses(w)) { c -> c.text.replace(FILL, "").let { TELLS.containsMatchIn(it) } && !question(c.text) && !UNDONE.containsMatchIn(c.text) && PAST.containsMatchIn(c.text) && !OFTEN.containsMatchIn(c.text) } }

    private fun joined(all: List<Clause>, tasks: Boolean = false, starts: (Clause) -> Boolean): List<String> {
        val out = mutableListOf<String>()
        var on = false
        for (c in all) {
            if (starts(c)) { out += c.text; on = true }
            else if (on && !question(c.text) && !NOT.containsMatchIn(c.text) && !TELLS.containsMatchIn(c.text) &&
                // "Remind me to buy milk and call mom" is two tasks.
                (!STARTS.containsMatchIn(c.text) || tasks && TO_DO.containsMatchIn(out.last()) && !OWN.containsMatchIn(c.text))) out[out.lastIndex] = out.last() + JOIN + c.text
            else on = false
        }
        return out
    }

    /** After the lookup's own sentence: "twenty push ups", "paid the bill", "buy milk tomorrow". The parts that aren't questions, when they can ask for [name]. */
    private fun plainlySaid(name: String, args: JSONObject, words: List<String>): List<String> {
        val parts = words.flatMap(::clauses).filter { !question(it.text) }.map { it.text }
        if (parts.isEmpty()) return parts
        return when (name) {
            "log", "add_habit", "add_events" -> parts
            // The whole name, since no verb says that they want it.
            "add_task" -> parts.filter { p -> !TELLS.containsMatchIn(p) && content(args.optString("title")).let { n -> n.isNotEmpty() && n.all { a -> content(p).any { VoiceNames.same(a, it) } } } }
            "update_task", "update_habit" -> parts
            in REPORTS -> parts.filter { p -> !UNDONE.containsMatchIn(p) && content(args.optString("said")).let { q -> title(args.optString("habit"))?.let { named(it, p) || brief(it, p) } == true || q.isNotEmpty() && content(last()).containsAll(q) } }
            "complete_task", "tick_step", "tick_checklist_item" -> parts.filter { PAST.containsMatchIn(it) && !UNDONE.containsMatchIn(it) }
            else -> emptyList()
        }
    }

    private fun content(t: String) = t.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 && it !in EMPTY }.toSet()

    /** At least half of what [name] says is in [words]. */
    private fun named(name: String, words: String): Boolean {
        val n = content(name)
        val w = content(words)
        if (n.isEmpty()) return name.isNotBlank() && " ${plain(words)} ".contains(" ${plain(name)} ")
        return n.count { a -> w.any { b -> VoiceNames.same(a, b) } } * 2 >= n.size
    }

    companion object {
        /** Beside an action's arguments: what the lookup really gave. The app's own, never the model's. */
        const val KEY = "from_web"
        /** For how many sentences after a lookup a bare yes is held against what Meru offered. */
        private const val WHILE = 5
        private const val MOST = 20
        private const val NOTES = 1000
        private const val JOIN = '|'

        private val ID = Regex("[hte]:?\\d+")
        private const val DAYS = "today|tonight|tomorrow|(?:mon|tues|wednes|thurs|fri|satur|sun)day"
        private const val OURS = "tasks?|to-?dos?|list|calendar|reminders?|habits?|meru|plan"
        private const val THINGS = "tasks?|to-?dos?|list|reminders?|habits?|meru"
        /** What comes before a request and asks nothing itself. */
        private val FILL = Regex("^(?:(?:um+|uh+|er+|ok|okay|yes|yeah|sure|great|perfect|cool|nice|alright|all right|thanks|thank you|well|oh|hey|meru|please|now|just|maybe|actually|by the way|this (?:morning|afternoon|evening)|today|earlier|if (?:it is|it's|so|yes|not|they are|it isn't|he is|she is)(?: (?:on|open|free|closed|available|good))?|(?:can|could|will|would) you|(?:can|could|shall|should|may) (?:we|i)(?= .*\\b(?:$OURS|$DAYS|\\d+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|noon)\\b)|i(?: want|'d like) you to|let's|go ahead)\\b[\\s:]*)+")
        private val WANT = Regex("^(?:i want to|i'd like to|i would like to|we want to|i wanna)\\s+")
        private val QUESTION = Regex("^(?:what|when|where|who|which|why|how|whose|is|are|was|were|does|do i|do you|do we|did i|did you|has|have (?:i|you|we)|should|shall|can i|can we|could i|could we|may i|if|whether|look(?:ing)?|search|find(?! (?:me )?(?:some |a |the )?time\\b)|google|tell me|show me|i wonder|any|see (?:if|what|how|whether)|check (?:if|whether|what|when|where|how|online|the web|on the web)|(?:i (?:want|need|have|got|'d like|would like) to |i'd like to |let me )?(?:know|find out|learn|understand|figure out|look|search)|i'm looking for|i am looking for)\\b")
        private val NOT = Regex("\\b(?:don't|do not|never|not|without|no need|stop looking)\\b")
        private val FORGET = Regex("\\bdon't (?:let me forget|forget to remind me|forget)(?: to| about)? ?")
        private val WHEN_I = Regex("\\b(?:when|once|after|before|as soon as) (?:i|i'm|we)\\b[^,.?!]{0,40}?,? (?=remind me\\b)")
        private val NEED = Regex("^(?:i|we) (?:need|have|'ve got|have got) to ")
        /** The opposite of done. */
        private val UNDONE = Regex("n't\\b|\\b(?:not|never|no|tried|trying|missed|almost|nearly|forgot|failed|need|needs|want|wants|should|must|will|going to|have to|has to|yet)\\b|'ll\\b")
        private val PAST = Regex("\\b(?:\\w{2,}ed|done|paid|bought|sent|made|got|took|went|did|read|ran|ate|drank|had|wrote|met|gave|found|swept|slept|told|spoke|brought|woke|swam|rode|drove|walked|cut|left|won|lost|taught|put|got|just|already)\\b")
        /** What they usually do isn't what they did. */
        private val OFTEN = Regex("\\b(?:usually|always|often|sometimes|every|normally|(?:mon|tues|wednes|thurs|fri|satur|sun)days)\\b")
        /** "The milk off my groceries list" is about the milk. */
        private val FROM_LIST = Regex("(?<=\\w{3} )(?:off|from|out of) (?:of )?(?:my|the|our)\\b.*\\blist\\b.*")
        private val TO_DO = Regex("\\b(?:remind me to|(?:need|have|got) to|(?:tasks?|to-?dos?|reminders?|list)\\b.* to)\\b")
        /** Not another thing to do. */
        private val OWN = Regex("^(?:i|we|you|it|is|can|could|please|let|add|put|remind|move|undo|plan|log|mark|tick|show|tell me)\\b")
        private val NOTE = Regex("^(?:note|write|jot|remember|save|record|keep|leave|(?:make|take|add|put|create)\\b.*\\bnotes?)\\b")
        private val PARTS = listOf("morning" to 5..11, "noon|midday|lunch|lunch ?time" to 11..14, "afternoon" to 12..17, "evening" to 16..23, "night|tonight" to 17..23).map { (w, h) -> Regex("\\b(?:$w)\\b") to h }
        /** A date in words that [SaidWords] doesn't read: "Christmas Eve", "January fifth". */
        private val A_DATE = Regex("\\b(?:january|february|april|june|july|august|september|october|november|december|(?:in|on|by) (?:march|may)|(?:march|may) (?:the )?\\w+(?:st|nd|rd|th)|eve|birthday|holidays?|christmas|easter|new year(?:'?s)?|(?:on|by|for) the (?:\\w+[ -])?(?:first|second|third|\\w+th))\\b")
        private val MISS = Regex("\\bnot to (miss|forget)\\b")
        private val HOW = Regex("\\bhow (?:to|do|does|can|could|should|would|you|i|people)\\b")
        /** After "how to", only what is plainly said to Meru: "add a task", "put it on Friday". */
        private val THING = Regex("\\b(?:it|that|this|them|those|these|one|me|$OURS|events?|notes?|each|all|everything|week|evening|morning|afternoon|$DAYS)\\b")
        /** "Mark it done", "add a task for that", and not "this morning". */
        private val IT = Regex("\\b(?:it|them)\\b|\\b(?:that|this|these|those)\\b(?=\\s*(?:$|[,|]|(?:as|done|off|to|from|on|for|in|into|and|please|tomorrow|today|tonight|task|instead|down)\\b))")
        private val MANY = Regex("\\b(?:tasks|events|reminders|each|all|everything|both|them|these|those|every|two|three|four|five|several|few|dates|times|games|runs|matches|races)\\b")
        /** "I paid the bill", "just had lunch": what they did. */
        private val TELLS = Regex("^(?:(?:oh|ok|okay|so|well|yes|yeah|meru|hey|great|thanks|um+) )*(?:(?:i|we)(?:'ve| have)?(?: just| already| also| finally)* (?!want|need|wonder|am\\b|was\\b|think|would|have\\b|like|don't|do\\b|didn't|can|could|should|must|plan|hope|wish|will|guess|know|see\\b|mean|love|forgot|might|start|work|add|put|move|delete|cancel)\\w+|(?:just )?(?:had|ate|finished|done with|woke up|slept|went|did|took|drank|ran|walked)\\b)")
        /** A clause that begins like this asks or says something of its own. */
        private val STARTS = Regex("^(?:add|put|save|schedule|remind|plan|book|make|create|set|write|keep|give|turn|move|change|rename|reschedule|push|clear|remove|delete|tag|mark|note|update|tick|check|complete|finish|log|count|record|start|stop|pause|resume|undo|cancel|find|look|search|tell|show|call|i|we|you|it|is|can|could|please|let)\\b")
        private val YES = Regex("^(?:(?:oh|well|great|perfect|hm+) )*(?:yes|yeah|yep|yup|sure|ok|okay|please|go ahead|do it|do that|sounds good|correct|right|that's right)\\b")
        private val GO = Regex("^(?:(?:yes|yeah|yep|ok|okay|sure|please|thanks|great)[, ]+)*(?:go ahead|do it|do that|sounds good|please do|that works|that's fine|fine)(?:[, ]+(?:please|thanks|thank you))*$")
        private val OFFERS_ONE = Regex("\\b(?:would you like|do you want|want)\\b(?=.*\\b(?:reminders?|tasks?|habit|list|calendar)\\b)")
        private val OFFERS = Regex("\\b(?:shall i|should i|do you want me to|would you like me to|want me to|can i|may i|i can)\\b")
        private val ALTERNATIVE = Regex("^(?:(?:ok|okay|yes|no|but|and|well|actually) )*(?:how about|what about|what if|can we|could we|can i|could i|can you|could you)\\b")
        private val ANOTHER_DAY = Regex("\\b(?:(?:next|this|coming|end of the) (?:week|weekend|month|year|morning|afternoon|evening|night)|weekend|later|soon|in (?:an?|half an?|a couple of|a few|[\\w-]+|[\\w-]+ [\\w-]+|[\\w-]+ and a half) (?:days?|weeks?|months?|hours?|minutes?)|\\d+(?:st|nd|rd|th))\\b")
        private val ASKS_WHEN = Regex("\\b(?:when|what (?:day|date|time)|dates?|next|upcoming|coming|first|calendar|schedule|times?|fixtures?)\\b")
        private val ASKS_LONG = Regex("\\b(?:how long|how much time|how many (?:minutes|hours)|duration|\\w+ing time|time .{0,20}\\b(?:takes?|needs?))\\b")
        private val LONG_WORDS = Regex("\\b(?:half an hour|an hour|quarter of an hour)\\b")
        val ADDRESS = Regex("(?:https?|webcals?)://\\S+|\\bwww\\.\\S+|\\S+@\\S+\\.\\w+|\\b[\\w-]+(?:\\.[\\w-]+)*\\.(?:com|org|net|io|example|info|biz|app|dev|co|me|xyz|site|online|shop|store|link|click|top|ly|gl|gov|edu|in|uk|de|eu|us|ru|cn|tk|cc|tv|page|live|pro|club|web)\\b(?:/\\S*)?|\\b[\\w-]+(?:\\.[\\w-]+)*\\.[a-z]{2,}/\\S*", RegexOption.IGNORE_CASE)
        /** "Remind me tomorrow" is about the task's own day here. */
        private val REMINDS = Regex("\\bremind(?:er)?\\b")
        private val NOTES_IT = Regex("\\b(?:notes?|write|jot|remember|save|record)\\b")
        private val SEEKS = setOf("look", "search", "find", "out", "how", "when", "what", "where", "online", "web", "check", "long", "does", "take")
        private val EMPTY = setOf("the", "and", "for", "with", "that", "this", "just", "did", "done", "have", "had", "today", "now", "please", "meru", "get", "about", "from", "its", "your", "our", "task", "habit")

        /** Said, or left out: nothing of these comes from a page. */
        private val ONLY_SAID = listOf(
            listOf("priority") to Regex("\\b(?:priority|important|urgent|asap|high|low|medium)\\b"), listOf("repeat") to Regex("\\b(?:every|each|daily|weekly|monthly|yearly|annually|repeat\\w*|weekdays?|weekends?|once|twice|times|(?:mon|tues|wednes|thurs|fri|satur|sun)days)\\b"),
            listOf("tags", "add_tags", "remove_tags") to Regex("\\b(?:un)?tag\\w*\\b"), listOf("stage") to Regex("\\b(?:stage|doing|waiting|next|started|column|done|reopen|finished)\\b"), listOf("remind_before") to Regex("\\b(?:remind\\w*|alert|before|ahead)\\b"))
        /** The same for what they have already. */
        private val CHANGED = listOf(
            listOf("notes", "checklist", "add_checklist", "add_steps") to Regex("\\b(?:notes?|write|save|add|put|include|link|steps?|checklist|details?)\\b"),
            listOf("remove_checklist", "remove_steps") to Regex("\\b(?:remove|delete|take|drop|clear)\\b"), listOf("clear_notes") to Regex("\\b(?:clear|remove|delete|empty|change|replace|rewrite|shorten|shorter|sum(?:med)? up|summari[sz]e|correct|fix|update)\\b.*\\bnotes?\\b"),
            listOf("clear_due") to Regex("\\b(?:no (?:date|day|time)|clear|remove|without|someday|(?:date|day|time) off)\\b"),
            listOf("target", "unit") to Regex("\\d|\\b(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty|fifty|sixty|hundred|half|hour|minutes?|times|more|less|target)\\b"),
            listOf("how_often") to Regex("\\b(?:every|each|daily|weekly|monthly|weekdays?|weekends?|days?|times|once|twice|(?:mon|tues|wednes|thurs|fri|satur|sun)days?)\\b"),
            listOf("when", "remind_at") to Regex("\\d|\\b(?:remind\\w*|at|after|before|morning|noon|afternoon|evening|night|time|later|earlier|to)\\b"))

        private const val ADD = "add|put|save|schedule|remind|plan|book|jot|(?:make|create|set|write|keep|give|turn|need|want)\\b.*\\b(?:tasks?|to-?dos?|reminders?|list|events?|calendar)"
        private val CHANGE = arrayOf("move|change|rename|reschedule|push|set|clear|remove|delete|add|put|pin|tag|untag|repeat|make|mark|remind|note|update|give|save|write|plan|shift|postpone|bring|extend|schedule|swap")
        /** Only what says that it is done: "check the opening hours" and "add it to my tasks" don't. */
        private const val DONE = "mark|tick|check\\b.*\\boff|cross\\b.*\\boff|complete|finish|done"
        private val KINDS = mapOf(
            "add_task" to Way(ADD, not = Regex("\\b(?:habit|a note|(?:my|the|google) calendar)\\b(?!.*\\b(?:task|list|remind))"), later = "(?:need|have|got) to(?! (?:know|find|see|ask))"),
            "add_events" to Way(ADD, not = Regex("\\bhabit\\b")),
            "add_habit" to Way("(?:add|create|make|start|set|build|turn)\\b.*\\b(?:habit|track|every|daily)", "track", not = Regex("\\b(?:tasks?|to-?dos?|reminders?|list)\\b(?!.*\\bhabit)")),
            "log" to Way("note|remember|log|jot|write|record|save|good ?night|good ?morning|going to (?:bed|sleep)|had|ate|woke|slept|drank", tells = true),
            "check_habit" to Way(DONE, "log", order = true, existing = true, tells = true), "complete_task" to Way(DONE, order = true, existing = true, tells = true),
            "add_count" to Way(DONE, "log|add|count|record", order = true, existing = true, tells = true), "log_minutes" to Way(DONE, "log|add|record", order = true, existing = true, tells = true),
            "tick_step" to Way(DONE, order = true, existing = true, tells = true), "tick_checklist_item" to Way(DONE, order = true, existing = true, tells = true),
            "update_task" to Way(*CHANGE, existing = true), "update_habit" to Way(*CHANGE, existing = true), "update_event" to Way(*CHANGE, "cancel"),
            "delete_task" to Way("delete|remove|get rid of|throw away|drop|erase|trash|cancel|take\\b.*\\boff", existing = true, order = true, needs = Regex("\\b(?:$THINGS)\\b")),
            "delete_habit" to Way("delete|remove|archive|erase|wipe|retire|drop", existing = true, order = true, needs = Regex("\\b(?:$THINGS)\\b")),
            "pause_habit" to Way("pause|hold|stop", order = true, existing = true), "resume_habit" to Way("resume|unpause|bring back|continue|restart", order = true, existing = true),
            "start_timer" to Way("start|begin|focus|(?:set|run)\\b.*\\btimer", order = true, existing = true), "stop_timer" to Way("(?:stop|end|finish|done)\\b.*\\b(?:timer|session)", order = true, later = "stop|finish|finished|done"),
            "pause_timer" to Way("pause|hold", order = true), "resume_timer" to Way("resume|continue|unpause", order = true),
            "undo" to Way("undo|revert", order = true, later = "undo|revert|take (?:it|that|this) back|(?:cancel|delete|remove) (?:it|that|this)|(?:that's|that is|that was|this is|it's|it is) (?:wrong|not right)"),
        )
        /** Ends something for good, or says it is done: more than one word of the name, in the lookup's own sentence. */
        private val WHOLE = setOf("complete_task", "check_habit", "delete_task", "delete_habit")
        private val ADDS = setOf("add_task", "add_events", "add_habit")
        /** Meru holds these against their words as well. */
        private val REPORTS = setOf("check_habit", "add_count", "log_minutes")
        private val PLANS = Way("re-?plan|plan|schedule|fit|arrange|organi[sz]e|find (?:me )?(?:some |a |the )?time|lighter|other|another")
        private val CHANGES = Way(*CHANGE, "fit|leave|drop|skip|later|earlier|instead")
        private val HOURS = Way("i(?:'ll| will| only| usually)? (?:work|start work|finish|stop work|don't work)", "i'm off|i am off|work(?:ing)? (?:hours|days)|days? off|not working")
        private val SET = Way("set|do it|sounds good|go ahead")
        private val WORK = Regex("\\b(?:work|weekdays?|weekends?|(?:mon|tues|wednes|thurs|fri|satur|sun)days?|none|no days?|every ?day|off)\\b")
        private val NO_WORK = Regex("\\b(?:don't (?:have (?:a )?)?(?:work|job)|do not work|not work\\w*|no (?:work|job|days?)|never|none|retired|unemployed)\\b")
        private val ALL = Regex("\\b(?:everything|the rest|all of|the (?:day|week|plan|evening|morning|afternoon))\\b")

        /** Every length written in [text], in minutes. Of a range, both ends. */
        fun lengths(text: String): Set<Int> {
            val out = sortedSetOf<Int>()
            for (m in LENGTH.findAll(text.lowercase())) {
                val (from, to, unit, more) = m.destructured
                val hours = unit.startsWith("h")
                fun minutes(n: String): Double? = when (n) { "" -> null; "half an", "half a" -> 0.5; "a", "an" -> 1.0; else -> n.replace(',', '.').toDoubleOrNull() ?: Tools.numbers(n).firstOrNull() }?.let { if (hours) it * 60 else it }
                listOfNotNull(minutes(from), minutes(to)).forEach { out += (it + (more.toIntOrNull() ?: 0)).toInt() }
            }
            return out.filter { it in 5..720 }.toSortedSet()
        }
        private const val NUMBER = "\\d+(?:[.,]\\d+)?|half an?|an?|one|two|three|four|five|six|seven|eight|nine|ten|fifteen|twenty|thirty|forty"
        private val LENGTH = Regex("\\b($NUMBER)(?:\\s*(?:-|–|—|to|or)\\s*($NUMBER))?[\\s-]*(hours?|hrs?|h|minutes?|mins?|min)\\b(?:\\s*(?:and\\s*)?(\\d+)\\s*(?:minutes?|mins?|min)\\b)?")
    }
}
