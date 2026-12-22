package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject

/**
 * Where a spoken event goes, and the way there. Meru decides everything about its own
 * calendar ([VoiceEvents]); this side only chooses the calendar or a task, and works out
 * looked-up lists first.
 */
internal class EventActions(
    private val meru: MeruPort,
    private val desk: EventPreparation,
    private val heard: () -> List<String>,
    /** This sentence, and the ones before it that Live's own questions followed. */
    private val counts: () -> List<String>,
    private val turn: () -> Int,
    private val history: ActionUndo,
) {
    /** Meru's own question about an event is waiting for an answer. */
    var open = false
        private set
    /** The question is about dates on their screen. */
    private var reviewing = false
    /** This Meru shows a long list before it saves one. */
    private val reviews get() = meru.actions.isEmpty() || FOLLOW in meru.actions
    /** What they had just said when it was asked. */
    private var askedAfter = ""
    /** Events saved as tasks in this conversation, so the same one isn't added twice. */
    private val asTasks = mutableListOf<Event>()
    private var lookedIn: Any? = null
    private var looks = 0

    /** An older Meru has no calendar for voice. A port that says nothing about itself is a test's. */
    val calendar get() = meru.actions.isEmpty() || FIND in meru.actions

    fun find(args: JSONObject): JSONObject {
        if (!calendar) return JSONObject().put("error", OLD)
        val said = heard().lastOrNull().orEmpty()
        if (said.isBlank()) return JSONObject().put("error", "their words didn't come through. Ask them to say it again.")
        val sentence: Any = turn().takeIf { it >= 0 } ?: said
        if (sentence != lookedIn) { lookedIn = sentence; looks = 0 }
        if (++looks > MOST_LOOKS) return JSONObject().put("error", "that's enough looking for one sentence. Answer from what you have, or ask them for a day or a name.")
        return asked(meru.call(FIND, args, counts()))
    }

    fun change(args: JSONObject): JSONObject {
        if (!calendar) return JSONObject().put("error", OLD)
        closeIfRefused()
        return history.tracked(CHANGE, asked(meru.call(CHANGE, args, counts())))
    }

    fun add(args: JSONObject): JSONObject {
        val said = counts()
        val wanted = Where.of(said) == Where.CALENDAR
        if (wanted && !calendar && Where.namesGoogle(said)) return JSONObject().put("error", OLD)
        // Dates found while looking for a calendar to follow are for the calendar too.
        val sought = desk.found.lists[args.optString("from_list").trim()]?.sought == true
        val there = calendar && (wanted || sought)
        // "Yes, add them", with the list on their screen: Meru adds what is ticked there.
        if (reviewing && open) return history.tracked(ADD, asked(meru.call(ADD, JSONObject(), said)))
        if (there) closeIfRefused()
        // "Work", after "which calendar?": Meru holds the request the answer belongs to.
        if (there && open && !args.has("events") && !args.has("from_list")) return history.tracked(ADD, asked(meru.call(ADD, args, said)))
        val ready = desk.ready(args, if (there) emptyList() else asTasks, shown = there && reviews, sought = sought)
        ready.reply?.let { return it }
        if (there) {
            val request = JSONObject().put("events", JSONArray(ready.events.map { it.args() })).put("listed", ready.listed).put("site", ready.site).put("review", sought)
            for (key in listOf("remind_before", "remind_at")) args.opt(key)?.let { request.put(key, it) }
            val r = asked(meru.call(ADD, request, said))
            // Their calendar isn't voice's to use, and they didn't name Google: a task, as before.
            if (r.optString("elsewhere") != "tasks") return history.tracked(ADD, r.also { problems(it, ready.problems) })
        }
        return tasks(ready, args)
    }

    private fun tasks(ready: EventPreparation.Ready, args: JSONObject): JSONObject {
        val saved = mutableListOf<Event>()
        val answers = mutableListOf<JSONObject>()
        val problems = ready.problems.toMutableList()
        for (e in ready.events) {
            val a = VoiceEvents.taskArgs(e.args(), args)
            var t = meru.call("add_task", a, heard())
            if (!t.optBoolean("ok") && e.yearly) t = meru.call("add_task", a.apply { remove("repeat") }, heard())
            if (t.optBoolean("ok")) { saved += e; answers += t } else problems += "${e.title}: ${t.optString("error")}"
        }
        if (saved.isEmpty()) return JSONObject().put("error", "nothing added").also { problems(it, problems) }
        asTasks += saved
        history.record(saved.size) { asTasks -= saved.toSet() }
        // One task has Meru's own answer. Several get one line for all of them.
        val out = if (saved.size == 1) answers.single() else JSONObject().put("ok", true).put("say", desk.summary(saved) + " Saved in Meru as ${saved.size} tasks.")
        return out.put("task_ids", JSONArray(answers.map { it.optString("id") })).also { problems(it, problems) }
    }

    /** A tap on the card. */
    fun answer(id: String): JSONObject = history.tracked(CHANGE, asked(meru.call("answer_event", JSONObject().put("id", id), emptyList())))

    /** "No" to Meru's question. */
    fun refuse(): JSONObject {
        val r = asked(meru.call(CHANGE, JSONObject(), counts()))
        // It had closed by itself: nothing changed either way.
        return if (r.has("error")) JSONObject().put("ok", true).put("changed", false).put("say", "Okay. Nothing changed.") else r
    }

    /** Something else was saved: Meru has dropped its question too. */
    fun moved() { open = false }

    /** They may have said "no" with nothing called for it. What they ask for now is a new request. */
    private fun closeIfRefused() {
        if (!open) return
        val all = heard()
        val since = all.lastIndexOf(askedAfter)
        if (since < 0) return
        all.subList(since + 1, maxOf(since + 1, all.size - 1)).firstOrNull { TalkBackRules.isRefusal(it) }?.let { no ->
            open = false
            meru.call(CHANGE, JSONObject(), listOf(no))
        }
    }

    internal fun asked(r: JSONObject): JSONObject {
        open = r.optBoolean("needs_answer")
        reviewing = open && r.optBoolean("dates")
        if (open) askedAfter = heard().lastOrNull().orEmpty()
        return r
    }

    private fun problems(r: JSONObject, more: List<String>) {
        if (more.isEmpty()) return
        val had = r.optJSONArray("problems") ?: JSONArray()
        r.put("problems", JSONArray((0 until had.length()).map { had.get(it) } + more))
    }

    companion object {
        const val FIND = "find_events"
        const val ADD = "add_events"
        const val CHANGE = "update_event"
        const val FOLLOW = "follow_calendar"
        /** What these answer with can hold other people's words or when they are busy, so logs keep only their names and counts. */
        val ALL = setOf(FIND, ADD, CHANGE, FOLLOW, PlanActions.NAME)
        private const val MOST_LOOKS = 3
        private const val OLD = "this Meru can't use their Google Calendar by voice yet: they need to update Meru. Habits and tasks work."
    }
}
