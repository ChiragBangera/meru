package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * What a lookup may lead to. A web page is not the person: in the sentence that read one, and in the few after
 * it, a change has to be asked for in their own words, or be a yes to what Meru itself offered aloud. What they
 * did ask for may use what was found: steps, a link, a date they asked for, how long something takes.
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
    private class Look(val sentence: Int, val words: String) {
        /** Every address it returned. */
        val links = linkedSetOf<String>()
        val lengths = sortedSetOf<Int>()
        val lists = mutableListOf<String>()
        /** How much was added for it. */
        var added = 0
        var found = false
        /** Meru waits for an answer about a plan it spoke of since. */
        var waits = false
    }

    private var look: Look? = null

    /** They looked something up. More than once in a sentence is one lookup: true for the first. */
    fun began(): Boolean = !same().also { if (!it) look = Look(turn(), last()) }

    /** What came back: the answer the voice was given, and the pages it is from. */
    fun found(answer: String, links: List<String>, list: String?) {
        val l = look ?: return
        l.links += links
        if (answer.isNotBlank() && !answer.startsWith("NOT FOUND")) { l.found = true; l.lengths += lengths(answer) }
        list?.takeIf { it.isNotEmpty() }?.let { l.lists += it }
    }

    private fun last() = plainly(heard().lastOrNull().orEmpty())
    private fun plainly(t: String) = t.lowercase().replace('’', '\'').trim()

    /** This is the sentence that looked something up. */
    private fun same(): Boolean = look?.let { if (turn() >= 0) turn() == it.sentence else it.words.isNotEmpty() && last().startsWith(it.words) } == true
    private fun after(): Boolean = look?.let { l -> if (turn() >= 0) turn() - l.sentence in 1..WHILE else l.words.isNotEmpty() && heard().dropLast(1).any { plainly(it).startsWith(l.words) } } == true
    private fun near() = same() || after()

    /** The sentences that make up what they ask for now: "add a task", "for which day?", "tomorrow". */
    private fun asked(): List<String> =
        // A yes to what Meru offered asks for that, in Meru's own words.
        if (after() && nods() && question().isNotEmpty()) listOf(question()) else counts().map(::plainly).ifEmpty { listOf(last()) }

    // ---------------------------------------------------------------- may it be done

    /** Null: a lookup has nothing to do with it, or they asked for it. */
    fun check(name: String, args: JSONObject, listQuestion: Boolean): JSONObject? {
        if (!near() || heard().isEmpty()) return null
        // Meru holds an answer to its own question about the day log against that question.
        if (name == "log" && args.optString("kind").lowercase() in setOf("reply", "correct", "convert")) return null
        if (name == PlanActions.NAME) return plan(args)
        // "Which calendar?", "Work": Meru holds the request that belongs to.
        if (name == EventActions.ADD && after() && (listQuestion || !args.has("events") && !args.has("from_list"))) return null
        if (after() && nods()) return if (offered(name, args)) null else notAsked()
        val words = asked()
        val ways = KINDS[name] ?: return notAsked()
        val asking = words.flatMap { t -> clauses(t).filter { ways.asks(it) || ways.tells && TELLS.containsMatchIn(it.text) } }
        if (asking.isEmpty()) return notAsked()
        if (ways.existing) {
            val names = listOf("task", "habit", "for").map { args.optString(it) }.filter { it.isNotBlank() }.mapNotNull { title(it) ?: it.takeUnless(ID::matches) } +
                listOf("step", "item").map { args.optString(it) }.filter { it.isNotBlank() }
            val clear = names.any { n -> asking.any { named(n, it.text) || IT.containsMatchIn(it.text) && words.any { w -> named(n, w) } } }
            if (names.isNotEmpty() && !clear) return error("they didn't name that one. After a lookup, only change what their own words name; ask them first.")
        }
        if (name in ADDS) {
            val l = look!!
            val most = if (asking.any { MANY.containsMatchIn(it.text) }) MOST else asking.size
            if (l.added >= most) return error("what they asked for is added already. Ask before adding more.")
            if (name != EventActions.ADD) own(args.optString("title"), words)?.let { return it }
            // A date typed here is theirs. One that was found is in its list.
            else if (args.optString("from_list").isBlank()) args.optJSONArray("events")?.let { e ->
                val days = words.flatMap { said(it).let { r -> r.old.days + r.new.days } }
                for (i in 0 until e.length()) {
                    val one = e.optJSONObject(i) ?: continue
                    own(one.optString("title"), words)?.let { return it }
                    if (day(one.optString("date"))?.let { it in days } != true && words.none { said(it).relative || ANOTHER_DAY.containsMatchIn(it) }) return error("they didn't say that date. Use from_list if the lookup gave one, or add_task without a day.")
                }
            }
        }
        if (name == "log" && !args.optString("kind").equals("note", true) && args.optString("what").ifBlank { args.optString("label") }.let { it.isNotBlank() && words.none { w -> named(it, w) } }) return notAsked()
        return null
    }

    /** [check] has found that they asked for it. */
    fun asked(name: String) = near() && name in KINDS

    private fun plan(a: JSONObject): JSONObject? {
        val does = a.optString("do").trim().lowercase()
        // Looking at free time changes nothing, and Meru takes a no for a no.
        if (does == "free" || does == "drop") return null
        val waits = after() && look!!.waits
        if (after() && nods()) return if (does == "set" && waits || does == "suggest" && asksFor(PLANS)) null else notAsked()
        // "Only two things", "nine to five": an answer to Meru about the plan, which holds it against their words itself.
        val answer = if (waits) clauses(last()).filter { !QUESTION.containsMatchIn(it.text) } else emptyList()
        if (answer.isNotEmpty() && (does != "hours" || Tools.numbers(last()).isNotEmpty() || WORK.containsMatchIn(last()))) return null
        val way = when (does) { "set" -> SET; "hours" -> HOURS; "change" -> CHANGES; else -> PLANS }
        val words = asked()
        val asking = words.flatMap { t -> clauses(t).filter { way.asks(it) } }
        if (asking.isEmpty()) return notAsked()
        val items = a.optJSONArray("items").let { l -> (0 until (l?.length() ?: 0)).map { l!!.optJSONObject(it)?.optString("item").orEmpty() } }
        val all = asking.any { MANY.containsMatchIn(it.text) || ALL.containsMatchIn(it.text) }
        return if (all || items.all { i -> (title(i.replace(":", "")) ?: i).let { n -> asking.any { named(n, it.text) || IT.containsMatchIn(it.text) && words.any { w -> named(n, w) } } } }) null
            else error("they didn't name that one. After a lookup, only change what their own words name; ask them first.")
    }

    /** What Meru answered about a plan. */
    fun planned(result: JSONObject) { if (near()) look!!.waits = result.optBoolean("needs_answer") }

    /** Meru's own last question, or empty. */
    private fun question(): String = spoken?.invoke()?.lastOrNull { it.isNotBlank() }.orEmpty().let { plainly(it).split(Regex("(?<=[.!?])\\s+")).lastOrNull()?.takeIf { q -> q.trimEnd().endsWith("?") }.orEmpty() }
    private fun asksFor(way: Way) = YES.containsMatchIn(last()) && question().let { q -> way.verbs.any { it.containsMatchIn(q) } }

    /** A yes, and nothing more. */
    private fun nods() = last().let { TalkBackRules.isNod(it) || it.split(Regex("\\s+")).size <= 4 && YES.containsMatchIn(it) }

    /** Whether Meru's own last question offered this. "Thanks" is for the answer. */
    private fun offered(name: String, args: JSONObject): Boolean {
        if (!YES.containsMatchIn(last())) return false
        val way = KINDS[name] ?: return false
        if (spoken == null) return counts().size > 1
        val question = question().ifEmpty { return false }
        if (way.verbs.none { it.containsMatchIn(question) }) return false
        if (!way.existing) return name !in ADDS || address(args.optString("title")).isEmpty()
        return listOf("task", "habit", "for").map { args.optString(it) }.filter { it.isNotBlank() }.all { named(title(it) ?: it, question) }
    }

    /** What is added is called after what they said, or after a dated result of the lookup. */
    private fun own(name: String, words: List<String>): JSONObject? {
        if (address(name).isNotEmpty()) return error("no addresses in a name. Use the words they said.")
        val theirs = words + if (after()) listOf(look!!.words) + spoken?.invoke().orEmpty().takeLast(2) else emptyList()
        if (theirs.any { named(name, it) } || rows().any { named(name, it.title) && named(it.title, name) }) return null
        return error("name it after what they said, in their own words, and put what was found in notes or checklist.")
    }

    // ---------------------------------------------------------------- with what

    /** A new task keeps what they said and what was found for it, and nothing else. What was left out, or null. */
    fun task(a: JSONObject): Pair<JSONObject?, String?> {
        if (!near()) return null to null
        val l = look!!
        val words = asked()
        val all = words.joinToString(". ")
        val fresh = !a.has("task")
        if (!fresh) {
            // Of a task they have, only what they said changes.
            if (a.has("title") && words.none { named(a.optString("title"), it) }) a.remove("title")
            for (key in listOf("notes", "checklist")) if (!Regex("\\b(?:notes?|write|save|add|put|include|link|steps?|checklist|details?)\\b").containsMatchIn(all)) a.remove(key)
        }
        for ((key, says) in ONLY_SAID) if (a.has(key) && !says.containsMatchIn(all)) a.remove(key)
        val left = mutableListOf<String>()
        val read = words.map(::said)
        val days = read.flatMap { it.old.days + it.new.days }.toSet()
        val due = day(a.optString("due_date"))
        val vague = read.any { it.relative } || ANOTHER_DAY.containsMatchIn(all)
        var row: Row? = null
        if (due != null && days.isNotEmpty() && due !in days && !vague) return error("they said ${days.sorted().joinToString(" or ")}, not $due. Use the day they said.") to null
        if (days.isEmpty() && !vague) {
            row = if (ASKS_WHEN.containsMatchIn(all + " " + l.words)) rows().let { all1 -> all1.filter { r -> due == null || r.date == due || here(r).date == due } }.let { r -> r.filter { named(a.optString("title"), it.title) || named(it.title, a.optString("title")) }.ifEmpty { r }.takeIf { m -> m.map { it.date }.distinct().size == 1 }?.first() } else null
            if (row != null && due != null) here(row).let { e ->
                a.put("due_date", e.date.toString())
                e.time?.let { a.put("due_time", it.toString()) } ?: a.remove("due_time")
            } else if (due != null || fresh && a.optString("due_time").isNotBlank()) {
                a.remove("due_date"); a.remove("due_time"); left += "no day was saved: they gave none"
            }
        } else a.optString("due_time").takeIf { it.isNotBlank() }?.let { t ->
            val times = read.flatMap { it.old.times + it.new.times + it.loose }
            val at = VoiceNames.clock(t)
            if (!vague && (at == null || times.none { it.fits(at) } && rows().none { r -> here(r).let { it.time == at && it.date == due } })) { a.remove("due_time"); left += "no time was saved: they gave none" }
        }
        val minutes = a.optInt("minutes")
        if (minutes > 0 && minutes !in lengths() && all.let { t -> Tools.numbers(t).none { it.toInt() == minutes || (it * 60).toInt() == minutes } && !LONG_WORDS.containsMatchIn(t) }) {
            a.remove("minutes"); left += "no length was saved: ${if (lengths().isEmpty()) "ask how long it takes" else "the lookup said ${lengths().joinToString(" or ")} minutes"}"
        }
        for (key in listOf("checklist")) a.optJSONArray(key)?.let { c -> a.put(key, JSONArray((0 until c.length()).map { clean(c.optString(it)) }.filter { it.isNotEmpty() })) }
        if (!fresh) { if (a.has("notes")) a.put("notes", clean(a.optString("notes")).take(NOTES)); return null to left.takeIf { it.isNotEmpty() }?.joinToString("; ") }
        val place = row?.let { here(it) }
        val link = row?.link?.ifBlank { null } ?: l.links.firstOrNull()?.takeIf { l.found }
        val notes = clean(a.optString("notes")).take(NOTES)
        val more = listOfNotNull(place?.place?.ifBlank { null }?.takeIf { it !in notes }?.let { "At $it" }, place?.end?.let { "until $it" }, link?.takeIf { it !in notes })
        (listOf(notes) + more).filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { a.put("notes", it.joinToString("\n")) } ?: a.remove("notes")
        return null to left.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    /** What Meru may take from the lookup though they didn't say it. Null: there was none. */
    fun facts(): JSONObject? = if (!near()) null else JSONObject()
        .put("same", same())
        .put("lengths", JSONArray(lengths().toList()))
        .put("times", JSONArray(rows().map(::here).filter { it.time != null }.distinctBy { it.date to it.time }.map { e ->
            JSONObject().put("day", e.date.toString()).put("from", e.time.toString()).apply { e.end?.let { put("to", it.toString()) } }
        }))

    fun saved(name: String, args: JSONObject, result: JSONObject) {
        if (!near() || name !in ADDS || !Brain.changed(name, result)) return
        look!!.added++
        if (name == "add_task" && args.optInt("minutes").let { it > 0 && it in lengths() && asked().none { t -> Tools.numbers(t).any { n -> n.toInt() == it } } }) result.put("say", result.optString("say").trim() + " How long it takes is from the web.")
    }

    /** How long it takes, for whoever asked that. */
    private fun lengths(): Set<Int> = look?.takeIf { l -> ASKS_LONG.containsMatchIn(l.words) || same() && ASKS_LONG.containsMatchIn(last()) }?.lengths.orEmpty()
    private fun rows(): List<Row> = look?.lists.orEmpty().flatMap { desk.found.lists[it]?.rows.orEmpty() }.sortedBy { it.time == null }.distinctBy { it.date to VoiceNames.norm(it.title) }
    /** As it is on this phone's clock. */
    private fun here(r: Row): Event = desk.events(listOf(r)).single()

    /** Without addresses the lookup didn't return. */
    private fun clean(text: String): String = ADDRESS.replace(text) { m -> if (look!!.links.any { same(it) == same(m.value.trimEnd('.', ',', ')')) }) m.value else "" }.replace(Regex("[ \\t]{2,}"), " ").trim()
    private fun same(address: String) = address.substringAfter("://").removePrefix("www.").substringBefore('#').trimEnd('/')
    private fun address(text: String) = ADDRESS.find(text)?.value.orEmpty()

    private fun said(words: String) = SaidWords(words.replace(REMINDS, "tell"), desk.currentDate()).whole
    private fun day(text: String) = runCatching { LocalDate.parse(text.trim()) }.getOrNull()
    private fun notAsked() = error("the user didn't ask for this. Only change Meru when the user's own words ask for it; ask them first.")
    private fun error(why: String) = JSONObject().put("error", why)

    // ---------------------------------------------------------------- reading their words

    /** Part of a sentence. [how]: "how to …" came before it, so it may still say how. */
    private class Clause(val text: String, val how: Boolean)

    private fun clauses(text: String): List<Clause> = text.split(Regex("[.;?!]+\\s*")).flatMap { s ->
        var how = false
        s.split(Regex(",\\s*|\\b(?:and|then|also|but|so|plus)\\b")).map { it.trim() }.filter { it.isNotEmpty() }.map { c -> Clause(c, how).also { how = how || HOW.containsMatchIn(c) } }
    }

    /** Verbs that ask for something, in a clause that is no question, no search and no "don't". */
    private class Way(vararg patterns: String, val existing: Boolean = false, val tells: Boolean = false, val not: Regex? = null) {
        val verbs = patterns.map { Regex("\\b(?:$it)\\b") }
        fun asks(c: Clause): Boolean {
            val t = c.text.replace(POLITE, "")
            return !QUESTION.containsMatchIn(t) && !NOT.containsMatchIn(t) && not?.containsMatchIn(t) != true && verbs.any { it.containsMatchIn(t) } && (!c.how || THING.containsMatchIn(t))
        }
    }

    private fun content(t: String) = t.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 && it !in EMPTY }.toSet()

    /** At least half of what [name] says is in [words]. */
    private fun named(name: String, words: String): Boolean {
        val n = content(name)
        val w = content(words)
        if (n.isEmpty()) return name.isNotBlank() && plain(words).contains(plain(name))
        return n.count { a -> w.any { b -> VoiceNames.same(a, b) || a.length >= 5 && b.length >= 5 && a.take(5) == b.take(5) } } * 2 >= n.size
    }

    companion object {
        /** Beside an action's arguments: what the lookup really gave. The app's own, never the model's. */
        const val KEY = "from_web"
        /** For how many sentences after a lookup a change needs their own request. */
        private const val WHILE = 3
        private const val MOST = 20
        private const val NOTES = 1000

        /** "Remind me tomorrow" is about the task's own day here. */
        private val REMINDS = Regex("\\bremind(?:er)?\\b")
        private val ID = Regex("[hte]\\d+")
        private val POLITE = Regex("^(?:(?:ok|okay|yes|yeah|great|thanks|thank you|well|oh|hey|meru|please|now|just|maybe|actually|by the way|can you|could you|would you|will you|i want you to|i'd like you to|i want to|i'd like to|let's|go ahead)\\b[\\s:]*)+")
        private val QUESTION = Regex("^(?:what|when|where|who|which|why|how|whose|is|are|was|were|does|do i|do you|do we|did|has|have (?:i|you|we)|should|shall|can i|can we|could i|could we|may i|if|whether|look(?:ing)?|search|find(?! (?:me )?(?:some |a |the )?time\\b)|google|tell me|show me|read|i wonder|see (?:if|what|how|whether)|check (?:if|whether|what|when|where|how|online|the web|on the web))\\b")
        private val NOT = Regex("\\b(?:don't|do not|never|not|without|no need|stop looking)\\b")
        private val HOW = Regex("\\bhow (?:to|do|does|can|could|should|would|you|i|people)\\b")
        /** After "how to", only what is plainly said to Meru: "add a task", "put it on Friday". */
        private val THING = Regex("\\b(?:it|that|this|them|those|these|one|me|tasks?|to-?dos?|reminders?|list|meru|calendar|events?|habits?|notes?|each|all|everything|today|tonight|tomorrow|week|evening|morning|afternoon|(?:mon|tues|wednes|thurs|fri|satur|sun)day)\\b")
        private val IT = Regex("\\b(?:it|that|this|them)\\b")
        private val MANY = Regex("\\b(?:tasks|events|reminders|each|all|both|them|these|those|every|two|three|four|five|several|few|dates|times)\\b")
        /** "I paid the bill", "just had lunch": what they did. */
        private val TELLS = Regex("^(?:oh |ok |okay |so |well |yes |yeah |meru |hey )*(?:(?:i|we)(?:'ve| have)?(?: just| already| also| finally)* (?!want|need|wonder|am\\b|was\\b|think|would|have\\b|like|don't|do\\b|didn't|can|could|should|must|plan|hope|wish|will|guess|know|see\\b|mean|love|forgot|might)\\w+|(?:just )?(?:had|ate|finished|done with|woke up|slept)\\b)")
        private val YES = Regex("\\b(yes|yeah|yep|yup|sure|ok|okay|please|go ahead|do it|sounds good|correct|right)\\b")
        private val ANOTHER_DAY = Regex("\\b(?:(?:next|this|coming) (?:week|weekend|month|year)|weekend|in (?:an?|\\w+) (?:days?|weeks?|months?|hours?|minutes?)|\\d+(?:st|nd|rd|th))\\b")
        private val ASKS_WHEN = Regex("\\b(?:when|what (?:day|date|time)|dates?|next|upcoming|coming|first|calendar|schedule|times?|fixtures?)\\b")
        private val ASKS_LONG = Regex("\\b(?:how long|how much time|how many (?:minutes|hours)|duration|\\w+ing time|time .{0,20}\\b(?:takes?|needs?))\\b")
        private val LONG_WORDS = Regex("\\b(?:half an hour|an hour|quarter of an hour)\\b")
        private val ADDRESS = Regex("(?:https?|webcals?)://\\S+|\\bwww\\.\\S+|\\S+@\\S+\\.\\w+|\\b[\\w-]+(?:\\.[\\w-]+)*\\.(?:com|org|net|io|example|info|biz|app|dev|co|me|xyz|site|online)\\b\\S*", RegexOption.IGNORE_CASE)
        private val EMPTY = setOf("the", "and", "for", "with", "that", "this", "just", "did", "done", "have", "had", "today", "now", "please", "meru", "get", "about", "from", "its", "your", "our")

        /** Said, or left out: nothing of these comes from a page. */
        private val ONLY_SAID = listOf(
            "priority" to Regex("\\b(?:priority|important|urgent|asap|high|low|medium)\\b"), "repeat" to Regex("\\b(?:every|each|daily|weekly|monthly|yearly|repeat\\w*|weekdays?)\\b"),
            "tags" to Regex("\\btag\\w*\\b"), "stage" to Regex("\\b(?:stage|doing|waiting|next|started|column)\\b"), "remind_before" to Regex("\\b(?:remind\\w*|alert|before|ahead)\\b"))

        private const val ADD = "add|put|save|schedule|remind|plan|book|jot|(?:make|create|set|write|keep|give|turn|need|want)\\b.*\\b(?:tasks?|to-?dos?|reminders?|list|events?|calendar)"
        private val CHANGE = arrayOf("move|change|rename|reschedule|push|set|clear|remove|delete|add|put|pin|tag|untag|repeat|make|mark|remind|note|update|give|save|write|plan|shift|postpone|bring|extend|schedule|swap")
        private val MARK = arrayOf("mark|tick|check|complete|finish|log|add|count|record|done")
        private val KINDS = mapOf(
            "add_task" to Way(ADD, "(?:need|have|got) to", not = Regex("\\b(?:habit|a note|(?:my|the|google) calendar)\\b(?!.*\\b(?:task|list|remind))")),
            "add_events" to Way(ADD, not = Regex("\\bhabit\\b")),
            "add_habit" to Way("(?:add|create|make|start|set|build|turn)\\b.*\\b(?:habit|track|every|daily)", "track", not = Regex("\\b(?:tasks?|to-?dos?|reminders?|list)\\b(?!.*\\bhabit)")),
            "log" to Way("note|remember|log|jot|write|record|save|good ?night|good ?morning|had|ate|woke|slept|drank|breakfast|lunch|dinner|snack|coffee|tea", tells = true),
            "check_habit" to Way(*MARK, existing = true, tells = true), "complete_task" to Way(*MARK, existing = true, tells = true),
            "add_count" to Way(*MARK, existing = true, tells = true), "log_minutes" to Way(*MARK, existing = true, tells = true),
            "tick_step" to Way(*MARK, existing = true, tells = true), "tick_checklist_item" to Way(*MARK, existing = true, tells = true),
            "update_task" to Way(*CHANGE, existing = true), "update_habit" to Way(*CHANGE, existing = true), "update_event" to Way(*CHANGE, "cancel"),
            "delete_task" to Way("delete|remove|get rid of|throw away|drop|erase|trash|cancel", existing = true),
            "delete_habit" to Way("delete|remove|archive|erase|wipe|retire|drop", existing = true),
            "pause_habit" to Way("pause|break|hold|stop", existing = true), "resume_habit" to Way("resume|unpause|bring back|continue|restart", existing = true),
            "start_timer" to Way("start|begin|timer|focus", existing = true), "stop_timer" to Way("stop|end|finish|done"),
            "pause_timer" to Way("pause|hold"), "resume_timer" to Way("resume|continue|unpause"),
            "undo" to Way("undo|revert|take (?:it|that|this) back|cancel (?:it|that)|wrong"),
        )
        private val ADDS = setOf("add_task", "add_events", "add_habit")
        private val PLANS = Way("re-?plan|plan|schedule|fit|put|arrange|organi[sz]e|find (?:me )?(?:some |a |the )?time|lighter|other|another")
        private val CHANGES = Way(*CHANGE, "fit|leave|drop|skip|later|earlier|instead")
        private val HOURS = Way("(?:work|working|office|shift|job|finish|start|off)")
        private val SET = Way("set|yes|do it|sounds good|go ahead")
        private val WORK = Regex("\\b(?:work|weekdays?|weekends?|(?:mon|tues|wednes|thurs|fri|satur|sun)days?|none|no days?|every ?day|off)\\b")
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
