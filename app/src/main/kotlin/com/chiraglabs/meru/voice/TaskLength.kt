package com.chiraglabs.meru.voice

import com.chiraglabs.meru.live.SaidWords
import java.time.LocalDate
import java.time.LocalTime

/** How long a task takes, from the person's own words: "from 5 to 6", "for an hour". Nothing is made up. */
internal object TaskLength {
    /**
     * Minutes, or null when they didn't say. A start and an end in the last of [heard] are enough by
     * themselves. A length the voice [sent] counts only when they said it, or the end it gives.
     */
    fun of(sent: Int?, heard: List<String>, due: LocalTime?, today: LocalDate): Int? {
        val asked = sent?.takeIf { it in 1 until DAY }
        if (heard.all { it.isBlank() }) return asked
        due?.let { between(own(heard.last()), it, today) }?.let { return it }
        return asked?.takeIf { m -> heard.any { line ->
            val text = own(line)
            SpokenLength.named(text) && SpokenLength.holds(m.toDouble(), text) ||
                due != null && SaidWords(text, today).whole.let { r -> r.length && !AND_AT.containsMatchIn(text) && r.new.times.any { it.fits(due.plusMinutes(m.toLong())) } }
        } }
    }

    /** "Five to six", when it starts at [due]. Without am or pm, the end is the next such hour. */
    private fun between(text: String, due: LocalTime, today: LocalDate): Int? {
        if (!RANGE.containsMatchIn(text)) return null
        val start = due.hour * 60 + due.minute
        return SaidWords(text, today).readings.firstNotNullOfOrNull { r ->
            val (from, to) = r.new.times.takeIf { it.size == 2 } ?: return@firstNotNullOfOrNull null
            if (!from.fits(due)) return@firstNotNullOfOrNull null
            val round = if (to.pm == null) HALF else DAY
            val end = to.minute + if (to.pm == true) HALF else 0
            Math.floorMod(end - start, round).takeIf { it > 0 }
        }
    }

    /** Without the reminder and "in ten minutes", which are times but not lengths. "Remind me to" only asks for the task. */
    private fun own(text: String) = text.lowercase().replace('\u2019', '\'').replace(Regex("""(\d)\s*[-–]\s*(?=\d)"""), "$1 to ")
        // "Slides 5 to 6" is said for "from 5 to 6".
        .replace(BARE_RANGE, "from $1 to ").replace(Regex("""\bremind me to\b"""), " ").replace(NOT_LENGTH, " ")

    private const val HALF = 720
    private const val DAY = 1440
    private val RANGE = Regex("""\b(until|till)\b|(?<!quarter)(\d|o'?clock|[ap]\.?m\.?|noon|midnight|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty|fifty)\s+to\s+(\d|noon|midnight|half|quarter|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)""")
    private val BARE_RANGE = Regex("""(?<!\b(?:from|at|by|quarter|past|between) )\b(\d{1,2}(?:[:.]\d{2})?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve) to (?=\d|noon|midnight|half|quarter|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)""")
    /** "At five and at six" is two times, not an end. */
    private val AND_AT = Regex("""\band at\b""")
    private val NOT_LENGTH = Regex("""\bremind(er)?\b.*$|\b((an?|half an?|\w+) )?(\w+ )(minutes?|mins?|hours?) before\b|\bin (an?|half an?|\w+( \w+)?) (minutes?|mins?|hours?)\b""")
}
