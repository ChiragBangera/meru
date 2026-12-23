package com.chiraglabs.meru.calendar

import com.chiraglabs.meru.data.Lead
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Meru's own reminder for an event it can see but not change. Not what the event is called:
 * that's read from the phone when it rings. [set] is the start it was set for, [seen] the
 * start it had when Meru last looked, [lead] the minutes before.
 */
data class EventReminder(val calendar: String, val event: Long, val set: Long, val seen: Long, val lead: Int)

/** Where a reminder's event is now. UNREAD: the phone couldn't say, which isn't the same as gone. */
sealed interface Found {
    /** [title] is null for a calendar that shows only "Busy". */
    data class At(val event: Long, val begin: Long, val end: Long, val title: String?) : Found
    data object Gone : Found
    data object Unread : Found
}

/** What a reminder has to say. [was]: the start it was set for, if that's another one. */
sealed interface News {
    data class Starts(val title: String?, val start: Long, val was: Long?) : News
    data class Started(val title: String?, val start: Long, val was: Long?) : News
    data class Gone(val start: Long) : News
}

/** What to do with a reminder at a moment. */
sealed interface Step {
    /** Nothing before [until]; keep it as [r], which may know a newer time. */
    data class Wait(val r: EventReminder, val until: Long) : Step
    data class Ring(val news: News) : Step
    data object Drop : Step
}

private const val MINUTE = 60_000L

fun next(r: EventReminder, found: Found, now: Long): Step {
    val kept = if (found is Found.At) r.copy(event = found.event, seen = found.begin) else r
    val start = kept.seen
    val rings = start - kept.lead * MINUTE
    if (now < rings) return Step.Wait(kept, rings)
    // An alarm can come a few seconds late: that's still on time.
    val started = now - start >= MINUTE
    // Without knowing when it ends, an hour after its start is as long as it's worth saying.
    val lately = now < start + 60 * MINUTE
    val was = kept.set.takeIf { it != start }
    return when (found) {
        is Found.At -> when {
            !started -> Step.Ring(News.Starts(found.title, start, was))
            // Moved to earlier: worth knowing until the time they had in mind, even if it's over.
            now < maxOf(found.end, was ?: 0) -> Step.Ring(News.Started(found.title, start, was))
            else -> Step.Drop
        }
        Found.Gone -> if (lately) Step.Ring(News.Gone(start)) else Step.Drop
        Found.Unread -> if (!started) Step.Ring(News.Starts(null, start, was)) else if (lately) Step.Ring(News.Started(null, start, was)) else Step.Drop
    }
}

/** The reminders, in a small file that Android's backup and Meru's own leave out, like the calendars they belong to. */
class EventReminders(private val file: File) {
    private val now = MutableStateFlow(load())
    val state: StateFlow<List<EventReminder>> = now.asStateFlow()

    fun of(event: CalEvent): EventReminder? = now.value.firstOrNull { it.isFor(event) }

    /** One reminder for this event, [lead] minutes before; [Lead.NONE] takes it away. */
    fun set(event: CalEvent, lead: Int) = change { all ->
        val had = all.firstOrNull { it.isFor(event) }
        val rest = all.filterNot { it.isFor(event) }
        if (lead < 0) rest else rest + (had?.copy(event = event.id, seen = event.begin, lead = lead) ?: EventReminder(event.source.key, event.id, event.begin, event.begin, lead))
    }

    fun put(r: EventReminder) = change { all -> all.filterNot { it.calendar == r.calendar && it.event == r.event && it.seen == r.seen } + r }

    /** [was] as it is now, unless it was taken away or changed in the meantime. */
    fun follow(was: EventReminder, now: EventReminder) = change { all -> all.map { if (it == was) now else it } }

    fun remove(r: EventReminder) = change { it - r }

    /** Calendars that aren't shown any more take their reminders with them. */
    fun keepOnly(calendars: Set<String>) = change { all -> all.filter { it.calendar in calendars } }

    /** How many each calendar has, by its key. */
    fun counts(): Map<String, Int> = now.value.groupingBy { it.calendar }.eachCount()

    /**
     * Each day of a repeating event has its own; any other event is the same one at whatever time.
     * An event also answers for the identical ones it's shown instead of.
     */
    private fun EventReminder.isFor(e: CalEvent) =
        calendar == e.source.key && (event == e.id && (e.rule.isNullOrBlank() || seen == e.begin) || event in e.twins && seen == e.begin)

    @Synchronized private fun change(how: (List<EventReminder>) -> List<EventReminder>) {
        val next = how(now.value)
        if (next == now.value) return
        now.value = next
        val json = JSONArray().apply {
            next.forEach { put(JSONObject().put("calendar", it.calendar).put("event", it.event).put("set", it.set).put("seen", it.seen).put("lead", it.lead)) }
        }.toString()
        runCatching {
            val fresh = File(file.parentFile, "${file.name}.tmp")
            fresh.writeText(json)
            if (!fresh.renameTo(file)) file.writeText(json)
        }
    }

    private fun load(): List<EventReminder> = runCatching {
        val a = JSONArray(file.readText())
        List(a.length()) { i -> a.getJSONObject(i).let { EventReminder(it.getString("calendar"), it.getLong("event"), it.getLong("set"), it.getLong("seen"), it.getInt("lead")) } }
    }.getOrDefault(emptyList())
}
