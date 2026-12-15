package com.chiraglabs.meru.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Natural-language due dates for quick add: "Call mom tomorrow 6pm",
 * "Submit report fri", "Gym at 7:30". Pure and unit-tested
 * (QuickAddParserTest).
 *
 * Deliberately conservative: only a phrase at the END of the title is read,
 * so a title like "Read Tomorrow and Tomorrow" keeps its words unless the
 * user really ended with a date. The editor shows what was understood and
 * one tap keeps the words literal instead.
 */
object QuickAddParser {

    data class Result(
        /** Title with the date phrase removed. */
        val title: String,
        val dueAt: Long,
        /** The words that were read as a date, e.g. "tomorrow 6pm". */
        val phrase: String,
    )

    /** Time used for a date without a time — the same default the editor's date chips use. */
    val DEFAULT_TIME: LocalTime = LocalTime.of(18, 0)

    private val weekdays: Map<String, DayOfWeek> = buildMap {
        DayOfWeek.entries.forEach { d ->
            val full = d.name.lowercase()
            put(full, d)
            put(full.take(3), d)
        }
        put("tues", DayOfWeek.TUESDAY)
        put("weds", DayOfWeek.WEDNESDAY)
        put("thur", DayOfWeek.THURSDAY)
        put("thurs", DayOfWeek.THURSDAY)
    }

    private val timeRegex = Regex("""^(\d{1,2})(?::(\d{2}))?\s*(am|pm)?$""")

    fun parse(
        input: String,
        now: LocalDateTime = LocalDateTime.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Result? {
        val words = input.trim().split(Regex("\\s+"))
        if (words.size < 2) return null // never turn a bare "tomorrow" into an empty title

        // Try the longest trailing phrase first (up to 4 words: "next fri at 6pm").
        for (take in minOf(4, words.size - 1) downTo 1) {
            val tail = words.takeLast(take)
            val parsed = parsePhrase(tail.map { it.lowercase().trimEnd(',', '.') }, now) ?: continue
            val title = words.dropLast(take).joinToString(" ")
                .trimEnd(',', '-', '–', ' ')
                .removeSuffix(" on").removeSuffix(" at").removeSuffix(" by")
                .trim()
            if (title.isEmpty()) continue
            return Result(
                title = title,
                dueAt = parsed.atZone(zone).toInstant().toEpochMilli(),
                phrase = tail.joinToString(" "),
            )
        }
        return null
    }

    private fun parsePhrase(tokens: List<String>, now: LocalDateTime): LocalDateTime? {
        var i = 0
        var date: LocalDate? = null
        var time: LocalTime? = null
        val today = now.toLocalDate()

        fun parseDateAt(): Boolean {
            val t = tokens.getOrNull(i) ?: return false
            when (t) {
                "today" -> { date = today; i++; return true }
                "tonight" -> { date = today; if (time == null) time = LocalTime.of(20, 0); i++; return true }
                "tomorrow", "tmrw", "tmr", "tom" -> { date = today.plusDays(1); i++; return true }
                "next", "this", "on" -> {
                    val next = tokens.getOrNull(i + 1) ?: return false
                    if (t == "next" && next == "week") {
                        date = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)); i += 2; return true
                    }
                    val dow = weekdays[next] ?: return false
                    date = if (t == "next") {
                        // "next fri" = the Friday of next week when said early in the week.
                        val upcoming = today.with(TemporalAdjusters.next(dow))
                        if (upcoming.isBefore(today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)))) upcoming.plusWeeks(1) else upcoming
                    } else {
                        today.with(TemporalAdjusters.nextOrSame(dow))
                    }
                    i += 2
                    return true
                }
                else -> {
                    val dow = weekdays[t] ?: return false
                    // A bare weekday means the coming one; today's name means today.
                    date = today.with(TemporalAdjusters.nextOrSame(dow)); i++; return true
                }
            }
        }

        fun parseTimeAt(): Boolean {
            var j = i
            if (tokens.getOrNull(j) == "at") j++
            val t = tokens.getOrNull(j) ?: return false
            val parsed = when (t) {
                "noon" -> LocalTime.NOON
                "midnight" -> LocalTime.of(23, 59)
                else -> {
                    // "6 pm" arrives as two tokens.
                    val joined = if (tokens.getOrNull(j + 1) == "am" || tokens.getOrNull(j + 1) == "pm") {
                        "$t${tokens[j + 1]}".also { j++ }
                    } else t
                    parseClock(joined, requireMarker = tokens.getOrNull(i) != "at") ?: return false
                }
            }
            time = parsed
            i = j + 1
            return true
        }

        // Accept: date, time, date+time, time+date.
        val dateFirst = parseDateAt()
        val gotTime = parseTimeAt()
        if (!dateFirst && gotTime) parseDateAt()
        if (i != tokens.size) return null
        if (date == null && time == null) return null

        val resolvedTime = time ?: DEFAULT_TIME
        val resolvedDate = date ?: run {
            // Time only: today, or tomorrow if that time has already passed.
            if (resolvedTime.isAfter(now.toLocalTime())) today else today.plusDays(1)
        }
        return resolvedDate.atTime(resolvedTime)
    }

    /**
     * "6pm", "6:30pm", "18:30", "7am". A bare number ("6") only counts after
     * "at" — otherwise "Buy 6" would become a 6 o'clock task.
     */
    internal fun parseClock(token: String, requireMarker: Boolean): LocalTime? {
        val m = timeRegex.matchEntire(token) ?: return null
        var hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].ifEmpty { "0" }.toInt()
        val marker = m.groupValues[3]
        val hasColon = m.groupValues[2].isNotEmpty()
        if (requireMarker && marker.isEmpty() && !hasColon) return null
        if (minute > 59) return null
        when (marker) {
            "am" -> { if (hour !in 1..12) return null; if (hour == 12) hour = 0 }
            "pm" -> { if (hour !in 1..12) return null; if (hour != 12) hour += 12 }
            else -> {
                if (hour > 23) return null
                // "at 7" with no am/pm: read as the next sensible daytime hour.
                if (!hasColon && hour in 1..7) hour += 12
            }
        }
        return LocalTime.of(hour, minute)
    }
}

