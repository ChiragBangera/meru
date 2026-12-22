package com.chiraglabs.meru.live

import org.json.JSONObject

internal object ActionNames {
    /**
     * Google bills the whole tool list on every turn, and it is most of the bill, so alike actions
     * are offered as one short tool. Here that tool becomes the action Meru knows.
     */
    fun resolve(name: String, args: JSONObject): Pair<String, JSONObject> {
        if (name !in setOf("timer", "habit_state", "tick")) return name to args
        val a = JSONObject(args.toString())
        fun move(from: String, to: String) { a.remove(from)?.let { a.put(to, it) } }
        val act = (a.remove("do") as? String).orEmpty().trim().lowercase()
        return when (name) {
            "timer" -> { move("habit", "for"); "${act}_timer" to a }
            "tick" -> if (a.optString("in").trim().startsWith("t", true)) { move("in", "task"); "tick_checklist_item" to a }
                else { move("in", "habit"); move("item", "step"); "tick_step" to a }
            else -> when (act) {
                "archive", "delete" -> "delete_habit" to a
                "delete_forever" -> "delete_habit" to a.put("forever", true)
                else -> "${act}_habit" to a
            }
        }
    }

    private val SHORT = listOf(
        Regex("""\b(start|stop|pause|resume)_timer\b""") to "timer ($1)",
        Regex("""\b(pause|resume)_habit\b""") to "habit_state ($1)",
        Regex("""\bdelete_habit\b""") to "habit_state (archive)",
        Regex("""\btick_(step|checklist_item)\b""") to "tick",
    )

    /** An answer as the model gets it: Meru's hints name its actions, the model knows the short tools. */
    fun forModel(result: JSONObject): JSONObject {
        // The card is for the screen: accounts and choices the model has no use for.
        val own = JSONObject(result.toString()).apply { remove(EventCard.KEY) }
        return JSONObject(SHORT.fold(own.toString()) { t, (from, to) -> from.replace(t, to) })
    }
}
