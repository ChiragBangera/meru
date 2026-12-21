package com.chiraglabs.meru.live

import org.json.JSONObject

internal class ActionUndo(
    private val real: Boolean,
    private val meru: MeruPort,
    private val calendar: CalendarStore?,
    private val eventDesk: EventDesk,
    private val repeats: RepeatActions,
) {
    /**
     * Who made each change, newest last, so undo goes to the right place: "meru", "desk",
     * "both:<n tasks>", or "cal:<event ids>;<n reminder tasks>".
     */
    private val writers = ArrayDeque<String>()

    fun record(owner: String) { writers.addLast(owner) }

    fun tracked(name: String, r: JSONObject): JSONObject {
        // Undo removes a change; it never adds another entry to the undo stack.
        if (name != "undo" && Brain.changed(name, r)) {
            writers.addLast(if (real) "meru" else "desk"); while (writers.size > 30) writers.removeFirst()
        }
        return r
    }

    fun undo(): JSONObject {
        // What was taken back can be said again, however it was undone.
        repeats.clearEchoes()
        val who = writers.removeLastOrNull() ?: return if (real) meru.call("undo", JSONObject()) else eventDesk.call("undo", JSONObject())
        return when {
            who == "desk" -> eventDesk.call("undo", JSONObject())
            who == "meru" -> meru.call("undo", JSONObject())
            who.startsWith("cal:") -> {
                val ids = who.removePrefix("cal:").substringBefore(";").split(",").mapNotNull { it.toLongOrNull() }
                val tasks = who.substringAfter(";").toIntOrNull() ?: 0
                val gone = ids.count { calendar?.remove(it) == true }
                repeat(tasks) { meru.call("undo", JSONObject()) }
                eventDesk.call("undo", JSONObject())
                JSONObject().put("ok", true).put("say", "Undone: $gone event${if (gone == 1) "" else "s"} removed from the phone calendar.")
            }
            else -> {
                val n = who.substringAfter(":").toIntOrNull() ?: 0
                repeat(n) { meru.call("undo", JSONObject()) }
                eventDesk.call("undo", JSONObject())
                JSONObject().put("ok", true).put("say", "Undone: the $n task${if (n == 1) "" else "s"} just added.")
            }
        }
    }
}
