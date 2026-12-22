package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject

/**
 * What the screen shows for an answer about an event. Meru writes every word of it; the model
 * never gets it ([ActionNames.forModel] takes it out). Both apps draw the same one.
 */
data class EventCard(
    val kind: Kind, val kicker: String, val line: String, val subs: List<Line> = emptyList(),
    val choices: List<Choice> = emptyList(), val buttons: List<Button> = emptyList(), val undo: Boolean = false,
    /** For places others can see, like the lock screen: no names in it. */
    val notice: String? = null,
) {
    /** ANSWER: something to know and maybe tap; nothing was asked for or changed. */
    enum class Kind { DONE, ASK, FAIL, ANSWER }

    /** [color]: an event's calendar. [task]: Meru's square. [old]: shown as "was", struck through. */
    data class Line(val text: String, val color: Int? = null, val task: Boolean = false, val strong: Boolean = false, val old: Boolean = false)
    data class Choice(val id: String, val title: String, val sub: String, val color: Int? = null, val task: Boolean = false)

    /** [act] is what a tap does, with [value]: an answer's id, an event's number or a moment. */
    data class Button(val label: String, val act: Act, val value: String = "", val main: Boolean = false)
    enum class Act { ANSWER, UNDO, OPEN_EVENT, OPEN_CALENDAR, ANDROID_SETTINGS, CHOOSE_CALENDARS, TURN_ON,
        /** For following a calendar: [value] is an address, or for SHOW_CALENDAR the calendar's key. */
        OPEN_SITE, LOOK_INSIDE, PASTE_LINK, ADD_KEY, SHOW_CALENDAR, SEE_DATES }

    fun json(): JSONObject = JSONObject().put("kind", kind.name).put("kicker", kicker).put("line", line).put("undo", undo).apply {
        notice?.let { put("notice", it) }
        put("subs", JSONArray(subs.map { s -> JSONObject().put("text", s.text).putOpt("color", s.color).apply { if (s.task) put("task", true); if (s.strong) put("strong", true); if (s.old) put("old", true) } }))
        put("choices", JSONArray(choices.map { c -> JSONObject().put("id", c.id).put("title", c.title).put("sub", c.sub).putOpt("color", c.color).put("task", c.task) }))
        put("buttons", JSONArray(buttons.map { b -> JSONObject().put("label", b.label).put("act", b.act.name).put("value", b.value).put("main", b.main) }))
    }

    companion object {
        const val KEY = "card"

        /** The card in an answer. Null when there is none, or one this version can't read. */
        fun of(result: JSONObject): EventCard? = runCatching {
            val o = result.optJSONObject(KEY) ?: return null
            fun rows(key: String) = o.optJSONArray(key).let { a -> (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) } }
            fun JSONObject.color() = if (has("color")) getInt("color") else null
            EventCard(
                Kind.valueOf(o.getString("kind")), o.getString("kicker"), o.getString("line"),
                rows("subs").map { Line(it.getString("text"), it.color(), it.optBoolean("task"), it.optBoolean("strong"), it.optBoolean("old")) },
                rows("choices").map { Choice(it.getString("id"), it.getString("title"), it.optString("sub"), it.color(), it.optBoolean("task")) },
                rows("buttons").mapNotNull { b -> Act.entries.firstOrNull { it.name == b.optString("act") }?.let { Button(b.getString("label"), it, b.optString("value"), b.optBoolean("main")) } },
                o.optBoolean("undo"), o.optString("notice").ifBlank { null },
            )
        }.getOrNull()
    }
}