/**
 * The New habit sheet's typed line, read the way a person says it:
 * "Meditate 20 min after coffee", "Run 3 times a week at 6 am",
 * "Read 20 pages before bed", "Journal after Meditate". Whatever isn't an
 * amount, a time or how often is the name. Pure and unit-tested.
 */
object HabitLineParser {

    data class Anchor(
        /** Set for a moment ("after coffee"). */
        val momentId: Long? = null,
        /** Set for another habit ("after Meditate"). */
        val habitId: Long? = null,
        val label: String,
        val before: Boolean = false,
    )

    data class Result(
        val name: String,
        val tracking: TrackingMode? = null,
        val target: Int? = null,
        val unit: String? = null,
        val anchor: Anchor? = null,
        val clockMinute: Int? = null,
        val frequency: FrequencyMode? = null,
        val weekdays: String? = null,
        val timesPerWeek: Int? = null,
        /** What was understood, in the user's words: "20 min", "after coffee". */
        val heard: List<String> = emptyList(),
    )

    /** Everyday words for the default moments, matched by the moment's name. */
    private val momentWords = mapOf(
        "i wake up" to "waking up", "wake up" to "waking up", "waking up" to "waking up", "waking" to "waking up",
        "bed" to "bedtime", "bedtime" to "bedtime",
        "work" to "work ends", "work ends" to "work ends",
        "the shower" to "shower",
    )

