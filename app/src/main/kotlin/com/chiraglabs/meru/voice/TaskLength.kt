package com.chiraglabs.meru.voice

import com.chiraglabs.meru.live.SaidWords
import java.time.LocalDate
import java.time.LocalTime

/** How long a task takes is the voice's to work out. It counts when their words hold that length, or the end it gives. */
internal object TaskLength {
    /** Whether [due] is where what they said ends: "from five to six" with six sent as the time. A task that stood at five ([was]) moves to six. */
    fun isEnd(due: LocalTime, was: LocalTime?, heard: List<String>, today: LocalDate): Boolean {
        val text = heard.lastOrNull().orEmpty().lowercase().replace('\u2019', '\'')
        val moves = was != null && STARTS.findAll(text).any { m -> clock(text, m.range.last + 1, today)?.fits(was) == true }
        return !moves && ends(text, today).any { it.fits(due) }
    }

    private fun ends(text: String, today: LocalDate) =
        ENDS.findAll(text).mapNotNull { m -> clock(text, m.range.last + 1, today) }

    private fun clock(text: String, at: Int, today: LocalDate) =
        SaidWords("at " + CLOCK.matchAt(text, at)?.value.orEmpty(), today).whole.new.times.firstOrNull()

    fun said(sent: Int, heard: List<String>, due: LocalTime?, today: LocalDate): Boolean = sent in 1 until DAY && (heard.all { it.isBlank() } || heard.any { line ->
        val text = line.lowercase().replace('\u2019', '\'').replace(NOT_LENGTH, " ")
        SpokenLength.named(text) && SpokenLength.holds(sent.toDouble(), text) ||
            due != null && ends(text, today).any { it.fits(due.plusMinutes(sent.toLong())) }
    })

    private const val DAY = 1440
    private const val HOUR = """(?:\d|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|thirty|forty five|noon|midnight)"""
    private val CLOCK = Regex("""(?:$HOUR|\d|[:.]\d|twenty|forty|fifty|half|quarter|past|oh|o'?clock|[ap]\.?m\b\.?|\s)+""")
    /** What stands before an end: "until", "it ends at", "between five and", "five to". */
    private val ENDS = Regex("""\b(?:until|till|(?:ends?|finish(?:es)?)(?: at)?)\s+|\bbetween .{1,20}? and\s+|$HOUR(?:\s?(?:o'?clock|[ap]\.?m\.?))?\s*(?:\bto\b|[-–])\s*(?=$HOUR|half|quarter)""")
    private val STARTS = Regex("""\b(?:from|between)\s+""")
    /** "Thirty minutes before" and "in ten minutes" are times, not how long it takes. */
    private val NOT_LENGTH = Regex("""\b(half an?|\w+ \w+|\w+) (minutes?|mins?|hours?) (before|earlier|early|ahead)\b|\bin (half an?|\w+( \w+)?) (minutes?|mins?|hours?)\b""")
}
