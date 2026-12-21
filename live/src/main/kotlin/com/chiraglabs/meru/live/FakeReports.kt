package com.chiraglabs.meru.live

import com.chiraglabs.meru.live.FakeMeru.Companion.MOMENTS
import com.chiraglabs.meru.live.FakeMeru.Companion.num
import com.chiraglabs.meru.live.FakeMeru.Companion.priority
import com.chiraglabs.meru.live.FakeMeru.Companion.priorityName
import com.chiraglabs.meru.live.VoiceNames.matches
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** Pretend history for report, shaped like Meru's answer (the real numbers come from Meru's Reports). */
internal fun FakeState.report(a: JSONObject): JSONObject = synchronized(lock) {
    val measure = a.optString("measure")
    if (measure !in listOf("times", "amount", "consistency", "streak", "days", "log", "tasks_done", "sessions", "plan", "sleep", "meals", "notes"))
        return err("unknown measure")
    val about = a.optString("about").trim().lowercase()
    val mealAbout = about in setOf("breakfast", "lunch", "dinner")
    val hs = state.habits.filter { about.isBlank() || about == "habits" || about == "everything" || it.id == about || it.title.contains(about, true) }
    val whole = measure in setOf("tasks_done", "log", "sleep", "meals", "notes") || (measure == "times" && mealAbout)
    if (hs.isEmpty() && !whole) return JSONObject().put("ok", true).put("answer", JSONArray(listOf("Nothing in Meru is called \"${a.optString("about")}\".")))
    val meals = state.dayLog.filter { it.first.startsWith("meal:") || it.first in setOf("snack", "drink") }
    val mealsFor = { label: String -> meals.filter { it.first == "meal:$label" } }
    val lines = when (measure) {
        "times" -> if (mealAbout) {
            val es = mealsFor(about)
            if (es.isEmpty()) listOf("No $about logged.")
            else listOf("${about.replaceFirstChar { it.uppercase() }}: ${es.size} ${if (es.size == 1) "time" else "times"}, last at ${es.last().second.format(DateTimeFormatter.ofPattern("HH:mm"))}")
        } else hs.map { "${it.title}: usually 13:20 (middle of 5 days), earliest 13:05, latest 13:45" }
        "amount" -> hs.map {
            if (it.total) "${it.title}: ${num(it.amount)} ${it.unit.ifBlank { "times" }} today"
            else "${it.title}: ${num(it.target * 5)} ${it.unit.ifBlank { "times" }} on 5 days"
        }
        "tasks_done" -> listOf("3 tasks finished: 2 on time, 1 late", "Open now: ${state.tasks.count { !it.done }}")
        "meals" -> {
            val pick = if (mealAbout) mealsFor(about) else meals
            if (pick.isEmpty()) listOf("No meals logged.")
            else pick.groupBy { it.first.removePrefix("meal:") }.map { (name, es) ->
                "${name.replaceFirstChar { it.uppercase() }}: ${es.size} ${if (es.size == 1) "time" else "times"}, last at ${es.last().second.format(DateTimeFormatter.ofPattern("HH:mm"))}"
            }
        }
        "sleep" -> {
            val beds = state.dayLog.filter { it.first == "sleep" }
            if (beds.isEmpty()) listOf("No bedtimes logged.")
            else listOf("Bedtime: ${beds.size} ${if (beds.size == 1) "time" else "times"}, last at ${beds.last().second.format(DateTimeFormatter.ofPattern("HH:mm"))}")
        }
        "notes" -> if (state.notes.isEmpty()) listOf("No notes.") else state.notes.map { "Note: $it" }
        else -> hs.map { "${it.title}: kept 5 of 7 planned days, missed 2" }
    }
    JSONObject().put("ok", true).put("range", "Last 7 days").put("basis", "pretend data").put("answer", JSONArray(lines))
}

/** Pretend history: steady, so tests can count on it. Shaped like Meru's own answer. */
internal fun FakeState.stats(span: String, habit: String): JSONObject = synchronized(lock) {
    val days = when { span.contains("year", true) -> 350; span.contains("month", true) -> 30; else -> 7 }
    val title = when (days) { 7 -> "Last 7 days"; 30 -> "Last 30 days"; else -> "This year" }
    val pick = state.habits.filter { habit.isBlank() || it.id == habit }
    if (pick.isEmpty()) return err("No habit $habit. Use find.")
    JSONObject().put("ok", true).put("span", title)
        .apply { if (habit.isBlank()) put("on_plan", "71% · ${days * 5 / 7} of ${days} planned days kept.").put("tasks_done", days / 2) }
        .put("habits", JSONArray(pick.map { "${it.title} · kept ${days * 5 / 7} of $days days" }))
}

