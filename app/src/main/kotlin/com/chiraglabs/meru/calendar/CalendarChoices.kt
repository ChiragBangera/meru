package com.chiraglabs.meru.calendar

import com.chiraglabs.meru.live.FeedLink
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

/** A calendar the person is adding in Google. [before]: the ones that were here already, by [Choice.key]. Never its link. */
data class Expected(val since: Long, val name: String, val before: Set<String>)

/**
 * [target]: where new events go, once the person has picked it. Always one of the shown calendars.
 * [waiting]: calendars whose sync was just turned on, by [Choice.key], until something arrives.
 * [expected]: a new calendar they are adding in Google.
 */
data class Chosen(
    val calendars: List<Choice> = emptyList(),
    val offerClosed: Boolean = false,
    val target: String? = null,
    val waiting: Map<String, Waiting> = emptyMap(),
    val expected: Expected? = null,
)

/**
 * Which calendars to show, in a small file that Android's backup and Meru's own leave out:
 * another phone may have other accounts, so there the person picks again.
 * [onNone]: they chose to show none.
 */
class CalendarChoices(private val file: File, private val onNone: () -> Unit = {}) {
    private val now = MutableStateFlow(load())
    val state: StateFlow<Chosen> = now.asStateFlow()

    /** Choosing, or choosing nothing, also answers the offer in Calendar. */
    fun save(calendars: List<Choice>) = put { old ->
        val keys = calendars.map { it.key }
        Chosen(
            calendars.map { it.copy(name = FeedLink.safeName(it.name)) }, offerClosed = true, target = old.target?.takeIf { it in keys }, waiting = old.waiting.filterKeys { it in keys },
            // A new one that is shown now is the one they were waiting for.
            expected = old.expected?.takeIf { e -> keys.all { k -> k in e.before || old.calendars.any { it.key == k } } },
        )
    }.also { if (calendars.isEmpty()) onNone() }
    /** New events go to [key] from now on. */
    fun aim(key: String) = put { it.copy(target = key) }
    fun closeOffer() = put { it.copy(offerClosed = true) }
    /** Its sync was turned on [now]: until something arrives, an empty calendar may only be a late one. */
    fun await(key: String, had: Boolean, now: Long) = put { it.copy(waiting = it.waiting + (key to Waiting(now, had))) }
    /** Something arrived, or the person has stopped waiting. */
    fun arrived(key: String) { if (key in now.value.waiting) put { it.copy(waiting = it.waiting - key) } }

    /**
     * The person is adding the calendar called [name] in Google. [here]: the calendars on this phone now. With an
     * earlier one still on its way, it counts as new too.
     */
    fun expect(name: String, here: Set<String>, now: Long) = put { it.copy(expected = Expected(now, FeedLink.safeName(name), waitedFor(it, now)?.before ?: here)) }
    fun stopExpecting() { if (now.value.expected != null) put { it.copy(expected = null) } }
    /** What they are still waiting for at [now]: for a week, then it isn't coming. */
    fun expected(now: Long): Expected? = waitedFor(this.now.value, now)
    private fun waitedFor(c: Chosen, now: Long) = c.expected?.takeIf { now - it.since < WEEK }

    @Synchronized private fun put(change: (Chosen) -> Chosen) {
        val next = change(now.value)
        now.value = next
        val json = JSONObject().put("offerClosed", next.offerClosed).put("target", next.target).put(
            "waiting", JSONObject().apply { next.waiting.forEach { (key, w) -> put(key, JSONObject().put("since", w.since).put("had", w.had)) } },
        ).put(
            "calendars",
            JSONArray().apply { next.calendars.forEach { put(JSONObject().put("key", it.key).put("name", it.name).put("busyOnly", it.busyOnly).put("takesTime", it.takesTime)) } },
        ).put("expected", next.expected?.let { e -> JSONObject().put("since", e.since).put("name", e.name).put("before", JSONArray(e.before)) }).toString()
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
            List(a.length()) { i -> a.getJSONObject(i).let { Choice(it.getString("key"), FeedLink.safeName(it.getString("name")), it.getBoolean("busyOnly"), if (it.has("takesTime")) it.getBoolean("takesTime") else null) } },
            o.optBoolean("offerClosed"),
            if (o.isNull("target")) null else o.optString("target"),
            o.optJSONObject("waiting")?.let { w -> w.keys().asSequence().associateWith { k -> w.getJSONObject(k).let { Waiting(it.getLong("since"), it.getBoolean("had")) } } }.orEmpty(),
            o.optJSONObject("expected")?.let { e -> Expected(e.getLong("since"), e.getString("name"), e.getJSONArray("before").let { b -> List(b.length()) { b.getString(it) }.toSet() }) },
        )
    }.getOrDefault(Chosen())

    private companion object { const val WEEK = 7 * 86_400_000L }
}
