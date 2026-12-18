package com.chiraglabs.meru.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Keys are persisted in backups. Match whole activity names, never parts of other habits. */
enum class LogTopic(val key: String, val title: String, val kind: DayLogKind) {
    BREAKFAST("breakfast", "Breakfast", DayLogKind.MEAL),
    LUNCH("lunch", "Lunch", DayLogKind.MEAL),
    DINNER("dinner", "Dinner", DayLogKind.MEAL),
    SNACK("snack", "Snack", DayLogKind.SNACK),
    DRINK("drink", "Drink", DayLogKind.DRINK),
    WAKE("wake", "Wake up", DayLogKind.WAKE),
    SLEEP("sleep", "Sleep", DayLogKind.SLEEP),
    MEAL("meal", "Meal", DayLogKind.MEAL);

    fun matches(h: HabitEntity) = h.logActivity == key || fromTitle(h.title) == this

    companion object {
        fun byKey(key: String?) = entries.firstOrNull { it.key == key }
        fun fromTitle(title: String) = when (val name = title.lowercase().trim().removePrefix("eat ").removePrefix("have ")) {
            "wake up", "waking" -> WAKE
            else -> byKey(name)
        }
    }
}

val DayLogEntity.topic: LogTopic get() = when (DayLogKind.entries[kind]) {
    DayLogKind.MEAL -> LogTopic.byKey(label)?.takeIf { it.kind == DayLogKind.MEAL } ?: LogTopic.MEAL
    DayLogKind.WAKE -> LogTopic.WAKE
    DayLogKind.SLEEP -> LogTopic.SLEEP
    DayLogKind.SNACK -> LogTopic.SNACK
    DayLogKind.DRINK -> LogTopic.DRINK
}

/** Later manual check-offs of converted habits belong on the same timeline. Never repeat linked entries. */
internal fun reportEvents(
    logs: List<DayLogEntity>, habits: List<HabitEntity>, sessions: List<EffortSessionEntity>,
): List<DayLogEntity> {
    val topics = habits.mapNotNull { h -> LogTopic.byKey(h.logActivity)?.let { h.id to it } }.toMap()
    if (topics.isEmpty()) return logs
    val linked = logs.mapNotNullTo(mutableSetOf()) { it.sessionId }
    return logs + sessions.mapNotNull { session ->
        val topic = topics[session.habitId] ?: return@mapNotNull null
        if (session.id in linked || session.source != EffortSource.CHECKIN.ordinal || session.loggedLater ||
            session.note.startsWith("Step: ") || Schedule.startOfDayMillis(session.startedAt) != session.day) return@mapNotNull null
        DayLogEntity(id = -session.id, kind = topic.kind.ordinal, at = session.startedAt, sessionId = session.id,
            createdAt = session.startedAt, label = if (topic.kind == DayLogKind.MEAL) topic.key else "")
    }
}

internal data class LogPoint(val date: LocalDate, val minute: Int, val entry: DayLogEntity)
internal data class LogTimes(val median: Int, val lo: Int, val hi: Int)
internal data class LogReport(
    val start: LocalDate, val end: LocalDate, val points: List<LogPoint>,
    val times: LogTimes?, val weekdays: List<Int>, val food: List<Pair<String, Int>>,
) {
    val days get() = weekdays.sum()
}

/** One point per event. Frequency and weekday counts count distinct local dates. Zero means all time. */
internal fun logReport(entries: List<DayLogEntity>, topic: LogTopic, today: LocalDate, days: Int, zone: ZoneId): LogReport {
    val from = if (days == 0) LocalDate.MIN else today.minusDays(days - 1L)
    val points = entries.asSequence().filter { it.topic == topic }.map { e ->
        val stamp = Instant.ofEpochMilli(e.at).atZone(zone)
        LogPoint(stamp.toLocalDate(), stamp.hour * 60 + stamp.minute, e)
    }.filter { it.date in from..today }.sortedBy { it.entry.at }.toList()
    val dates = points.map { it.date }.toSet()
    val counts = IntArray(7)
    dates.forEach { counts[it.dayOfWeek.value - 1]++ }
    return LogReport(if (days == 0) dates.minOrNull() ?: today else from, today, points,
        if (points.isEmpty()) null else logTimes(points.map { it.minute }), counts.toList(), logFoods(points.map { it.entry }))
}

internal fun logFoods(rows: List<DayLogEntity>) = rows.flatMap { items(it.what) }
    .groupingBy { it }.eachCount().toList().sortedByDescending { it.second }

private fun items(what: String) = what.lowercase().split(Regex(",|\\band\\b|\\bwith\\b|&|\\+")).map { it.trim().removePrefix("a ").removePrefix("some ").trim() }.filter { it.length > 1 }

// Rotate when entries span midnight so dinner at 23:40 and 00:20 centres on midnight.
internal fun logTimes(minutes: List<Int>): LogTimes {
    fun spread(xs: List<Int>) = xs.max() - xs.min()
    val turned = minutes.map { (it + 720) % 1440 }
    val useTurned = spread(turned) < spread(minutes)
    val xs = (if (useTurned) turned else minutes).sorted()
    val back = { m: Int -> if (useTurned) (m + 720) % 1440 else m }
    val median = if (xs.size % 2 == 1) xs[xs.size / 2] else (xs[xs.size / 2 - 1] + xs[xs.size / 2]) / 2
    return LogTimes(back(median), back(xs.first()), back(xs.last()))
}
