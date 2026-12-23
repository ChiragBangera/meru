package com.chiraglabs.meru.live

import org.json.JSONObject

internal object ActionResults {
    /** Actions that change Meru. A reply that claims a change with none of these is caught. */
    val WRITES = setOf(
        "check_habit", "add_count", "log_minutes", "tick_step", "add_habit", "update_habit",
        "start_timer", "stop_timer", "pause_timer", "resume_timer", "pause_habit", "resume_habit", "delete_habit",
        "add_task", "update_task", "complete_task", "tick_checklist_item", "delete_task",
        "add_events", "update_event", "plan", "undo", "log",
    )

    fun changed(name: String, result: JSONObject) = name in WRITES && result.optBoolean("ok") &&
        result.optBoolean("changed", true) && !result.optString("say").contains("nothing changed", true)

    /** Nothing to change because it was so already, or a timer too short to log: what they asked for is so. */
    fun alreadyDone(name: String, result: JSONObject) = name in WRITES && result.optBoolean("ok") && !changed(name, result) &&
        (name == "stop_timer" || Regex("""\balready\b""").containsMatchIn(result.optString("say").lowercase()))
}
