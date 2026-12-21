package com.chiraglabs.meru.ui.calendar

import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.TaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** What Day, Week and Month leave out, fold and say. */
class CalendarViewRulesTest {
    private val zone = ZoneId.of("America/New_York")
    private val date = LocalDate.parse("2026-12-24")
    private val source = CalendarSource(1, "f", "sam@example.com", "Family", 0, canEdit = true, syncOn = true)
    private fun at(time: String) = LocalDateTime.parse(time).atZone(zone).toInstant().toEpochMilli()
    private fun utc(day: String) = LocalDate.parse(day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun event(from: String, to: String) = CalEvent(1, at(from), at(to), false, "Stand-up", "", null, false, source, false)
    private val holiday = CalEvent(2, utc("2026-12-21"), utc("2027-01-04"), true, "Winter holidays", "", null, true, source, false)
    private val habit = HabitEntity(id = 1, title = "Water")
    private val task = TaskEntity(id = 1, title = "Pay rent")
    private fun row(key: String, h: HabitEntity? = null, e: CalEvent? = null, t: TaskEntity? = null) = AllDayRow(key, key, "", habit = h, task = t, event = e)
    private fun item(key: String, minute: Int?, look: ItemLook, h: HabitEntity? = null, t: TaskEntity? = null, e: CalEvent? = null) = CalItem(key, key, minute, look, habit = h, task = t, event = e)

    @Test fun aLongAllDayListFoldsToOneHabitAndOneEvent() {
        val rows = listOf(row("Water", habit), row("Vitamins", habit), row("Winter holidays", e = holiday), row("Pay rent", t = task))
        assertEquals(listOf("Water", "Winter holidays"), folded(rows).map { it.key })
        assertEquals("three rows are short enough", 3, folded(rows.take(3)).size)
        assertEquals("without events, the first two", listOf("a", "b"), folded(listOf(row("a", habit), row("b", habit), row("c", habit), row("d", habit))).map { it.key })
    }

    @Test fun freeTimeSaysFromWhenToWhenAndHowLong() {
        assertEquals("Free 11:30–1 · 1 h 30 m", Gap(690, 780).words(false))
        assertEquals("Free 17:00–19:00 · 2 h", Gap(1020, 1140).words(true))
    }

    @Test fun addingInAGapStartsInsideIt() {
        assertEquals(690, Gap(685, 780).start)
        assertEquals(690, Gap(690, 780).start)
    }

    @Test fun hidingALayerKeepsTheNowLineBetweenWhatIsLeft() {
        val e1 = item("e1", 540, ItemLook.EVENT, e = event("2026-12-24T09:00", "2026-12-24T09:15"))
        val t1 = item("t1", 600, ItemLook.TASK, t = task)
        val e2 = item("e2", 840, ItemLook.EVENT, e = event("2026-12-24T14:00", "2026-12-24T15:00"))
        val column = WeekColumn(0, "Thu", 24, true, false, listOf(item("h", 420, ItemLook.KEPT, h = habit), e1, t1, e2), nowAt = 2)
        val left = column.without(setOf(Layer.EVENTS))
        assertEquals(listOf("t1"), left.chips.map { it.key })
        assertEquals("the task is before now", 1, left.nowAt)
        assertTrue(column.without(setOf(Layer.HABITS)).habits.isEmpty())
        assertEquals(2, column.without(setOf(Layer.HABITS)).nowAt)
    }

    @Test fun hidingHabitsTakesTheRingAndHidingEventsTheBars() {
        val cell = MonthCell(0, 24, true, false, false, listOf(item("h", null, ItemLook.PLANNED, h = habit)), listOf(Arc.PLANNED))
        val month = CalendarMonthUi("", "", listOf(cell), listOf(listOf(EventBar(holiday, 0, 6, 0, false, true))))
        assertTrue(month.without(setOf(Layer.HABITS)).cells.single().arcs.isEmpty())
        assertTrue(month.without(setOf(Layer.EVENTS)).bars.single().isEmpty())
        assertEquals(1, month.without(setOf(Layer.TASKS)).bars.single().size)
    }

    @Test fun theDayListSaysWhenAndWhat() {
        val holidays = item("w", null, ItemLook.EVENT, e = holiday)
        assertEquals("all day" to "Family · to 3 Jan", holidays.timeWords(date, false, zone) to holidays.moreWords(date, zone))
        val standUp = item("s", 540, ItemLook.EVENT, e = event("2026-12-24T09:00", "2026-12-24T09:15"))
        assertEquals("9 am" to "Family · 15 min", standUp.timeWords(date, false, zone) to standUp.moreWords(date, zone))
        val train = item("n", 0, ItemLook.EVENT, e = event("2026-12-23T22:00", "2026-12-24T06:00"))
        assertEquals("to 6 am", train.timeWords(date, false, zone))
        val rent = item("t", null, ItemLook.OVERDUE, t = task)
        assertEquals("any time" to "Task, overdue", rent.timeWords(date, false, zone) to rent.moreWords(date, zone))
    }

    @Test fun theDayListSumsUpHabits() {
        assertEquals("Planned", habitWords(listOf(item("a", null, ItemLook.PLANNED, habit), item("b", null, ItemLook.PLANNED, habit))))
        assertEquals("1 of 3 kept", habitWords(listOf(item("a", null, ItemLook.KEPT, habit), item("b", null, ItemLook.MISSED, habit), item("c", null, ItemLook.NOW, habit))))
        assertEquals("0 of 1 kept", habitWords(listOf(item("a", null, ItemLook.MISSED, habit))))
    }
}
