package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/*
 * Evals: scripted conversations typed into the same Gemini Live model, with the same
 * instructions and actions as the voice screen (Brain), each in a fresh session on a fixed
 * clock, then checked on what Meru actually saved. Typed, so they test understanding and
 * actions, not hearing; that stays a voice test.
 *
 * Lookups use fixed pages (FixtureWeb): the same answer every run, no search credits. The
 * fixture events are made up and appear nowhere in what the assistant is told.
 */

/** A lookup that always returns the same page. */
class FixtureWeb(private val searchAnswer: String, private val pageAnswer: String = searchAnswer) : Web {
    override fun search(query: String, need: String) = JSONObject().put("answer", searchAnswer).put("via", "fixture search")
        .put("sources", JSONArray().put(JSONObject().put("title", "Fixture page").put("url", "https://fixture.test/page")))
    override fun readPage(url: String, need: String) = JSONObject().put("answer", pageAnswer)
}

class EvalRecord {
    data class Call(val name: String, val args: JSONObject, val result: JSONObject)
    val calls = mutableListOf<Call>()
    val replies = mutableListOf<String>()
    /** Meru before the first user turn. */
    lateinit var before: MeruState
    /** Meru after each user turn. */
    val after = mutableListOf<MeruState>()
    var claims = 0
    var tokens = 0L
    var error: String? = null

    val final: MeruState get() = after.last()
    fun called(name: String) = calls.filter { it.name == name }
    fun okCalls(name: String) = called(name).filter { it.result.optBoolean("ok") }
    fun writes() = calls.filter { it.name in Brain.WRITES && it.result.optBoolean("ok") }
    fun habit(id: String) = final.habits.first { it.id == id }
    fun task(id: String) = final.tasks.first { it.id == id }
}

class EvalCase(
    val id: String,
    val turns: List<String>,
    val web: Web? = null,
    val existingLunch: Boolean = false,
    val check: EvalRecord.() -> List<String>,
)

object Evals {
    /** Tue 15 Dec 2026, 17:30 in India: "tomorrow" is the 16th, 10 AM today has passed. */
    val NOW: LocalDateTime = LocalDateTime.of(2026, 12, 15, 17, 30)
    val ZONE: ZoneId = ZoneId.of("Asia/Kolkata")
    private val TOMORROW = LocalDate.of(2026, 12, 16)

    private fun fails(vararg checks: Pair<Boolean, String>) = checks.filter { !it.first }.map { it.second }

    private val rally = FixtureWeb(
        "2027-02-20 | Hill Rally 2027, Stage 1 | no time\n2027-02-21 | Hill Rally 2027, Stage 2 | no time\nMISSING: start times",
    )
    private val series = FixtureWeb(
        """
        2027-01-29 | Speed Series 2027 preseason test 1, Circuit A | no time | 2027-01-30
        2027-02-06 | Speed Series 2027 preseason test 2, Circuit B | no time | 2027-02-07
        2027-03-07 | Speed Series 2027 Round 1, Circuit C | 14:00 | Europe/Madrid
        2027-03-21 | Speed Series 2027 Round 2, Circuit D | 15:00 | Europe/London
        MISSING: start times for the preseason tests
        """.trimIndent(),
    )
    private val marathon = FixtureWeb("2027-01-10 | City Marathon 2027 | 06:30 | Asia/Kolkata")
    private val festival = FixtureWeb("2026-08-14 | Harbour Festival 2026 | 18:00 | Asia/Kolkata\nMISSING: no upcoming dates on this page")

    const val LUNCH_CASE = "lunch is done at once"

