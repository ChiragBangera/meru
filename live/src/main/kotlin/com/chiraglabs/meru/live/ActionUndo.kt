package com.chiraglabs.meru.live

import org.json.JSONObject

/** Meru keeps one undo list for tasks, habits and events. This only knows how many of its entries one request made. */
internal class ActionUndo(private val meru: MeruPort, private val repeats: RepeatActions) {
    private class Change(val entries: Int, val taken: () -> Unit)
    private val changes = ArrayDeque<Change>()

    /** One request that made [entries] changes in Meru. */
    fun record(entries: Int, taken: () -> Unit = {}) {
        changes.addLast(Change(entries, taken))
        while (changes.size > 30) changes.removeFirst()
    }

    fun tracked(name: String, r: JSONObject): JSONObject {
        // Undo removes a change; it never adds another entry to the undo stack.
        if (name != "undo" && Brain.changed(name, r)) record(1)
        return r
    }

    fun undo(): JSONObject {
        // What was taken back can be said again, however it was undone.
        repeats.clearEchoes()
        val last = changes.lastOrNull() ?: return meru.call("undo", JSONObject())
        if (last.entries == 1) {
            val r = meru.call("undo", JSONObject())
            // The phone didn't answer: Meru keeps its entry, so it can be tried again.
            if (!r.optBoolean("again")) { changes.removeLast(); last.taken() }
            return r
        }
        repeat(last.entries) { meru.call("undo", JSONObject()) }
        changes.removeLast()
        last.taken()
        return JSONObject().put("ok", true).put("say", "Undone: the ${last.entries} tasks just added.")
    }
}
