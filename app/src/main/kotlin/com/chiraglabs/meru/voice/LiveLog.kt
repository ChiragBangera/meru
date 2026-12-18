package com.chiraglabs.meru.voice

import androidx.room.withTransaction
import com.chiraglabs.meru.data.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * One conversation. A question keeps the event (including its original time) in memory.
 * Only an answer may commit it. A saved default belongs to a database habit, never a word.
 */
internal class LiveLog(
    private val repo: Repository,
    private val db: AppDatabase,
    private val now: () -> Long,
    private val zone: ZoneId,
    private val remember: (String, suspend () -> Unit) -> Unit,
) {
    private data class Question(
        val entry: DayLogEntity, val habit: HabitEntity?, val canCreate: Boolean,
        val options: List<HabitEntity> = emptyList(),
        val createOpen: Boolean = false,
    )
    private data class Last(val entry: DayLogEntity, val habitId: Long?, val action: String)
    private var pending: Question? = null
    private var last: Last? = null

    private data class Selection(
        val change: DayLogEntity, val entries: List<DayLogEntity>,
        val link: HabitEntity? = null, val create: Boolean = false, val always: Boolean = false,
        val conversion: LogTopic? = null,
    )
    private var selection: Selection? = null
    private var partial: DayLogEntity? = null

    fun clear() {
        pending = null
        last = null
        selection = null
        partial = null
    }

    /** A reply is bound to the original id even if the model picked check_habit. */
    suspend fun answerCheck(a: JSONObject, words: String): JSONObject? {
        val q = pending ?: return null
        val answer = words.trim().lowercase()
        if (!YES.containsMatchIn(answer) && !ALWAYS.containsMatchIn(answer) && !DONE.containsMatchIn(answer)) return null
        if (mealName(answer)?.let { it != q.entry.label } == true) return null
        if (q.habit == null || (a.optString("habit") != "h${q.habit.id}" && !a.optString("habit").equals(q.habit.title, true))) return error("Answer the pending question with log kind reply.")
        val reply = if (AFFIRMATION.matches(answer.trimEnd('.', '!'))) JSONObject() else JSONObject(a.toString())
        return run(reply.put("kind", "reply"), words)
    }

    suspend fun answerCreate(a: JSONObject, words: String): JSONObject? {
        val text = words.trim().lowercase()
        val target = LogTopic.fromTitle(a.optString("title"))
        if (target != null && (NEGATIVE.containsMatchIn(text) || LOG_ONLY.containsMatchIn(text))) {
            return run(JSONObject().put("kind", "reply"), words)
        }
        existingMeal(target, text)?.let { return it }
        if (pending == null && target != null && a.optString("kind", "check") == "check" && a.optString("how_often") in setOf("", "daily", "every day") &&
            (a.optJSONArray("steps")?.length() ?: 0) == 0 && converting(text)) {
            val topic = conversionTopic(text) ?: return ask("Which logged activity should become a habit?")
            if (target != topic) return error("Confirm the habit name first.")
            if (db.dayLogDao().getAll().any { it.topic == topic }) return convert(topic, text)
        }
        val q = pending ?: return null
        if (!q.canCreate || target != q.entry.topic) return null
        if (q.createOpen && recent(q.entry)) return run(JSONObject().put("kind", "reply"), words)
        if (!recent(q.entry) || !CREATE.containsMatchIn(words.lowercase())) {
            return ask("Should I create a daily ${q.entry.title} habit and check it off?")
        }
        if (a.optString("kind", "check") != "check" || a.optJSONArray("steps")?.length()?.let { it > 0 } == true) {
            return error("Only a simple daily check-off was offered. Ask about the new habit separately.")
        }
        return run(JSONObject().put("kind", "reply"), words)
    }

    private suspend fun existingMeal(target: LogTopic?, text: String): JSONObject? {
        if (target != null && target.kind == DayLogKind.MEAL && mealName(text) == target.key &&
            converting(text) && DONE.containsMatchIn(text) && repo.habits.first().any { target.matches(it) }) {
            val existing = pending?.takeIf { it.entry.topic == target && recent(it.entry) }?.entry
            val entry = existing ?: DayLogEntity(kind = target.kind.ordinal, label = target.key, at = now(), createdAt = now())
            return resolve(entry, direct = false, explicitLog = false, repeats = false, correcting = false, reset = false, askFirst = true)
        }
        return null
    }

    private fun converting(text: String) = CREATE.containsMatchIn(text) && HABIT.containsMatchIn(text) &&
        !NEGATIVE.containsMatchIn(text) && !QUESTION.containsMatchIn(text)

    private fun conversionTopic(text: String): LogTopic? {
        val names = TOPIC.findAll(text).mapNotNull { LogTopic.fromTitle(it.value.removeSuffix("s")) }.distinct().toList()
        return if (names.isEmpty() && REFERENCE.containsMatchIn(text)) last?.entry?.topic else names.singleOrNull()
    }

    private suspend fun convert(topic: LogTopic, text: String): JSONObject {
        val rows = db.dayLogDao().getAll().filter { it.topic == topic }
        if (rows.isEmpty()) return error("No ${topic.title} entries yet. Offer to add a new habit.")
        val check = if (DONE.containsMatchIn(text)) {
            val today = rows.filter { date(it.at) == date(now()) }
            if (today.size > 1) return choose(Selection(today.first().copy(createdAt = now()), today, conversion = topic))
            today.singleOrNull() ?: run {
                pending = Question(rows.last().copy(createdAt = now()), null, canCreate = true, createOpen = true)
                return ask("No ${topic.title} entry today. Create the habit without checking it off?")
            }
        } else null
        return finishConversion(topic, check)
    }

    private suspend fun finishConversion(topic: LogTopic, check: DayLogEntity?): JSONObject {
        val h = repo.convertLog(topic, check, now())
        val linked = check?.let { db.dayLogDao().getById(it.id) }
        clear()
        if (linked != null) last = Last(linked, h.id, "check")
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

    private fun recent(e: DayLogEntity) = now() - e.createdAt in 0..180_000L && date(e.createdAt) == date(now())

    private fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    private fun time(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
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
    suspend fun fromCheck(h: HabitEntity, args: JSONObject, words: String): JSONObject? {
        val label = activity(h)
        val named = mealName(words)
        if (named != null && label != named && !words.contains(h.title, true)) {
            return error("That is ${h.title}, not $named. Use log for the meal.")
        }
        if (label == null) return null
        val a = JSONObject(args.toString()).put("kind", when (label) {
            "wake", "snack" -> label
            else -> "meal"
        }).put("label", label)
        return run(a, words)
    }

    suspend fun run(a: JSONObject, words: String): JSONObject {
        val text = words.trim().lowercase().replace('’', '\'').trimEnd('.', '!', '?')
        val choice = a.optString("choice").lowercase()
        val kind = a.optString("kind").lowercase().trim()
        val today = date(now())
        val given = a.optString("at").trim().takeUnless { it.equals("now", true) }.orEmpty()
        val clock = VoiceActions.clock(given)
        if (given.isNotEmpty() && clock == null) return error("at must be HH:MM")
        if (CANCEL.matches(text) || choice == "cancel" || NEGATIVE.containsMatchIn(text) && !LOG_ONLY.containsMatchIn(text) && !RESET.containsMatchIn(text)) {
            clear()
            return unchanged("Cancelled. Nothing saved.")
        }
        if (NOT_AN_EVENT.containsMatchIn(text)) return ask("Are you reporting something you already did?")
        if (QUESTION.containsMatchIn(text)) return error("That sounds like a question. Use report to look it up.")
        val q = pending?.takeIf { recent(it.entry) }
        val previous = last?.takeIf { date(it.entry.at) == today }
        if (q?.createOpen == true && (kind == "reply" || YES.containsMatchIn(text))) {
            if (YES.containsMatchIn(text) || CREATE.containsMatchIn(text)) return finishConversion(q.entry.topic, null)
            return ask("Create a daily ${q.entry.topic.title} habit and leave today open?")
        }
        if (converting(text) && DONE.containsMatchIn(text)) {
            existingMeal(conversionTopic(text), text)?.let { return it }
        }
        if (q == null && converting(text)) {
            val topic = conversionTopic(text) ?: return ask("Which logged activity should become a habit?")
            return convert(topic, text)
        }
        if (choice == "convert" && q == null) return ask("Which activity would you like to turn into a daily habit?")
        val named = mealName(text)
        val repeats = ALWAYS.containsMatchIn(text)
        val logOnly = LOG_ONLY.containsMatchIn(text)
        val direct = !logOnly && DONE.containsMatchIn(text)
        val correcting = choice == "correct" || CORRECT.containsMatchIn(text)
        val reset = RESET.containsMatchIn(text)
        val food = a.optString("what").trim().take(200)
        val missing = partial?.takeIf(::recent)
        val selectionNow = selection?.takeIf { recent(it.change) }
        if (kind == "reply" && selectionNow != null) {
            if (AFFIRMATION.matches(text)) return choose(selectionNow)
            val index = a.optInt("which") - 1
            val selected = selectionNow.entries.getOrNull(index) ?: return choose(selectionNow)
            selection = null
            if (db.dayLogDao().getById(selected.id) != selected) return error("That entry changed. Ask again.")
            selectionNow.conversion?.let { return finishConversion(it, selected) }
            if (selectionNow.link != null || selectionNow.create) {
                return save(selectionNow.change.copy(at = selected.at, timeGiven = true), selectionNow.link,
                    if (selectionNow.create) "create" else "check", selectionNow.always)
            }
            return correct(selectionNow.change, null, selected.id)
        }
        selection = null
        partial = null
        if (missing != null && (kind == "reply" || kind == "meal" && named != null && missing.label.isEmpty())) {
            val label = named ?: missing.label
            val at = clock?.let { today.atTime(it).atZone(zone).toInstant().toEpochMilli() } ?: missing.at
            val filled = missing.copy(label = label, what = food.ifBlank { missing.what },
                at = at, timeGiven = missing.timeGiven || clock != null)
            if (at > now() || label.isEmpty()) return clarify(filled)
            return resolve(filled, direct, logOnly, repeats, false, false)
        }
        if (q == null && previous?.habitId != null && repeats && !reset && !correcting && !direct &&
            (kind == "reply" || "do that" in text) &&
            (named == null || named == previous.entry.label) && kind in setOf("reply", "meal")) {
            return preference(previous.habitId, if (logOnly) "log" else previous.action)
        }
        val addingDetails = kind == "reply" && (food.isNotBlank() || clock != null) &&
            !direct && !repeats && !YES.containsMatchIn(text) && !LOG.containsMatchIn(text) && !CREATE.containsMatchIn(text)
        if (q != null && (correcting || addingDetails) && (named == null || named == q.entry.label)) {
            val at = clock?.let { today.atTime(it).atZone(zone).toInstant().toEpochMilli() } ?: q.entry.at
            if (at > now()) return ask("That time is later than now. When was it?")
            val revised = q.entry.copy(at = at, timeGiven = q.entry.timeGiven || clock != null, what = food.ifBlank { q.entry.what })
            pending = q.copy(entry = revised)
            if (q.options.isNotEmpty()) return chooseHabit(q.copy(entry = revised))
            if (q.canCreate) return offerCreation(revised)
            val detail = revised.what.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
            val action = if (q.habit == null) "Save just" else "Save and check off"
            return ask("$action ${revised.title}$detail at ${time(at)}?")
        }
        val reply = kind == "reply" || (q != null && (named == null || named == q.entry.label) &&
            (YES.containsMatchIn(text) || logOnly || repeats || CREATE.containsMatchIn(text) || CANCEL.matches(text)))

        if (reply && !correcting && !reset) {
            pending = null
            if (q == null) return ask("Which activity do you mean?")
            if (named != null && named != q.entry.label) return ask("Which activity should I record?")
            val selected = if (q.options.isNotEmpty() && !logOnly && !LOG.containsMatchIn(text)) {
                if (AFFIRMATION.matches(text)) return chooseHabit(q)
                val matches = q.options.filter { text.contains(it.title, true) }
                val longest = matches.maxOfOrNull { it.title.length }
                matches.singleOrNull { it.title.length == longest }
                    ?: q.options.getOrNull(a.optInt("which") - 1) ?: return chooseHabit(q)
            } else q.habit
            val action = when {
                selected != null && q.options.isNotEmpty() -> "check"
                logOnly -> "log"
                CREATE.containsMatchIn(text) && q.canCreate -> "create"
                LOG.containsMatchIn(text) -> "log"
                q.canCreate -> { pending = q; return offerCreation(q.entry) }
                direct && selected == null -> {
                    pending = q
                    return ask("No simple check-off is available. Save only in Day log?")
                }
                direct || repeats || YES.containsMatchIn(text) -> if (q.habit != null) "check" else "log"
                else -> {
                    pending = q
                    return ask(if (q.habit != null) "Check off ${q.habit.title}, just log it, or cancel?"
                        else "Save ${q.entry.title} in Day log or cancel?")
                }
            }
            val updated = q.entry.copy(
                at = clock?.let { today.atTime(it).atZone(zone).toInstant().toEpochMilli() } ?: q.entry.at,
                timeGiven = q.entry.timeGiven || clock != null, what = food.ifBlank { q.entry.what },
            )
            if (updated.at > now()) {
                pending = q
                return ask("That time is later than now. When was it?")
            }
            return save(updated, selected, action, repeats)
        }
        pending = null
        if (INCOMPLETE.matches(text)) {
            if (kind == "meal") partial = DayLogEntity(kind = DayLogKind.MEAL.ordinal, at = now(), createdAt = now())
            return ask("What did you have?")
        }
        val type = when (kind) {
            "meal" -> DayLogKind.MEAL
            "snack" -> DayLogKind.SNACK
            "wake" -> DayLogKind.WAKE
            "drink" -> DayLogKind.DRINK
            "sleep" -> DayLogKind.SLEEP
            "reply" -> if (named != null && (reset || correcting)) DayLogKind.MEAL
                else previous?.let { DayLogKind.entries[it.entry.kind] } ?: return ask("Which entry do you mean?")
            else -> return error("Use sleep, wake, meal, snack or drink.")
        }
        val label = if (type == DayLogKind.MEAL) {
            val requested = a.optString("label").trim().lowercase().takeIf { it in MEALS }
            if (named != null && requested != null && named != requested) return ask("Which meal was it?")
            named ?: (if (correcting || reset) requested ?: previous?.entry?.label else null).orEmpty()
        } else ""
        if (type == DayLogKind.MEAL && MEAL.findAll(text).map { it.value }.distinct().count() > 1)
            return ask("Which meal should we handle first?")
        if (type == DayLogKind.MEAL && label.isNotEmpty() && repo.habits.first().any {
                activity(it) == null && it.title.contains(label, true) && text.contains(it.title, true)
            }) return error("That sounds like a different habit. Ask which activity they meant.")
        if (type == DayLogKind.DRINK && a.optString("what").isBlank() && !correcting) return ask("What did you drink?")
        val yesterday = Regex("\\byesterday\\b").containsMatchIn(text)
        val whenDay = if (yesterday) today.minusDays(1) else today
        var at = clock?.let { whenDay.atTime(it).atZone(zone).toInstant().toEpochMilli() } ?: now()
        if (yesterday && clock == null) return ask("What time yesterday?")
        if (at > now() && type != DayLogKind.MEAL) {
            if (type != DayLogKind.SLEEP || "today" in text) return ask("That's later than now. Which day and time did you mean?")
            at = today.minusDays(1).atTime(clock!!).atZone(zone).toInstant().toEpochMilli()
        }
        val entry = DayLogEntity(kind = type.ordinal, label = label, at = at, what = food,
            timeGiven = clock != null, createdAt = now())
        if (type == DayLogKind.MEAL && (label.isEmpty() || at > now())) return clarify(entry)
        return resolve(entry, direct, logOnly || LOG.containsMatchIn(text) && !direct, repeats, correcting, reset)
    }

    private fun clarify(entry: DayLogEntity): JSONObject {
        partial = entry
        return ask(if (entry.at > now()) "That's later than now. What time was it?"
            else "Was that breakfast, lunch or dinner?")
    }

    private suspend fun resolve(
        entry: DayLogEntity, direct: Boolean, explicitLog: Boolean, repeats: Boolean, correcting: Boolean, reset: Boolean,
        askFirst: Boolean = false,
    ): JSONObject {
        val type = DayLogKind.entries[entry.kind]
        val at = entry.at
        val word = when (type) {
            DayLogKind.MEAL -> entry.label
            DayLogKind.SNACK -> "snack"
            DayLogKind.WAKE -> "wake"
            else -> null
        }
        val matches = if (word == null) emptyList() else repo.habits.first().filter { activity(it) == word }
        val h = matches.singleOrNull()
        if (type == DayLogKind.WAKE && matches.isEmpty() && !correcting) return save(entry, null, "log", false)
        if (reset) return if (h != null) preference(h.id, null) else ask("Which habit should I ask about?")
        if (correcting) return correct(entry, h)
        if (word == null || date(at) != date(now())) return save(entry, null, "log", false)
        val eligible = h?.takeIf { eligible(it) }
        val action = when {
            askFirst -> null
            explicitLog -> "log"
            direct && eligible != null -> "check"
            else -> eligible?.liveAction
        }
        if (action != null) return save(entry, eligible, action, repeats)
        val canCreate = matches.isEmpty() && type in setOf(DayLogKind.MEAL, DayLogKind.SNACK) &&
            repo.pausedHabits.first().none { activity(it) == word }
        val title = entry.title
        if (eligible != null && completed(eligible)) return already(eligible)
        val earlier = if (eligible != null && type == DayLogKind.MEAL && !entry.timeGiven)
            db.dayLogDao().getAll().singleOrNull { it.kind == entry.kind && it.label == word && date(it.at) == date(at) }
        else null
        val t = time(earlier?.at ?: at)
        if (matches.size > 1) {
            val options = matches.filter { eligible(it) }.sortedBy { it.title.lowercase() }
            if (options.isNotEmpty()) return chooseHabit(Question(entry, null, false, options))
        }
        val offered = if (earlier == null) entry else entry.copy(at = earlier.at, timeGiven = true)
        pending = Question(offered, eligible, canCreate)
        return ask(when {
            earlier != null -> "$title is already in Day log at $t. Check off the ${eligible!!.title} habit at that time?"
            eligible != null -> "You have a ${eligible.title} habit. Check it off at $t and save it in Day log?"
            matches.size > 1 -> "Several habits match $title. Save just the Day log entry at $t?"
            canCreate -> return offerCreation(entry)
            h != null && decodeSteps(h.stepsJson).isNotEmpty() -> "${h.title} has steps. Leave them alone and save $title at $t in Day log?"
            else -> "There's no simple $title check-off planned today. Save it at $t in Day log?"
        }).put("next", "Use log kind reply with their answer. No writes yet.")
    }

    private fun offerCreation(e: DayLogEntity) =
        ask("Create a daily ${e.title} habit to track consistency and check it off at ${time(e.at)}, or just log this one?")
            .put("next", "Use log kind reply with their choice. No writes yet.")

    private fun chooseHabit(q: Question): JSONObject {
        pending = q
        val titles = q.options.mapIndexed { i, h -> "${i + 1}) ${h.title}" }
        return ask("Which habit should I check off at ${time(q.entry.at)}, ${titles.joinToString()}, or just log it?")
            .put("next", "Use log kind reply with which = the number chosen, or choice log.")
    }

    private suspend fun eligible(h: HabitEntity): Boolean {
        val day = Schedule.startOfDayMillis(now())
        val book = repo.planBook.first()
        return !h.deleted && h.pausedAt == null && h.trackingMode == TrackingMode.DONE.ordinal &&
            decodeSteps(h.stepsJson).isEmpty() && PlanScore.isPlannedOn(h, day, book) && !book.isRestDay(h.id, day)
    }

    private suspend fun completed(h: HabitEntity) = db.habitDao().completionForDay(h.id, Schedule.startOfDayMillis(now())) != null
    private fun already(h: HabitEntity) = unchanged("${h.title} is already checked off today. Nothing changed.")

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
        else -> "I'll ask before checking off $title."
    }

    private suspend fun save(e: DayLogEntity, habit: HabitEntity?, action: String, always: Boolean): JSONObject {
        if (habit != null && (db.habitDao().getById(habit.id) != habit || !eligible(habit))) {
            return ask("That habit changed. What would you like to record?")
        }
        val tick = action != "log"
        val day = Schedule.startOfDayMillis(e.at)
        val title = e.title
        val t = time(e.at)
        val whenText = if (date(e.at) == date(now())) t else "$t yesterday"
        val extra = e.what.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
        return db.withTransaction {
            val all = db.dayLogDao().getAll()
            val candidates = all.filter { it.kind == e.kind && it.label == e.label && date(it.at) == date(e.at) }
            // "Lunch done" can link an earlier meal, including one saved by a previous release.
            val same = if (tick && !e.timeGiven && e.kind == DayLogKind.MEAL.ordinal) {
                if (candidates.size > 1) return@withTransaction choose(
                    Selection(e, candidates, habit, action == "create", always)
                )
                candidates.singleOrNull()
            } else candidates.lastOrNull { kotlin.math.abs(it.at - e.at) < 600_000L }
            if (tick && habit != null && completed(habit)) return@withTransaction already(habit)
            if (!tick && same != null) return@withTransaction unchanged(
                "Already logged ${title.lowercase()} at ${time(same.at)}; nothing changed.")
            val h = if (action == "create") repo.createLogHabit(e.topic, now()) else habit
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
            last = Last(saved, h?.id, mode)
            remember("$title at ${time(saved.at)}") {
                db.withTransaction {
                    check(db.dayLogDao().getById(id) == saved) { "The entry has changed." }
                    if (same == null) repo.deleteDayLog(id) else db.dayLogDao().update(same)
                    if (target != null && db.effortSessionDao().getById(session!!.id) != null) repo.removeCheckIn(target, day)
                    if (changedDefault) db.habitDao().setLiveAction(h.id, h.liveAction)
                    if (action == "create") repo.hardDeleteHabit(h!!.id)
                }
            }
            val said = when {
                target != null -> (if (action == "create") "Created daily habit $title. " else "") +
                    "${target.title} checked off at ${time(saved.at)} and saved in Day log$extra."
                e.kind == DayLogKind.WAKE.ordinal -> {
                    val sleep = all.lastOrNull { it.kind == DayLogKind.SLEEP.ordinal && it.at < e.at && e.at - it.at < 16 * 3_600_000L }
                    "Waking logged at $whenText" + (sleep?.let {
                        " after ${Reports.duration((e.at - it.at) / 60_000.0)} of sleep (asleep at ${time(it.at)})"
                    } ?: "") + "."
                }
                e.kind == DayLogKind.SLEEP.ordinal -> "Sleep logged at $t."
                else -> "$title saved in Day log at $whenText$extra." + if (h != null) " ${h.title} habit unchanged." else ""
            }
            ok(said + if (changedDefault) " " + rule(h.title, mode) else "").put("id", "d$id").apply {
                if (tick && e.kind == DayLogKind.MEAL.ordinal) put("checked_meal", e.label)
            }
        }
    }

    private fun choose(options: Selection): JSONObject {
        selection = options
        val verb = if (options.link != null || options.create || options.conversion != null) "check off" else "change"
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
        last = Last(updated, session?.habitId, if (session == null) "log" else "check")
        return ok("Updated ${e.title} in Day log" + (if (session == null) "" else " and its check-off") +
            " to ${time(at)}" + (if (updated.what.isBlank()) "" else " with ${updated.what}") + ".")
    }

    companion object {
        private val MEALS = setOf("breakfast", "lunch", "dinner")
        private val MEAL = Regex("""\b(breakfast|lunch|dinner)\b""", RegexOption.IGNORE_CASE)
        private fun mealName(text: String) = MEAL.find(text)?.value?.lowercase()
        // Deliberately whole titles. "After lunch walk" and "Pack lunch" are different activities.
        private fun activity(h: HabitEntity) = (h.logActivity ?: LogTopic.fromTitle(h.title)?.key)
            ?.takeIf { it in MEALS || it == "wake" || it == "snack" }
        private val TOPIC = Regex("""\b(breakfast|lunch|dinner|snack|drink|wake|sleep|meal)s?\b""")
        private val REFERENCE = Regex("""\b(it|this|that|those|them)\b""")
        private val HABIT = Regex("""\bhabit\b""")
        private val NOT_AN_EVENT = Regex("""\b(i always (have|eat|take)|i will|i'll|going to|planning to|i plan to)\b""")
        private val QUESTION = Regex("""^(check (if|whether)|did i|have i|when|what|where|how|is my|was my|do i|has my)\b""")
        private val INCOMPLETE = Regex("""(?:i (?:had|ate|drank|am having)|i'm having|had|ate|drank)(?: a| some| my)?""")
        private val ALWAYS = Regex("""\b(always|every time|from now on)\b""")
        private val LOG_ONLY = Regex("""\b((just|only) (log|record|save)|log only|don'?t (check|tick|mark)|do not (check|tick|mark))\b""")
        private val LOG = Regex("""\b(log|record|save)\b""")
        private val DONE = Regex("""\b(done|check(?:ed)? off|check|tick|mark|completed)\b""")
        private val AFFIRMATION = Regex("""(?:yes|yep|yeah|okay|ok|sure|please do|do it|go ahead)(?: please)?""")
        private val YES = Regex("""^(yes|yep|yeah|okay|ok|sure|please do|do it|go ahead)\b""")
        private val CREATE = Regex("""\b(create|add|make|new|turn|convert)\b""")
        private val CANCEL = Regex("""(?:no|nope|cancel|never mind|nevermind|don'?t|forget it|stop)(?: thanks)?""")
        private val RESET = Regex("""\b(ask (?:me )?(?:again|first|every time|before)|forget (?:my |the )?preference|stop automatically)\b""")
        private val NEGATIVE = Regex("""\b(didn'?t|did not|haven'?t|have not|not done|skip(?:ped)?|don'?t|do not)\b""")
        private val CORRECT = Regex("""\b(actually|correction|change the time|correct the time|move it to)\b""")
    }
}