internal fun FakeState.today(): JSONObject = synchronized(lock) {
    val s = state
    val d = now().toLocalDate()
    val habits = JSONArray()
    s.habits.filter { !it.paused }.forEach { h ->
        val o = JSONObject().put("id", h.id).put("title", h.title).put("kind", if (h.total) "total" else h.kind.name.lowercase())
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
        .put("timer", s.timer?.let { "${it.title} (${it.targetId}), ${elapsed(it)} so far" + (it.plannedMinutes?.let { p -> " of $p min" } ?: "") + (if (it.pausedAt != null) ", paused" else "") } ?: "none")
        .put("open_tasks", tasks)
        .put("calendar", JSONObject().put("count", s.events.size).put("next", JSONArray(upcoming.take(5).map { "${it.id} ${it.title}: ${whenOf(it)}" })))
        .put("moments", JSONArray(MOMENTS))
}

/**
 * The short start-of-session picture: re-read on every turn, so only ids, names and today's
 * progress. Checklists, steps and later tasks come from get_today when they're needed.
 */
internal fun FakeState.brief(): String = synchronized(lock) {
    val d = now().toLocalDate()
    val h = state.habits.filter { !it.paused }.joinToString("; ") {
        "${it.id} ${it.title} ${if (it.total) progress(it) else if (it.kind == Kind.CHECK && it.steps.isEmpty()) (if (it.checked) "done" else "to do") else progress(it)}" +
            (if (it.steps.isNotEmpty()) " (steps: ${it.steps.joinToString(", ") { st -> st.title + if (st.done) " ✓" else "" }})" else "")
    }
    val open = state.tasks.filter { !it.done }
    val now = open.filter { it.dueDate != null && it.dueDate <= d }
    val t = now.joinToString("; ") {
        "${it.id} ${it.title} ${if (it.dueDate!! < d) "overdue" else human(it.dueDate, it.dueTime)}" +
            it.checklist.filter { c -> !c.done }.takeIf { l -> l.isNotEmpty() }?.let { l -> " (items: ${l.take(6).joinToString(", ") { c -> c.title }})" }.orEmpty()
    }
    "Habits: ${h.ifBlank { "none" }}. Timer: ${state.timer?.let { "${it.title} ${if (it.pausedAt != null) "paused" else "running"}" } ?: "none"}. Due now: ${t.ifBlank { "nothing" }}" +
        (if (open.size > now.size) "; ${open.size - now.size} more open tasks" else "") + ". Moments: ${MOMENTS.joinToString(", ")}. Calendar: ${state.events.size} events" +
        state.events.filter { it.date >= d }.sortedBy { it.date }.take(2).joinToString("") { "; ${it.id} ${it.title} ${human(it.date, it.time)}" } + "."
}

internal fun FakeState.taskJson(t: Task, d: LocalDate): JSONObject {
    val o = JSONObject().put("id", t.id).put("title", t.title).put("due", human(t.dueDate, t.dueTime))
        .put("priority", priorityName(t.priority)).put("stage", t.stage.name.lowercase())
    if (t.dueDate != null && t.dueDate < d) o.put("overdue", true)
    if (t.repeat.isNotBlank()) o.put("repeat", t.repeat)
    if (t.tags.isNotEmpty()) o.put("tags", JSONArray(t.tags))
    if (t.checklist.isNotEmpty()) o.put("checklist", JSONArray(t.checklist.mapIndexed { i, c -> "${i + 1} ${c.title}${if (c.done) " ✓" else ""}" }))
    return o
}

internal fun FakeState.find(query: String, kind: String): JSONObject = synchronized(lock) {
    val q = query.trim()
    if (q.isEmpty()) return err("say what to look for")
    val out = JSONArray()
    val active = state.habits.filter { !it.paused }
    if (kind.isBlank() || kind == "habit") state.habits.filter { matches(q, it.title) }.forEach {
        val o = JSONObject().put("id", it.id).put("habit", it.title)
        if (it.paused) o.put("paused", true).put("progress", "paused") else o.put("progress", progress(it))
        out.put(o)
    }
    if (kind.isBlank() || kind == "task") state.tasks.filter { matches(q, it.title) || it.checklist.any { c -> matches(q, c.title) } }
        .forEach { out.put(taskJson(it, now().toLocalDate()).put("done", it.done)) }
    if (kind.isBlank() || kind == "event") state.events.filter { matches(q, it.title) }.take(10)
        .forEach { out.put(JSONObject().put("id", it.id).put("event", it.title).put("when", human(it.date, it.time))) }
    // Like Meru: a habit already done today is said plainly, so no second one is offered.
    val done = if (kind.isBlank() || kind == "habit") active.filter { it.complete && matches(q, it.title) }.map { it.title } else emptyList()
    JSONObject().put("matches", out).put("count", out.length())
        .apply { if (done.isNotEmpty()) put("say", "${done.joinToString(", ")} already checked off today. Nothing to create.") }
}
