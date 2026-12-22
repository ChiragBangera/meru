package com.chiraglabs.meru.calendar

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A calendar the person picked. [name] is only for saying which one can't be read. */
data class Choice(val key: String, val name: String, val busyOnly: Boolean)

data class Chosen(val calendars: List<Choice> = emptyList(), val offerClosed: Boolean = false)

/**
 * Which calendars to show, in a small file that Android's backup and Meru's own leave out:
 * another phone may have other accounts, so there the person picks again.
 */
class CalendarChoices(private val file: File) {
    private val now = MutableStateFlow(load())
    val state: StateFlow<Chosen> = now.asStateFlow()

    /** Choosing, or choosing nothing, also answers the offer in Calendar. */
    fun save(calendars: List<Choice>) = put(Chosen(calendars, offerClosed = true))
    fun closeOffer() = put(now.value.copy(offerClosed = true))

    @Synchronized private fun put(next: Chosen) {
        now.value = next
        val json = JSONObject().put("offerClosed", next.offerClosed).put(
            "calendars",
            JSONArray().apply { next.calendars.forEach { put(JSONObject().put("key", it.key).put("name", it.name).put("busyOnly", it.busyOnly)) } },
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
            List(a.length()) { i -> a.getJSONObject(i).let { Choice(it.getString("key"), it.getString("name"), it.getBoolean("busyOnly")) } },
            o.optBoolean("offerClosed"),
        )
    }.getOrDefault(Chosen())
}
