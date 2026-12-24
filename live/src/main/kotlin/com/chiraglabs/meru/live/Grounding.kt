package com.chiraglabs.meru.live

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Keeps only dated lines whose date and time are actually written in the source.
 *
 * The cheap extractor once read a cinema page for 11 November and answered "15 December,
 * 10 PM" because it was told today's date. A model can't be trusted not to fill a gap, but
 * the app can check: the date (in any common spelling) and the time must appear in the text.
 */
object Grounding {
    data class Result(val answer: String, val dropped: List<String>)

    fun check(answer: String, source: String): Result {
        val text = normalise(source)
        val kept = mutableListOf<String>()
        val dropped = mutableListOf<String>()
        answer.lines().forEach { raw ->
            val line = raw.trim()
            val parts = line.split("|").map { it.trim() }
            val date = parts.getOrNull(0)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (date == null) { kept += raw; return@forEach }
            val time = parts.getOrNull(2)?.let { VoiceNames.clock(it) }
            val end = parts.getOrNull(3)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val dateOk = dateWritten(date, text) || (end != null && dateWritten(end, text) && rangeStart(date, text))
            val timeOk = time == null || timeWritten(time, text)
            if (dateOk && timeOk) kept += raw.split("|").filter { p ->
                val x = p.trim().lowercase(Locale.ENGLISH)
                // An end or a place the source doesn't show is left out, and the rest stays.
                when { x.startsWith("end ") -> VoiceNames.clock(x.substring(4))?.let { timeWritten(it, text) } == true; x.startsWith("at ") && p !== parts.getOrNull(1) -> placeWritten(x.substring(3), text); else -> true }
            }.joinToString("|").trimEnd()
            else dropped += parts.getOrNull(1).orEmpty().ifBlank { line } + (if (!dateOk) " (date not in source)" else " (time not in source)")
        }
        if (dropped.isNotEmpty()) kept += "MISSING: ${dropped.size} item(s) left out because the source doesn't show their date or time: ${dropped.take(3).joinToString("; ")}"
        return Result(kept.joinToString("\n"), dropped)
    }

    private fun normalise(s: String) = s.lowercase(Locale.ENGLISH)
        .replace(Regex("(\\d)(st|nd|rd|th)\\b"), "$1")
        .replace(Regex("[\\u00a0\\s]+"), " ")
        .replace('–', '-').replace('—', '-')

    private fun dateWritten(d: LocalDate, t: String): Boolean {
        val day = d.dayOfMonth
        val m3 = d.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH).lowercase().take(3)
        val mm = "%02d".format(d.monthValue)
        val dd = "%02d".format(day)
        val iso = d.toString()
        if (t.contains(iso) || t.contains(d.format(DateTimeFormatter.BASIC_ISO_DATE))) return true
        val patterns = listOf(
            "\\b0?$day $m3",                       // 15 dec, 15 december
            "\\b$m3[a-z]*\\.? 0?$day\\b",          // dec 15, december 15
            "\\b0?$day[/.-]0?${d.monthValue}[/.-]", // 15/12/, 15.12.
            "\\b$dd/$mm\\b", "\\b$dd\\.$mm\\b",
            "\\b${d.monthValue}/$day/",             // 12/15/ (US)
        )
        return patterns.any { Regex(it).containsMatchIn(t) }
    }

    private fun placeWritten(place: String, t: String): Boolean = place.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }.let { w -> w.isNotEmpty() && w.all { Regex("(?<![\\p{L}\\p{N}])${Regex.escape(it)}(?![\\p{L}\\p{N}])").containsMatchIn(t) } }

    /** "29-30 january" or "january 29-30": the first day of a range written once. */
    private fun rangeStart(d: LocalDate, t: String): Boolean {
        val m3 = d.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH).lowercase().take(3)
        val day = d.dayOfMonth
        return Regex("\\b0?$day ?(-|to|and|&) ?\\d{1,2} $m3").containsMatchIn(t) ||
            Regex("\\b$m3[a-z]*\\.? 0?$day ?(-|to|and|&) ?\\d{1,2}\\b").containsMatchIn(t)
    }

    private fun timeWritten(tm: LocalTime, t: String): Boolean {
        val h24 = tm.hour
        val m = "%02d".format(tm.minute)
        val h12 = if (h24 % 12 == 0) 12 else h24 % 12
        val ap = if (h24 < 12) "a" else "p"
        val forms = mutableListOf(
            "\\b0?$h24[:.h]$m\\b",                  // 22:00, 22.00, 22h00
            "\\b0?$h12[:.]$m ?${ap}\\.?m",          // 10:00 pm, 10.00 p.m.
        )
        if (tm.minute == 0) forms += "\\b$h12 ?${ap}\\.?m\\b" // 10 pm
        return forms.any { Regex(it).containsMatchIn(t) }
    }
}
