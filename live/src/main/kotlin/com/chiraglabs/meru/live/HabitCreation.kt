package com.chiraglabs.meru.live

/** Free-standing creation needs the user's current request. Only Meru can bind a short
 * confirmation to its own open conversion question, with its own topic and expiry. */
object HabitCreation {
    private val negative = Regex("""\b(no|nope|not|never|don'?t|won'?t|can'?t|cannot|cancel|stop|forget it|never mind)\b""")
    private val request = Regex("""\b(create|make|add|start|track|set (it )?up)\b|^(?:please )?new habit\b""")
    private val wantsHabit = Regex("""\b(?:want|would like|'d like) (?:a|an|new) (?:[\p{L}\d'-]+ ){0,5}habit\b""")
    private val conversion = Regex("""\b(?:turn|convert)\b.*\binto (?:a )?(?:new )?habit\b""")
    private val reminderOption = Regex("""\bno reminders?\b""")

    fun refused(words: String): Boolean = negative.containsMatchIn(words.lowercase().replace('’', '\''))

    fun requested(words: String): Boolean {
        val text = words.trim().lowercase().replace('’', '\'')
        // "Create Cycling with no reminder" declines the reminder. Any other refusal still wins.
        if (refused(text.replace(reminderOption, ""))) return false
        return request.containsMatchIn(text) || wantsHabit.containsMatchIn(text) || conversion.containsMatchIn(text)
    }
}
