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
        for (key in listOf("events", "items")) args.optJSONArray(key)?.let { all ->
            for (i in 0 until all.length()) all.optJSONObject(i)?.let { any = settle(it, now) || any }
        }
        return any
    }

    /** [always]: the day goes with it every time, not only when it isn't today. */
    private fun put(args: JSONObject, time: String, day: String, now: LocalDateTime, always: Boolean): Boolean {
        val (sign, minutes) = MINUTES.matchEntire(args.optString(time))?.destructured ?: return false
        val at = now.plusMinutes(if (sign == "-") -minutes.toLong() else minutes.toLong())
        args.put(time, at.format(CLOCK))
        if (always || at.toLocalDate() != now.toLocalDate()) args.put(day, at.toLocalDate().toString())
        return true
    }
}
