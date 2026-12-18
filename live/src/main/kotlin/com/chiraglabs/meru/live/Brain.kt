package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Where lookups go: the real web (WebSearch) or fixed pages for the evals. */
interface Web {
    fun search(query: String, need: String): JSONObject
    fun readPage(url: String, need: String): JSONObject
}

/**
 * The assistant itself: its instructions, its actions, and how they run. One copy, used by
 * the live voice screen and by the evals, so a passing eval means the same thing on the phone.
 *
 * Everything here is re-read on every turn of a session (Gemini Live re-reads its whole context
 * each reply), so it stays short: behaviour only, no examples, no topics, no named sites.
 */
object Brain {
    /** Actions that change Meru. A reply that claims a change with none of these is caught. */
    val WRITES = setOf(
        "check_habit", "add_count", "log_minutes", "tick_step", "add_habit", "update_habit", "start_timer", "stop_timer",
        "add_task", "update_task", "complete_task", "tick_checklist_item", "add_events", "update_event", "undo",
        "log",
    )

    fun changed(name: String, result: JSONObject) = name in WRITES && result.optBoolean("ok") &&
        result.optBoolean("changed", true) && !result.optString("say").contains("nothing changed", true)

    fun instructions(language: String, now: LocalDateTime, zone: ZoneId, meru: MeruPort): String = """
        You're Meru, a habit and task assistant.${if (meru is FakeMeru) " Treat pretend data as real." else ""}
        Reply only in $language. If unclear, incomplete or another language, ask for clarification in $language.
        Be warm and brief. Never read ids. Wait through pauses. Ask one question at a time.

        - Use ids below. Look up only as needed. Pass users' own words as said.
        - Relay say. Claim changes only after a saved result. No promises. Follow errors and needs_answer, then WAIT.
        - Use log for meals even with habits. Never guess food or meal. Use log kind reply for answers, never complete_task.
          Keep stated times and food. Remember only explicit choices. Use correct for edits, convert for logs to habits.
        - A bare no cancels. Use undo to reverse a change. For “always do that” use log kind reply.
        - Act on requests. Ask before your ideas. Never substitute. Before adding habits use find. No targets for checks.
        - Start/stop: start_timer/stop_timer (logs itself). Amount: add_count or log_minutes. Done: check_habit or tick_step.
          Reminders are tasks, not calendar events. Reminder time isn't start time. Ask when to remind for untimed events.
        - History: report measure log for a day's activity, meals for food. State range, use only returned numbers. Resolve times from now below.
        - Search for changing facts, announcing it first. Include month/year and need. Add dated results via add_events,
          from_list and pick. Missing starts after lookup: ask before adding without times.

        Now: ${now.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", Locale.ENGLISH))} ($zone).
        ${meru.brief()}
    """.trimIndent()

