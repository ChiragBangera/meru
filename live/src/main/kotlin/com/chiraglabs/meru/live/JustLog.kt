package com.chiraglabs.meru.live

/** "Just log it", "Always just log lunch": words that only say how to keep a report, with nothing new to keep in them. */
object JustLog {
    /** Every word says how, or is a [name] of the thing itself. Any other word makes it a report. */
    fun only(text: String, vararg name: String): Boolean {
        val words = Regex("""[a-z']+|\d+""").findAll(text.lowercase().replace('\u2019', '\'').replace(WHEN, " ")).map { it.value }.toList()
        return words.isNotEmpty() && words.all { it in HOW || it in name || it.removeSuffix("s") in name }
    }

    /** "When I have it": every time, not now. */
    private val WHEN = Regex("""\b(when|whenever|every time|each time) i (have|eat)\b""")
    private val HOW = ("no ok okay yes please thanks just only always every each time from now on log logged record save check tick mark off " +
        "don't do not it that this my the a meal").split(" ").toSet()
}
