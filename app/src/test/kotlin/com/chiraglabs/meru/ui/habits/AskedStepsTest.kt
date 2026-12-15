package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitStep
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.encodeSteps
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AskedStepsTest {

    private fun day(date: LocalDate) = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private val journal = HabitEntity(
        id = 1,
        title = "Journal",
        trackingMode = TrackingMode.DONE.ordinal,
        stepsJson = encodeSteps(
            listOf(
                HabitStep("Today's one thing", weekdaysOnly = true),
                HabitStep("Three lines"),
                HabitStep("Gratitude"),
            ),
        ),
    )

    @Test
    fun `weekend steps keep their place in the full list`() {
        val saturday = askedSteps(journal, day(LocalDate.of(2026, 10, 17)))
        assertEquals(listOf("Three lines", "Gratitude"), saturday.map { it.title })
        assertEquals(listOf(1, 2), saturday.map { it.index })
    }

    @Test
    fun `weekdays ask every step`() {
        val monday = askedSteps(journal, day(LocalDate.of(2026, 10, 19)))
        assertEquals(listOf(0, 1, 2), monday.map { it.index })
    }
}
