package com.chiraglabs.meru.live

import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * "In an hour", "20 minutes ago": Gemini sends how many minutes from now (+60, -20) and the phone's
 * clock gives the time. In a long call Gemini's own idea of the time can be an hour old.
 */
internal object RelativeTime {
    private val MINUTES = Regex("""\s*([+-])\s*(\d{1,5})\s*(m|min|mins|minutes)?\s*""")
    private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")

    /** Puts real times, and their days, into [args]. True: at least one was counted from [now]. */
    fun settle(args: JSONObject, now: LocalDateTime): Boolean {
        var any = put(args, "due_time", "due_date", now, always = true)
        any = put(args, "start_time", "date", now, always = true) || any
        any = put(args, "at", "date", now, always = false) || any
        any = put(args, "time", "day", now, always = true) || any
        // "After an hour from now" names a time today, and the day beside it stays.
        for (key in listOf("after", "before")) minutes(args, key)?.let { at(now, it) }?.takeIf { it.toLocalDate() == now.toLocalDate() }?.let { args.put(key, it.format(CLOCK)); any = true }
        args.optJSONArray("busy")?.let { all -> for (i in 0 until all.length()) all.optJSONObject(i)?.let { any = busy(it, now) || any } }
        for (key in listOf("events", "items")) args.optJSONArray(key)?.let { all ->
            for (i in 0 until all.length()) all.optJSONObject(i)?.let { any = settle(it, now) || any }
        }
        return any
    }

    private fun minutes(args: JSONObject, key: String): Long? =
        MINUTES.matchEntire(args.optString(key))?.destructured?.let { (sign, n) -> if (sign == "-") -n.toLong() else n.toLong() }
    private fun at(now: LocalDateTime, minutes: Long) = now.plusMinutes(minutes)

    /** Busy "for the next two hours". A stretch is within one day: past midnight it is the rest of today. */
    private fun busy(args: JSONObject, now: LocalDateTime): Boolean {
        val from = minutes(args, "from")?.let { at(now, it) }
        val to = minutes(args, "to")?.let { at(now, it) }
        if (from == null && to == null) return false
        val day = (from ?: now).toLocalDate()
        from?.let { args.put("from", it.format(CLOCK)) }
        to?.let { args.put("to", if (it.toLocalDate() > day) "24:00" else it.format(CLOCK)) }
        args.put("day", day.toString())
        return true
    }

    /** [always]: the day goes with it every time, not only when it isn't today. */
    private fun put(args: JSONObject, time: String, day: String, now: LocalDateTime, always: Boolean): Boolean {
        val at = at(now, minutes(args, time) ?: return false)
        args.put(time, at.format(CLOCK))
        if (always || at.toLocalDate() != now.toLocalDate()) args.put(day, at.toLocalDate().toString())
        return true
    }
}
