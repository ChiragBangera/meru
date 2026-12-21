package com.chiraglabs.meru.live

import com.chiraglabs.meru.live.FakeMeru.Companion.clock
import com.chiraglabs.meru.live.FakeMeru.Companion.num
import com.chiraglabs.meru.live.FakeMeru.Companion.strings
import com.chiraglabs.meru.live.VoiceNames.matches
import com.chiraglabs.meru.live.VoiceNames.same
import com.chiraglabs.meru.live.VoiceNames.words
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import org.json.JSONObject

internal fun FakeState.checkHabit(ref: String, done: Boolean, said: String): JSONObject = write("check ${ref}") {
    val h = habit(ref, said) ?: return@write it
    if (h.total) return@write wrongKind(h, "check_habit")
    val updated = when (h.kind) {
        Kind.CHECK -> h.copy(checked = done, steps = h.steps.map { st -> st.copy(done = done) })
        // "I did my pushups": the whole target, the same as a long-press in Meru.
        else -> h.copy(amount = if (done) maxOf(h.amount, h.target) else 0.0)
    }
    replace(updated)
    ok("${h.title}: ${if (updated.complete) "done for today" else "not done"}${if (h.kind != Kind.CHECK) " (${progress(updated)})" else ""}.")
}

internal fun FakeState.addCount(ref: String, amount: Double, said: String): JSONObject = write("count $ref") {
    val h = habit(ref, said) ?: return@write it
    if (h.kind != Kind.COUNT) return@write wrongKind(h, "add_count")
    val updated = h.copy(amount = maxOf(0.0, h.amount + amount))
    replace(updated)
    ok("${h.title}: ${progress(updated)}${if (updated.complete) ", done for today" else ""}.")
}

