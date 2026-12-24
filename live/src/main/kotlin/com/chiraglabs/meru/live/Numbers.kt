package com.chiraglabs.meru.live

/**
 * Strict: every number and time in a reply must come from what Meru gave this session (its
 * answers, the brief, the date) or from the user's own words. "1:27 PM" is 13:27; "155 minutes"
 * is "2 h 35 min"; "thirty-five" is 35. A number Meru Live worked out itself (an average, a
 * guess) has no source, so it's caught. 0 and 1 are left alone: "one of your habits".
 */
object Numbers {
    private val CLOCK = Regex("""\b(\d{1,2})[:.](\d{2})\s*(a\.?m\.?|p\.?m\.?)?(?![\d])""", RegexOption.IGNORE_CASE)
    // Gemini's speech transcription writes "10:00 AM" as "10 00 AM"; read it before HOUR turns "00 AM" into midnight.
    private val SPOKEN_CLOCK = Regex("""\b(\d{1,2})\s+(\d{2})\s*(a\.?m\.?|p\.?m\.?)(?![a-z])""", RegexOption.IGNORE_CASE)
    private val HOUR = Regex("""\b(\d{1,2})\s*(a\.?m\.?|p\.?m\.?)(?![a-z])""", RegexOption.IGNORE_CASE)
    private val NUMBER = Regex("""(?<![\d.:])\d+(?:\.\d+)?""")
    private val HM = Regex("""\b(\d+)\s*h(?:ours?|rs?)?\s*(?:and\s*)?(\d+)\s*min""", RegexOption.IGNORE_CASE)
    private val SHARED = Regex("""\b(\d{1,2})[:.](\d{2})(?=\s*(?:to|and|until|till|[-–])\s*\d{1,2}(?:[:.]\d{2})?\s*p\.?m)""", RegexOption.IGNORE_CASE)
    private val UNITS = mapOf("two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
        "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16,
        "seventeen" to 17, "eighteen" to 18, "nineteen" to 19)
    private val TENS = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)
    private val SMALL = listOf("one" to 1) + UNITS.toList()
    private val WORDS = Regex("""\b(twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)(?:[- ](one|two|three|four|five|six|seven|eight|nine))?\b|\b(two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen)\b""", RegexOption.IGNORE_CASE)

    private fun ampm(h: Int, m: Int, suffix: String?): Int? {
        if (h > 23 || m > 59) return null
        val s = suffix?.lowercase()?.replace(".", "")
        val hour = when { s == "pm" && h < 12 -> h + 12; s == "am" && h == 12 -> 0; else -> h }
        return hour * 60 + m
    }

    /** Clock times (minutes of the day) and plain numbers found in [text]. */
    private fun read(text: String): Pair<Set<Int>, Set<Double>> {
        val times = mutableSetOf<Int>()
        var rest = text
        CLOCK.findAll(text).forEach { m -> ampm(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].ifEmpty { null })?.let { times += it } }
        rest = CLOCK.replace(rest, " ")
        SPOKEN_CLOCK.findAll(rest).forEach { m -> ampm(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3])?.let { times += it } }
        rest = SPOKEN_CLOCK.replace(rest, " ")
        HOUR.findAll(rest).forEach { m -> ampm(m.groupValues[1].toInt(), 0, m.groupValues[2])?.let { times += it } }
        rest = HOUR.replace(rest, " ")
        val nums = mutableSetOf<Double>()
        NUMBER.findAll(rest).forEach { nums += it.value.toDouble() }
        WORDS.findAll(rest).forEach { m ->
            val v = if (m.groupValues[1].isNotEmpty()) TENS.getValue(m.groupValues[1].lowercase()) +
                (m.groupValues[2].takeIf { it.isNotEmpty() }?.let { w -> SMALL.first { it.first == w.lowercase() }.second } ?: 0)
            else UNITS.getValue(m.groupValues[3].lowercase())
            nums += v.toDouble()
        }
        return times to nums
    }

    /** The numbers and times in [reply] that nothing in [evidence] backs. Empty: all fine. */
    fun unbacked(reply: String, evidence: String): List<String> {
        val (eTimes, eNums) = read(evidence)
        val backedNums = eNums.toMutableSet()
        // A time backs its parts ("13:27" backs "1", "13" and "27"); a duration backs its minutes.
        eTimes.forEach { t -> backedNums += (t / 60).toDouble(); backedNums += (t % 60).toDouble(); backedNums += ((t / 60 + 11) % 12 + 1).toDouble() }
        HM.findAll(evidence).forEach { m -> backedNums += m.groupValues[1].toDouble() * 60 + m.groupValues[2].toDouble() }
        eNums.toList().forEach { n -> if (n >= 60 && n % 60 == 0.0) backedNums += n / 60 }
        Regex("""\b(\d+)\s*h\b""").findAll(evidence).forEach { backedNums += it.groupValues[1].toDouble() * 60 }
        // "Between 6:45 and 11:00 PM": the first one is in the evening too, when that is what Meru gave.
        val whole = SHARED.replace(reply) { m ->
            val first = ampm(m.groupValues[1].toInt(), m.groupValues[2].toInt(), null)
            if (first != null && first !in eTimes && first + 720 in eTimes) "${m.groupValues[1]}:${m.groupValues[2]} pm" else m.value
        }
        val (rTimes, rNums) = read(whole)
        val badTimes = rTimes.filter { it !in eTimes }.map { "%02d:%02d".format(it / 60, it % 60) }
        val badNums = rNums.filter { it > 1 && it !in backedNums }.map { if (it % 1 == 0.0) it.toLong().toString() else it.toString() }
        return (badTimes + badNums).distinct()
    }
}