    fun parse(line: String, moments: List<MomentEntity>, habits: List<Pair<Long, String>> = emptyList()): Result {
        var s = " " + line.trim() + " "
        val heard = mutableListOf<String>()
        var anchor: Anchor? = null
        var clock: Int? = null

        fun cut(m: MatchResult) { s = s.replaceRange(m.range, " ") }

        // after / before + a moment or a habit, longest names first.
        val names = buildList {
            moments.forEach { add(it.name.lowercase() to Anchor(momentId = it.id, label = it.name)) }
            momentWords.forEach { (word, target) ->
                moments.firstOrNull { it.name.lowercase() == target }?.let { add(word to Anchor(momentId = it.id, label = it.name)) }
            }
            habits.forEach { (id, title) -> if (title.isNotBlank()) add(title.lowercase() to Anchor(habitId = id, label = title)) }
        }.sortedByDescending { it.first.length }
        for ((word, a) in names) {
            val m = Regex("""\s(after|before)\s+${Regex.escape(word)}(?=\s)""", RegexOption.IGNORE_CASE).find(s) ?: continue
            val before = m.groupValues[1].equals("before", true)
            anchor = a.copy(before = before)
            heard += m.groupValues[1].lowercase() + " " + if (a.habitId != null) a.label else a.label.lowercase()
            cut(m)
            break
        }
        if (anchor == null) {
            Regex("""\s(?:at\s+)?(\d{1,2})(?::(\d{2}))?\s*(am|pm)(?=\s)""", RegexOption.IGNORE_CASE).find(s)?.let { m ->
                val h = m.groupValues[1].toInt()
                val mm = m.groupValues[2].toIntOrNull() ?: 0
                if (h in 1..12 && mm in 0..59) {
                    clock = (h % 12 + if (m.groupValues[3].equals("pm", true)) 12 else 0) * 60 + mm
                    heard += m.value.trim().replace(Regex("^at\\s+", RegexOption.IGNORE_CASE), "").lowercase()
                    cut(m)
                }
            } ?: Regex("""\sat\s+(\d{1,2}):(\d{2})(?=\s)""", RegexOption.IGNORE_CASE).find(s)?.let { m ->
                val h = m.groupValues[1].toInt()
                val mm = m.groupValues[2].toInt()
                if (h in 0..23 && mm in 0..59) {
                    clock = h * 60 + mm
                    heard += m.value.trim().removePrefix("at ").removePrefix("At ")
                    cut(m)
                }
            }
        }

        var frequency: FrequencyMode? = null
        var weekdays: String? = null
        var perWeek: Int? = null
        Regex("""\s(\d)\s*(?:x|times)\s*(?:a|per)\s*week(?=\s)""", RegexOption.IGNORE_CASE).find(s)?.let { m ->
            perWeek = m.groupValues[1].toInt().coerceIn(1, 7)
            frequency = FrequencyMode.WEEKLY
            heard += "$perWeek times a week"
            cut(m)
        } ?: Regex("""\s(?:on\s+)?(weekdays|weekends)(?=\s)""", RegexOption.IGNORE_CASE).find(s)?.let { m ->
            val weekend = m.groupValues[1].equals("weekends", true)
            frequency = FrequencyMode.WEEKDAYS
            weekdays = if (weekend) "6,7" else "1,2,3,4,5"
            heard += m.groupValues[1].lowercase()
            cut(m)
        } ?: Regex("""\s(every\s+day|daily)(?=\s)""", RegexOption.IGNORE_CASE).find(s)?.let { m ->
            frequency = FrequencyMode.DAILY
            cut(m)
        }

        var tracking: TrackingMode? = null
        var target: Int? = null
        var unit: String? = null
        Regex("""\s(\d{1,3})\s*(min|mins|minutes|minute|m)(?=\s)""", RegexOption.IGNORE_CASE).find(s)?.let { m ->
            tracking = TrackingMode.MINUTES; target = m.groupValues[1].toInt(); heard += "$target min"; cut(m)
        } ?: Regex("""\s(\d{1,2})\s*(h|hr|hrs|hour|hours)(?=\s)""", RegexOption.IGNORE_CASE).find(s)?.let { m ->
            tracking = TrackingMode.MINUTES; target = m.groupValues[1].toInt() * 60; heard += "${m.groupValues[1]} h"; cut(m)
        } ?: Regex("""\s(\d{1,4})\s+([a-z]+)(\s+of)?(?=\s)""", RegexOption.IGNORE_CASE).find(s)?.let { m ->
            tracking = TrackingMode.COUNT; target = m.groupValues[1].toInt(); unit = m.groupValues[2].lowercase()
            heard += "$target $unit"; cut(m)
        }

        val name = s.replace(Regex("\\s+"), " ").trim().replaceFirstChar { it.uppercase() }
        return Result(name, tracking, target, unit, anchor, clock, frequency, weekdays, perWeek, heard)
    }
}
