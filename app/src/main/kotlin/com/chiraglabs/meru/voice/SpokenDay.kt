package com.chiraglabs.meru.voice

import com.chiraglabs.meru.live.SentDay
import java.time.LocalDate
import java.time.LocalTime

/**
 * The day a habit or a meal goes on. The voice understands the sentence and sends the day; here it is
 * only held against their words. Voice saves on today or yesterday, and when the two don't agree on nothing.
 */
internal object SpokenDay {
    /** [error]: what to send or ask instead. Nothing is saved then. */
    class Day(val date: LocalDate, val error: String? = null)

    /** [said]: their sentences, the current one last. Waking up after "last night" is this morning. */
    fun of(sent: String, said: List<String>, today: LocalDate, waking: Boolean = false): Day {
        val yesterday = today.minusDays(1)
        if (sent.isBlank()) {
            val now = said.lastOrNull().orEmpty().let { if (waking) it.replace(NIGHT, " ") else it }
            return if (ANOTHER.findAll(now).none { !it.value.equals(today.dayOfWeek.name, true) }) Day(today)
            else Day(today, "they named another day. Nothing was saved. Send date: $yesterday if it was yesterday, $today if this part is about today")
        }
        val day = SentDay.of(sent) ?: return Day(today, "date must be YYYY-MM-DD")
        return Day(day, when {
            day == today -> null
            day > today -> "$day hasn't come yet. Nothing was saved"
            day < yesterday -> "only today and yesterday can be logged by voice. Nothing was saved. Tell them to add that day in Meru"
            // The current sentence decides when it names a day. An answer may be about one named before it.
            (said.takeLast(1).takeIf { ANOTHER.containsMatchIn(it.firstOrNull().orEmpty()) } ?: said).any { names(it, day) } -> null
            else -> "they didn't say it was yesterday. Nothing was saved. Leave date out for today, or ask"
        })
    }

    /** Whether [said] calls [day] yesterday, last night or by its name. */
    private fun names(said: String, day: LocalDate) =
        ANOTHER.findAll(said).any { it.value.startsWith("yesterday", true) || NIGHT.matches(it.value) || it.value.endsWith(day.dayOfWeek.name, true) }

    /** "Last night" at one is after midnight, so today; at nine it is 21:00. Null: [at] on [day] can be that night. */
    fun notThatNight(said: String, day: LocalDate, at: LocalTime, today: LocalDate): String? =
        if (day == today || at.hour >= 12 || !NIGHT.containsMatchIn(said) || ANOTHER.findAll(said).any { !NIGHT.matches(it.value) }) null
        else "$at on $day is the morning before last night. Nothing was saved. After midnight is $today; for the evening send at in 24 hours"

    /** "No, I had it today": an answer that names today itself. */
    fun saysToday(said: String) = TODAY.containsMatchIn(said)

    /** Whether they name the day themselves. "Tonight" and "last night" don't settle which side of midnight it was. */
    fun isNamed(said: String) = THIS_DAY.containsMatchIn(said) || ANOTHER.findAll(said).any { !NIGHT.matches(it.value) }

    /** Whether they say it was today. */
    fun namesToday(said: String) = THIS_DAY.containsMatchIn(said)

    /** The words without the day, which name nothing. */
    fun without(text: String) = text.replace(ANOTHER, " ")

    private val NIGHT = Regex("""\b(last|yesterday) (night|evening)\b""", RegexOption.IGNORE_CASE)
    private val TODAY = Regex("""\b(today|this (morning|afternoon|evening)|tonight|just now)\b""", RegexOption.IGNORE_CASE)
    private val THIS_DAY = Regex("""\b(today|this (morning|afternoon))\b""", RegexOption.IGNORE_CASE)
    private const val WEEKDAY = "(mon|tues|wednes|thurs|fri|satur|sun)day"
    private val ANOTHER = Regex("""\b(day|night|evening) before (yesterday|last)\b|\byesterday( (morning|afternoon|evening|night))?\b|\blast (night|evening|week|weekend|month|$WEEKDAY)\b|\b(days?|nights?|weeks?|months?) ago\b|\b$WEEKDAY\b""", RegexOption.IGNORE_CASE)
}
