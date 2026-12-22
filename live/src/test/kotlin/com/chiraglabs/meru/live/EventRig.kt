package com.chiraglabs.meru.live

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The event rules over a made-up calendar, on Tuesday 22 December 2026 at ten in the morning. */
internal class EventRig {
    val zone: ZoneId = ZoneId.of("America/New_York")
    val today: LocalDate = LocalDate.of(2026, 12, 22)
    var now = today.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
    val book = PretendEventBook(zone)
    val work get() = book.calendars.first()
    val jobs = Jobs()
    var usual: Int? = null
    val events = VoiceEvents(book, jobs, PlainWording({ today }, zone), { now }, zone, { usual })
    var undo: (suspend () -> JSONObject)? = null

    class Jobs : TaskBook {
        val list = mutableListOf<BookTask>()
        val added = mutableListOf<JSONObject>()
        val changed = mutableListOf<Pair<String, JSONObject>>()
        var refuse = false
        override suspend fun timed(from: Long, until: Long) = list.filter { it.at in from until until }
        override suspend fun add(args: JSONObject, heard: List<String>): Outcome {
            if (refuse) return Outcome(JSONObject().put("error", "refused"))
            added += args
            return Outcome(JSONObject().put("ok", true).put("say", "Added ${args.optString("title")}.")) { added.remove(args); JSONObject().put("ok", true) }
        }
        override suspend fun change(id: String, args: JSONObject, heard: List<String>): Outcome {
            changed += id to args
            return Outcome(JSONObject().put("ok", true).put("say", "Changed $id."))
        }
    }

    fun at(day: Int, hour: Int, minute: Int = 0) = book.at(LocalDate.of(2026, 12, day), hour, minute)
    fun event(title: String, day: Int, hour: Int, minute: Int = 0, length: Int = 60, calendar: BookPlace = work, repeats: String? = null, hold: BookHold? = null, place: String = "") =
        at(day, hour, minute).let { b -> book.event(title, b, b + length * 60_000L, calendar, place = place, repeats = repeats, hold = hold ?: if (repeats != null) BookHold.REPEATS else BookHold.NONE) }
    fun allDay(title: String, from: LocalDate, until: LocalDate = from) = book.event(title, utc(from), utc(until.plusDays(1)), allDay = true)
    fun utc(d: LocalDate) = d.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()

    fun find(vararg args: Pair<String, Any>, heard: String = "what's on") = runBlocking { events.find(json(*args), listOf(heard)) }
    fun add(heard: List<String>, rows: List<JSONObject>, vararg args: Pair<String, Any>): JSONObject =
        keep(runBlocking { events.add(json(*args).put("events", JSONArray(rows)), heard) })
    fun add(heard: String, row: JSONObject, vararg args: Pair<String, Any>) = add(listOf(heard), listOf(row), *args)
    fun change(heard: List<String>, vararg args: Pair<String, Any>) = keep(runBlocking { events.change(json(*args), heard) })
    fun change(heard: String, vararg args: Pair<String, Any>) = change(listOf(heard), *args)
    fun tap(id: String) = keep(runBlocking { events.answer(json("id" to id)) })
    fun undo(): JSONObject = runBlocking { undo!!() }
    private fun keep(o: Outcome): JSONObject { o.undo?.let { undo = it }; return o.json }

    fun json(vararg args: Pair<String, Any>) = JSONObject().apply { args.forEach { (k, v) -> put(k, v) } }
    fun row(title: String, date: String = "2026-12-22", start: String? = null, vararg args: Pair<String, Any>) =
        json("title" to title, "date" to date, *args).apply { start?.let { put("start_time", it) } }
    /** The reference find gives for a name. */
    fun ref(words: String) = find("words" to words).getJSONArray("events").getJSONObject(0).getString("event")
    fun event(title: String) = book.rows.single { it.event.title == title }.event
    fun hhmm(at: Long): String = Instant.ofEpochMilli(at).atZone(zone).toLocalTime().toString()
    fun day(at: Long): Int = Instant.ofEpochMilli(at).atZone(zone).dayOfMonth
}

internal val JSONObject.card get() = EventCard.of(this) ?: error("no card in $this")
internal val JSONObject.error get() = optString("error")
internal val JSONObject.say get() = optString("say")
internal val EventCard.texts get() = subs.map { it.text }
internal fun EventCard.button(label: String) = buttons.single { it.label == label }
