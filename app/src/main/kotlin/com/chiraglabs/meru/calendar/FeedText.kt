package com.chiraglabs.meru.calendar

import com.chiraglabs.meru.live.FeedLink
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** One event in a calendar file. All-day ones are at midnight UTC, like Android's. [timeKnown]: false when only its date can be told. */
data class FeedEvent(val title: String, val begin: Long, val end: Long, val allDay: Boolean, val timeKnown: Boolean = true)

/**
 * What a calendar file holds. [first] and [last] are the days of what is coming, or of what is over when nothing is.
 * [next] are the three soonest. [endless]: something in it repeats for good, so [coming] counts one year.
 * [unsure]: some of it couldn't be read, so "nothing" can't be said.
 */
data class Feed(
    val name: String?, val coming: Int, val past: Int, val first: LocalDate?, val last: LocalDate?, val next: List<FeedEvent>,
    val endless: Boolean = false, val unsure: Boolean = false,
)

/** A date or a moment as calendar files write them. */
internal data class FeedStamp(val local: LocalDateTime, val zone: ZoneId?, val dateOnly: Boolean, val known: Boolean = true) {
    fun millis(at: LocalDateTime = local): Long = at.atZone(if (dateOnly || !known) ZoneOffset.UTC else zone ?: ZoneOffset.UTC).toInstant().toEpochMilli()

    companion object {
        private val DAY = DateTimeFormatter.ofPattern("uuuuMMdd").withResolverStyle(java.time.format.ResolverStyle.STRICT)
        private val MOMENT = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss")
        fun day(s: String): LocalDate = LocalDate.parse(s, DAY)
        fun moment(s: String): LocalDateTime = LocalDateTime.parse(if (s.length == 13) s + "00" else s, MOMENT).also { day(s.take(8)) }
    }
}

/**
 * Reads a calendar file (iCalendar) for the look before adding it. Only that look depends on this:
 * the events shown later come from Google. Text in it is only ever shown, never followed.
 */
object FeedText {
    private const val YEAR = 366L
    /** Repeats worked out for one file. A real one needs far fewer. */
    private const val MOST = 1_000_000
    private val PARTS = Regex(""";(?=(?:[^"]*"[^"]*")*[^"]*$)""")
    private val ESCAPED = Regex("""\\(.)""")
    private val SPACES = Regex("""\s+""")
    private val TRICKS = Regex("""[\p{Cc}\p{Cf}&&[^\u200C\u200D]]""")

    private class Line(val name: String, val params: Map<String, String>, val value: String)
    private class Event(val lines: List<Line>) {
        fun one(name: String) = lines.firstOrNull { it.name == name }
        fun all(name: String) = lines.filter { it.name == name }
    }

    private fun start(text: String) = text.trimStart('\uFEFF', ' ', '\r', '\n', '\t')
    fun isCalendar(text: String) = start(text).startsWith("BEGIN:VCALENDAR", ignoreCase = true)

    /** Null when it isn't a calendar. [known] gives the usual name of another system's time zone. */
    fun read(text: String, now: Long, zone: ZoneId, known: (String) -> String? = { null }): Feed? {
        if (!isCalendar(text)) return null
        val body = start(text)
        val head = ArrayList<Line>()
        val events = ArrayList<Event>()
        val zones = HashMap<String, MutableList<Line>>()
        val inside = ArrayDeque<String>()
        var event: ArrayList<Line>? = null
        var zoneLines: ArrayList<Line>? = null
        for (raw in unfold(body)) {
            val line = parse(raw) ?: continue
            when (line.name) {
                "BEGIN" -> {
                    inside.addLast(line.value.trim().uppercase())
                    if (inside.last() == "VEVENT") event = ArrayList()
                    if (inside.last() == "VTIMEZONE") zoneLines = ArrayList()
                    if (inside.last() == "STANDARD" || inside.last() == "DAYLIGHT") zoneLines?.add(line)
                }
                "END" -> {
                    val what = line.value.trim().uppercase()
                    if (what == "VEVENT") { event?.let { events += Event(it) }; event = null }
                    if (what == "VTIMEZONE") { zoneLines?.let { z -> z.firstOrNull { it.name == "TZID" }?.let { zones[it.value.trim()] = z } }; zoneLines = null }
                    if (inside.lastOrNull() == what) inside.removeLast()
                }
                // An alarm inside an event has a description of its own.
                else -> when (inside.lastOrNull()) { "VEVENT" -> event?.add(line); "VCALENDAR" -> head += line; else -> zoneLines?.add(line) }
            }
        }
        val name = (head.firstOrNull { it.name == "X-WR-CALNAME" } ?: head.firstOrNull { it.name == "NAME" })?.value?.let { FeedLink.safeName(clean(it, 60)) }?.ifBlank { null }
        val times = Times(zone, zones, known)
        times.floating = head.firstOrNull { it.name == "X-WR-TIMEZONE" }?.value?.let { times.of(it.trim()) } ?: zone
        return Count(name, events, times, now, zone).feed()
    }

