package com.chiraglabs.meru.live

import com.chiraglabs.meru.live.FakeMeru.Companion.DEFAULT_BEFORE
import com.chiraglabs.meru.live.FakeMeru.Companion.clock
import com.chiraglabs.meru.live.VoiceNames.matches
import com.chiraglabs.meru.live.FakeMeru.Companion.priority
import com.chiraglabs.meru.live.FakeMeru.Companion.priorityName
import com.chiraglabs.meru.live.FakeMeru.Companion.strings
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import org.json.JSONObject

internal fun FakeState.addTask(a: JSONObject): JSONObject = write("add task") {
    val title = a.optString("title").trim()
    if (title.isEmpty()) return@write err("no title")
    val (date, time) = due(a) ?: return@write it
    val stageName = a.optString("stage").trim()
    val stage = if (stageName.isEmpty()) null else Stage.entries.firstOrNull { it.name.equals(stageName, true) }
        ?: return@write err("stage must be next, doing, waiting or done")
    if (stage == Stage.DONE) return@write err("Add the task first, then complete it.")
    val tags = strings(a.optJSONArray("tags"))
    val t = Task(
        "t${nextTask++}", title, date, time, priority(a.optString("priority"), 1),
        stage = stage ?: Stage.NEXT,
        checklist = strings(a.optJSONArray("checklist")).map { s -> CheckItem(s) },
        repeat = a.optString("repeat").trim(), notes = a.optString("notes").trim(),
        remindBefore = reminderBefore(a, date, time, had = null), tags = tags, minutes = a.optInt("minutes").coerceAtLeast(0),
    )
    state = state.copy(tasks = state.tasks + t)
    ok(
        "Added \"${t.title}\", ${human(t.dueDate, t.dueTime)}" + (if (t.minutes > 0) " for ${t.minutes} minutes" else "") +
            (stage?.let { ", in ${it.name.lowercase()}" } ?: "") + taskReminder(t) +
            (if (t.repeat.isNotBlank()) ", repeats ${t.repeat}" else "") +
            (if (t.priority != 1) ", ${priorityName(t.priority)} priority" else "") +
            (if (t.checklist.isNotEmpty()) ", with ${t.checklist.size} checklist items" else "") +
            (if (t.tags.isNotEmpty()) ", tagged ${t.tags.joinToString(", ")}" else "") + ".",
    ).put("id", t.id)
}

/** Minutes before a timed due time: what the user said, else what it had, else 10; at the time when too close. */
internal fun FakeState.reminderBefore(a: JSONObject, date: LocalDate?, time: LocalTime?, had: Int?): Int? {
    if (time == null) return null
    val asked = if (a.has("remind_before")) a.optInt("remind_before", DEFAULT_BEFORE) else had ?: DEFAULT_BEFORE
    if (asked < 0) return null
    val m = asked.coerceIn(0, 24 * 60)
    val due = ZonedDateTime.of(date ?: now().toLocalDate(), time, zone).toInstant().toEpochMilli()
    return if (due - m * 60_000L <= now().atZone(zone).toInstant().toEpochMilli()) 0 else m
}

/** As Meru says it: ", reminder at 14:50 (10 minutes before)". */
internal fun FakeState.taskReminder(t: Task): String {
    val at = t.dueTime ?: return ""
    val m = t.remindBefore ?: return ", no reminder"
    val when_ = at.minusMinutes(m.toLong()).format(DateTimeFormatter.ofPattern("HH:mm"))
    return if (m == 0) ", reminder at $when_" else ", reminder at $when_ ($m minutes before)"
}

