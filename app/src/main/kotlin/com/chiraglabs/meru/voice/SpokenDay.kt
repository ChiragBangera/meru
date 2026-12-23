package com.chiraglabs.meru.voice

import java.time.LocalTime

/**
 * Which day someone's own words put a thing on. Voice saves on today or yesterday only: an older
 * day is refused, and words that don't settle it are asked about, never guessed.
 */
internal object SpokenDay {
    enum class Day { TODAY, YESTERDAY, LAST_NIGHT, OLDER, UNCLEAR }

    /**
     * The day [text] says for the thing that [names] finds in one of its parts, or null when it says none.
     * [said] is the voice's own pick of the words; it settles two days in one sentence, but only as
     * a piece of [text].
     */
    fun of(text: String, said: String = "", names: (String) -> Boolean = { false }): Day? {
        val parts = clauses(text)
        val days = parts.map(::read)
        val all = days.filterNotNull().distinct()
        val day = all.singleOrNull()
        if (all.isEmpty() || day == Day.TODAY || parts.size == 1) return day
        val piece = clauses(said).mapNotNull(::read).distinct().singleOrNull()?.takeIf { plain(said) in plain(text) }
        if (day == null) return piece ?: Day.UNCLEAR
        val i = parts.indexOfFirst(names)
        if (i < 0 || days[i] != null) return day
        // "Yesterday I ran and read": said first, it is about all of it.
        if ((0 until i).any { days[it] != null && LEADS.containsMatchIn(parts[it]) }) return day
        // "Breakfast at nine and lunch at one, yesterday": nothing new was said on the way to the day.
        val tail = (i + 1 until parts.size).firstOrNull { days[it] != null } ?: return Day.UNCLEAR
        return if (parts.subList(i + 1, tail + 1).all { it.replace(TIMES, " ").isBlank() }) day else Day.UNCLEAR
    }

    /** "Last night" at [t]: that evening, or the small hours after it. How many days back, and the time meant. */
    fun lastNight(t: LocalTime, text: String): Pair<Long, LocalTime> = when {
        t.hour == 12 -> 0L to t.minusHours(12)
        t.hour < 5 || t.hour < 12 && MORNING.containsMatchIn(text.lowercase()) -> 0L to t
        t.hour < 12 -> 1L to t.plusHours(12)
        else -> 1L to t
    }

    /** The words without the day, which name nothing. */
    fun without(text: String) = text.replace(DAY_WORDS, " ")

    private fun clauses(text: String) = text.lowercase().replace('\u2019', '\'').split(CLAUSE).filter { it.isNotBlank() }
    private fun plain(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString(" ")

    private fun read(part: String): Day? {
        val t = part.replace(COMPARED, " ").let { if (EATEN_LATER.containsMatchIn(it)) it.replace(OF_THAT_DAY, " ") else it }
        return when {
            OLD.containsMatchIn(t) -> Day.OLDER
            NIGHT.containsMatchIn(t) -> Day.LAST_NIGHT
            YESTERDAY.containsMatchIn(t) -> Day.YESTERDAY
            NOW.containsMatchIn(t) -> Day.TODAY
            else -> null
        }
    }

    private val CLAUSE = Regex("""\s*(?:,|;|\.(?!\d)|\bbut\b|\band\b|\bthough\b)\s*""")
    private val NIGHT = Regex("""\b(last|yesterday) (night|evening)\b""")
    private val YESTERDAY = Regex("""\byesterday\b""")
    private val NOW = Regex("""\b(today|tonight|this (morning|afternoon|evening)|just now)\b""")
    private val OLD = Regex("""\b(day|night|evening) before (yesterday|last)\b|\b(days?|nights?|weeks?|months?) ago\b|\blast (week|weekend|month|year|(mon|tues|wednes|thurs|fri|satur|sun)day)\b""")
    /** "More than yesterday", "since last week": a day to compare with, not the day it was done. */
    private val COMPARED = Regex("""\b(than|as|like|since|until|till|unlike) (i did |it was |we did )?(the day before )?(yesterday|last \w+)\b""")
    /** "Yesterday's leftovers", "the rice from last night for lunch": made then, eaten now. */
    private val EATEN_LATER = Regex("""\bleft ?overs?\b|\bfor (breakfast|lunch|dinner|a snack)\b""")
    private val OF_THAT_DAY = Regex("""\b(yesterday|last (night|evening))'s\b|\bfrom (yesterday|last (night|evening))\b""")
    private val LEADS = Regex("""^((so|well|okay|ok|yes|yeah|and|oh) )*(yesterday|last (night|evening))\b""")
    private val DAY_WORDS = Regex("""\b(the )?day before yesterday\b|\byesterday( (morning|afternoon|evening|night))?('s)?|\blast (night|evening)('s)?|\bfrom (?=yesterday|last night)""", RegexOption.IGNORE_CASE)
    private val MORNING = Regex("""\ba\.?\s?m\b|\d\s?am\b|\bin the morning\b""")
    /** Amounts, times and meals: more about the same thing, not something new. */
    private val TIMES = Regex("""\b(yesterday|last|morning|afternoon|evening|night|breakfast|lunch|dinner|snack|at|around|about|on|for|a|an|the|half|quarter|past|to|hours?|hrs?|minutes?|mins?|[ap]\.?m\.?|o'?clock|both|all|of|them|it|was|""" +
        """one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty|fifty|\d+(:\d+)?([ap]m)?)\b|[^\p{L}\p{N}]""")
}
