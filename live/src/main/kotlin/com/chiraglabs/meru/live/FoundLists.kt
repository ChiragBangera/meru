package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** One dated result. No time means the source didn't give one; endDate when it spans several days. */
data class Row(val date: LocalDate, val title: String, val time: LocalTime?, val zone: String, val endDate: LocalDate? = null,
    val until: LocalTime? = null, val place: String = "", val link: String = "")
/** looked: a page was read after this list came back, so missing start times were looked for once. */
data class FoundList(val id: String, val what: String, val rows: List<Row>, val looked: Boolean = false,
    /** The one site they came from; empty when it was several. [sought]: found while looking for a calendar to follow. */
    val site: String = "", val sought: Boolean = false)

internal class FoundLists(private val now: () -> LocalDateTime, private val lock: Any, private val zone: ZoneId = ZoneId.systemDefault()) {
    val lists = linkedMapOf<String, FoundList>()
    private var nextList = 1

    /** Search and page results the extractor wrote as "date | title | time | zone" lines. */
    fun keepList(what: String, answer: String, fromPage: Boolean = false, site: String = "", sought: Boolean = false): JSONObject {
        val today = now().toLocalDate()
        val rows = mutableListOf<Row>()
        var past = 0
        var missing = ""
        answer.lines().map { it.trim() }.forEach { line ->
            if (line.startsWith("MISSING", true)) { missing = line.substringAfter(":").trim(); return@forEach }
            // After the first four, each part says what it is.
            val all = line.split("|").map { it.trim() }
            val extra = all.filterIndexed { i, p -> i > 1 && EXTRA.containsMatchIn(p) }
            val parts = all - extra.toSet()
            fun more(key: String) = extra.firstOrNull { it.startsWith("$key ", true) }?.substring(key.length + 1)?.trim().orEmpty()
            val date = parts.getOrNull(0)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return@forEach
            // "Bahrain Grand Prix Grand Prix" -> "Bahrain Grand Prix": sources and the extractor repeat words.
            val title = parts.getOrNull(1).orEmpty().replace(Regex("\\b((?:\\w+\\s+)*\\w+)\\s+\\1\\b"), "$1").plain()
            if (title.isEmpty() || VoiceNames.clock(title) != null) return@forEach
            val time = parts.getOrNull(2)?.let { VoiceNames.clock(it) }
            val end = if (time == null) parts.getOrNull(3)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.takeIf { it > date } else null
            if ((end ?: date) < today) { past++; return@forEach }
            rows += Row(date, title, time, if (time != null) parts.getOrNull(3).orEmpty() else "", end, more("end").takeIf { time != null }?.let { VoiceNames.clock(it) }, more("at").plain().take(120), more("link"))
        }
        val out = JSONObject()
        if (rows.isEmpty()) {
            out.put("answer", answer.take(1500))
            if (past > 0) out.put("warning", "every dated result was in the past (today is $today): search again for upcoming ones, with the month and year in the query")
            return out
        }
        val list = synchronized(lock) { FoundList("L${nextList++}", what, rows, fromPage, site, sought).also { lists[it.id] = it } }
        val noTime = rows.count { it.time == null }
        return out.put("list", list.id).put("rows", rows.size)
            .put("first", JSONArray(rows.take(3).map { line(it) }))
            .put("last", line(rows.last()))
            .put("without_time", noTime)
            .apply {
                if (past > 0) put("dropped_past", past)
                when {
                    missing.isNotBlank() -> put("missing", missing)
                    noTime > 0 -> put("missing", "start times for $noTime of ${rows.size}: read one of the sources that is most likely to have them")
                }
            }
    }

    /** A name or a place holds no address. */
    private fun String.plain() = replace(WebEvidence.ADDRESS, "").replace(Regex("\\s{2,}"), " ").trim()

    /** The time on this phone, when the source gives another place's. */
    private fun here(r: Row): String = runCatching {
        if (r.zone.isBlank()) return@runCatching ""
        val at = r.date.atTime(r.time).atZone(ZoneId.of(r.zone.trim())).withZoneSameInstant(zone)
        if (at.toLocalTime() == r.time && at.toLocalDate() == r.date) "" else " (here ${if (at.toLocalDate() == r.date) "" else "${at.toLocalDate()} "}${at.toLocalTime()})"
    }.getOrDefault("")

    private fun line(r: Row) = "${r.date} | ${r.title}" + when {
        r.time != null -> " | ${r.time} ${r.zone}" + here(r)
        r.endDate != null -> " | no time, to ${r.endDate}"
        else -> " | no time"
    } + (r.until?.let { " | end $it" } ?: "") + (if (r.place.isNotEmpty()) " | at ${r.place}" else "")

    /** A page was read: lists that came back before it have had their one look for missing times. */
    fun pageRead() = synchronized(lock) { lists.replaceAll { _, l -> l.copy(looked = true) } }

    fun sought(id: String) = synchronized(lock) { lists[id]?.let { lists[id] = it.copy(sought = true) } }

    fun pickRows(rows: List<Row>, pick: String): List<Row>? {
        val p = pick.trim().lowercase()
        if (p == "all") return rows
        Regex("(first|next)\\s+(\\d+)").matchEntire(p)?.let { return rows.take(it.groupValues[2].toInt()) }
        val nums = p.split(Regex("[,\\s]+")).filter { it.isNotBlank() }.map { it.toIntOrNull() ?: return null }
        return nums.mapNotNull { rows.getOrNull(it - 1) }.takeIf { it.isNotEmpty() }
    }

    private companion object { val EXTRA = Regex("^(end|at|link) ", RegexOption.IGNORE_CASE) }
}
