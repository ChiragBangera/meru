package com.chiraglabs.meru.live

/** When talk back is off (the default), decide what is heard and what is saved quietly. */
internal object TalkBackRules {
    enum class Held { SILENT, SPEAK, DROP }

    private val QUESTION_START = Regex("""^(what|when|where|who|which|why|how|do|does|did|is|are|was|were|can|could|will|would|should|have|has|tell me|show me|give me|find|look up|look for|search|list)\b""")
    private val FAILURE_WORDS = Regex("""\b(can't|cannot|couldn't|unable|failed|fail|not found|no such|don't have|do not have|doesn't have|isn't|wasn't|didn't|error|sorry)\b""")

    /** A request, not a question: "add water", "pause Run", "I had lunch", "Yes". */
    fun isCommand(text: String): Boolean {
        val t = text.trim().lowercase()
        if (t.isEmpty() || t.endsWith("?") || t.endsWith("？")) return false
        if (GREETING.matches(t)) return false
        return !QUESTION_START.containsMatchIn(t)
    }

    /** Only a greeting. There is nothing in it to save, so its answer is said at once. "Good night" can be a bedtime. */
    private val GREETING = Regex("""^((hello|hi|hey|hiya|hey there|hi there|hello there|meru)[,.! ]*)+$""")

    private val REFUSAL = "(no|nope|nah|no thanks|no thank you|cancel|cancel that|never mind|nevermind|forget it|leave it|not now)".let { Regex("^$it([,.! ]+$it)*$") }

    private const val NOD = "(yes|yeah|yep|yup|ok|okay|all right|alright|right|that's right|correct|sure|good|great|perfect|nice|cool|thanks|thank you|thanks a lot)"
    private val NODS = Regex("^$NOD([,.! ]+($NOD|meru|please))*$")

    /** Words that ask for nothing by themselves. */
    val FILLER = setOf("it", "that", "this", "was", "is", "s", "the", "a", "an", "i", "had", "have", "my", "for", "at", "and", "so", "yes", "yeah", "yep", "ok", "okay", "right")

    private val LOG_ONLY = Regex("""\b(just|only) (log|record|save)\b""")

    /** For the few words whose action is easily missed: which one it is. */
    fun rightTool(words: String) = words.lowercase().let { if (LOG_ONLY.containsMatchIn(it)) ": log with kind reply and choice log" else if (PLANNING.containsMatchIn(it)) ": plan" else "" }

    /** "Plan my week", "plan the rest of today": for the plan action, not something to add on a day. */
    private val PLANNING = Regex("""\bplan (out )?((my|the|this|next) (whole |entire )?(rest|day|week|weekend|morning|afternoon|evening|night|time)|today|tonight|tomorrow|(mon|tues|wednes|thurs|fri|satur|sun)day)\b""")

    private val ADD = Regex("""\b(add|put|create|schedule|book|set up|plan|remind)\b""")
    private val DAY = Regex("""\b(today|tonight|tomorrow|(mon|tues|wednes|thurs|fri|satur|sun)day|\d{1,2}(st|nd|rd|th))\b""")

    private val CHANGE = Regex("""\b(move|change|make|set|rename|push|shift|reschedule|delete|remove|cancel|add|put|create|(?<!my )(?<!the )schedule|book|bring|extend|shorten|remind)\b""")

    private val ASKS = Regex("""\b(what|whats|when|who|where|how|which|anything|(?:am|do|have|did) i|(?:is|are) (?:there|my|the))\b""")

    /** "Can you move the dentist to four?" only wants something done. "What's on Friday, and add lunch" wants an answer too. */
    fun onlyWantsAChange(words: String) = words.lowercase().let { CHANGE.containsMatchIn(it) && !ASKS.containsMatchIn(it) }

    /** "Add a match on Saturday": what and when are both said, so there is nothing to ask first. */
    fun namesADay(words: String) = isCommand(words) && words.lowercase().let { ADD.containsMatchIn(it) && DAY.containsMatchIn(it) && !PLANNING.containsMatchIn(it) }

    /** "Yes", "okay, thanks": an answer to a question, or nothing at all if none was asked. */
    fun isNod(text: String): Boolean = NODS.matches(text.trim().trimEnd('.', '!', ',').lowercase())

    /** "No", "never mind": nothing happens, and that is what they asked for. */
    fun isRefusal(text: String): Boolean = REFUSAL.matches(text.trim().trimEnd('.', '!', ',').lowercase())

    /** A clarification or an error the user must hear. */
    fun looksLikeFailure(text: String): Boolean = FAILURE_WORDS.containsMatchIn(text.lowercase())

    /** A real change, no talk back and no question to answer: save silently. */
    fun isSilent(talkBack: Boolean, wrote: Boolean, queried: Boolean, needsSpeech: Boolean): Boolean =
        !talkBack && wrote && !queried && !needsSpeech

    /** Whether [text] says nothing that [before] didn't: no question, no other number, and mostly the same words. */
    fun repeats(text: String, before: String): Boolean {
        if (text.isBlank()) return true
        if (text.contains('?')) return false
        // A correction, or that it is saved, is new.
        if (Regex("n't\\b|\\b(not|no|sorry|actually)\\b").let { it.containsMatchIn(text.lowercase()) && !it.containsMatchIn(before.lowercase()) } || Claims.soundsSaved(text) && !Claims.soundsSaved(before)) return false
        fun words(t: String) = t.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && (it.length > 2 || it[0].isDigit()) && it !in FILLER }
        val has = words(before).toSet()
        val now = words(text).ifEmpty { return false }
        return now.none { it[0].isDigit() && it !in has } && now.count { it in has } * 4 >= now.size * 3
    }

    /** Hold a command's reply while a tool decides whether it was a save, a question or just chatter. */
    fun holds(talkBack: Boolean, wrote: Boolean, queried: Boolean, needsSpeech: Boolean, command: Boolean): Boolean =
        !talkBack && !wrote && !queried && !needsSpeech && command

    fun held(text: String, talkBack: Boolean, wrote: Boolean, queried: Boolean, needsSpeech: Boolean): Held = when {
        isSilent(talkBack, wrote, queried, needsSpeech) -> Held.SILENT
        queried || needsSpeech || text.contains('?') || text.contains('？') || looksLikeFailure(text) -> Held.SPEAK
        else -> Held.DROP
    }
}
