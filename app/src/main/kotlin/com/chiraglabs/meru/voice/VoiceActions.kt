package com.chiraglabs.meru.voice

import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.ChecklistItem
import com.chiraglabs.meru.data.CountBehavior
import com.chiraglabs.meru.data.NoteEntity
import com.chiraglabs.meru.data.DayRows
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitStep
import com.chiraglabs.meru.data.RepeatParser
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.STAGE_DONE
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.Stages
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TaskRepeat
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.decodeChecklist
import com.chiraglabs.meru.data.decodeSteps
import com.chiraglabs.meru.data.encodeChecklist
import com.chiraglabs.meru.data.encodeSteps
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What Meru Live may do in Meru, and the checks that keep a voice honest.
 *
 * Every change goes through the same Repository code a tap uses, so streaks, counts and
 * repeats behave the same. Each answer carries `say`: what was actually saved, for the voice
 * to read back. The checks are the ones the Meru Live test app proved on 15 Dec 2026
 * (in a separate test app), now kept here so they hold for any caller:
 *
 * - the user's own words (`said`) must fit the habit, step or task acted on;
 * - a new habit needs the user's yes and the target they said (`heard`, their transcribed words);
 * - a name that is really a step goes to the step; named checklist items are ticked, not the task;
 * - dates and times that have passed are refused, and ambiguous names get one question;
 * - every change can be undone.
 *
 * Ids are short and typed: "h12" a habit, "t5" a task. No calendar events here: those are
 * either timed tasks (add_task with a time) or the phone's calendar, which Meru Live writes.
 */
