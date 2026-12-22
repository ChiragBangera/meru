package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject

internal object ActionCatalogue {
    /**
     * The actions. [actions]: what the connected Meru answers. Empty means all (tests); when
     * given, actions added after voice version 2 are offered only if that Meru has them.
     */
    fun tools(report: Boolean = true, actions: Set<String> = emptySet()): JSONArray {
        fun has(action: String) = actions.isEmpty() || action in actions
        fun fn(name: String, desc: String, props: JSONObject = JSONObject(), required: List<String> = emptyList()) = JSONObject()
            .put("name", name).put("description", desc)
            .put("parameters", JSONObject().put("type", "OBJECT").put("properties", props).put("required", JSONArray(required)))
        fun of(type: String, desc: String) = JSONObject().put("type", type).apply { if (desc.isNotEmpty()) put("description", desc) }
        fun str(desc: String = "") = of("STRING", desc)
        fun num(desc: String = "") = of("NUMBER", desc)
        fun bool(desc: String) = JSONObject().put("type", "BOOLEAN").put("description", desc)
        fun strs(desc: String = "") = of("ARRAY", desc).put("items", JSONObject().put("type", "STRING"))
        val habit = str("Habit id")
        val task = str("Task id")
        // What goes in it is said once, in the instructions: "pass their own words as said".
        val said = str()
        val off = bool("false to undo or untick; leave out to mark done")
        val whenDesc = str("HH:MM, after <moment or habit>, before <moment>, or anytime")
        val remindAt = str("Untimed event: HH:MM on the day, or none, as the user chose")
        val remindBefore = num("Minutes before; 0 = at the time, -1 = none")
        val end = str("HH:MM, only if said")
        val length = num("Its length, only if said")
        val place = str("Only if said")
        val howOften = str("every day, weekdays, weekends, days like Mon,Wed, N times a week/month, every N days")
        fun either(xs: List<String>) = if (xs.size < 2) xs.joinToString() else xs.dropLast(1).joinToString() + " or " + xs.last()
        return JSONArray()
            .put(fn("get_today", "Full detail of today."))
            .apply {
                // Meru's report engine answers any question about the past; an older Meru only has get_stats.
                if (report) put(fn("report", "The user's history, worked out by Meru.", JSONObject()
                    .put("about", str("Id, tag, habits, tasks or everything"))
                    .put("measure", str("times, amount, consistency, streak, days, log, tasks_done, sessions, plan, sleep, meals or notes"))
                    .put("range", str("today, yesterday, this_week, last_week, last_7_days, this_month, last_month, last_30_days, this_year or all_time"))
                    .put("by", str("weekday")).put("compare", bool("and the range before")).put("notes", bool("only if asked")),
                    listOf("measure", "range")))
                else put(fn("get_stats", "How habits went, as Meru's Effort page shows it.", JSONObject().put("span", str("week, month or year")).put("habit", str("Habit id, for one"))))
            }
            .put(fn("find", "Find habits or tasks by words.", JSONObject().put("query", str()), listOf("query")))
            .put(fn("check_habit", "Mark a habit done or not done today.", JSONObject().put("habit", habit).put("said", said).put("done", off).put("at", str("HH:MM if said")), listOf("habit", "said")))
            .put(fn("add_count", "Add to a count habit; negative corrects.", JSONObject().put("habit", habit).put("said", said).put("amount", num("How many")).put("at", str("HH:MM if said")), listOf("habit", "said", "amount")))
            .put(fn("log_minutes", "Log minutes done on a time habit.", JSONObject().put("habit", habit).put("said", said).put("minutes", num()).put("at", str("HH:MM if said")), listOf("habit", "said", "minutes")))
            .put(fn("tick", "Tick or untick a habit's step or a task's checklist item.", JSONObject().put("in", str("Habit or task id")).put("item", str("Number or words")).put("said", said).put("done", off), listOf("in", "item", "said")))
            .put(
                fn(
                    "add_habit", "Only if find has no match.",
                    JSONObject().put("title", str()).put("kind", str("check, count, minutes or total (running count, no goal)"))
                        .put("target", num("Counts or minutes only")).put("unit", str("What a count counts")).put("how_often", howOften)
                        .put("when", whenDesc).put("remind_at", str("HH:MM or none; defaults to the plan's time or 9:00"))
                        .put("steps", strs("Check habits only")).put("done_today", num("Already done today"))
                        .put("not_a_step", bool("Only if the user wants it apart from a step of that name")),
                    listOf("title", "kind"),
                ),
            )
            .put(
                fn(
                    "update_habit", "Change a habit's fields, schedule, plan, reminder or steps.",
                    JSONObject().put("habit", habit).put("said", said).put("title", str()).put("target", num())
                        .put("unit", str()).put("how_often", str("As in add_habit")).put("when", str("As in add_habit"))
                        .put("remind_at", str("HH:MM or none")).put("add_steps", strs())
                        .put("remove_steps", strs("Words or number")),
                    listOf("habit"),
                ),
            )
            .apply {
                val states = listOfNotNull("pause".takeIf { has("pause_habit") }, "resume".takeIf { has("resume_habit") },
                    "archive, or delete_forever if they said forever or permanently".takeIf { has("delete_habit") })
                if (states.isNotEmpty()) put(fn("habit_state", "A habit's state. Paused: off Today, streak safe.", JSONObject().put("habit", habit).put("do", str(either(states)))
                    .put("until", str("Pause: YYYY-MM-DD it comes back, if said")).put("said", said), listOf("habit", "do")))
                val timer = listOf("start", "stop", "pause", "resume").filter { has("${it}_timer") }
                if ("start" in timer && "stop" in timer) put(fn("timer", "The focus timer, for a time habit.", JSONObject().put("do", str(either(timer)))
                    .put("habit", str("To start: habit id")).put("minutes", num("Only if they say how long")).put("said", said), listOf("do")))
            }
            .put(
                fn(
                    "add_task", "New task.",
                    JSONObject().put("title", str("Short title")).put("due_date", str("YYYY-MM-DD")).put("due_time", str("HH:MM"))
                        .put("priority", str("high, medium or low")).put("stage", str("Stage name, e.g. Doing"))
                        .put("checklist", strs("Items inside it")).put("repeat", str("In words")).put("notes", str())
                        .put("remind_before", remindBefore).put("tags", strs()),
                    listOf("title"),
                ),
            )
            .put(
                fn(
                    "update_task", "Change a task.",
                    JSONObject().put("task", task).put("said", said).put("title", str()).put("due_date", str("YYYY-MM-DD")).put("due_time", str("HH:MM"))
                        .put("clear_due", bool("true to remove the due date")).put("priority", str("high, medium or low"))
                        .put("stage", str("Stage: next, doing, waiting, done or custom; done completes, another reopens")).put("repeat", str("In words, or none"))
                        .put("notes", str()).put("clear_notes", bool("true to empty it"))
                        .put("add_checklist", strs()).put("remove_checklist", strs("Words or number"))
                        .put("remind_before", remindBefore).put("add_tags", strs()).put("remove_tags", strs()),
                    listOf("task"),
                ),
            )
            .put(fn("complete_task", "Task done.", JSONObject().put("task", task).put("said", said), listOf("task", "said")))
            .apply { if (has("delete_task")) put(fn("delete_task", "Delete a task (undoable).", JSONObject().put("task", task).put("said", said), listOf("task"))) }
            .put(
                fn(
                    "add_events", "Add events: from_list for looked-up ones; events only for up to 3 the user told you. Told a day but no time: add them as told, without start_time; never ask for a time or look them up.",
                    JSONObject()
                        .put("from_list", str("List id"))
                        .put("pick", str("all, first N, or row numbers"))
                        .put("confirmed", bool("true when the user asked for these"))
                        .put("without_times_ok", bool("from_list only: true once they agreed to no start times"))
                        .put("remind_at", remindAt).put("remind_before", remindBefore)
                        .put(
                            "events", JSONObject().put("type", "ARRAY").put(
                                "items", JSONObject().put("type", "OBJECT").put(
                                    "properties", JSONObject()
                                        .put("title", str()).put("date", str("YYYY-MM-DD"))
                                        .put("start_time", str("HH:MM, or leave out")).put("end_time", end).put("minutes", length).put("place", place).put("time_zone", str("IANA zone, if not the user's"))
                                        .put("repeat", str("yearly, or leave out")),
                                ).put("required", JSONArray(listOf("title", "date"))),
                            ),
                        ),
                ),
            )
            .apply {
                if (has(EventActions.FIND)) {
                    put(fn(EventActions.FIND, "Look in their Google Calendar, by words or days.",
                        JSONObject().put("words", str("From its name or place")).put("from", str("YYYY-MM-DD")).put("to", str("YYYY-MM-DD"))))
                    put(fn(EventActions.CHANGE, "Change one event: only what they said. Find it first.",
                        JSONObject().put("event", str("From find_events")).put("title", str("New name")).put("date", str("YYYY-MM-DD"))
                            .put("start_time", str("HH:MM")).put("end_time", end).put("minutes", length).put("place", place)
                            .put("remind_before", remindBefore).put("delete", bool("true if they want it gone")),
                        listOf("event")))
                }
                if (has(EventActions.FOLLOW)) put(fn(EventActions.FOLLOW, "Find a published calendar to follow. Call with want first, then as it says. Shows a card, adds nothing.",
                    JSONObject().put("want", str()).put("links", strs("From your search, best first: address | whose site, 2 words | own, if they publish it | what it covers"))
                        .put("from_list", str("If only dates")).put("by", str("Whose dates")), listOf("want")))
            }
            .apply {
                // The day log and notes: only when this Meru keeps them (Meru 0.8 on).
                if (report) {
                    put(fn("log", "Day log. Good night = sleep now. Do not infer meals.", JSONObject()
                        .put("kind", str("sleep, wake, meal, snack, drink, note, reply")).put("label", str("breakfast, lunch or dinner"))
                        .put("choice", str("check, log, create, convert, cancel, correct, ask")).put("which", num("Option number"))
                        .put("what", str("Food, drink or note")).put("at", str("HH:MM")).put("said", said), listOf("kind", "said")))
                }
            }
            .put(fn("undo", "Undo your last change."))
            .put(fn("web_search", "Look something up; dated results return a list id.", JSONObject().put("query", str("What and when")).put("need", str("What the answer must contain")), listOf("query", "need")))
            .put(fn("read_page", "Read one web page.", JSONObject().put("url", str("https URL")).put("need", str("What to pick out")), listOf("url", "need")))
    }
}
