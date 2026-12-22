package com.chiraglabs.meru.live

import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId

/** Where lookups go: the real web (WebSearch) or fixed pages for the evals. */
interface Web {
    /** It can find any site, not just look up facts. Without a search key it can't. */
    val finds: Boolean get() = true
    fun search(query: String, need: String): JSONObject
    fun readPage(url: String, need: String): JSONObject
}

/**
 * The assistant itself: its instructions, its actions, and how they run. One copy, used by
 * the live voice screen and by the evals, so a passing eval means the same thing on the phone.
 *
 * Everything here is re-read on every turn of a session (Gemini Live re-reads its whole context
 * each reply), so it stays short: behaviour only, no examples, no topics, no named sites.
 */
object Brain {
    val WRITES = ActionResults.WRITES
    fun changed(name: String, result: JSONObject) = ActionResults.changed(name, result)
    fun alreadyDone(name: String, result: JSONObject) = ActionResults.alreadyDone(name, result)

    fun instructions(language: String, now: LocalDateTime, zone: ZoneId, meru: MeruPort, talkBack: Boolean = false) =
        VoiceInstructions.instructions(language, now, zone, meru, talkBack)

    internal fun days(now: LocalDateTime) = VoiceInstructions.days(now)
    fun resolve(name: String, args: JSONObject) = ActionNames.resolve(name, args)
    fun forModel(result: JSONObject) = ActionNames.forModel(result)
    fun tools(report: Boolean = true, actions: Set<String> = emptySet()) = ActionCatalogue.tools(report, actions)
}
