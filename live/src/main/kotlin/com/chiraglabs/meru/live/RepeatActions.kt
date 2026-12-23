package com.chiraglabs.meru.live

import org.json.JSONObject

/** A return from the duplicate check must bypass both dispatch and pending-answer updates. */
internal class RepeatActions(
    private val turn: () -> Int,
    private val clock: () -> Long,
    private val heard: () -> List<String>,
) {
    /** What this sentence has changed so far, and what Meru said to each. */
    private var doneIn = -1
    private val done = mutableMapOf<String, String>()
    /** An undo that couldn't be done in this sentence. A second try would reach the change before it. */
    private var noUndo: JSONObject? = null
    /** What was just added, word for word: an action that comes again within seconds is the same one. */
    private val justAdded = mutableMapOf<String, Pair<String, Long>>()

    /**
     * The model sometimes calls the same action twice for one sentence: two glasses would become
     * four, and one "undo that" would undo two things. Meru's log sorts out repeats itself.
     */
    private fun signature(name: String, args: JSONObject): String? {
        if (name !in Brain.WRITES || name == "log") return null
        if (name == "undo" && SEVERAL.containsMatchIn(heard().lastOrNull().orEmpty().lowercase())) return null
        return name + args.keys().asSequence().filter { it != "said" }.sorted().joinToString { k ->
            val v = args.opt(k)
            "$k=" + if (v is Number) v.toDouble().toString() else v.toString().trim().lowercase()
        }
    }

    fun clearEchoes() = justAdded.clear()

    fun run(name: String, args: JSONObject, route: () -> JSONObject, after: (JSONObject) -> Unit): JSONObject {
        val now = turn()
        if (now != doneIn) { doneIn = now; done.clear(); noUndo = null }
        val key = if (now < 0) null else signature(name, args)
        done[key]?.let { return JSONObject().put("ok", true).put("changed", false).put("say", "Already done. $it") }
        if (name == "undo" && key != null) noUndo?.let { return JSONObject(it.toString()) }
        // "Okay, thanks" can come back from Google as the sentence before it, and be acted on again.
        val echo = key?.takeIf { name in ADDS && !Tools.MORE.containsMatchIn((args.optString("said") + " " + heard().lastOrNull().orEmpty()).lowercase()) }?.let { it + "|" + args.optString("said").lowercase().replace(Tools.SPOKEN_PAUSE, " ").trim { c -> !c.isLetterOrDigit() } }
        justAdded[echo]?.takeIf { clock() - it.second < Tools.ECHO_MS }?.let { return JSONObject().put("ok", true).put("changed", false).put("say", "Already done. ${it.first}") }
        val result = route()
        if (Brain.changed(name, result)) {
            if (key != null) done[key] = result.optString("say")
            if (echo != null) justAdded[echo] = result.optString("say") to clock()
        }
        if (name == "undo" && result.has("error") && !result.optBoolean("again")) noUndo = result
        after(result)
        return result
    }

    private companion object {
        /** Actions that add something each time, so a repeat does harm. */
        private val ADDS = setOf("add_count", "log_minutes", "add_task", "add_habit", "add_events")
        /** "Undo both", "undo the last two things". */
        private val SEVERAL = Regex("""\b(both|all|everything|two|three|four|five|twice|last \d+|[2-9])\b""")
    }
}
