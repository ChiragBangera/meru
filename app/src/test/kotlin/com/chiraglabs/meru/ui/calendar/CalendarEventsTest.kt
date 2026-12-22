package com.chiraglabs.meru.ui.calendar

import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.TaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Google's events beside Meru's own day, the same in Day, Week and Month. Tuesday 22 December 2026, 8 am. */
class CalendarEventsTest {
    private val zone = ZoneId.of("America/New_York")
    private fun day(date: String) = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun at(time: String) = LocalDateTime.parse(time).atZone(zone).toInstant().toEpochMilli()
    private val today = day("2026-12-22")
    private val now = at("2026-12-22T08:00")
    private val moments = listOf(MomentEntity(id = 1, name = "Waking up", minuteOfDay = 7 * 60), MomentEntity(id = 2, name = "Bedtime", minuteOfDay = 22 * 60))
    private val book = PlanBook(moments, emptyList(), emptyList(), emptyList(), emptyList(), zone)
    private val work = CalendarSource(1, "w", "sam@example.com", "Work", 0, canEdit = true, syncOn = true)

    private fun event(id: Long, title: String, from: String, to: String, free: Boolean = false) =
        CalEvent(id, at(from), at(to), false, title, "", null, free, work, false)
    private fun allDay(id: Long, title: String, first: String, after: String, free: Boolean = true) = CalEvent(
        id, LocalDate.parse(first).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        LocalDate.parse(after).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), true, title, "", null, free, work, false,
    )
    private fun google(vararg events: CalEvent) = CalendarRead(Access.ON, events.toList())
    private fun dayUi(read: CalendarRead, on: String = "2026-12-22", tasks: List<TaskEntity> = emptyList()) =
        CalendarModel.day(emptyList(), emptyMap(), book, moments, tasks, day(on), today, now, false, zone = zone, google = read)
    private fun weekUi(read: CalendarRead) = CalendarModel.week(emptyList(), emptyMap(), book, emptyList(), today, today, now, zone, read)
    private fun monthUi(read: CalendarRead) = CalendarModel.month(emptyList(), emptyMap(), book, emptyList(), today, today, now, zone, read)

    @Test fun anEventIsABlockAtItsTimeWithItsCalendar() {
        val ui = dayUi(google(event(1, "Client call", "2026-12-22T14:00", "2026-12-22T14:45")))
        val block = ui.blocks.single()
        assertEquals(BlockLook.EVENT, block.look)
        assertEquals(14 * 60 to 14 * 60 + 45, block.from to block.to)
        assertEquals("2–2:45 pm · Work", block.meta)
        assertEquals("1 EVENT", ui.kicker)
    }

    @Test fun onlyWhatMeruCanChangeIsDragged() {
        val call = event(1, "Client call", "2026-12-22T14:00", "2026-12-22T14:45")
        fun movable(e: CalEvent) = dayUi(google(e)).blocks.single().movable
        assertTrue(movable(call))
        assertFalse("see only", movable(call.copy(source = work.copy(canEdit = false))))
        assertFalse("only Busy", movable(call.copy(busyOnly = true)))
        assertFalse("repeats", movable(call.copy(rule = "FREQ=DAILY")))
        assertFalse("over midnight", movable(event(1, "Night train", "2026-12-22T22:00", "2026-12-23T06:00")))
    }

    @Test fun anOpenTaskWithATimeIsDragged() {
        val task = TaskEntity(id = 1, title = "Send invoice", dueAt = at("2026-12-22T14:30"))
        fun movable(t: TaskEntity, on: String = "2026-12-22") = dayUi(google(), on, listOf(t)).blocks.single().movable
        assertTrue(movable(task))
        assertFalse(movable(task.copy(done = true)))
        assertFalse("a repeat's later day is only a preview", movable(task.copy(recurrence = "FREQ=DAILY"), "2026-12-23"))
    }

    @Test fun anOvernightEventShowsOnBothDaysCutAtMidnight() {
        val read = google(event(1, "Night train", "2026-12-22T22:00", "2026-12-23T06:00"))
        assertEquals(22 * 60 to 24 * 60, dayUi(read).blocks.single().let { it.from to it.to })
        assertEquals(0 to 6 * 60, dayUi(read, "2026-12-23").blocks.single().let { it.from to it.to })
        assertEquals("10 pm–6 am · Work", dayUi(read, "2026-12-23").blocks.single().meta)
        assertEquals(listOf(1, 1, 0), weekUi(read).columns.drop(1).take(3).map { it.chips.size })
    }

    @Test fun clocksChangingKeepsEventsAtTheTimeOnTheClock() {
        // New York: 2 am becomes 3 am on 14 March 2027, and 1 to 2 am happens twice on 1 November 2026.
        val spring = dayUi(google(event(1, "Run", "2027-03-14T09:00", "2027-03-14T10:00")), "2027-03-14").blocks.single()
        assertEquals(9 * 60 to 10 * 60, spring.from to spring.to)
        val begin = at("2026-11-01T01:30")
        val twice = dayUi(google(CalEvent(2, begin, begin + 45 * 60_000, false, "Backup", "", null, false, work, false)), "2026-11-01").blocks.single()
        assertEquals(90, twice.from)
        assertTrue("never ends before it starts", twice.to >= twice.from)
    }

    @Test fun anAllDayEventIsARowOnEveryDayItCovers() {
        val read = google(allDay(1, "Winter holidays", "2026-12-21", "2027-01-04"))
        val row = dayUi(read).allDay.single()
        assertEquals("to 3 Jan", row.meta)
        assertEquals(ItemLook.EVENT, row.look)
        assertTrue(dayUi(read).blocks.isEmpty())
        assertEquals("Work", dayUi(google(allDay(1, "Holiday", "2026-12-22", "2026-12-23"))).allDay.single().meta)
    }

    @Test fun aTimedEventOfADayOrMoreReadsAsAllDay() {
        val ui = dayUi(google(event(1, "Conference", "2026-12-21T09:00", "2026-12-23T17:00")))
        assertTrue(ui.blocks.isEmpty())
        assertEquals("to 23 Dec", ui.allDay.single().meta)
    }

    @Test fun dayWeekAndMonthHoldTheSameEvents() {
        val read = google(
            event(1, "Stand-up", "2026-12-22T09:00", "2026-12-22T09:15"), event(2, "Stand-up", "2026-12-22T09:00", "2026-12-22T09:15"),
            allDay(3, "Winter holidays", "2026-12-21", "2027-01-04"),
        )
        val day = dayUi(read).let { ui -> ui.blocks.map { it.key } + ui.allDay.map { it.key } }.toSet()
        assertEquals(3, day.size)
        assertEquals(day, weekUi(read).columns[1].items.map { it.key }.toSet())
        assertEquals(day, monthUi(read).cells.single { it.today }.items.map { it.key }.toSet())
    }

    @Test fun aLongEventIsOneBarAcrossTheWeekAndNotAChip() {
        val week = weekUi(google(allDay(1, "Winter holidays", "2026-12-23", "2027-01-04")))
        val bar = week.bars.single()
        assertEquals(2 to 6, bar.from to bar.to)
        assertFalse(bar.startsBefore)
        assertTrue(bar.goesOn)
        assertTrue(week.columns.all { it.chips.isEmpty() })
        assertEquals("1 EVENT", week.kicker)
    }

    @Test fun aLongEventCarriesOnInTheNextWeekOfTheMonth() {
        val month = monthUi(google(allDay(1, "Winter holidays", "2026-12-21", "2027-01-04")))
        assertEquals(listOf(0 to 6, 0 to 6), month.bars.filter { it.isNotEmpty() }.map { it.single().from to it.single().to })
        assertEquals(listOf(true, false), month.bars.filter { it.isNotEmpty() }.map { it.single().goesOn })
    }

    @Test fun freeTimeIsWhatIsLeftFromNowUntilBedtime() {
        val read = google(event(1, "Stand-up", "2026-12-22T09:00", "2026-12-22T09:15"), event(2, "Offsite", "2026-12-22T11:00", "2026-12-22T21:30"))
        assertEquals(listOf(Gap(8 * 60, 9 * 60), Gap(9 * 60 + 15, 11 * 60)), dayUi(read).free)
        assertTrue(dayUi(read, "2026-12-21").free.isEmpty())
        assertEquals(listOf(Gap(7 * 60, 22 * 60)), dayUi(read, "2026-12-23").free)
    }

    @Test fun anEventMarkedFreeLeavesTheTimeFree() =
        assertEquals(listOf(Gap(8 * 60, 22 * 60)), dayUi(google(event(1, "FYI", "2026-12-22T11:00", "2026-12-22T21:30", free = true))).free)

    @Test fun aDayAwayMarkedBusyHasNoFreeTime() =
        assertTrue(dayUi(google(allDay(1, "Offsite", "2026-12-22", "2026-12-23", free = false))).free.isEmpty())

    @Test fun freeTimeIsNeverGuessed() {
        assertTrue(dayUi(CalendarRead(Access.ON, missing = listOf("Work"))).free.isEmpty())
        assertTrue(dayUi(CalendarRead(Access.OFF)).free.isEmpty())
        assertTrue(dayUi(CalendarRead(Access.NONE)).free.isEmpty())
    }

    @Test fun theLineAtTheTopSaysWhatIsNext() {
        val ui = dayUi(google(event(1, "Client call", "2026-12-22T14:00", "2026-12-22T14:45"), event(2, "Early", "2026-12-22T07:00", "2026-12-22T07:30")))
        assertEquals("NEXT · CLIENT CALL AT 2", nextWords(ui, is24 = false))
        assertEquals("NEXT · CLIENT CALL AT 14:00", nextWords(ui, is24 = true))
        assertEquals("NOTHING PLANNED", nextWords(dayUi(google()), is24 = false))
    }

    @Test fun hidingALayerHidesOnlyThatLayer() {
        val task = TaskEntity(id = 9, title = "Send invoice", dueAt = at("2026-12-22T14:30"))
        val ui = dayUi(google(event(1, "Client call", "2026-12-22T14:00", "2026-12-22T14:45"), allDay(2, "Holiday", "2026-12-22", "2026-12-23")), tasks = listOf(task))
        val hidden = ui.without(setOf(Layer.EVENTS))
        assertEquals(listOf("Send invoice"), hidden.blocks.map { it.title })
        assertTrue(hidden.allDay.isEmpty())
        assertEquals(ui.free, hidden.free)
    }

    @Test fun aRepeatingEventSaysHowOften() {
        val tuesday = LocalDate.parse("2026-12-22")
        assertEquals("Every Tuesday", repeatWords("FREQ=WEEKLY", tuesday))
        assertEquals("Every Mon, Wed", repeatWords("FREQ=WEEKLY;BYDAY=MO,WE", tuesday))
        assertEquals("Every weekday", repeatWords("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", tuesday))
        assertEquals("Every day", repeatWords("FREQ=DAILY;COUNT=5", tuesday))
        assertEquals("Every 2 weeks", repeatWords("FREQ=WEEKLY;INTERVAL=2;BYDAY=TU", tuesday))
        assertEquals("Every month", repeatWords("FREQ=MONTHLY;BYMONTHDAY=22", tuesday))
        assertEquals("Every year", repeatWords("FREQ=YEARLY", tuesday))
        assertNull(repeatWords(null, tuesday))
    }

    @Test fun lengthsReadShort() =
        assertEquals(listOf("15 min", "1 h", "1 h 30 m"), listOf(15, 60, 90).map(::lengthWords))

    @Test fun theFreeLabelStandsWhereNoRaceCoversIt() {
        val evening = Gap(17 * 60, 22 * 60)
        fun race(from: Int, to: Int) = DayBlock(key = "$from", title = "Race", from = from, to = to, meta = "", look = BlockLook.EVENT)
        assertEquals(evening, evening.label(emptyList()))
        assertEquals("before it", Gap(17 * 60, 20 * 60), evening.label(listOf(race(20 * 60, 22 * 60))))
        assertEquals("after it", Gap(19 * 60, 22 * 60), evening.label(listOf(race(17 * 60, 19 * 60))))
        assertEquals("between two", Gap(18 * 60, 20 * 60), evening.label(listOf(race(20 * 60, 21 * 60 + 30), race(16 * 60, 18 * 60))))
        assertEquals("one inside another", Gap(20 * 60, 22 * 60), evening.label(listOf(race(17 * 60, 20 * 60), race(18 * 60, 19 * 60))))
        assertNull("no room to read it", evening.label(listOf(race(17 * 60 + 20, 22 * 60))))
    }
}
