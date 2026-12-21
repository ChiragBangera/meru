package com.chiraglabs.meru.live

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Event staging is private to a conversation. Real sessions own only lists and
 * staged events. Demo sessions commit to their existing shared undo history. */
internal interface EventDesk {
    val preparation: EventPreparation
    val events: List<Event>
    fun call(name: String, args: JSONObject): JSONObject
    fun currentDate(): LocalDate = preparation.currentDate()
    fun keepList(what: String, answer: String, fromPage: Boolean = false) =
        preparation.found.keepList(what, answer, fromPage)
    fun pageRead() = preparation.found.pageRead()
}

internal class StagedEvents(
    now: () -> LocalDateTime = { LocalDateTime.now() },
    zone: ZoneId = ZoneId.systemDefault(),
) : EventDesk {
    override val preparation = EventPreparation(now, zone, this)
    override var events: List<Event> = emptyList()
        private set
    private val history = ArrayDeque<List<Event>>()

    override fun call(name: String, args: JSONObject): JSONObject = synchronized(this) {
        when (name) {
            "add_events" -> preparation.add(args, events) { added ->
                history.addLast(events)
                while (history.size > 30) history.removeFirst()
                events = events + added
            }
            "undo" -> {
                events = history.removeLastOrNull() ?: return JSONObject().put("error", "nothing to undo")
                JSONObject().put("ok", true).put("say", "Undone (add events).")
            }
            else -> JSONObject().put("error", "unknown tool $name")
        }
    }
}
