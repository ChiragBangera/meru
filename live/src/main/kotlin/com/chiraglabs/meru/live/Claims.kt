package com.chiraglabs.meru.live

/**
 * "I've added…", "I'll set a reminder…": a statement (not a question) that something was or will
 * be changed. Checked only when nothing was saved since the user spoke. English wording only.
 */
object Claims {
    private val CLAIM = Regex(
        "\\b(i've|i have|i just|i'll|i will|i'm going to|i am going to|has been|have been|is now|are now)\\s+(\\w+\\s+){0,2}?" +
            "(add|log|set|creat|updat|mark|remov|chang|fix|schedul|sav|mov|tick|start|stop|put|delet|made|make|turn|record|book|noted|check|complet|lock)",
    )
    /** "I've got Sam's birthday down": counts as a claim too. */
    private val DOWN = Regex("\\b(i've|i have) got .{1,40} down\\b")

    private val NOT = Regex("\\b(not|never|no)\\b")
    private val SAVED = Regex("\\b(logged|saved|added|checked|ticked|marked|recorded|updated|changed|moved|removed|deleted|created|scheduled|booked|noted|done|set|locked)\\b")

    /** "It's logged now": sounds like a save in any form. */
    fun soundsSaved(reply: String): Boolean = found(reply) || SAVED.containsMatchIn(reply.lowercase())

    /** "All set, guitar is at eight", as an answer to a yes. */
    fun saysSet(reply: String): Boolean = reply.split(Regex("(?<=[.!?])\\s+")).any { s -> s.lowercase().let { SAVED.containsMatchIn(it) && !it.trim().endsWith("?") && !NOT.containsMatchIn(it) && !it.contains("nothing") } }

    private val SEARCHING = Regex("\\b(?:(?:let me|i'll|i will|i'm|i am|i|i've|just|now)(?: just| going to| now| quickly| also| still)* (?:search(?:ing|ed)?(?! your| meru)|look(?:ing|ed)? (?:it|that|this|them|these|those|\\w+ \\w+|\\w+)? ?up|check(?:ing|ed)? (?:online|the web|the internet)|googl\\w+)|^(?:searching|looking (?:it|that|this) up)\\b)")

    /** "Let me look that up", "I'm searching": said as something it does now, not as an offer or a no. */
    fun searching(reply: String, before: Boolean = false): Boolean = reply.replace('\u2019', '\'').split(Regex("(?<=[.!?…])\\s+")).any { s ->
        val low = s.trim().lowercase()
        !low.endsWith("?") && !NOT.containsMatchIn(low) && !Regex("n't\\b|\\bif you\\b|\\b(tasks?|habits?|calendar|your)\\b").containsMatchIn(low) && SEARCHING.containsMatchIn(low) &&
            // Something was looked up earlier, and it may say so.
            !(before && Regex("\\b(searched|looked|checked|googled)\\b").containsMatchIn(low))
    }

    fun found(reply: String): Boolean = reply.replace('\u2019', '\'').split(Regex("(?<=[.!?])\\s+")).any { sentence ->
        // "I have not added…" is the opposite of a claim.
        !sentence.trim().endsWith("?") && sentence.lowercase().let { s ->
            CLAIM.findAll(s).any { m -> !NOT.containsMatchIn(m.value) } || DOWN.containsMatchIn(s)
        }
    }
}
