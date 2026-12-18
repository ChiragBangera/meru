package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/*
 * A pretend Meru shaped like the real one: habits that are a check, a count or minutes
 * (some with steps), one focus timer, tasks with priority, stage and checklist, and calendar
 * events. Plain Kotlin, no Android, so the voice tests can run it on a laptop too.
 *
 * The rules that came out of the phone tests (15 Dec 2026):
 * - The voice never retypes data. Everything has a short id ("h2", "t4", "L1"); search results
 *   stay here as a list and are added by reference, so 24 races can't become 30.
 * - One action per thing Meru tracks (check, count, minutes, step, timer, checklist), so
 *   "I'm starting to meditate" has somewhere to go other than "tick".
 * - The app checks before it saves: past dates, duplicates, ambiguous names. Big batches
 *   return a preview first and need confirmed=true.
 * - Every change answers with `say`: what the app actually saved, for the voice to read back.
 *   Every change can be undone.
 */

enum class Kind { CHECK, COUNT, MINUTES }
enum class Stage { NEXT, DOING, WAITING, DONE }

data class Step(val title: String, val done: Boolean = false)
data class Habit(
    val id: String, val title: String, val kind: Kind, val target: Double = 1.0, val unit: String = "",
    val steps: List<Step> = emptyList(), val checked: Boolean = false, val amount: Double = 0.0, val often: String = "every day",
) {
    val complete: Boolean get() = when (kind) {
        Kind.CHECK -> checked
        else -> amount >= target
    }
}
data class CheckItem(val title: String, val done: Boolean = false)
data class Task(
    val id: String, val title: String, val dueDate: LocalDate? = null, val dueTime: LocalTime? = null,
    val priority: Int = 1, val stage: Stage = Stage.NEXT, val checklist: List<CheckItem> = emptyList(),
    val repeat: String = "", val notes: String = "", val minutes: Int = 0,
    /** Minutes before the due time to remind; null without a time. Meru's default: 10. */
    val remindBefore: Int? = null,
) {
    val done: Boolean get() = stage == Stage.DONE
}
data class Event(
    val id: String, val title: String, val date: LocalDate, val time: LocalTime?, val yearly: Boolean, val note: String = "",
    val endDate: LocalDate? = null, val allDay: Boolean = false, val remindAt: LocalTime? = null, val remindBefore: Int? = null,
)
data class Timer(val targetId: String, val title: String, val startedAt: LocalDateTime, val plannedMinutes: Int?)
/** One dated result. No time means the source didn't give one; endDate when it spans several days. */
data class Row(val date: LocalDate, val title: String, val time: LocalTime?, val zone: String, val endDate: LocalDate? = null)
/** looked: a page was read after this list came back, so missing start times were looked for once. */
data class FoundList(val id: String, val what: String, val rows: List<Row>, val looked: Boolean = false)

data class MeruState(
    val habits: List<Habit>,
    val tasks: List<Task>,
    val events: List<Event> = emptyList(),
    val timer: Timer? = null,
    /** The day log (kind, when) and notes, as in Meru v25. */
    val dayLog: List<Pair<String, LocalDateTime>> = emptyList(),
    val notes: List<String> = emptyList(),
)

