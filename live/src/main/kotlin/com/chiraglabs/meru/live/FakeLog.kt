package com.chiraglabs.meru.live

import com.chiraglabs.meru.live.FakeState.Logged
import com.chiraglabs.meru.live.FakeMeru.Companion.clock
import com.chiraglabs.meru.live.VoiceNames.same
import java.time.Duration
import java.time.format.DateTimeFormatter
import org.json.JSONObject

internal fun FakeState.logDay(request: JSONObject): JSONObject = write("log ${request.optString("kind")}") {
    val said = request.optString("said").lowercase().replace('’', '\'')
    val choice = request.optString("choice").lowercase()
    val always = Regex("""\b(always|every time|from now on)\b""").containsMatchIn(said)
    val logOnly = choice == "log" || Regex("""\b(just|only) (log|save|record)\b|\blog only\b""").containsMatchIn(said)
    fun nothing(text: String) = ok(text).put("changed", false)
    val recent = lastLog?.takeIf { it.savedAt.isAfter(now().minusMinutes(3)) }
    val open = pendingLog
    var a = request
    if (request.optString("kind") == "reply") {
        if (choice == "cancel") {
            pendingLog = null
            return@write nothing(if (open != null || recent == null) "Cancelled. Nothing saved." else "Nothing else saved.")
        }
        if (open != null) a = JSONObject(open.toString()).apply { request.optString("label").ifBlank { null }?.let { put("label", it) } }
        else if (recent != null) return@write if (logOnly) justLog(recent, always) else nothing("Already saved. ${recent.say}")
        else return@write err("Which entry?")
    }
    pendingLog = null
    val kind = a.optString("kind").lowercase().trim()
    if (kind !in listOf("sleep", "wake", "meal", "snack", "drink")) return@write err("Unknown kind")
    val given = a.optString("at").trim()
    var at = if (given.isEmpty()) now() else (clock(given)?.let { now().toLocalDate().atTime(it) } ?: return@write err("at must be HH:MM"))
    if (at.isAfter(now())) {
        if (kind != "sleep") return@write err("That time is later than now.")
        at = at.minusDays(1)
    }
    val label = a.optString("label").lowercase().trim().ifEmpty { MEAL_NAME.find(said)?.value.orEmpty() }
    if (kind == "meal" && label !in listOf("breakfast", "lunch", "dinner")) {
        pendingLog = JSONObject(a.toString()).put("at", at.format(DateTimeFormatter.ofPattern("HH:mm")))
        return@write JSONObject().put("needs_answer", true).put("say", "Which meal was it?")
    }
    val name = if (kind == "meal") label else kind
    // "Always just log lunch", with no lunch in it: a rule for next time, not a meal.
    if (always && logOnly && !Regex("""\b(had|have|having|ate|eating|done|finished|woke)\b""").containsMatchIn(said)) {
        val h = state.habits.singleOrNull { it.title.equals(name, true) } ?: return@write nothing("There is no $name habit. Nothing was logged now.")
        logOnlyHabits += h.id
        return@write ok("I'll always just log ${h.title} when you report it.")
    }
    // The same report again: one meal, unless they give another time.
    if (recent?.name == name && (given.isEmpty() || Duration.between(recent.at, at).abs().toMinutes() < 10)) {
        return@write if (logOnly && recent.habit != null) justLog(recent, always) else nothing("Already saved. ${recent.say}")
    }
    val habit = state.habits.singleOrNull { it.kind == Kind.CHECK && it.steps.isEmpty() && it.title.equals(name, true) }
    val tick = habit != null && !logOnly && habit.id !in logOnlyHabits
    if (tick && habit!!.complete) return@write nothing("${habit.title} is already checked off today. Nothing changed.")
    if (tick) replace(habit!!.copy(checked = true))
    if (habit != null && logOnly && always) logOnlyHabits += habit.id
    val word = when (kind) { "sleep" -> "Sleep"; "wake" -> "Waking"; "snack" -> "A snack"; "drink" -> "A drink"; else -> label.replaceFirstChar { it.uppercase() } }
    state = state.copy(dayLog = state.dayLog + ((if (kind == "meal") "meal:$label" else kind) to at))
    val what = a.optString("what").trim()
    val text = "$word ${if (tick) "checked off and " else ""}logged at ${at.format(DateTimeFormatter.ofPattern("HH:mm"))}" +
        (if (what.isNotEmpty()) ": $what" else "") + "."
    lastLog = Logged(name, at, now(), text, habit?.id?.takeIf { tick })
    ok(text + if (habit != null && logOnly && always) " I'll always just log ${habit.title} when you report it." else "").apply {
        if (tick && kind == "meal") put("checked_meal", label)
    }
}

/** "No, just log it": the tick goes, the entry stays. */
internal fun FakeState.justLog(l: Logged, always: Boolean): JSONObject {
    val h = state.habits.firstOrNull { it.id == l.habit } ?: return ok("Already saved. ${l.say}").put("changed", false)
    replace(h.copy(checked = false))
    if (always) logOnlyHabits += h.id
    val text = "${h.title} is only logged now, not checked off."
    lastLog = Logged(l.name, l.at, l.savedAt, text, null)
    return ok(text + if (always) " I'll always just log ${h.title} when you report it." else "")
}

private val MEAL_NAME = Regex("""\b(breakfast|lunch|dinner)\b""")
