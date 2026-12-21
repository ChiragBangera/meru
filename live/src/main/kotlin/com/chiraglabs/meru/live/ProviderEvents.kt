package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject

internal data class SessionOptions(
    val model: String, val voice: String, val systemText: String, val toolDecls: JSONArray,
    val search: Boolean, val waitMs: Int,
)

internal data class ActionCall(val id: String, val name: String, val args: JSONObject)
internal data class ActionReply(val call: ActionCall, val result: JSONObject, val whenIdle: Boolean = false)

/** A batch retains its own reply destination, even if the conversation reconnects. */
internal sealed interface ProviderEvent {
    data class Usage(val total: Int, val detail: String) : ProviderEvent
    data class Connecting(val resuming: Boolean) : ProviderEvent
    data class Ended(val reason: String) : ProviderEvent
    data object Ready : ProviderEvent
    data class Activity(val description: String, val ended: Boolean) : ProviderEvent
    data class Actions(val calls: List<ActionCall>, val respond: (List<ActionReply>) -> Unit) : ProviderEvent
    data class Cancelled(val ids: List<String>) : ProviderEvent
    data class Grounding(val queries: List<String>, val sources: Int) : ProviderEvent

    /** Keep related signals together. A single frame gets one decision about holding audio. */
    data class Content(
        val input: String? = null,
        val output: String? = null,
        val audio: List<ByteArray> = emptyList(),
        val interrupted: Boolean = false,
        val complete: Boolean = false,
        val hasOutput: Boolean = output != null || audio.isNotEmpty(),
    ) : ProviderEvent
}
