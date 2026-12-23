package com.chiraglabs.meru.voice

/** A length the voice sends has to be in their words. What the sentence means is the voice's to understand. */
internal object SpokenLength {
    /** They named a length of any kind: "25 minutes", "an hour". */
    fun named(text: String) = UNIT.containsMatchIn(apart(text))

    /** Whether [minutes] can be made of the numbers they said: "12", "two and a half hours", "a quarter of an hour", "an hour and ten minutes". */
    fun holds(minutes: Double, text: String): Boolean {
        val t = apart(text)
        // Without the word "hour", so that "an hour" isn't read as 60 here and half of it is still found.
        val said = VoiceActions.numbers(t.replace(HOUR, "h")) + if (Regex("""\bcouple\b""").containsMatchIn(t)) listOf(2.0) else emptyList()
        val parts = listOf(0.0) + (if ("half" in t) listOf(0.5) else emptyList()) + if ("quarter" in t) listOf(0.25, 0.75) else emptyList()
        val hours = if (HOUR.containsMatchIn(t)) listOf(0.0) + said + (if (ONE_HOUR.containsMatchIn(t)) listOf(1.0) else emptyList()) else emptyList()
        return minutes in said || hours.any { h -> parts.any { p -> (said + 0.0).any { m -> (h + p) * 60 + m == minutes } } }
    }

    /** "12min" is "12 min". */
    private fun apart(text: String) = text.lowercase().replace(Regex("""(?<=\d)(?=[a-z])|(?<=[a-z])(?=\d)"""), " ")
    private val HOUR = Regex("""\b(hours?|hrs?|h)\b""")
    private val UNIT = Regex("""\b(hours?|hrs?|h|minutes?|mins?)\b""")
    private val ONE_HOUR = Regex("""(?<!\bhalf )(?<!\bof )\b(an?|(an?|the) (full|whole|entire|solid)) (hour|hr)\b""")
}
