package com.chiraglabs.meru.live

import org.json.JSONObject

/** Do not play setup instructions for a meal we just checked off without verifying it.
 * Only a lookup or action may establish the current state. Never change data here. */
internal class MealReplyGuard {
    @Volatile private var checked: String? = null
    @Volatile private var verified = false
    private var held = false
    private var retried = false

    fun nextTurn() {
        verified = false
        held = false
        retried = false
    }

    fun result(name: String, result: JSONObject) {
        if (result.has("error")) return
        if (name == "find" || name == "get_today" || result.optBoolean("ok")) verified = true
        if (Brain.changed(name, result)) checked = result.optString("checked_meal").ifBlank { null }
    }

    fun hold(words: String): Boolean {
        val meal = checked ?: return false
        if (!verified && !retried && Tools.requestedMealHabit(words) == meal) held = true
        return held
    }

    fun retry(): Boolean {
        if (!held || retried) return false
        held = false
        retried = true
        return true
    }

    fun interrupted() { held = false }
}
