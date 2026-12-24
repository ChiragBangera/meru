package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject

/**
 * Planning goes to Meru, which works out the times, holds the suggestion and decides what a yes
 * sets. This side passes their words on, and knows when the last question was about a plan.
 */
internal class PlanActions(
    private val meru: MeruPort,
    private val heard: () -> List<String>,
    private val history: ActionUndo,
    /** Whether they can see the card. */
    private val onScreen: () -> Boolean,
    /** What was said aloud in this conversation. */
    private val spoken: (() -> List<String>)? = null,
    /** What a lookup gave for this sentence. */
    private val web: () -> JSONObject? = { null },
) {
    /** The last thing Meru asked is whether to set a plan. */
    var open = false
        private set

    fun run(args: JSONObject): JSONObject {
        if (meru.actions.isNotEmpty() && NAME !in meru.actions) return JSONObject().put("error", "this Meru can't plan by voice yet: they need to update Meru.")
        // Not on the model's own object: that one is logged.
        val sent = JSONObject(args.toString()).put("seen", onScreen()).apply { remove("told") }
        // They can only say yes to what they heard. What was really said is known here, not by the model.
        spoken?.let { sent.put("told", JSONObject().put("replies", JSONArray(it()))) }
        web()?.let { sent.put(WebEvidence.KEY, it) }
        return asked(meru.call(NAME, sent, heard()))
    }

    fun yes() = run(JSONObject().put("do", "set"))
    fun no() = run(JSONObject().put("do", "drop"))
    fun answer(id: String) = asked(meru.call("answer_event", JSONObject().put("id", id), emptyList()))

    /** Something else was done or asked: a "yes" after that is not for the plan by itself. */
    fun overtaken() { open = false }

    private fun asked(r: JSONObject): JSONObject {
        open = r.optBoolean("needs_answer")
        r.put("resolved_as", NAME)
        // A whole week read out takes half a minute. On the screen they can see it.
        val brief = (r.remove("brief") as? String).orEmpty().takeIf { it.isNotEmpty() && onScreen() }
        if (brief != null) r.put("say", brief).put("next", "Say only this. The times are on their screen.")
        else if ((r.optJSONArray("days")?.length() ?: 0) > 1) r.put("next", if (onScreen()) "The rest is on their screen: say only the main points." else "They can't see it: say every day and time.")
        return history.tracked(NAME, r)
    }

    companion object {
        const val NAME = "plan"
        private val TAP = Regex("""p\d+""")
        /** Meru's own ids for the buttons of a plan. */
        fun owns(id: String) = TAP.matches(id)
    }
}
