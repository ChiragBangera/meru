package com.chiraglabs.meru.live

import com.chiraglabs.meru.live.VoiceNames.clock
import com.chiraglabs.meru.live.VoiceNames.matches
import com.chiraglabs.meru.live.VoiceNames.norm
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Event(
    val id: String, val title: String, val date: LocalDate, val time: LocalTime?, val yearly: Boolean, val note: String = "",
    val endDate: LocalDate? = null, val allDay: Boolean = false, val remindAt: LocalTime? = null, val remindBefore: Int? = null,
    val end: LocalTime? = null, val minutes: Int? = null, val place: String = "",
    /** Its time was worked out from another time zone, so it isn't the one that was said. */
    val converted: Boolean = false,
) {
    /** As Meru's add_events takes it. */
    fun args(): JSONObject = JSONObject().put("title", title).put("date", date.toString()).apply {
        time?.let { put("start_time", it.toString()) }
        end?.let { put("end_time", it.toString()) }
        minutes?.let { put("minutes", it) }
        endDate?.let { put("end_date", it.toString()) }
        if (place.isNotBlank()) put("place", place)
        if (note.isNotBlank()) put("note", note)
        if (yearly) put("repeat", "yearly")
        if (converted) put("converted", true)
    }
}

/** Looked-up lists, and events checked before anything is saved: dates, times, repeats and what still needs an answer. */
internal class EventPreparation(
    private val now: () -> LocalDateTime,
    private val zone: ZoneId,
    lock: Any = Any(),
) {
    val found = FoundLists(now, lock, zone)
    private val lists get() = found.lists
    private var nextEvent = 1
    fun currentDate(): LocalDate = now().toLocalDate()
    fun current(): LocalDateTime = now()

    /** What to save, or the [reply] that has to come first. */
    class Ready(val events: List<Event>, val problems: List<String> = emptyList(), val listed: Boolean = false, val reply: JSONObject? = null, val site: String = "")

    /** Every row, as events. */
    fun events(rows: List<Row>): List<Event> = rows.map { toEvent(it, yearly = false, note = "", mutableListOf(), null) }

    /** Direct day-only requests keep the time open. Untimed rows from a search
     * require the existing source check and an explicit reminder choice. [already] were added before.
     * [shown]: Meru shows a list of [REVIEW] or more, or one [sought] for a calendar, before saving it: nothing is left to ask here. */
    fun ready(a: JSONObject, already: List<Event>, shown: Boolean = false, sought: Boolean = false): Ready {
        fun err(msg: String) = Ready(emptyList(), reply = JSONObject().put("error", msg))
        val today = now().toLocalDate()
        val problems = mutableListOf<String>()
        val fresh = mutableListOf<Event>()
        val listId = a.optString("from_list").trim()
        val remindWords = a.optString("remind_at").trim().lowercase()
        val remind: LocalTime? = when {
            remindWords.isEmpty() || remindWords == "none" -> null
            else -> clock(remindWords) ?: return err("remind_at must be HH:MM or none")
        }
        if (listId.isNotEmpty()) {
            val list = lists[listId] ?: return err("no list $listId (lists: ${lists.keys.joinToString().ifBlank { "none yet" }})")
            val rows = found.pickRows(list.rows, a.optString("pick").ifBlank { "all" }) ?: return err("pick must be 'all', 'first N', 'next N' or numbers like '1,3,5'")
            // Start times are looked for once before anything is added without them.
            val untimed = rows.count { r -> r.time == null }
            val review = shown && (sought || rows.size >= REVIEW)
            if (untimed > 0 && !list.looked && !(shown && sought)) {
                return err("$untimed of these have no start time. Before adding them, read_page the one source most likely to have the times.")
            }
            // Still no time after looking: the user decides, and picks the reminder.
            if (untimed > 0 && !review && (!a.optBoolean("without_times_ok") || remindWords.isEmpty())) {
                return Ready(emptyList(), reply = JSONObject().put("needs_answer", true).put(
                    "say",
                    (if (!a.optBoolean("without_times_ok")) "$untimed of ${rows.size} have no start time even after looking: they must agree to adding them without one. " else "") +
                        "A reminder on the day needs their choice: a time, or none (none is assumed only if they said so). " +
                        "If they already answered, call again now with without_times_ok=true and remind_at: HH:MM or none. Otherwise ask, then call.",
                ))
            }
            rows.forEach { r -> fresh += toEvent(r, yearly = false, note = "", problems, remind) }
        } else {
            val arr = a.optJSONArray("events") ?: return err("give from_list (for looked-up results) or events")
            if (arr.length() > 3) return err("more than 3 events: look them up and add them with from_list, don't type them")
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val title = e.optString("title").trim()
                val date = runCatching { LocalDate.parse(e.optString("date").trim()) }.getOrNull()
                if (title.isEmpty() || date == null) { problems += "event ${i + 1}: needs a title and a date YYYY-MM-DD"; continue }
                // Something that came from a lookup must be added from its list, not retyped.
                lists.values.firstNotNullOfOrNull { l -> l.rows.indexOfFirst { r -> r.date == date && (matches(title, r.title) || matches(r.title, title)) }.takeIf { it >= 0 }?.let { l.id to it + 1 } }
                    ?.let { (id, n) -> return err("'$title' is row $n of list $id: add it with from_list=$id and pick, don't type it") }
                val time = e.optString("start_time").trim().takeIf { s -> s.isNotEmpty() }?.let { s -> clock(s) }
                val end = e.optString("end_time").trim().takeIf { s -> s.isNotEmpty() }?.let { s -> clock(s) }
                val row = Row(date, title, time, e.optString("time_zone").trim(), runCatching { LocalDate.parse(e.optString("end_date").trim()) }.getOrNull()?.takeIf { it > date })
                fresh += toEvent(row, e.optString("repeat") == "yearly", e.optString("note").trim(), problems, remind).let { x ->
                    val length = e.optInt("minutes").takeIf { it > 0 }
                    // An end in another zone is the same length here.
                    if (x.converted && end != null && time != null) x.copy(minutes = Math.floorMod(end.toSecondOfDay() - time.toSecondOfDay(), 86_400) / 60)
                    else x.copy(end = end.takeIf { x.time != null }, minutes = length.takeIf { x.time != null })
                }.copy(place = e.optString("place").trim())
            }
        }
        // Checks before saving: past dates, repeats inside the batch, things already in the calendar.
        val seen = HashSet<String>()
        val keep = fresh.filter { e ->
            val key = norm(e.title) + "|" + e.date
            when {
                !e.yearly && (e.endDate ?: e.date) < today -> { problems += "${e.title} on ${e.date} is in the past, skipped"; false }
                !seen.add(norm(e.title)) && listId.isNotEmpty() -> { problems += "${e.title} appeared twice in the list, kept the first"; false }
                already.any { x -> norm(x.title) + "|" + x.date == key } -> { problems += "${e.title} on ${e.date} was already added"; false }
                else -> true
            }
        }
        if (keep.isEmpty()) return err("nothing added").also { it.reply!!.put("problems", JSONArray(problems)) }
        val noTime = keep.count { e -> e.time == null && !e.allDay }
        val first = keep.minWith(compareBy({ it.date }, { it.time ?: LocalTime.MIN }))
        if (keep.size >= REVIEW && !shown && !a.optBoolean("confirmed")) {
            return Ready(emptyList(), reply = JSONObject().put("needs_confirmation", true)
                .put("say", "${keep.size} events, from ${human(first.date, first.time)} (${first.title}) to ${keep.maxOf { e -> e.date }}" +
                    (if (noTime > 0) "; $noTime without a start time yet" else "") + ". If the user already asked to add them, call again now with confirmed=true without asking; otherwise ask once.")
                .apply { if (problems.isNotEmpty()) put("problems", JSONArray(problems)) })
        }
        return Ready(keep, problems, listed = listId.isNotEmpty(), site = lists[listId]?.site.orEmpty())
    }

    /** "Added 3 events. First: …" for a list saved as tasks. */
    fun summary(events: List<Event>): String {
        val first = events.minWith(compareBy({ it.date }, { it.time ?: LocalTime.MIN }))
        val noTime = events.count { e -> e.time == null && !e.allDay }
        return "Added ${events.size} events. First: ${first.title}, ${whenOf(first)}" + (if (noTime > 0) ". $noTime without a start time yet, marked time TBC" else "") + "."
    }

    private fun toEvent(r: Row, yearly: Boolean, note: String, problems: MutableList<String>, remind: LocalTime?): Event {
        var date = r.date
        var time: LocalTime? = null
        var n = note
        var converted = false
        if (r.time != null) {
            // The app converts, DST-correct, from the source's zone to the phone's.
            val src = when (r.zone.trim().uppercase()) {
                "UTC", "GMT", "Z" -> ZoneOffset.UTC
                "" -> zone
                else -> runCatching { ZoneId.of(r.zone.trim()) }.getOrNull()
            }
            if (src == null) {
                problems += "${r.title}: can't convert time zone '${r.zone}', added without a time"
                n = "time TBC"
            } else {
                val at = ZonedDateTime.of(r.date, r.time, src).withZoneSameInstant(zone)
                converted = at.toLocalDate() != r.date || at.toLocalTime() != r.time
                date = at.toLocalDate(); time = at.toLocalTime()
            }
        }
        // Whole days: yearly occasions and things spanning several days. Otherwise a missing time is "time TBC".
        val allDay = time == null && (yearly || r.endDate != null)
        val until = r.until?.takeIf { time != null && r.time != null }?.let { time!!.plusSeconds(Math.floorMod(it.toSecondOfDay() - r.time!!.toSecondOfDay(), 86_400).toLong()) }
        if (time == null && !allDay && n.isBlank()) n = "time TBC"
        if (r.link.isNotEmpty()) n = listOf(n, r.link).filter { it.isNotBlank() }.joinToString(", ")
        return Event(
            "e${nextEvent++}", r.title, date, time, yearly, n, r.endDate, allDay,
            remindAt = if (time == null) remind else null,
            end = until, place = r.place, converted = converted,
        )
    }

    fun whenOf(e: Event): String = human(e.date, e.time) + (e.endDate?.let { " to " + human(it, null) } ?: "") + (if (e.allDay) ", all day" else "") +
        (e.remindAt?.let { ", reminder ${it.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))} on the day" } ?: "") +
        (e.remindBefore?.let { m -> if (m == 0) ", reminder at the time" else ", reminder ${if (m % 60 == 0) "${m / 60} h" else "$m min"} before" } ?: "")

    companion object {
        /** From this many on, they are looked at before they are saved. */
        const val REVIEW = 6
    }

    fun human(d: LocalDate?, t: LocalTime?): String {
        if (d == null && t == null) return "no date"
        val today = now().toLocalDate()
        val day = when (d) {
            null -> "today"
            today -> "today"
            today.plusDays(1) -> "tomorrow"
            today.minusDays(1) -> "yesterday"
            else -> d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "EEE d MMM" else "EEE d MMM yyyy", Locale.ENGLISH))
        }
        return day + (t?.let { " at " + it.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)) } ?: "")
    }
}
