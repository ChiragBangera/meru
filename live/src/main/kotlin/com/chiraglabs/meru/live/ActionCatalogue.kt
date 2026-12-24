package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject

internal object ActionCatalogue {
    /** No reply is due, and nothing is done. */
    const val SILENT = "stay_silent"
    /** A goodbye. Both are for the call itself and never reach Meru. */
    const val END = "end_call"

    /**
     * The actions. [actions]: what the connected Meru answers. Empty means all (tests); when
     * given, actions added after voice version 2 are offered only if that Meru has them.
     */
    fun tools(report: Boolean = true, actions: Set<String> = emptySet()): JSONArray {
        fun has(action: String) = actions.isEmpty() || action in actions
        fun fn(name: String, desc: String, props: JSONObject = JSONObject(), required: List<String> = emptyList()) = JSONObject()
            .put("name", name).put("description", desc).apply {
                // Read on every turn, so nothing empty is sent.
                if (props.length() > 0) put("parameters", JSONObject().put("type", "OBJECT").put("properties", props).apply { if (required.isNotEmpty()) put("required", JSONArray(required)) })
            }
        fun of(type: String, desc: String) = JSONObject().put("type", type).apply { if (desc.isNotEmpty()) put("description", desc) }
        fun str(desc: String = "") = of("STRING", desc)
        fun num(desc: String = "") = of("NUMBER", desc)
        fun bool(desc: String) = JSONObject().put("type", "BOOLEAN").put("description", desc)
        fun strs(desc: String = "") = of("ARRAY", desc).put("items", JSONObject().put("type", "STRING"))
        // Ids: said once, in the instructions.
        val habit = str()
        val task = str()
        // What goes in it is said once, in the instructions: "pass their own words as said".
        val said = str()
        val off = bool("false to untick")
        // When it was done: only if said, and which day only if it wasn't today. Also said once, in the instructions.
        val date = str()
        val at = str()
        val whenDesc = str("HH:MM, after <moment or habit>, before <moment>, or anytime")
        val remindAt = str("Untimed event: time that day, or none")
        val remindBefore = num("Minutes before; 0 = at the time, -1 = none")
        val alike = num("As in add_task")
        val end = str("Only if said")
        val length = num("Only if said")
        val place = str("Only if said")
        val howOften = str("every day, weekdays, weekends, days like Mon,Wed, N times a week/month, every N days")
        fun either(xs: List<String>) = if (xs.size < 2) xs.joinToString() else xs.dropLast(1).joinToString() + " or " + xs.last()
        return JSONArray()
            .put(fn("get_today", "Full detail of today."))
            .apply {
                // Meru's report engine answers any question about the past; an older Meru only has get_stats.
                if (report) put(fn("report", "The user's history.", JSONObject()
                    .put("about", str("Id, tag, habits, tasks or everything"))
                    .put("measure", str("times, amount, consistency, streak, days, log, tasks_done, sessions, plan, sleep, meals or notes"))
                    .put("range", str("today, yesterday, this_week, last_week, last_7_days, this_month, last_month, last_30_days, this_year or all_time"))
                    .put("by", str("weekday")).put("compare", bool("and the range before")).put("notes", bool("only if asked")),
                    listOf("measure", "range")))
                else put(fn("get_stats", "How habits went, as Meru's Effort page shows it.", JSONObject().put("span", str("week, month or year")).put("habit", str("Habit id, for one"))))
            }
            .put(fn("find", "Find habits or tasks by words.", JSONObject().put("query", str()), listOf("query")))
            .put(fn("check_habit", "Mark a habit done or not.", JSONObject().put("habit", habit).put("said", said).put("done", off).put("date", date).put("at", at), listOf("habit", "said")))
            .put(fn("add_count", "Add to a count habit; negative corrects.", JSONObject().put("habit", habit).put("said", said).put("amount", num()).put("date", date).put("at", at), listOf("habit", "said", "amount")))
            .put(fn("log_minutes", "Log minutes done on a time habit.", JSONObject().put("habit", habit).put("said", said).put("minutes", num()).put("date", date).put("at", at), listOf("habit", "said", "minutes")))
            .put(fn("tick", "Tick a habit's step or a task's checklist item.", JSONObject().put("in", str("Habit or task id")).put("item", str("Number or words")).put("said", said).put("done", off).put("date", date), listOf("in", "item", "said")))
            .put(
                fn(
                    "add_habit", "Only if find has no match.",
                    JSONObject().put("title", str()).put("kind", str("check, count, minutes or total (running count, no goal)"))
                        .put("target", num("Counts or minutes only")).put("unit", str("What it counts")).put("how_often", howOften)
                        .put("when", whenDesc).put("remind_at", str("HH:MM or none; else the plan's time or 9:00"))
                        .put("steps", strs("Check habits only")).put("done_today", num())
                        .put("not_a_step", bool("Not the step of that name")),
                    listOf("title", "kind"),
                ),
            )
            .put(
                fn(
                    "update_habit", "Change a habit.",
                    JSONObject().put("habit", habit).put("said", said).put("title", str()).put("target", num())
                        .put("unit", str()).put("how_often", str()).put("when", str())
                        .put("remind_at", str("HH:MM or none")).put("add_steps", strs())
                        .put("remove_steps", strs("Words or number")),
                    listOf("habit"),
                ),
            )
            .apply {
                val states = listOfNotNull("pause".takeIf { has("pause_habit") }, "resume".takeIf { has("resume_habit") },
                    "archive".takeIf { has("delete_habit") }, "delete_forever".takeIf { has("delete_habit") })
                if (states.isNotEmpty()) put(fn("habit_state", "Paused: off Today, streak safe.", JSONObject().put("habit", habit).put("do", str(either(states)))
                    .put("until", str("Pause: until when, if said")).put("said", said), listOf("habit", "do")))
                val timer = listOf("start", "stop", "pause", "resume").filter { has("${it}_timer") }
                if ("start" in timer && "stop" in timer) put(fn("timer", "Focus timer.", JSONObject().put("do", str(either(timer)))
                    .put("habit", str("To start: habit id")).put("minutes", num("Only if said")).put("said", said), listOf("do")))
            }
            .put(
                fn(
                    "add_task", "New task.",
                    JSONObject().put("title", str()).put("due_date", str()).put("due_time", str()).put("minutes", num("Length"))
                        .put("priority", str("high, medium or low")).put("stage", str())
                        .put("checklist", strs()).put("repeat", str("In words")).put("notes", str())
                        .put("remind_before", remindBefore).put("tags", strs()),
                    listOf("title"),
                ),
            )
            .put(
                fn(
                    "update_task", "Change a task.",
                    JSONObject().put("task", task).put("said", said).put("title", str()).put("due_date", str()).put("due_time", str()).put("minutes", num())
                        .put("clear_due", of("BOOLEAN", "")).put("priority", str())
                        .put("stage", str("next, doing, waiting, done or custom; done completes, another reopens")).put("repeat", str("In words, or none"))
                        .put("notes", str()).put("clear_notes", of("BOOLEAN", ""))
                        .put("add_checklist", strs()).put("remove_checklist", strs("Words or number"))
                        .put("remind_before", alike).put("add_tags", strs()).put("remove_tags", strs()),
                    listOf("task"),
                ),
            )
            .put(fn("complete_task", "Task done.", JSONObject().put("task", task).put("said", said), listOf("task", "said")))
            .apply { if (has("delete_task")) put(fn("delete_task", "Delete a task.", JSONObject().put("task", task).put("said", said), listOf("task"))) }
            .put(
                fn(
                    "add_events", "Add events: from_list for looked-up ones; events for up to 3 they told you. A day is enough: leave start_time out, never ask for a time.",
                    JSONObject()
                        .put("from_list", str())
                        .put("pick", str("all, first N, or row numbers"))
                        .put("confirmed", bool("The user asked for these"))
                        .put("without_times_ok", bool("from_list only: true once they agreed to no start times"))
                        .put("remind_at", remindAt).put("remind_before", alike)
                        .put(
                            "events", JSONObject().put("type", "ARRAY").put(
                                "items", JSONObject().put("type", "OBJECT").put(
                                    "properties", JSONObject()
                                        .put("title", str()).put("date", str())
                                        .put("start_time", str()).put("end_time", end).put("minutes", length).put("place", place).put("time_zone", str("IANA zone, if not the user's"))
                                        .put("repeat", str("yearly")),
                                ).put("required", JSONArray(listOf("title", "date"))),
                            ),
                        ),
                ),
            )
            .apply {
                if (has(EventActions.FIND)) {
                    put(fn(EventActions.FIND, "Look in their Google Calendar.",
                        JSONObject().put("words", str("Name or place")).put("from", str()).put("to", str())))
                    put(fn(EventActions.CHANGE, "Change one event: only what they said. Find it first.",
                        JSONObject().put("event", str()).put("title", str()).put("date", str())
                            .put("start_time", str()).put("end_time", str()).put("minutes", num()).put("place", str())
                            .put("remind_before", num()).put("delete", bool("Only if they want it gone")),
                        listOf("event")))
                }
                if (has(EventActions.FOLLOW)) put(fn(EventActions.FOLLOW, "Find a published calendar to follow. Call with want first, then as it says. Shows a card, adds nothing.",
                    JSONObject().put("want", str()).put("links", strs("Best first: address | whose site, 2 words | own, if they publish it | what it covers"))
                        .put("from_list", str("If only dates")).put("by", str("Whose dates")), listOf("want")))
            }
            .apply {
                fun list(vararg of: Pair<String, JSONObject>) = JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "OBJECT").put("properties", JSONObject().apply { of.forEach { (k, v) -> put(k, v) } }))
                if (has(PlanActions.NAME)) put(fn(PlanActions.NAME, "Free time and plans. Meru picks the times.", JSONObject()
                    .put("do", str("suggest (a plan; lighter, other: a new version), free (free time), change, set (a yes), drop (a no to all) or hours"))
                    .put("from", str()).put("to", str()).put("days", strs("Separate days"))
                    .put("only", strs("Ids")).put("most", num()).put("lighter", of("BOOLEAN", "")).put("other", of("BOOLEAN", ""))
                    .put("items", list("item" to str("Id"), "day" to str(), "on" to str("Its day, if several"), "time" to str(), "after" to str(), "before" to str(),
                        "minutes" to num(), "out" to of("BOOLEAN", "Take it off"), "anyway" to of("BOOLEAN", "Despite a clash")))
                    .put("busy", list("day" to str(), "from" to str(), "to" to str(), "out" to of("BOOLEAN", "")))
                    .put("work_days", str("or none")).put("work_start", str()).put("work_end", str()).put("day_ends", str())
                    .put("day_off", str()).put("day_on", str()).put("remind", of("BOOLEAN", "")), listOf("do")))
            }
            .apply {
                // The day log and notes: only when this Meru keeps them (Meru 0.8 on).
                if (report) {
                    put(fn("log", "Day log. Good night = sleep now.", JSONObject()
                        .put("kind", str("sleep, wake, meal, snack, drink, note, reply")).put("label", str("breakfast, lunch or dinner"))
                        .put("choice", str("check, log, create, convert, cancel, correct, ask")).put("which", num("Option number"))
                        .put("what", str("Food, drink or note")).put("date", date).put("at", str()).put("said", said), listOf("kind", "said")))
                }
            }
            .put(fn(SILENT, "No reply is due. Changes nothing.", JSONObject().put("reason", str("unfinished or not_for_me")), listOf("reason")))
            .put(fn(END, "They said goodbye to you. Do what else they asked first."))
            .put(fn("undo", "Undo your last change."))
            .put(fn("web_search", "Dated results return a list id.", JSONObject().put("query", str("What and when")).put("need", str("What to answer")), listOf("query", "need")))
            .put(fn("read_page", "Read one web page.", JSONObject().put("url", str()).put("need", str("What to pick out")), listOf("url", "need")))
    }
}
