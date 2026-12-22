package com.chiraglabs.meru.live

/** Which of the person's places a new thing belongs in, read from their own words. */
internal enum class Where {
    /** The Google calendar picked for new events. */
    CALENDAR,
    /** A task in Meru. */
    MERU;

    companion object {
        /** "my calendar", "in the work calendar", "Google Calendar", "a calendar event". A calendar that is only looked up doesn't count. */
        private val CALENDAR_SAID = Regex(
            """\b(?:my|our) (?:[\w'’]+ ){0,2}calendar\b|\b(?:in|into|onto|to) (?:[\w'’]+ ){0,3}calendar\b|\bon (?:the )?calendar\b""" +
                """|\b(?:google|phone|outlook|samsung)(?:['’]s)? calendar\b|\bcalendar (?:event|entry|appointment)\b""")
        private val NOT_THERE = Regex("""\b(?:not|instead of|rather than)\b[^,.;]*\bcalendar\b""")
        private val NEW_EVENT = Regex("""\b(?:add|create|make|put|schedule|save|new)\b (?:[\w'’]+ ){0,3}events?\b""")
        private val EVENT_SAID = Regex("""\bevents?\b""")
        private val MERU_SAID = Regex("""\btasks?\b|\bto-?dos?\b|\b(?:in|into|to) (?:meru|miru)\b""")
        private val TASK_SAID = Regex("""\btasks?\b|\bto-?dos?\b|\bremind\w*\b""")
        private val GOOGLE_SAID = Regex("""\b(?:google|phone|outlook|samsung)(?:['’]s)? calendar\b""")

        private fun plain(text: String) = NOT_THERE.replace(text.lowercase(), " ")
        private fun one(text: String): Where? = plain(text).let { t ->
            when {
                CALENDAR_SAID.containsMatchIn(t) -> CALENDAR
                MERU_SAID.containsMatchIn(t) -> MERU
                EVENT_SAID.containsMatchIn(t) -> CALENDAR
                else -> null
            }
        }

        /** The newest sentence that names a place decides. Null when none does: then it is a task. */
        fun of(sentences: List<String>): Where? = sentences.asReversed().firstNotNullOfOrNull(::one)

        /** They asked for the calendar, so a task would be the wrong thing. */
        fun notATask(sentences: List<String>): Boolean = of(sentences) == CALENDAR && sentences.map(::plain).let { all ->
            all.any { CALENDAR_SAID.containsMatchIn(it) || NEW_EVENT.containsMatchIn(it) } && all.none { TASK_SAID.containsMatchIn(it) }
        }

        fun namesGoogle(sentences: List<String>) = sentences.any { GOOGLE_SAID.containsMatchIn(it.lowercase()) }
    }
}
