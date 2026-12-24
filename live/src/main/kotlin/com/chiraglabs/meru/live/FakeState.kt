package com.chiraglabs.meru.live

import com.chiraglabs.meru.live.FakeMeru.Companion.clock
import com.chiraglabs.meru.live.FakeMeru.Companion.priority
import com.chiraglabs.meru.live.VoiceNames.STOP
import com.chiraglabs.meru.live.VoiceNames.matches
import com.chiraglabs.meru.live.VoiceNames.same
import com.chiraglabs.meru.live.VoiceNames.words
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

enum class Kind { CHECK, COUNT, MINUTES }
enum class Stage { NEXT, DOING, WAITING, DONE }

data class Step(val title: String, val done: Boolean = false)
data class Habit(
    val id: String, val title: String, val kind: Kind, val target: Double = 1.0, val unit: String = "",
    val steps: List<Step> = emptyList(), val checked: Boolean = false, val amount: Double = 0.0, val often: String = "every day",
    val paused: Boolean = false, val total: Boolean = false, val whenText: String = "", val reminderAt: String? = null,
) {
    val complete: Boolean get() = if (total) false else when (kind) {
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
    val tags: List<String> = emptyList(),
) {
    val done: Boolean get() = stage == Stage.DONE
}
data class Timer(val targetId: String, val title: String, val startedAt: LocalDateTime, val plannedMinutes: Int?, val pausedAt: LocalDateTime? = null)

data class MeruState(
    val habits: List<Habit>,
    val tasks: List<Task>,
    val events: List<Event> = emptyList(),
    val timer: Timer? = null,
    /** The day log (kind, when) and notes, as in Meru v25. */
    val dayLog: List<Pair<String, LocalDateTime>> = emptyList(),
    val notes: List<String> = emptyList(),
)

/** All simulated operations share one snapshot, lock, id sequence and bounded history. */
internal class FakeState(
    val now: () -> LocalDateTime,
    val zone: ZoneId,
    private val existingLunch: Boolean,
    private val onChange: () -> Unit,
) {
    val lock = Any()
    var state: MeruState = seed()
    /** How to take a change back. The answer is its own, or null for the usual words. */
    private class Undo(val label: String, val back: () -> JSONObject?)
    private val undo = ArrayDeque<Undo>()
    var nextTask = 10
    /** What stop_timer just logged, so the same minutes aren't logged twice (eval 15 Dec: 12 became 24). */
    var timerLogged: Triple<String, Double, LocalDateTime>? = null
    var nextHabit = 7

    private val lines = EventPreparation(now, zone)

    fun snapshot(): MeruState = synchronized(lock) { state.copy(events = book.rows.map { it.asEvent() }) }

    private fun PretendEventBook.Row.asEvent(): Event {
        val at = Instant.ofEpochMilli(event.begin).atZone(if (event.allDay) ZoneOffset.UTC else zone)
        val last = Instant.ofEpochMilli(event.end - 1).atZone(if (event.allDay) ZoneOffset.UTC else zone).toLocalDate()
        return Event("${event.id}", event.title, at.toLocalDate(), if (event.allDay) null else at.toLocalTime(), yearly, endDate = last.takeIf { event.allDay && it > at.toLocalDate() },
            allDay = event.allDay, remindBefore = lead.takeIf { it != NO_REMINDER }, place = event.place)
    }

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

    fun call(name: String, a: JSONObject, heard: List<String>): JSONObject = if (name in DONE && a.optString("date").isNotBlank() && SentDay.of(a.optString("date")) != now().toLocalDate())
        err("this pretend Meru only keeps today. Nothing was saved") else when (name) {
        "get_today" -> today()
        "get_stats" -> stats(a.optString("span"), a.optString("habit"))
        "report" -> report(a)
        "log_day" -> logDay(a)
        "add_note" -> write("add note") { if (a.optString("text").isBlank()) err("no text") else { state = state.copy(notes = state.notes + a.optString("text").trim()); ok("Noted.") } }
        "find" -> find(a.optString("query"), a.optString("kind"), a.optBoolean("finished"))
        "check_habit" -> checkHabit(a.optString("habit"), a.optBoolean("done", true), a.optString("said"))
        "add_count" -> addCount(a.optString("habit"), a.optDouble("amount", 1.0), a.optString("said"))
        "log_minutes" -> logMinutes(a.optString("habit"), a.optDouble("minutes", 0.0), a.optString("said"))
        "tick_step" -> tickStep(a.optString("habit"), a.optString("step"), a.optBoolean("done", true), a.optString("said"))
        "start_timer" -> startTimer(a.optString("for"), a.optInt("minutes", 0).takeIf { it > 0 }, a.optString("said"))
        "add_habit" -> addHabit(a)
        "update_habit" -> updateHabit(a)
        "stop_timer" -> stopTimer(a.optInt("minutes", 0).takeIf { it > 0 })
        "pause_timer" -> pauseTimer()
        "resume_timer" -> resumeTimer()
        "pause_habit" -> pauseHabit(a.optString("habit"), a.optString("until"))
        "resume_habit" -> resumeHabit(a.optString("habit"))
        "delete_habit" -> deleteHabit(a.optString("habit"), a.optBoolean("forever"))
        "add_task" -> addTask(a)
        "update_task" -> updateTask(a)
        "delete_task" -> deleteTask(a.optString("task"))
        "complete_task" -> completeTask(a.optString("task"), a.optString("said"))
        "tick_checklist_item" -> tickItem(a.optString("task"), a.optString("item"), a.optBoolean("done", true), a.optString("said"))
        "find_events" -> runBlocking { events.find(a, heard) }
        "add_events" -> synchronized(lock) { keep(runBlocking { events.add(a, heard) }) }
        "update_event" -> synchronized(lock) { keep(runBlocking { events.change(a, heard) }) }
        "answer_event" -> synchronized(lock) { keep(runBlocking { events.answer(a) }) }
        "follow_calendar" -> synchronized(lock) { keep(runBlocking { events.follow(a, heard) }) }
        "undo" -> undoLast()
        else -> err("unknown tool $name")
    }

    /** A meal it couldn't place ("I had rice"): the only thing a report is ever asked about. */
    var pendingLog: JSONObject? = null
    /** The report just saved, so "yes", "just log it" and a second call are about that one. */
    var lastLog: Logged? = null
    class Logged(val name: String, val at: LocalDateTime, val savedAt: LocalDateTime, val say: String, val habit: String?)
    /** Habits whose report is only logged, never checked off ("always just log it"). */
    val logOnlyHabits = mutableSetOf<String>()

    /** Meru's own rules for spoken events, over a calendar in memory. */
    val book = PretendEventBook(zone)
    val dates = DatesDesk()
    private val events = VoiceEvents(book, Tasks(), PlainWording({ now().toLocalDate() }, zone), { now().atZone(zone).toInstant().toEpochMilli() }, zone, { null }, desk = dates)

    private inner class Tasks : TaskBook {
        override suspend fun timed(from: Long, until: Long) = state.tasks.filter { !it.done && it.dueDate != null && it.dueTime != null }
            .map { BookTask(it.id, it.title, it.dueDate!!.atTime(it.dueTime).atZone(zone).toInstant().toEpochMilli(), it.minutes) }
            .filter { it.at in from until until }
        override suspend fun add(args: JSONObject, heard: List<String>) = saved { addTask(args) }
        override suspend fun change(id: String, args: JSONObject, heard: List<String>) = saved { updateTask(args.put("task", id)) }
        /** Its way back goes with the event's. */
        private fun saved(change: () -> JSONObject): Outcome {
            val had = undo.size
            val said = change()
            if (undo.size == had) return Outcome(said)
            val back = undo.removeLast().back
            return Outcome(said) { back() ?: ok("Undone.") }
        }
    }

    private fun keep(o: Outcome): JSONObject {
        o.undo?.let { back ->
            undo.addLast(Undo("event") { runBlocking { back() } })
            while (undo.size > 30) undo.removeFirst()
            onChange()
        }
        return o.json
    }

    private fun undoLast(): JSONObject = synchronized(lock) {
        val last = undo.lastOrNull() ?: return err("nothing to undo")
        val said = last.back()
        if (said?.optBoolean("again") != true) undo.removeLast()
        events.close()
        onChange()
        said ?: ok("Undone (${last.label}).")
    }

    /** Runs a change under the lock, remembering the state before it for undo. */
    fun write(label: String, block: (JSONObject) -> JSONObject): JSONObject = synchronized(lock) {
        val before = state
        // A lookup that fails leaves its reason in lastMiss and the block returns `miss`.
        val miss = JSONObject()
        lastMiss = null
        val out = block(miss)
        if (out === miss) return lastMiss ?: err("not found")
        if (state != before) {
            undo.addLast(Undo(label) { state = before; null })
            while (undo.size > 30) undo.removeFirst()
            // Something else was saved, so an open question about an event is over.
            events.close()
            onChange()
        }
        out
    }

    /**
     * The habit the voice picked, checked against the user's own words: "15 squats" must not
     * quietly land on Pushups. Count units count as names ("2 glasses" is Drink water).
     */
    fun habit(ref: String, said: String = "", extra: (Habit) -> List<String> = { emptyList() }): Habit? {
        val h = resolve(ref, state.habits.filter { !it.paused }, { it.id }, { it.title }, "habit")
        if (h == null) {
            val raw = ref.trim()
            val paused = state.habits.firstOrNull { it.paused && (it.id.equals(raw, true) || it.title.equals(raw, true)) }
            if (paused != null) lastMiss = err("${paused.title} is paused; resume it with resume_habit first.")
            return null
        }
        val names = listOf(h.title) + (if (h.kind == Kind.COUNT) listOf(h.unit) else emptyList()) + extra(h)
        if (saidFits(said, names)) return h
        lastMiss = mismatch(said, h.title, "habit")
        return null
    }

    fun saidFits(said: String, names: List<String>): Boolean {
        val sw = words(said).filter { it !in STOP && it.toDoubleOrNull() == null }
        if (sw.isEmpty()) return true
        val nw = names.flatMap { words(it) }.filter { it !in STOP }
        return sw.any { w -> nw.any { n -> same(w, n) } }
    }

    fun mismatch(said: String, title: String, what: String): JSONObject {
        val other = state.habits.firstOrNull { it.title != title && saidFits(said, listOf(it.title) + if (it.kind == Kind.COUNT) listOf(it.unit) else emptyList()) }
        return err(
            "the user said '$said' but that $what is '$title'. Don't log it somewhere else. " +
                (other?.let { "Did they mean ${it.id} ${it.title}? " } ?: "") +
                "Ask them: use '$title' anyway, or add a new habit for it with add_habit (then log what they did on it).",
        )
    }

    fun habitOrTask(ref: String): Pair<String, String>? {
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

    var lastMiss: JSONObject? = null

    fun <T> resolve(ref: String, all: List<T>, id: (T) -> String, title: (T) -> String, what: String): T? {
        val r = ref.trim()
        all.firstOrNull { id(it).equals(r, true) }?.let { return it }
        all.firstOrNull { title(it).equals(r, true) }?.let { return it }
        val hits = all.filter { matches(r, title(it)) }
        if (hits.size == 1) return hits[0]
        lastMiss = if (hits.isEmpty()) err("no $what called '$r'. There are: ${all.joinToString { "${id(it)} ${title(it)}" }}")
        else err("'$r' matches several: ${hits.joinToString { "${id(it)} ${title(it)}" }}. Ask which one.")
        return null
    }

    fun pick(ref: String, titles: List<String>): Int? {
        ref.trim().toIntOrNull()?.let { n -> return (n - 1).takeIf { it in titles.indices } }
        titles.indexOfFirst { it.equals(ref.trim(), true) }.takeIf { it >= 0 }?.let { return it }
        return titles.indexOfFirst { matches(ref, it) }.takeIf { it >= 0 }
    }

    fun human(d: LocalDate?, t: LocalTime?): String = lines.human(d, t)

    fun ok(say: String) = JSONObject().put("ok", true).put("say", say)
    fun err(msg: String) = JSONObject().put("error", msg)

    private companion object {
        /** Actions that can be for another day than today. */
        val DONE = setOf("check_habit", "add_count", "log_minutes", "tick_step", "log_day")
    }
}
