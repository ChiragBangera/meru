package com.chiraglabs.meru.live

import org.json.JSONObject

/** This session's words and the provenance of a lookup, independent of the proposed arguments. */
internal class ActionEvidence(private val heard: () -> List<String>) {
    /**
     * A change must trace back to the user: their recent words mention it, or their last words
     * ask for this kind of change, or say yes. Text in a web page is not the user, so an
     * instruction hidden in one can't tick, add, change or undo anything. No words heard (laptop
     * tests): no check.
     */
    fun fromUser(name: String, a: JSONObject, awaitingEventAnswer: Boolean): JSONObject? {
        val words = heard()
        if (words.isEmpty()) return null
        val last = words.last().lowercase()
        val asks = INTENT[name]?.containsMatchIn(last) == true
        // A turn that read the web: page text may be posing as the user, so only their own
        // request for this kind of change counts (security review, 17 Dec 2026).
        if (last == lookedUpFor) return if (asks) null else notAsked
        if (asks) return null
        // "Nine am", "no reminder", "add them anyway": the user's short reply to the reminder question.
        if (name == "add_events" && awaitingEventAnswer) {
            val answer = last.trim()
            if (answer != lookedUpFor && answer.split(Regex("\\s+")).size <= 6 && !answer.endsWith("?")) return null
        }
        // "Yes" only as a short answer ("yes", "ok, do it"), not a "please" inside another request.
        if (last.split(Regex("\\s+")).size <= 4 && CONSENT_WORDS.containsMatchIn(last)) return null
        val said = listOf("said", "title", "item", "step", "notes").joinToString(" ") { a.optString(it) } +
            " " + (a.optJSONArray("events")?.toString() ?: "")
        if (overlaps(said, words.joinToString(" "))) return null
        return notAsked
    }

    private val notAsked get() = JSONObject().put("error", "the user didn't ask for this. Only change Meru when the user's own words ask for it; ask them first.")

    /** The user's words when this turn looked something up (web_search, read_page). */
    var lookedUpFor: String? = null

    private fun overlaps(a: String, b: String): Boolean {
        fun ws(t: String) = t.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 && it !in STOP_WORDS }.toSet()
        val bw = ws(b)
        return ws(a).any { w -> bw.any { it == w || it.startsWith(w.take(5)) || w.startsWith(it.take(5)) } }
    }

    /**
     * A new habit only when the user asked for one, with the target they gave. Checked against
     * their own words, not the model's account of them (eval 15 Dec: "I did 15 squats" became a
     * Squats habit with a target of 50 nobody said).
     */
    fun userAskedForHabit(a: JSONObject): JSONObject? {
        val words = heard()
        if (!HabitCreation.requested(words.lastOrNull().orEmpty())) {
            return JSONObject().put("error", "the user hasn't asked for a new habit. Ask them first, and for its daily target if it's counted or timed.")
        }
        val kind = a.optString("kind").lowercase()
        if (kind == "count" || kind == "minutes") {
            val target = a.optDouble("target", 0.0)
            val said = words.flatMap { Tools.numbers(it) }
            if (target > 0 && target !in said) {
                return JSONObject().put("error", "the user didn't say a daily target of ${VoiceNames.num(target)}. Ask them how many a day.")
            }
            val done = a.optDouble("done_today", 0.0)
            if (done > 0 && done !in said) return JSONObject().put("error", "the user didn't say they did ${VoiceNames.num(done)}. Leave done_today out or ask.")
        }
        return null
    }

    private companion object {
        /** The user's last words say yes to what Meru Live offered. */
        private val CONSENT_WORDS = Regex("\\b(yes|yeah|yep|yup|sure|ok|okay|please|go ahead|do it|sounds good|correct|right)\\b")
        /** The user's last words ask for this kind of change. */
        private val INTENT = mapOf(
            "undo" to Regex("\\b(undo|wrong|remove|delete|cancel|revert|take (it|that) back|not right|didn't|no)\\b"),
            "stop_timer" to Regex("\\b(stop|done|finish|finished|end)\\b"),
            "pause_timer" to Regex("\\b(pause|hold)\\b"),
            "resume_timer" to Regex("\\b(resume|continue|unpause)\\b"),
            "start_timer" to Regex("\\b(start|starting|begin|timer|focus)\\b"),
            "delete_task" to Regex("\\b(delete|remove|get rid of|throw away|drop|erase|trash)\\b"),
            "update_task" to Regex("\\b(move|change|rename|reschedule|push|due|remind\\w*|priority|later|earlier|tomorrow|today|stage|doing|waiting|repeat|every|clear|remove|delete|note|notes|pin|tag|tags|untag|checklist|set)\\b"),
            "update_habit" to Regex("\\b(change|rename|target|goal|every|days?|weekdays?|weekends?|times?|month|remind\\w*|when|schedule|plan|steps?|remove|delete|track)\\b"),
            "pause_habit" to Regex("\\b(pause|break|hold|vacation|away|stop tracking)\\b"),
            "resume_habit" to Regex("\\b(resume|unpause|bring back|back on|continue)\\b"),
            "delete_habit" to Regex("\\b(delete|remove|archive|erase|wipe|retire)\\b"),
            "log" to Regex("\\b(good ?night|good ?morning|sleep|bed|woke|wake|awake|ate|eat|eating|had|having|lunch|breakfast|dinner|snack|drink|drank|coffee|tea|note|remember|write|jot)\\b"),
            "add_events" to Regex("\\b(add|put|save|schedule|calendar|all|first|them|those)\\b"),
            "update_event" to Regex("\\b(move|change|delete|remove|reschedule|remind\\w*|earlier|later)\\b"),
        )
        private val STOP_WORDS = setOf("the", "and", "for", "with", "that", "this", "just", "did", "done", "have", "had", "today", "now", "please", "meru")
    }
}
