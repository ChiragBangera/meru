package com.chiraglabs.meru.data

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LogReportTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026,12,16)
    private fun dinner(ago: Long, hour: Int, minute: Int, food: String = "") = DayLogEntity(
        kind = DayLogKind.MEAL.ordinal, label = "dinner", what = food,
        at = today.minusDays(ago).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    )

    @Test fun includesBoundaryCountsDatesOnceAndKeepsEveryMeal() {
        val rows = listOf(dinner(7,19,0), dinner(6,20,0,"rice and dal"),
            dinner(0,21,0,"rice"), dinner(0,22,0,"Soup"), dinner(1,12,0).copy(label = "lunch"))
        val r = logReport(rows, LogTopic.DINNER, today, 7, zone)
        assertEquals(3, r.points.size)
        assertEquals(2, r.days)
        assertEquals(2, r.weekdays.sum())
        assertEquals(1, r.weekdays[today.dayOfWeek.value - 1])
        assertEquals(1260, r.times!!.median)
        assertEquals(1200, r.times!!.lo)
        assertEquals(1320, r.times!!.hi)
        assertEquals("rice" to 2, r.food.first())
        assertEquals(4, logReport(rows, LogTopic.DINNER, today, 0, zone).points.size)
    }

    @Test fun emptySingleAndMidnight() {
        val rows = listOf(dinner(2,23,40), dinner(1,0,20))
        assertNull(logReport(rows, LogTopic.LUNCH, today, 30, zone).times)
        assertEquals(0, logReport(rows, LogTopic.DINNER, today, 30, zone).times!!.median)
        assertEquals(20, logReport(rows.takeLast(1), LogTopic.DINNER, today, 30, zone).times!!.median)
    }
}
