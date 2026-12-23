package com.chiraglabs.meru.live

/** Free-standing creation needs the user's current request. Only Meru can bind a short
 * confirmation to its own open conversion question, with its own topic and expiry. */
object HabitCreation {
    private val negative = Regex("""\b(no|nope|not|never|don'?t|won'?t|can'?t|cannot|cancel|stop|forget it|never mind)\b""")
    private val request = Regex("""\b(create|make|add|start|track|set (it )?up)\b|^(?:please )?new habit\b""")
    private val wantsHabit = Regex("""\b(?:want|would like|'d like) (?:a|an|new) (?:[\p{L}\d'-]+ ){0,5}habit\b""")
    private val conversion = Regex("""\b(?:turn|convert)\b.*\binto (?:a )?(?:new )?habit\b""")
    private val reminderOption = Regex("""\b(?:no reminders?|(?:don'?t|do not) remind me(?=(?:,? please)?[.!? ]*$))\b""")
    private const val NOT = "(?:no|not|stop|never|don'?t)"
    /** Not doing something is what the habit is about: "a habit to stop smoking", "a no sugar habit", "make no sugar a habit". */
    private val aboutNot = listOf(
        Regex("""\bhabit (?:called|named|to|of|for) ["'“]?$NOT (?=\p{L})"""),
        Regex("""\b(?:a|an|another|my) (?:new |daily )?$NOT (?=(?:\p{L}+ ){1,4}habit\b)"""),
        Regex("""\b(?:make|turn) $NOT (?=(?:\p{L}+ ){1,4}(?:into )?a (?:new |daily )?habit\b)"""),
        Regex("""\bi want to (?:not|stop|never) (?!add|creat|mak|track|start|set)(?=\p{L}.*\b(?:add|create|make|start) .*\bhabit\b)"""),
    )

    private val habit = Regex("""\bhabit\b""")
    private val change = Regex("""\b(create|add|make|new|turn|convert)\b""")

    // Match the topic of a question even when the actual answer is a refusal.
    fun hasCreationWord(text: String) = change.containsMatchIn(text)
    fun mentionsCreation(text: String) = hasCreationWord(text) && habit.containsMatchIn(text)

    // Keep any refusal outside the name or reminder clause, even in the same sentence.
    fun withoutReminderOption(text: String): String = text.replace(reminderOption, "")

    fun refused(words: String): Boolean {
        val text = words.lowercase().replace('’', '\'')
        return negative.containsMatchIn(aboutNot.fold(withoutReminderOption(text)) { t, r -> t.replace(r, "habit ") })
    }

    fun requested(words: String): Boolean {
        val text = words.trim().lowercase().replace('’', '\'')
        if (refused(text)) return false
        return request.containsMatchIn(text) || wantsHabit.containsMatchIn(text) || conversion.containsMatchIn(text)
    }

    /**
     * Whether they asked for the habit called [title]: in their last words, or a little earlier with a
     * short answer since ("create a running habit", "how long a day?", "thirty minutes"). A no, an undo or
     * a question after it ends that, and an answer never asks for something the request didn't name.
     */
    fun asked(heard: List<String>, title: String): Boolean {
        val last = heard.lastOrNull().orEmpty()
        if (requested(last)) return true
        if (!TalkBackRules.isCommand(last) || last.trim().split(Regex("""\s+""")).size > ANSWER_WORDS) return false
        val at = heard.indexOfLast { requested(it) && ABOUT_A_HABIT.containsMatchIn(it.lowercase()) }
        if (at < 0 || heard.drop(at + 1).any { refused(it) || TAKEN_BACK.containsMatchIn(it.lowercase()) }) return false
        // "Add a new habit" names nothing, so its name is in something else they said.
        val named = content(heard[at]).ifEmpty { heard.flatMap(::content) }
        return content(title).any { t -> named.any { VoiceNames.same(it, t) } }
    }

    private fun content(text: String) = text.lowercase().split(Regex("""[^\p{L}]+""")).filter { it.length > 1 && it !in SAYS_NOTHING }

    private const val ANSWER_WORDS = 10
    private val ABOUT_A_HABIT = Regex("""\b(habit|track(ing)?)\b""")
    private val TAKEN_BACK = Regex("""\b(undo|delete|remove|scrap)\b""")
    /** The words of asking, which don't say what for. */
    private val SAYS_NOTHING = setOf("create", "make", "add", "start", "track", "tracking", "set", "up", "turn", "convert", "into", "new", "habit", "daily", "every", "day",
        "called", "named", "the", "an", "my", "to", "for", "of", "it", "that", "this", "me", "can", "could", "you", "please", "want", "would", "like", "need", "meru", "yes", "ok", "okay", "another")
}
