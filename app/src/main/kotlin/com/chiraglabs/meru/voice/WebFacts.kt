package com.chiraglabs.meru.voice

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

/**
 * What a lookup gave for what they are asking now, passed on by the app and never by the model: how long
 * something takes, when they asked that, and dated results that have a time. Meru may use these though they
 * didn't say them, and nothing else a page holds.
 */
internal class WebFacts private constructor(val lengths: Set<Int>, private val times: List<Triple<LocalDate, Int, Int?>>) {
    /** Whether it gives [day] as taken from [from] until [to]. */
    fun holds(day: LocalDate, from: Int, to: Int) = times.any { it.first == day && it.second == from && it.third == to }
    /** It starts then, and nothing says when it ends. */
    fun endless(day: LocalDate, from: Int) = times.any { it.first == day && it.second == from && it.third == null }

    companion object {
        const val KEY = "from_web"
        fun of(a: JSONObject): WebFacts? = a.optJSONObject(KEY)?.let { w ->
            fun clock(t: String) = runCatching { LocalTime.parse(t) }.getOrNull()?.let { it.hour * 60 + it.minute }
            val lengths = w.optJSONArray("lengths")
            val times = w.optJSONArray("times")
            WebFacts(
                (0 until (lengths?.length() ?: 0)).map { lengths!!.optInt(it) }.toSet(),
                (0 until (times?.length() ?: 0)).mapNotNull { i ->
                    val t = times!!.optJSONObject(i) ?: return@mapNotNull null
                    Triple(runCatching { LocalDate.parse(t.optString("day")) }.getOrNull() ?: return@mapNotNull null, clock(t.optString("from")) ?: return@mapNotNull null, clock(t.optString("to")))
                },
            )
        }
    }
}