    private class Times(private val phone: ZoneId, private val told: Map<String, List<Line>>, private val known: (String) -> String?) {
        var floating: ZoneId = phone
        private val found = HashMap<String, ZoneId?>()

        fun of(id: String): ZoneId? = found.getOrPut(id) {
            val told = told[id].orEmpty()
            val names = listOfNotNull(id, known(id), told.firstOrNull { it.name == "X-LIC-LOCATION" }?.value?.trim(), id.split('/').takeLast(3).joinToString("/"), id.split('/').takeLast(2).joinToString("/"))
            names.firstNotNullOfOrNull { n -> runCatching { ZoneId.of(n) }.getOrNull() }
                // One that never changes its clocks can be told by its distance alone.
                ?: told.filter { it.name == "TZOFFSETTO" }.map { it.value.trim() }.distinct().singleOrNull()?.let { runCatching { ZoneOffset.of(it) }.getOrNull() }
        }

        fun stamp(line: Line, value: String = line.value): FeedStamp? = runCatching {
            val v = value.trim().uppercase()
            if (v.length == 8) return@runCatching FeedStamp(FeedStamp.day(v).atStartOfDay(), null, dateOnly = true)
            val at = FeedStamp.moment(v.removeSuffix("Z"))
            val id = line.params["TZID"]
            when {
                v.endsWith("Z") -> FeedStamp(at, ZoneOffset.UTC, false)
                id == null -> FeedStamp(at, floating, false)
                else -> of(id).let { z -> if (z == null) FeedStamp(at.toLocalDate().atStartOfDay(), null, dateOnly = false, known = false) else FeedStamp(at, z, false) }
            }
        }.getOrNull()?.takeIf { it.local.year in 1900..FeedRepeats.LAST_YEAR }
    }

    /** Works through the events once and keeps only what is shown. */
    private class Count(private val name: String?, private val events: List<Event>, private val times: Times, private val now: Long, private val zone: ZoneId) {
        private val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        private val horizon = now + YEAR * 86_400_000L
        private var coming = 0
        private var past = 0
        private var ahead: Pair<LocalDate, LocalDate>? = null
        private var behind: Pair<LocalDate, LocalDate>? = null
        private val next = ArrayList<FeedEvent>()
        private var endless = false
        private var unsure = false
        private var steps = 0

        fun feed(): Feed {
            // Days of a repeating event that were moved or taken out are told in events of their own.
            val changed = HashMap<String, HashSet<Long>>()
            for (e in events) e.one("RECURRENCE-ID")?.let { times.stamp(it) }?.let { changed.getOrPut(e.one("UID")?.value.orEmpty()) { HashSet() } += it.millis() }
            for (e in events) if (!e.one("STATUS")?.value.orEmpty().trim().equals("CANCELLED", true)) runCatching { add(e, changed[e.one("UID")?.value.orEmpty()].orEmpty()) }.onFailure { unsure = true }
            val days = if (coming > 0) ahead else behind
            return Feed(name, coming, past, days?.first, days?.second, next.toList(), endless, unsure)
        }

        private fun step() = (++steps < MOST).also { if (!it) unsure = true }

