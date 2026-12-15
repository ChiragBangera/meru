package com.chiraglabs.meru.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class PauseTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(d: LocalDate, h: Int = 0) = d.atTime(h, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `days away become the habit's own rest days, up to the return day`() {
        val oct6 = LocalDate.of(2026, 10, 6)
        val habit = HabitEntity(id = 7, title = "Meditate", pausedAt = at(oct6, 15))
        val days = Pause.restDays(habit, at(oct6.plusDays(3)), zone)
        assertEquals(listOf(at(oct6), at(oct6.plusDays(1)), at(oct6.plusDays(2))), days.map { it.day })
        assertEquals(setOf(7L), days.map { it.habitId }.toSet())
    }

    @Test
    fun `resuming on the day it was paused leaves no rest days`() {
        val d = LocalDate.of(2026, 10, 6)
        assertEquals(0, Pause.restDays(HabitEntity(title = "x", pausedAt = at(d, 9)), at(d), zone).size)
    }

    @Test
    fun `for a week comes back on the same weekday next week`() {
        val now = at(LocalDate.of(2026, 10, 6), 21)
        assertEquals(at(LocalDate.of(2026, 10, 13)), Pause.dayAfter(7, now, zone))
    }
}
