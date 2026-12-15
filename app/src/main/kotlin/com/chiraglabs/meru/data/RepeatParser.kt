package com.chiraglabs.meru.data

import java.time.DayOfWeek
import java.time.LocalTime

/**
 * A repeat typed at the end of a task: "Pay rent every month on the 6th at
 * 6pm", "Stand-up weekdays 9:30am", "Water plants every 3 days after I finish",
 * "Bins every other Thursday". Like [QuickAddParser], only a phrase at the END
 * is read, and the sheet shows what was understood with Keep as text. Pure and
 * unit-tested (RepeatParserTest).
 */
object RepeatParser {

    data class Result(
        /** The title with the repeat (and its time) taken off. */
        val title: String,
        val repeat: TaskRepeat,
        /** "at 6pm": the time each one is due, minutes from midnight. */
        val minute: Int? = null,
        /** The words that were read, as typed. */
        val phrase: String,
    )

    private val weekdays: Map<String, DayOfWeek> = buildMap {
        DayOfWeek.entries.forEach { d ->
            val full = d.name.lowercase()
            put(full, d)
            put(full + "s", d)
            put(full.take(3), d)
        }
        put("tues", DayOfWeek.TUESDAY)
        put("weds", DayOfWeek.WEDNESDAY)
        put("thur", DayOfWeek.THURSDAY)
        put("thurs", DayOfWeek.THURSDAY)
    }

    private val months: Map<String, Int> = buildMap {
        java.time.Month.entries.forEach { m ->
            val full = m.name.lowercase()
            put(full, m.value)
            put(full.take(3), m.value)
        }
        put("sept", 9)
    }

    private val units = mapOf(
        "day" to TaskRepeat.Freq.DAILY, "days" to TaskRepeat.Freq.DAILY,
        "week" to TaskRepeat.Freq.WEEKLY, "weeks" to TaskRepeat.Freq.WEEKLY,
        "month" to TaskRepeat.Freq.MONTHLY, "months" to TaskRepeat.Freq.MONTHLY,
        "year" to TaskRepeat.Freq.YEARLY, "years" to TaskRepeat.Freq.YEARLY,
    )

    private val ordinalRegex = Regex("""^(\d{1,2})(st|nd|rd|th)?$""")

    fun parse(input: String): Result? {
        val words = input.trim().split(Regex("\\s+"))
        if (words.size < 2) return null
        val tokens = words.map { it.lowercase().trimEnd(',', '.') }
        // The longest tail that reads as a repeat wins; the title keeps at least a word.
        for (start in 1 until words.size) {
            val read = Reader(tokens.subList(start, tokens.size)).read() ?: continue
            var titleWords = words.subList(0, start)
            var minute = read.second
            // "Pay rent at 6pm every month": the time can sit before the repeat.
            if (minute == null) {
                trailingTime(titleWords.map { it.lowercase().trimEnd(',', '.') })?.let { (take, m) ->
                    if (titleWords.size > take) {
                        minute = m
                        titleWords = titleWords.dropLast(take)
                    }
                }
            }
            val title = titleWords.joinToString(" ")
                .trimEnd(',', '-', '–', ' ')
                .removeSuffix(" on").removeSuffix(" at")
                .trim()
            if (title.isEmpty()) continue
            val cut = words.size - titleWords.size
            return Result(title, read.first, minute, words.takeLast(cut).joinToString(" "))
        }
        return null
    }

    /** "6pm" · "at 6" · "at 6:30 pm" at the end of the title: how many words, and the minute. */
    private fun trailingTime(t: List<String>): Pair<Int, Int>? {
        for (take in minOf(3, t.size) downTo 1) {
            val r = Reader(t.takeLast(take))
            if (r.time() && r.done) return take to r.minute!!
        }
        return null
    }

    private class Reader(val t: List<String>) {
        var i = 0
        var minute: Int? = null
        /** Read from a bare "3 days": only a repeat when "after I finish" follows. */
        var bare = false
        val done get() = i == t.size

        fun peek(k: Int = 0) = t.getOrNull(i + k)
        fun eat(vararg s: String): Boolean = if (peek() in s) { i++; true } else false

        fun time(): Boolean {
            if (minute != null) return false
            val save = i
            val hasAt = eat("at")
            val tok = peek() ?: run { i = save; return false }
            val parsed = when (tok) {
                "noon" -> { i++; LocalTime.NOON }
                "midnight" -> { i++; LocalTime.of(23, 59) }
                else -> {
                    val marker = peek(1)
                    val joined = if (marker == "am" || marker == "pm") tok + marker else tok
                    val clock = QuickAddParser.parseClock(joined, requireMarker = !hasAt)
                    if (clock != null) i += if (joined != tok) 2 else 1
                    clock
                }
            }
            if (parsed == null) { i = save; return false }
            minute = parsed.hour * 60 + parsed.minute
            return true
        }

        fun number(): Int? {
            val tok = peek() ?: return null
            val n = when (tok) {
                "one", "a", "an" -> 1
                "two" -> 2; "three" -> 3; "four" -> 4; "five" -> 5; "six" -> 6
                "seven" -> 7; "eight" -> 8; "nine" -> 9; "ten" -> 10; "twelve" -> 12
                else -> tok.toIntOrNull()?.takeIf { it in 1..365 }
            } ?: return null
            i++
            return n
        }

        /** "6th" · "the 6th" · "6": a day of the month. */
        fun monthDay(): Int? {
            val save = i
            eat("the")
            val m = peek()?.let { ordinalRegex.matchEntire(it) }
            val d = m?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..31 }
            if (d == null) { i = save; return null }
            i++
            return d
        }

