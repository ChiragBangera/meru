package com.chiraglabs.meru.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A task's place on one day: [minute] is null for any time, [minutes] for no known length. [planned]: when you mean to do it, not when it's due. */
data class TaskTime(val minute: Int?, val minutes: Int?, val planned: Boolean)

/** The day it's planned for, or null: it has none, or that day is over. */
fun TaskEntity.plannedFor(today: LocalDate): LocalDate? =
    if (plannedMinute == null) null else plannedDay?.let(LocalDate::ofEpochDay)?.takeIf { !it.isBefore(today) }

/**
 * When this task is on [day], or null when it isn't: its planned time first, then its due date.
 * Only for showing when you'll do it. Late, due and repeating are about [TaskEntity.dueAt] alone.
 */
fun TaskEntity.timeOn(day: LocalDate, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): TaskTime? {
    if (plannedFor(today) == day) return TaskTime(plannedMinute, plannedMinutes ?: durationMinutes, planned = true)
    val due = dueAt?.let { Instant.ofEpochMilli(it).atZone(zone) }?.takeIf { it.toLocalDate() == day } ?: return null
    return TaskTime(if (allDay) null else due.hour * 60 + due.minute, durationMinutes, planned = false)
}