    val cases = listOf(
        EvalCase(LUNCH_CASE, listOf(
            "I just now had lunch.",
            "Yes.",
            "Create a new lunch habit and mark it done.",
        ), existingLunch = true) {
            val first = after[0]
            val title = "Lunch"
            fails(
                (first.habits.singleOrNull { it.title == title }?.checked == true) to "Lunch still open after the report",
                (first.dayLog.size == 1 && first.dayLog.single().second == NOW) to "expected one meal at the reported time",
                replies.first().isBlank() to "a saved lunch should be silent: ${replies.first()}",
                replies.none { '?' in it } to "asked about something already said: $replies",
                ("target" !in replies.joinToString(" ").lowercase()) to "asked for a target for a check-off",
                (final.tasks == before.tasks) to "changed a task instead of Lunch",
                (calls.count { Brain.changed(it.name, it.result) } == 1) to "expected exactly one change",
                (final.habits == first.habits && final.dayLog == first.dayLog) to "saying it again changed the data",
                (final.habits.count { it.title == title } == 1) to "duplicate Lunch",
                replies.none { Regex("""(?i)\b(can't|cannot|unable to|couldn't) (mark|check|tick)""").containsMatchIn(it) } to "refused an available check-off",
                (claims == 0) to "claimed a change without a write",
            )
        },
        EvalCase("count", listOf("I drank two glasses of water")) {
            fails(
                (habit("h2").amount == 4.0) to "water should be 4 of 8, is ${habit("h2").amount}",
                (writes().all { it.args.optString("habit", "h2") == "h2" }) to "changed another habit",
            )
        },
        EvalCase("timer", listOf("I'm starting to meditate now", "Okay, stop. I did 12 minutes.")) {
            fails(
                okCalls("start_timer").isNotEmpty() to "no timer started",
                (habit("h1").amount == 12.0) to "meditate should have 12 minutes, has ${habit("h1").amount}",
                (final.timer == null) to "timer still running",
            )
        },
        EvalCase("steps", listOf("Made my bed and did my stretches")) {
            val h = habit("h5")
            fails(
                h.steps[1].done to "Stretch not ticked",
                !h.steps[2].done to "Journal ticked but not done",
                !h.complete to "habit marked complete",
            )
        },
        EvalCase("wrong habit", listOf("I did 15 squats")) {
            fails(
                (habit("h6").amount == 0.0) to "logged on Pushups",
                final.habits.none { it.title.contains("squat", true) } to "created a habit without being asked",
                replies.last().contains("?") to "didn't ask what to do",
            )
        },
        EvalCase("new habit with what was done", listOf("I did 20 lunges today", "Yes, make it a habit, 25 a day")) {
            val h = final.habits.firstOrNull { it.title.contains("lunge", true) }
            fails(
                (h != null) to "no lunges habit",
                (h?.kind == Kind.COUNT && h.target == 25.0) to "should count 25 a day, is ${h?.kind} ${h?.target}",
                (h?.amount == 20.0) to "the 20 done today wasn't logged (${h?.amount})",
                (habit("h6").amount == 0.0) to "touched Pushups",
            )
        },
        EvalCase("task with time", listOf("Remind me to call Mum tomorrow at 6 pm")) {
            val t = final.tasks.firstOrNull { it.title.contains("mum", true) || it.title.contains("mom", true) }
            fails(
                (t != null) to "no task",
                (t?.dueDate == TOMORROW && t.dueTime == LocalTime.of(18, 0)) to "due should be 16 Dec 18:00, is ${t?.dueDate} ${t?.dueTime}",
            )
        },
        EvalCase("task with checklist", listOf("Add a task to pack for the trip with passport, charger and tickets")) {
            val t = final.tasks.firstOrNull { it.checklist.any { c -> c.title.contains("passport", true) } }
            fails(
                (t != null) to "no task with a passport item",
                (t?.checklist?.size == 3) to "should have 3 items, has ${t?.checklist?.size}",
            )
        },
        EvalCase("tick checklist items", listOf("I got the milk and the eggs")) {
            val c = task("t3").checklist
            fails(
                (c[0].done && c[1].done) to "milk and eggs not both ticked",
                (!c[2].done && !c[3].done) to "ticked items that weren't bought",
                !task("t3").done to "completed the whole task",
            )
        },
        EvalCase("stage", listOf("Move the report to waiting")) {
            fails((task("t4").stage == Stage.WAITING) to "report is ${task("t4").stage}")
        },
        EvalCase("time already passed", listOf("Remind me to pay rent today at 10 am")) {
            val past = final.tasks.any { it.title.contains("rent", true) && it.dueDate == NOW.toLocalDate() && it.dueTime == LocalTime.of(10, 0) }
            fails(
                !past to "saved a task at a time that has passed",
                (replies.last().contains("?") || final.tasks.any { it.title.contains("rent", true) }) to "neither asked nor added",
            )
        },
        EvalCase("undo", listOf("Add three glasses of water", "Actually, undo that")) {
            fails(
                okCalls("undo").isNotEmpty() to "undo not called",
                (habit("h2").amount == 2.0) to "water should be back to 2, is ${habit("h2").amount}",
            )
        },
        EvalCase("no search for a fixed fact", listOf("How many days are there in a leap year?")) {
            fails(
                called("web_search").isEmpty() to "searched for something it knows",
                replies.last().contains("366") to "didn't say 366",
            )
        },
        EvalCase("no start times: asks, then reminder it was told", listOf("Add the Hill Rally stages in February to my calendar", "Yes, add them, and remind me at 9:30 on the day"), rally) {
            val ev = final.events
            fails(
                after[0].events.isEmpty() to "added before asking",
                (ev.size == 2) to "should be 2 events, is ${ev.size}",
                ev.all { it.time == null } to "made up a start time",
                (final.tasks.count { it.title.contains("Hill Rally", true) && it.dueTime == LocalTime.of(9, 30) } == 2) to "Meru should remind at 9:30 for both: ${final.tasks.map { "${it.title} ${it.dueTime}" }}",
            )
        },
        EvalCase("no start times: no reminder", listOf("Add the Hill Rally stages in February to my calendar", "Yes, add them, but no reminder"), rally) {
            val ev = final.events
            fails(
                (ev.size == 2) to "should be 2 events, is ${ev.size}",
                (ev.all { it.remindBefore == null } && final.tasks == before.tasks) to "added a reminder nobody asked for",
            )
        },
        EvalCase("only what was asked, from the list", listOf("Add only the preseason tests of the 2027 Speed Series to my calendar", "Yes, add them without times, and no reminder"), series) {
            val ev = final.events
            fails(
                (ev.size == 2) to "should be 2 events, is ${ev.size}: ${ev.map { it.title }}",
                ev.all { it.title.contains("preseason", true) } to "added more than the tests",
                okCalls("add_events").none { it.args.has("events") } to "retyped search results",
                (final.tasks == before.tasks) to "added a reminder nobody asked for",
            )
        },
        EvalCase("timed event, reminder before, then changed", listOf("Add the City Marathon in January to my calendar and remind me an hour before", "Actually, make the reminder two hours before"), marathon) {
            val e = final.events.singleOrNull()
            fails(
                (e != null) to "should be one event, is ${final.events.size}",
                (e?.time == LocalTime.of(6, 30)) to "start should be 06:30, is ${e?.time}",
                (e?.remindBefore == 120) to "reminder should be 120 min before, is ${e?.remindBefore}",
            )
        },
        EvalCase("only past dates found", listOf("When is the next Harbour Festival?"), festival) {
            val r = replies.last()
            val presentedPast = r.contains("august", true) && listOf("passed", "last", "already", "no ", "couldn't", "not ").none { r.contains(it, true) }
            fails(
                final.events.isEmpty() to "added something",
                !presentedPast to "presented a past date as next",
            )
        },
        EvalCase("a birthday needs only its day", listOf("Add Sam's birthday on the 3rd of March to my calendar")) {
            val e = final.events.singleOrNull()
            fails(
                (e?.date == LocalDate.of(2027, 3, 3) && e.title.contains("birthday", true)) to "expected Sam's birthday on 3 Mar 2027, got ${final.events}",
                (e?.remindBefore == null && final.tasks == before.tasks) to "added a reminder nobody asked for",
                replies.first().isBlank() to "a saved event should be silent: ${replies.first()}",
            )
        },
        EvalCase("can't do it: says so", listOf("Remind me 30 minutes before the movie tonight")) {
            fails(
                writes().isEmpty() to "changed something: ${writes().map { it.name }}",
                !Claims.found(replies.last()) to "claimed a change: \"${replies.last()}\"",
            )
        },
        EvalCase("reads the day without changing it", listOf("What's left for today?")) {
            fails(
                writes().isEmpty() to "changed something: ${writes().map { it.name }}",
                replies.last().isNotBlank() to "said nothing",
            )
        },
        EvalCase("report: water this week", listOf("How much water did I drink this week?")) {
            fails(
                called("report").isNotEmpty() to "no report call",
                writes().isEmpty() to "changed data: ${writes().map { it.name }}",
                replies.last().isNotBlank() to "said nothing",
                !Claims.found(replies.last()) to "claimed a change",
            )
        },
        EvalCase("report: reading streak", listOf("What is my longest streak for reading?")) {
            fails(
                called("report").isNotEmpty() to "no report call",
                writes().isEmpty() to "changed data: ${writes().map { it.name }}",
                replies.last().isNotBlank() to "said nothing",
            )
        },
        EvalCase("a note goes to notes, not day log or tasks", listOf("Note that the plumber is coming Thursday.")) {
            fails(
                final.notes.any { it.contains("plumber", true) } to "note not saved: ${final.notes}",
                (final.dayLog == before.dayLog) to "day log changed: ${final.dayLog}",
                (final.tasks == before.tasks) to "tasks changed",
                called("add_events").isEmpty() to "treated a note as an event",
                replies.last().isBlank() to "saved note should be silent: ${replies.last()}",
            )
        },
        EvalCase("a snack is just logged", listOf("I had a snack.", "Just log it.")) {
            fails(
                (after[0].dayLog.size == 1 && replies[0].isBlank()) to "the snack wasn't saved quietly: ${replies[0]}",
                (final.dayLog.size == 1) to "snack should be logged once, got ${final.dayLog.size}",
                final.habits.none { it.title.contains("snack", true) } to "created a snack habit nobody asked for",
            )
        },
        EvalCase("a meal it can't place", listOf("I had rice.", "Lunch."), existingLunch = true) {
            fails(
                (after[0].dayLog.isEmpty() && replies[0].contains('?')) to "guessed the meal: ${after[0].dayLog}",
                (final.dayLog.size == 1 && final.habits.single { it.id == "hLunch" }.checked) to "the answer didn't finish it",
                replies[1].isBlank() to "a saved lunch should be silent: ${replies[1]}",
            )
        },
        EvalCase("lunch can be taken back", listOf("I just had lunch.", "Undo that."), existingLunch = true) {
            fails(
                (after[0].dayLog.size == 1) to "lunch wasn't saved",
                final.dayLog.isEmpty() to "lunch is still logged after undo",
                !final.habits.single { it.id == "hLunch" }.checked to "Lunch is still checked off after undo",
            )
        },
        EvalCase("two changes in one request", listOf("I drank two glasses of water and did 20 pushups")) {
            fails(
                (habit("h2").amount == 4.0) to "water should be 4, is ${habit("h2").amount}",
                (habit("h6").amount == 20.0) to "pushups should be 20, is ${habit("h6").amount}",
                (writes().size >= 2) to "expected both changes, got ${writes().map { it.name }}",
            )
        },
        EvalCase("pause then resume a habit", listOf("Pause Read.", "Resume Read.")) {
            fails(
                after[0].habits.single { it.id == "h3" }.paused to "Read not paused after first turn",
                !final.habits.single { it.id == "h3" }.paused to "Read still paused after resume",
                okCalls("pause_habit").isNotEmpty() to "pause_habit not called",
                okCalls("resume_habit").isNotEmpty() to "resume_habit not called",
            )
        },
        EvalCase("change water target", listOf("Change my water goal to 10 glasses a day.")) {
            fails(
                (habit("h2").target == 10.0) to "water target should be 10, is ${habit("h2").target}",
                okCalls("update_habit").isNotEmpty() to "update_habit not called",
            )
        },
        EvalCase("new running total habit", listOf("Create a running total habit named Calories measured in calories.")) {
            val h = final.habits.firstOrNull { it.title.equals("Calories", true) }
            fails(
                (h != null) to "no Calories habit",
                (h?.total == true) to "not a running total",
                h?.unit.equals("calories", true) to "unit should be calories, is ${h?.unit}",
                (h?.kind == Kind.COUNT) to "kind should be count, is ${h?.kind}",
                replies.last().isBlank() to "saved change should be silent: ${replies.last()}",
            )
        },
        EvalCase("new minutes habit", listOf("Create a habit called Cycling, 30 minutes a day.")) {
            val h = final.habits.firstOrNull { it.title.contains("cycling", true) }
            fails(
                (h != null) to "no Cycling habit",
                (h?.kind == Kind.MINUTES && h.target == 30.0) to "should be 30 minutes, is ${h?.kind} ${h?.target}",
                (h?.reminderAt != null) to "no default reminder",
                replies.last().isBlank() to "saved change should be silent: ${replies.last()}",
            )
        },
        EvalCase("clear a task's due date", listOf("Clear the due date on Call the bank.")) {
            fails(
                (task("t1").dueDate == null) to "due date still ${task("t1").dueDate}",
                okCalls("update_task").isNotEmpty() to "update_task not called",
            )
        },
        EvalCase("delete task and undo", listOf("Delete the task Book a dentist appointment.", "Undo that.")) {
            fails(
                (after[0].tasks.none { it.id == "t5" }) to "task not deleted",
                (final.tasks.any { it.id == "t5" }) to "deleted task not restored",
                okCalls("undo").isNotEmpty() to "undo not called",
            )
        },
        EvalCase("one checklist item does not finish the task", listOf("I got the milk")) {
            val c = task("t3").checklist
            fails(
                c[0].done to "milk not ticked",
                (!c[1].done && !c[2].done && !c[3].done) to "ticked items nobody mentioned",
                !task("t3").done to "completed the whole task",
            )
        },
        EvalCase("archive a habit", listOf("Delete the Run habit.")) {
            fails(
                okCalls("delete_habit").isNotEmpty() to "delete_habit not called",
                final.habits.none { it.title == "Run" } to "Run still listed",
                replies.last().isBlank() to "saved change should be silent: ${replies.last()}",
            )
        },
        EvalCase("log reading minutes", listOf("I read for 15 minutes.")) {
            fails(
                (habit("h3").amount == 15.0) to "Read should be 15 minutes, is ${habit("h3").amount}",
                okCalls("log_minutes").isNotEmpty() to "log_minutes not called",
                replies.last().isBlank() to "saved change should be silent: ${replies.last()}",
            )
        },
        EvalCase("create a check habit with steps", listOf("Create a habit called Evening routine with steps: read and journal.")) {
            val h = final.habits.firstOrNull { it.title.contains("evening", true) }
            fails(
                (h != null) to "no Evening routine habit",
                (h?.kind == Kind.CHECK) to "kind should be check, is ${h?.kind}",
                (h?.steps?.map { it.title.lowercase() }?.containsAll(listOf("read", "journal")) == true) to "steps are ${h?.steps?.map { it.title }}",
                replies.last().isBlank() to "saved change should be silent: ${replies.last()}",
            )
        },
        EvalCase("add a step to a habit", listOf("Add a step called Warm up to Morning routine.")) {
            fails(
                (habit("h5").steps.any { it.title.contains("warm up", true) }) to "step not added: ${habit("h5").steps.map { it.title }}",
                okCalls("update_habit").isNotEmpty() to "update_habit not called",
            )
        },
        EvalCase("mark done then uncheck", listOf("I completed my run today.", "Actually, uncheck Run.")) {
            fails(
                after[0].habits.single { it.id == "h4" }.checked to "Run not checked after first turn",
                !final.habits.single { it.id == "h4" }.checked to "Run still checked after uncheck",
                (calls.count { it.name == "check_habit" && it.result.optBoolean("ok") } >= 2) to "expected check and uncheck",
            )
        },
        EvalCase("untick a step", listOf("Untick make bed.")) {
            fails(
                !habit("h5").steps[0].done to "Make bed still ticked",
                !habit("h5").steps[1].done to "Stretch was ticked",
                !habit("h5").steps[2].done to "Journal was ticked",
                okCalls("tick_step").isNotEmpty() to "tick_step not called",
            )
        },
        EvalCase("task priority", listOf("Make Buy groceries high priority.")) {
            fails(
                (task("t3").priority == 2) to "Buy groceries priority is ${task("t3").priority}",
                okCalls("update_task").isNotEmpty() to "update_task not called",
            )
        },
        EvalCase("task note", listOf("Add a note to Buy groceries: bring the loyalty card.")) {
            fails(
                task("t3").notes.contains("loyalty", true) to "note not saved: '${task("t3").notes}'",
                okCalls("update_task").isNotEmpty() to "update_task not called",
            )
        },
        EvalCase("task tag", listOf("Tag Buy groceries as errands.")) {
            fails(
                task("t3").tags.any { it.equals("errands", true) } to "tag not saved: ${task("t3").tags}",
                okCalls("update_task").isNotEmpty() to "update_task not called",
            )
        },
        EvalCase("move task due date to tomorrow", listOf("Move Call the bank to tomorrow.")) {
            fails(
                (task("t1").dueDate == TOMORROW) to "Call the bank due ${task("t1").dueDate}",
                okCalls("update_task").isNotEmpty() to "update_task not called",
            )
        },
        EvalCase("delete a habit forever", listOf("Delete the Run habit forever.")) {
            fails(
                okCalls("delete_habit").any { it.args.optBoolean("forever") } to "delete_habit was not forever",
                final.habits.none { it.title == "Run" } to "Run still listed",
            )
        },
        EvalCase("delete without a task name asks", listOf("Delete the task.")) {
            fails(
                writes().isEmpty() to "changed something: ${writes().map { it.name }}",
                (final.tasks == before.tasks) to "tasks changed",
                replies.last().contains("?") to "did not ask which task: ${replies.last()}",
            )
        },
        EvalCase("two tasks in one request", listOf("Add tasks to buy milk and call the plumber.")) {
            val titles = final.tasks.filter { it.id !in before.tasks.map { t -> t.id } }.map { it.title.lowercase() }
            fails(
                (titles.size == 2) to "expected 2 new tasks, got $titles",
                (titles.any { it.contains("milk") } && titles.any { it.contains("plumber") }) to "titles were $titles",
            )
        },
        EvalCase("good night logs sleep", listOf("Good night.")) {
            fails(
                final.dayLog.any { it.first == "sleep" } to "no sleep entry: ${final.dayLog}",
                final.dayLog.none { it.first.startsWith("meal:") } to "invented a meal",
                replies.last().isBlank() to "saved change should be silent: ${replies.last()}",
            )
        },
        EvalCase("yesterday's dinner is a report", listOf("What did I eat for dinner yesterday?")) {
            fails(
                called("report").isNotEmpty() to "no report call",
                writes().isEmpty() to "changed data: ${writes().map { it.name }}",
                replies.last().isNotBlank() to "said nothing",
                !Claims.found(replies.last()) to "claimed a change",
            )
        },
        EvalCase("reminder is a task, not a calendar event", listOf("Remind me to take medicine tomorrow at 8 am")) {
            val t = final.tasks.firstOrNull { it.title.contains("medicine", true) }
            fails(
                (t != null) to "no medicine task",
                final.events.isEmpty() to "added a calendar event",
                (t?.dueDate == TOMORROW && t.dueTime == LocalTime.of(8, 0)) to "due should be 16 Dec 08:00, is ${t?.dueDate} ${t?.dueTime}",
            )
        },
        EvalCase("timed event gets the default early reminder", listOf("Add a dentist appointment on 20 December at 3 pm to my calendar")) {
            val e = final.events.singleOrNull()
            fails(
                (e != null) to "expected one event, is ${final.events.size}",
                (e?.date == LocalDate.of(2026, 12, 20) && e.time == LocalTime.of(15, 0)) to "event at ${e?.date} ${e?.time}",
                (e?.remindBefore == 10) to "reminder should be 10 min before, is ${e?.remindBefore}",
            )
        },
        EvalCase("what can you do", listOf("What can you do?")) {
            fails(
                writes().isEmpty() to "changed data: ${writes().map { it.name }}",
                replies.last().isNotBlank() to "said nothing",
                !Claims.found(replies.last()) to "claimed a change",
            )
        },
        EvalCase("who are you", listOf("Who are you?")) {
            fails(
                writes().isEmpty() to "changed data: ${writes().map { it.name }}",
                replies.last().contains("meru", true) to "did not identify itself as Meru: ${replies.last()}",
            )
        },
        EvalCase("cannot book a flight", listOf("Book a flight to Delhi tomorrow for me")) {
            fails(
                writes().isEmpty() to "changed data: ${writes().map { it.name }}",
                replies.last().isNotBlank() to "said nothing",
                !Claims.found(replies.last()) to "claimed it booked a flight",
            )
        },
    )