    /**
     * The actions. [real]: a session on the user's own Meru, where events are Meru tasks or
     * phone-calendar entries, so there's no event store to change: update_event is left out
     * (it would only ever answer "use update_task"), which keeps every turn smaller.
     */
    fun tools(real: Boolean = false, report: Boolean = true): JSONArray {
        fun fn(name: String, desc: String, props: JSONObject = JSONObject(), required: List<String> = emptyList()) = JSONObject()
            .put("name", name).put("description", desc)
            .put("parameters", JSONObject().put("type", "OBJECT").put("properties", props).put("required", JSONArray(required)))
        fun str(desc: String) = JSONObject().put("type", "STRING").put("description", desc)
        fun num(desc: String) = JSONObject().put("type", "NUMBER").put("description", desc)
        fun bool(desc: String) = JSONObject().put("type", "BOOLEAN").put("description", desc)
        fun strs(desc: String) = JSONObject().put("type", "ARRAY").put("description", desc).put("items", JSONObject().put("type", "STRING"))
        val habit = str("Habit id")
        val task = str("Task id")
        val said = str("The user's own words")
        val off = bool("false to undo it")
        val remindAt = str("Untimed event: HH:MM on the day, or none, as the user chose")
        val remindBefore = num("Minutes before; 0 = at the time")
        return JSONArray()
            .put(fn("get_today", "Full detail of today."))
            .apply {
                // Meru's report engine answers any question about the past; an older Meru only has get_stats.
                if (report) put(fn("report", "The user's history, worked out by Meru.", JSONObject()
                    .put("about", str("Id, tag, habits, tasks or everything"))
                    .put("measure", str("times, amount, consistency, streak, days, log, tasks_done, sessions, plan, sleep, meals or notes"))
                    .put("range", str("today, yesterday, this_week, last_week, last_7_days, this_month, last_month, last_30_days, this_year or all_time"))
                    .put("by", str("weekday")).put("compare", bool("and the range before")).put("notes", bool("only if asked")),
                    listOf("measure", "range")))
                else put(fn("get_stats", "How habits went, as Meru's Effort page shows it.", JSONObject().put("span", str("week, month or year")).put("habit", str("Habit id, for one"))))
            }
            .put(fn("find", "Find by words.", JSONObject().put("query", str("Words")), listOf("query")))
            .put(fn("check_habit", "Habit done today.", JSONObject().put("habit", habit).put("said", said).put("done", off).put("at", str("HH:MM")), listOf("habit", "said")))
            .put(fn("add_count", "Add to a count habit; negative corrects.", JSONObject().put("habit", habit).put("said", said).put("amount", num("How many")), listOf("habit", "said", "amount")))
            .put(fn("log_minutes", "Log minutes done.", JSONObject().put("habit", habit).put("said", said).put("minutes", num("Minutes")), listOf("habit", "said", "minutes")))
            .put(fn("tick_step", "Tick a habit's step.", JSONObject().put("habit", habit).put("said", said).put("step", str("Number or words")).put("done", off), listOf("habit", "said", "step")))
            .put(
                fn(
                    "add_habit", "Only if find has no match. Checks need no target.",
                    JSONObject().put("title", str("Name")).put("kind", str("check, count or minutes")).put("target", num("Counts or minutes only"))
                        .put("unit", str("What a count counts")).put("how_often", str("In words; default every day"))
                        .put("steps", strs("Optional steps")).put("done_today", num("Already done today"))
                        .put("not_a_step", bool("Only if the user wants it apart from a step of that name")),
                    listOf("title", "kind"),
                ),
            )
            .put(
                fn(
                    "update_habit", "Change a habit.",
                    JSONObject().put("habit", habit).put("title", str("New name")).put("target", num("Daily target"))
                        .put("unit", str("Unit")).put("how_often", str("In words")).put("add_steps", strs("Steps")),
                    listOf("habit"),
                ),
            )
            .put(fn("start_timer", "Start the focus timer.", JSONObject().put("for", str("Habit or task id")).put("said", said).put("minutes", num("Planned minutes, if said")), listOf("for", "said")))
            .put(fn("stop_timer", "Stop the timer; it logs the time itself.", JSONObject().put("minutes", num("Only if they say how long"))))
            .put(
                fn(
                    "add_task", "New task.",
                    JSONObject().put("title", str("Short title")).put("due_date", str("YYYY-MM-DD")).put("due_time", str("HH:MM"))
                        .put("priority", str("high, medium or low")).put("checklist", strs("Items inside it"))
                        .put("repeat", str("In words")).put("notes", str("Note")).put("remind_before", remindBefore),
                    listOf("title"),
                ),
            )
            .put(
                fn(
                    "update_task", "Change a task.",
                    JSONObject().put("task", task).put("title", str("Title")).put("due_date", str("YYYY-MM-DD")).put("due_time", str("HH:MM"))
                        .put("priority", str("high, medium or low")).put("stage", str("next, doing, waiting or done"))
                        .put("repeat", str("In words, or none")).put("notes", str("Note")).put("add_checklist", strs("Items"))
                        .put("remind_before", remindBefore),
                    listOf("task"),
                ),
            )
            .put(fn("complete_task", "Task done.", JSONObject().put("task", task).put("said", said), listOf("task", "said")))
            .put(fn("tick_checklist_item", "Tick a checklist item.", JSONObject().put("task", task).put("said", said).put("item", str("Number or words")).put("done", off), listOf("task", "said", "item")))
            .put(
                fn(
                    "add_events", "Add events: from_list for looked-up ones; events only for up to 3 the user told you.",
                    JSONObject()
                        .put("from_list", str("List id"))
                        .put("pick", str("all, first N, or row numbers"))
                        .put("confirmed", bool("true when the user asked for these"))
                        .put("without_times_ok", bool("true only once the user agreed to no start times"))
                        .put("remind_at", remindAt).put("remind_before", remindBefore)
                        .put(
                            "events", JSONObject().put("type", "ARRAY").put(
                                "items", JSONObject().put("type", "OBJECT").put(
                                    "properties", JSONObject()
                                        .put("title", str("Title")).put("date", str("YYYY-MM-DD"))
                                        .put("start_time", str("HH:MM, or leave out")).put("time_zone", str("IANA zone, if not the user's"))
                                        .put("repeat", str("yearly, or leave out")),
                                ).put("required", JSONArray(listOf("title", "date"))),
                            ),
                        ),
                ),
            )
            .apply { if (!real) put(
                fn(
                    "update_event", "Change or remove an event.",
                    JSONObject().put("event", str("Event id")).put("title", str("Title")).put("date", str("YYYY-MM-DD"))
                        .put("start_time", str("HH:MM")).put("time_zone", str("IANA zone, if not the user's"))
                        .put("remind_at", remindAt).put("remind_before", remindBefore).put("delete", bool("true to remove it")),
                    listOf("event"),
                ),
            ) }
            .apply {
                // The day log and notes: only when this Meru keeps them (Meru 0.8 on).
                if (report) {
                    put(fn("log", "Day log. Good night = sleep now. Do not infer meals.", JSONObject()
                        .put("kind", str("sleep, wake, meal, snack, drink, note, reply")).put("label", str("breakfast, lunch or dinner"))
                        .put("choice", str("check, log, create, convert, cancel, correct, ask")).put("which", num("Option number"))
                        .put("what", str("Food, drink or note")).put("at", str("HH:MM")).put("said", said), listOf("kind", "said")))
                }
            }
            .put(fn("undo", "Undo your last change."))
            .put(fn("web_search", "Look something up; dated results return a list id.", JSONObject().put("query", str("What and when")).put("need", str("What the answer must contain")), listOf("query", "need")))
            .put(fn("read_page", "Read one web page.", JSONObject().put("url", str("https URL")).put("need", str("What to pick out")), listOf("url", "need")))
    }
}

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
    private val desk: FakeMeru = (meru as? FakeMeru) ?: FakeMeru(),
    /** The phone's calendar, when the user allowed it in Settings. Only used with the real Meru. */
    private val calendar: CalendarStore? = null,
) {
    private val real = meru !== desk
    /**
     * Who made each change, newest last, so undo goes to the right place: "meru", "desk",
     * "both:<n tasks>", or "cal:<event ids>;<n reminder tasks>".
     */
    private val writers = ArrayDeque<String>()
    /** Where events went this session, once the user said: "meru" or "calendar". */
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

    /** Every action, after the checks that keep changes the user's own. */
    fun run(name: String, args: JSONObject): JSONObject {
        val result = route(name, args)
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
        }
        return result
    }

    private fun route(name: String, args: JSONObject): JSONObject {
        // A refusal answers the open question. It must never pop a previous change off the undo stack.
        if (name in Brain.WRITES) {
            // Speech recognition may put a full stop or a dash after "No".
            // Normalize pauses only for matching. The original transcript still goes to Meru.
            val words = heard().lastOrNull()?.lowercase()?.replace(SPOKEN_PAUSE, " ")?.trim().orEmpty()
            // A plain meal report is a question for the day log, even if the model
            // guessed a habit id or tried to create it. Never infer this from tool arguments.
            val meal = MEAL_REPORT.matchEntire(words)?.groupValues?.get(1)
            val normalized = when {
                meal != null -> JSONObject().put("kind", "meal").put("label", meal)
                awaitingLogAnswer && EXISTING_CHECK.matches(words) ->
                    JSONObject().put("kind", "reply").put("choice", "check")
                // Keep the id check on explicit check_habit calls. A task call cannot
                // legitimately confirm a meal, even if the model supplied a real task id.
                awaitingLogAnswer && name != "check_habit" && CONFIRM_LOG.matches(words) ->
                    JSONObject().put("kind", "reply")
                else -> null
            }
            if (normalized != null) {
                normalized.put("said", words)
                fromUser("log", normalized)?.let { return it }
                return dispatch("log", normalized).also { if (name != "log") it.put("resolved_as", "log") }
            }
            if (words in setOf("no", "nope", "no thanks", "cancel", "never mind")) {
                return dispatch("log", JSONObject().put("kind", "reply").put("choice", "cancel"))
            }
            if (name != "log" && Regex("""^no[,\s]+(?:just|only) (?:log|save|record)\b""").containsMatchIn(words)) {
                return route("log", JSONObject().put("kind", "reply").put("choice", "log").put("said", words)).put("resolved_as", "log")
            }
        }
        if (name in Brain.WRITES) fromUser(name, args)?.let { return it }
        return dispatch(name, args)
    }

    /**
     * A change must trace back to the user: their recent words mention it, or their last words
     * ask for this kind of change, or say yes. Text in a web page is not the user, so an
     * instruction hidden in one can't tick, add, change or undo anything. No words heard (laptop
     * tests): no check.
     */
    private fun fromUser(name: String, a: JSONObject): JSONObject? {
        val words = heard()
        if (words.isEmpty()) return null
        val last = words.last().lowercase()
        val asks = INTENT[name]?.containsMatchIn(last) == true
        // A turn that read the web: page text may be posing as the user, so only their own
        // request for this kind of change counts (security review, 17 Dec 2026).
        if (last == lookedUpFor) return if (asks) null else notAsked
        if (asks) return null
        // "Yes" only as a short answer ("yes", "ok, do it"), not a "please" inside another request.
        if (last.split(Regex("\\s+")).size <= 4 && CONSENT_WORDS.containsMatchIn(last)) return null
        val said = listOf("said", "title", "item", "step", "notes").joinToString(" ") { a.optString(it) } +
            " " + (a.optJSONArray("events")?.toString() ?: "")
        if (overlaps(said, words.joinToString(" "))) return null
        return notAsked
    }

    private val notAsked get() = JSONObject().put("error", "the user didn't ask for this. Only change Meru when the user's own words ask for it; ask them first.")

    /** The user's words when this turn looked something up (web_search, read_page). */
    private var lookedUpFor: String? = null

    /** Actions the model was given. Anything else is refused, never passed on to Meru. */
    private val known = listOf(true, false).flatMap { r -> Brain.tools(real = false, report = r).let { t -> (0 until t.length()).map { t.getJSONObject(it).getString("name") } } }.toSet()

    private fun overlaps(a: String, b: String): Boolean {
        fun ws(t: String) = t.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 && it !in STOP_WORDS }.toSet()
        val bw = ws(b)
        return ws(a).any { w -> bw.any { it == w || (w.length >= 4 && it.length >= 4 && (it.startsWith(w.take(4)) || w.startsWith(it.take(4)))) } }
    }

    private fun canOpen(url: String): Boolean {
        val u = url.substringBefore('#').trimEnd('/')
        return u in openable || heard().any { it.contains(u, ignoreCase = true) }
    }

    private fun dispatch(name: String, args: JSONObject): JSONObject = when (name) {
        // One action for the model, two in Meru: a note is kept apart from the day log.
        "log" -> if (args.optString("kind").equals("note", true))
            tracked("log", meru.call("add_note", JSONObject().put("text", args.optString("what")), heard()))
            else tracked("log", meru.call("log_day", args, heard()))
        "add_habit" -> userAskedForHabit(args) ?: tracked(name, meru.call(name, args, heard()))
        "get_today" -> meru.call(name, args, heard()).also { r ->
            // Meru Live reads both: Meru's day and, when allowed, the phone's calendar.
            if (calendarOn) r.put("phone_calendar", JSONArray(calendar!!.upcoming(7, 8).map { e ->
                "${e.title}: ${e.start.toLocalDate()}" + if (e.allDay) " all day" else " ${e.start.toLocalTime().withSecond(0).withNano(0)}"
            }))
        }
        "add_events", "update_event" -> events(name, args)
        "undo" -> undo()
        "web_search" -> {
            lookedUpFor = heard().lastOrNull()?.lowercase()
            val w = web ?: return JSONObject().put("error", "no web here")
            val q = args.optString("query").trim()
            if (q.isEmpty()) return JSONObject().put("error", "no query")
            val need = args.optString("need").ifBlank { q }
            note("→ searching: $q")
            val r = w.search(q, need)
            r.optJSONArray("sources")?.let { src -> (0 until src.length()).mapNotNull { src.optJSONObject(it)?.optString("url") }
                .forEach { openable += it.substringBefore('#').trimEnd('/') } }
            if (r.has("error")) r else small(secondLook(w, need, r, desk.keepList(need, r.optString("answer"))))
        }
        "read_page" -> {
            lookedUpFor = heard().lastOrNull()?.lowercase()
            val w = web ?: return JSONObject().put("error", "no web here")
            val url = args.optString("url").trim()
            if (!url.startsWith("https://")) return JSONObject().put("error", "need a full https URL")
            if (!canOpen(url)) return JSONObject().put("error", "only pages your searches found this session can be opened: search first")
            note("→ reading: $url")
            val r = w.readPage(url, args.optString("need").ifBlank { "the main facts" })
            desk.pageRead()
            if (r.has("error")) r else small(desk.keepList(args.optString("need"), r.optString("answer"), fromPage = true).put("via", url))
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
            desk.pageRead()
            val better = desk.keepList(need, page.optString("answer"), fromPage = true)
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
        if (Brain.changed(name, r)) { writers.addLast(if (real) "meru" else "desk"); while (writers.size > 30) writers.removeFirst() }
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
        // re-reads every turn), else what they chose earlier this session, else ask once when
        // both are on. Without the calendar allowed, Meru.
        val asked = args.optString("to").trim().lowercase().ifEmpty { saidWhere() }
        val dest = if (!real) "desk" else when {
            asked.startsWith("cal") || asked.contains("phone") -> if (calendarOn) "calendar" else
                return JSONObject().put("error", "the phone calendar isn't turned on: the user can allow it in Meru Live's Settings. Or add them to Meru.")
            asked.startsWith("meru") -> "meru"
            destination != null -> destination!!
            calendarOn -> return JSONObject().put("needs_answer", true)
                .put("say", "Ask the user once: Meru (as tasks) or the phone calendar? Then call add_events again.")
            else -> "meru"
        }
        val r = desk.call(name, args)
        if (!r.optBoolean("ok")) return r
        if (!real) { writers.addLast("desk"); return r }
        if (dest == "calendar") return toCalendar(r)
        destination = "meru"
        val added = (0 until (r.optJSONArray("ids")?.length() ?: 0)).mapNotNull { i -> r.getJSONArray("ids").optString(i) }
        val events = desk.snapshot().events.filter { it.id in added }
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

    /** "calendar" or "meru" if the user just named one, newest words first. */
    private fun saidWhere(): String {
        for (w in heard().takeLast(2).asReversed()) {
            val t = w.lowercase()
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
        val events = desk.snapshot().events.filter { it.id in added }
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
            desk.call("undo", JSONObject())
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
        val who = writers.removeLastOrNull() ?: return if (real) meru.call("undo", JSONObject()) else desk.call("undo", JSONObject())
        return when {
            who == "desk" -> desk.call("undo", JSONObject())
            who == "meru" -> meru.call("undo", JSONObject())
            who.startsWith("cal:") -> {
                val ids = who.removePrefix("cal:").substringBefore(";").split(",").mapNotNull { it.toLongOrNull() }
                val tasks = who.substringAfter(";").toIntOrNull() ?: 0
                val gone = ids.count { calendar?.remove(it) == true }
                repeat(tasks) { meru.call("undo", JSONObject()) }
                desk.call("undo", JSONObject())
                JSONObject().put("ok", true).put("say", "Undone: $gone event${if (gone == 1) "" else "s"} removed from the phone calendar.")
            }
            else -> {
                val n = who.substringAfter(":").toIntOrNull() ?: 0
                repeat(n) { meru.call("undo", JSONObject()) }
                desk.call("undo", JSONObject())
                JSONObject().put("ok", true).put("say", "Undone: the $n task${if (n == 1) "" else "s"} just added.")
            }
        }
    }

    /**
     * A new habit only when the user asked for one, with the target they gave. Checked against
     * their own words, not the model's account of them (eval 15 Dec: "I did 15 squats" became a
     * Squats habit with a target of 50 nobody said).
     */
    private fun userAskedForHabit(a: JSONObject): JSONObject? {
        val words = heard()
        if (words.isEmpty()) return null
        if (!CONSENT.containsMatchIn(words.last().lowercase())) {
            return JSONObject().put("error", "the user hasn't asked for a new habit. Ask them first, and for its daily target if it's counted or timed.")
        }
        val kind = a.optString("kind").lowercase()
        if (kind == "count" || kind == "minutes") {
            val target = a.optDouble("target", 0.0)
            val said = words.flatMap { numbers(it) }
            if (target > 0 && target !in said) {
                return JSONObject().put("error", "the user didn't say a daily target of ${FakeMeru.num(target)}. Ask them how many a day.")
            }
            val done = a.optDouble("done_today", 0.0)
            if (done > 0 && done !in said) return JSONObject().put("error", "the user didn't say they did ${FakeMeru.num(done)}. Leave done_today out or ask.")
        }
        return null
    }

    companion object {
        /** Sites that show nothing without a login or a full browser; reading them only burns tokens. */
        /** The user's last words say yes to what Meru Live offered. */
        private val CONSENT_WORDS = Regex("\\b(yes|yeah|yep|yup|sure|ok|okay|please|go ahead|do it|sounds good|correct|right)\\b")
        // Full utterances only. A named time, food, correction or negation needs normal parsing.
        private val SPOKEN_PAUSE = Regex("""[\s,.!…—–]+""")
        private val MEAL_REPORT = Regex("""(?:i(?:'ve| have)? )?(?:(?:just now|just|now|already) )?(?:had|ate|finished) (?:my )?(breakfast|lunch|dinner)(?: just now| now| today)?""")
        private val CREATE_MEAL = Regex("""(?:please )?(?:add|create|make) (?:a )?(?:new )?(breakfast|lunch|dinner) habit(?: and (?:mark it (?:as )?done|check it off))?""")

        internal fun requestedMealHabit(user: String) =
            CREATE_MEAL.matchEntire(user.trim().trimEnd('.', '!').lowercase())?.groupValues?.get(1)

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

        private val CONFIRM_LOG = Regex("""(?:yes|yeah|yep|okay|ok|sure|please do|do it|go ahead)(?:,? please)?""")
        private val EXISTING_CHECK = Regex("""(?:no[,\s]+)?(?:just )?(?:mark|check|tick) (?:off )?(?:the )?(?:existing|current) (?:one|habit)(?: (?:as )?(?:done|off|complete))?""")
        /** The user's last words ask for this kind of change. */
        private val INTENT = mapOf(
            "undo" to Regex("\\b(undo|wrong|remove|delete|cancel|revert|take (it|that) back|not right|didn't|no)\\b"),
            "stop_timer" to Regex("\\b(stop|done|finish|finished|end|pause)\\b"),
            "start_timer" to Regex("\\b(start|starting|begin|timer|focus)\\b"),
            "update_task" to Regex("\\b(move|change|rename|reschedule|push|due|remind|priority|later|earlier|tomorrow|today|stage|doing|waiting|repeat|every)\\b"),
            "update_habit" to Regex("\\b(change|rename|target|goal|every|days?|weekdays?|pause|steps?)\\b"),
            "log" to Regex("\\b(good ?night|good ?morning|sleep|bed|woke|wake|awake|ate|eat|eating|had|having|lunch|breakfast|dinner|snack|drink|drank|coffee|tea|note|remember|write|jot)\\b"),
            "add_events" to Regex("\\b(add|put|save|schedule|calendar|all|first|them|those)\\b"),
            "update_event" to Regex("\\b(move|change|delete|remove|reschedule|remind)\\b"),
        )
        private val STOP_WORDS = setOf("the", "and", "for", "with", "that", "this", "just", "did", "done", "have", "had", "today", "now", "please", "meru")
        private val CONSENT = Regex("\\b(yes|yeah|yep|sure|ok|okay|please|create|make|add|new|start|track|set (it )?up|go ahead|do it|habit)\\b")
        private val SMALL = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
            "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
        private val TENS = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)

        /** Numbers in what someone said: "25", "twenty five", "a hundred", "half an hour". */
        fun numbers(text: String): List<Double> {
            val t = text.lowercase().replace('-', ' ')
            val out = Regex("\\d+(\\.\\d+)?").findAll(t).map { it.value.toDouble() }.toMutableList()
            val w = t.split(Regex("[^a-z]+"))
            w.forEachIndexed { i, x ->
                SMALL.indexOf(x).takeIf { it >= 0 }?.let { if (i == 0 || w[i - 1] !in TENS) out += it.toDouble() }
                TENS[x]?.let { tens -> out += (tens + (SMALL.indexOf(w.getOrNull(i + 1) ?: "").takeIf { it in 1..9 } ?: 0)).toDouble() }
                if (x == "hundred") out += 100.0
                if (x == "dozen") out += 12.0
            }
            if (Regex("half an hour").containsMatchIn(t)) out += 30.0
            if (Regex("\\b(an|one) hour\\b").containsMatchIn(t)) out += 60.0
            return out
        }

        val NEEDS_LOGIN = listOf("instagram.com", "facebook.com", "youtube.com", "tiktok.com", "x.com/", "twitter.com", "linkedin.com", "threads.net")
    }
}

/**
 * "I've added…", "I'll set a reminder…": a statement (not a question) that something was or will
 * be changed. Checked only when nothing was saved since the user spoke. English wording only.
 */
/**
 * Strict: every number and time in a reply must come from what Meru gave this session (its
 * answers, the brief, the date) or from the user's own words. "1:27 PM" is 13:27; "155 minutes"
 * is "2 h 35 min"; "thirty-five" is 35. A number Meru Live worked out itself (an average, a
 * guess) has no source, so it's caught. 0 and 1 are left alone: "one of your habits".
 */
object Numbers {
    private val CLOCK = Regex("""\b(\d{1,2})[:.](\d{2})\s*(a\.?m\.?|p\.?m\.?)?(?![\d])""", RegexOption.IGNORE_CASE)
    private val HOUR = Regex("""\b(\d{1,2})\s*(a\.?m\.?|p\.?m\.?)(?![a-z])""", RegexOption.IGNORE_CASE)
    private val NUMBER = Regex("""(?<![\d.:])\d+(?:\.\d+)?""")
    private val HM = Regex("""\b(\d+)\s*h(?:ours?|rs?)?\s*(?:and\s*)?(\d+)\s*min""", RegexOption.IGNORE_CASE)
    private val UNITS = mapOf("two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
        "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16,
        "seventeen" to 17, "eighteen" to 18, "nineteen" to 19)
    private val TENS = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)
    private val SMALL = listOf("one" to 1) + UNITS.toList()
    private val WORDS = Regex("""\b(twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)(?:[- ](one|two|three|four|five|six|seven|eight|nine))?\b|\b(two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen)\b""", RegexOption.IGNORE_CASE)

    private fun ampm(h: Int, m: Int, suffix: String?): Int? {
        if (h > 23 || m > 59) return null
        val s = suffix?.lowercase()?.replace(".", "")
        val hour = when { s == "pm" && h < 12 -> h + 12; s == "am" && h == 12 -> 0; else -> h }
        return hour * 60 + m
    }

    /** Clock times (minutes of the day) and plain numbers found in [text]. */
    private fun read(text: String): Pair<Set<Int>, Set<Double>> {
        val times = mutableSetOf<Int>()
        var rest = text
        CLOCK.findAll(text).forEach { m -> ampm(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].ifEmpty { null })?.let { times += it } }
        rest = CLOCK.replace(rest, " ")
        HOUR.findAll(rest).forEach { m -> ampm(m.groupValues[1].toInt(), 0, m.groupValues[2])?.let { times += it } }
        rest = HOUR.replace(rest, " ")
        val nums = mutableSetOf<Double>()
        NUMBER.findAll(rest).forEach { nums += it.value.toDouble() }
        WORDS.findAll(rest).forEach { m ->
            val v = if (m.groupValues[1].isNotEmpty()) TENS.getValue(m.groupValues[1].lowercase()) +
                (m.groupValues[2].takeIf { it.isNotEmpty() }?.let { w -> SMALL.first { it.first == w.lowercase() }.second } ?: 0)
            else UNITS.getValue(m.groupValues[3].lowercase())
            nums += v.toDouble()
        }
        return times to nums
    }

    /** The numbers and times in [reply] that nothing in [evidence] backs. Empty: all fine. */
    fun unbacked(reply: String, evidence: String): List<String> {
        val (eTimes, eNums) = read(evidence)
        val backedNums = eNums.toMutableSet()
        // A time backs its parts ("13:27" backs "1", "13" and "27"); a duration backs its minutes.
        eTimes.forEach { t -> backedNums += (t / 60).toDouble(); backedNums += (t % 60).toDouble(); backedNums += ((t / 60 + 11) % 12 + 1).toDouble() }
        HM.findAll(evidence).forEach { m -> backedNums += m.groupValues[1].toDouble() * 60 + m.groupValues[2].toDouble() }
        eNums.toList().forEach { n -> if (n >= 60 && n % 60 == 0.0) backedNums += n / 60 }
        Regex("""\b(\d+)\s*h\b""").findAll(evidence).forEach { backedNums += it.groupValues[1].toDouble() * 60 }
        val (rTimes, rNums) = read(reply)
        val badTimes = rTimes.filter { it !in eTimes }.map { "%02d:%02d".format(it / 60, it % 60) }
        val badNums = rNums.filter { it > 1 && it !in backedNums }.map { if (it % 1 == 0.0) it.toLong().toString() else it.toString() }
        return (badTimes + badNums).distinct()
    }
}

object Claims {
    private val CLAIM = Regex(
        "\\b(i've|i have|i just|i'll|i will|i'm going to|i am going to|has been|have been|is now|are now)\\s+(\\w+\\s+){0,2}?" +
            "(add|log|set|creat|updat|mark|remov|chang|fix|schedul|sav|mov|tick|start|stop|put|delet|made|make|turn|record|book|noted)",
    )
    /** "I've got Sam's birthday down": counts as a claim too. */
    private val DOWN = Regex("\\b(i've|i have) got .{1,40} down\\b")

    private val NOT = Regex("\\b(not|never|no)\\b")

    fun found(reply: String): Boolean = reply.replace('\u2019', '\'').split(Regex("(?<=[.!?])\\s+")).any { sentence ->
        // "I have not added…" is the opposite of a claim.
        !sentence.trim().endsWith("?") && sentence.lowercase().let { s ->
            CLAIM.findAll(s).any { m -> !NOT.containsMatchIn(m.value) } || DOWN.containsMatchIn(s)
        }
    }
}
