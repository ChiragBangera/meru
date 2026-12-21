package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject

internal class EventActions(
    private val real: Boolean,
    private val meru: MeruPort,
    private val calendar: CalendarStore?,
    private val eventDesk: EventDesk,
    private val heard: () -> List<String>,
    private val history: ActionUndo,
) {
    /** Where events last went this session: "meru" or "calendar". */
    private var destination: String? = null

    private val calendarOn get() = real && calendar?.available() == true

    fun today(args: JSONObject): JSONObject =
        meru.call("get_today", args, heard()).also { r ->
            // Meru Live reads both: Meru's day and, when allowed, the phone's calendar.
            if (calendarOn) r.put("phone_calendar", JSONArray(calendar!!.upcoming(7, 8).map { e ->
                "${e.title}: ${e.start.toLocalDate()}" + if (e.allDay) " all day" else " ${e.start.toLocalTime().withSecond(0).withNano(0)}"
            }))
        }

    /**
     * Events are checked by the desk (past dates, duplicates, missing times, reminders the user
     * chose). With the real Meru, the ones added are then saved in Meru as timed tasks: a start
     * time becomes the due time; with no start time, the reminder they chose becomes it.
     */
    fun save(name: String, args: JSONObject): JSONObject {
        if (real && name == "update_event") {
            return JSONObject().put("error", "saved events change where they are: Meru ones with update_task (the task ids add_events gave), phone calendar ones in the calendar app")
        }
        // Where they go is the user's call, read from their own words (no extra field the model
        // re-reads every turn), else where the last ones went this session, else Meru: never a
        // question, since undo takes it back.
        val asked = args.optString("to").trim().lowercase().ifEmpty { saidWhere() }
        val dest = if (!real) "desk" else when {
            calendarOn && (asked == "phone" || asked.startsWith("cal")) -> "calendar"
            asked == "phone" -> return JSONObject().put("error", "the phone calendar isn't turned on: the user can allow it in Meru's Settings. Or add them to Meru.")
            // Meru has a calendar of its own: "my calendar" is that one.
            asked.isNotEmpty() -> "meru"
            else -> destination ?: "meru"
        }
        val r = eventDesk.call(name, args)
        if (!r.optBoolean("ok")) return r
        if (!real) { history.record("desk"); return r }
        if (dest == "calendar") return toCalendar(r)
        destination = "meru"
        val added = (0 until (r.optJSONArray("ids")?.length() ?: 0)).mapNotNull { i -> r.getJSONArray("ids").optString(i) }
        val events = eventDesk.events.filter { it.id in added }
        val tasks = mutableListOf<String>()
        val problems = mutableListOf<String>()
        events.forEach { e ->
            val a = JSONObject().put("title", e.title).put("due_date", e.date.toString())
            (e.time ?: e.remindAt)?.let { a.put("due_time", it.toString()) }
            // A start time keeps the reminder chosen for it; a time chosen for an untimed event is the reminder itself.
            if (e.time != null) e.remindBefore?.let { a.put("remind_before", it) } else if (e.remindAt != null) a.put("remind_before", 0)
            listOfNotNull(e.note.ifBlank { null }, e.endDate?.let { "until $it" }).takeIf { it.isNotEmpty() }?.let { a.put("notes", it.joinToString(", ")) }
            if (e.yearly) a.put("repeat", "every year")
            var t = meru.call("add_task", a, heard())
            if (!t.optBoolean("ok") && e.yearly) t = meru.call("add_task", a.apply { remove("repeat") }, heard())
            if (t.optBoolean("ok")) tasks += t.optString("id") else problems += "${e.title}: ${t.optString("error")}"
        }
        history.record("both:${tasks.size}")
        return JSONObject().put("ok", tasks.isNotEmpty())
            .put("say", r.optString("say") + " Saved in Meru as ${if (tasks.size == 1) "a task" else "${tasks.size} tasks"}.")
            .put("task_ids", JSONArray(tasks))
            .apply { if (problems.isNotEmpty()) put("problems", JSONArray(problems)) }
    }

    /** "phone", "calendar" or "meru" if the user just named one, newest words first. */
    private fun saidWhere(): String {
        for (w in heard().takeLast(2).asReversed()) {
            val t = w.lowercase()
            if (Regex("""\b(phone|google|outlook|samsung)('s)? calendar\b""").containsMatchIn(t)) return "phone"
            val cal = Regex("""\bcalendar\b""").containsMatchIn(t)
            val meru = Regex("""\b(meru|miru|tasks?)\b""").containsMatchIn(t)
            if (cal && !meru) return "calendar"
            if (meru && !cal) return "meru"
        }
        return ""
    }

    /**
     * Saved in the phone's calendar. A timed event keeps any "minutes before" reminder. Android's
     * calendars can't remind at a set time on an all-day event, so that reminder becomes a small
     * Meru task at the time the user chose.
     */
    private fun toCalendar(r: JSONObject): JSONObject {
        val cal = calendar ?: return JSONObject().put("error", "the phone calendar isn't available")
        val added = (0 until (r.optJSONArray("ids")?.length() ?: 0)).mapNotNull { i -> r.getJSONArray("ids").optString(i) }
        val events = eventDesk.events.filter { it.id in added }
        val ids = mutableListOf<Long>()
        val problems = mutableListOf<String>()
        var reminders = 0
        events.forEach { e ->
            val id = cal.add(CalendarAdd(e.title, e.date, e.time, e.endDate, e.yearly, e.note, e.remindBefore))
            if (id == null) { problems += "${e.title}: the phone calendar refused it"; return@forEach }
            ids += id
            val at = e.remindAt
            if (e.time == null && at != null) {
                val t = meru.call("add_task", JSONObject().put("title", "Reminder: ${e.title}").put("due_date", e.date.toString()).put("due_time", at.toString()), heard())
                if (t.optBoolean("ok")) reminders++ else problems += "${e.title}: no reminder (${t.optString("error")})"
            }
        }
        if (ids.isEmpty()) {
            eventDesk.call("undo", JSONObject())
            return JSONObject().put("error", "nothing was saved in the phone calendar").put("problems", JSONArray(problems))
        }
        destination = "calendar"
        history.record("cal:${ids.joinToString(",")};$reminders")
        val at = events.firstNotNullOfOrNull { it.remindAt }
        return JSONObject().put("ok", true)
            .put("say", r.optString("say") + " Saved in the phone calendar" +
                (if (reminders > 0 && at != null) "; Meru will remind you at ${at} on the day, as phone calendars can't for all-day events" else "") + ".")
            .apply { if (problems.isNotEmpty()) put("problems", JSONArray(problems)) }
    }
}
