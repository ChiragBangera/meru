package com.chiraglabs.meru.voice

import org.json.JSONArray
import org.json.JSONObject

/**
 * The standalone Meru Live calls Meru's [VoiceProvider] with
 * `ContentResolver.call(authority, action, argsJson, extras)` and gets back JSON.
 *
 * Only Meru Live may call it ([PERMISSION]; Android checks the caller's signing certificate).
 * Keep this file in step with Meru Live's copy.
 */
object VoiceContract {
    /**
     * Granted by Android only to an app signed with Meru's own key, or with the one other
     * certificate Meru names (the key that signs the Meru Live APK): see the manifest.
     */
    /** com.chiraglabs.meru.permission.VOICE; the dev app declares VOICE_DEV so both can be installed together. */
    val PERMISSION: String = com.chiraglabs.meru.BuildConfig.VOICE_PERMISSION

    /** Meru's provider authority is its application id + this (".voice"). */
    const val AUTHORITY_SUFFIX = ".voice"

    /** Bundle key of the answer: a JSON object as text. */
    const val RESULT = "json"

    /** Bundle key of what the user actually said lately (newest last), for the checks that need their own words. */
    const val HEARD = "heard"

    /** Version of this contract; bump when an action's meaning changes. */
    const val VERSION = com.chiraglabs.meru.live.RealMeru.CONTRACT_VERSION

    const val BRIEF = "brief"
    const val GET_TODAY = "get_today"
    /** How habits went over the last 7 days, 30 days or this year: the Effort page's numbers. */
    const val GET_STATS = "get_stats"
    /** History, one measure over one range, worked out by Meru ([Reports]). Supersedes get_stats. */
    const val REPORT = "report"

    /** Sleep, waking, a meal, snack or drink: when, and what ("good night" is sleep, now). */
    const val LOG_DAY = "log_day"
    /** A note: something worth keeping that isn't a task. */
    const val ADD_NOTE = "add_note"

    /** Google Calendar events in the calendars shown in Meru: up to 12, by words or days. The only answer that carries an event's text. */
    const val FIND_EVENTS = "find_events"
    const val ADD_EVENTS = "add_events"
    const val UPDATE_EVENT = "update_event"
    /** A tap on a choice or a button of an event's card. Never offered to the model. */
    const val ANSWER_EVENT = "answer_event"

    /** Something to follow: what is here already, or a card for what was found. It opens and adds nothing. */
    const val FOLLOW_CALENDAR = "follow_calendar"

    /** Free time, a plan for a day or a week, moves in it, and their hours ([VoicePlan]). Taps on its card come in as [ANSWER_EVENT]. */
    const val PLAN = "plan"

    /** What this Meru answers, sent with [VERSION_CALL], so Meru Live never asks an older Meru for more. */
    val ACTIONS = listOf(BRIEF, GET_TODAY, GET_STATS, REPORT, FIND, CHECK_HABIT, ADD_COUNT, LOG_MINUTES, TICK_STEP,
        ADD_HABIT, UPDATE_HABIT, START_TIMER, STOP_TIMER, PAUSE_TIMER, RESUME_TIMER,
        PAUSE_HABIT, RESUME_HABIT, DELETE_HABIT,
        ADD_TASK, UPDATE_TASK, COMPLETE_TASK, TICK_CHECKLIST_ITEM, DELETE_TASK, UNDO, LOG_DAY, ADD_NOTE,
        FIND_EVENTS, ADD_EVENTS, UPDATE_EVENT, ANSWER_EVENT, FOLLOW_CALENDAR, PLAN)
    const val FIND = "find"
    const val CHECK_HABIT = "check_habit"
    const val ADD_COUNT = "add_count"
    const val LOG_MINUTES = "log_minutes"
    const val TICK_STEP = "tick_step"
    const val ADD_HABIT = "add_habit"
    const val UPDATE_HABIT = "update_habit"
    const val START_TIMER = "start_timer"
    const val STOP_TIMER = "stop_timer"
    const val PAUSE_TIMER = "pause_timer"
    const val RESUME_TIMER = "resume_timer"
    const val PAUSE_HABIT = "pause_habit"
    const val RESUME_HABIT = "resume_habit"
    const val DELETE_HABIT = "delete_habit"
    const val ADD_TASK = "add_task"
    const val UPDATE_TASK = "update_task"
    const val COMPLETE_TASK = "complete_task"
    const val TICK_CHECKLIST_ITEM = "tick_checklist_item"
    const val DELETE_TASK = "delete_task"
    const val UNDO = "undo"
    const val VERSION_CALL = "version"

    /** Published standalone builds through 0.1.4 send an empty request and accept only version 1. */
    internal fun versionReply(request: JSONObject): JSONObject {
        val legacy = request.optInt("version", 1) == 1
        val actions = if (legacy) ACTIONS - setOf(REPORT, LOG_DAY, ADD_NOTE, START_TIMER, STOP_TIMER, PAUSE_TIMER, RESUME_TIMER,
            PAUSE_HABIT, RESUME_HABIT, DELETE_HABIT, DELETE_TASK,
            FIND_EVENTS, ADD_EVENTS, UPDATE_EVENT, ANSWER_EVENT, FOLLOW_CALENDAR, PLAN) else ACTIONS
        return JSONObject().put("version", if (legacy) 1 else VERSION).put("actions", JSONArray(actions))
    }
}