internal fun FakeState.updateTask(a: JSONObject): JSONObject = write("change task") {
    val t = task(a.optString("task")) ?: return@write it
    var u = t
    val changed = mutableListOf<String>()
    a.optString("title").trim().takeIf { s -> s.isNotEmpty() && s != t.title }?.let { s -> u = u.copy(title = s); changed += "renamed to \"$s\"" }
    val clearDue = a.optBoolean("clear_due", false)
    if (clearDue) {
        if (u.dueDate != null) { u = u.copy(dueDate = null, dueTime = null, remindBefore = null); changed += "no due date" }
    } else if (a.has("due_date") || a.has("due_time")) {
        val (d, tm) = due(a, keepDate = t.dueDate) ?: return@write it
        val time = if (a.optString("due_time").trim().isEmpty()) t.dueTime else tm
        u = u.copy(dueDate = d, dueTime = time, remindBefore = reminderBefore(a, d, time, t.remindBefore))
        changed += "due ${human(d, time)}" + taskReminder(u)
    }
    a.optInt("minutes").takeIf { it > 0 && it != t.minutes }?.let { u = u.copy(minutes = it); changed += "$it minutes long" }
    if (a.has("remind_before") && !clearDue && !a.has("due_date") && !a.has("due_time")) {
        if (u.dueTime == null) return@write err("${u.title} has no due time to remind before. Ask for one.")
        u = u.copy(remindBefore = reminderBefore(a, u.dueDate, u.dueTime, t.remindBefore))
        changed += taskReminder(u).removePrefix(", ")
    }
    a.optString("priority").takeIf { s -> s.isNotBlank() }?.let { s ->
        val p = priority(s, t.priority)
        if (p != u.priority) { u = u.copy(priority = p); changed += "${priorityName(p)} priority" }
    }
    a.optString("stage").takeIf { s -> s.isNotBlank() }?.let { s ->
        val st = Stage.entries.firstOrNull { e -> e.name.equals(s.trim(), true) } ?: return@write err("stage must be next, doing, waiting or done")
        if (st != u.stage) { u = u.copy(stage = st); changed += "moved to ${st.name.lowercase()}" }
    }
    strings(a.optJSONArray("add_checklist")).takeIf { l -> l.isNotEmpty() }?.let { l -> u = u.copy(checklist = u.checklist + l.map { s -> CheckItem(s) }); changed += "added ${l.joinToString(", ")} to the checklist" }
    val removeRefs = strings(a.optJSONArray("remove_checklist"))
    if (removeRefs.isNotEmpty()) {
        val items = u.checklist.toMutableList()
        val removed = mutableListOf<String>()
        for (ref in removeRefs) {
            val i = pick(ref, items.map { it.title }) ?: return@write err("no checklist item '$ref' in \"${t.title}\". Items: ${items.mapIndexed { n, c -> "${n + 1} ${c.title}" }.joinToString(", ")}")
            removed += items.removeAt(i).title
        }
        u = u.copy(checklist = items); changed += "removed ${removed.joinToString(", ")} from the checklist"
    }
    val addTags = strings(a.optJSONArray("add_tags")).filter { s -> u.tags.none { it.equals(s, true) } }
    val removeTags = strings(a.optJSONArray("remove_tags"))
    val tags = (u.tags + addTags).filter { tag -> removeTags.none { it.equals(tag, true) } }
    if (tags != u.tags) {
        if (addTags.isNotEmpty()) changed += "tagged ${addTags.joinToString(", ")}"
        if (removeTags.isNotEmpty()) changed += "untagged ${removeTags.joinToString(", ")}"
        u = u.copy(tags = tags)
    }
    a.optString("repeat").takeIf { s -> s.isNotBlank() }?.let { s -> u = u.copy(repeat = if (s == "none") "" else s); changed += if (s == "none") "no longer repeats" else "repeats $s" }
    val clearNotes = a.optBoolean("clear_notes", false)
    val notes = a.optString("notes").trim().let { s -> if (clearNotes) s else Notes.added(u.notes, s) }
    if (notes != u.notes) { u = u.copy(notes = notes); changed += if (notes.isEmpty()) "note cleared" else if (clearNotes) "note replaced" else "note saved" }
    if (changed.isEmpty()) return@write err("nothing to change")
    state = state.copy(tasks = state.tasks.map { x -> if (x.id == t.id) u else x })
    ok("\"${u.title}\": ${changed.joinToString("; ")}.")
}

internal fun FakeState.deleteTask(ref: String): JSONObject = write("delete task") {
    val t = task(ref) ?: return@write it
    state = state.copy(tasks = state.tasks.filter { it.id != t.id })
    ok("Deleted task \"${t.title}\".")
}

internal fun FakeState.completeTask(ref: String, said: String): JSONObject = write("complete $ref") {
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

internal fun FakeState.tickItem(ref: String, itemRef: String, done: Boolean, said: String): JSONObject = write("tick item") {
    val t = task(ref) ?: return@write it
    if (!saidFits(said, listOf(t.title) + t.checklist.map { c -> c.title })) return@write mismatch(said, t.title, "task")
    if (t.checklist.isEmpty()) return@write err("\"${t.title}\" has no checklist")
    val i = pick(itemRef, t.checklist.map { c -> c.title }) ?: return@write err("no item '$itemRef'. Items: ${t.checklist.mapIndexed { n, c -> "${n + 1} ${c.title}" }.joinToString(", ")}")
    val list = t.checklist.mapIndexed { n, c -> if (n == i) c.copy(done = done) else c }
    val left = list.filter { c -> !c.done }.map { c -> c.title }
    val allTicked = list.isNotEmpty() && list.all { it.done }
    // Like Meru: ticking the last item completes the task; opening one again reopens a done task.
    val complete = done && allTicked && !t.done
    val reopen = !done && t.done
    state = state.copy(tasks = state.tasks.map { x ->
        if (x.id == t.id) x.copy(checklist = list, stage = when {
            complete -> Stage.DONE
            reopen -> Stage.NEXT
            else -> x.stage
        }) else x
    })
    ok(
        "\"${t.title}\": ${list[i].title} ${if (done) "ticked" else "unticked"}. " + when {
            left.isNotEmpty() -> "Left: ${left.joinToString(", ")}."
            allTicked -> "Every item is ticked, so the task is done."
            else -> "Every item is ticked."
        },
    )
}

internal fun FakeState.task(ref: String, openOnly: Boolean = false): Task? =
    if (openOnly) resolve(ref, state.tasks.filter { !it.done }, { it.id }, { it.title }, "open task")
    else state.tasks.firstOrNull { it.id.equals(ref.trim(), true) }
        // Like Meru: a finished one is meant only when no open one fits.
        ?: resolve(ref, state.tasks.filter { matches(ref.trim(), it.title) }.let { l -> l.filter { !it.done }.ifEmpty { l } }.ifEmpty { state.tasks }, { it.id }, { it.title }, "task")

internal fun FakeState.due(a: JSONObject, keepDate: LocalDate? = null): Pair<LocalDate?, LocalTime?>? {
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