internal fun FakeState.logMinutes(ref: String, minutes: Double, said: String): JSONObject = write("minutes $ref") {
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

internal fun FakeState.tickStep(ref: String, stepRef: String, done: Boolean, said: String): JSONObject = write("step $ref") {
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

internal fun FakeState.pauseHabit(ref: String, untilRaw: String): JSONObject = write("pause habit") {
    val h = resolve(ref, state.habits, { it.id }, { it.title }, "habit") ?: return@write it
    if (h.paused) return@write ok("${h.title} is already paused.").put("changed", false)
    val until = untilRaw.trim().takeIf { it.isNotEmpty() && !it.equals("none", true) }?.let { raw ->
        val d = runCatching { LocalDate.parse(raw) }.getOrNull() ?: return@write err("until must be YYYY-MM-DD or empty")
        if (d <= now().toLocalDate()) return@write err("$d has passed; choose a day after today.")
        d
    }
    replace(h.copy(paused = true))
    ok("Paused ${h.title}" + (until?.let { ", until $it" } ?: " until you resume it") + ". It leaves Today and paused days don't count against its streak.")
}

internal fun FakeState.resumeHabit(ref: String): JSONObject = write("resume habit") {
    val h = resolve(ref, state.habits, { it.id }, { it.title }, "habit") ?: return@write it
    if (!h.paused) return@write err("${h.title} isn't paused.")
    replace(h.copy(paused = false))
    ok("Resumed ${h.title}. It's back on Today.")
}

internal fun FakeState.deleteHabit(ref: String, forever: Boolean): JSONObject = write("delete habit") {
    val h = resolve(ref, state.habits, { it.id }, { it.title }, "habit") ?: return@write it
    state = state.copy(habits = state.habits.filter { it.id != h.id })
    ok(if (forever) "Deleted ${h.title} forever and removed its history." else "Archived ${h.title}. Its history stays; say delete forever to remove it permanently.")
}

internal fun FakeState.updateHabit(a: JSONObject): JSONObject = write("change habit") {
    val h = habit(a.optString("habit")) ?: return@write it
    var u = h
    val changed = mutableListOf<String>()
    a.optString("title").trim().takeIf { s -> s.isNotEmpty() && s != h.title }?.let { s -> u = u.copy(title = s); changed += "renamed to \"$s\"" }
    if (a.has("target")) {
        val t = a.optDouble("target", 0.0)
        if (h.kind == Kind.CHECK) return@write err("${h.title} is ticked off, it has no target")
        if (h.total) return@write err("${h.title} is a running total; it has no daily target")
        if (t <= 0) return@write err("target must be more than 0")
        u = u.copy(target = t); changed += "target ${num(t)} ${u.unit} a day"
    }
    a.optString("unit").trim().takeIf { s -> s.isNotEmpty() && h.kind == Kind.COUNT }?.let { s -> u = u.copy(unit = s); changed += "counts $s" }
    a.optString("how_often").trim().takeIf { s -> s.isNotEmpty() }?.let { s -> u = u.copy(often = s); changed += s }
    if (h.kind != Kind.CHECK && (a.has("add_steps") || a.has("remove_steps"))) {
        return@write err("steps belong to check habits; ${h.title} is a ${h.kind.name.lowercase()} habit")
    }
    strings(a.optJSONArray("add_steps")).takeIf { l -> l.isNotEmpty() }?.let { l -> u = u.copy(steps = u.steps + l.map { x -> Step(x) }, checked = false); changed += "steps added: ${l.joinToString(", ")}" }
    val removeRefs = strings(a.optJSONArray("remove_steps"))
    if (removeRefs.isNotEmpty()) {
        val steps = u.steps.toMutableList()
        if (steps.isEmpty()) return@write err("${h.title} has no steps")
        val removed = mutableListOf<String>()
        for (ref in removeRefs) {
            val i = pick(ref, steps.map { it.title }) ?: return@write err("no step '$ref' in ${h.title}. Steps: ${steps.mapIndexed { n, s -> "${n + 1} ${s.title}" }.joinToString(", ")}")
            removed += steps.removeAt(i).title
        }
        u = u.copy(steps = steps); changed += "steps removed: ${removed.joinToString(", ")}"
    }
    a.optString("when").trim().takeIf { it.isNotEmpty() }?.let { w -> u = u.copy(whenText = w); changed += "planned $w" }
    val remindRaw = a.optString("remind_at").trim()
    if (remindRaw.isNotEmpty()) {
        if (remindRaw.equals("none", true)) { u = u.copy(reminderAt = null); changed += "no reminder" }
        else {
            clock(remindRaw) ?: return@write err("remind_at must be HH:MM or none")
            u = u.copy(reminderAt = remindRaw); changed += "reminder at $remindRaw"
        }
    }
    if (changed.isEmpty()) return@write err("nothing to change")
    replace(u)
    ok("${u.title}: ${changed.joinToString("; ")}. Now ${progress(u)} today.")
}

internal fun FakeState.addHabit(a: JSONObject): JSONObject = write("add habit") {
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
    val kindWord = a.optString("kind").trim().lowercase()
    val total = kindWord in setOf("total", "running total", "running", "accumulating")
    val kind = when {
        total -> Kind.COUNT
        kindWord == "count" -> Kind.COUNT
        kindWord == "minutes" -> Kind.MINUTES
        kindWord == "check" || kindWord == "" -> Kind.CHECK
        else -> return@write err("kind must be check, count, minutes or total (a running count with no goal)")
    }
    val target = a.optDouble("target", 0.0)
    if (!total && kind != Kind.CHECK && target <= 0) return@write err("a ${kind.name.lowercase()} habit needs a daily target: ask the user how many${if (kind == Kind.MINUTES) " minutes" else ""} a day")
    val steps = strings(a.optJSONArray("steps")).map { Step(it) }
    if (steps.isNotEmpty() && kind != Kind.CHECK) return@write err("steps belong to check habits; for ${kind.name.lowercase()} use a daily target instead")
    val unit = when {
        kind == Kind.MINUTES -> "minutes"
        kind == Kind.COUNT -> a.optString("unit").trim().ifEmpty { "times" }
        else -> ""
    }
    val whenText = a.optString("when").trim()
    val remindRaw = a.optString("remind_at").trim()
    val reminder = when {
        remindRaw.equals("none", true) -> null
        remindRaw.isNotEmpty() -> { clock(remindRaw) ?: return@write err("remind_at must be HH:MM or none"); remindRaw }
        else -> "09:00"
    }
    val h = Habit(
        "h${nextHabit++}", title, kind, if (kind == Kind.CHECK || total) 1.0 else target,
        if (total) a.optString("unit").trim() else unit, steps,
        often = a.optString("how_often").trim().ifEmpty { "every day" },
        total = total, whenText = whenText, reminderAt = reminder,
    )
    // What they already did today goes on in the same step ("did 15 squats" -> new habit with 15 on it).
    val did = a.optDouble("done_today", 0.0)
    val logged = when {
        did <= 0 -> h
        kind == Kind.CHECK -> h.copy(checked = true)
        else -> h.copy(amount = did)
    }
    state = state.copy(habits = state.habits + logged)
    ok(
        "New habit \"${h.title}\": " + when {
            total -> "running total" + if (h.unit.isNotBlank()) " in ${h.unit}" else ""
            kind == Kind.CHECK -> "tick it off"
            else -> "${num(h.target)} ${h.unit}"
        } + ", ${h.often}" + (if (steps.isNotEmpty()) ", ${steps.size} steps" else "") + "." +
            (if (whenText.isNotEmpty()) " Planned $whenText." else "") +
            (if (reminder != null) " Reminder at $reminder." else "") +
            (if (did > 0) " Today: ${progress(logged)}${if (logged.complete) ", done" else ""}." else ""),
    ).put("id", h.id)
}

internal fun FakeState.replace(h: Habit) { state = state.copy(habits = state.habits.map { if (it.id == h.id) h else it }) }
internal fun FakeState.wrongKind(h: Habit, tool: String): JSONObject = err(
    if (h.total) "${h.title} is a running total; use add_count, not $tool"
    else "${h.title} is a ${h.kind.name.lowercase()} habit" + when (h.kind) {
        Kind.COUNT -> " (${h.unit}); use add_count"
        Kind.MINUTES -> "; use log_minutes, or start_timer if they're starting now"
        Kind.CHECK -> "; use check_habit"
    } + ", not $tool",
)

internal fun FakeState.progress(h: Habit): String = when {
    h.total -> "${num(h.amount)} ${h.unit} today"
    h.kind == Kind.CHECK -> if (h.steps.isNotEmpty()) "${h.steps.count { it.done }} of ${h.steps.size} steps" else if (h.checked) "done" else "not done"
    else -> "${num(h.amount)} of ${num(h.target)} ${h.unit}"
}
