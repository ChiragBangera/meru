package com.chiraglabs.meru.live

/** Free-standing creation needs the user's current request. Only Meru can bind a short
 * confirmation to its own open conversion question, with its own topic and expiry. */
object HabitCreation {
    private val negative = Regex("""\b(no|nope|not|never|don'?t|won'?t|can'?t|cannot|cancel|stop|forget it|never mind)\b""")
    private val request = Regex("""\b(create|make|add|start|track|set (it )?up)\b|^(?:please )?new habit\b""")
    private val wantsHabit = Regex("""\b(?:want|would like|'d like) (?:a|an|new) (?:[\p{L}\d'-]+ ){0,5}habit\b""")
    private val conversion = Regex("""\b(?:turn|convert)\b.*\binto (?:a )?(?:new )?habit\b""")
    private val reminderOption = Regex("""\b(?:no reminders?|(?:don'?t|do not) remind me(?=(?:,? please)?[.!? ]*$))\b""")
    private val namedHabit = Regex("""\bhabit (?:called|named) ["'“]?(?:no|stop|never) (?=\p{L})""")

    private val habit = Regex("""\bhabit\b""")
    private val change = Regex("""\b(create|add|make|new|turn|convert)\b""")

    // Match the topic of a question even when the actual answer is a refusal.
    fun hasCreationWord(text: String) = change.containsMatchIn(text)
    fun mentionsCreation(text: String) = hasCreationWord(text) && habit.containsMatchIn(text)

    // Keep any refusal outside the name or reminder clause, even in the same sentence.
    fun withoutReminderOption(text: String): String = text.replace(reminderOption, "")

    fun refused(words: String): Boolean {
        val text = words.lowercase().replace('’', '\'')
        return negative.containsMatchIn(withoutReminderOption(text).replace(namedHabit, ""))
    }

    fun requested(words: String): Boolean {
        val text = words.trim().lowercase().replace('’', '\'')
        if (refused(text)) return false
        return request.containsMatchIn(text) || wantsHabit.containsMatchIn(text) || conversion.containsMatchIn(text)
    }
}
