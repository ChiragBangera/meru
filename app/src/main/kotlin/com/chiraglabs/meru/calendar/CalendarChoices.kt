package com.chiraglabs.meru.calendar

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A calendar the person picked. [name] is only for saying which one can't be read.
 * [takesTime] is null until they set it.
 */
data class Choice(val key: String, val name: String, val busyOnly: Boolean, val takesTime: Boolean? = null) {
    /** Whether Meru plans around its events. A race you follow leaves your time free unless you say otherwise. */
    val takesUp get() = takesTime ?: !followsLink(key)
}

/** Meru turned a calendar's sync on at [since]. [had]: some of its events were on the phone already. */
data class Waiting(val since: Long, val had: Boolean)

/**
 * [target]: where new events go, once the person has picked it. Always one of the shown calendars.
 * [waiting]: calendars whose sync was just turned on, by [Choice.key], until something arrives.
 */
data class Chosen(
    val calendars: List<Choice> = emptyList(),
    val offerClosed: Boolean = false,
    val target: String? = null,
    val waiting: Map<String, Waiting> = emptyMap(),
)

/**
 * Which calendars to show, in a small file that Android's backup and Meru's own leave out:
 * another phone may have other accounts, so there the person picks again.
 */
class CalendarChoices(private val file: File) {
    private val now = MutableStateFlow(load())
    val state: StateFlow<Chosen> = now.asStateFlow()

    /** Choosing, or choosing nothing, also answers the offer in Calendar. */
    fun save(calendars: List<Choice>) = put { old ->
        val keys = calendars.map { it.key }
        Chosen(calendars, offerClosed = true, target = old.target?.takeIf { it in keys }, waiting = old.waiting.filterKeys { it in keys })
    }
    /** New events go to [key] from now on. */
    fun aim(key: String) = put { it.copy(target = key) }
    fun closeOffer() = put { it.copy(offerClosed = true) }
    /** Its sync was turned on [now]: until something arrives, an empty calendar may only be a late one. */
    fun await(key: String, had: Boolean, now: Long) = put { it.copy(waiting = it.waiting + (key to Waiting(now, had))) }
    /** Something arrived, or the person has stopped waiting. */
    fun arrived(key: String) { if (key in now.value.waiting) put { it.copy(waiting = it.waiting - key) } }

    @Synchronized private fun put(change: (Chosen) -> Chosen) {
        val next = change(now.value)
        now.value = next
        val json = JSONObject().put("offerClosed", next.offerClosed).put("target", next.target).put(
            "waiting", JSONObject().apply { next.waiting.forEach { (key, w) -> put(key, JSONObject().put("since", w.since).put("had", w.had)) } },
        ).put(
            "calendars",
            JSONArray().apply { next.calendars.forEach { put(JSONObject().put("key", it.key).put("name", it.name).put("busyOnly", it.busyOnly).put("takesTime", it.takesTime)) } },
        ).toString()
        runCatching {
            val fresh = File(file.parentFile, "${file.name}.tmp")
            fresh.writeText(json)
            if (!fresh.renameTo(file)) file.writeText(json)
        }
    }

    private fun load(): Chosen = runCatching {
        val o = JSONObject(file.readText())
        val a = o.getJSONArray("calendars")
        Chosen(
            List(a.length()) { i -> a.getJSONObject(i).let { Choice(it.getString("key"), it.getString("name"), it.getBoolean("busyOnly"), if (it.has("takesTime")) it.getBoolean("takesTime") else null) } },
            o.optBoolean("offerClosed"),
            if (o.isNull("target")) null else o.optString("target"),
            o.optJSONObject("waiting")?.let { w -> w.keys().asSequence().associateWith { k -> w.getJSONObject(k).let { Waiting(it.getLong("since"), it.getBoolean("had")) } } }.orEmpty(),
        )
    }.getOrDefault(Chosen())
}
