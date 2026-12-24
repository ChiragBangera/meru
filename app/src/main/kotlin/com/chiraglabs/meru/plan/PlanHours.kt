package com.chiraglabs.meru.plan

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * When someone works and what they keep free, in minutes of the day. No [days] means no set hours.
 * An [end] before [start] is work past midnight. [after] and [before] are the stretches kept free
 * after work and before the day ends.
 */
data class Hours(
    val days: Set<DayOfWeek> = emptySet(),
    val start: Int = 0,
    val end: Int = 0,
    val after: Int = 0,
    val until: Int,
    val before: Int = 0,
)

/** [hours] is null until they've answered. [off]: single days without work. [shifts]: work from and to on a single day, instead of the usual. [kept]: what they left where it is although a meeting is there. */
data class Planning(
    val hours: Hours? = null,
    val off: Set<LocalDate> = emptySet(),
    val remind: Boolean = true,
    val kept: Map<LocalDate, Set<String>> = emptyMap(),
    val shifts: Map<LocalDate, Pair<Int, Int>> = emptyMap(),
) {
    fun works(date: LocalDate) = on(date) != null
    /** Work from and to on [date], or null when there is none. */
    fun on(date: LocalDate): Pair<Int, Int>? = if (hours == null || date in off) null else shifts[date] ?: (hours.start to hours.end).takeIf { date.dayOfWeek in hours.days }
}

/** Your hours, in a small file of their own that Android's backup and Meru's own leave out. Nothing about any event is in it. */
class PlanHours(private val file: File, private val today: () -> LocalDate = LocalDate::now) {
    private val now = MutableStateFlow(load())
    val state: StateFlow<Planning> = now.asStateFlow()

    fun save(hours: Hours) = put { it.copy(hours = hours) }
    fun work(day: LocalDate, on: Boolean) = put { it.copy(off = if (on) it.off - day else it.off + day) }
    /** Work from [start] to [end] on [day] only. */
    fun shift(day: LocalDate, start: Int, end: Int) = put { it.copy(shifts = it.shifts + (day to (start to end)), off = it.off - day) }
    fun remind(on: Boolean) = put { it.copy(remind = on) }
    /** Hours, days off and the reminder as they were in [was]. */
    fun back(was: Planning) = put { it.copy(hours = was.hours, off = was.off, remind = was.remind, shifts = was.shifts) }
    fun keep(day: LocalDate, key: String) = put { it.copy(kept = it.kept + (day to it.kept[day].orEmpty() + key)) }

    @Synchronized private fun put(change: (Planning) -> Planning) {
        val first = today().minusDays(1)
        val next = change(now.value).let { p -> p.copy(off = p.off.filterTo(HashSet()) { it >= first }, kept = p.kept.filterKeys { it >= first }, shifts = p.shifts.filterKeys { it >= first }) }
        now.value = next
        val json = JSONObject().put("remind", next.remind).put("off", JSONArray(next.off.map { it.toString() }))
            .put("kept", JSONObject().apply { next.kept.forEach { (day, keys) -> put(day.toString(), JSONArray(keys)) } })
            .put("shifts", JSONObject().apply { next.shifts.forEach { (day, s) -> put(day.toString(), JSONArray(listOf(s.first, s.second))) } })
            .put(
                "hours",
                next.hours?.let { h ->
                    JSONObject().put("days", JSONArray(h.days.map { it.value })).put("start", h.start).put("end", h.end).put("after", h.after).put("until", h.until).put("before", h.before)
                },
            ).toString()
        runCatching {
            val fresh = File(file.parentFile, "${file.name}.tmp")
            fresh.writeText(json)
            if (!fresh.renameTo(file)) file.writeText(json)
        }
    }

    private fun load(): Planning = runCatching {
        val o = JSONObject(file.readText())
        fun days(a: JSONArray?) = a?.let { List(it.length()) { i -> LocalDate.parse(it.getString(i)) }.toSet() }.orEmpty()
        Planning(
            hours = o.optJSONObject("hours")?.let(::hours),
            off = days(o.optJSONArray("off")),
            remind = o.optBoolean("remind", true),
            kept = o.optJSONObject("kept")?.let { k -> k.keys().asSequence().associate { d -> LocalDate.parse(d) to k.getJSONArray(d).let { a -> List(a.length()) { a.getString(it) }.toSet() } } }.orEmpty(),
            shifts = o.optJSONObject("shifts")?.let { k -> k.keys().asSequence().associate { d -> LocalDate.parse(d) to k.getJSONArray(d).let { a -> a.getInt(0) to a.getInt(1) } } }.orEmpty().filterValues { it.first in 0..DAY && it.second in 0..DAY },
        )
    }.getOrDefault(Planning())

    /** Null when any of it can't be right: then they're asked again. */
    private fun hours(o: JSONObject): Hours? = runCatching {
        val days = o.getJSONArray("days").let { a -> List(a.length()) { DayOfWeek.of(a.getInt(it)) }.toSet() }
        Hours(days, o.getInt("start"), o.getInt("end"), o.optInt("after"), o.getInt("until"), o.optInt("before"))
            .takeIf { h -> listOf(h.start, h.end, h.until).all { it in 0..DAY } && h.after in 0..DAY && h.before in 0..DAY }
    }.getOrNull()
}
