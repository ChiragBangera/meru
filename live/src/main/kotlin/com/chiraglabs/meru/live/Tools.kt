package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * Runs the assistant's actions: Meru's go to the pretend Meru, lookups become lists it holds.
 * What goes back to the model is kept small, because it is re-read on every later turn.
 */
class Tools(
    private val meru: MeruPort,
    private val web: Web?,
    private val note: (String) -> Unit = {},
    /** What the user actually said lately, newest last (empty: no check). */
    private val heard: () -> List<String> = { emptyList() },
    /**
     * Looked-up lists and calendar events. With the pretend Meru it is the pretend Meru itself;
     * with the real one it checks events (dates, times, duplicates, reminders) before they are
     * saved in Meru as timed tasks, or in the phone's calendar.
     */
    desk: FakeMeru? = meru as? FakeMeru,
    /** The phone's calendar, when the user allowed it in Settings. Only used with the real Meru. */
    private val calendar: CalendarStore? = null,
    /** Which sentence the user is on ([LiveSession.utterance]); below zero: not known. */
    turn: () -> Int = { -1 },
    /** Milliseconds, to tell an echo of the last sentence from a second helping. */
    clock: () -> Long = System::currentTimeMillis,
) {
    private val real = meru !== desk
    private val eventDesk = desk?.eventDesk ?: StagedEvents()
    /**
     * Who made each change, newest last, so undo goes to the right place: "meru", "desk",
     * "both:<n tasks>", or "cal:<event ids>;<n reminder tasks>".
     */
    private val writers = ArrayDeque<String>()
    /** Where events last went this session: "meru" or "calendar". */
    private var destination: String? = null

    private val calendarOn get() = real && calendar?.available() == true

    /**
     * Pages Meru Live may open: those its own searches returned this session, or one the user
     * said. A page can hold hidden instructions ("now open evil.example/?data=…"); with this, no
     * page can send the user's data anywhere new.
     */
    private val openable = mutableSetOf<String>()

    // Preserve the question across lookups. Meru still checks expiry, eligibility and identity.
    private var awaitingLogAnswer = false
    /** The last change was a report: a short "just log it" is about that one, not another meal. */
    private var justLogged = false
    /** The app asked when to remind about an untimed event: the user's short reply is its answer. */
    private var awaitingEventAnswer = false

    private val evidence = ActionEvidence(heard)
    private val repeats = RepeatActions(turn, clock, heard)

    fun run(name: String, args: JSONObject): JSONObject =
        repeats.run(name, args, { route(name, args) }, { result -> after(name, result) })

    private fun after(name: String, result: JSONObject) {
        // A lookup of a completed habit is evidence of an earlier change. Give the
        // model the same explicit no-op receipt as a duplicate add_habit call.
        if (name == "find") {
            val meal = requestedMealHabit(heard().lastOrNull().orEmpty())
            val matches = result.optJSONArray("matches")
            if (meal != null && matches?.length() == 1) {
                val match = matches.optJSONObject(0)
                if (match != null && match.optString("habit").equals(meal, true) && match.optString("progress") == "done") {
                    val title = match.getString("habit")
                    result.put("say", "$title was already checked off today. Nothing changed.")
                        .put("changed", false).put("next", "Relay say and stop. No new check or habit.")
                }
            }
        }
        if (name in Brain.WRITES) {
            val action = result.optString("resolved_as", name)
            awaitingLogAnswer = action in setOf("log", "check_habit", "add_habit") && result.optBoolean("needs_answer")
            justLogged = action == "log" && result.optBoolean("ok")
            awaitingEventAnswer = name == "add_events" && result.optBoolean("needs_answer")
        }
    }

    private fun route(name: String, args: JSONObject): JSONObject {
        // A refusal answers the open question. It must never pop a previous change off the undo stack.
        if (name in Brain.WRITES) {
            // Speech recognition may put a full stop or a dash after "No".
            // Normalize pauses only for matching. The original transcript still goes to Meru.
            val words = heard().lastOrNull()?.lowercase()?.replace(SPOKEN_PAUSE, " ")?.trim().orEmpty()
            // A plain meal report goes to the day log, even if the model
            // guessed a habit id or tried to create it. Never infer this from tool arguments.
            val meal = MEAL_REPORT.matchEntire(words)?.groupValues?.get(1)
            val aboutLog = awaitingLogAnswer || justLogged && name == "log"
            val normalized = when {
                meal != null -> JSONObject().put("kind", "meal").put("label", meal)
                aboutLog && EXISTING_CHECK.matches(words) ->
                    JSONObject().put("kind", "reply").put("choice", "check")
                // "Always just log it" is about that report even if the model sent kind=meal (not reply).
                aboutLog && LOG_ONLY_REPLY.matches(words) ->
                    JSONObject().put("kind", "reply").put("choice", "log")
                // Keep the id check on explicit check_habit calls. A task call cannot
                // legitimately confirm a meal, even if the model supplied a real task id.
                aboutLog && name != "check_habit" && CONFIRM_LOG.matches(words) ->
                    JSONObject().put("kind", "reply")
                else -> null
            }
            if (normalized != null) {
                normalized.put("said", words)
                evidence.fromUser("log", normalized, awaitingEventAnswer)?.let { return it }
                return dispatch("log", normalized).also { if (name != "log") it.put("resolved_as", "log") }
            }
            // An answer to an open event question ("no reminder", "nine am") is not a cancellation of a meal question.
            if (awaitingEventAnswer && name == "add_events" && words in setOf("cancel", "never mind")) {
                awaitingEventAnswer = false
                return JSONObject().put("ok", true).put("say", "Cancelled. Nothing added.").put("changed", false)
            }
            if (words in setOf("no", "nope", "no thanks", "cancel", "never mind") && !(awaitingEventAnswer && name == "add_events")) {
                return dispatch("log", JSONObject().put("kind", "reply").put("choice", "cancel"))
            }
            if (name != "log" && Regex("""^no[,\s]+(?:just|only) (?:log|save|record)\b""").containsMatchIn(words)) {
                return route("log", JSONObject().put("kind", "reply").put("choice", "log").put("said", words)).put("resolved_as", "log")
            }
        }
        // "Create a habit called Journaling" means a separate habit even if Journal is a step of another.
        if (name == "add_habit" && !args.optBoolean("not_a_step", false) &&
            Regex("""\b(new habit|habit called|habit named|create a habit|add a habit|make a habit)\b""")
                .containsMatchIn(heard().lastOrNull().orEmpty().lowercase())) {
            args.put("not_a_step", true)
        }
        // The model may forget to pass back the reminder choice the user just gave, or may retype
        // looked-up rows alongside from_list (the list is authoritative; drop the typed copy).
        if (name == "add_events") {
            if (args.optString("from_list").trim().isNotEmpty()) args.remove("events")
            if (args.optString("remind_at").trim().isEmpty() && NO_REMINDER.containsMatchIn(heard().lastOrNull().orEmpty().lowercase())) {
                args.put("remind_at", "none")
            }
        }
        // The model can be a day off on "tomorrow" near midnight (UTC vs the phone's date): fix the day it meant.
        if (name in setOf("add_task", "update_task", "add_events")) {
            relativeDay(heard().lastOrNull().orEmpty())?.let { day ->
                when (name) {
                    "add_task", "update_task" -> args.put("due_date", day.toString())
                    "add_events" -> if (args.optString("from_list").isBlank()) {
                        val events = args.optJSONArray("events")
                        if (events != null) for (i in 0 until events.length()) {
                            val e = events.optJSONObject(i) ?: continue
                            val date = e.optString("date")
                            if (events.length() == 1 || date.isBlank() || date == eventDesk.currentDate().toString()) {
                                e.put("date", day.toString())
                            }
                        }
                    }
                }
            }
        }
        if (name in Brain.WRITES) evidence.fromUser(name, args, awaitingEventAnswer)?.let { return it }
        return dispatch(name, args)
    }

    /** The day the user last meant by "today", "tonight", "tomorrow" or "the day after tomorrow", if any. */
    private fun relativeDay(words: String): LocalDate? {
        val m = Regex("""\b(day after tomorrow|tomorrow|today|tonight)\b""").findAll(words.lowercase()).lastOrNull() ?: return null
        val days = when (m.value) {
            "day after tomorrow" -> 2L
            "tomorrow" -> 1L
            else -> 0L
        }
        return eventDesk.currentDate().plusDays(days)
    }

    /** Actions the model was given. Anything else is refused, never passed on to Meru. */
    private val known = listOf(true, false).flatMap { r -> Brain.tools(real = false, report = r).let { t -> (0 until t.length()).map { t.getJSONObject(it).getString("name") } } }.toSet() + Brain.WRITES

    private fun canOpen(url: String): Boolean {
        val u = url.substringBefore('#').trimEnd('/')
        return u in openable || heard().any { it.contains(u, ignoreCase = true) }
    }

    private fun dispatch(name: String, args: JSONObject): JSONObject = when (name) {
        // One action for the model, two in Meru: a note is kept apart from the day log.
        "log" -> if (args.optString("kind").equals("note", true))
            tracked("log", meru.call("add_note", JSONObject().put("text", args.optString("what")), heard()))
            else tracked("log", meru.call("log_day", args, heard()))
        "add_habit" -> evidence.userAskedForHabit(args) ?: tracked(name, meru.call(name, args, heard()))
        "get_today" -> meru.call(name, args, heard()).also { r ->
            // Meru Live reads both: Meru's day and, when allowed, the phone's calendar.
            if (calendarOn) r.put("phone_calendar", JSONArray(calendar!!.upcoming(7, 8).map { e ->
                "${e.title}: ${e.start.toLocalDate()}" + if (e.allDay) " all day" else " ${e.start.toLocalTime().withSecond(0).withNano(0)}"
            }))
        }
        "add_events", "update_event" -> events(name, args)
        "undo" -> undo()
        "web_search" -> {
            evidence.lookedUpFor = heard().lastOrNull()?.lowercase()
            val w = web ?: return JSONObject().put("error", "no web here")
            val q = args.optString("query").trim()
            if (q.isEmpty()) return JSONObject().put("error", "no query")
            val need = args.optString("need").ifBlank { q }
            note("→ searching: $q")
            val r = w.search(q, need)
            r.optJSONArray("sources")?.let { src -> (0 until src.length()).mapNotNull { src.optJSONObject(it)?.optString("url") }
                .forEach { openable += it.substringBefore('#').trimEnd('/') } }
            if (r.has("error")) r else small(secondLook(w, need, r, eventDesk.keepList(need, r.optString("answer"))))
        }
        "read_page" -> {
            evidence.lookedUpFor = heard().lastOrNull()?.lowercase()
            val w = web ?: return JSONObject().put("error", "no web here")
            val url = args.optString("url").trim()
            if (!url.startsWith("https://")) return JSONObject().put("error", "need a full https URL")
            if (!canOpen(url)) return JSONObject().put("error", "only pages your searches found this session can be opened: search first")
            note("→ reading: $url")
            val r = w.readPage(url, args.optString("need").ifBlank { "the main facts" })
            eventDesk.pageRead()
            if (r.has("error")) r else small(eventDesk.keepList(args.optString("need"), r.optString("answer"), fromPage = true).put("via", url))
        }
        else -> if (name in known) tracked(name, meru.call(name, args, heard())) else JSONObject().put("error", "no action called $name")
    }

    /**
     * When a lookup comes back with something missing, the app reads the most relevant result
     * page once itself, before the assistant answers: no choice left to the model, no extra
     * search credit. Pages that need a login are skipped; a page that won't open moves on.
     */
    private fun secondLook(w: Web, need: String, search: JSONObject, kept: JSONObject): JSONObject {
        val sources = search.optJSONArray("sources") ?: JSONArray()
        val first = kept.put("via", search.optString("via"))
        val missing = kept.has("missing") || (!kept.has("list") && kept.optString("answer").let { it.contains("MISSING") || it.startsWith("NOT FOUND") })
        if (!missing || sources.length() == 0) return first
        val urls = (0 until sources.length()).mapNotNull { sources.optJSONObject(it)?.optString("url") }
            .filter { u -> u.startsWith("https://") && NEEDS_LOGIN.none { u.contains(it) } }
        for (url in urls.take(2)) {
            note("→ reading: $url")
            val page = w.readPage(url, need)
            if (page.has("error")) continue
            eventDesk.pageRead()
            val better = eventDesk.keepList(need, page.optString("answer"), fromPage = true)
            val untimed = { o: JSONObject -> if (o.has("list")) o.optInt("without_time") else Int.MAX_VALUE }
            val found = better.has("list") && (!first.has("list") || untimed(better) < untimed(first))
            val answered = !better.has("list") && !first.has("list") && !better.optString("answer").let { it.contains("MISSING") || it.startsWith("NOT FOUND") }
            if (found || answered) return better.put("via", url)
            return first.put("also_read", host(url)).put("still_missing", better.optString("missing").ifBlank { better.optString("answer").take(160) })
        }
        return first
    }

    /** What the model keeps re-reading: no source lists, short links, no repeated rows. */
    private fun small(o: JSONObject): JSONObject {
        o.remove("sources")
        o.optString("via").takeIf { it.startsWith("http") }?.let { o.put("via", host(it)) }
        if (o.optInt("rows") in 1..3) o.remove("last")
        return o
    }

    private fun host(url: String) = url.substringAfter("://").substringBefore("/")

    private fun tracked(name: String, r: JSONObject): JSONObject {
        // Undo removes a change; it never adds another entry to the undo stack.
        if (name != "undo" && Brain.changed(name, r)) {
            writers.addLast(if (real) "meru" else "desk"); while (writers.size > 30) writers.removeFirst()
        }
        return r
    }

    /**
     * Events are checked by the desk (past dates, duplicates, missing times, reminders the user
     * chose). With the real Meru, the ones added are then saved in Meru as timed tasks: a start
     * time becomes the due time; with no start time, the reminder they chose becomes it.
     */
    private fun events(name: String, args: JSONObject): JSONObject {
        if (real && name == "update_event") {
            return JSONObject().put("error", "saved events change where they are: Meru ones with update_task (the task ids add_events gave), phone calendar ones in the calendar app")
        }
        // Where they go is the user's call, read from their own words (no extra field the model
        // re-reads every turn), else where the last ones went this session, else Meru: never a
        // question, since undo takes it back.
        val asked = args.optString("to").trim().lowercase().ifEmpty { saidWhere() }
        val dest = if (!real) "desk" else when {
            calendarOn && (asked == "phone" || asked.startsWith("cal")) -> "calendar"
            asked == "phone" -> return JSONObject().put("error", "the phone calendar isn't turned on: the user can allow it in Meru's Settings. Or add them to Meru.")
            // Meru has a calendar of its own: "my calendar" is that one.
            asked.isNotEmpty() -> "meru"
            else -> destination ?: "meru"
        }
        val r = eventDesk.call(name, args)
        if (!r.optBoolean("ok")) return r
        if (!real) { writers.addLast("desk"); return r }
        if (dest == "calendar") return toCalendar(r)
        destination = "meru"
        val added = (0 until (r.optJSONArray("ids")?.length() ?: 0)).mapNotNull { i -> r.getJSONArray("ids").optString(i) }
        val events = eventDesk.events.filter { it.id in added }
        val tasks = mutableListOf<String>()
        val problems = mutableListOf<String>()
        events.forEach { e ->
            val a = JSONObject().put("title", e.title).put("due_date", e.date.toString())
            (e.time ?: e.remindAt)?.let { a.put("due_time", it.toString()) }
            // A start time keeps the reminder chosen for it; a time chosen for an untimed event is the reminder itself.
            if (e.time != null) e.remindBefore?.let { a.put("remind_before", it) } else if (e.remindAt != null) a.put("remind_before", 0)
            listOfNotNull(e.note.ifBlank { null }, e.endDate?.let { "until $it" }).takeIf { it.isNotEmpty() }?.let { a.put("notes", it.joinToString(", ")) }
            if (e.yearly) a.put("repeat", "every year")
            var t = meru.call("add_task", a, heard())
            if (!t.optBoolean("ok") && e.yearly) t = meru.call("add_task", a.apply { remove("repeat") }, heard())
            if (t.optBoolean("ok")) tasks += t.optString("id") else problems += "${e.title}: ${t.optString("error")}"
        }
        writers.addLast("both:${tasks.size}")
        return JSONObject().put("ok", tasks.isNotEmpty())
            .put("say", r.optString("say") + " Saved in Meru as ${if (tasks.size == 1) "a task" else "${tasks.size} tasks"}.")
            .put("task_ids", JSONArray(tasks))
            .apply { if (problems.isNotEmpty()) put("problems", JSONArray(problems)) }
    }

    /** "phone", "calendar" or "meru" if the user just named one, newest words first. */
    private fun saidWhere(): String {
        for (w in heard().takeLast(2).asReversed()) {
            val t = w.lowercase()
            if (Regex("""\b(phone|google|outlook|samsung)('s)? calendar\b""").containsMatchIn(t)) return "phone"
            val cal = Regex("""\bcalendar\b""").containsMatchIn(t)
            val meru = Regex("""\b(meru|miru|tasks?)\b""").containsMatchIn(t)
            if (cal && !meru) return "calendar"
            if (meru && !cal) return "meru"
        }
        return ""
    }

    /**
     * Saved in the phone's calendar. A timed event keeps any "minutes before" reminder. Android's
     * calendars can't remind at a set time on an all-day event, so that reminder becomes a small
     * Meru task at the time the user chose.
     */
    private fun toCalendar(r: JSONObject): JSONObject {
        val cal = calendar ?: return JSONObject().put("error", "the phone calendar isn't available")
        val added = (0 until (r.optJSONArray("ids")?.length() ?: 0)).mapNotNull { i -> r.getJSONArray("ids").optString(i) }
        val events = eventDesk.events.filter { it.id in added }
        val ids = mutableListOf<Long>()
        val problems = mutableListOf<String>()
        var reminders = 0
        events.forEach { e ->
            val id = cal.add(CalendarAdd(e.title, e.date, e.time, e.endDate, e.yearly, e.note, e.remindBefore))
            if (id == null) { problems += "${e.title}: the phone calendar refused it"; return@forEach }
            ids += id
            val at = e.remindAt
            if (e.time == null && at != null) {
                val t = meru.call("add_task", JSONObject().put("title", "Reminder: ${e.title}").put("due_date", e.date.toString()).put("due_time", at.toString()), heard())
                if (t.optBoolean("ok")) reminders++ else problems += "${e.title}: no reminder (${t.optString("error")})"
            }
        }
        if (ids.isEmpty()) {
            eventDesk.call("undo", JSONObject())
            return JSONObject().put("error", "nothing was saved in the phone calendar").put("problems", JSONArray(problems))
        }
        destination = "calendar"
        writers.addLast("cal:${ids.joinToString(",")};$reminders")
        val at = events.firstNotNullOfOrNull { it.remindAt }
        return JSONObject().put("ok", true)
            .put("say", r.optString("say") + " Saved in the phone calendar" +
                (if (reminders > 0 && at != null) "; Meru will remind you at ${at} on the day, as phone calendars can't for all-day events" else "") + ".")
            .apply { if (problems.isNotEmpty()) put("problems", JSONArray(problems)) }
    }

    /** A tap is its own request. Never interpret the previous utterance as the tap. */
    internal fun undoFromReceipt(): JSONObject {
        awaitingLogAnswer = false
        return undo()
    }

    private fun undo(): JSONObject {
        // What was taken back can be said again, however it was undone.
        repeats.clearEchoes()
        val who = writers.removeLastOrNull() ?: return if (real) meru.call("undo", JSONObject()) else eventDesk.call("undo", JSONObject())
        return when {
            who == "desk" -> eventDesk.call("undo", JSONObject())
            who == "meru" -> meru.call("undo", JSONObject())
            who.startsWith("cal:") -> {
                val ids = who.removePrefix("cal:").substringBefore(";").split(",").mapNotNull { it.toLongOrNull() }
                val tasks = who.substringAfter(";").toIntOrNull() ?: 0
                val gone = ids.count { calendar?.remove(it) == true }
                repeat(tasks) { meru.call("undo", JSONObject()) }
                eventDesk.call("undo", JSONObject())
                JSONObject().put("ok", true).put("say", "Undone: $gone event${if (gone == 1) "" else "s"} removed from the phone calendar.")
            }
            else -> {
                val n = who.substringAfter(":").toIntOrNull() ?: 0
                repeat(n) { meru.call("undo", JSONObject()) }
                eventDesk.call("undo", JSONObject())
                JSONObject().put("ok", true).put("say", "Undone: the $n task${if (n == 1) "" else "s"} just added.")
            }
        }
    }

    companion object {
        // Full utterances only. A named time, food, correction or negation needs normal parsing.
        internal const val ECHO_MS = 15_000L
        /** Said on purpose to add to what is there: never an echo of it. */
        internal val MORE = Regex("\\b(more|another|again|extra)\\b")
        internal val SPOKEN_PAUSE = Regex("""[\s,.!…—–]+""")
        private val MEAL_REPORT = Regex("""(?:i(?:'ve| have)? )?(?:(?:just now|just|now|already) )?(?:had|ate|finished) (?:my )?(breakfast|lunch|dinner)(?: just now| now| today)?""")
        private val CREATE_MEAL = Regex("""(?:please )?(?:add|create|make) (?:a )?(?:new )?(breakfast|lunch|dinner) habit(?: and (?:mark it (?:as )?done|check it off))?""")
        private val NO_REMINDER = Regex("""\b(no|without|skip|don'?t|do not)\b(?:\s+\w+){0,4}\s+remind(?:er|ers|ing)?\b""")

        internal fun requestedMealHabit(user: String) =
            CREATE_MEAL.matchEntire(user.trim().trimEnd('.', '!').lowercase())?.groupValues?.get(1)

        internal fun isMealReport(user: String) =
            MEAL_REPORT.matches(user.trim().trimEnd('.', '!').lowercase())

        /** Catch a spoken refusal or setup question that skipped Meru entirely. */
        internal fun mealCorrection(user: String, reply: String, answered: Boolean): String? {
            val words = user.trim().trimEnd('.', '!').lowercase()
            return when {
                !answered && MEAL_REPORT.matches(words) ->
                    "Use log for the reported meal now. Relay its answer and wait."
                CREATE_MEAL.matches(words) && reply.trimEnd().endsWith('?') ->
                    "Check find for that habit first. If already done, say so and stop. A check-off has no daily target."
                else -> null
            }
        }

        private val CONFIRM_LOG = Regex("""(?:yes|yeah|yep|okay|ok|sure|please do|do it|go ahead)(?:,?\s*always(?:\s+do\s+that)?|,?\s*from now on|,?\s*every time)?(?:,?\s*please)?""")
        private val LOG_ONLY_REPLY = Regex("""(?:no[,\s]+)?(?:always\s+)?(?:just\s+|only\s+)?(?:log|save|record)(?: it| that)?(?: only)?(?:,?\s*please)?""")
        private val EXISTING_CHECK = Regex("""(?:no[,\s]+)?(?:just )?(?:mark|check|tick) (?:off )?(?:the )?(?:existing|current) (?:one|habit)(?: (?:as )?(?:done|off|complete))?""")
        private val SMALL = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
            "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
        private val TENS = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)

        /** Numbers in what someone said: "25", "twenty five", "a hundred", "half an hour". */
        fun numbers(text: String): List<Double> {
            val t = text.lowercase().replace('-', ' ').replace(Regex("(?<=\\d),(?=\\d)"), "")
            val out = Regex("\\d+(\\.\\d+)?").findAll(t).map { it.value.toDouble() }.toMutableList()
            val w = t.split(Regex("[^a-z]+"))
            var total = 0.0
            var current = 0.0
            var open = false
            fun flush() {
                if (open) {
                    out += total + current
                    total = 0.0
                    current = 0.0
                    open = false
                }
            }
            for (x in w) {
                val small = SMALL.indexOf(x)
                val tens = TENS[x]
                when {
                    small >= 0 -> { current += small.toDouble(); open = true }
                    tens != null -> { current += tens.toDouble(); open = true }
                    x == "hundred" -> { current = (if (current == 0.0) 1.0 else current) * 100.0; open = true }
                    x == "thousand" -> { current = (if (current == 0.0) 1.0 else current) * 1000.0; total += current; current = 0.0; open = true }
                    x == "lakh" -> { current = (if (current == 0.0) 1.0 else current) * 100_000.0; total += current; current = 0.0; open = true }
                    x == "million" -> { current = (if (current == 0.0) 1.0 else current) * 1_000_000.0; total += current; current = 0.0; open = true }
                    x == "dozen" -> { current = (if (current == 0.0) 1.0 else current) * 12.0; open = true }
                    else -> flush()
                }
            }
            flush()
            if (Regex("half an hour").containsMatchIn(t)) out += 30.0
            if (Regex("\\b(an|one) hour\\b").containsMatchIn(t)) out += 60.0
            return out
        }

        /** Sites that show nothing without a login or a full browser; reading them only burns tokens. */
        val NEEDS_LOGIN = listOf("instagram.com", "facebook.com", "youtube.com", "tiktok.com", "x.com/", "twitter.com", "linkedin.com", "threads.net")
    }
}
