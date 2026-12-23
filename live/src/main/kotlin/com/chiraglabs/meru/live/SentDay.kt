package com.chiraglabs.meru.live

import java.time.LocalDate
import java.time.LocalTime

/** A day as the model sends it: "2026-12-24", and often "2026-12-24T06:00:00Z" when they named a part of the day. */
object SentDay {
    private val DAY = Regex("""(\d{4}-\d{2}-\d{2})(?:[T ](\d{2}:\d{2})\S*)?""")

    fun of(raw: String): LocalDate? = DAY.matchEntire(raw.trim())?.let { m -> runCatching { LocalDate.parse(m.groupValues[1]) }.getOrNull() }

    /** The minute of the day it was sent with. Its Z is the person's own time. */
    fun minute(raw: String): Int? = DAY.matchEntire(raw.trim())?.groupValues?.get(2)?.ifEmpty { null }?.let { runCatching { LocalTime.parse(it) }.getOrNull() }?.let { it.hour * 60 + it.minute }

    /** The last day of a stretch that starts on [first]. Up to midnight doesn't count the day that begins then. */
    fun last(raw: String, first: LocalDate): LocalDate? = of(raw)?.let { d ->
        if (d > first && DAY.matchEntire(raw.trim())?.groupValues?.get(2) == "00:00") d.minusDays(1) else d
    }
}
