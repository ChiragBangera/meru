package com.chiraglabs.meru.live

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Routes one conversation to Meru, and keeps its lookup lists. The pretend Meru and the real
 * one are the same thing here.
 * What goes back to the model is kept small, because it is re-read on every later turn.
 */
class Tools(
    private val meru: MeruPort,
    web: Web?,
    note: (String) -> Unit = {},
    /** What the user actually said lately, newest last. Creation always requires current evidence. */
    private val heard: () -> List<String> = { emptyList() },
    /** A pretend Meru whose clock and looked-up lists are used. Tests and the walkthrough put lists in it. */
    lists: FakeMeru? = meru as? FakeMeru,
    /** Which sentence the user is on ([LiveSession.utterance]); below zero: not known. */
    private val turn: () -> Int = { -1 },
    /** Milliseconds, to tell an echo of the last sentence from a second helping. */
    clock: () -> Long = System::currentTimeMillis,
    /** This sentence and the ones before it that Live's own questions followed ([LiveSession.counts]): all an event may be based on. */
    counts: () -> List<String> = { heard().takeLast(1) },
    /** Whether they can see the card now. A plan they can't see is read out in full. */
    onScreen: () -> Boolean = { true },
    /** What Meru said aloud ([LiveSession.spoken]): a yes to a plan is held against it. Null: not known here. */
    spoken: (() -> List<String>)? = null,
    /** Milliseconds a sentence's lookups may take. */
    patience: Long = WebActions.PATIENCE,
) {
    /** Looked-up lists, and events checked before they are saved. */
    private val desk = lists?.desk ?: EventPreparation(LocalDateTime::now, ZoneId.systemDefault())
    // Preserve the question across lookups. Meru still checks expiry, eligibility and identity.
    private enum class LogQuestion { REPORT, CREATION }
    private var logQuestion: LogQuestion? = null
    /** The last change was a report: a short "just log it" is about that one, not another meal. */
    private var justLogged = false
    /** The app asked about a looked-up list (no start times, or whether to add so many): their short reply is its answer. */
    private var awaitingListAnswer = false

    private val looked = WebEvidence(heard, { if (turn() < 0 && spoken == null) counts().takeLast(1) else counts() }, turn, spoken, meru::title, desk)
    private val evidence = ActionEvidence(heard, looked)
    private val repeats = RepeatActions(turn, clock, heard)
    private val lookups = WebActions(web, note, heard, desk.found, evidence, patience)
    private val history = ActionUndo(meru, repeats)
    private val events = EventActions(meru, desk, heard, counts, turn, history)
    private val plan = PlanActions(meru, heard, history, onScreen, spoken, looked::facts)
    private val follows = FollowActions(meru, desk, lookups, heard, counts, events::asked)
    private val said = counts

    fun run(name: String, args: JSONObject): JSONObject =
        // Only the app says what a lookup gave.
        args.remove(WebEvidence.KEY).let { repeats }.run(name, args, { route(name, args) }, { result -> after(name, result) }).also { giveUp(name, it) }

    /** The sentence, the action and the reason it was refused for, and how often. */
    private var refused: Pair<List<Any>, Int>? = null

    /** The same refusal over and over helps nobody, and each one is paid for. After the third it's time to say so. */
    private fun giveUp(name: String, result: JSONObject) = synchronized(this) {
        val why = result.optString("error").ifEmpty { return@synchronized }
        val now = listOf<Any>(turn(), heard().lastOrNull().orEmpty(), name, why)
        val times = (refused?.takeIf { it.first == now }?.second ?: 0) + 1
        refused = now to times
        if (times >= GIVE_UP) result.put("error", "$why. That is $times times now: don't call it again. Tell them what didn't work, and ask")
    }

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
        // Said here because the model may think a task was all there was to find.
        if (name == "find" && events.calendar) result.put("note", "Their Google Calendar wasn't searched: that is find_events.")
        val action = result.optString("resolved_as", name)
        // After any other answer, "yes" is about that one. The suggestion itself stays with Meru.
        if (action != PlanActions.NAME && !result.has("error")) plan.overtaken()
        // Looking at free time asks nothing and changes nothing: an open question stays open.
        if (name in Brain.WRITES && !(action == PlanActions.NAME && !result.optBoolean("needs_answer") && !Brain.changed(name, result))) {
            if (action !in EventActions.ALL && Brain.changed(name, result)) events.moved()
            logQuestion = when {
                !result.optBoolean("needs_answer") || action !in setOf("log", "check_habit", "add_habit") -> null
                action == "add_habit" || logQuestion == LogQuestion.CREATION ||
                    HabitCreation.mentionsCreation(heard().lastOrNull().orEmpty().lowercase()) -> LogQuestion.CREATION
                else -> LogQuestion.REPORT
            }
            justLogged = action == "log" && result.optBoolean("ok")
            awaitingListAnswer = name == "add_events" && result.optBoolean("needs_answer") && !events.open
        }
    }

    private fun route(name: String, args: JSONObject): JSONObject {
        val counted = RelativeTime.settle(args, desk.current())
        // A refusal answers the open question. It must never pop a previous change off the undo stack.
        if (name in Brain.WRITES) {
            // Speech recognition may put a full stop or a dash after "No".
            // Normalize pauses only for matching. The original transcript still goes to Meru.
            val words = heard().lastOrNull()?.lowercase()?.replace(SPOKEN_PAUSE, " ")?.trim().orEmpty()
            // A plain meal report goes to the day log, even if the model
            // guessed a habit id or tried to create it. Never infer this from tool arguments.
            val meal = MEAL_REPORT.matchEntire(words)?.groupValues?.get(1)
            val aboutLog = logQuestion != null || justLogged && name == "log"
            // "No" to Meru's question about an event is that question's answer, whatever the model called.
            if (events.open && TalkBackRules.isRefusal(words)) return events.refuse().also { if (name !in EventActions.ALL) it.put("resolved_as", EventActions.CHANGE) }
            // The same for a plan that waits for a yes. A bare yes to it can't do anything else.
            if (plan.open && TalkBackRules.isRefusal(words)) return plan.no()
            if (plan.open && TalkBackRules.isNod(words)) return plan.yes()
            // Meru holds a plan against their words itself.
            if (name == PlanActions.NAME) return evidence.fromUser(name, args, awaitingListAnswer) ?: plan.run(args).also(looked::planned)
            val normalized = when {
                meal != null -> JSONObject().put("kind", "meal").put("label", meal).putOpt("date", args.opt("date"))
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
                evidence.fromUser("log", normalized, awaitingListAnswer)?.let { return it }
                return dispatch("log", normalized).also { if (name != "log") it.put("resolved_as", "log") }
            }
            // An answer to an open event question ("no reminder", "nine am") is not a cancellation of a meal question.
            if (awaitingListAnswer && name == "add_events" && words in setOf("cancel", "never mind")) {
                awaitingListAnswer = false
                return JSONObject().put("ok", true).put("say", "Cancelled. Nothing added.").put("changed", false)
            }
            if (words in setOf("no", "nope", "no thanks", "cancel", "never mind") && !(awaitingListAnswer && name == "add_events")) {
                return dispatch("log", JSONObject().put("kind", "reply").put("choice", "cancel"))
            }
            // Without the "no" too: an undo for "just log it" would take the meal away as well.
            if (name != "log" && Regex("""^no[,\s]+(?:just|only) (?:log|save|record)\b""").containsMatchIn(words) ||
                name == "undo" && JUST_LOG_IT.matches(words)) {
                return route("log", JSONObject().put("kind", "reply").put("choice", "log").put("said", words)).put("resolved_as", "log")
            }
            // Rejecting a mistaken add_habit here would leave Meru's original question open.
            if (logQuestion == LogQuestion.CREATION && name == "add_habit" && HabitCreation.refused(words)) {
                return dispatch("log", JSONObject().put("kind", "reply").put("choice", "cancel"))
                    .put("resolved_as", "log")
            }
        }
        // "Create a habit called Journaling" means a separate habit even if Journal is a step of another.
        if (name == "add_habit" && !args.optBoolean("not_a_step", false) &&
            Regex("""\b(new habit|habit called|habit named|create a habit|add a habit|make a habit)\b""")
                .containsMatchIn(heard().lastOrNull(HabitCreation::requested).orEmpty().lowercase())) {
            args.put("not_a_step", true)
        }
        // The model may forget to pass back the reminder choice the user just gave, or may retype
        // looked-up rows alongside from_list (the list is authoritative; drop the typed copy).
        if (name == "add_events") {
            if (args.optString("from_list").trim().isNotEmpty()) args.remove("events")
            if (args.optString("remind_at").trim().isEmpty() && noReminder()) args.put("remind_at", "none")
        }
        if (name in setOf("add_events", "add_task") && events.calendar && !args.has("remind_before") && noReminder()) args.put("remind_before", NO_REMINDER)
        // The model can be a day off on "tomorrow" near midnight (UTC vs the phone's date): fix the day it meant.
        if (!counted && name in setOf("add_task", "update_task", "add_events")) {
            val words = heard().lastOrNull().orEmpty()
            if (name != "add_events") relativeDay(words, args.optString("due_date"))?.let { day ->
                when (name) {
                    "add_task" -> args.put("due_date", day.toString())
                    // "Add socks to tomorrow's packing list" isn't about when it is due.
                    "update_task" -> if (args.has("due_date") || args.has("due_time") || args.keys().asSequence().none { it != "task" && it != "said" }) args.put("due_date", day.toString())
                }
            }
            else if (args.optString("from_list").isBlank()) {
                val events = args.optJSONArray("events")
                if (events != null) for (i in 0 until events.length()) {
                    val e = events.optJSONObject(i) ?: continue
                    val date = e.optString("date")
                    if (events.length() == 1 || date.isBlank() || date == desk.currentDate().toString()) {
                        relativeDay(words, date)?.let { e.put("date", it.toString()) }
                    }
                }
            }
        }
        if (name in Brain.WRITES) evidence.fromUser(name, args, awaitingListAnswer)?.let { return it }
        // They said "calendar" and it made a task of it.
        if (name == "add_task" && events.calendar && Where.notATask(said())) {
            return JSONObject().put("error", "they asked for their calendar, not a task: use add_events with events, its date and start_time.")
        }
        val (wrong, left) = if (name == "add_task" || name == "update_task" || name == "update_habit") looked.fields(name, args, counted) else null to null
        if (wrong != null) return wrong
        looked.facts()?.takeIf { name == "add_task" || name == "update_task" }?.let { args.put(WebEvidence.KEY, it) }
        return dispatch(name, args).also { r ->
            args.remove(WebEvidence.KEY)
            looked.saved(name, args, r)
            if (left != null && r.optBoolean("ok")) r.put("left_out", left)
        }
    }

    private fun noReminder() = SAYS_NO_REMINDER.containsMatchIn(heard().lastOrNull().orEmpty().lowercase())

    /**
     * The day to use instead of [given], when the user said "today", "tonight", "tomorrow" or "the day after
     * tomorrow" (the last one said). Null: [given] stands. It does if the words name it, or name another kind of
     * day as well ("a washer tomorrow, and the photos on Sunday"): then only the model knows which is whose.
     */
    private fun relativeDay(words: String, given: String): LocalDate? {
        val said = words.lowercase()
        val days = Regex("""\b(day after tomorrow|tomorrow|today|tonight)\b""").findAll(said).map { m ->
            desk.currentDate().plusDays(when (m.value) { "day after tomorrow" -> 2L; "tomorrow" -> 1L; else -> 0L })
        }.toList()
        val date = runCatching { LocalDate.parse(given.trim()) }.getOrNull()
        return days.lastOrNull()?.takeUnless { date != null && (date in days || ANOTHER_DAY.containsMatchIn(said)) }
    }

    /** Actions the model was given. Anything else is refused, never passed on to Meru. */
    private val known = listOf(true, false).flatMap { r -> Brain.tools(report = r).let { t -> (0 until t.length()).map { t.getJSONObject(it).getString("name") } } }.toSet() + Brain.WRITES - setOf(ActionCatalogue.SILENT, ActionCatalogue.END)

    private fun dispatch(name: String, args: JSONObject): JSONObject = when (name) {
        // One action for the model, two in Meru: a note is kept apart from the day log.
        "log" -> if (args.optString("kind").equals("note", true))
            history.tracked("log", meru.call("add_note", JSONObject().put("text", args.optString("what")), heard()))
            else history.tracked("log", meru.call("log_day", args, heard()))
        "add_habit" -> evidence.userAskedForHabit(args) ?: history.tracked(name, meru.call(name, args, heard()))
        EventActions.FIND -> {
            evidence.calendarLookedUpFor = heard().lastOrNull()?.lowercase()
            events.find(args)
        }
        EventActions.ADD -> events.add(args)
        EventActions.CHANGE -> events.change(args)
        EventActions.FOLLOW -> follows.follow(args)
        "undo" -> history.undo()
        "web_search" -> lookups.search(args)
        "read_page" -> lookups.read(args)
        else -> if (name in known) history.tracked(name, meru.call(name, args, heard())) else JSONObject().put("error", "no action called $name")
    }

    /** A tap is its own request. Never interpret the previous utterance as the tap. */
    fun undoFromReceipt(): JSONObject {
        logQuestion = null
        return history.undo()
    }

    /** A tap on one of the card's choices or buttons: [id] is Meru's own, never the model's. */
    fun answer(id: String): JSONObject {
        logQuestion = null
        justLogged = false
        awaitingListAnswer = false
        return if (PlanActions.owns(id)) plan.answer(id) else events.answer(id)
    }

    companion object {
        // Full utterances only. A named time, food, correction or negation needs normal parsing.
        internal const val ECHO_MS = 15_000L
        private const val GIVE_UP = 3
        /** Said on purpose to add to what is there: never an echo of it. */
        internal val MORE = Regex("\\b(more|another|again|extra)\\b")
        internal val SPOKEN_PAUSE = Regex("""[\s,.!…—–]+""")
        private val MEAL_REPORT = Regex("""(?:i(?:'ve| have)? )?(?:(?:just now|just|now|already) )?(?:had|ate|finished) (?:my )?(breakfast|lunch|dinner)(?: just now| now| today)?""")
        private val CREATE_MEAL = Regex("""(?:please )?(?:add|create|make) (?:a )?(?:new )?(breakfast|lunch|dinner) habit(?: and (?:mark it (?:as )?done|check it off))?""")
        /** Any day named by itself: a weekday, a date, "next week", "in three days". */
        private val ANOTHER_DAY = Regex("(" + (java.time.DayOfWeek.entries + java.time.Month.entries).joinToString("|") { it.name.lowercase() } +
            """)s?\b|\b\d+(st|nd|rd|th)\b|\b(next|this) (week|weekend|month)\b|\bweekend\b|\bin (an?|\w+) (days?|weeks?|months?)\b""")
        private val SAYS_NO_REMINDER = Regex("""\b(no|without|skip|don'?t|do not)\b(?:\s+\w+){0,4}\s+remind(?:er|ers|ing)?\b""")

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
        private val JUST_LOG_IT = Regex("""(?:just|only) (?:log|save|record) (?:it|that)(?:,?\s*please)?""")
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
