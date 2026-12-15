package com.chiraglabs.meru.data

import java.time.Instant
import java.time.ZoneId

/**
 * Pausing (Edit habit › Pause). A paused habit leaves Today and stops
 * nudging; its paused days never count against strength or the streak. When
 * it comes back, the days it was away are written as its own rest days, so
 * scoring keeps skipping them after the pause itself is gone.
 */
object Pause {
    /** Local midnight of each day from the pause's first day up to, not including, [untilDay]. */
    fun restDays(habit: HabitEntity, untilDay: Long, zone: ZoneId = ZoneId.systemDefault()): List<RestDayEntity> {
        val from = habit.pausedAt ?: return emptyList()
        var date = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
        val end = Instant.ofEpochMilli(untilDay).atZone(zone).toLocalDate()
        val out = ArrayList<RestDayEntity>()
        while (date.isBefore(end)) {
            out += RestDayEntity(day = date.atStartOfDay(zone).toInstant().toEpochMilli(), habitId = habit.id)
            date = date.plusDays(1)
        }
        return out
    }

    /** Local midnight [days] after today: "For a week" comes back a week from today. */
    fun dayAfter(days: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(days).atStartOfDay(zone).toInstant().toEpochMilli()

    /** Brings back every habit whose return day has come. */
    suspend fun resumeDue(habitDao: HabitDao, planDao: PlanDao?, now: Long = System.currentTimeMillis()) {
        habitDao.dueToResume(now).forEach { h ->
            planDao?.insertRestDays(restDays(h, h.resumeAt!!))
            habitDao.resume(h.id)
        }
    }
}