        /** "mar 3" · "3 march" · "march 3rd". */
        fun date(): Pair<Int, Int>? {
            val save = i
            months[peek()]?.let { m ->
                i++
                monthDay()?.let { return m to it }
            }
            i = save
            monthDay()?.let { d ->
                eat("of")
                months[peek()]?.let { m -> i++; return m to d }
            }
            i = save
            return null
        }

        /** "mon and thu" · "monday, wednesday, friday". */
        fun dayList(): List<DayOfWeek>? {
            val out = mutableListOf<DayOfWeek>()
            while (true) {
                val d = weekdays[peek()] ?: break
                i++
                out += d
                if (peek() == "and" && weekdays[peek(1)] != null) i++
            }
            return out.takeIf { it.isNotEmpty() }?.distinct()?.sortedBy { it.value }
        }

        fun withDays(r: TaskRepeat): TaskRepeat {
            val save = i
            eat("on")
            dayList()?.let { return r.copy(days = it) }
            i = save
            return r
        }

        fun withMonthDay(r: TaskRepeat): TaskRepeat {
            val save = i
            eat("on")
            monthDay()?.let { return r.copy(monthDay = it) }
            i = save
            return r
        }

        fun withDate(r: TaskRepeat): TaskRepeat {
            val save = i
            eat("on")
            date()?.let { (m, d) -> return r.copy(month = m, monthDay = d) }
            i = save
            return r
        }

        fun unit(freq: TaskRepeat.Freq, interval: Int): TaskRepeat {
            val r = TaskRepeat(freq, interval = interval)
            return when (freq) {
                TaskRepeat.Freq.WEEKLY -> withDays(r)
                TaskRepeat.Freq.MONTHLY -> withMonthDay(r)
                TaskRepeat.Freq.YEARLY -> withDate(r)
                else -> r
            }
        }

        /** What follows "every". */
        fun every(): TaskRepeat? {
            var interval = 1
            if (eat("other")) interval = 2
            else number()?.let { interval = it }
            units[peek()]?.let { freq -> i++; return unit(freq, interval) }
            if (eat("weekday", "weekdays")) return TaskRepeat(TaskRepeat.Freq.WEEKLY, days = TaskRepeat.WEEKDAYS)
            if (interval == 1 || interval == 2) {
                dayList()?.let { return TaskRepeat(TaskRepeat.Freq.WEEKLY, interval = interval, days = it) }
            }
            if (interval == 1) {
                date()?.let { (m, d) -> return TaskRepeat(TaskRepeat.Freq.YEARLY, month = m, monthDay = d) }
                monthDay()?.let { d ->
                    if (eat("of")) { eat("the", "each", "every"); eat("month") }
                    return TaskRepeat(TaskRepeat.Freq.MONTHLY, monthDay = d)
                }
            }
            return null
        }

        fun repeat(): TaskRepeat? {
            eat("repeat", "repeats", "repeating")
            return when {
                eat("daily", "everyday", "nightly") -> TaskRepeat(TaskRepeat.Freq.DAILY)
                eat("weekly") -> withDays(TaskRepeat(TaskRepeat.Freq.WEEKLY))
                eat("monthly") -> withMonthDay(TaskRepeat(TaskRepeat.Freq.MONTHLY))
                eat("yearly", "annually") -> withDate(TaskRepeat(TaskRepeat.Freq.YEARLY))
                eat("weekdays") -> TaskRepeat(TaskRepeat.Freq.WEEKLY, days = TaskRepeat.WEEKDAYS)
                eat("every", "each") -> every()
                peek() == "on" && peek(1) == "weekdays" -> { i += 2; TaskRepeat(TaskRepeat.Freq.WEEKLY, days = TaskRepeat.WEEKDAYS) }
                // "the 6th of every month"
                peek() == "the" || peek() == "on" || peek()?.let { ordinalRegex.matches(it) && it.any(Char::isLetter) } == true -> {
                    eat("on")
                    val d = monthDay() ?: return null
                    if (!eat("of")) return null
                    if (!eat("every", "each")) return null
                    if (!eat("month")) return null
                    TaskRepeat(TaskRepeat.Freq.MONTHLY, monthDay = d)
                }
                // "3 days after I finish"
                else -> {
                    val n = number() ?: return null
                    val freq = units[peek()] ?: return null
                    i++
                    bare = true
                    TaskRepeat(freq, interval = n)
                }
            }
        }

        /** "after I finish" turns a plain interval into days counted from the tick. */
        fun afterFinish(r: TaskRepeat): TaskRepeat? {
            val save = i
            if (!eat("after")) return r
            val ok = (eat("i") && eat("finish", "finished", "do", "complete", "tick")) ||
                eat("finishing", "done", "completion", "completing")
            if (!ok || !done && peek() != "at" && QuickAddParser.parseClock(peek()!!, true) == null) { i = save; return r }
            val days = when (r.freq) {
                TaskRepeat.Freq.DAILY -> r.interval
                TaskRepeat.Freq.WEEKLY -> if (r.days.isEmpty()) r.interval * 7 else return null
                else -> return null
            }
            return TaskRepeat(TaskRepeat.Freq.AFTER, afterDays = days)
        }

        fun read(): Pair<TaskRepeat, Int?>? {
            time()
            var r = repeat() ?: return null
            time()
            r = afterFinish(r) ?: return null
            time()
            if (!done) return null
            // "every 3 days" alone needs nothing more; a bare "3 days" is a length, not a repeat.
            if (bare && r.freq != TaskRepeat.Freq.AFTER) return null
            return r to minute
        }
    }
}