        private fun add(e: Event, changed: Set<Long>) {
            val line = e.one("DTSTART") ?: return
            val start = times.stamp(line) ?: return
            val length = length(e, start)
            val title = clean(e.one("SUMMARY")?.value.orEmpty(), 80).ifBlank { "(No title)" }
            val moved = e.one("RECURRENCE-ID") != null
            val out = if (moved) emptySet() else e.all("EXDATE").flatMap { l -> l.value.split(',').mapNotNull { times.stamp(l, it)?.millis() } }.toHashSet() + changed
            fun put(at: LocalDateTime, from: FeedStamp = start) { val begin = from.millis(at); if (begin !in out) one(title, begin, begin + length, from) }
            val rule = if (moved) null else e.one("RRULE")?.value
            if (rule == null) put(start.local) else {
                val repeats = FeedRepeats.of(rule)
                if (repeats == null) { unsure = true; put(start.local) } else {
                    if (repeats.endless) endless = true
                    val utc = { at: LocalDateTime -> LocalDateTime.ofInstant(Instant.ofEpochMilli(start.millis(at)), ZoneOffset.UTC) }
                    for (at in repeats.starts(start.local, utc, ::step)) { if (repeats.endless && start.millis(at) >= horizon) break; if (!step()) break; put(at) }
                }
            }
            if (!moved) for (l in e.all("RDATE")) for (v in l.value.split(',')) times.stamp(l, v.substringBefore('/'))?.let { put(it.local, it) }
        }

        private fun length(e: Event, start: FeedStamp): Long {
            val usual = if (start.dateOnly) DAY else 0L
            val end = e.one("DTEND")?.let { times.stamp(it) }
            if (end != null) return if (end.known && start.known) (end.millis() - start.millis()).takeIf { it >= 0 && (it > 0 || !start.dateOnly) } ?: usual else usual
            val d = e.one("DURATION")?.value?.trim()?.uppercase() ?: return usual
            return runCatching { if (d.endsWith("W")) Duration.ofDays(7L * d.filter { it.isDigit() }.toLong()) else Duration.parse(d) }.getOrNull()?.toMillis()?.takeIf { it >= 0 } ?: usual
        }

        private fun one(title: String, begin: Long, end: Long, start: FeedStamp) {
            val days = start.dateOnly || !start.known
            val at = if (days) ZoneOffset.UTC else zone
            val first = Instant.ofEpochMilli(begin).atZone(at).toLocalDate()
            val last = Instant.ofEpochMilli(maxOf(begin, end - 1)).atZone(at).toLocalDate()
            fun wider(old: Pair<LocalDate, LocalDate>?) = if (old == null) first to last else minOf(old.first, first) to maxOf(old.second, last)
            if (if (days) last >= today else maxOf(end, begin + 1) > now) {
                coming++
                ahead = wider(ahead)
                val event = FeedEvent(title, begin, end, start.dateOnly, start.known)
                if (next.size < 3 || begin < next.last().begin) { next += event; next.sortBy { it.begin }; if (next.size > 3) next.removeAt(3) }
            } else { past++; behind = wider(behind) }
        }
    }

    private const val DAY = 86_400_000L

    /** A line goes on below when the next one starts with a space. */
    private fun unfold(text: String): Sequence<String> = sequence {
        val whole = StringBuilder()
        for (line in text.lineSequence()) {
            if (line.startsWith(' ') || line.startsWith('\t')) whole.append(line, 1, line.length) else { if (whole.isNotEmpty()) yield(whole.toString()); whole.setLength(0); whole.append(line) }
        }
        if (whole.isNotEmpty()) yield(whole.toString())
    }

    private fun parse(line: String): Line? {
        var quoted = false
        val colon = line.indices.firstOrNull { i -> if (line[i] == '"') quoted = !quoted; line[i] == ':' && !quoted } ?: return null
        val parts = PARTS.split(line.substring(0, colon))
        val params = parts.drop(1).filter { '=' in it }.associate { it.substringBefore('=').trim().uppercase() to it.substringAfter('=').trim().trim('"') }
        return Line(parts[0].trim().uppercase(), params, line.substring(colon + 1))
    }

    private fun clean(text: String, most: Int): String {
        val plain = ESCAPED.replace(text) { m -> if (m.groupValues[1].lowercase() == "n") " " else m.groupValues[1] }
        val shown = TRICKS.replace(plain) { if (it.value[0].isWhitespace()) " " else "" }.replace(SPACES, " ").trim()
        return if (shown.length <= most) shown else shown.take(most).dropLastWhile { it.isHighSurrogate() }.trimEnd() + "…"
    }
}