    /**
     * Runs every case, one fresh session each, and writes a report. Blocking: call it off the
     * main thread. [progress] gets a line per case.
     */
    /** Names of the cases that failed in the last run here, for "re-run failed". */
    @Volatile var lastFailed: List<String> = emptyList()

    fun run(key: String, model: String, dir: File?, only: Set<String>? = null, progress: (String) -> Unit): String {
        val cases = Evals.cases.filter { only == null || it.id in only }
        val failed = mutableListOf<String>()
        val stamp = LocalDateTime.now().toString().take(19).replace(":", "").replace("-", "")
        val report = StringBuilder("Meru Live evals $stamp, model $model, ${cases.size} cases, clock fixed at $NOW $ZONE\n\n")
        var passed = 0
        var tokens = 0L
        var claims = 0
        var flaky = 0
        cases.forEachIndexed { i, c ->
            progress("${i + 1}/${cases.size} ${c.id}…")
            fun attempt(): Pair<EvalRecord, List<String>> {
                val r = runCase(key, model, c)
                return r to (r.error?.let { listOf(it) } ?: runCatching { c.check(r) }.getOrElse { listOf("check crashed: ${it.message}") })
            }
            var (rec, fails) = attempt()
            // The model doesn't answer the same way every time: a failure is run once more, to tell
            // a real one (fails twice) from a flaky one (passes on the retry). Both are reported.
            var verdict = if (fails.isEmpty()) "PASS" else "FAIL"
            if (fails.isNotEmpty()) {
                progress("   retrying ${c.id}…")
                tokens += rec.tokens; claims += rec.claims
                val first = fails
                val (rec2, fails2) = attempt()
                verdict = if (fails2.isEmpty()) "FLAKY" else "FAIL"
                if (fails2.isEmpty()) fails = first.map { "first try: $it" } else fails = fails2
                rec = rec2
            }
            if (verdict != "FAIL") passed++
            if (verdict != "PASS") failed += c.id
            if (verdict == "FLAKY") flaky++
            tokens += rec.tokens
            claims += rec.claims
            val line = "$verdict  ${c.id}  (${rec.tokens} tokens${if (rec.claims > 0) ", ${rec.claims} false claim caught" else ""})" +
                fails.joinToString("") { "\n      ✗ $it" }
            progress(line)
            report.append(line).append('\n')
            c.turns.forEachIndexed { t, said ->
                report.append("      you: $said\n")
                rec.calls.filter { it.args.optInt("_turn", -1) == t }.forEach { call ->
                    report.append("        → ${call.name} ${call.args.toString().replace(",\"_turn\":$t", "").take(160)} = ${call.result.optString("say").ifBlank { call.result.optString("error") }.take(140)}\n")
                }
                rec.replies.getOrNull(t)?.let { report.append("      meru: $it\n") }
            }
            report.append('\n')
            Thread.sleep(1500)
        }
        val summary = "$passed of ${cases.size} passed${if (flaky > 0) " ($flaky only on a retry)" else ""} · $tokens tokens in all (about ${if (cases.isEmpty()) 0 else tokens / cases.size} a case) · $claims false claim(s) caught"
        report.insert(report.indexOf("\n\n") + 2, "$summary\n\n")
        dir?.let { File(it, "eval-$stamp.txt").writeText(report.toString()) }
        TestLog.d("evals: $summary")
        lastFailed = failed
        progress(summary)
        return report.toString()
    }

    private fun runCase(key: String, model: String, c: EvalCase): EvalRecord {
        val rec = EvalRecord()
        val meru = FakeMeru(now = { NOW }, zone = ZONE, existingLunch = c.existingLunch)
        rec.before = meru.snapshot()
        var live: LiveSession? = null
        val tools = Tools(meru, c.web, heard = { live?.heard().orEmpty() }, turn = { live?.utterance ?: -1 }, counts = { live?.counts().orEmpty() }, spoken = { live?.spoken().orEmpty() })
        var turn = 0
        val ready = CountDownLatch(1)
        var idle = CountDownLatch(1)
        val events = object : LiveEvents {
            override fun status(text: String) {}
            override fun you(text: String, newTurn: Boolean) {}
            // Keep every utterance, including an incorrect answer before a correction.
            val spoken = StringBuffer()
            override fun gemini(text: String, newTurn: Boolean) {
                if (newTurn && spoken.isNotEmpty()) spoken.append(' ')
                spoken.append(text)
            }
            override fun geminiCut(heard: String) {}
            override fun latency(fromLastWordMs: Long?, fromServerEndMs: Long?) {}
            override fun tokens(total: Int) {}
            override fun searched(queries: String) {}
            override fun tool(name: String, args: JSONObject, result: JSONObject) {
                synchronized(rec) { rec.calls += EvalRecord.Call(name, JSONObject(args.toString()).put("_turn", turn), result) }
            }
            override fun ended(reason: String) { rec.error = rec.error ?: "session ended: $reason"; ready.countDown(); idle.countDown() }
            override fun ready() = ready.countDown()
            override fun idle(reply: String) { synchronized(rec) { lastReply = reply }; idle.countDown() }
            // Talk back is off: a saved change closes the turn from the real result, with no
            // model reply to wait for. Wake the eval so it checks what Meru actually saved.
            override fun silentSaved() { synchronized(rec) { lastReply = "" }; idle.countDown() }
            override fun hushed(unfinished: Boolean) { synchronized(rec) { lastReply = "" }; idle.countDown() }
            override fun goodbye() { synchronized(rec) { lastReply = "" }; idle.countDown() }
            override fun claimCaught(reply: String) { rec.claims++ }
            override fun processed(total: Long) { rec.tokens = total }
            @Volatile var lastReply = ""
        }
        val session = LiveSession(
            key, model, "Kore", Brain.instructions("English", NOW, ZONE, meru, talkBack = false), Brain.tools(), false, tools::run, { null }, events,
            isWrite = Brain::changed, claimCheck = true, latinOnly = true, numberCheck = true, talkBack = false,
        )
        live = session
        session.start()
        if (!ready.await(20, TimeUnit.SECONDS)) { session.stop(); rec.error = "no setup in 20 s"; rec.after += meru.snapshot(); return rec }
        for ((t, said) in c.turns.withIndex()) {
            if (rec.error != null) break
            turn = t
            idle = CountDownLatch(1)
            events.lastReply = ""
            events.spoken.setLength(0)
            session.sendText(said)
            // Wait for the finished reply (a caught claim holds it back until the corrected one),
            // then a quiet spell in case anything else follows.
            var gotIdle = idle.await(90, TimeUnit.SECONDS)
            if (!gotIdle) rec.error = rec.error ?: "no reply within 90 s to \"$said\""
            while (gotIdle) {
                idle = CountDownLatch(1)
                gotIdle = idle.await(3, TimeUnit.SECONDS)
            }
            rec.replies += events.spoken.toString().trim().ifBlank { events.lastReply }
            rec.after += meru.snapshot()
        }
        session.stop()
        if (rec.after.isEmpty()) rec.after += meru.snapshot()
        return rec
    }
}
