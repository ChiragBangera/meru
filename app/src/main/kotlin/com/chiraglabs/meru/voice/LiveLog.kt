package com.chiraglabs.meru.voice

import com.chiraglabs.meru.live.HabitCreation
import androidx.room.withTransaction
import com.chiraglabs.meru.data.*
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * What the user reports about their day: meals, snacks, drinks, sleep and waking.
 *
 * A clear report is saved at once, with no question: "I had lunch" ticks the Lunch habit at the
 * time said and adds it to the Day log. One of them is never done without the receipt saying so.
 * It asks only when something is missing: which meal, which of several habits, or a time that is
 * still to come. A second call for the same words gets the first receipt back, so a model that
 * calls twice neither saves twice nor tells the user that a saved thing failed.
 */
internal class LiveLog(
    private val repo: Repository,
    private val db: AppDatabase,
    private val now: () -> Long,
    private val zone: ZoneId,
    private val remember: (String, suspend () -> Unit) -> Unit,
) {
    /** Which of several habits ([options]), or a new habit with no entry today ([createOpen]). */
    private data class Question(
        val entry: DayLogEntity, val words: String, val options: List<HabitEntity> = emptyList(),
        val always: Boolean = false, val createOpen: Boolean = false,
    )
    private data class Last(
        val entry: DayLogEntity, val habitId: Long?, val action: String,
        val say: String = "", val words: String = "", val savedAt: Long = 0L, val justLog: Boolean = false,
    )
    private var pending: Question? = null
    private var last: Last? = null
    /** Everything saved for the user's current words: one sentence may report two meals. */
    private val sameWords = mutableListOf<Last>()
    private var words = ""

    private data class Selection(
        val change: DayLogEntity, val entries: List<DayLogEntity>,
        val link: HabitEntity? = null, val always: Boolean = false,
        val conversion: LogTopic? = null,
    )
    private var selection: Selection? = null
    /** An entry that waits for its meal or time. With [day], Meru asked when on that day it was, or which day. */
    private data class Missing(val entry: DayLogEntity, val clock: LocalTime? = null, val day: SpokenDay.Day? = null)
    private var partial: Missing? = null
    /** The sentence before this one: "dinner last night" may have got its question from the voice, not from here. */
    var earlier = ""

    fun clear() {
        pending = null
        last = null
        selection = null
        partial = null
        sameWords.clear()
    }

    /** A reply to "which habit?" may come back through check_habit, naming the one they chose. */
    suspend fun answerCheck(a: JSONObject, words: String, hasTranscript: Boolean): JSONObject? {
        val q = pending?.takeIf { recent(it.entry) && it.options.isNotEmpty() } ?: return null
        val text = tidy(words)
        val i = q.options.indexOfFirst { a.optString("habit") == "h${it.id}" || a.optString("habit").equals(it.title, true) }
        if (i < 0 || text == q.words || mealName(text)?.let { it != q.entry.label } == true) return null
        return run(JSONObject(a.toString()).put("kind", "reply").apply { if (!AFFIRMATION.matches(text)) put("which", i + 1) }, words, hasTranscript)
    }

    suspend fun answerCreate(a: JSONObject, words: String): JSONObject? {
        val text = tidy(words)
        if (text.isBlank()) return null
        val target = LogTopic.fromTitle(a.optString("title"))
        if (target != null && (negative(text) || LOG_ONLY.containsMatchIn(text))) {
            return run(JSONObject().put("kind", "reply"), words)
        }
        this.words = text
        existingMeal(target, text)?.let { return it }
        val q = pending
        if (q != null && q.createOpen && recent(q.entry) && target == q.entry.topic) return run(JSONObject().put("kind", "reply"), words)
        if (target != null && a.optString("kind", "check") == "check" && a.optString("how_often") in setOf("", "daily", "every day") &&
            (a.optJSONArray("steps")?.length() ?: 0) == 0 && converting(text)) {
            val topic = conversionTopic(text) ?: return ask("Which logged activity should become a habit?")
            if (target != topic) return error("Confirm the habit name first.")
            if (db.dayLogDao().getAll().any { it.topic == topic }) return convert(topic, text, a.optDouble("done_today", 0.0) > 0)
        }
        return null
    }

    /** "Create a lunch habit and mark it done" when Lunch is there already: tick that one. */
    private suspend fun existingMeal(target: LogTopic?, text: String): JSONObject? {
        if (target == null || target.kind != DayLogKind.MEAL || mealName(text) != target.key || !converting(text) ||
            !DONE.containsMatchIn(text) || repo.habits.first().none { target.matches(it) }) return null
        return resolve(DayLogEntity(kind = target.kind.ordinal, label = target.key, at = now(), createdAt = now()),
            direct = true, logOnly = false, repeats = false, correcting = false, reset = false)
    }

    private fun negative(text: String) =
        NEGATIVE.containsMatchIn(if (HabitCreation.mentionsCreation(text)) HabitCreation.withoutReminderOption(text) else text)

    private fun converting(text: String) = HabitCreation.mentionsCreation(text) &&
        !negative(text) && !HabitCreation.refused(text) && !QUESTION.containsMatchIn(text)

    private fun conversionTopic(text: String): LogTopic? {
        val names = TOPIC.findAll(text).mapNotNull { LogTopic.fromTitle(it.value.removeSuffix("s")) }.distinct().toList()
        return if (names.isEmpty() && REFERENCE.containsMatchIn(text)) last?.entry?.topic else names.singleOrNull()
    }

    private suspend fun convert(topic: LogTopic, text: String, doneToday: Boolean = false): JSONObject {
        val rows = db.dayLogDao().getAll().filter { it.topic == topic }
        if (rows.isEmpty()) return error("No ${topic.title} entries yet. Offer to add a new habit.")
        // "I had dinner" … "make that a habit": they did it, so today's check goes with it.
        val justReported = lastRecent()?.let { it.entry.topic == topic && !it.justLog } == true
        val check = if (doneToday || justReported || DONE.containsMatchIn(text)) {
            val today = rows.filter { date(it.at) == date(now()) }
            if (today.size > 1) return choose(Selection(today.first().copy(createdAt = now()), today, conversion = topic))
            today.singleOrNull() ?: run {
                pending = Question(rows.last().copy(createdAt = now()), text, createOpen = true)
                return ask("No ${topic.title} entry today. Create the habit without checking it off?")
            }
        } else null
        return finishConversion(topic, check)
    }

    private suspend fun finishConversion(topic: LogTopic, check: DayLogEntity?): JSONObject {
        val h = repo.convertLog(topic, check, now())
        val linked = check?.let { db.dayLogDao().getById(it.id) }
        clear()
        if (linked != null) last = Last(linked, h.id, "check", "${h.title} checked off at ${time(linked.at)}.", text(), now())
        remember("create ${h.title}") {
            db.withTransaction {
                check(db.habitDao().getById(h.id) == h &&
                    repo.effortSessionsForHabit(h.id).first().all { it.id == linked?.sessionId }) { "The habit changed." }
                if (linked != null) {
                    check(db.dayLogDao().getById(linked.id) == linked) { "The entry changed." }
                    db.dayLogDao().update(check)
                }
                repo.hardDeleteHabit(h.id)
            }
        }
        val status = if (check == null) "Today's check is open." else "Checked off at ${time(check.at)}."
        return ok("Created daily ${h.title} starting today. $status Your history is in Log reports.")
    }

    private fun recent(e: DayLogEntity) = now() - e.createdAt in 0..WINDOW && date(e.createdAt) == date(now())
    private fun lastRecent() = last?.takeIf { it.savedAt > 0 && now() - it.savedAt in 0..WINDOW }
    private fun text() = words

    private fun tidy(words: String) = words.trim().lowercase().replace('\u2019', '\'').trimEnd('.', '!', '?', ' ')
    private fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    private fun time(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
    private fun millis(day: LocalDate, t: LocalTime) = day.atTime(t).atZone(zone).toInstant().toEpochMilli()
    private fun ok(say: String) = JSONObject().put("ok", true).put("say", say)
    private fun unchanged(say: String) = ok(say).put("changed", false)
    private fun ask(say: String) = JSONObject().put("needs_answer", true).put("say", say)
    private fun error(msg: String) = JSONObject().put("error", msg)
    private val DayLogEntity.title get() = label.ifEmpty {
        when (DayLogKind.entries[kind]) {
            DayLogKind.WAKE -> "waking"
            else -> DayLogKind.entries[kind].name.lowercase()
        }
    }.replaceFirstChar { it.uppercase() }

    /** The model may choose either tool for "I had lunch". Apply exactly the same rules. */
    suspend fun fromCheck(h: HabitEntity, args: JSONObject, words: String, hasTranscript: Boolean): JSONObject? {
        val text = tidy(words)
        val label = activity(h)
        val named = meals(text)
        if (named.isNotEmpty() && label !in named && !text.contains(h.title, true)) {
            return error("That is ${h.title}, not ${named.first()}. Use log for the meal.")
        }
        if (label == null) return null
        // "Lunch done" for a Lunch with steps means the whole routine, which the habit code ticks.
        if (decodeSteps(h.stepsJson).isNotEmpty() && DONE.containsMatchIn(text)) return null
        return run(JSONObject(args.toString()).put("kind", if (label == "wake" || label == "snack") label else "meal")
            .put("label", label).put("habit_named", true), words, hasTranscript)
    }

    /** The receipt for what these same words, or a "yes" after them, already saved. Null: nothing yet. */
    private suspend fun repeated(a: JSONObject, kind: String, clock: LocalTime?, text: String): JSONObject? {
        val recent = lastRecent() ?: return null
        val label = a.optString("label").trim().lowercase()
        val yes = AFFIRMATION.matches(text)
        if (text.isEmpty() || text != recent.words && !yes) return null
        val hit = if (kind == "reply") recent else sameWords.lastOrNull { it.words == recent.words && fits(it.entry, kind, label) }
            ?: return null
        // The first call left out the time they said: move it there instead of saving another.
        val at = clock?.let { spokenTime(hit.entry.label, it, text, date(hit.entry.at)) }?.let { millis(date(hit.entry.at), it) }
        if (!yes && at != null && !hit.entry.timeGiven && at <= now() && at != hit.entry.at) {
            return correct(hit.entry.copy(at = at, timeGiven = true), null, hit.entry.id)
        }
        // "Snacks at 4 and at 6": two times in one sentence are two entries.
        if (!yes && at != null && hit.entry.timeGiven && kotlin.math.abs(at - hit.entry.at) >= 600_000L) return null
        return unchanged("Already saved. ${hit.say}")
    }

    private fun fits(e: DayLogEntity, kind: String, label: String) = when (DayLogKind.entries[e.kind]) {
        DayLogKind.MEAL -> kind == "meal" && (label.isEmpty() || label == e.label)
        else -> kind == DayLogKind.entries[e.kind].name.lowercase()
    }

    /**
     * "Lunch at 1" is 13:00 whatever the model wrote, unless they said am or pm. Only a time that
     * makes no sense for that meal moves, and only to one that does and has passed.
     */
    private fun spokenTime(label: String, t: LocalTime, text: String, day: LocalDate): LocalTime {
        val usual = when (label) { "breakfast" -> 4..14; "lunch" -> 10..17; "dinner" -> 15..23; else -> return t }
        if (t.hour in usual || HALF_OF_DAY.containsMatchIn(text)) return t
        val other = t.plusHours(12)
        return if (other.hour in usual && millis(day, other) <= now()) other else t
    }

    suspend fun run(a: JSONObject, words: String, hasTranscript: Boolean = true): JSONObject {
        val text = tidy(words)
        this.words = text
        val choice = a.optString("choice").lowercase()
        val kind = a.optString("kind").lowercase().trim()
        val today = date(now())
        val given = a.optString("at").trim().takeUnless { it.equals("now", true) }.orEmpty()
        val clock = VoiceActions.clock(given)
        if (given.isNotEmpty() && clock == null) return error("at must be HH:MM")
        val requested = a.optString("label").trim().lowercase().takeIf { it in MEALS }
        val all = meals(text)
        val named = requested?.takeIf { it in all } ?: all.singleOrNull()
        val logOnly = LOG_ONLY.containsMatchIn(text)
        val reset = RESET.containsMatchIn(text)
        // "I had lunch but haven't done my walk" is still lunch: only a no about the meal itself counts.
        val refused = negative(named?.let { m -> text.split(CLAUSE).firstOrNull { m in it } } ?: text) && !logOnly && !reset
        if (CANCEL.matches(text) || choice == "cancel" || refused) return cancel()
        if (NOT_AN_EVENT.containsMatchIn(text)) return ask("Are you reporting something you already did?")
        if (QUESTION.containsMatchIn(text)) return error("That sounds like a question. Use report to look it up.")

        val q = pending?.takeIf { recent(it.entry) }
        val selecting = selection?.takeIf { recent(it.change) }
        if (q?.createOpen == true || selecting?.conversion != null || HabitCreation.mentionsCreation(text)) {
            if (!hasTranscript) return error("Confirm the habit name first.")
            if (HabitCreation.refused(text)) return cancel()
        }
        val missing = partial?.takeIf { recent(it.entry) }
        val correcting = choice == "correct" || CORRECT.containsMatchIn(text)
        if (q == null && selecting == null && missing == null && !correcting && !reset) {
            repeated(a, kind, clock, text)?.let { return it }
        }
        if (q?.createOpen == true && (kind == "reply" || YES.containsMatchIn(text))) {
            if (YES.containsMatchIn(text) || HabitCreation.hasCreationWord(text)) return finishConversion(q.entry.topic, null)
            return ask("Create a daily ${q.entry.topic.title} habit and leave today open?")
        }
        if (converting(text) && DONE.containsMatchIn(text)) {
            existingMeal(conversionTopic(text), text)?.let { return it }
        }
        if (q == null && converting(text)) {
            val topic = conversionTopic(text) ?: return ask("Which logged activity should become a habit?")
            return convert(topic, text)
        }
        // With Meru's own question still open, your words answer that, whatever the voice calls it.
        if (choice == "convert" && q == null && selecting == null && missing == null) return ask("Which activity would you like to turn into a daily habit?")
        val repeats = ALWAYS.containsMatchIn(text)
        val direct = !logOnly && DONE.containsMatchIn(text)
        val food = a.optString("what").trim().take(200)

        // ---- answers to a question asked just before

        if (kind == "reply" && selecting != null) {
            val selected = selecting.entries.getOrNull(a.optInt("which") - 1)?.takeUnless { AFFIRMATION.matches(text) }
                ?: return choose(selecting)
            selection = null
            if (db.dayLogDao().getById(selected.id) != selected) return error("That entry changed. Ask again.")
            selecting.conversion?.let { return finishConversion(it, selected) }
            if (selecting.link != null) {
                return save(selecting.change.copy(at = selected.at, timeGiven = true), selecting.link, "check", selecting.always)
            }
            return correct(selecting.change, null, selected.id)
        }
        selection = null
        partial = null
        // "At nine", for the dinner of last night, may come as a reply or as that meal once more.
        val sameReport = missing != null && missing.day != null && kind == DayLogKind.entries[missing.entry.kind].name.lowercase() &&
            (named == null || missing.entry.label in setOf("", named)) && !REPORTS.containsMatchIn(text)
        if (missing != null && (kind == "reply" || sameReport || kind == "meal" && named != null && missing.entry.label.isEmpty())) {
            val was = missing.entry
            val label = named ?: was.label
            if (missing.day != null) {
                return dated(was.copy(label = label, what = food.ifBlank { was.what }), clock ?: missing.clock,
                    SpokenDay.of(text) ?: missing.day, text, direct, logOnly, repeats, correcting = false, reset = false)
            }
            val day = date(was.at)
            val at = clock?.let { millis(day, spokenTime(label, it, text, day)) } ?: was.at
            val filled = was.copy(label = label, what = food.ifBlank { was.what }, at = at, timeGiven = was.timeGiven || clock != null)
            if (at > now() || label.isEmpty()) return clarify(filled)
            return resolve(filled, direct, logOnly, repeats, correcting = false, reset = false)
        }
        if (q != null && q.options.isNotEmpty() && !reset && text != q.words && (named == null || named == q.entry.label)) {
            val revised = q.entry.copy(what = food.ifBlank { q.entry.what },
                at = clock?.let { millis(today, spokenTime(q.entry.label, it, text, today)) } ?: q.entry.at,
                timeGiven = q.entry.timeGiven || clock != null)
            if (revised.at > now()) return ask("That time is later than now. When was it?")
            if (logOnly || choice == "log") { pending = null; return save(revised, null, "log", false) }
            val byName = q.options.filter { text.contains(it.title, true) }
            val longest = byName.maxOfOrNull { it.title.length }
            val chosen = byName.singleOrNull { it.title.length == longest }
                ?: q.options.getOrNull(a.optInt("which") - 1)?.takeUnless { AFFIRMATION.matches(text) }
                ?: return chooseHabit(q.copy(entry = revised))
            pending = null
            return save(revised, chosen, "check", q.always || repeats)
        }
        pending = null

        // ---- a word about what was just saved

        val previous = last?.takeIf { date(it.entry.at) == today }
        val fresh = lastRecent()?.takeIf { named == null || named == it.entry.label }
        if (fresh != null && logOnly && !direct) {
            if (fresh.action == "check" && fresh.habitId != null) return justLog(fresh, repeats)
            if (!repeats && kind == "reply") return unchanged("Already saved. ${fresh.say}")
        }
        // "Just log it" said a while later is still about that one.
        if (logOnly && !direct && previous != null && previous.action == "check" && previous.habitId != null && named in setOf(null, previous.entry.label) &&
            kind in setOf("reply", "meal") && !ATE.containsMatchIn(text)) return justLog(previous, repeats)
        if (previous?.habitId != null && repeats && !reset && !correcting && !direct && (kind == "reply" || "do that" in text) &&
            (named == null || named == previous.entry.label) && kind in setOf("reply", "meal")) {
            return preference(previous.habitId, if (logOnly) "log" else previous.action)
        }
        if (fresh != null && kind == "reply" && !correcting && !reset && (food.isNotBlank() || clock != null)) {
            val day = date(fresh.entry.at)
            val at = clock?.let { millis(day, spokenTime(fresh.entry.label, it, text, day)) } ?: fresh.entry.at
            if (at > now()) return ask("That time is later than now. When was it?")
            return correct(fresh.entry.copy(at = at, what = food.ifBlank { fresh.entry.what }, timeGiven = fresh.entry.timeGiven || clock != null), null, fresh.entry.id)
        }

        // "Always just log lunch", with no lunch in it: a rule for next time, not a meal.
        if (repeats && !reset && !correcting && kind in RULES && !ATE.containsMatchIn(text.replace(EACH_TIME, " "))) {
            val key = named ?: a.optString("label").trim().lowercase().takeIf { a.optBoolean("habit_named") } ?: kind.takeIf { it != "meal" } ?: return ask("Which meal should I do that for?")
            val habits = repo.habits.first().filter { activity(it) == key }
            if (habits.size > 1) return ask("Which habit do you mean, ${habits.joinToString(" or ") { it.title }}?")
            return habits.singleOrNull()?.let { preference(it.id, if (logOnly) "log" else "check") }
                ?: unchanged("There is no $key habit, so there is no rule to keep. Nothing was logged now.")
        }

        // ---- a new report

        if (INCOMPLETE.matches(text)) {
            if (kind == "meal") partial = Missing(DayLogEntity(kind = DayLogKind.MEAL.ordinal, at = now(), createdAt = now()))
            return ask("What did you have?")
        }
        val type = when (kind) {
            "meal" -> DayLogKind.MEAL
            "snack" -> DayLogKind.SNACK
            "wake" -> DayLogKind.WAKE
            "drink" -> DayLogKind.DRINK
            "sleep" -> DayLogKind.SLEEP
            "reply" -> when {
                named != null || logOnly && requested != null -> DayLogKind.MEAL
                correcting || reset -> previous?.let { DayLogKind.entries[it.entry.kind] } ?: return ask("Which entry do you mean?")
                else -> return ask("Which activity do you mean?")
            }
            else -> return error("Use sleep, wake, meal, snack or drink.")
        }
        val label = if (type == DayLogKind.MEAL) {
            if (all.size > 1 && named == null) return ask("Which meal should we handle first?")
            named ?: when {
                correcting || reset || logOnly -> requested ?: previous?.entry?.label
                // "Yes", "check it off": they point at the habit the voice named, and it says which meal.
                a.optBoolean("habit_named") -> requested
                else -> null
            }.orEmpty()
        } else ""
        if (type == DayLogKind.MEAL && label.isNotEmpty()) repo.habits.first().firstOrNull {
            activity(it) == null && it.title.contains(label, true) && text.contains(it.title, true)
        }?.let { return error("They mean h${it.id} ${it.title}, not the meal. Use check_habit for it.") }
        // The part of the sentence this is about, and the day that part says.
        val foods = food.lowercase().split(Regex("[^\\p{L}]+")).filter { it.length > 3 }
        val here = { part: String -> if (named != null) named in part else ABOUT.getValue(type).containsMatchIn(part) || foods.any { it in part } }
        val piece = text.split(CLAUSE).firstOrNull(here) ?: a.optString("said")
        val said = SpokenDay.of(text, piece, here)
            ?: tidy(earlier).takeIf { clock != null && !REPORTS.containsMatchIn(text) && ABOUT.getValue(type).containsMatchIn(it) }?.let { SpokenDay.of(it) }
        val entry = DayLogEntity(kind = type.ordinal, label = label, at = now(), what = food, createdAt = now())
        // "Actually" about an entry that is gone again is a new report.
        val fixing = correcting && !(last == null && (said == SpokenDay.Day.YESTERDAY || said == SpokenDay.Day.LAST_NIGHT))
        return dated(entry, clock, said, text, direct, logOnly, repeats, fixing, reset)
    }

    /** The entry on the day they said. Without a time that day, or without a clear day, Meru asks: never now instead. */
    private suspend fun dated(
        e: DayLogEntity, clock: LocalTime?, said: SpokenDay.Day?, text: String,
        direct: Boolean, logOnly: Boolean, repeats: Boolean, correcting: Boolean, reset: Boolean,
    ): JSONObject {
        val type = DayLogKind.entries[e.kind]
        val today = date(now())
        val past = said == SpokenDay.Day.YESTERDAY || said == SpokenDay.Day.LAST_NIGHT
        if (said == SpokenDay.Day.OLDER) return error("Only today and yesterday can be logged by voice. Nothing was saved; tell them.")
        if (correcting && past && last?.entry?.let { it.kind == e.kind && it.label in setOf(e.label, "") && date(it.at) == today } == true) {
            return error("An entry can't move to another day. Undo it, then log it again for yesterday with its time; ask for the time if they didn't say.")
        }
        if (said == SpokenDay.Day.UNCLEAR || past && clock == null) {
            partial = Missing(e, clock, said)
            return ask(when (said) {
                SpokenDay.Day.UNCLEAR -> "Was that today or yesterday?"
                SpokenDay.Day.LAST_NIGHT -> "What time last night?"
                else -> "What time yesterday?"
            })
        }
        var at = when {
            clock == null -> now()
            said == SpokenDay.Day.LAST_NIGHT -> SpokenDay.lastNight(clock, text).let { (back, t) -> millis(today.minusDays(back), t) }
            else -> (if (past) today.minusDays(1) else today).let { millis(it, spokenTime(e.label, clock, text, it)) }
        }
        if (at > now() && clock != null && said == SpokenDay.Day.LAST_NIGHT) at = millis(date(at).minusDays(1), LocalTime.ofInstant(Instant.ofEpochMilli(at), zone))
        if (at > now() && type != DayLogKind.MEAL) {
            if (type != DayLogKind.SLEEP || "today" in text) return ask("That's later than now. Which day and time did you mean?")
            at = millis(today.minusDays(1), clock!!)
        }
        val entry = e.copy(at = at, timeGiven = clock != null, createdAt = now())
        if (type == DayLogKind.MEAL && (e.label.isEmpty() || at > now())) return clarify(entry)
        return resolve(entry, direct, logOnly, repeats, correcting, reset)
    }

    /** A no drops whatever was being asked. Once something is saved, it must never say it wasn't. */
    private fun cancel(): JSONObject {
        val asked = pending != null || selection != null || partial != null
        pending = null
        selection = null
        partial = null
        val saved = lastRecent()
        return unchanged(if (asked || saved == null) "Cancelled. Nothing saved."
            else "Nothing was waiting for an answer. Still saved: ${saved.say} Use undo if they want that removed.")
    }

    private fun clarify(entry: DayLogEntity): JSONObject {
        partial = Missing(entry)
        return ask(if (entry.at > now()) "That's later than now. What time was it?"
            else "Was that breakfast, lunch or dinner?")
    }

    private suspend fun resolve(
        entry: DayLogEntity, direct: Boolean, logOnly: Boolean, repeats: Boolean, correcting: Boolean, reset: Boolean,
    ): JSONObject {
        val word = when (DayLogKind.entries[entry.kind]) {
            DayLogKind.MEAL -> entry.label
            DayLogKind.SNACK -> "snack"
            DayLogKind.WAKE -> "wake"
            else -> null
        }
        val matches = if (word == null) emptyList() else repo.habits.first().filter { activity(it) == word }
        if (reset) return matches.singleOrNull()?.let { preference(it.id, null) } ?: ask("Which habit do you mean?")
        if (correcting) return correct(entry, matches.singleOrNull())
        val day = Schedule.startOfDayMillis(entry.at)
        val fits = matches.filter { eligible(it, day) }.sortedBy { it.title.lowercase() }
        if (fits.size > 1 && !logOnly) return chooseHabit(Question(entry, words, fits, repeats))
        val habit = fits.singleOrNull()
        val action = when {
            habit == null || logOnly -> "log"
            direct -> "check"
            else -> if (habit.liveAction == "log") "log" else "check"
        }
        return save(entry, habit, action, repeats)
    }

    private fun chooseHabit(q: Question): JSONObject {
        pending = q
        val titles = q.options.mapIndexed { i, h -> "${i + 1}) ${h.title}" }
        return ask("Which habit should I check off at ${time(q.entry.at)}, ${titles.joinToString()}, or just log it?")
            .put("next", "Use log kind reply with which = the number chosen, or choice log.")
    }

    /** A simple check-off that existed that day. Extra and rest days count too, as they do for a tap. */
    private fun eligible(h: HabitEntity, day: Long) = !h.deleted && h.pausedAt == null &&
        h.trackingMode == TrackingMode.DONE.ordinal && decodeSteps(h.stepsJson).isEmpty() &&
        Schedule.startOfDayMillis(h.createdAt) <= day

    private suspend fun completed(h: HabitEntity, day: Long) = db.habitDao().completionForDay(h.id, day) != null
    private fun already(h: HabitEntity, day: Long) = unchanged(if (date(day) == date(now())) "${h.title} is already checked off today. Nothing changed."
        else "${h.title} was already checked off yesterday. Nothing changed.")

    private suspend fun preference(id: Long, action: String?): JSONObject {
        val h = db.habitDao().getById(id) ?: return error("That habit is gone.")
        if (h.liveAction == action) return unchanged("That preference is already set. Nothing changed.")
        db.habitDao().setLiveAction(id, action)
        remember("preference for ${h.title}") { db.habitDao().setLiveAction(id, h.liveAction) }
        return ok(rule(h.title, action))
    }

    private fun rule(title: String, action: String?) = when (action) {
        "check" -> "I'll always check off $title when you report it."
        "log" -> "I'll always just log $title when you report it."
        else -> "I'll check off $title when you report it."
    }

    /** A coffee and a juice minutes apart are two drinks. A meal is the same meal whatever was on the plate. */
    private fun sameThing(a: DayLogEntity, b: DayLogEntity): Boolean {
        if (a.kind == DayLogKind.MEAL.ordinal) return true
        fun things(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 && it !in AMOUNTS }.toSet()
        val x = things(a.what)
        val y = things(b.what)
        return x.isEmpty() || y.isEmpty() || x.any { it in y }
    }

    private suspend fun save(e: DayLogEntity, habit: HabitEntity?, wanted: String, always: Boolean): JSONObject {
        val day = Schedule.startOfDayMillis(e.at)
        if (habit != null && (db.habitDao().getById(habit.id) != habit || !eligible(habit, day))) {
            return ask("That habit changed. What would you like to record?")
        }
        // A second snack is its own entry; the day's tick is already there.
        val again = wanted == "check" && habit != null && e.kind == DayLogKind.SNACK.ordinal && completed(habit, day)
        val action = if (again) "log" else wanted
        val tick = action != "log"
        val title = e.title
        val t = time(e.at)
        val whenText = if (date(e.at) == date(now())) t else "$t yesterday"
        val extra = e.what.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
        return db.withTransaction {
            val all = db.dayLogDao().getAll()
            val candidates = all.filter { it.kind == e.kind && it.label == e.label && date(it.at) == date(e.at) }
            // "Lunch done" can link an earlier meal, including one saved by a previous release.
            val justLog = !tick && LOG_ONLY.containsMatchIn(words)
            val same = if ((tick || justLog) && !e.timeGiven && e.kind == DayLogKind.MEAL.ordinal) {
                if (tick && candidates.size > 1 && habit != null && !completed(habit, day)) return@withTransaction choose(Selection(e, candidates, habit, always))
                if (justLog) candidates.lastOrNull() else candidates.singleOrNull()
            } else candidates.lastOrNull { kotlin.math.abs(it.at - e.at) < 600_000L && sameThing(it, e) }
            if (tick && habit != null && completed(habit, day)) return@withTransaction already(habit, day)
            if (justLog && same != null && habit != null && completed(habit, day)) {
                // The tick this meal made comes off. One made another way is theirs, and they hear that it is still there.
                val made = same.sessionId?.let { db.effortSessionDao().getById(it) }
                if (made?.habitId == habit.id) return@withTransaction justLog(Last(same, habit.id, "check"), always)
                val stays = "${title.replaceFirstChar { it.uppercase() }} is in the Day log at ${time(same.at)}, and ${habit.title} is still checked off."
                return@withTransaction unchanged(stays).put("problems", JSONArray().put("$stays To take that off, use check_habit with done false."))
            }
            if (!tick && same != null) return@withTransaction unchanged(
                "Already logged ${title.lowercase()} at ${time(same.at)}; nothing changed.")
            val h = habit
            val target = h?.takeIf { tick }
            val entry = if (same == null) e else same.copy(at = if (e.timeGiven) e.at else same.at,
                what = e.what.ifBlank { same.what }, timeGiven = same.timeGiven || e.timeGiven)
            val session = target?.let {
                repo.completeCheckIn(it, day, entry.at, entry.what)
                db.effortSessionDao().getSessionsForDayAndSource(it.id, day, EffortSource.CHECKIN.ordinal).single()
            }
            val linked = entry.copy(sessionId = session?.id)
            val id = if (same == null) repo.addDayLog(linked) else {
                db.dayLogDao().update(linked)
                same.id
            }
            val saved = linked.copy(id = id)
            val mode = if (tick) "check" else "log"
            val changedDefault = always && h != null && h.liveAction != mode
            if (changedDefault) db.habitDao().setLiveAction(h.id, mode)
            remember("$title at ${time(saved.at)}") {
                db.withTransaction {
                    check(db.dayLogDao().getById(id) == saved) { "The entry has changed." }
                    if (same == null) repo.deleteDayLog(id) else db.dayLogDao().update(same)
                    if (target != null && db.effortSessionDao().getById(session!!.id) != null) repo.removeCheckIn(target, day)
                    if (changedDefault) db.habitDao().setLiveAction(h.id, h.liveAction)
                }
            }
            val said = when {
                target != null -> "${target.title} checked off at ${time(saved.at)}" +
                    (if (date(e.at) == date(now())) "" else " yesterday") + " and saved in Day log$extra."
                e.kind == DayLogKind.WAKE.ordinal -> {
                    val sleep = all.lastOrNull { it.kind == DayLogKind.SLEEP.ordinal && it.at < e.at && e.at - it.at < 16 * 3_600_000L }
                    "Waking logged at $whenText" + (sleep?.let {
                        " after ${Reports.duration((e.at - it.at) / 60_000.0)} of sleep (asleep at ${time(it.at)})"
                    } ?: "") + "."
                }
                e.kind == DayLogKind.SLEEP.ordinal -> "Sleep logged at $t."
                else -> "$title saved in Day log at $whenText$extra." + if (h != null && !again) " ${h.title} habit unchanged." else ""
            }
            kept(Last(saved, h?.id, mode, said, words, now(), justLog = LOG_ONLY.containsMatchIn(words)))
            ok(said + if (changedDefault) " " + rule(h.title, mode) else "").put("id", "d$id").apply {
                if (tick && e.kind == DayLogKind.MEAL.ordinal) put("checked_meal", e.label)
            }
        }
    }

    private fun kept(l: Last) {
        if (sameWords.lastOrNull()?.words != l.words) sameWords.clear()
        sameWords.removeAll { it.entry.id == l.entry.id }
        sameWords += l
        last = l
    }

    /** "No, just log it" after a tick: the tick comes off and the Day log entry stays. */
    private suspend fun justLog(l: Last, always: Boolean): JSONObject {
        val h = l.habitId?.let { db.habitDao().getById(it) } ?: return error("That habit is gone.")
        val before = db.dayLogDao().getById(l.entry.id) ?: return error("That entry is gone.")
        val day = Schedule.startOfDayMillis(before.at)
        val completion = db.habitDao().completionForDay(h.id, day)
        val sessions = db.effortSessionDao().getSessionsForDayAndSource(h.id, day, EffortSource.CHECKIN.ordinal)
        val after = before.copy(sessionId = null)
        db.withTransaction {
            repo.removeCheckIn(h, day)
            db.dayLogDao().update(after)
            if (always) db.habitDao().setLiveAction(h.id, "log")
        }
        remember("just log ${h.title}") {
            db.withTransaction {
                completion?.let { db.habitDao().upsertCompletion(it) }
                sessions.forEach { db.effortSessionDao().insert(it) }
                db.dayLogDao().update(before)
                if (always) db.habitDao().setLiveAction(h.id, h.liveAction)
            }
        }
        val said = "${before.title} stays in Day log at ${time(before.at)}; ${h.title} is open again."
        kept(Last(after, h.id, "log", said, words, now(), justLog = true))
        return ok(said + if (always) " " + rule(h.title, "log") else "")
    }

    private fun choose(options: Selection): JSONObject {
        selection = options
        val verb = if (options.link != null || options.conversion != null) "check off" else "change"
        val times = options.entries.mapIndexed { i, item -> "${i + 1}) ${time(item.at)}" }
        return ask("Which ${options.change.title} entry should I $verb, ${times.joinToString()}?")
            .put("next", "Use log kind reply with which = the number chosen.")
    }

    private suspend fun correct(e: DayLogEntity, habit: HabitEntity?, id: Long? = null): JSONObject {
        val hits = db.dayLogDao().getAll().filter { (id == null || it.id == id) &&
            it.kind == e.kind && it.label == e.label && date(it.at) == date(e.at) }
        if (hits.isEmpty() && habit != null && e.timeGiven) {
            val day = Schedule.startOfDayMillis(e.at)
            val session = db.effortSessionDao().getSessionsForDayAndSource(habit.id, day, EffortSource.CHECKIN.ordinal).singleOrNull()
            if (session != null && decodeSteps(habit.stepsJson).isEmpty()) {
                repo.retimeCheck(session.id, e.at, now())
                remember("change ${habit.title} time") { repo.retimeCheck(session.id, session.startedAt, now()) }
                return ok("${habit.title} check-off moved to ${time(e.at)}.")
            }
        }
        val before = hits.singleOrNull() ?: return if (hits.isEmpty()) ask("No ${e.title} entry that day. What should I record?")
            else choose(Selection(e, hits))
        val at = if (e.timeGiven) e.at else before.at
        val updated = before.copy(at = at, what = e.what.ifBlank { before.what }, timeGiven = before.timeGiven || e.timeGiven)
        if (updated == before) return unchanged("${e.title} is already recorded at ${time(at)}. Nothing changed.")
        val session = before.sessionId?.let { db.effortSessionDao().getById(it) }
        db.withTransaction {
            check(db.dayLogDao().getById(before.id) == before) { "The entry has changed." }
            if (session != null) {
                repo.retimeCheck(session.id, at, now())
                if (updated.what != before.what && session.note == before.what) db.effortSessionDao().updateNote(session.id, updated.what)
            }
            db.dayLogDao().update(updated)
        }
        remember("correct ${e.title}") {
            db.withTransaction {
                if (session != null) {
                    repo.retimeCheck(session.id, session.startedAt, now())
                    db.effortSessionDao().updateNote(session.id, session.note)
                }
                db.dayLogDao().update(before)
            }
        }
        val said = "Updated ${e.title} in Day log" + (if (session == null) "" else " and its check-off") +
            " to ${time(at)}" + (if (updated.what.isBlank()) "" else " with ${updated.what}") + "."
        kept(Last(updated, session?.habitId, if (session == null) "log" else "check", said, words, now()))
        return ok(said)
    }

    companion object {
        private val MEALS = setOf("breakfast", "lunch", "dinner")
        /** How much, not what. */
        private val AMOUNTS = setOf("the", "and", "some", "with", "more", "another", "half", "one", "two", "three", "glass", "glasses", "cup", "cups", "bottle", "bottles", "mug", "can")
        private val MEAL = Regex("""\b(breakfast|lunch|dinner)\b""", RegexOption.IGNORE_CASE)
        private fun meals(text: String) = MEAL.findAll(text).map { it.value.lowercase() }.distinct().toList()
        private fun mealName(text: String) = meals(text).firstOrNull()
        /** How long "yes", "just log it" or a second call still belongs to what was just saved. */
        private const val WINDOW = 180_000L
        /** The words of a report of its own, not the time that was asked for. */
        private val REPORTS = Regex("""\b(i|i'm|we|had|have|having|ate|eat|drank|just|now)\b""")
        private val ABOUT = mapOf(
            DayLogKind.MEAL to Regex("""\b(breakfast|lunch|dinner|meal|ate|eat|had)\b"""), DayLogKind.SNACK to Regex("""\b(snacks?|snacked)\b"""),
            DayLogKind.DRINK to Regex("""\b(drank|drink|had)\b"""), DayLogKind.SLEEP to Regex("""\b(slept|sleep|asleep|bed|nap|night)\b"""),
            DayLogKind.WAKE to Regex("""\b(woke|wake|awake|up|morning)\b"""),
        )
        private val CLAUSE = Regex("""\s*(?:,|;|\.|\bbut\b|\band\b|\bthough\b)\s*""")
        /** They said which half of the day, so the hour is kept as it is. */
        private val HALF_OF_DAY = Regex("""\b(?:[ap]\.?\s?m\b|morning|afternoon|evening|night|midnight|noon|(?:1[3-9]|2[0-3])[: .]?[0-5]\d\b)|\d[ap]m\b""")
        // Deliberately whole titles. "After lunch walk" and "Pack lunch" are different activities.
        private fun activity(h: HabitEntity) = (h.logActivity ?: LogTopic.fromTitle(h.title)?.key)
            ?.takeIf { it in MEALS || it == "wake" || it == "snack" }
        private val TOPIC = Regex("""\b(breakfast|lunch|dinner|snack|drink|wake|sleep|meal)s?\b""")
        private val REFERENCE = Regex("""\b(it|this|that|those|them)\b""")
        private val NOT_AN_EVENT = Regex("""\b(i always (have|eat|take)|i will|i'll|going to|planning to|i plan to)\b""")
        private val QUESTION = Regex("""^(check (if|whether)|did i|have i|when|what|where|how|is my|was my|do i|has my)\b""")
        private val INCOMPLETE = Regex("""(?:i (?:had|ate|drank|am having)|i'm having|had|ate|drank)(?: a| some| my)?""")
        private val ALWAYS = Regex("""\b(always|every time|from now on)\b""")
        private val LOG_ONLY = Regex("""\b((just|only) (log|record|save)|log only|don'?t (check|tick|mark)|do not (check|tick|mark))\b""")
        /** The kinds a habit can have a rule for. */
        private val RULES = setOf("meal", "snack", "wake")
        /** Something was eaten or done, besides the rule. */
        private val ATE = Regex("""\b(had|have|having|ate|eaten|eating|finished|done|completed|skipped|woke)\b""")
        private val EACH_TIME = Regex("""\b(when|whenever|each time|every time|if) i\b.*""")
        private val DONE = Regex("""\b(done|check(?:ed)? off|check|tick|mark|completed)\b""")
        private val AFFIRMATION = Regex("""(?:yes|yep|yeah|okay|ok|sure|please do|do it|go ahead)(?: please)?""")
        private val YES = Regex("""^(yes|yep|yeah|okay|ok|sure|please do|do it|go ahead)\b""")
        private val CANCEL = Regex("""(?:no|nope|cancel|never mind|nevermind|don'?t|forget it|stop)(?: thanks)?""")
        private val RESET = Regex("""\b(ask (?:me )?(?:again|first|every time|before)|forget (?:my |the )?preference|stop automatically)\b""")
        private val NEGATIVE = Regex("""\b(didn'?t|did not|haven'?t|have not|not done|skip(?:ped)?|don'?t|do not)\b""")
        private val CORRECT = Regex("""\b(actually|correction|change the time|correct the time|move it to)\b""")
    }
}