class VoiceActions(
    private val repo: Repository,
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val lock = Mutex()
    private val undo = ArrayDeque<Pair<String, suspend () -> Unit>>()

    private val liveLog = LiveLog(repo, db, now, zone, ::remember)

    /** One action. [args] as the model sent them; [heard] = what the user actually said lately, newest last. */
    suspend fun call(name: String, rawArgs: JSONObject, heard: List<String> = emptyList()): JSONObject = lock.withLock {
        // No text argument is longer than a long note; an error that echoes one stays small too.
        val args = JSONObject().apply { rawArgs.keys().forEach { k -> val v = rawArgs.opt(k); put(k, if (v is String && v.length > MAX_TEXT) v.take(MAX_TEXT) else v) } }
        val spoken = heard.lastOrNull()?.takeIf { it.isNotBlank() } ?: args.optString("said")
        // A model may verify today's list between asking about a meal and routing the answer.
        if (name !in setOf(VoiceContract.LOG_DAY, VoiceContract.CHECK_HABIT, VoiceContract.ADD_HABIT,
                VoiceContract.GET_TODAY, VoiceContract.FIND, VoiceContract.REPORT, VoiceContract.GET_STATS)) liveLog.clear()
        val out = runCatching {
            when (name) {
                VoiceContract.BRIEF -> JSONObject().put("brief", brief())
                VoiceContract.GET_TODAY -> today()
                VoiceContract.GET_STATS -> stats(args.optString("span"), args.optString("habit"))
                VoiceContract.REPORT -> Reports(reportData(), now(), zone).run(args)
                VoiceContract.FIND -> find(args.optString("query"))
                VoiceContract.CHECK_HABIT -> checkHabit(args, spoken)
                VoiceContract.ADD_COUNT -> addCount(args.optString("habit"), args.optDouble("amount", 1.0), args.optString("said"))
                VoiceContract.LOG_MINUTES -> logMinutes(args.optString("habit"), args.optDouble("minutes", 0.0), args.optString("said"))
                VoiceContract.TICK_STEP -> tickStep(args.optString("habit"), args.optString("step"), args.optBoolean("done", true), args.optString("said"))
                VoiceContract.ADD_HABIT -> liveLog.answerCreate(args, spoken) ?: run {
                    liveLog.clear()
                    addHabit(args, heard)
                }
                VoiceContract.UPDATE_HABIT -> updateHabit(args)
                VoiceContract.ADD_TASK -> addTask(args)
                VoiceContract.UPDATE_TASK -> updateTask(args)
                VoiceContract.COMPLETE_TASK -> completeTask(args.optString("task"), args.optString("said"))
                VoiceContract.TICK_CHECKLIST_ITEM -> tickItem(args.optString("task"), args.optString("item"), args.optBoolean("done", true), args.optString("said"))
                VoiceContract.UNDO -> undoLast()
                VoiceContract.LOG_DAY -> liveLog.run(args, spoken)
                VoiceContract.ADD_NOTE -> addNote(args)
                else -> err("unknown action $name")
            }
        }.getOrElse { err("Meru couldn't do that: ${(it.message ?: it.javaClass.simpleName).take(200)}") }
        // Everything Meru Live gets is re-read on every later turn: a runaway answer is refused, not sent.
        if (out.toString().length > MAX_ANSWER) err("that answer would be too long; ask for less") else out
    }

    // ---------------------------------------------------------------- reading

    /** Read once per question; the engine never sees the database itself. */
    private suspend fun reportData() = ReportData(
        habits = repo.allHabits.first(), completions = repo.completions.first(), sessions = repo.effortSessions.first(),
        counts = repo.countEvents.first(), tasks = db.taskDao().observeAll().first(), taskDone = repo.taskCompletions.first(),
        tags = repo.tags.first(), taskTags = repo.taskTagCrossRefs.first(), moments = repo.moments.first(), book = repo.planBook.first(),
        dayLog = repo.dayLog.first(), notes = repo.notes.first(),
    )

    /**
     * How it went over a span, in the words the Effort page uses: built by [EffortModel], the
     * same code as that page, so a spoken answer and the screen never disagree. Spans are the
     * page's: the last 7 days, the last 30 days, or this year. [habitId] narrows it to one.
     */
    private suspend fun stats(spanWords: String, habitId: String): JSONObject {
        val span = when {
            spanWords.contains("year", true) -> com.chiraglabs.meru.ui.effort.EffortSpan.YEAR
            spanWords.contains("month", true) || spanWords.contains("30") -> com.chiraglabs.meru.ui.effort.EffortSpan.MONTH
            else -> com.chiraglabs.meru.ui.effort.EffortSpan.WEEK
        }
        val all = repo.allHabits.first()
        val one = habitId.takeIf { it.isNotBlank() }?.let { id -> habit(id) ?: return err("No habit $id. Use find.") }
        val ui = com.chiraglabs.meru.ui.effort.EffortModel.build(
            habits = all, book = repo.planBook.first(), completions = repo.completions.first(),
            sessions = repo.effortSessions.first(), moments = repo.moments.first(),
            today = day, nowMillis = now(), span = span,
            focusThis = "", focusLast = "", focusNext = "", is24 = false,
            countEvents = repo.countEvents.first(),
        )
        val out = JSONObject().put("ok", true).put("span", ui.rangeKicker.lowercase().replaceFirstChar { it.uppercase() })
        if (one == null) {
            ui.onPlan.percent?.let { out.put("on_plan", "$it% · ${ui.onPlan.line}") }
            ui.year?.let { out.put("year", "${it.activeDays} active days · ${it.adherence} · best week ${it.peakWeek} · ${it.weeklyAvg} a week") }
        }
        val rows = JSONArray()
        ui.tracks.values.forEach { t ->
            t.rows.filter { one == null || it.habit.id == one.id }.forEach { r ->
                rows.put(listOfNotNull(r.habit.title, r.value, r.line, if (r.met) "met" else null).joinToString(" · "))
            }
        }
        out.put("habits", rows)
        val strength = ui.strength.filter { one == null || it.habit.id == one.id }
        if (strength.isNotEmpty()) out.put("strength", JSONArray(strength.take(if (one == null) 6 else 1).map {
            "${it.habit.title} ${it.value}%" + when { it.trend > 0 -> " (up ${it.trend} this week)"; it.trend < 0 -> " (down ${-it.trend} this week)"; else -> "" }
        }))
        if (one == null) {
            val from = day - when (span) {
                com.chiraglabs.meru.ui.effort.EffortSpan.WEEK -> 6L
                com.chiraglabs.meru.ui.effort.EffortSpan.MONTH -> 29L
                com.chiraglabs.meru.ui.effort.EffortSpan.YEAR -> today.dayOfYear - 1L
            } * 86_400_000L
            out.put("tasks_done", repo.taskCompletions.first().count { it.completedAt >= from })
            ui.milestone?.let { out.put("milestone", "${it.habit.title}: ${it.title}, ${it.line}") }
        }
        return out
    }

    private val day: Long get() = Schedule.startOfDayMillis(now())
    private val today: LocalDate get() = Instant.ofEpochMilli(now()).atZone(zone).toLocalDate()

    private suspend fun habits() = db.habitDao().observeAll().first()
    private suspend fun openTasks() = db.taskDao().observeAll().first().filter { !it.done }

    private suspend fun rows() = DayRows.build(
        today = day,
        habits = habits(),
        completions = db.habitDao().observeAllCompletions().first(),
        countEvents = db.countEventDao().observeAll().first(),
    )

    private fun unit(h: HabitEntity) = h.unitLabel?.takeIf { it.isNotBlank() } ?: h.unit.ifBlank { if (h.trackingMode == TrackingMode.MINUTES.ordinal) "minutes" else "times" }

    /** Today's progress in words, from the same rows the habit cards draw. */
    private suspend fun progress(h: HabitEntity): String {
        val r = rows().firstOrNull { it.habit.id == h.id } ?: return "not on today"
        return when {
            r.steps.isNotEmpty() -> "${r.steps.count { it.done }} of ${r.steps.size} steps"
            r.isAccumulating -> "${num(r.todayCount)} ${unit(h)} today"
            h.trackingMode == TrackingMode.DONE.ordinal -> if (r.doneToday) "done" else "to do"
            else -> "${num(r.todayEffort)} of ${num(r.effectiveTarget)} ${unit(h)}"
        } + if (r.doneToday && h.trackingMode != TrackingMode.DONE.ordinal) ", done for today" else ""
    }

    /** The short start-of-session picture: ids, names, progress, steps, open items. Re-read every turn, so small. */
    suspend fun brief(): String {
        val hs = rows().joinToString("; ") { r ->
            val h = r.habit
            "h${h.id} ${h.title} " + rowProgress(r) +
                (if (r.steps.isNotEmpty()) " (steps: ${r.steps.joinToString(", ") { s -> s.title + if (s.done) " ✓" else "" }})" else "")
        }
        val open = openTasks()
        val due = open.filter { it.dueAt != null && localDate(it.dueAt) <= today }
        val ts = due.joinToString("; ") { t ->
            "t${t.id} ${t.title} ${if (localDate(t.dueAt!!) < today) "overdue" else whenOf(t)}" +
                decodeChecklist(t.checklistJson).filter { !it.done }.takeIf { it.isNotEmpty() }?.let { l -> " (items: ${l.take(6).joinToString(", ") { it.title }})" }.orEmpty()
        }
        return "Habits: ${hs.ifBlank { "none" }}. Due now: ${ts.ifBlank { "nothing" }}" +
            (if (open.size > due.size) "; ${open.size - due.size} more open tasks" else "") + "."
    }

    private fun rowProgress(r: com.chiraglabs.meru.ui.habits.HabitRowUi): String {
        val h = r.habit
        return when {
            r.steps.isNotEmpty() -> "${r.steps.count { it.done }} of ${r.steps.size} steps"
            r.isAccumulating -> "${num(r.todayCount)} ${unit(h)} today"
            h.trackingMode == TrackingMode.DONE.ordinal -> if (r.doneToday) "done" else "to do"
            else -> "${num(r.todayEffort)} of ${num(r.effectiveTarget)} ${unit(h)}"
        }
    }

    private suspend fun today(): JSONObject {
        val habits = JSONArray()
        rows().forEach { r ->
            val h = r.habit
            val o = JSONObject().put("id", "h${h.id}").put("title", h.title)
                .put("kind", kindName(h)).put("progress", rowProgress(r)).put("done", r.doneToday)
            if (!Schedule.isScheduledOn(h, day)) o.put("not_today", true)
            if (r.steps.isNotEmpty()) o.put("steps", JSONArray(r.steps.mapIndexed { i, s -> "${i + 1} ${s.title}${if (s.done) " ✓" else ""}" }))
            habits.put(o)
        }
        val tasks = JSONArray()
        openTasks().forEach { tasks.put(taskJson(it)) }
        return JSONObject()
            .put("now", LocalDateTime.ofInstant(Instant.ofEpochMilli(now()), zone).format(DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", Locale.ENGLISH)) + " ($zone)")
            .put("habits", habits).put("open_tasks", tasks)
    }

    private suspend fun taskJson(t: TaskEntity): JSONObject {
        val stages = Stages.ordered(db.stageDao().getAll())
        val o = JSONObject().put("id", "t${t.id}").put("title", t.title).put("due", whenOf(t))
            .put("priority", priorityName(t.priority)).put("stage", stages.firstOrNull { it.id == Stages.of(t, stages) }?.name ?: "Next")
        if (t.dueAt != null && localDate(t.dueAt) < today) o.put("overdue", true)
        TaskRepeat.words(t)?.let { o.put("repeat", it) }
        decodeChecklist(t.checklistJson).takeIf { it.isNotEmpty() }?.let { l -> o.put("checklist", JSONArray(l.mapIndexed { i, c -> "${i + 1} ${c.title}${if (c.done) " ✓" else ""}" })) }
        return o
    }

    private suspend fun find(query: String): JSONObject {
        val q = query.trim()
        if (q.isEmpty()) return err("say what to look for")
        val out = JSONArray()
        val hs = habits().filter { matches(q, it.title) }
        hs.forEach { out.put(JSONObject().put("id", "h${it.id}").put("habit", it.title).put("progress", progress(it))) }
        db.taskDao().observeAll().first().filter { t -> matches(q, t.title) || decodeChecklist(t.checklistJson).any { matches(q, it.title) } }
            .take(10).forEach { out.put(taskJson(it).put("done", it.done)) }
        // Said plainly, so "create a new Lunch habit and mark it done" hears Lunch is done
        // instead of an offer to make a second one (phone eval, 18 Dec 2026).
        val done = rows().filter { r -> r.doneToday && hs.any { it.id == r.habit.id } }.map { it.habit.title }
        return JSONObject().put("matches", out).put("count", out.length())
            .apply { if (done.isNotEmpty()) put("say", "${done.joinToString(", ")} already checked off today. Nothing to create.") }
    }

    // ---------------------------------------------------------------- habits

    private suspend fun checkHabit(args: JSONObject, spoken: String): JSONObject {
        val done = args.optBoolean("done", true)
        if (!done && spoken.isNotBlank() &&
            !Regex("""\b(uncheck|untick|undo|reopen|clear|remove|reverse|not done|didn't|did not|mark .*open)\b""",
                RegexOption.IGNORE_CASE).containsMatchIn(spoken)) return err("Ask before removing a check-off.")
        if (done) liveLog.answerCheck(args, spoken)?.let { return it }
        val h = habit(args.optString("habit"), args.optString("said")) ?: return miss!!
        if (done) liveLog.fromCheck(h, args, spoken)?.let { return it }
        liveLog.clear()
        val atGiven = args.optString("at")
        val d = day
        // "I had lunch at 3", said at 10 pm: done at 15:00, not at the moment it was said.
        val at = atGiven.trim().takeIf { it.isNotEmpty() }?.let { g ->
            val t = clock(g) ?: return err("at must be HH:MM")
            today.atTime(t).atZone(zone).toInstant().toEpochMilli().also { if (it > now()) return err("$g is later than now; ask the user when it was done") }
        }
        val before = db.habitDao().completionForDay(h.id, d)
        val steps = decodeSteps(h.stepsJson, forDay = d)
        if (steps.isNotEmpty()) return err("Ask which step of ${h.title} to change, then use tick_step.")
        if (done && (!Schedule.isScheduledOn(h, d) || repo.planBook.first().isRestDay(h.id, d))) return err("${h.title} isn't planned today.")
        val sessions = db.effortSessionDao().getSessionsForDayAndSource(h.id, d, com.chiraglabs.meru.data.EffortSource.CHECKIN.ordinal)
        if (done && before != null && (before.value >= maxOf(h.target, 1.0) || rowDone(h))) {
            if (at != null && sessions.size == 1 && sessions.single().startedAt != at &&
                Regex("""\b(actually|change|correct|move|instead)\b""", RegexOption.IGNORE_CASE).containsMatchIn(spoken)) {
                val original = sessions.single()
                repo.retimeCheck(original.id, at, now())
                remember("change ${h.title} time") { repo.retimeCheck(original.id, original.startedAt, now()) }
                return ok("${h.title} check-off moved to ${hhmm(at)}.")
            }
            return ok("${h.title} is already done. Nothing changed.").put("changed", false)
        }
        if (!done && before == null) return ok("${h.title} is already open. Nothing changed.").put("changed", false)
        if (done) {
            if (before == null) repo.completeCheckIn(h, d, at ?: now()) else repo.toggleCheckIn(h, d)
        } else repo.removeCheckIn(h, d)
        remember("check ${h.title}") {
            val fresh = db.habitDao().getById(h.id) ?: return@remember
            if (before == null) repo.removeCheckIn(fresh, d) else {
                db.habitDao().upsertCompletion(before)
                if (!done) sessions.forEach { db.effortSessionDao().insert(it) }
            }
        }
        return ok("${h.title}: ${progress(h)}" + (at?.takeIf { done && before == null }?.let { ", at ${hhmm(it)}" } ?: "") + ".")
    }

    private suspend fun rowDone(h: HabitEntity) = rows().firstOrNull { it.habit.id == h.id }?.doneToday == true

    private suspend fun addCount(ref: String, amount: Double, said: String): JSONObject {
        val h = habit(ref, said) ?: return miss!!
        if (h.trackingMode != TrackingMode.COUNT.ordinal) return wrongKind(h, "add_count")
        if (amount == 0.0) return err("say how many")
        val d = day
        when {
            h.isAccumulating -> repo.addCountEvent(h.id, amount, day = d)
            amount > 0 -> repo.addEffort(h, d, amount)
            else -> repo.deductCount(h, d, -amount)
        }
        remember("count ${h.title}") {
            when {
                h.isAccumulating -> repo.addCountEvent(h.id, -amount, day = d)
                amount > 0 -> repo.deductCount(h, d, amount)
                else -> repo.addEffort(h, d, -amount)
            }
        }
        return ok("${h.title}: ${progress(h)}.")
    }

    private suspend fun logMinutes(ref: String, minutes: Double, said: String): JSONObject {
        val h = habit(ref, said) ?: return miss!!
        if (minutes <= 0) return err("say how many minutes")
        val d = day
        when (h.trackingMode) {
            TrackingMode.MINUTES.ordinal -> {
                repo.addEffort(h, d, minutes)
                remember("minutes ${h.title}") { repo.removeEffort(h, d, minutes) }
            }
            TrackingMode.DONE.ordinal -> return checkHabit(JSONObject().put("habit", "h${h.id}").put("said", said), said)
            else -> return wrongKind(h, "log_minutes")
        }
        return ok("${h.title}: ${progress(h)}.")
    }

    private suspend fun tickStep(ref: String, stepRef: String, done: Boolean, said: String): JSONObject {
        val d = day
        val h = habit(ref, said, extra = { x -> decodeSteps(x.stepsJson, forDay = d).map { it.title } }) ?: return miss!!
        val steps = decodeSteps(h.stepsJson, forDay = d)
        if (steps.isEmpty()) return err("${h.title} has no steps; use check_habit")
        val i = pick(stepRef, steps.map { it.title })
            ?: return err("no step '$stepRef' in ${h.title}. Steps: ${steps.mapIndexed { n, s -> "${n + 1} ${s.title}" }.joinToString(", ")}")
        val already = steps[i].done == done
        if (!already) {
            if (done) repo.completeStep(h, i, d) else repo.toggleStep(h, i, d)
            remember("step ${steps[i].title}") { db.habitDao().getById(h.id)?.let { repo.toggleStep(it, i, d) } }
        }
        val left = decodeSteps(db.habitDao().getById(h.id)?.stepsJson, forDay = d).filter { !it.done }.map { it.title }
        val what = if (already) "${steps[i].title} was already ${if (done) "ticked" else "open"}, nothing changed" else "${steps[i].title} ${if (done) "ticked" else "unticked"}"
        return ok("${h.title}: $what. " + if (left.isEmpty()) "All steps done." else "Left: ${left.joinToString(", ")}.")
    }

    private suspend fun addHabit(a: JSONObject, heard: List<String>): JSONObject {
        val title = a.optString("title").trim()
        if (title.isEmpty()) return err("no title")
        val kind = when (a.optString("kind").trim().lowercase()) {
            "count" -> TrackingMode.COUNT
            "minutes" -> TrackingMode.MINUTES
            "check", "" -> TrackingMode.DONE
            else -> return err("kind must be check, count or minutes")
        }
        // Their own words, not the model's account of them: a yes, and the numbers they said.
        if (heard.isNotEmpty()) {
            if (!CONSENT.containsMatchIn(heard.last().lowercase())) return err("the user hasn't asked for a new habit. Ask them first, and for its daily target if it's counted or timed.")
            val said = heard.flatMap { numbers(it) }
            val target = a.optDouble("target", 0.0)
            if (kind != TrackingMode.DONE && target > 0 && target !in said) return err("the user didn't say a daily target of ${num(target)}. Ask them how many a day.")
            val doneNow = a.optDouble("done_today", 0.0)
            if (kind != TrackingMode.DONE && doneNow > 0 && doneNow !in said) return err("the user didn't say they did ${num(doneNow)}. Leave done_today out or ask.")
        }
        val all = habits()
        all.firstOrNull { it.title.equals(title, true) || matches(title, it.title) }?.let { return err("there is already a habit h${it.id} ${it.title}: use it") }
        if (!a.optBoolean("not_a_step")) {
            all.firstNotNullOfOrNull { h -> decodeSteps(h.stepsJson).withIndex().firstOrNull { (_, s) -> matches(title, s.title) || matches(s.title, title) }?.let { h to it } }
                ?.let { (h, s) -> return err("'$title' is step ${s.index + 1} (${s.value.title}) of h${h.id} ${h.title}: use tick_step. Only if the user wants a separate habit, call again with not_a_step=true.") }
        }
        val target = a.optDouble("target", 0.0)
        if (kind != TrackingMode.DONE && target <= 0) return err("a ${kindWord(kind)} habit needs a daily target: ask the user how many${if (kind == TrackingMode.MINUTES) " minutes" else ""} a day")
        val often = a.optString("how_often").trim()
        val (freq, oftenWords) = frequency(often)
        val draft = freq(
            HabitEntity(
                title = title,
                trackingMode = kind.ordinal,
                target = if (kind == TrackingMode.DONE) 1.0 else target,
                unit = if (kind == TrackingMode.COUNT) a.optString("unit").trim() else "",
                stepsJson = encodeSteps(strings(a.optJSONArray("steps")).map { HabitStep(it) }),
                countBehavior = CountBehavior.TARGETED.ordinal,
                createdAt = now(),
            ),
        )
        val id = repo.saveHabit(draft)
        val h = db.habitDao().getById(id) ?: return err("Meru couldn't save the habit")
        val doneNow = a.optDouble("done_today", 0.0)
        if (doneNow > 0) when (kind) {
            TrackingMode.DONE -> repo.completeCheckIn(h, day)
            else -> repo.addEffort(h, day, doneNow)
        }
        remember("add habit $title") { repo.hardDeleteHabit(id) }
        return ok(
            "New habit \"$title\": " + (if (kind == TrackingMode.DONE) "tick it off" else "${num(target)} ${unit(h)}") + ", $oftenWords." +
                (if (doneNow > 0) " Today: ${progress(h)}." else ""),
        ).put("id", "h$id")
    }

    private suspend fun updateHabit(a: JSONObject): JSONObject {
        val h = habit(a.optString("habit")) ?: return miss!!
        var u = h
        val changed = mutableListOf<String>()
        a.optString("title").trim().takeIf { it.isNotEmpty() && it != h.title }?.let { u = u.copy(title = it); changed += "renamed to \"$it\"" }
        if (a.has("target")) {
            val t = a.optDouble("target", 0.0)
            if (h.trackingMode == TrackingMode.DONE.ordinal) return err("${h.title} is ticked off, it has no target")
            if (t <= 0) return err("target must be more than 0")
            u = u.copy(target = t); changed += "target ${num(t)} ${unit(h)} a day"
        }
        a.optString("unit").trim().takeIf { it.isNotEmpty() && h.trackingMode == TrackingMode.COUNT.ordinal }?.let { u = u.copy(unit = it, unitLabel = null); changed += "counts $it" }
        a.optString("how_often").trim().takeIf { it.isNotEmpty() }?.let { w -> val (f, words) = frequency(w); u = f(u); changed += words }
        strings(a.optJSONArray("add_steps")).takeIf { it.isNotEmpty() }?.let { l -> u = u.copy(stepsJson = encodeSteps(decodeSteps(u.stepsJson) + l.map { HabitStep(it) })); changed += "steps added: ${l.joinToString(", ")}" }
        if (changed.isEmpty()) return err("nothing to change")
        repo.saveHabit(u)
        remember("change ${h.title}") { repo.saveHabit(h) }
        return ok("${u.title}: ${changed.joinToString("; ")}.")
    }

    // ---------------------------------------------------------------- tasks

    private suspend fun addTask(a: JSONObject): JSONObject {
        val title = a.optString("title").trim()
        if (title.isEmpty()) return err("no title")
        val (dueAt, allDay) = due(a, keep = null) ?: return miss!!
        var t = TaskEntity(
            title = title, dueAt = dueAt, allDay = allDay, priority = priority(a.optString("priority"), 1),
            checklistJson = encodeChecklist(strings(a.optJSONArray("checklist")).map { ChecklistItem(it) }),
            notes = a.optString("notes").trim(), reminderEnabled = dueAt != null && !allDay,
            remindBefore = if (dueAt != null && !allDay) before(a, dueAt, null) else null,
            createdAt = now(), updatedAt = now(),
        )
        val repeatWords = a.optString("repeat").trim()
        if (repeatWords.isNotEmpty()) {
            val r = RepeatParser.parse("x $repeatWords") ?: return err("Meru can't read the repeat '$repeatWords'. Ask the user to say it like 'every weekday' or 'every 2 weeks on Monday'.")
            t = r.repeat.applyTo(t)
        }
        val id = repo.saveTask(t)
        remember("add task $title") { repo.deleteTask(id) }
        val saved = db.taskDao().getById(id) ?: t
        val items = decodeChecklist(saved.checklistJson).size
        return ok(
            "Added \"$title\", ${whenOf(saved)}" + (TaskRepeat.words(saved)?.let { ", repeats $it" } ?: "") + reminderWords(saved) +
                (if (saved.priority != 1) ", ${priorityName(saved.priority)} priority" else "") + (if (items > 0) ", with $items checklist items" else "") + ".",
        ).put("id", "t$id")
    }

    private suspend fun updateTask(a: JSONObject): JSONObject {
        val t = task(a.optString("task")) ?: return miss!!
        var u = t
        val changed = mutableListOf<String>()
        a.optString("title").trim().takeIf { it.isNotEmpty() && it != t.title }?.let { u = u.copy(title = it); changed += "renamed to \"$it\"" }
        if (a.has("due_date") || a.has("due_time")) {
            val (d, allDay) = due(a, keep = t) ?: return miss!!
            u = u.copy(dueAt = d, allDay = allDay, reminderEnabled = d != null && !allDay,
                remindBefore = if (d != null && !allDay) before(a, d, t.remindBefore) else null)
            changed += "due ${whenOf(u)}" + reminderWords(u)
        }
        if (a.has("remind_before") && !a.has("due_date") && !a.has("due_time")) {
            val d = u.dueAt
            if (d == null || u.allDay) return err("\"${u.title}\" has no due time to remind before. Ask for one.")
            u = u.copy(remindBefore = before(a, d, t.remindBefore), reminderEnabled = true); changed += reminderWords(u).removePrefix(", ")
        }
        a.optString("priority").takeIf { it.isNotBlank() }?.let { u = u.copy(priority = priority(it, t.priority)); changed += "${priorityName(u.priority)} priority" }
        a.optString("notes").trim().takeIf { it.isNotEmpty() }?.let { u = u.copy(notes = it); changed += "note saved" }
        a.optString("repeat").trim().takeIf { it.isNotEmpty() }?.let { w ->
            if (w.equals("none", true)) { u = u.copy(recurrence = null, recurAfterDays = null); changed += "no longer repeats" }
            else { val r = RepeatParser.parse("x $w") ?: return err("Meru can't read the repeat '$w'"); u = r.repeat.applyTo(u); changed += "repeats ${r.repeat.words()}" }
        }
        val stageWord = a.optString("stage").trim()
        val stage = if (stageWord.isEmpty()) null else Stages.ordered(db.stageDao().getAll()).firstOrNull { it.name.equals(stageWord, true) }
            ?: return err("no stage '$stageWord'. Stages: ${Stages.ordered(db.stageDao().getAll()).joinToString { it.name }}")
        if (u != t) { repo.saveTask(u.copy(updatedAt = now())) }
        if (stage != null) { repo.setTaskStage(t.id, stage.id); changed += "moved to ${stage.name}" }
        val items = strings(a.optJSONArray("add_checklist"))
        if (items.isNotEmpty()) { repo.addChecklistItems(t.id, items); changed += "added ${items.joinToString(", ")} to the checklist" }
        if (changed.isEmpty()) return err("nothing to change")
        remember("change ${t.title}") {
            if (stage != null) repo.setTaskStage(t.id, Stages.of(t, db.stageDao().getAll()))
            db.taskDao().upsert(t)
        }
        return ok("\"${u.title}\": ${changed.joinToString("; ")}.")
    }

    private suspend fun completeTask(ref: String, said: String): JSONObject {
        val t = task(ref, openOnly = true) ?: return miss!!
        val items = decodeChecklist(t.checklistJson)
        if (!saidFits(said, listOf(t.title) + items.map { it.title })) return mismatch(said, t.title, "task")
        // "Got the milk and eggs" names items inside the task, not the task.
        val named = items.withIndex().filter { (_, c) -> !c.done && saidFits(said, listOf(c.title)) }
        if (named.isNotEmpty() && !saidFits(said, listOf(t.title))) {
            return err("they named items in \"${t.title}\" (${named.joinToString { (i, c) -> "${i + 1} ${c.title}" }}): tick those with tick_checklist_item, don't complete the task")
        }
        val done = repo.completeTasks(setOf(t.id))
        remember("complete ${t.title}") { repo.undoTaskCompletion(done.ifEmpty { setOf(t.id) }) }
        val left = items.count { !it.done }
        val next = repo.nextOf(t.id)
        return ok("Done: \"${t.title}\"." + (if (left > 0) " ($left checklist items were still open.)" else "") + (next?.let { " Next one: ${whenOf(it)}." } ?: ""))
    }

    private suspend fun tickItem(ref: String, itemRef: String, done: Boolean, said: String): JSONObject {
        val t = task(ref) ?: return miss!!
        val items = decodeChecklist(t.checklistJson)
        if (items.isEmpty()) return err("\"${t.title}\" has no checklist")
        if (!saidFits(said, listOf(t.title) + items.map { it.title })) return mismatch(said, t.title, "task")
        val i = pick(itemRef, items.map { it.title })
            ?: return err("no item '$itemRef'. Items: ${items.mapIndexed { n, c -> "${n + 1} ${c.title}" }.joinToString(", ")}")
        val already = items[i].done == done
        if (!already) {
            repo.toggleChecklistItem(t.id, i, items[i].title)
            remember("item ${items[i].title}") { repo.toggleChecklistItem(t.id, i, items[i].title) }
        }
        val after = decodeChecklist(db.taskDao().getById(t.id)?.checklistJson).filter { !it.done }.map { it.title }
        val what = if (already) "${items[i].title} was already ${if (done) "ticked" else "open"}, nothing changed" else "${items[i].title} ${if (done) "ticked" else "unticked"}"
        return ok("\"${t.title}\": $what. " + if (after.isEmpty()) "Every item is ticked: ask if the task itself is done." else "Left: ${after.joinToString(", ")}.")
    }

    private suspend fun undoLast(): JSONObject {
        val (label, back) = undo.lastOrNull() ?: return err("nothing to undo")
        back()
        undo.removeLast()
        return ok("Undone ($label).")
    }

    // ---------------------------------------------------------------- the day log and notes

    private fun hhmm(ms: Long) = LocalTime.ofInstant(Instant.ofEpochMilli(ms), zone).format(DateTimeFormatter.ofPattern("HH:mm"))

    private suspend fun addNote(a: JSONObject): JSONObject {
        val text = a.optString("text").trim().take(1000)
        if (text.isEmpty()) return err("no text")
        val about = a.optString("about").trim()
        val habitId = about.takeIf { it.startsWith("h") }?.let { habit(it)?.id ?: return miss!! }
        val taskId = about.takeIf { it.startsWith("t") }?.let { task(it)?.id ?: return miss!! }
        val id = repo.addNote(NoteEntity(text = text, habitId = habitId, taskId = taskId, createdAt = now()))
        remember("add note") { repo.deleteNote(id) }
        return ok("Noted.").put("id", "n$id")
    }

    private fun remember(label: String, back: suspend () -> Unit) {
        undo.addLast(label to back)
        while (undo.size > 30) undo.removeFirst()
    }

    // ---------------------------------------------------------------- finding things

    /** Why the last lookup failed, for the caller to return as is. */
    private var miss: JSONObject? = null

    /**
     * The habit the voice picked, checked against the user's own words: "15 squats" must not
     * quietly land on Pushups. A count's unit counts as a name ("2 glasses" is Drink water).
     */
    private suspend fun habit(ref: String, said: String = "", extra: (HabitEntity) -> List<String> = { emptyList() }): HabitEntity? {
        val all = habits()
        val h = resolve(ref, all, { "h${it.id}" }, { it.title }, "habit") ?: return null
        val names = listOf(h.title) + (if (h.trackingMode == TrackingMode.COUNT.ordinal) listOf(unit(h)) else emptyList()) + extra(h)
        if (saidFits(said, names)) return h
        miss = mismatch(said, h.title, "habit", all.firstOrNull { it.id != h.id && saidFits(said, listOf(it.title, unit(it))) })
        return null
    }

    private suspend fun task(ref: String, openOnly: Boolean = false): TaskEntity? {
        val all = db.taskDao().observeAll().first().filter { !openOnly || !it.done }
        return resolve(ref, all, { "t${it.id}" }, { it.title }, if (openOnly) "open task" else "task")
    }

    private fun <T> resolve(ref: String, all: List<T>, id: (T) -> String, title: (T) -> String, what: String): T? {
        val r = ref.trim()
        all.firstOrNull { id(it).equals(r, true) }?.let { return it }
        all.firstOrNull { title(it).equals(r, true) }?.let { return it }
        val hits = all.filter { matches(r, title(it)) }
        if (hits.size == 1) return hits[0]
        miss = if (hits.isEmpty()) err("no $what called '$r'. There are: ${all.take(12).joinToString { "${id(it)} ${title(it)}" }}")
        else err("'$r' matches several: ${hits.take(6).joinToString { "${id(it)} ${title(it)}" }}. Ask which one.")
        return null
    }

    private fun mismatch(said: String, title: String, what: String, other: HabitEntity? = null) = err(
        "the user said '$said' but that $what is '$title'. Don't log it somewhere else. " +
            (other?.let { "Did they mean h${it.id} ${it.title}? " } ?: "") +
            "Ask which existing habit they mean. Use find before offering to create anything.",
    )

    private fun wrongKind(h: HabitEntity, tool: String) = err(
        "${h.title} is a ${kindName(h)} habit" + when (h.trackingMode) {
            TrackingMode.COUNT.ordinal -> " (${unit(h)}); use add_count"
            TrackingMode.MINUTES.ordinal -> "; use log_minutes"
            else -> "; use check_habit"
        } + ", not $tool",
    )

    // ---------------------------------------------------------------- dates

    /** Due date and time from the model's YYYY-MM-DD and HH:MM, refusing what has passed. */
    private fun due(a: JSONObject, keep: TaskEntity?): Pair<Long?, Boolean>? {
        val ds = a.optString("due_date").trim()
        val ts = a.optString("due_time").trim()
        val keptDate = keep?.dueAt?.let { localDate(it) }
        var date = if (ds.isEmpty()) keptDate else runCatching { LocalDate.parse(ds) }.getOrNull()
            ?: run { miss = err("due_date must be YYYY-MM-DD"); return null }
        val time = if (ts.isEmpty()) keep?.takeIf { !it.allDay && ds.isEmpty() }?.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
        else clock(ts) ?: run { miss = err("due_time must be HH:MM"); return null }
        if (time != null && date == null) date = today
        if (date == null) return null to false
        if (date < today) { miss = err("$date has passed (today is $today). Check the date with the user."); return null }
        val nowTime = Instant.ofEpochMilli(now()).atZone(zone).toLocalTime()
        if (date == today && time != null && time < nowTime) {
            miss = err("$time today has already passed (it's ${nowTime.withSecond(0).withNano(0)}). Ask: tomorrow, or a later time?"); return null
        }
        val at = if (time != null) date.atTime(time) else date.atStartOfDay()
        return at.atZone(zone).toInstant().toEpochMilli() to (time == null)
    }

    private fun localDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    /**
     * Minutes before a timed due time to remind. What the user said ([a] remind_before, 0 = at the
     * time), else what the task had, else 10: something at 3 reminds at 2:50 unless told otherwise.
     * Too close to now to remind earlier: at the time.
     */
    private fun before(a: JSONObject, due: Long, had: Int?): Int {
        val asked = if (a.has("remind_before")) a.optInt("remind_before", DEFAULT_BEFORE).coerceIn(0, 24 * 60) else null
        val m = asked ?: had ?: DEFAULT_BEFORE
        return if (due - m * 60_000L <= now()) 0 else m
    }

    /** ", I'll remind you at 14:50 (10 minutes before)", for the voice to say. */
    private fun reminderWords(t: TaskEntity): String {
        val due = t.dueAt ?: return ""
        if (t.allDay || !t.reminderEnabled) return ""
        val m = t.remindBefore ?: 0
        val at = LocalTime.ofInstant(Instant.ofEpochMilli(due - m * 60_000L), zone).format(DateTimeFormatter.ofPattern("HH:mm"))
        return if (m == 0) ", reminder at $at" else ", reminder at $at ($m minutes before)"
    }

    private fun whenOf(t: TaskEntity): String {
        val at = t.dueAt ?: return "no date"
        val d = localDate(at)
        val dayWords = when (d) {
            today -> "today"
            today.plusDays(1) -> "tomorrow"
            today.minusDays(1) -> "yesterday"
            else -> d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "EEE d MMM" else "EEE d MMM yyyy", Locale.ENGLISH))
        }
        return dayWords + if (t.allDay) "" else " at " + Instant.ofEpochMilli(at).atZone(zone).toLocalTime().format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
    }

    /** "every day", "weekdays", "every other day", "3 times a week": what Meru's habit schedule can hold. */
    private fun frequency(words: String): Pair<(HabitEntity) -> HabitEntity, String> {
        val w = words.lowercase()
        Regex("(\\d+|one|two|three|four|five|six) times? (a|per) week").find(w)?.let { m ->
            val n = numbers(m.groupValues[1]).firstOrNull()?.toInt() ?: 3
            return { h: HabitEntity -> h.copy(frequencyMode = FrequencyMode.WEEKLY.ordinal, timesPerWeek = n) } to "$n times a week"
        }
        Regex("every (other|second|\\d+) days?").find(w)?.let { m ->
            val n = if (m.groupValues[1] == "other" || m.groupValues[1] == "second") 2 else m.groupValues[1].toInt()
            return { h: HabitEntity -> h.copy(frequencyMode = FrequencyMode.INTERVAL.ordinal, intervalDays = n) } to "every $n days"
        }
        if (w.contains("weekday")) return { h: HabitEntity -> h.copy(frequencyMode = FrequencyMode.WEEKDAYS.ordinal, weekdays = "1,2,3,4,5") } to "on weekdays"
        return { h: HabitEntity -> h.copy(frequencyMode = FrequencyMode.DAILY.ordinal) } to
            if (w.isBlank() || w.contains("day")) "every day" else "every day (Meru couldn't read '$words'; change it in the app)"
    }

    // ---------------------------------------------------------------- words

    private fun saidFits(said: String, names: List<String>): Boolean {
        val sw = words(said).filter { it !in STOP && it.toDoubleOrNull() == null }
        if (sw.isEmpty()) return true
        val nw = names.flatMap { words(it) }.filter { it !in STOP }
        return sw.any { w -> nw.any { n -> same(w, n) } }
    }

    private fun matches(q: String, title: String): Boolean {
        val qw = words(q).filter { it !in STOP }
        val tw = words(title)
        if (qw.isEmpty()) return false
        return qw.all { w -> tw.any { t -> same(w, t) } }
    }

    private fun same(w: String, t: String) = t == w || (w.length >= 4 && t.length >= 4 && (t.startsWith(w.take(5)) || w.startsWith(t.take(5))))

    private fun pick(ref: String, titles: List<String>): Int? {
        ref.trim().toIntOrNull()?.let { n -> return (n - 1).takeIf { it in titles.indices } }
        titles.indexOfFirst { it.equals(ref.trim(), true) }.takeIf { it >= 0 }?.let { return it }
        return titles.indexOfFirst { matches(ref, it) }.takeIf { it >= 0 }
    }

    private fun kindName(h: HabitEntity) = when (h.trackingMode) {
        TrackingMode.COUNT.ordinal -> "count"
        TrackingMode.MINUTES.ordinal -> "minutes"
        else -> "check"
    }

    private fun kindWord(k: TrackingMode) = if (k == TrackingMode.MINUTES) "minutes" else "count"

    private fun ok(say: String) = JSONObject().put("ok", true).put("say", say)
    private fun err(msg: String) = JSONObject().put("error", msg)

    companion object {
        /** Minutes before a timed task or event that Meru reminds, unless the user says otherwise. */
        const val DEFAULT_BEFORE = 10
        private const val MAX_TEXT = 1_000
        private const val MAX_ANSWER = 8_000

        private val STOP = setOf(
            "the", "a", "an", "my", "to", "for", "of", "and", "habit", "task", "i", "did", "do", "done", "went", "go", "some", "today",
            "just", "finished", "made", "make", "got", "had", "have", "it", "this", "that", "with", "on", "in", "at",
        )
        private val CONSENT = Regex("\\b(yes|yeah|yep|sure|ok|okay|please|create|make|add|new|start|track|set (it )?up|go ahead|do it|habit)\\b")
        private val SMALL = listOf(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
            "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
        )
        private val TENS = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)

        private fun words(s: String) = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }

        fun num(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else String.format(Locale.ENGLISH, "%.1f", d)

        fun clock(s: String): LocalTime? = Regex("(\\d{1,2}):(\\d{2})").matchEntire(s.trim())?.let {
            runCatching { LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }.getOrNull()
        }

        fun strings(a: JSONArray?): List<String> = (0 until (a?.length() ?: 0)).mapNotNull { a?.optString(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }

        fun priority(s: String, fallback: Int) = when (s.trim().lowercase()) { "high" -> 2; "medium" -> 1; "low" -> 0; else -> fallback }

        fun priorityName(p: Int) = when (p) { 2 -> "high"; 0 -> "low"; else -> "medium" }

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
    }
}
