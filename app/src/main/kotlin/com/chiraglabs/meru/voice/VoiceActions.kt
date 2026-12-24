package com.chiraglabs.meru.voice

import androidx.room.withTransaction
import com.chiraglabs.meru.live.BookTask
import com.chiraglabs.meru.live.DatesDesk
import com.chiraglabs.meru.live.EventBook
import com.chiraglabs.meru.live.EventCard
import com.chiraglabs.meru.live.HabitCreation
import com.chiraglabs.meru.live.Notes
import com.chiraglabs.meru.live.Outcome
import com.chiraglabs.meru.live.TaskBook
import com.chiraglabs.meru.live.VoiceEvents
import com.chiraglabs.meru.live.SaidWords
import com.chiraglabs.meru.data.Lead
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.AFTER_NUDGE_MINUTES
import com.chiraglabs.meru.data.ChecklistItem
import com.chiraglabs.meru.data.CountBehavior
import com.chiraglabs.meru.data.AFTER_NUDGE_MINUTES
import com.chiraglabs.meru.data.NUDGE_NORMAL
import com.chiraglabs.meru.data.NUDGE_QUIET
import com.chiraglabs.meru.data.NoteEntity
import com.chiraglabs.meru.data.DayRows
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitStep
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.RepeatParser
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.STAGE_DONE
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.Stages
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TaskRepeat
import com.chiraglabs.meru.data.taskTitle
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.decodeChecklist
import com.chiraglabs.meru.data.decodeSteps
import com.chiraglabs.meru.data.encodeChecklist
import com.chiraglabs.meru.data.encodeSteps
import com.chiraglabs.meru.ui.habits.windowStart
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
 * - a new habit needs the user's request and the target they said (`heard`, their transcribed words);
 * - a name that is really a step goes to the step; named checklist items are ticked, not the task;
 * - dates and times that have passed are refused, and ambiguous names get one question;
 * - every change can be undone.
 *
 * Ids are short and typed: "h12" a habit, "t5" a task, "e3" an event. Events follow the rules in
 * [VoiceEvents], over the calendars shown in Meru. Undo is one list for all of them.
 */