class FakeMeru(
    private val now: () -> LocalDateTime = { LocalDateTime.now() },
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val existingLunch: Boolean = false,
    private val onChange: () -> Unit = {},
) : MeruPort {
    override val label = "pretend Meru"
    override val actions = setOf("report")

    override fun call(name: String, args: JSONObject, heard: List<String>): JSONObject = call(name, args)

    private val lock = Any()
    private var state: MeruState = seed()
    private val undo = ArrayDeque<Pair<String, MeruState>>()
    private val lists = linkedMapOf<String, FoundList>()
    private var nextTask = 10
    /** What stop_timer just logged, so the same minutes aren't logged twice (eval 15 Dec: 12 became 24). */
    private var timerLogged: Triple<String, Double, LocalDateTime>? = null
    private var nextHabit = 7
    private var nextEvent = 1
    private var nextList = 1

    fun snapshot(): MeruState = synchronized(lock) { state }

    private fun seed(): MeruState {
        val today = now().toLocalDate()
        return MeruState(
            habits = listOf(
                Habit("h1", "Meditate", Kind.MINUTES, 10.0, "minutes"),
                Habit("h2", "Drink water", Kind.COUNT, 8.0, "glasses", amount = 2.0),
                Habit("h3", "Read", Kind.MINUTES, 20.0, "minutes"),
                Habit("h4", "Run", Kind.CHECK),
                Habit("h5", "Morning routine", Kind.CHECK, steps = listOf(Step("Make bed", true), Step("Stretch"), Step("Journal"))),
                Habit("h6", "Pushups", Kind.COUNT, 50.0, "pushups"),
            ) + if (existingLunch) listOf(Habit("hLunch", "Lunch", Kind.CHECK)) else emptyList(),
            tasks = listOf(
                Task("t1", "Call the bank", today, LocalTime.of(10, 0), priority = 2),
                Task("t2", "Pay electricity bill", today.minusDays(1), priority = 1),
                Task("t3", "Buy groceries", today, checklist = listOf(CheckItem("Milk"), CheckItem("Eggs"), CheckItem("Bread"), CheckItem("Coffee"))),
                Task(
                    "t4", "Finish the quarterly report", today.plusDays(3), stage = Stage.DOING, priority = 2,
                    checklist = listOf(CheckItem("Draft", true), CheckItem("Charts"), CheckItem("Send to the team")),
                ),
                Task("t5", "Book a dentist appointment", priority = 0),
            ),
        )
    }

    // ---------------------------------------------------------------- tools

    fun call(name: String, a: JSONObject): JSONObject = when (name) {
        "get_today" -> today()
        "get_stats" -> stats(a.optString("span"), a.optString("habit"))
        "report" -> report(a)
        "log_day" -> logDay(a)
        "add_note" -> write("add note") { if (a.optString("text").isBlank()) err("no text") else { state = state.copy(notes = state.notes + a.optString("text").trim()); ok("Noted.") } }
        "find" -> find(a.optString("query"), a.optString("kind"))
        "check_habit" -> checkHabit(a.optString("habit"), a.optBoolean("done", true), a.optString("said"))
        "add_count" -> addCount(a.optString("habit"), a.optDouble("amount", 1.0), a.optString("said"))
        "log_minutes" -> logMinutes(a.optString("habit"), a.optDouble("minutes", 0.0), a.optString("said"))
        "tick_step" -> tickStep(a.optString("habit"), a.optString("step"), a.optBoolean("done", true), a.optString("said"))
        "start_timer" -> startTimer(a.optString("for"), a.optInt("minutes", 0).takeIf { it > 0 }, a.optString("said"))
        "add_habit" -> addHabit(a)
        "update_habit" -> updateHabit(a)
        "stop_timer" -> stopTimer(a.optInt("minutes", 0).takeIf { it > 0 })
        "add_task" -> addTask(a)
        "update_task" -> updateTask(a)
        "complete_task" -> completeTask(a.optString("task"), a.optString("said"))
        "tick_checklist_item" -> tickItem(a.optString("task"), a.optString("item"), a.optBoolean("done", true), a.optString("said"))
        "add_events" -> addEvents(a)
        "update_event" -> updateEvent(a)
        "undo" -> undoLast()
        else -> err("unknown tool $name")
    }

    /** Pretend day log and notes for offline demos. */
    val dayLog get() = state.dayLog
    val notes get() = state.notes

    private var pendingLog: JSONObject? = null

    private fun logDay(request: JSONObject): JSONObject = write("log ${request.optString("kind")}") {
        val reply = request.optString("kind") == "reply"
        val a = if (reply) pendingLog ?: return@write err("Which entry?") else request
        pendingLog = null
        val kind = a.optString("kind").lowercase().trim()
        if (kind !in listOf("sleep", "wake", "meal", "snack", "drink")) return@write err("Unknown kind")
        val given = a.optString("at").trim()
        var at = if (given.isEmpty()) now() else (clock(given)?.let { now().toLocalDate().atTime(it) } ?: return@write err("at must be HH:MM"))
        if (at.isAfter(now())) {
            if (kind != "sleep") return@write err("That time is later than now.")
            at = at.minusDays(1)
        }
        val label = a.optString("label").lowercase().trim()
        fun ask(text: String) = JSONObject().put("needs_answer", true).put("say", text)
        if (kind == "meal" && label !in listOf("breakfast", "lunch", "dinner")) return@write ask("Which meal was it?")
        val name = if (kind == "meal") label else kind
        val matched = state.habits.singleOrNull { it.kind == Kind.CHECK && it.steps.isEmpty() && it.title.equals(name, true) }
        if (matched?.complete == true && !reply && request.optString("choice") != "log") {
            return@write ok("${matched.title} already checked. Nothing changed.").put("changed", false)
        }
        val choice = request.optString("choice")
        val said = request.optString("said").lowercase()
        if (choice == "cancel") return@write ok("Nothing saved.").put("changed", false)
        val create = reply && matched == null && choice == "create" && listOf("add", "create", "make").any { it in said }
        if ((kind in listOf("meal", "snack") || kind == "wake" && matched != null) && (!reply || matched == null && !create && choice != "log") &&
            "log" !in said && !("done" in said && matched != null)) {
            pendingLog = JSONObject(a.toString()).put("at", at.format(DateTimeFormatter.ofPattern("HH:mm")))
            return@write ask(if (matched != null) "Check off ${matched.title} and save in Day log?" else "Create a daily $name habit and check it off, or just log it?")
        }
        if (create) state = state.copy(habits = state.habits + Habit("h${nextHabit++}",
            name.replaceFirstChar { it.uppercase() }, Kind.CHECK, checked = true))
        if (matched != null && choice != "log" && "log" !in said) {
            if (matched.complete) return@write ok("${matched.title} already checked. Nothing changed.")
            replace(matched.copy(checked = true))
        }
        val word = when (kind) { "sleep" -> "Sleep"; "wake" -> "Waking"; "snack" -> "A snack"; "drink" -> "A drink"; else -> label.replaceFirstChar { it.uppercase() } }
        state = state.copy(dayLog = state.dayLog + (kind to at))
        val what = a.optString("what").trim()
        val checked = if (matched != null && choice != "log" && "log" !in said) "$word checked off and" else word
        ok("$checked logged at ${at.format(DateTimeFormatter.ofPattern("HH:mm"))}" + (if (what.isNotEmpty()) ": $what" else "") + ".").apply {
            if (kind == "meal" && (create || matched != null && choice != "log" && "log" !in said)) put("checked_meal", label)
        }
    }

    /** Pretend history for report, shaped like Meru's answer (the real numbers come from Meru's Reports). */
    private fun report(a: JSONObject): JSONObject = synchronized(lock) {
        val measure = a.optString("measure")
        if (measure !in listOf("times", "amount", "consistency", "streak", "days", "log", "tasks_done", "sessions", "plan")) return err("unknown measure")
        val about = a.optString("about")
        val hs = state.habits.filter { about.isBlank() || about == "habits" || about == "everything" || it.id == about || it.title.contains(about, true) }
        if (hs.isEmpty() && measure != "tasks_done" && measure != "log") return JSONObject().put("ok", true).put("answer", JSONArray(listOf("Nothing in Meru is called \"$about\".")))
        val lines = when (measure) {
            "times" -> hs.map { "${it.title}: usually 13:20 (middle of 5 days), earliest 13:05, latest 13:45" }
            "amount" -> hs.map { "${it.title}: ${num(it.target * 5)} ${it.unit.ifBlank { "times" }} on 5 days" }
            "tasks_done" -> listOf("3 tasks finished: 2 on time, 1 late", "Open now: ${state.tasks.count { !it.done }}")
            else -> hs.map { "${it.title}: kept 5 of 7 planned days, missed 2" }
        }
        JSONObject().put("ok", true).put("range", "Last 7 days").put("basis", "pretend data").put("answer", JSONArray(lines))
    }

    /** Pretend history: steady, so tests can count on it. Shaped like Meru's own answer. */
    private fun stats(span: String, habit: String): JSONObject = synchronized(lock) {
        val days = when { span.contains("year", true) -> 350; span.contains("month", true) -> 30; else -> 7 }
        val title = when (days) { 7 -> "Last 7 days"; 30 -> "Last 30 days"; else -> "This year" }
        val pick = state.habits.filter { habit.isBlank() || it.id == habit }
        if (pick.isEmpty()) return err("No habit $habit. Use find.")
        JSONObject().put("ok", true).put("span", title)
            .apply { if (habit.isBlank()) put("on_plan", "71% · ${days * 5 / 7} of ${days} planned days kept.").put("tasks_done", days / 2) }
            .put("habits", JSONArray(pick.map { "${it.title} · kept ${days * 5 / 7} of $days days" }))
    }

    private fun today(): JSONObject = synchronized(lock) {
        val s = state
        val d = now().toLocalDate()
        val habits = JSONArray()
        s.habits.forEach { h ->
            val o = JSONObject().put("id", h.id).put("title", h.title).put("kind", h.kind.name.lowercase())
                .put("progress", progress(h)).put("done", h.complete)
            if (h.steps.isNotEmpty()) o.put("steps", JSONArray(h.steps.mapIndexed { i, st -> "${i + 1} ${st.title}${if (st.done) " ✓" else ""}" }))
            habits.put(o)
        }
        val tasks = JSONArray()
        s.tasks.filter { !it.done }.sortedWith(compareBy({ it.dueDate ?: LocalDate.MAX }, { -it.priority })).forEach { t ->
            tasks.put(taskJson(t, d))
        }
        val upcoming = s.events.filter { it.date >= d }.sortedWith(compareBy({ it.date }, { it.time ?: LocalTime.MIN }))
        JSONObject()
            .put("now", now().format(DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", Locale.ENGLISH)) + " ($zone)")
            .put("habits", habits)
            .put("timer", s.timer?.let { "${it.title} (${it.targetId}), ${elapsed(it)} min so far" + (it.plannedMinutes?.let { p -> " of $p" } ?: "") } ?: "none")
            .put("open_tasks", tasks)
            .put("calendar", JSONObject().put("count", s.events.size).put("next", JSONArray(upcoming.take(5).map { "${it.id} ${it.title}: ${whenOf(it)}" })))
    }

    /**
     * The short start-of-session picture: re-read on every turn, so only ids, names and today's
     * progress. Checklists, steps and later tasks come from get_today when they're needed.
     */
    override fun brief(): String = synchronized(lock) {
        val d = now().toLocalDate()
        val h = state.habits.joinToString("; ") {
            "${it.id} ${it.title} ${if (it.kind == Kind.CHECK && it.steps.isEmpty()) (if (it.checked) "done" else "to do") else progress(it)}" +
                (if (it.steps.isNotEmpty()) " (steps: ${it.steps.joinToString(", ") { st -> st.title + if (st.done) " ✓" else "" }})" else "")
        }
        val open = state.tasks.filter { !it.done }
        val now = open.filter { it.dueDate != null && it.dueDate <= d }
        val t = now.joinToString("; ") {
            "${it.id} ${it.title} ${if (it.dueDate!! < d) "overdue" else human(it.dueDate, it.dueTime)}" +
                it.checklist.filter { c -> !c.done }.takeIf { l -> l.isNotEmpty() }?.let { l -> " (items: ${l.take(6).joinToString(", ") { c -> c.title }})" }.orEmpty()
        }
        "Habits: $h. Timer: ${state.timer?.let { "${it.title} running" } ?: "none"}. Due now: ${t.ifBlank { "nothing" }}" +
            (if (open.size > now.size) "; ${open.size - now.size} more open tasks" else "") + ". Calendar: ${state.events.size} events" + state.events.filter { it.date >= d }.sortedBy { it.date }.take(2).joinToString("") { "; ${it.id} ${it.title} ${human(it.date, it.time)}" } + "."
    }

    private fun taskJson(t: Task, d: LocalDate): JSONObject {
        val o = JSONObject().put("id", t.id).put("title", t.title).put("due", human(t.dueDate, t.dueTime))
            .put("priority", priorityName(t.priority)).put("stage", t.stage.name.lowercase())
        if (t.dueDate != null && t.dueDate < d) o.put("overdue", true)
        if (t.repeat.isNotBlank()) o.put("repeat", t.repeat)
        if (t.checklist.isNotEmpty()) o.put("checklist", JSONArray(t.checklist.mapIndexed { i, c -> "${i + 1} ${c.title}${if (c.done) " ✓" else ""}" }))
        return o
    }

    private fun find(query: String, kind: String): JSONObject = synchronized(lock) {
        val q = query.trim()
        if (q.isEmpty()) return err("say what to look for")
        val out = JSONArray()
        if (kind.isBlank() || kind == "habit") state.habits.filter { matches(q, it.title) }.forEach { out.put(JSONObject().put("id", it.id).put("habit", it.title).put("progress", progress(it))) }
        if (kind.isBlank() || kind == "task") state.tasks.filter { matches(q, it.title) || it.checklist.any { c -> matches(q, c.title) } }
            .forEach { out.put(taskJson(it, now().toLocalDate()).put("done", it.done)) }
        if (kind.isBlank() || kind == "event") state.events.filter { matches(q, it.title) }.take(10)
            .forEach { out.put(JSONObject().put("id", it.id).put("event", it.title).put("when", human(it.date, it.time))) }
        // Like Meru: a habit already done today is said plainly, so no second one is offered.
        val done = if (kind.isBlank() || kind == "habit") state.habits.filter { it.complete && matches(q, it.title) }.map { it.title } else emptyList()
        JSONObject().put("matches", out).put("count", out.length())
            .apply { if (done.isNotEmpty()) put("say", "${done.joinToString(", ")} already checked off today. Nothing to create.") }
    }

    private fun checkHabit(ref: String, done: Boolean, said: String): JSONObject = write("check ${ref}") {
        val h = habit(ref, said) ?: return@write it
        val updated = when (h.kind) {
            Kind.CHECK -> h.copy(checked = done, steps = h.steps.map { st -> st.copy(done = done) })
            // "I did my pushups": the whole target, the same as a long-press in Meru.
            else -> h.copy(amount = if (done) maxOf(h.amount, h.target) else 0.0)
        }
        replace(updated)
        ok("${h.title}: ${if (updated.complete) "done for today" else "not done"}${if (h.kind != Kind.CHECK) " (${progress(updated)})" else ""}.")
    }

    private fun addCount(ref: String, amount: Double, said: String): JSONObject = write("count $ref") {
        val h = habit(ref, said) ?: return@write it
        if (h.kind != Kind.COUNT) return@write wrongKind(h, "add_count")
        val updated = h.copy(amount = maxOf(0.0, h.amount + amount))
        replace(updated)
        ok("${h.title}: ${progress(updated)}${if (updated.complete) ", done for today" else ""}.")
    }

    private fun logMinutes(ref: String, minutes: Double, said: String): JSONObject = write("minutes $ref") {
        val h = habit(ref, said) ?: return@write it
        if (minutes <= 0) return@write err("say how many minutes")
        timerLogged?.let { (id, m, at) ->
            if (id == h.id && m == minutes && ChronoUnit.SECONDS.between(at, now()) < 120) {
                return@write err("stop_timer already logged these $m minutes for ${h.title}; nothing more to log")
            }
        }
        val updated = when (h.kind) {
            Kind.MINUTES -> h.copy(amount = h.amount + minutes)
            Kind.CHECK -> h.copy(checked = true)
            Kind.COUNT -> return@write wrongKind(h, "log_minutes")
        }
        replace(updated)
        ok("${h.title}: ${if (h.kind == Kind.MINUTES) progress(updated) else "done for today"}${if (updated.complete && h.kind == Kind.MINUTES) ", done for today" else ""}.")
    }

    private fun tickStep(ref: String, stepRef: String, done: Boolean, said: String): JSONObject = write("step $ref") {
        // The user names the step ("made my bed"), so the words are checked against the habit and its steps.
        val h = habit(ref, said, extra = { x -> x.steps.map { st -> st.title } }) ?: return@write it
        if (h.steps.isEmpty()) return@write err("${h.title} has no steps; use check_habit")
        val i = pick(stepRef, h.steps.map { s -> s.title }) ?: return@write err("no step '$stepRef' in ${h.title}. Steps: ${h.steps.mapIndexed { n, s -> "${n + 1} ${s.title}" }.joinToString(", ")}")
        val steps = h.steps.mapIndexed { n, s -> if (n == i) s.copy(done = done) else s }
        val updated = h.copy(steps = steps, checked = steps.all { s -> s.done })
        replace(updated)
        val left = steps.filter { s -> !s.done }.map { s -> s.title }
        ok("${h.title}: ${steps[i].title} ${if (done) "ticked" else "unticked"}. " + if (left.isEmpty()) "All steps done, habit done for today." else "Left: ${left.joinToString(", ")}.")
    }

    private fun startTimer(ref: String, minutes: Int?, said: String): JSONObject = write("timer start") {
        state.timer?.let { t -> return@write err("a timer is already running for ${t.title} (${elapsed(t)} min). Ask whether to stop it first (stop_timer).") }
        val (id, title) = habitOrTask(ref) ?: return@write it
        if (!saidFits(said, listOf(title))) return@write mismatch(said, title, "habit or task")
        val h = state.habits.firstOrNull { h -> h.id == id }
        if (h?.kind == Kind.COUNT) return@write err("${h.title} counts ${h.unit}, it isn't timed; use add_count")
        val planned = minutes ?: h?.takeIf { x -> x.kind == Kind.MINUTES }?.let { x -> (x.target - x.amount).toInt().coerceAtLeast(1) }
        state = state.copy(timer = Timer(id, title, now(), planned))
        ok("Timer started for $title" + (planned?.let { p -> ", $p minutes; Meru tells them when it's up" } ?: "") + ".")
    }

    private fun stopTimer(minutesSaid: Int?): JSONObject = write("timer stop") {
        val t = state.timer ?: return@write err("no timer is running")
        val m = minutesSaid ?: elapsed(t).coerceAtLeast(1)
        state = state.copy(timer = null)
        val h = state.habits.firstOrNull { it.id == t.targetId }
        timerLogged = Triple(t.targetId, m.toDouble(), now())
        val said = if (h != null) {
            val updated = if (h.kind == Kind.MINUTES) h.copy(amount = h.amount + m) else h.copy(checked = true)
            replace(updated)
            "${h.title}: $m min logged, ${if (h.kind == Kind.MINUTES) progress(updated) else "done for today"}${if (updated.complete && h.kind == Kind.MINUTES) ", done for today" else ""}."
        } else {
            state = state.copy(tasks = state.tasks.map { x -> if (x.id == t.targetId) x.copy(minutes = x.minutes + m) else x })
            "${t.title}: $m min of focus logged."
        }
        ok(said)
    }

    private fun addTask(a: JSONObject): JSONObject = write("add task") {
        val title = a.optString("title").trim()
        if (title.isEmpty()) return@write err("no title")
        val (date, time) = due(a) ?: return@write it
        val t = Task(
            "t${nextTask++}", title, date, time, priority(a.optString("priority"), 1),
            checklist = strings(a.optJSONArray("checklist")).map { s -> CheckItem(s) },
            repeat = a.optString("repeat").trim(), notes = a.optString("notes").trim(),
            remindBefore = if (time != null) (if (a.has("remind_before")) a.optInt("remind_before").coerceIn(0, 24 * 60) else DEFAULT_BEFORE) else null,
        )
        state = state.copy(tasks = state.tasks + t)
        ok(
            "Added \"${t.title}\", ${human(t.dueDate, t.dueTime)}" + taskReminder(t) +
                (if (t.repeat.isNotBlank()) ", repeats ${t.repeat}" else "") +
                (if (t.priority != 1) ", ${priorityName(t.priority)} priority" else "") +
                (if (t.checklist.isNotEmpty()) ", with ${t.checklist.size} checklist items" else "") + ".",
        ).put("id", t.id)
    }

    /** As Meru says it: ", reminder at 14:50 (10 minutes before)". */
    private fun taskReminder(t: Task): String {
        val at = t.dueTime ?: return ""
        val m = t.remindBefore ?: 0
        val when_ = at.minusMinutes(m.toLong()).format(DateTimeFormatter.ofPattern("HH:mm"))
        return if (m == 0) ", reminder at $when_" else ", reminder at $when_ ($m minutes before)"
    }

    private fun updateTask(a: JSONObject): JSONObject = write("change task") {
        val t = task(a.optString("task")) ?: return@write it
        var u = t
        val changed = mutableListOf<String>()
        a.optString("title").trim().takeIf { s -> s.isNotEmpty() && s != t.title }?.let { s -> u = u.copy(title = s); changed += "renamed to \"$s\"" }
        if (a.has("due_date") || a.has("due_time")) {
            val (d, tm) = due(a, keepDate = t.dueDate) ?: return@write it
            u = u.copy(dueDate = d, dueTime = tm); changed += "due ${human(d, tm)}"
        }
        a.optString("priority").takeIf { s -> s.isNotBlank() }?.let { s -> u = u.copy(priority = priority(s, t.priority)); changed += "${priorityName(u.priority)} priority" }
        a.optString("stage").takeIf { s -> s.isNotBlank() }?.let { s ->
            val st = Stage.entries.firstOrNull { e -> e.name.equals(s.trim(), true) } ?: return@write err("stage must be next, doing, waiting or done")
            u = u.copy(stage = st); changed += "moved to ${st.name.lowercase()}"
        }
        strings(a.optJSONArray("add_checklist")).takeIf { l -> l.isNotEmpty() }?.let { l -> u = u.copy(checklist = u.checklist + l.map { s -> CheckItem(s) }); changed += "added ${l.joinToString(", ")} to the checklist" }
        a.optString("repeat").takeIf { s -> s.isNotBlank() }?.let { s -> u = u.copy(repeat = if (s == "none") "" else s); changed += if (s == "none") "no longer repeats" else "repeats $s" }
        a.optString("notes").takeIf { s -> s.isNotBlank() }?.let { s -> u = u.copy(notes = s); changed += "note saved" }
        if (changed.isEmpty()) return@write err("nothing to change")
        state = state.copy(tasks = state.tasks.map { x -> if (x.id == t.id) u else x })
        ok("\"${u.title}\": ${changed.joinToString("; ")}.")
    }

    private fun completeTask(ref: String, said: String): JSONObject = write("complete $ref") {
        val t = task(ref, openOnly = true) ?: return@write it
        if (!saidFits(said, listOf(t.title) + t.checklist.map { c -> c.title })) return@write mismatch(said, t.title, "task")
        // "Got the milk and eggs" names items inside the task, not the task (eval 15 Dec: Groceries was completed).
        val named = t.checklist.withIndex().filter { (_, c) -> !c.done && saidFits(said, listOf(c.title)) }
        if (named.isNotEmpty() && !saidFits(said, listOf(t.title))) {
            return@write err("they named items in \"${t.title}\" (${named.joinToString { (i, c) -> "${i + 1} ${c.title}" }}): tick those with tick_checklist_item, don't complete the task")
        }
        state = state.copy(tasks = state.tasks.map { x -> if (x.id == t.id) x.copy(stage = Stage.DONE) else x })
        val left = t.checklist.count { c -> !c.done }
        ok("Done: \"${t.title}\"." + if (left > 0) " ($left checklist items were still open.)" else "")
    }

    private fun tickItem(ref: String, itemRef: String, done: Boolean, said: String): JSONObject = write("tick item") {
        val t = task(ref) ?: return@write it
        if (!saidFits(said, listOf(t.title) + t.checklist.map { c -> c.title })) return@write mismatch(said, t.title, "task")
        if (t.checklist.isEmpty()) return@write err("\"${t.title}\" has no checklist")
        val i = pick(itemRef, t.checklist.map { c -> c.title }) ?: return@write err("no item '$itemRef'. Items: ${t.checklist.mapIndexed { n, c -> "${n + 1} ${c.title}" }.joinToString(", ")}")
        val list = t.checklist.mapIndexed { n, c -> if (n == i) c.copy(done = done) else c }
        state = state.copy(tasks = state.tasks.map { x -> if (x.id == t.id) x.copy(checklist = list) else x })
        val left = list.filter { c -> !c.done }.map { c -> c.title }
        ok(
            "\"${t.title}\": ${list[i].title} ${if (done) "ticked" else "unticked"}. " +
                if (left.isEmpty()) "That was the last item: ask if the task itself is done." else "Left: ${left.joinToString(", ")}.",
        )
    }

    /**
     * Events come either from a list the app already holds (`from_list`, the only way for
     * looked-up results) or typed by the voice for one to three the user told it themselves.
     *
     * Reminders are never assumed (the user's call, 15 Dec): an event without a start time needs
     * remind_at, a time on the day or "none", so the voice has to ask. Timed events can have
     * remind_before (minutes).
     */
    private fun addEvents(a: JSONObject): JSONObject = write("add events") {
        val today = now().toLocalDate()
        val problems = mutableListOf<String>()
        val fresh = mutableListOf<Event>()
        val listId = a.optString("from_list").trim()
        val remindWords = a.optString("remind_at").trim().lowercase()
        val remind: LocalTime? = when {
            remindWords.isEmpty() || remindWords == "none" -> null
            else -> clock(remindWords) ?: return@write err("remind_at must be HH:MM or none")
        }
        // Timed events remind 10 minutes before unless the user said otherwise (0 = at the start).
        val before = if (a.has("remind_before")) a.optInt("remind_before", DEFAULT_BEFORE).coerceIn(0, 24 * 60) else DEFAULT_BEFORE
        if (listId.isNotEmpty()) {
            val list = lists[listId] ?: return@write err("no list $listId (lists: ${lists.keys.joinToString().ifBlank { "none yet" }})")
            val rows = pickRows(list.rows, a.optString("pick").ifBlank { "all" }) ?: return@write err("pick must be 'all', 'first N', 'next N' or numbers like '1,3,5'")
            // Start times are looked for once before anything is added without them.
            val untimed = rows.count { r -> r.time == null }
            if (untimed > 0 && !list.looked) {
                return@write err("$untimed of these have no start time. Before adding them, read_page the one source most likely to have the times.")
            }
            // Still no time after looking: the user decides, and picks the reminder.
            if (untimed > 0 && (!a.optBoolean("without_times_ok") || remindWords.isEmpty())) {
                return@write JSONObject().put("needs_answer", true).put(
                    "say",
                    (if (!a.optBoolean("without_times_ok")) "$untimed of ${rows.size} have no start time even after looking: they must agree to adding them without one. " else "") +
                        "A reminder on the day needs their choice: a time, or none (none is assumed only if they said so). " +
                        "If they already answered, call again now with without_times_ok=true and remind_at: HH:MM or none. Otherwise ask, then call.",
                )
            }
            rows.forEach { r -> fresh += toEvent(r, yearly = false, note = "", problems, remind, before) }
        } else {
            val arr = a.optJSONArray("events") ?: return@write err("give from_list (for looked-up results) or events")
            if (arr.length() > 3) return@write err("more than 3 events: look them up and add them with from_list, don't type them")
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val title = e.optString("title").trim()
                val date = runCatching { LocalDate.parse(e.optString("date").trim()) }.getOrNull()
                if (title.isEmpty() || date == null) { problems += "event ${i + 1}: needs a title and a date YYYY-MM-DD"; continue }
                // Something that came from a lookup must be added from its list, not retyped.
                lists.values.firstNotNullOfOrNull { l -> l.rows.indexOfFirst { r -> r.date == date && (matches(title, r.title) || matches(r.title, title)) }.takeIf { it >= 0 }?.let { l.id to it + 1 } }
                    ?.let { (id, n) -> return@write err("'$title' is row $n of list $id: add it with from_list=$id and pick, don't type it") }
                val time = e.optString("start_time").trim().takeIf { s -> s.isNotEmpty() }?.let { s -> clock(s) }
                fresh += toEvent(Row(date, title, time, e.optString("time_zone").trim()), e.optString("repeat") == "yearly", e.optString("note").trim(), problems, remind, before)
            }
            if (fresh.any { e -> e.time == null } && remindWords.isEmpty()) {
                return@write JSONObject().put("needs_answer", true)
                    .put("say", "No start time, so a reminder on the day needs their choice: a time, or none. If they already said, call again now with remind_at: HH:MM or none. Otherwise ask, then call.")
            }
        }
        // Checks before saving: past dates, repeats inside the batch, things already in the calendar.
        val seen = HashSet<String>()
        val keep = fresh.filter { e ->
            val key = norm(e.title) + "|" + e.date
            when {
                !e.yearly && (e.endDate ?: e.date) < today -> { problems += "${e.title} on ${e.date} is in the past, skipped"; false }
                !seen.add(norm(e.title)) && listId.isNotEmpty() -> { problems += "${e.title} appeared twice in the list, kept the first"; false }
                state.events.any { x -> norm(x.title) + "|" + x.date == key } -> { problems += "${e.title} on ${e.date} is already in the calendar (use update_event to change it)"; false }
                else -> true
            }
        }
        if (keep.isEmpty()) return@write err("nothing added").put("problems", JSONArray(problems))
        val noTime = keep.count { e -> e.time == null && !e.allDay }
        val first = keep.minWith(compareBy({ it.date }, { it.time ?: LocalTime.MIN }))
        if (keep.size >= 6 && !a.optBoolean("confirmed")) {
            return@write JSONObject().put("needs_confirmation", true)
                .put("say", "${keep.size} events, from ${human(first.date, first.time)} (${first.title}) to ${keep.maxOf { e -> e.date }}" +
                    (if (noTime > 0) "; $noTime without a start time yet" else "") + ". If the user already asked to add them, call again now with confirmed=true without asking; otherwise ask once.")
                .apply { if (problems.isNotEmpty()) put("problems", JSONArray(problems)) }
        }
        state = state.copy(events = state.events + keep)
        ok(
            "Added ${keep.size} event${if (keep.size == 1) "" else "s"}. " +
                (if (keep.size == 1) "${first.title}, ${whenOf(first)}" else "First: ${first.title}, ${whenOf(first)}") +
                (if (noTime > 0) ". $noTime without a start time yet, marked time TBC" else "") + ".",
        ).put("ids", JSONArray(keep.map { e -> e.id })).apply { if (problems.isNotEmpty()) put("problems", JSONArray(problems)) }
    }

    /** Change or remove one event: title, date, start time, or its reminder. */
    private fun updateEvent(a: JSONObject): JSONObject = write("change event") {
        val e = resolve(a.optString("event"), state.events, { it.id }, { it.title }, "event") ?: return@write it
        if (a.optBoolean("delete")) {
            state = state.copy(events = state.events.filter { x -> x.id != e.id })
            return@write ok("Removed ${e.title}, ${whenOf(e)}.")
        }
        var u = e
        val changed = mutableListOf<String>()
        a.optString("title").trim().takeIf { t -> t.isNotEmpty() && t != e.title }?.let { t -> u = u.copy(title = t); changed += "renamed" }
        a.optString("date").trim().takeIf { t -> t.isNotEmpty() }?.let { t ->
            val d = runCatching { LocalDate.parse(t) }.getOrNull() ?: return@write err("date must be YYYY-MM-DD")
            if (d < now().toLocalDate() && !e.yearly) return@write err("$d has passed")
            u = u.copy(date = d); changed += "moved"
        }
        a.optString("start_time").trim().takeIf { t -> t.isNotEmpty() }?.let { t ->
            val tm = clock(t) ?: return@write err("start_time must be HH:MM")
            val tz = a.optString("time_zone").trim()
            val src = if (tz.isEmpty()) zone else runCatching { ZoneId.of(tz) }.getOrNull() ?: return@write err("unknown time zone '$tz'")
            val at = ZonedDateTime.of(u.date, tm, src).withZoneSameInstant(zone)
            u = u.copy(date = at.toLocalDate(), time = at.toLocalTime(), allDay = false, note = if (u.note == "time TBC") "" else u.note, remindAt = null); changed += "start time set"
        }
        a.optString("remind_at").trim().lowercase().takeIf { t -> t.isNotEmpty() }?.let { t ->
            if (t == "none") { u = u.copy(remindAt = null, remindBefore = null); changed += "no reminder" }
            else { u = u.copy(remindAt = clock(t) ?: return@write err("remind_at must be HH:MM or none"), remindBefore = null); changed += "reminder set" }
        }
        a.optInt("remind_before", 0).takeIf { m -> m > 0 }?.let { m ->
            if (u.time == null) return@write err("${e.title} has no start time: use remind_at for a time on the day")
            u = u.copy(remindBefore = m, remindAt = null); changed += "reminder set"
        }
        if (changed.isEmpty()) return@write err("nothing to change")
        state = state.copy(events = state.events.map { x -> if (x.id == e.id) u else x })
        ok("${u.title}: ${whenOf(u)}.")
    }

    private fun toEvent(r: Row, yearly: Boolean, note: String, problems: MutableList<String>, remind: LocalTime?, before: Int?): Event {
        var date = r.date
        var time: LocalTime? = null
        var n = note
        if (r.time != null) {
            // The app converts, DST-correct, from the source's zone to the phone's.
            val src = when (r.zone.trim().uppercase()) {
                "UTC", "GMT", "Z" -> ZoneOffset.UTC
                "" -> zone
                else -> runCatching { ZoneId.of(r.zone.trim()) }.getOrNull()
            }
            if (src == null) {
                problems += "${r.title}: can't convert time zone '${r.zone}', added without a time"
                n = "time TBC"
            } else {
                val at = ZonedDateTime.of(r.date, r.time, src).withZoneSameInstant(zone)
                date = at.toLocalDate(); time = at.toLocalTime()
            }
        }
        // Whole days: yearly occasions and things spanning several days. Otherwise a missing time is "time TBC".
        val allDay = time == null && (yearly || r.endDate != null)
        if (time == null && !allDay && n.isBlank()) n = "time TBC"
        return Event(
            "e${nextEvent++}", r.title, date, time, yearly, n, r.endDate, allDay,
            remindAt = if (time == null) remind else null,
            remindBefore = if (time != null) before else null,
        )
    }

    private fun undoLast(): JSONObject = synchronized(lock) {
        val (label, before) = undo.removeLastOrNull() ?: return err("nothing to undo")
        state = before
        onChange()
        ok("Undone ($label).")
    }

    // ------------------------------------------------- search results as lists

    /** Search and page results the extractor wrote as "date | title | time | zone" lines. */
    fun keepList(what: String, answer: String, fromPage: Boolean = false): JSONObject {
        val today = now().toLocalDate()
        val rows = mutableListOf<Row>()
        var past = 0
        var missing = ""
        answer.lines().map { it.trim() }.forEach { line ->
            if (line.startsWith("MISSING", true)) { missing = line.substringAfter(":").trim(); return@forEach }
            val parts = line.split("|").map { it.trim() }
            val date = parts.getOrNull(0)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return@forEach
            // "Bahrain Grand Prix Grand Prix" -> "Bahrain Grand Prix": sources and the extractor repeat words.
            val title = parts.getOrNull(1).orEmpty().replace(Regex("\\b((?:\\w+\\s+)*\\w+)\\s+\\1\\b"), "$1")
            if (title.isEmpty() || clock(title) != null) return@forEach
            val time = parts.getOrNull(2)?.let { clock(it) }
            val end = if (time == null) parts.getOrNull(3)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.takeIf { it > date } else null
            if ((end ?: date) < today) { past++; return@forEach }
            rows += Row(date, title, time, if (time != null) parts.getOrNull(3).orEmpty() else "", end)
        }
        val out = JSONObject()
        if (rows.isEmpty()) {
            out.put("answer", answer.take(1500))
            if (past > 0) out.put("warning", "every dated result was in the past (today is $today): search again for upcoming ones, with the month and year in the query")
            return out
        }
        val list = synchronized(lock) { FoundList("L${nextList++}", what, rows, looked = fromPage).also { lists[it.id] = it } }
        val noTime = rows.count { it.time == null }
        return out.put("list", list.id).put("rows", rows.size)
            .put("first", JSONArray(rows.take(3).map { line(it) }))
            .put("last", line(rows.last()))
            .put("without_time", noTime)
            .apply {
                if (past > 0) put("dropped_past", past)
                when {
                    missing.isNotBlank() -> put("missing", missing)
                    noTime > 0 -> put("missing", "start times for $noTime of ${rows.size}: read one of the sources that is most likely to have them")
                }
            }
    }

    private fun line(r: Row) = "${r.date} | ${r.title}" + when {
        r.time != null -> " | ${r.time} ${r.zone}"
        r.endDate != null -> " | no time, to ${r.endDate}"
        else -> " | no time"
    }

    /** A page was read: lists that came back before it have had their one look for missing times. */
    fun pageRead() = synchronized(lock) { lists.replaceAll { _, l -> l.copy(looked = true) } }

    private fun pickRows(rows: List<Row>, pick: String): List<Row>? {
        val p = pick.trim().lowercase()
        if (p == "all") return rows
        Regex("(first|next)\\s+(\\d+)").matchEntire(p)?.let { return rows.take(it.groupValues[2].toInt()) }
        val nums = p.split(Regex("[,\\s]+")).filter { it.isNotBlank() }.map { it.toIntOrNull() ?: return null }
        return nums.mapNotNull { rows.getOrNull(it - 1) }.takeIf { it.isNotEmpty() }
    }

    // ---------------------------------------------------------------- helpers

    /** Runs a change under the lock, remembering the state before it for undo. */
    private fun write(label: String, block: (JSONObject) -> JSONObject): JSONObject = synchronized(lock) {
        val before = state
        // A lookup that fails leaves its reason in lastMiss and the block returns `miss`.
        val miss = JSONObject()
        lastMiss = null
        val out = block(miss)
        if (out === miss) return lastMiss ?: err("not found")
        if (state != before) {
            undo.addLast(label to before)
            while (undo.size > 30) undo.removeFirst()
            onChange()
        }
        out
    }

    /**
     * The habit the voice picked, checked against the user's own words: "15 squats" must not
     * quietly land on Pushups. Count units count as names ("2 glasses" is Drink water).
     */
    private fun habit(ref: String, said: String = "", extra: (Habit) -> List<String> = { emptyList() }): Habit? {
        val h = resolve(ref, state.habits, { it.id }, { it.title }, "habit") ?: return null
        val names = listOf(h.title) + (if (h.kind == Kind.COUNT) listOf(h.unit) else emptyList()) + extra(h)
        if (saidFits(said, names)) return h
        lastMiss = mismatch(said, h.title, "habit")
        return null
    }

    private fun saidFits(said: String, names: List<String>): Boolean {
        val sw = words(said).filter { it !in STOP && it.toDoubleOrNull() == null }
        if (sw.isEmpty()) return true
        val nw = names.flatMap { words(it) }.filter { it !in STOP }
        return sw.any { w -> nw.any { n -> same(w, n) } }
    }

    private fun mismatch(said: String, title: String, what: String): JSONObject {
        val other = state.habits.firstOrNull { it.title != title && saidFits(said, listOf(it.title) + if (it.kind == Kind.COUNT) listOf(it.unit) else emptyList()) }
        return err(
            "the user said '$said' but that $what is '$title'. Don't log it somewhere else. " +
                (other?.let { "Did they mean ${it.id} ${it.title}? " } ?: "") +
                "Ask them: use '$title' anyway, or add a new habit for it with add_habit (then log what they did on it).",
        )
    }

    private fun updateHabit(a: JSONObject): JSONObject = write("change habit") {
        val h = habit(a.optString("habit")) ?: return@write it
        var u = h
        val changed = mutableListOf<String>()
        a.optString("title").trim().takeIf { s -> s.isNotEmpty() && s != h.title }?.let { s -> u = u.copy(title = s); changed += "renamed to \"$s\"" }
        if (a.has("target")) {
            val t = a.optDouble("target", 0.0)
            if (h.kind == Kind.CHECK) return@write err("${h.title} is ticked off, it has no target")
            if (t <= 0) return@write err("target must be more than 0")
            u = u.copy(target = t); changed += "target ${num(t)} ${u.unit} a day"
        }
        a.optString("unit").trim().takeIf { s -> s.isNotEmpty() && h.kind == Kind.COUNT }?.let { s -> u = u.copy(unit = s); changed += "counts $s" }
        a.optString("how_often").trim().takeIf { s -> s.isNotEmpty() }?.let { s -> u = u.copy(often = s); changed += s }
        strings(a.optJSONArray("add_steps")).takeIf { l -> l.isNotEmpty() }?.let { l -> u = u.copy(steps = u.steps + l.map { x -> Step(x) }, checked = false); changed += "steps added: ${l.joinToString(", ")}" }
        if (changed.isEmpty()) return@write err("nothing to change")
        replace(u)
        ok("${u.title}: ${changed.joinToString("; ")}. Now ${progress(u)} today.")
    }

    private fun addHabit(a: JSONObject): JSONObject = write("add habit") {
        val title = a.optString("title").trim()
        if (title.isEmpty()) return@write err("no title")
        state.habits.firstOrNull { it.title.equals(title, true) || matches(title, it.title) }?.let { h ->
            if (h.title.equals(title, true) && h.kind == Kind.CHECK && h.complete) {
                return@write ok("${h.title} is already checked off today. Nothing changed.").put("changed", false)
            }
            return@write err("there is already a habit ${h.id} ${h.title}: use it")
        }
        // "Did my stretches" is a step of a habit, not a new habit (eval 15 Dec: Stretches was created).
        state.habits.firstNotNullOfOrNull { h -> h.steps.withIndex().firstOrNull { (_, st) -> matches(title, st.title) || matches(st.title, title) }?.let { h to it } }
            ?.takeIf { !a.optBoolean("not_a_step") }
            ?.let { (h, st) -> return@write err("'$title' is step ${st.index + 1} (${st.value.title}) of ${h.id} ${h.title}: use tick_step. Only if the user wants a separate habit, call again with not_a_step=true.") }
        val kind = when (a.optString("kind").trim().lowercase()) {
            "count" -> Kind.COUNT
            "minutes" -> Kind.MINUTES
            "check", "" -> Kind.CHECK
            else -> return@write err("kind must be check, count or minutes")
        }
        val target = a.optDouble("target", 0.0)
        if (kind != Kind.CHECK && target <= 0) return@write err("a ${kind.name.lowercase()} habit needs a daily target: ask the user how many${if (kind == Kind.MINUTES) " minutes" else ""} a day")
        val unit = when (kind) {
            Kind.MINUTES -> "minutes"
            Kind.COUNT -> a.optString("unit").trim().ifEmpty { "times" }
            Kind.CHECK -> ""
        }
        val steps = strings(a.optJSONArray("steps")).map { Step(it) }
        val h = Habit("h${nextHabit++}", title, kind, if (kind == Kind.CHECK) 1.0 else target, unit, steps, often = a.optString("how_often").trim().ifEmpty { "every day" })
        // What they already did today goes on in the same step ("did 15 squats" -> new habit with 15 on it).
        val did = a.optDouble("done_today", 0.0)
        val logged = when {
            did <= 0 -> h
            kind == Kind.CHECK -> h.copy(checked = true)
            else -> h.copy(amount = did)
        }
        state = state.copy(habits = state.habits + logged)
        ok(
            "New habit \"${h.title}\": " + when (kind) {
                Kind.CHECK -> "tick it off"
                else -> "${num(h.target)} ${h.unit}"
            } + ", ${h.often}" + (if (steps.isNotEmpty()) ", ${steps.size} steps" else "") + "." +
                (if (did > 0) " Today: ${progress(logged)}${if (logged.complete) ", done" else ""}." else ""),
        ).put("id", h.id)
    }
    private fun task(ref: String, openOnly: Boolean = false): Task? =
        resolve(ref, state.tasks.filter { !openOnly || !it.done }, { it.id }, { it.title }, if (openOnly) "open task" else "task")

    private fun habitOrTask(ref: String): Pair<String, String>? {
        state.habits.firstOrNull { it.id == ref }?.let { return it.id to it.title }
        state.tasks.firstOrNull { it.id == ref }?.let { return it.id to it.title }
        state.habits.firstOrNull { it.title.equals(ref.trim(), true) }?.let { return it.id to it.title }
        state.tasks.firstOrNull { !it.done && it.title.equals(ref.trim(), true) }?.let { return it.id to it.title }
        val hs = state.habits.filter { matches(ref, it.title) }
        val ts = state.tasks.filter { !it.done && matches(ref, it.title) }
        val all = hs.map { it.id to it.title } + ts.map { it.id to it.title }
        return when (all.size) {
            1 -> all[0]
            0 -> { lastMiss = err("nothing called '$ref' to time"); null }
            else -> { lastMiss = err("'$ref' matches several: ${all.joinToString { "${it.first} ${it.second}" }}. Ask which."); null }
        }
    }

    private var lastMiss: JSONObject? = null

    private fun <T> resolve(ref: String, all: List<T>, id: (T) -> String, title: (T) -> String, what: String): T? {
        val r = ref.trim()
        all.firstOrNull { id(it).equals(r, true) }?.let { return it }
        all.firstOrNull { title(it).equals(r, true) }?.let { return it }
        val hits = all.filter { matches(r, title(it)) }
        if (hits.size == 1) return hits[0]
        lastMiss = if (hits.isEmpty()) err("no $what called '$r'. There are: ${all.joinToString { "${id(it)} ${title(it)}" }}")
        else err("'$r' matches several: ${hits.joinToString { "${id(it)} ${title(it)}" }}. Ask which one.")
        return null
    }

    /** Word match that forgives endings: "meditation" finds Meditate, "groceries" finds Buy groceries. */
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

    private fun due(a: JSONObject, keepDate: LocalDate? = null): Pair<LocalDate?, LocalTime?>? {
        val today = now().toLocalDate()
        val ds = a.optString("due_date").trim()
        val ts = a.optString("due_time").trim()
        var date = if (ds.isEmpty()) keepDate else runCatching { LocalDate.parse(ds) }.getOrNull()
            ?: run { lastMiss = err("due_date must be YYYY-MM-DD"); return null }
        val time = if (ts.isEmpty()) null else clock(ts) ?: run { lastMiss = err("due_time must be HH:MM"); return null }
        if (time != null && date == null) date = today
        if (date != null && date < today) { lastMiss = err("$date has passed (today is $today). Check the date with the user."); return null }
        if (date == today && time != null && time < now().toLocalTime()) {
            lastMiss = err("${time} today has already passed (it's ${now().toLocalTime().truncatedTo(ChronoUnit.MINUTES)}). Ask: tomorrow, or a later time?"); return null
        }
        return date to time
    }

    private fun replace(h: Habit) { state = state.copy(habits = state.habits.map { if (it.id == h.id) h else it }) }
    private fun wrongKind(h: Habit, tool: String): JSONObject = err(
        "${h.title} is a ${h.kind.name.lowercase()} habit" + when (h.kind) {
            Kind.COUNT -> " (${h.unit}); use add_count"
            Kind.MINUTES -> "; use log_minutes, or start_timer if they're starting now"
            Kind.CHECK -> "; use check_habit"
        } + ", not $tool",
    )

    private fun progress(h: Habit): String = when (h.kind) {
        Kind.CHECK -> if (h.steps.isNotEmpty()) "${h.steps.count { it.done }} of ${h.steps.size} steps" else if (h.checked) "done" else "not done"
        else -> "${num(h.amount)} of ${num(h.target)} ${h.unit}"
    }

    private fun elapsed(t: Timer) = ChronoUnit.MINUTES.between(t.startedAt, now()).toInt()

    fun whenOf(e: Event): String = human(e.date, e.time) + (e.endDate?.let { " to " + human(it, null) } ?: "") + (if (e.allDay) ", all day" else "") +
        (e.remindAt?.let { ", reminder ${it.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))} on the day" } ?: "") +
        (e.remindBefore?.let { m -> ", reminder ${if (m % 60 == 0) "${m / 60} h" else "$m min"} before" } ?: "") +
        (if (e.remindAt == null && e.remindBefore == null) ", no reminder" else "")

    fun human(d: LocalDate?, t: LocalTime?): String {
        if (d == null && t == null) return "no date"
        val today = now().toLocalDate()
        val day = when (d) {
            null -> "today"
            today -> "today"
            today.plusDays(1) -> "tomorrow"
            today.minusDays(1) -> "yesterday"
            else -> d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "EEE d MMM" else "EEE d MMM yyyy", Locale.ENGLISH))
        }
        return day + (t?.let { " at " + it.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)) } ?: "")
    }

    private fun ok(say: String) = JSONObject().put("ok", true).put("say", say)
    private fun err(msg: String) = JSONObject().put("error", msg)

    companion object {
        /** Minutes before a timed task or event that Meru reminds, as Meru does (VoiceActions.DEFAULT_BEFORE). */
        const val DEFAULT_BEFORE = 10
        private val STOP = setOf(
            "the", "a", "an", "my", "to", "for", "of", "and", "habit", "task", "i", "did", "do", "done", "went", "go", "some", "today",
            "just", "finished", "made", "make", "got", "had", "have", "it", "this", "that", "with", "on", "in", "at",
        )
        private fun words(s: String) = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        fun norm(s: String) = words(s).joinToString(" ")
        fun num(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else String.format(Locale.ENGLISH, "%.1f", d)
        fun clock(s: String): LocalTime? = Regex("(\\d{1,2}):(\\d{2})").matchEntire(s.trim())?.let {
            runCatching { LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }.getOrNull()
        }
        fun strings(a: JSONArray?): List<String> = (0 until (a?.length() ?: 0)).mapNotNull { a?.optString(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }
        fun priority(s: String, fallback: Int) = when (s.trim().lowercase()) { "high" -> 2; "medium" -> 1; "low" -> 0; else -> fallback }
        fun priorityName(p: Int) = when (p) { 2 -> "high"; 0 -> "low"; else -> "medium" }
    }
}
