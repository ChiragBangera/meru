package com.chiraglabs.meru.live

/** Free-standing creation needs the user's current request. Only Meru can bind a short
 * confirmation to its own open conversion question, with its own topic and expiry. */
object HabitCreation {
    private val negative = Regex("""\b(no|nope|not|never|don'?t|won'?t|can'?t|cannot|cancel|stop|forget it|never mind)\b""")
    private val request = Regex("""\b(create|make|add|start|track|set (it )?up|turn|convert)\b|^(?:please )?new habit\b""")

    fun refused(words: String): Boolean = negative.containsMatchIn(words.lowercase().replace('’', '\''))

    fun requested(words: String): Boolean =
        !refused(words) && request.containsMatchIn(words.trim().lowercase())
}