class VoiceActions(
    private val repo: Repository,
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val timer: VoiceTimer? = null,
    /** The usual reminder; null until the person has picked one. */
    private val usual: suspend () -> Int? = { null },
    /** The calendars shown in Meru. Without one, the event actions say so. */
    book: EventBook? = null,
    is24: () -> Boolean = { false },
    /** The first event reference; Meru starts each time somewhere else, so an old one never fits. */
    firstRef: Int = 1,
    /** Dates to look at before they are added: one for the whole app, so the sheet finds them. */
    private val desk: DatesDesk = DatesDesk(),
    /** Planning a day or a week. Without it, voice can't plan. */
    private val plan: VoicePlan? = null,
) {
    private val lock = Mutex()
    /** The way back for each change; it answers with its own words, or null for the usual ones. */
    private val undo = ArrayDeque<Pair<String, suspend () -> JSONObject?>>()
    private val wording = PhoneWording(now, { zone }, is24)
    private val events: VoiceEvents? = book?.let { VoiceEvents(it, EventTasks(), wording, now, zone, usual, firstRef, desk) }

    /** Meru Live starts anew: a suggestion and a stopped timer from before are over. */
    suspend fun newConversation() = lock.withLock { plan?.end(); stopped = null; liveLog.newConversation() }

    /** What they said lately, the current sentence last: what a day the voice sends is held against. */
    private var said = emptyList<String>()

    private val liveLog = LiveLog(repo, db, now, zone, ::remember) { sent, waking -> SpokenDay.of(sent, said, today, waking) }

    /** One action. [args] as the model sent them; [heard] = what the user actually said lately, newest last. */
    suspend fun call(name: String, rawArgs: JSONObject, heard: List<String> = emptyList()): JSONObject = lock.withLock {
        // No text argument is longer than a long note; an error that echoes one stays small too.
        val args = JSONObject().apply { rawArgs.keys().forEach { k -> val v = rawArgs.opt(k); put(k, if (v is String && v.length > MAX_TEXT && k != "notes") v.take(MAX_TEXT) else v) } }
        val current = heard.lastOrNull().orEmpty()
        val spoken = current.ifBlank { args.optString("said") }
        said = heard.dropLast(1) + spoken
        // A model may verify today's list between asking about a meal and routing the answer.
        if (name !in setOf(VoiceContract.LOG_DAY, VoiceContract.CHECK_HABIT, VoiceContract.ADD_HABIT,
                VoiceContract.GET_TODAY, VoiceContract.FIND, VoiceContract.REPORT, VoiceContract.GET_STATS, VoiceContract.FIND_EVENTS, VoiceContract.FOLLOW_CALENDAR, VoiceContract.PLAN)) liveLog.clear()
        val out = runCatching {
            when (name) {
                VoiceContract.BRIEF -> JSONObject().put("brief", brief())
                VoiceContract.GET_TODAY -> today()
                VoiceContract.GET_STATS -> stats(args.optString("span"), args.optString("habit"))
                VoiceContract.REPORT -> Reports(reportData(), now(), zone).run(args)
                VoiceContract.FIND -> find(args.optString("query"), args.optBoolean("finished"))
                VoiceContract.CHECK_HABIT -> checkHabit(args, spoken, current.isNotBlank())
                VoiceContract.ADD_COUNT -> sameDrink(args, args.optString("habit"), args.optDouble("amount", 1.0), spoken, filed = true)
                    ?: addCount(args, args.optString("habit"), args.optDouble("amount", 1.0), args.optString("said"), spoken)
                VoiceContract.LOG_MINUTES -> logMinutes(args, args.optDouble("minutes", 0.0), args.optString("said"), spoken)
                VoiceContract.TICK_STEP -> tickStep(args)
                VoiceContract.ADD_HABIT -> liveLog.answerCreate(args, current) ?: run {
                    liveLog.clear()
                    addHabit(args, heard)
                }
                VoiceContract.UPDATE_HABIT -> updateHabit(args, current)
                VoiceContract.START_TIMER -> startTimer(args, spoken)
                VoiceContract.STOP_TIMER -> stopTimer(args, spoken)
                VoiceContract.PAUSE_TIMER -> pauseTimer()
                VoiceContract.RESUME_TIMER -> resumeTimer()
                VoiceContract.PAUSE_HABIT -> pauseHabit(args)
                VoiceContract.RESUME_HABIT -> resumeHabit(args.optString("habit"))
                VoiceContract.DELETE_HABIT -> deleteHabit(args, heard)
                VoiceContract.ADD_TASK -> tooLong(args) ?: twin(args, heard) ?: addTask(args, spoken, heard).also { made(it, args, spoken) }
                VoiceContract.UPDATE_TASK -> tooLong(args) ?: updateTask(args, spoken, heard)
                VoiceContract.COMPLETE_TASK -> completeTask(args.optString("task"), args.optString("said"))
                VoiceContract.TICK_CHECKLIST_ITEM -> tickItem(args.optString("task"), args.optString("item"), args.optBoolean("done", true), args.optString("said"))
                VoiceContract.DELETE_TASK -> deleteTask(args.optString("task"), spoken)
                VoiceContract.UNDO -> undoLast()
                VoiceContract.FIND_EVENTS -> events?.find(args, heard) ?: noCalendar()
                VoiceContract.ADD_EVENTS -> events?.add(args, heard)?.let(::keep) ?: noCalendar()
                VoiceContract.UPDATE_EVENT -> events?.change(args, heard)?.let(::keep) ?: noCalendar()
                VoiceContract.ANSWER_EVENT -> args.optString("id").let { id -> plan?.takeIf { it.owns(id) }?.answer(id) ?: events?.answer(args) }?.let(::keep) ?: noCalendar()
                VoiceContract.PLAN -> plan?.run(args, heard)?.let(::keep) ?: err("this Meru can't plan by voice")
                VoiceContract.FOLLOW_CALENDAR -> events?.follow(args, heard)?.let(::keep) ?: noCalendar()
                VoiceContract.LOG_DAY -> countedDrink(args, spoken) ?: liveLog.run(args, spoken, hasTranscript = current.isNotBlank())
                VoiceContract.ADD_NOTE -> addNote(args)
                else -> err("unknown action $name")
            }
        }.getOrElse { err("Meru couldn't do that: ${(it.message ?: it.javaClass.simpleName).take(200)}") }
        // The sheet can outlast the session these came from.
        if (out.optBoolean("dates")) desk.act = { action, a -> call(action, a) }
        // Everything Meru Live gets is re-read on every later turn: a runaway answer is refused, not sent.
        if (out.toString().length > MAX_ANSWER) err("that answer would be too long; ask for less") else out
    }

    // ---------------------------------------------------------------- reading

    /** Read once per question; the engine never sees the database itself. */
    private suspend fun reportData() = ReportData(
        habits = repo.allHabits.first(), completions = repo.completions.first(), sessions = repo.effortSessions.first(),
        counts = repo.countEvents.first(), tasks = db.taskDao().observeAll().first(), taskDone = repo.taskCompletions.first(),
        tags = repo.tags.first(), taskTags = repo.taskTagCrossRefs.first(), book = repo.planBook.first(),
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
            sessions = repo.effortSessions.first(),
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

    private suspend fun rows(d: Long = day) = DayRows.build(
        today = d,
        habits = habits(),
        completions = db.habitDao().observeAllCompletions().first(),
        countEvents = db.countEventDao().observeAll().first(),
    )

    private fun unit(h: HabitEntity) = h.unitLabel?.takeIf { it.isNotBlank() } ?: h.unit.ifBlank { if (h.trackingMode == TrackingMode.MINUTES.ordinal) "minutes" else "times" }

    /** Today's progress in words, or yesterday's, from the same rows the habit cards draw. */
    private suspend fun progress(h: HabitEntity, d: Long = day): String {
        val r = rows(d).firstOrNull { it.habit.id == h.id } ?: return "not on today"
        if (d != day) return when {
            r.isAccumulating -> "${num(r.todayCount)} ${unit(h)} yesterday"
            h.trackingMode == TrackingMode.DONE.ordinal -> if (db.habitDao().completionForDay(h.id, d) != null) "done yesterday" else "not done yesterday"
            else -> "${num(r.todayEffort)} of ${num(r.effectiveTarget)} ${unit(h)} yesterday" + if (r.doneToday) ", done that day" else ""
        }
        return when {
            r.steps.isNotEmpty() -> "${r.steps.count { it.done }} of ${r.steps.size} steps"
            r.isAccumulating -> "${num(r.todayCount)} ${unit(h)} today"
            h.trackingMode == TrackingMode.DONE.ordinal -> if (r.doneToday) "done" else "to do"
            else -> "${num(r.todayEffort)} of ${num(r.effectiveTarget)} ${unit(h)}"
        } + if (r.doneToday && h.trackingMode != TrackingMode.DONE.ordinal) ", done for today" else ""
    }

    /** The short start-of-session picture: ids, names, progress, steps, open items. Re-read every turn, so small. */
    fun openPlan(): String = plan?.waiting().orEmpty()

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
        val timerWords = timer?.current()?.let { "${it.title} ${if (it.paused) "paused" else "running"}" } ?: "none"
        return "Habits: ${hs.ifBlank { "none" }}. Timer: $timerWords. Due now: ${ts.ifBlank { "nothing" }}" +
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
        t.durationMinutes?.let { o.put("minutes", it) }
        TaskRepeat.words(t)?.let { o.put("repeat", it) }
        repo.getTagsForTask(t.id).takeIf { it.isNotEmpty() }?.let { tags -> o.put("tags", JSONArray(tags.map { it.name })) }
        decodeChecklist(t.checklistJson).takeIf { it.isNotEmpty() }?.let { l -> o.put("checklist", JSONArray(l.mapIndexed { i, c -> "${i + 1} ${c.title}${if (c.done) " ✓" else ""}" })) }
        return o
    }

    /** What the habit or task with this id is called. */
    suspend fun title(id: String): String? = id.trim().drop(1).toLongOrNull()?.let { n -> if (id.trim().startsWith("t", true)) db.taskDao().getById(n)?.title else db.habitDao().observeAllIncludingDeleted().first().firstOrNull { it.id == n }?.title }

    /**
     * Habits and tasks whose names hold [query]. A finished task comes only when they ask for one ([finished], and
     * their words speak of it) or when no open one fits, so nobody is asked to choose between the two.
     */
    private suspend fun find(query: String, finished: Boolean): JSONObject {
        val q = query.trim()
        if (q.isEmpty()) return err("say what to look for")
        val out = JSONArray()
        val hs = db.habitDao().observeAllIncludingDeleted().first().filter { !it.deleted && matches(q, it.title) }
        hs.forEach {
            val o = JSONObject().put("id", "h${it.id}").put("habit", it.title)
            if (it.pausedAt != null) o.put("paused", true).put("progress", "paused") else o.put("progress", progress(it))
            out.put(o)
        }
        val (over, open) = db.taskDao().observeAll().first().filter { t -> matches(q, t.title) || decodeChecklist(t.checklistJson).any { matches(q, it.title) } }.partition { it.done }
        // Asked now, or a sentence ago.
        val words = said.takeLast(2).filter { it.isNotBlank() }
        val wanted = finished && (words.isEmpty() || words.any(::asksFinished))
        val last = over.sortedByDescending { it.completedAt ?: 0L }
        val shown = (if (wanted) last.ifEmpty { open } else open.ifEmpty { if (hs.isEmpty()) last else emptyList() }).take(10)
        var room = NOTE_SHOWN
        shown.forEach { t ->
            out.put(taskJson(t).put("done", t.done).apply {
                // Whole or not at all: summing up half of a note would lose the other half.
                val size = JSONObject.quote(t.notes).length
                if (t.notes.isNotBlank()) if (size <= room) { put("notes", t.notes); room -= size } else put("long_notes", true)
            })
        }
        // Said plainly, so "create a new Lunch habit and mark it done" hears Lunch is done
        // instead of an offer to make a second one (phone eval, 18 Dec 2026).
        val done = rows().filter { r -> r.doneToday && hs.any { it.id == r.habit.id } }.map { it.habit.title }
        return JSONObject().put("matches", out).put("count", out.length())
            .apply { if (wanted && last.isNotEmpty() && open.isNotEmpty()) put("also_open", named(open)) else if (finished && !wanted && open.isNotEmpty() && last.isNotEmpty()) put("finished_too", named(last)) }
            .apply { if (done.isNotEmpty()) put("say", "${done.joinToString(", ")} already checked off today. Nothing to create.") }
    }

    // ---------------------------------------------------------------- habits

    /** When something was done: its day and the time if they said one. [lastNight]: after midnight, and still that day's. */
    private inner class Done(val day: Long, val at: Long?, val lastNight: Boolean = false) {
        val past = day != this@VoiceActions.day
        /** A day that is over, named by them. */
        val named = past && !lastNight
    }

    /** Where Meru itself puts [h] done at [t], or just now, when they named no day. Null: on the day sent. */
    private suspend fun lastNights(h: HabitEntity, sent: LocalDate, t: LocalTime?): Done? {
        fun on(d: LocalDate) = t?.let { d.atTime(it).atZone(zone).toInstant().toEpochMilli() }
        val words = said.lastOrNull().orEmpty()
        if (SpokenDay.isNamed(words)) return null
        // "I read this morning." "How long?" "Twenty minutes": the day was in the sentence that named the habit.
        fun about(s: String) = words(h.title).filter { it !in STOP }.any { n -> words(s).any { same(it, n) } }
        val before = said.dropLast(1).lastOrNull().orEmpty()
        if (!about(words) && about(before) && SpokenDay.namesToday(before)) return null
        // "Last night at one" was after midnight.
        if (sent != today && (t == null || SpokenDay.notThatNight(words, sent, t, today) == null)) return null
        val at = on(today)?.takeIf { it <= now() }
        // "At nine", said at half past midnight, is the evening just over.
        if (t != null && at == null && t.hour < 12) return null
        val day = repo.logDay(h, at ?: now()).takeIf { it.lastNight }?.day ?: return null
        return Done(day, at ?: on(today.minusDays(1)), lastNight = true)
    }

    /** The day the voice sent for [h], today when it sent none, and the time. Null, with the reason in [miss], when it can't go there. */
    private suspend fun doneOn(h: HabitEntity, a: JSONObject): Done? {
        val on = SpokenDay.of(a.optString("date"), said, today)
        val raw = a.optString("at").trim()
        val t = if (raw.isEmpty()) null else clock(raw)
        val at = t?.let { on.date.atTime(it).atZone(zone).toInstant().toEpochMilli() }
        val d = on.date.atStartOfDay(zone).toInstant().toEpochMilli()
        if (on.error == null && raw.isEmpty() == (t == null)) lastNights(h, on.date, t)?.let { return it }
        miss = err(on.error ?: when {
            raw.isNotEmpty() && t == null -> "at must be HH:MM"
            at != null && at > now() -> "$raw is later than now; ask when they did it"
            else -> t?.let { SpokenDay.notThatNight(said.last(), on.date, it, today) } ?:
                if (d == day || Schedule.startOfDayMillis(h.createdAt) <= d) return Done(d, at)
                else "${h.title} was only added today, so yesterday can't be logged on it. Nothing was saved; tell them"
        })
        return null
    }

    private suspend fun checkHabit(args: JSONObject, spoken: String, hasTranscript: Boolean): JSONObject {
        val done = args.optBoolean("done", true)
        if (!done && spoken.isNotBlank() &&
            !Regex("""\b(uncheck|untick|undo|reopen|clear|remove|reverse|not done|didn't|did not|mark .*open)\b""",
                RegexOption.IGNORE_CASE).containsMatchIn(spoken)) return err("Ask before removing a check-off.")
        if (done) liveLog.answerCheck(args, spoken, hasTranscript)?.let { return it }
        val h = habit(args.optString("habit"), args.optString("said")) ?: return miss!!
        if (done) liveLog.fromCheck(h, args, spoken, hasTranscript)?.let { return it }
        liveLog.clear()
        // "I had lunch at 3", said at 10 pm: done at 15:00, not at the moment it was said.
        val on = doneOn(h, args) ?: return miss!!
        val d = on.day
        val at = on.at
        val before = db.habitDao().completionForDay(h.id, d)
        val steps = decodeSteps(h.stepsJson, forDay = d)
        // The steps themselves are only kept for today. Yesterday's routine is one tick, as in Log a past day.
        if (steps.isNotEmpty() && !on.named) return wholeRoutine(h, steps, done, d)
        val sessions = db.effortSessionDao().getSessionsForDayAndSource(h.id, d, com.chiraglabs.meru.data.EffortSource.CHECKIN.ordinal)
        if (done && before != null && (on.named || before.value >= maxOf(h.target, 1.0) || !on.past && rowDone(h))) {
            if (at != null && sessions.size == 1 && sessions.single().startedAt != at &&
                Regex("""\b(actually|change|correct|move|instead)\b""", RegexOption.IGNORE_CASE).containsMatchIn(spoken)) {
                val original = sessions.single()
                repo.retimeCheck(original.id, at, now())
                remember("change ${h.title} time") { repo.retimeCheck(original.id, original.startedAt, now()) }
                return ok("${h.title} check-off moved to ${hhmm(at)}.")
            }
            return ok(if (on.past) "${h.title} was already done yesterday. Nothing changed." else "${h.title} is already done. Nothing changed.").put("changed", false)
        }
        if (!done && before == null) return ok(if (on.past) "${h.title} wasn't done yesterday. Nothing changed." else "${h.title} is already open. Nothing changed.").put("changed", false)
        if (done) {
            if (before == null) repo.completeCheckIn(h, d, at ?: now(), timeSaid = at != null || !on.named) else repo.toggleCheckIn(h, d)
        } else repo.removeCheckIn(h, d)
        remember("check ${h.title}") {
            val fresh = db.habitDao().getById(h.id) ?: return@remember
            if (before == null) repo.removeCheckIn(fresh, d) else {
                db.habitDao().upsertCompletion(before)
                if (!done) sessions.forEach { db.effortSessionDao().insert(it) }
            }
        }
        if (on.lastNight && done) return ok("${h.title} checked off for yesterday, at ${hhmm(at ?: now())}.")
        return ok("${h.title}: ${progress(h, d)}" + (at?.takeIf { done && before == null }?.let { (if (on.past) "" else ",") + " at ${hhmm(it)}" } ?: "") + ".")
    }

    /** "I finished my morning routine": every step still open, as the app's own tick does. */
    private suspend fun wholeRoutine(h: HabitEntity, steps: List<HabitStep>, done: Boolean, d: Long): JSONObject {
        val asked = steps.filter { it.appliesOn(d) }
        if (asked.isEmpty()) return err("${h.title} has no steps today.")
        if (asked.all { it.done } == done && (done || asked.none { it.done })) {
            return ok("${h.title} is already ${if (done) "done" else "open"}${forDay(d)}. Nothing changed.").put("changed", false)
        }
        val before = db.habitDao().completionForDay(h.id, d)
        val source = com.chiraglabs.meru.data.EffortSource.CHECKIN.ordinal
        val sessions = db.effortSessionDao().getSessionsForDayAndSource(h.id, d, source)
        // toggleAllSteps finishes a part-done routine; only a full one is cleared by it.
        repo.toggleAllSteps(h, d)
        if (!done && asked.any { !it.done }) db.habitDao().getById(h.id)?.let { repo.toggleAllSteps(it, d) }
        remember("check ${h.title}") {
            db.withTransaction {
                val fresh = db.habitDao().getById(h.id) ?: return@withTransaction
                db.habitDao().upsert(fresh.copy(stepsJson = h.stepsJson))
                repo.removeCheckIn(fresh, d)
                before?.let { db.habitDao().upsertCompletion(it) }
                sessions.forEach { db.effortSessionDao().insert(it) }
            }
        }
        val n = asked.count { it.done != done }
        return ok(if (done) "${h.title} done${forDay(d)}: $n ${if (n == 1) "step" else "steps"} ticked." else "${h.title} is open again${forDay(d)}.")
    }

    private fun forDay(d: Long) = if (d == day) "" else " for yesterday"

    private suspend fun rowDone(h: HabitEntity) = rows().firstOrNull { it.habit.id == h.id }?.doneToday == true

    private suspend fun addCount(a: JSONObject, ref: String, amount: Double, said: String, spoken: String, filed: Boolean = false): JSONObject {
        val h = habit(ref, said) ?: return miss!!
        if (h.trackingMode != TrackingMode.COUNT.ordinal) return wrongKind(h, "add_count")
        if (amount == 0.0) return err("say how many")
        val on = doneOn(h, a) ?: return miss!!
        val at = on.at ?: now()
        val d = on.day
        when {
            h.isAccumulating -> repo.addCountEvent(h.id, amount, day = d, at = at)
            amount > 0 -> repo.addEffort(h, d, amount, at = at, timeSaid = on.at != null || !on.named)
            else -> repo.deductCount(h, d, -amount)
        }
        remember("count ${h.title}") {
            when {
                h.isAccumulating -> repo.addCountEvent(h.id, -amount, day = d)
                amount > 0 -> repo.deductCount(h, d, amount)
                else -> repo.addEffort(h, d, -amount)
            }
        }
        counted = Counted("h${h.id}", amount, spoken, now(), filed, d)
        return ok("${h.title}: ${progress(h, d)}.")
    }

    /** The last thing counted, for which sentence, and whether it came in as a drink for the log. */
    private data class Counted(val habit: String, val amount: Double, val spoken: String, val at: Long, val filed: Boolean, val day: Long)
    private var counted: Counted? = null

    /** "One more", "two more", "again": the thing you just counted. */
    private fun oneMoreOf(h: HabitEntity, said: String): Boolean {
        val w = words(said)
        return counted?.let { it.habit == "h${h.id}" && now() - it.at < ONE_MORE_MS } == true &&
            w.any { it in MORE } && w.all { it in MORE || it in POINTING || it in STOP || numbers(it).isNotEmpty() }
    }

    /** The end of a sentence can arrive between two actions for it. */
    private fun sameSentence(a: String, b: String): Boolean {
        val x = words(a).joinToString(" ")
        val y = words(b).joinToString(" ")
        return x == y || x.isNotEmpty() && y.startsWith("$x ") || y.isNotEmpty() && x.startsWith("$y ")
    }

    /** The voice may both count a drink and log it for one sentence. That is still one drink. */
    private suspend fun sameDrink(a: JSONObject, ref: String, amount: Double, spoken: String, filed: Boolean): JSONObject? {
        val c = counted?.takeIf { it.habit.equals(ref.trim(), true) && it.amount == amount && sameSentence(it.spoken, spoken) && it.filed == filed && now() - it.at < SAME_DRINK_MS } ?: return null
        val h = habits().firstOrNull { "h${it.id}" == c.habit } ?: return null
        // "A glass yesterday and a glass today" is two.
        if (doneOn(h, a)?.day != c.day) return null
        return ok("Already saved. ${h.title}: ${progress(h, c.day)}.").put("changed", false)
    }

    /**
     * A drink you count belongs on its habit, as a tap would put it there, however the voice filed
     * it. Null: no habit counts it, so it is a line in the day log.
     */
    private suspend fun countedDrink(a: JSONObject, spoken: String): JSONObject? {
        if (a.optString("kind") != "drink") return null
        val said = a.optString("said").ifBlank { spoken }
        val drink = words(a.optString("what").ifBlank { said }).filter { it !in STOP && it !in DRINKING }
        val h = habits().filter { h ->
            val name = words(h.title).filter { it !in STOP && it !in DRINKING }
            // "Drink water", "Water (glasses)" or just "Coffee" count drinks. "Eat greens" doesn't count green tea.
            val drinks = words(h.title).any { it in DRINKING } || words(unit(h)).any { u -> DRINK_UNITS.any { sameWord(it, u) } } ||
                unit(h) == "times" && name.all { n -> drink.any { sameWord(it, n) } }
            h.trackingMode == TrackingMode.COUNT.ordinal && drinks && name.any { n -> drink.any { sameWord(it, n) } }
        }.singleOrNull() ?: return null
        val amount = howMany(said, unit(h)) ?: howMany(a.optString("what"), unit(h))
            ?: return err("h${h.id} ${h.title} counts this, in ${unit(h)}. Use add_count with habit h${h.id} and how many; ask only if they didn't say.")
        return (sameDrink(a, "h${h.id}", amount, spoken, filed = false) ?: addCount(a, "h${h.id}", amount, said, spoken, filed = true))
            .put("resolved_as", VoiceContract.ADD_COUNT)
    }

    /** "Two more glasses" with the unit "glasses" is 2; "a glass" is 1; "500 ml" or "half a glass" is for the voice to settle. */
    private fun howMany(text: String, unit: String): Double? {
        val t = Regex("""\d+(?:\.\d+)?|[a-z]+""").findAll(text.lowercase()).map { it.value }.toList()
        val at = t.indexOfFirst { w -> words(unit).any { sameWord(w, it) } }
        if (at < 1) return null
        val near = t.subList(maxOf(0, at - 5), at)
        if (near.takeLast(3).any { it in VAGUE } || t.drop(at + 1).take(3) == listOf("and", "a", "half")) return null
        val end = near.indexOfLast { numbers(it).isNotEmpty() }
        if (end >= 0 && near.size - end <= 3) {
            var from = end
            while (from > 0 && numbers(near[from - 1]).isNotEmpty()) from--
            return numbers(near.subList(from, end + 1).joinToString(" ")).singleOrNull()?.takeIf { it > 0 }
        }
        return if (near.takeLast(2).any { it in setOf("a", "an", "another") }) 1.0 else null
    }

    private suspend fun logMinutes(a: JSONObject, minutes: Double, said: String, spoken: String): JSONObject {
        // "Okay, stop. I did 12 minutes": the timer's minutes, whichever of the two actions comes first, and no habit is named.
        val running = timer?.current()?.takeIf { STOPS.containsMatchIn(spoken.lowercase()) }
        val h = habit(a.optString("habit"), said, timed = (running ?: justStopped()?.timer)?.habitId) ?: return miss!!
        if (minutes <= 0) return err("say how many minutes")
        val on = doneOn(h, a) ?: return miss!!
        if (!on.named && on.at == null && h.trackingMode == TrackingMode.MINUTES.ordinal) {
            val s = running?.let { Stopped(it, now()) } ?: justStopped()?.takeIf { words(spoken).none { w -> w in MORE || w in APART } }
            if (s?.timer?.habitId == h.id) {
                unsaid(minutes, spoken)?.let { return it }
                if (running != null) { stopped = s; timer?.discard() }
                return timed(s, minutes)
            }
        }
        val d = on.day
        when (h.trackingMode) {
            TrackingMode.MINUTES.ordinal -> {
                repo.addEffort(h, d, minutes, at = on.at ?: now(), timeSaid = on.at != null || !on.named)
                remember("minutes ${h.title}") { repo.removeEffort(h, d, minutes) }
            }
            TrackingMode.DONE.ordinal -> return checkHabit(JSONObject(a.toString()).put("habit", "h${h.id}"), said, hasTranscript = false)
            else -> return wrongKind(h, "log_minutes")
        }
        return ok("${h.title}: ${progress(h, d)}.")
    }

    private suspend fun tickStep(a: JSONObject): JSONObject {
        val stepRef = a.optString("step")
        val done = a.optBoolean("done", true)
        val h = habit(a.optString("habit"), a.optString("said"), extra = { x -> decodeSteps(x.stepsJson, forDay = day).map { it.title } }) ?: return miss!!
        if (decodeSteps(h.stepsJson).isEmpty()) return err("${h.title} has no steps; use check_habit")
        // Meru keeps which steps are done for the day being lived only.
        val on = doneOn(h, a) ?: return miss!!
        // A step last night didn't ask for is today's.
        val asked = pick(stepRef, decodeSteps(h.stepsJson).map { it.title })?.let { decodeSteps(h.stepsJson)[it].appliesOn(on.day) } != false
        val d = if (on.lastNight && !asked) day else on.day
        val steps = decodeSteps(h.stepsJson, forDay = d)
        if (on.named) {
            return err("a step can only be ticked for today. Nothing was saved; tell them. If they did all of ${h.title} yesterday, use check_habit.")
        }
        val i = pick(stepRef, steps.map { it.title })
            ?: return err("no step '$stepRef' in ${h.title}. Steps: ${steps.mapIndexed { n, s -> "${n + 1} ${s.title}" }.joinToString(", ")}")
        val already = steps[i].done == done
        if (!already) {
            if (done) repo.completeStep(h, i, d) else repo.toggleStep(h, i, d)
            remember("step ${steps[i].title}") { db.habitDao().getById(h.id)?.let { repo.toggleStep(it, i, d) } }
        }
        val left = decodeSteps(db.habitDao().getById(h.id)?.stepsJson, forDay = d).filter { !it.done }.map { it.title }
        val what = if (already) "${steps[i].title} was already ${if (done) "ticked" else "open"}, nothing changed" else "${steps[i].title} ${if (done) "ticked" else "unticked"}${forDay(d)}"
        return ok("${h.title}: $what. " + if (left.isEmpty()) "All steps done." else "Left: ${left.joinToString(", ")}.")
    }

    private suspend fun addHabit(a: JSONObject, heard: List<String>): JSONObject {
        val title = a.optString("title").trim()
        if (title.isEmpty()) return err("no title")
        val kindWord = a.optString("kind").trim().lowercase()
        val total = kindWord in setOf("total", "running total", "running", "accumulating")
        val kind = when {
            total -> TrackingMode.COUNT
            kindWord == "count" -> TrackingMode.COUNT
            kindWord == "minutes" -> TrackingMode.MINUTES
            kindWord == "check" || kindWord == "" -> TrackingMode.DONE
            else -> return err("kind must be check, count, minutes or total (a running count with no goal)")
        }
        // Their own words, not the model's account of them: a yes, and the numbers they said.
        if (!HabitCreation.asked(heard, title)) return err("the user hasn't asked for a new habit. Ask them first, and for its daily target if it's counted or timed.")
        val said = heard.flatMap { numbers(it) }
        val spokenTarget = a.optDouble("target", 0.0)
        if (!total && kind != TrackingMode.DONE && spokenTarget > 0 && spokenTarget !in said) return err("the user didn't say a daily target of ${num(spokenTarget)}. Ask them how many a day.")
        val proposedDone = a.optDouble("done_today", 0.0)
        if (kind != TrackingMode.DONE && proposedDone > 0 && proposedDone !in said) return err("the user didn't say they did ${num(proposedDone)}. Leave done_today out or ask.")
        if (proposedDone > 0 && heard.any { SpokenDay.of("", listOf(it), today).error != null }) {
            return err("they named another day, and a new habit starts today. Leave done_today out. If they did it today, add that after it.")
        }
        val all = db.habitDao().observeAllIncludingDeleted().first().filter { !it.deleted }
        all.firstOrNull { it.title.equals(title, true) || matches(title, it.title) }?.let {
            return err(if (it.pausedAt != null) "${it.title} is paused (h${it.id}); resume it with resume_habit instead."
            else "there is already a habit h${it.id} ${it.title}: use it")
        }
        if (!a.optBoolean("not_a_step")) {
            all.firstNotNullOfOrNull { h -> decodeSteps(h.stepsJson).withIndex().firstOrNull { (_, s) -> matches(title, s.title) || matches(s.title, title) }?.let { h to it } }
                ?.let { (h, s) -> return err("'$title' is step ${s.index + 1} (${s.value.title}) of h${h.id} ${h.title}: use tick_step. Only if the user wants a separate habit, call again with not_a_step=true.") }
        }
        val target = a.optDouble("target", 0.0)
        if (!total && kind != TrackingMode.DONE && target <= 0) return err("a ${kindWord(kind)} habit needs a daily target: ask the user how many${if (kind == TrackingMode.MINUTES) " minutes" else ""} a day")
        val steps = strings(a.optJSONArray("steps")).map { HabitStep(it) }
        if (steps.isNotEmpty() && kind != TrackingMode.DONE) return err("steps belong to check habits; for ${kindWord(kind)} use a daily target instead")
        val freq = frequency(a.optString("how_often")) ?: return err("Meru couldn't read how often '${a.optString("how_often")}'. Ask: every day, which days, N times a week or month, or every N days.")
        val unit = a.optString("unit").trim()
        var draft = freq.apply(
            HabitEntity(
                title = title,
                trackingMode = kind.ordinal,
                target = if (kind == TrackingMode.DONE || total) 1.0 else target,
                unit = if (kind == TrackingMode.COUNT && !total) unit else "",
                unitLabel = if (total) unit.ifEmpty { null } else null,
                stepsJson = if (kind == TrackingMode.DONE) encodeSteps(steps) else "[]",
                countBehavior = if (total) CountBehavior.ACCUMULATING.ordinal else CountBehavior.TARGETED.ordinal,
                createdAt = now(),
            ),
        )
        val planRaw = a.optString("when").trim()
        var planWords: String? = null
        if (planRaw.isNotEmpty()) {
            val planned = planChange(draft, planRaw)
            if (planned.first == null) return err(planned.third ?: "couldn't read when")
            draft = planned.first!!
            planWords = planned.second
        }
        val others = habits()
        val remindRaw = a.optString("remind_at").trim()
        draft = when {
            remindRaw.equals("none", true) -> draft.copy(reminderMinutes = null, nudge = NUDGE_QUIET)
            remindRaw.isNotEmpty() -> {
                val t = clock(remindRaw) ?: return err("remind_at must be HH:MM or none")
                draft.copy(reminderMinutes = t.hour * 60 + t.minute, nudge = NUDGE_NORMAL)
            }
            else -> draft.copy(reminderMinutes = plannedNudge(draft, others), nudge = NUDGE_NORMAL)
        }
        val id = repo.saveHabit(draft)
        val h = db.habitDao().getById(id) ?: return err("Meru couldn't save the habit")
        val doneNow = a.optDouble("done_today", 0.0)
        if (doneNow > 0) when {
            kind == TrackingMode.DONE -> repo.completeCheckIn(h, day)
            total -> repo.addCountEvent(h.id, doneNow, day = day)
            else -> repo.addEffort(h, day, doneNow)
        }
        remember("add habit $title") { repo.hardDeleteHabit(id) }
        val amountWords = if (total) "running total" + h.unitLabel?.let { " in $it" }.orEmpty() else if (kind == TrackingMode.DONE) "tick it off" else "${num(target)} ${unit(h)}"
        return ok(
            "New habit \"$title\": $amountWords, ${freq.words}." +
                (planWords?.let { " Planned $it." } ?: "") +
                (draft.reminderMinutes?.let { " Reminder at ${clockText(it)}." } ?: "") +
                (if (doneNow > 0) " Today: ${progress(h)}." else ""),
        ).put("id", "h$id")
    }

    private suspend fun updateHabit(a: JSONObject, spoken: String = ""): JSONObject {
        val h = habit(a.optString("habit")) ?: return miss!!
        if (plan != null && a.optString("when").isNotBlank() && a.optString("how_often").isBlank() && ONE_DAY.containsMatchIn(spoken.lowercase()) && !FOR_GOOD.containsMatchIn(spoken.lowercase())) {
            return err("they mean one day, and this changes ${h.title} for good. Use plan with do change")
        }
        var u = h
        val changed = mutableListOf<String>()
        a.optString("title").trim().takeIf { it.isNotEmpty() && it != h.title }?.let { u = u.copy(title = it); changed += "renamed to \"$it\"" }
        if (a.has("target")) {
            val t = a.optDouble("target", 0.0)
            if (h.trackingMode == TrackingMode.DONE.ordinal) return err("${h.title} is ticked off, it has no target")
            if (h.isAccumulating) return err("${h.title} is a running total; it has no daily target")
            if (t <= 0) return err("target must be more than 0")
            u = u.copy(target = t); changed += "target ${num(t)} ${unit(h)} a day"
        }
        a.optString("unit").trim().takeIf { it.isNotEmpty() && h.trackingMode == TrackingMode.COUNT.ordinal }?.let { s ->
            u = if (h.isAccumulating) u.copy(unitLabel = s) else u.copy(unit = s, unitLabel = null)
            changed += "counts $s"
        }
        a.optString("how_often").trim().takeIf { it.isNotEmpty() }?.let { w ->
            val f = frequency(w) ?: return err("Meru couldn't read how often '$w'. Ask: every day, which days, N times a week or month, or every N days.")
            u = f.apply(u); changed += f.words
        }
        if (h.trackingMode != TrackingMode.DONE.ordinal && (a.has("add_steps") || a.has("remove_steps"))) {
            return err("steps belong to check habits; ${h.title} is a ${kindName(h)} habit")
        }
        strings(a.optJSONArray("add_steps")).takeIf { it.isNotEmpty() }?.let { l ->
            u = u.copy(stepsJson = encodeSteps(decodeSteps(u.stepsJson) + l.map { HabitStep(it) }))
            changed += "steps added: ${l.joinToString(", ")}"
        }
        strings(a.optJSONArray("remove_steps")).takeIf { it.isNotEmpty() }?.let { refs ->
            val steps = decodeSteps(u.stepsJson).toMutableList()
            if (steps.isEmpty()) return err("${h.title} has no steps")
            val removed = mutableListOf<String>()
            for (ref in refs) {
                val i = pick(ref, steps.map { it.title })
                    ?: return err("no step '$ref' in ${h.title}. Steps: ${steps.mapIndexed { n, s -> "${n + 1} ${s.title}" }.joinToString(", ")}")
                removed += steps.removeAt(i).title
            }
            u = u.copy(stepsJson = encodeSteps(steps)); changed += "steps removed: ${removed.joinToString(", ")}"
        }
        val whenRaw = a.optString("when").trim()
        var planChanged = false
        if (whenRaw.isNotEmpty()) {
            val planned = planChange(u, whenRaw)
            if (planned.first == null) return err(planned.third ?: "couldn't read when")
            u = planned.first!!
            planChanged = true
            changed += planned.second ?: "plan changed"
        }
        val remindRaw = a.optString("remind_at").trim()
        when {
            remindRaw.equals("none", true) -> { u = u.copy(reminderMinutes = null, nudge = NUDGE_QUIET); changed += "no reminder" }
            remindRaw.isNotEmpty() -> {
                val t = clock(remindRaw) ?: return err("remind_at must be HH:MM or none")
                val m = t.hour * 60 + t.minute
                u = u.copy(reminderMinutes = m, nudge = if (u.nudge == NUDGE_QUIET) NUDGE_NORMAL else u.nudge)
                changed += "reminder at ${clockText(m)}"
            }
            planChanged && u.reminderMinutes != null -> {
                val m = plannedNudge(u, habits())
                if (m != u.reminderMinutes) {
                    u = u.copy(reminderMinutes = m); changed += "reminder at ${clockText(m)}"
                }
            }
        }
        if (changed.isEmpty()) return err("nothing to change")
        repo.saveHabit(u)
        remember("change ${h.title}") { repo.saveHabit(h) }
        return ok("${u.title}: ${changed.joinToString("; ")}.")
    }

    // ---------------------------------------------------------------- timers

    private suspend fun startTimer(a: JSONObject, spoken: String): JSONObject {
        val t = timer ?: return err("the focus timer isn't available")
        val said = a.optString("said").ifBlank { spoken }
        val h = habit(a.optString("for"), said) ?: return miss!!
        if (h.trackingMode != TrackingMode.MINUTES.ordinal) return err("${h.title} is a ${kindName(h)} habit, not timed; use ${if (h.trackingMode == TrackingMode.COUNT.ordinal) "add_count" else "check_habit"}.")
        val running = t.current()
        if (running?.habitId == h.id) {
            return ok("The timer for ${h.title} is already running. Nothing changed.").put("changed", false)
        }
        val row = rows().firstOrNull { it.habit.id == h.id }
        val remaining = ((row?.effectiveTarget ?: h.target) - (row?.todayEffort ?: 0.0)).coerceAtLeast(1.0)
        val minutes = a.optInt("minutes", 0).takeIf { it > 0 } ?: Math.ceil(remaining).toInt().coerceAtLeast(1)
        if (!t.start(h, minutes * 60)) return err("Meru couldn't start the timer. Ask the user to open Meru and try again.")
        stopped = null
        startedWith = spoken
        remember("start timer ${h.title}") { t.discard() }
        // One timer at a time: starting another logs the first, as it does in the app.
        val switched = running?.let { "${it.title}'s timer stopped" + (if (it.elapsedMs >= 5_000L) " and logged" else "") + ". " }.orEmpty()
        return ok(switched + "Timer started for ${h.title}, $minutes ${if (minutes == 1) "minute" else "minutes"}; Meru tells you when it's up.")
    }

    /** The timer that was stopped last. [session] is what it logged, or null while it logged nothing. */
    private class Stopped(val timer: VoiceTimerSnapshot, val at: Long, var session: Long? = null)
    private var stopped: Stopped? = null
    private fun justStopped() = stopped?.takeIf { now() - it.at in 0..AFTER_STOP_MS }

    /** The sentence the timer was started with. Its length is the one they meant to do. */
    private var startedWith = ""

    /** Null when the minutes the voice sends are in their words, in this sentence or the one before: "I did 12 minutes." "Stop the timer." */
    private fun unsaid(minutes: Double, spoken: String) = if (spoken.isBlank() || SpokenLength.holds(minutes, spoken) ||
        said.drop(said.indexOfLast { it == startedWith } + 1).takeLast(2).any { SpokenLength.holds(minutes, it) }) null
        else err("they didn't say ${num(minutes)} minutes. Nothing was changed. To log what the timer measured, leave minutes out of stop_timer, or ask")

    private suspend fun stopTimer(a: JSONObject, spoken: String): JSONObject {
        val t = timer ?: return err("the focus timer isn't available")
        val minutes = a.optDouble("minutes", 0.0).takeIf { it > 0 }
        minutes?.let { unsaid(it, spoken) }?.let { return it }
        val before = t.current() ?: run {
            // "Stop." "I did 12 minutes": it has stopped, and these are its minutes.
            val s = justStopped() ?: return err("no timer is running")
            return if (minutes != null) timed(s, minutes) else ok("The timer for ${s.timer.title} has stopped already.").put("changed", false)
        }
        val mine = Stopped(before, now()).also { stopped = it }
        if (minutes != null) {
            t.discard()
            return timed(mine, minutes)
        }
        val stop = t.stop()
        if (!stop.stopped) return err("no timer is running")
        // A length in their words may be the one they did. Only the voice can tell.
        fun told(r: JSONObject, logged: String) = if (!SpokenLength.named(spoken)) r else
            r.put("next", "The timer measured this: $logged. Only if they said they did another length, call stop_timer again with its minutes.")
        val id = stop.sessionId ?: return told(ok("Timer stopped; under 5 seconds, nothing logged.").put("changed", false), "nothing logged")
        mine.session = id
        val session = db.effortSessionDao().getById(id)
        remember("timer ${before.title}") { mine.session?.let { repo.undoTimerSession(it) }; mine.session = null }
        val mins = session?.let { loggedSpan(it.minutes) }
        return told(ok(if (mins != null) "${before.title}: $mins${progressTail(before.habitId, session?.day ?: Schedule.startOfDayMillis(before.startedAt))}." else "Timer stopped for ${before.title}."), mins ?: "its time")
    }

    /** The minutes they say a stopped timer was for, in place of what it measured. Never on top of it. */
    private suspend fun timed(s: Stopped, minutes: Double): JSONObject {
        val t = s.timer
        val before = s.session?.let { db.effortSessionDao().getById(it) }
        val d = before?.day ?: repo.timerDay(t.habitId, t.startedAt)
        if (before?.minutes == minutes) return ok("Already saved. ${t.title}: ${loggedSpan(minutes)}${progressTail(t.habitId, d)}.").put("changed", false)
        suspend fun log(m: Double) = repo.completeTimerSession(habitId = t.habitId, title = t.title, icon = t.icon, day = d, startedAt = t.startedAt, endedAt = s.at, elapsedMs = Math.round(m * 60_000))?.id
        suspend fun put(m: Double?) = db.withTransaction {
            s.session?.let { repo.undoTimerSession(it) }
            s.session = m?.let { log(it) }
        }
        put(minutes)
        if (s.session == null) return ok("Timer stopped; nothing was logged.").put("changed", false)
        remember("timer ${t.title}") { put(before?.minutes) }
        return ok("${t.title}: ${loggedSpan(minutes)}" + (before?.let { " instead of ${loggedSpan(it.minutes).removeSuffix(" logged")}" } ?: "") + "${progressTail(t.habitId, d)}.")
    }

    /** Sub-minute timers are said in seconds (as the app's timer does), never rounded up to a minute. */
    private fun loggedSpan(minutes: Double): String {
        val secs = Math.round(minutes * 60).toInt()
        return when {
            secs < 60 -> "$secs sec logged"
            minutes % 1.0 == 0.0 -> "${minutes.toLong()} min logged"
            else -> "${num(minutes)} min logged"
        }
    }

    private suspend fun progressTail(habitId: Long, sessionDay: Long): String {
        if (sessionDay != day) return ""
        val h = db.habitDao().getById(habitId) ?: return ""
        val p = runCatching { progress(h) }.getOrNull() ?: return ""
        return if (p == "not on today") "" else ", $p"
    }

    private suspend fun pauseTimer(): JSONObject {
        val t = timer ?: return err("the focus timer isn't available")
        val cur = t.current() ?: return err("no timer is running")
        if (cur.paused) return ok("The timer for ${cur.title} is already paused.").put("changed", false)
        if (!t.pause()) return err("Meru couldn't pause the timer.")
        remember("pause timer ${cur.title}") { t.resume() }
        return ok("Timer paused for ${cur.title}.")
    }

    private suspend fun resumeTimer(): JSONObject {
        val t = timer ?: return err("the focus timer isn't available")
        val cur = t.current() ?: return err("no timer is running")
        if (!cur.paused) return ok("The timer for ${cur.title} is already running.").put("changed", false)
        if (!t.resume()) return err("Meru couldn't resume the timer.")
        remember("resume timer ${cur.title}") { t.pause() }
        return ok("Timer resumed for ${cur.title}.")
    }

    // ---------------------------------------------------------------- pause / delete a habit

    private suspend fun pauseHabit(a: JSONObject): JSONObject {
        val h = habit(a.optString("habit")) ?: return miss!!
        val raw = a.optString("until").trim()
        val until = if (raw.isEmpty() || raw.equals("none", true)) null else {
            val d = runCatching { LocalDate.parse(raw) }.getOrNull() ?: return err("until must be YYYY-MM-DD or empty")
            val start = d.atStartOfDay(zone).toInstant().toEpochMilli()
            if (start <= Schedule.startOfDayMillis(now())) return err("$d has passed; choose a day after today.")
            start
        }
        repo.pauseHabit(h.id, until)
        remember("pause ${h.title}") { repo.undoPause(h.id) }
        val untilWords = until?.let { ", until " + Instant.ofEpochMilli(it).atZone(zone).toLocalDate().format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)) } ?: " until you resume it"
        return ok("Paused ${h.title}$untilWords. It leaves Today and paused days don't count against its streak.")
    }

    private suspend fun resumeHabit(ref: String): JSONObject {
        val all = db.habitDao().observeAllIncludingDeleted().first().filter { !it.deleted }
        val h = resolve(ref, all, { "h${it.id}" }, { it.title }, "habit") ?: return miss!!
        if (h.pausedAt == null) return err("${h.title} isn't paused.")
        val paused = h
        repo.resumeHabit(h.id)
        remember("resume ${h.title}") { repo.undoResume(paused) }
        return ok("Resumed ${h.title}. It's back on Today.")
    }

    private suspend fun deleteHabit(a: JSONObject, heard: List<String>): JSONObject {
        val all = db.habitDao().observeAllIncludingDeleted().first().sortedBy { it.deleted }
        val h = resolve(a.optString("habit"), all, { "h${it.id}" }, { it.title }, "habit") ?: return miss!!
        if (a.optBoolean("forever", false)) {
            val words = (heard + a.optString("said")).joinToString(" ").lowercase()
            if (!Regex("""\b(forever|permanent|permanently|erase|wipe)\b""").containsMatchIn(words)) {
                return err("Ask before deleting ${h.title} forever: it removes its whole history. Delete without forever to archive it instead.")
            }
            repo.hardDeleteHabit(h.id)
            // Said once by an undo and then gone, so what came before it can still be undone.
            events?.close()
            push("delete ${h.title} forever") { err("${h.title} was deleted forever, so that can't be undone. Tell them. Undo again only if they ask, for the change before it.") }
            return ok("Deleted ${h.title} forever and removed its history.")
        }
        if (h.deleted) return ok("${h.title} is already archived.").put("changed", false)
        repo.deleteHabit(h.id)
        remember("archive ${h.title}") { repo.restoreHabit(h.id) }
        return ok("Archived ${h.title}. Its history stays; say delete forever to remove it permanently.")
    }

    // ---------------------------------------------------------------- tasks

    /** A task added by voice: its id, the sentence, and when that was for. */
    private class Made(val id: Long, val said: String, val day: String, val time: String)
    private val made = ArrayDeque<Made>()
    /** The name [twin] last refused, and the sentence. */
    private var refusedTwin: Pair<String, String>? = null

    private fun made(r: JSONObject, a: JSONObject, spoken: String) {
        r.optString("id").removePrefix("t").toLongOrNull()?.let { made += Made(it, spoken.trim(), a.optString("due_date").trim(), a.optString("due_time").trim()) }
        while (made.size > 20) made.removeFirst()
    }

    /** "Put packing at nine" is about the task they have. A second one with its name only when they ask for it. */
    private suspend fun twin(a: JSONObject, heard: List<String>): JSONObject? {
        val spoken = heard.lastOrNull().orEmpty().trim(); val title = a.optString("title").trim()
        val before = refusedTwin; refusedTwin = null
        if (spoken.isBlank() || ANOTHER_TASK.containsMatchIn(spoken.lowercase())) return null
        val all = db.taskDao().observeAll().first().filter { !it.done && it.title.trim().equals(title, true) }
        // "At eight and at ten", "on Monday and on Thursday": the first of the two isn't one they had.
        fun other(was: String, now: String) = was.isNotEmpty() && now.isNotEmpty() && was != now
        val had = all.filter { t -> made.none { it.id == t.id && it.said == spoken && (other(it.day, a.optString("due_date").trim()) || other(it.time, a.optString("due_time").trim())) } }
        val t = had.firstOrNull() ?: return null
        val last = heard.dropLast(1).lastOrNull().orEmpty().trim()
        // "Do you want another one?" "Yes."
        if (before == title.lowercase() to last && SaidWords(spoken, today).agrees) return null
        // "Add a task to call mum." "For when?" "Tomorrow at nine." Unless that sentence has added it already.
        val words = Regex("""[\p{L}\p{N}]+""").findAll(title.lowercase()).map { it.value }.toList().let { w -> w.filter { it.length > 2 && it !in setOf("the", "for", "and", "with") }.ifEmpty { w } }
        fun has(s: String, word: String) = Regex("(?<![\\p{L}\\p{N}])${Regex.escape(word.take(5))}").containsMatchIn(s.lowercase())
        if (words.none { has(spoken, it) } && ANOTHER_TASK.containsMatchIn(last.lowercase()) && words.all { has(last, it) } && all.none { x -> made.any { it.id == x.id && it.said in heard.map(String::trim) } }) return null
        refusedTwin = title.lowercase() to spoken
        return err("they have \"${t.title}\" (t${t.id}) already, ${whenOf(t)}. Nothing was added. Use plan to give it a time, or update_task to change it")
    }

    /** A whole story sent as the name. The model shortens it: Meru can't. */
    private suspend fun tooLong(a: JSONObject): JSONObject? {
        val title = a.optString("title").trim()
        if (a.optString("notes").length > NOTE_SHOWN) return err("that note is too long. Nothing was changed")
        if (title.length <= Notes.NAME_MAX) return null
        // Sent along as it is, it renames nothing.
        val id = a.optString("task").trim()
        if (id.isNotEmpty() && db.taskDao().observeAll().first().any { it.title.equals(title, true) }) { a.remove("title"); return null }
        return err("that title is too long. Send a short title, and the rest summed up in notes. Don't ask them")
    }

    private fun named(tasks: List<TaskEntity>) = tasks.take(5).joinToString("; ") { "t${it.id} ${it.title}" }

    /** Their words are about something finished. */
    private fun asksFinished(words: String) = FINISHED.containsMatchIn(words.lowercase())

    /** [t] is finished, but their words fit open ones, or its repeat has a next one: they mean one of those. */
    private suspend fun openInstead(t: TaskEntity, spoken: String): JSONObject? {
        if (!t.done) return null
        val sw = words(SpokenDay.without(spoken)).filter { it !in STOP && it !in POINTING && it.toDoubleOrNull() == null }
        fun fit(o: TaskEntity) = words(o.title).filter { it !in STOP }.count { n -> sw.any { same(it, n) } }
        // One that shares a word but fits worse than the finished one isn't what they mean.
        val least = maxOf(1, fit(t))
        val fits = db.taskDao().observeAll().first().filter { !it.done && fit(it) >= least }
        val open = (listOfNotNull(repo.nextOf(t.id)) + fits).distinctBy { it.id }
        return if (open.isEmpty()) null else err("\"${t.title}\" is already finished. Open now: ${named(open)}. Use the one they mean. Don't ask about the finished one")
    }

    private suspend fun addTask(a: JSONObject, spoken: String, heard: List<String>): JSONObject {
        val title = taskTitle(a.optString("title"))
        if (title.isEmpty()) return err("no title")
        val (dueAt, allDay) = due(a, keep = null, spoken) ?: return miss!!
        val stageWord = a.optString("stage").trim()
        val stages = Stages.ordered(db.stageDao().getAll())
        val stage = if (stageWord.isEmpty()) null else stages.firstOrNull { it.name.equals(stageWord, true) }
            ?: return err("no stage '$stageWord'. Stages: ${stages.joinToString { it.name }}")
        if (stage != null && stage.id == STAGE_DONE) return err("Add the task first, then complete it.")
        val tagIds = resolveTags(strings(a.optJSONArray("tags"))) ?: return miss!!
        val lead = if (dueAt != null && !allDay) before(a, dueAt, null) else Lead.NONE
        val (minutes, noLength) = taskLength(a, dueAt.takeIf { !allDay }, spoken, heard) ?: return miss!!
        var t = TaskEntity(
            title = title, dueAt = dueAt, allDay = allDay, priority = priority(a.optString("priority"), 1),
            checklistJson = encodeChecklist(strings(a.optJSONArray("checklist")).map { ChecklistItem(it) }),
            notes = a.optString("notes").trim(), reminderEnabled = lead != Lead.NONE,
            remindBefore = lead.takeIf { it != Lead.NONE },
            stage = (stage?.id ?: 0L).toInt(), durationMinutes = minutes,
            createdAt = now(), updatedAt = now(),
        )
        val repeatWords = a.optString("repeat").trim()
        if (repeatWords.isNotEmpty()) {
            val r = RepeatParser.parse("x $repeatWords") ?: return err("Meru can't read the repeat '$repeatWords'. Ask the user to say it like 'every weekday' or 'every 2 weeks on Monday'.")
            t = r.repeat.applyTo(t)
        }
        val id = if (tagIds.isEmpty()) repo.saveTask(t) else repo.saveTaskWithTags(t, tagIds)
        remember("add task $title") { repo.deleteTask(id) }
        val saved = db.taskDao().getById(id) ?: t
        val items = decodeChecklist(saved.checklistJson).size
        return ok(
            "Added \"$title\", ${whenOf(saved)}" + lengthWords(saved).let { if (it.startsWith("until")) " $it" else if (it.isEmpty()) "" else ", $it" } +
                (if (stage != null) ", in ${stage.name}" else "") +
                (TaskRepeat.words(saved)?.let { ", repeats $it" } ?: "") + reminderWords(saved) +
                (if (saved.priority != 1) ", ${priorityName(saved.priority)} priority" else "") +
                (if (items > 0) ", with $items checklist items" else "") + (if (saved.notes.isNotEmpty()) ", with a note" else "") +
                (if (tagIds.isNotEmpty()) ", tagged ${strings(a.optJSONArray("tags")).joinToString(", ")}" else "") + ".",
        ).put("id", "t$id").put(EventCard.KEY, taskCard(saved).json()).problem(noLength)
    }

    /** The length the voice sent: its minutes when their words hold it, else what to say about it. Null, with [miss] set: it sent the end as the time. */
    private fun taskLength(a: JSONObject, due: Long?, spoken: String, heard: List<String>, was: Long? = null): Pair<Int?, String?>? {
        val sent = a.optInt("minutes").takeIf { it != 0 } ?: return null to null
        val lines = heard.ifEmpty { listOf(spoken) }
        fun time(ms: Long?) = ms?.let { LocalTime.ofInstant(Instant.ofEpochMilli(it), zone) }
        val at = time(due)
        val said = TaskLength.said(sent, lines, at, today) || sent in WebFacts.of(a)?.lengths.orEmpty()
        if (!said && at != null && a.optString("due_time").isNotBlank() && TaskLength.isEnd(at, time(was), lines, today)) {
            miss = err("due_time is when it starts, and $at is when they said it ends. Nothing was saved. Send the start and the minutes")
            return null
        }
        return if (said) sent to null else null to "The length of $sent minutes was not saved: their words don't give it. Ask how long it takes, or send update_task with the minutes they said."
    }

    /** "until 6:00 PM" for a task with a time, "20 minutes long" for one without. */
    private fun lengthWords(t: TaskEntity): String {
        val m = t.durationMinutes ?: return ""
        val due = t.dueAt?.takeIf { !t.allDay } ?: return "${span(m)} long"
        return "until " + LocalTime.ofInstant(Instant.ofEpochMilli(due + m * 60_000L), zone).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
    }

    private fun span(m: Int): String {
        fun of(n: Int, one: String) = "$n $one" + if (n == 1) "" else "s"
        return listOfNotNull((m / 60).takeIf { it > 0 }?.let { of(it, "hour") }, (m % 60).takeIf { it > 0 }?.let { of(it, "minute") }).joinToString(" ")
    }

    /** "Review slides, today 5 pm", or "5–6 pm" with an end, over "Task in Meru · reminder at 4:50 pm". */
    private fun taskCard(t: TaskEntity): EventCard {
        val at = t.dueAt
        val day = at?.let { wording.day(localDate(it), true) }?.let { if (it == "Today" || it == "Tomorrow") it.lowercase() else it }
        val lead = if (at == null || t.allDay || !t.reminderEnabled) null else t.remindBefore ?: 0
        val under = listOfNotNull("Task in Meru", TaskRepeat.words(t), lead?.let { "reminder at ${wording.clock(at!! - it * 60_000L)}" })
        return EventCard(EventCard.Kind.DONE, "DONE", t.title + (day?.let { ", $it" } ?: "") +
            (if (at != null && !t.allDay) " " + (t.durationMinutes?.let { wording.range(at, at + it * 60_000L) } ?: wording.clock(at)) else t.durationMinutes?.let { ", ${span(it)}" } ?: ""),
            listOf(EventCard.Line(under.joinToString(" · "), task = true)), undo = true)
    }

    private suspend fun updateTask(asked: JSONObject, spoken: String, heard: List<String>): JSONObject {
        var a = asked
        val t = task(a.optString("task"), back = a.optString("stage").let { s -> !s.equals("done", true) && (s.isNotBlank() || asksFinished(spoken)) }) ?: return miss!!
        if (a.optString("stage").isBlank() && !asksFinished(spoken)) openInstead(t, spoken)?.let { return it }
        var u = t
        val changed = mutableListOf<String>()
        taskTitle(a.optString("title")).takeIf { it.isNotEmpty() && it != t.title }?.let { u = u.copy(title = it); changed += "renamed to \"$it\"" }
        val clearDue = a.optBoolean("clear_due", false)
        // Moving what is planned isn't moving its deadline.
        if (plan != null && (t.plannedDay != null && t.plannedDay >= today.toEpochDay() || beforeDue(a, t)) && (a.has("due_date") || a.has("due_time")) && spoken.isNotBlank() && !DEADLINE.containsMatchIn(spoken.lowercase())) {
            // What else they asked for still goes through, and the day it is due stays.
            a = JSONObject(asked.toString()).apply { DUE.forEach(::remove); if (asked.has("due_time")) remove("minutes") }
            if (a.keys().asSequence().none { it != "task" && it != "said" }) return planned(t)
        }
        val kept = a !== asked
        if (clearDue) {
            if (u.dueAt != null) {
                u = u.copy(dueAt = null, allDay = false, reminderEnabled = false, remindBefore = null)
                changed += "no due date"
            }
        } else if (a.has("due_date") || a.has("due_time")) {
            val (d, allDay) = due(a, keep = t, spoken) ?: return miss!!
            val lead = if (d != null && !allDay) before(a, d, had(t)) else Lead.NONE
            u = u.copy(dueAt = d, allDay = allDay, reminderEnabled = lead != Lead.NONE, remindBefore = lead.takeIf { it != Lead.NONE })
            changed += "due ${whenOf(u)}" + reminderWords(u)
        }
        val (minutes, noLength) = taskLength(a, u.dueAt?.takeIf { !u.allDay }, spoken, heard, t.dueAt?.takeIf { !t.allDay }) ?: return miss!!
        minutes?.takeIf { it != u.durationMinutes }?.let {
            // A planned task is that long in its plan too.
            u = u.copy(durationMinutes = it, plannedMinutes = if (u.plannedMinutes != null) it else null)
            changed += lengthWords(u)
        }
        if (a.has("remind_before") && !clearDue && !a.has("due_date") && !a.has("due_time")) {
            val d = u.dueAt
            if (d == null || u.allDay) return err("\"${u.title}\" has no due time to remind before. Ask for one.")
            val lead = before(a, d, had(t))
            u = u.copy(remindBefore = lead.takeIf { it != Lead.NONE }, reminderEnabled = lead != Lead.NONE)
            changed += reminderWords(u).removePrefix(", ").ifEmpty { "no reminder" }
        }
        a.optString("priority").takeIf { it.isNotBlank() }?.let { s ->
            val p = priority(s, t.priority)
            if (p != u.priority) { u = u.copy(priority = p); changed += "${priorityName(p)} priority" }
        }
        val clearNotes = a.optBoolean("clear_notes", false)
        val note = a.optString("notes").trim()
        // What they wrote before stays, unless they want it replaced.
        val notes = if (clearNotes) note else Notes.added(u.notes, note)
        if (notes != u.notes) { u = u.copy(notes = notes); changed += if (notes.isEmpty()) "note cleared" else if (clearNotes) "note replaced" else "note saved" }
        a.optString("repeat").trim().takeIf { it.isNotEmpty() }?.let { w ->
            if (w.equals("none", true)) {
                if (u.recurrence != null || u.recurAfterDays != null) { u = u.copy(recurrence = null, recurAfterDays = null); changed += "no longer repeats" }
            } else {
                val r = RepeatParser.parse("x $w") ?: return err("Meru can't read the repeat '$w'")
                u = r.repeat.applyTo(u); changed += "repeats ${r.repeat.words()}"
            }
        }
        val stageWord = a.optString("stage").trim()
        val stages = Stages.ordered(db.stageDao().getAll())
        val stage = if (stageWord.isEmpty()) null else stages.firstOrNull { it.name.equals(stageWord, true) }
            ?: return err("no stage '$stageWord'. Stages: ${stages.joinToString { it.name }}")
        val beforeItems = decodeChecklist(t.checklistJson)
        val removeRefs = strings(a.optJSONArray("remove_checklist"))
        val toRemove = mutableSetOf<Int>()
        for (ref in removeRefs) {
            val i = pick(ref, beforeItems.map { it.title })
                ?: return err("no checklist item '$ref' in \"${t.title}\". Items: ${beforeItems.mapIndexed { n, c -> "${n + 1} ${c.title}" }.joinToString(", ")}")
            toRemove += i
        }
        val addRefs = strings(a.optJSONArray("add_checklist"))
        val oldTags = repo.getTagsForTask(t.id).map { it.id }.toSet()
        val addTagNames = strings(a.optJSONArray("add_tags"))
        val removeTagNames = strings(a.optJSONArray("remove_tags"))
        val addTagIds = resolveTags(addTagNames) ?: return miss!!
        val removeTagIds = existingTagIds(removeTagNames) ?: return miss!!
        val newTags = (oldTags + addTagIds - removeTagIds)
        val tagsChanged = newTags != oldTags
        if (u != t) repo.saveTask(u.copy(updatedAt = now()))
        if (stage != null && Stages.of(t, stages) != stage.id) { repo.setTaskStage(t.id, stage.id); changed += "moved to ${stage.name}" }
        if (toRemove.isNotEmpty()) {
            val removed = toRemove.sortedDescending().map { i ->
                beforeItems[i].title.also { repo.removeChecklistItem(t.id, i, beforeItems[i].title) }
            }
            changed += "removed ${removed.joinToString(", ")} from the checklist"
        }
        if (addRefs.isNotEmpty()) { repo.addChecklistItems(t.id, addRefs); changed += "added ${addRefs.joinToString(", ")} to the checklist" }
        if (tagsChanged) {
            repo.setTagsForTask(t.id, newTags)
            if (addTagNames.isNotEmpty() && addTagIds.any { it !in oldTags }) changed += "tagged ${addTagNames.joinToString(", ")}"
            if (removeTagNames.isNotEmpty() && removeTagIds.any { it in oldTags }) changed += "untagged ${removeTagNames.joinToString(", ")}"
        }
        if (changed.isEmpty()) return if (kept) planned(t) else err(noLength ?: "nothing to change")
        val fresh = db.taskDao().getById(t.id) ?: u
        val autoDone = fresh.done && !t.done
        remember("change ${t.title}") {
            if (autoDone) repo.undoTaskCompletion(setOf(t.id))
            if (stage != null && !t.done) repo.setTaskStage(t.id, Stages.of(t, db.stageDao().getAll()))
            db.taskDao().upsert(t)
            if (tagsChanged) repo.setTagsForTask(t.id, oldTags)
        }
        return ok("\"${fresh.title}\": ${changed.joinToString("; ")}." + (if (autoDone) " The task is done." else if (t.done && fresh.done) " It is a finished task." else "") + if (kept) " Its planned time and due date are as they were." else "")
            // Said, not saved in silence: part of what they asked for is still to do.
            .problem("It wasn't moved. To move it to another day or time, use plan with do change".takeIf { kept }, "No reminder was set".takeIf { kept && asked.has("remind_before") }, noLength)
    }

    private fun planned(t: TaskEntity) = err(
        if (t.plannedDay != null) "${t.title} has a planned time, and moving that doesn't change its due date. Use plan with do change"
        else "${t.title} is due ${whenOf(t)}, and doing it before then doesn't change that. Use plan with do change",
    )

    /** A time on a day before the one it is due: that's when they do it. One that is due at a time moves instead. */
    private fun beforeDue(a: JSONObject, t: TaskEntity): Boolean {
        val day = runCatching { LocalDate.parse(a.optString("due_date").trim()) }.getOrNull() ?: return false
        return t.dueAt != null && t.allDay && a.optString("due_time").isNotBlank() && day < localDate(t.dueAt)
    }

    private suspend fun deleteTask(ref: String, spoken: String): JSONObject {
        val t = task(ref, back = asksFinished(spoken)) ?: return miss!!
        if (!asksFinished(spoken)) openInstead(t, spoken)?.let { return it }
        val removed = repo.deleteTasksForUndo(setOf(t.id))
        remember("delete ${t.title}") { repo.restoreTasks(removed) }
        return ok("Deleted task \"${t.title}\".")
    }

    private suspend fun completeTask(ref: String, said: String): JSONObject {
        val t = task(ref, openOnly = true) ?: run {
            val open = miss!!
            val done = task(ref)?.takeIf { it.done } ?: return open
            // Said twice, it is simply done. Finished a while ago, they mean another one.
            if (now() - (done.completedAt ?: 0L) > JUST_NOW) openInstead(done, this.said.lastOrNull().orEmpty().ifBlank { said })?.let { return it }
            return ok("\"${done.title}\" is already done. Nothing changed.").put("changed", false)
        }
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
            .apply { next?.let { put("next", "t${it.id}") } }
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
        val fresh = db.taskDao().getById(t.id) ?: t
        val after = decodeChecklist(fresh.checklistJson).filter { !it.done }.map { it.title }
        val what = if (already) "${items[i].title} was already ${if (done) "ticked" else "open"}, nothing changed" else "${items[i].title} ${if (done) "ticked" else "unticked"}"
        // Meru completes a normal task when its last checklist item is ticked; say so instead of asking again.
        val tail = when {
            after.isNotEmpty() -> "Left: ${after.joinToString(", ")}."
            fresh.done && !t.done -> "Every item is ticked, so the task is done."
            fresh.neverEnds -> "Every item is ticked; the task stays open."
            else -> "Every item is ticked."
        }
        return ok("\"${t.title}\": $what. $tail")
    }

    private suspend fun undoLast(): JSONObject {
        val (label, back) = undo.lastOrNull() ?: return err("nothing to undo")
        // What can't be undone any more goes too: kept, it would block everything before it.
        val said = runCatching { back() }.getOrElse { err("Meru couldn't undo that ($label): ${(it.message ?: it.javaClass.simpleName).take(200)}. Tell them. Undo again only if they ask, for the change before it.") }
        // The phone didn't answer: it stays the next thing to undo.
        if (said?.optBoolean("again") != true) undo.removeLast()
        events?.close()
        // Said again after an undo, a drink is a new one.
        counted = null
        return said ?: ok("Undone ($label).")
    }

    // ---------------------------------------------------------------- events

    private fun noCalendar() = err("this Meru has no calendar for voice")

    /** One undo entry for the whole request, with the rest. */
    private fun keep(o: Outcome): JSONObject {
        o.undo?.let { push("event", it) }
        return o.json
    }

    /** Tasks for the event rules: the same saving, whose way back goes with the event's. Runs inside [call]'s lock. */
    private inner class EventTasks : TaskBook {
        override suspend fun timed(from: Long, until: Long) = db.taskDao().observeAll().first()
            .filter { !it.done && !it.allDay && it.dueAt != null && it.dueAt in from until until }
            .map { BookTask("t${it.id}", it.title, it.dueAt!!, it.durationMinutes ?: 0) }

        override suspend fun add(args: JSONObject, heard: List<String>) = taking { addTask(args, heard.lastOrNull().orEmpty(), heard) }
        override suspend fun change(id: String, args: JSONObject, heard: List<String>) = taking { updateTask(args.put("task", id), heard.lastOrNull().orEmpty(), heard) }

        private suspend fun taking(act: suspend () -> JSONObject): Outcome {
            val before = undo.lastOrNull()
            val out = act()
            val mine = undo.lastOrNull()?.takeIf { it !== before }?.also { undo.removeLast() } ?: return Outcome(out)
            return Outcome(out) { mine.second() ?: ok("Undone (${mine.first}).") }
        }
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
        // Something else was saved, so an open question about an event is over.
        events?.close()
        push(label) { back(); null }
    }

    private fun push(label: String, back: suspend () -> JSONObject?) {
        undo.addLast(label to back)
        while (undo.size > 30) undo.removeFirst()
    }

    // ---------------------------------------------------------------- finding things

    /** Why the last lookup failed, for the caller to return as is. */
    private var miss: JSONObject? = null

    /**
     * The habit the voice picked, checked against the user's own words: "15 squats" must not
     * quietly land on Pushups. A count's unit counts as a name ("2 glasses" is Drink water), and the
     * habit of the timer that just stopped ([timed]) needs none, as long as they don't name another.
     */
    private suspend fun habit(ref: String, said: String = "", timed: Long? = null, extra: (HabitEntity) -> List<String> = { emptyList() }): HabitEntity? {
        val all = habits()
        val h = resolve(ref, all, { "h${it.id}" }, { it.title }, "habit")
        if (h == null) {
            val raw = ref.trim()
            val other = db.habitDao().observeAllIncludingDeleted().first().firstOrNull {
                "h${it.id}".equals(raw, true) || it.title.equals(raw, true)
            }
            miss = when {
                other?.pausedAt != null -> err("${other.title} is paused; resume it with resume_habit first.")
                other?.deleted == true -> err("${other.title} is archived; restore it in Meru first.")
                else -> miss
            }
            return null
        }
        val names = listOf(h.title) + (if (h.trackingMode == TrackingMode.COUNT.ordinal) listOf(unit(h)) else emptyList()) + extra(h)
        if (saidFits(said, names) || oneMoreOf(h, said) || h.id == timed && all.none { it.id != h.id && saidFits(said, listOf(it.title)) }) return h
        miss = mismatch(said, h.title, "habit", all.firstOrNull { it.id != h.id && saidFits(said, listOf(it.title, unit(it))) })
        return null
    }

    private suspend fun task(ref: String, openOnly: Boolean = false, back: Boolean = false): TaskEntity? {
        val all = db.taskDao().observeAll().first()
        val (over, open) = all.partition { it.done }
        if (openOnly) return resolve(ref, open, { "t${it.id}" }, { it.title }, "open task")
        all.firstOrNull { "t${it.id}".equals(ref.trim(), true) }?.let { return it }
        // "Reopen pay rent": the finished one of exactly that name, unless an open one has it too.
        if (back && open.none { it.title.equals(ref.trim(), true) })
            over.filter { it.title.equals(ref.trim(), true) }.maxByOrNull { it.completedAt ?: 0L }?.let { return it }
        // Among open ones first. A finished one is meant only when no open one fits, and of the same name the last.
        val some = open.ifNone(ref) { over.sortedByDescending { it.completedAt ?: 0L }.distinctBy { it.title.lowercase() } }
        return resolve(ref, some, { "t${it.id}" }, { it.title }, "task")
    }

    private fun List<TaskEntity>.ifNone(ref: String, other: () -> List<TaskEntity>): List<TaskEntity> =
        if (any { matches(ref.trim(), it.title) || it.title.equals(ref.trim(), true) }) this else other().filter { matches(ref.trim(), it.title) || it.title.equals(ref.trim(), true) }.ifEmpty { this }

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
    private fun due(a: JSONObject, keep: TaskEntity?, spoken: String): Pair<Long?, Boolean>? {
        val ds = a.optString("due_date").trim()
        val ts = a.optString("due_time").trim()
        val keptDate = keep?.dueAt?.let { localDate(it) }
        var date = if (ds.isEmpty()) keptDate else runCatching { LocalDate.parse(ds) }.getOrNull()
            ?: run { miss = err("due_date must be YYYY-MM-DD"); return null }
        // Moving a timed task to another day keeps its time unless the user gave a new one.
        val time = if (ts.isEmpty()) keep?.takeIf { !it.allDay }?.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
        else clock(ts) ?: run { miss = err("due_time must be HH:MM"); return null }
        if (time != null && date == null) date = today
        if (date == null) return null to false
        if (date < today) { miss = err("$date has passed (today is $today). Check the date with the user."); return null }
        val nowTime = Instant.ofEpochMilli(now()).atZone(zone).toLocalTime()
        // "Remind me at 7 am", said in the evening, can only be tomorrow's. Asked about only when they
        // said today, or gave an hour that may still come tonight.
        if (date == today && time != null && time < nowTime && spoken.isNotBlank() && !DAY_SAID.containsMatchIn(spoken) &&
            (HALF_SAID.containsMatchIn(spoken) || time.hour >= 12 || time.plusHours(12) <= nowTime)) date = today.plusDays(1)
        if (date == today && time != null && time < nowTime) {
            miss = err("$time today has already passed (it's ${nowTime.withSecond(0).withNano(0)}). Ask: tomorrow, or a later time?"); return null
        }
        val at = if (time != null) date.atTime(time) else date.atStartOfDay()
        return at.atZone(zone).toInstant().toEpochMilli() to (time == null)
    }

    private fun localDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    /**
     * Minutes before a timed due time to remind, or [Lead.NONE]. What the user said ([a]
     * remind_before, 0 = at the time, -1 = none), else what the task had, else the usual
     * reminder, else 10. Too close to now to ring early: at the time.
     */
    private suspend fun before(a: JSONObject, due: Long, had: Int?): Int {
        val asked = if (a.has("remind_before")) a.optInt("remind_before", Lead.SUGGESTED).coerceIn(Lead.NONE, 24 * 60) else null
        return Lead.fit(asked ?: had ?: usual() ?: Lead.SUGGESTED, due, now())
    }

    /** The reminder a timed task has now. Null for one without a time: it gets the usual one when it's given one. */
    private fun had(t: TaskEntity): Int? = if (t.dueAt == null || t.allDay) null else if (!t.reminderEnabled) Lead.NONE else t.remindBefore ?: Lead.AT_START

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

    private class Freq(val apply: (HabitEntity) -> HabitEntity, val words: String)

    /**
     * "every day", "weekdays", "Mon and Thu", "3 times a week", "4 times a month",
     * "every other day": what Meru's habit schedule can hold. Null when unreadable,
     * so the caller asks instead of silently saving the wrong schedule.
     */
    private fun frequency(raw: String): Freq? {
        var w = raw.lowercase().trim()
        if (w.isEmpty() || w.contains("every day") || w.contains("daily") || w == "day") {
            return Freq({ it.copy(frequencyMode = FrequencyMode.DAILY.ordinal) }, "every day")
        }
        w = w.replace(Regex("""\bonce\b"""), "1").replace(Regex("""\btwice\b"""), "2")
            .replace(Regex("""\bthrice\b"""), "3").replace('-', ' ')
        val count = """(?:\d+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty)(?:\s+(?:one|two|three|four|five|six|seven|eight|nine))?"""
        Regex("""\b($count)\s*(?:times?|days?|x)?\s*(?:a|per)\s*week\b""").find(w)?.let { m ->
            val n = numbers(m.groupValues[1]).firstOrNull()?.toInt()?.coerceIn(1, 7) ?: return null
            return Freq({ it.copy(frequencyMode = FrequencyMode.WEEKLY.ordinal, timesPerWeek = n) }, "$n ${if (n == 1) "time" else "times"} a week")
        }
        Regex("""\b($count)\s*(?:times?|days?|x)?\s*(?:a|per)\s*month\b""").find(w)?.let { m ->
            val n = numbers(m.groupValues[1]).firstOrNull()?.toInt()?.coerceIn(1, 28) ?: return null
            return Freq({ it.copy(frequencyMode = FrequencyMode.MONTHLY.ordinal, timesPerMonth = n) }, "$n ${if (n == 1) "time" else "times"} a month")
        }
        Regex("""\bevery\s+(other|second|\d+)\s+days?\b""").find(w)?.let { m ->
            val n = if (m.groupValues[1] == "other" || m.groupValues[1] == "second") 2 else m.groupValues[1].toIntOrNull() ?: return null
            return Freq({ it.copy(frequencyMode = FrequencyMode.INTERVAL.ordinal, intervalDays = n.coerceIn(1, 365)) }, "every $n days")
        }
        if (Regex("""\bweekdays?\b""").containsMatchIn(w)) return Freq({ it.copy(frequencyMode = FrequencyMode.WEEKDAYS.ordinal, weekdays = "1,2,3,4,5") }, "on weekdays")
        if (Regex("""\bweekends?\b""").containsMatchIn(w)) return Freq({ it.copy(frequencyMode = FrequencyMode.WEEKDAYS.ordinal, weekdays = "6,7") }, "on weekends")
        if (Regex("""\bweekly\b""").containsMatchIn(w)) return Freq({ it.copy(frequencyMode = FrequencyMode.WEEKLY.ordinal, timesPerWeek = 1) }, "1 time a week")
        if (Regex("""\bmonthly\b""").containsMatchIn(w)) return Freq({ it.copy(frequencyMode = FrequencyMode.MONTHLY.ordinal, timesPerMonth = 1) }, "1 time a month")
        val days = DAY_TOKEN.findAll(w).map { DAY_MAP.getValue(it.value) }.distinct().sorted().toList()
        if (days.isNotEmpty()) {
            return Freq({ it.copy(frequencyMode = FrequencyMode.WEEKDAYS.ordinal, weekdays = days.joinToString(",")) },
                "on " + days.joinToString(", ") { DAY_SHORT[it - 1] })
        }
        return null
    }

    /** "HH:MM" -> minutes of day. */
    private fun clockText(minute: Int): String {
        val m = ((minute % 1440) + 1440) % 1440
        return String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60)
    }

    /** When the habit's single nudge comes, as the habit editor works it out. */
    private fun plannedNudge(h: HabitEntity, others: List<HabitEntity>): Int {
        val start = windowStart(h, others) ?: return 9 * 60
        return when (h.planKind) {
            PlanKind.CLOCK.ordinal -> start
            else -> (start + AFTER_NUDGE_MINUTES).coerceAtMost(24 * 60 - 1)
        }
    }

    /**
     * Reads "HH:MM", "after <habit>" or "anytime" into
     * the plan columns. Returns (habit, words, error): words on success, error on failure.
     */
    private suspend fun planChange(h: HabitEntity, raw: String): Triple<HabitEntity?, String?, String?> {
        val text = raw.trim()
        val w = text.lowercase()
        if (w == "anytime" || w == "any time" || w == "no set time") {
            return Triple(h.copy(planKind = PlanKind.ANYTIME.ordinal, afterHabitId = null, planMinute = null), "anytime", null)
        }
        clock(w)?.let { t ->
            val m = t.hour * 60 + t.minute
            return Triple(h.copy(planKind = PlanKind.CLOCK.ordinal, afterHabitId = null, planMinute = m), "at ${clockText(m)}", null)
        }
        if (!w.startsWith("after ") && !w.startsWith("following ")) return Triple(null, null, "when must be HH:MM, after <habit>, or anytime")
        val name = text.substringAfter(' ').trim()
        if (name.isEmpty()) return Triple(null, null, "when must name a habit")
        val others = habits().filter { it.id != h.id }
        val other = others.firstOrNull { it.title.equals(name, true) } ?: others.filter { matches(name, it.title) }.singleOrNull()
            ?: return Triple(null, null, "no habit called '$name'. Ask what time it should be, or which habit it follows")
        return Triple(h.copy(planKind = PlanKind.AFTER_HABIT.ordinal, afterHabitId = other.id, planMinute = null), "after ${other.title}", null)
    }

    private suspend fun resolveTags(names: List<String>): Set<Long>? {
        if (names.isEmpty()) return emptySet()
        val out = linkedSetOf<Long>()
        val existing = repo.tags.first().toMutableList()
        for (raw in names) {
            val clean = raw.trim().take(32)
            if (clean.isEmpty()) continue
            val found = existing.firstOrNull { it.name.equals(clean, true) }
            val tag = found ?: runCatching { repo.createOrGetTag(clean) }.getOrNull()?.also { existing += it }
                ?: run { miss = err("couldn't create tag '$clean'"); return null }
            if (tag.id <= 0L) { miss = err("couldn't create tag '$clean'"); return null }
            out += tag.id
        }
        return out
    }

    private suspend fun existingTagIds(names: List<String>): Set<Long>? {
        if (names.isEmpty()) return emptySet()
        val all = repo.tags.first()
        val out = linkedSetOf<Long>()
        for (raw in names) {
            val clean = raw.trim()
            if (clean.isEmpty()) continue
            val tag = all.firstOrNull { it.name.equals(clean, true) }
                ?: run { miss = err("no tag called '$clean'. Tags: ${all.joinToString { it.name }.ifBlank { "none" }}"); return null }
            out += tag.id
        }
        return out
    }

    // ---------------------------------------------------------------- words

    private fun saidFits(said: String, names: List<String>): Boolean {
        val sw = words(SpokenDay.without(said)).filter { it !in STOP && it.toDoubleOrNull() == null }
        if (sw.isEmpty() || sw.all { it in POINTING }) return true
        val nw = names.flatMap { words(it) }.filter { it !in STOP }
        return sw.any { w -> nw.any { n -> same(w, n) } }
    }

    private fun matches(q: String, title: String): Boolean {
        val qw = words(q).filter { it !in STOP }
        val tw = words(title)
        if (qw.isEmpty()) return false
        return qw.all { w -> tw.any { t -> same(w, t) } }
    }

    private fun same(w: String, t: String) = t == w || (w.length >= 3 && t.length >= 3 && (t.startsWith(w.take(5)) || w.startsWith(t.take(5))))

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

    /** Something they asked for that was not saved with the rest: it has to be said. */
    private fun JSONObject.problem(vararg what: String?) = apply { what.filterNotNull().ifEmpty { null }?.let { put("problems", JSONArray(it)) } }
    private fun ok(say: String) = JSONObject().put("ok", true).put("say", say)
    private fun err(msg: String) = JSONObject().put("error", msg)

    companion object {
        /** Minutes before a timed task or event that Meru reminds, unless the user says otherwise. */
        private const val MAX_TEXT = 1_000
        /** The most of notes that is sent or taken at once. */
        private const val NOTE_SHOWN = 4_000
        private const val JUST_NOW = 10 * 60_000L
        /** Their words are about something finished. */
        private val FINISHED = Regex("""\b(finish\w*|complet\w*|done|did|didn.?t|have i|already|log ?book|history|re-?open\w*|un-?check\w*|un-?tick\w*|ticked|checked|closed|restore\w*|(?:bring|brought|put|take|move)\b.*\bback|(?:crossed|marked)\b.*\boff|by mistake)\b""")
        private const val MAX_ANSWER = 8_000
        private const val SAME_DRINK_MS = 15_000L
        private const val ONE_MORE_MS = 10 * 60_000L

        private val STOP = setOf(
            "the", "a", "an", "my", "to", "for", "of", "and", "habit", "task", "i", "did", "do", "done", "went", "go", "some", "today",
            "just", "finished", "made", "make", "got", "had", "have", "it", "this", "that", "with", "on", "in", "at",
        )
        private val ONE_DAY = Regex("""\b(today|tonight|tomorrow|this (morning|afternoon|evening)|just (this )?once|(on |this |next )(mon|tues|wednes|thurs|fri|satur|sun)day)\b""")
        /** They want a new task, whatever they have. */
        private val ANOTHER_TASK = Regex("""\b(add|new|another|create|make|second|again|too|remind me)\b""")
        private val FOR_GOOD = Regex("""\b(always|from now on|every|usual|usually|normally|for good|permanently|daily|weekly|each|schedule|weekdays|weekends|(starting|from) (from |on )?(today|tonight|tomorrow|this|next|now|\w+day)|(mon|tues|wednes|thurs|fri|satur|sun)days)\b""")
        private val DUE = listOf("due_date", "due_time", "remind_before")
        private val DEADLINE = Regex("""\b(due|deadline|overdue|by|until|hand(ed)? in|submit(ted)?)\b""")
        /** Words about drinking that don't say which drink. */
        private val DRINKING = setOf("drink", "drinks", "drank", "drinking", "daily", "more", "another")
        private val DRINK_UNITS = setOf("glass", "cup", "mug", "bottle", "can", "pint", "litre", "liter", "ml", "l", "oz", "ounce", "shot", "sip")
        /** How long "I did 12 minutes" is still about the timer that was just stopped. */
        private const val AFTER_STOP_MS = 3 * 60_000L
        private val STOPS = Regex("""\b(stop|stopped|finish|finished|end)\b|\bi('m| am) done\b""")
        /** Another time than the one the timer measured. */
        private val APART = setOf("also", "too", "earlier", "before", "morning", "afternoon", "evening", "else")
        private val MORE = setOf("more", "another", "again", "extra")
        /** More than none, but not how many. */
        private val VAGUE = setOf("half", "quarter", "few", "couple", "several", "some")
        /** Words that agree with or point at what Meru or the voice just named. They name nothing else. */
        private val POINTING = setOf(
            "yes", "yeah", "yep", "ok", "okay", "sure", "please", "right", "correct", "s", "go", "ahead", "do", "no",
            "mark", "tick", "check", "checked", "off", "existing", "current", "one", "same", "again", "already",
        )
        private val DAY_SAID = Regex("""\b(today|tonight|this (morning|afternoon|evening)|yesterday|mon|tues?|wed(nes)?|thu(rs)?|fri|sat(ur)?|sun)(day)?\b""", RegexOption.IGNORE_CASE)
        private val HALF_SAID = Regex("""\b([ap]\.?\s?m|morning|afternoon|evening|night|noon|midnight)\b|\d\s?[ap]\.?m\b""", RegexOption.IGNORE_CASE)
        private val DAY_SHORT = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        private val DAY_MAP = mapOf(
            "monday" to 1, "mondays" to 1, "mon" to 1,
            "tuesday" to 2, "tuesdays" to 2, "tues" to 2, "tue" to 2,
            "wednesday" to 3, "wednesdays" to 3, "weds" to 3, "wed" to 3,
            "thursday" to 4, "thursdays" to 4, "thurs" to 4, "thur" to 4, "thu" to 4,
            "friday" to 5, "fridays" to 5, "fri" to 5,
            "saturday" to 6, "saturdays" to 6, "sat" to 6,
            "sunday" to 7, "sundays" to 7, "sun" to 7,
        )
        private val DAY_TOKEN = Regex("\\b(" + DAY_MAP.keys.sortedByDescending { it.length }.joinToString("|") + ")\\b")
        private val SMALL = listOf(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
            "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
        )
        private val TENS = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)

        /** The same word, one or many: "glass" and "glasses", never "water" and "watermelon". */
        private fun sameWord(a: String, b: String) = a == b || a == b + "s" || b == a + "s" || a == b + "es" || b == a + "es"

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
    }
}
