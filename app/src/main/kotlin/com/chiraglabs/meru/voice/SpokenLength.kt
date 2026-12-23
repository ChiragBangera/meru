package com.chiraglabs.meru.voice

/** How long someone says they did something: "I did 12 minutes", "an hour and a half". */
internal object SpokenLength {
    /** [part] is the piece of the sentence it was said in. */
    class Length(val minutes: Double, val part: String)

    /** The one length they did, or null: none, several, a vague one, or a time still to come. */
    fun done(text: String): Length? {
        if (text.trim().endsWith("?")) return null
        val parts = text.lowercase().replace('\u2019', '\'').replace(JOINED, "$1 $2").split(PART).filter { MENTION.containsMatchIn(it) }
        val part = parts.singleOrNull()?.takeIf { !NOT_DONE.containsMatchIn(it) } ?: return null
        return amounts(part).singleOrNull()?.takeIf { it >= 1 }?.let { Length(it, part) }
    }

    /** Every length in [text], in minutes; "an hour and ten minutes" is one. A vague one isn't there. */
    fun amounts(text: String): List<Double> {
        val w = Regex("""\d+(?:\.\d+)?|[a-z]+""").findAll(text.lowercase().replace(JOINED, "$1 $2")).map { it.value }.toList()
        val out = mutableListOf<Double>()
        var hours: Pair<Int, Double>? = null
        for ((i, x) in w.withIndex()) {
            if (x in HOURS) {
                val h = (before(w, i) ?: continue) * 60 + if (w.drop(i + 1).take(3) == listOf("and", "a", "half")) 30 else 0
                hours = i to h
                out += h
            } else if (x in MINUTES) {
                val m = before(w, i) ?: continue
                val joined = hours?.takeIf { (at, _) -> i - at <= 4 && w.subList(at + 1, i).all { it == "and" || it in ONE || VoiceActions.numbers(it).isNotEmpty() } }
                if (joined != null) out[out.lastIndex] = joined.second + m else out += m
            }
        }
        return out
    }

    /** The amount right before the unit: "twenty five", "12", "an", "half an". */
    private fun before(w: List<String>, unit: Int): Double? {
        var from = unit
        while (from > 0 && VoiceActions.numbers(w[from - 1]).isNotEmpty()) from--
        if (from < unit) return VoiceActions.numbers(w.subList(from, unit).joinToString(" ")).singleOrNull()
        val near = w.subList(maxOf(0, unit - 2), unit)
        return if (near.lastOrNull() == "half" || near.size == 2 && near[0] == "half" && near[1] in ONE) 0.5 else if (near.lastOrNull() in ONE) 1.0 else null
    }

    private val ONE = setOf("a", "an")
    private val HOURS = setOf("hour", "hours", "hr", "hrs")
    private val MINUTES = setOf("minute", "minutes", "min", "mins")
    private val JOINED = Regex("""(\d)([a-z])""")
    private val PART = Regex("""[,;!?]|\.(?!\d)|\bbut\b""")
    private val MENTION = Regex("""\b(hours?|hrs?|minutes?|mins?)\b""")
    /** Still to come, long past, or the name of the timer. */
    private val NOT_DONE = Regex("""\b(in (?!total|all)|after|another|more|extra|left|later|ago|again|start|set|every|until|till|remind|i'll|will|going to|next|at|timer|goal|target|did i)\b""")
}
