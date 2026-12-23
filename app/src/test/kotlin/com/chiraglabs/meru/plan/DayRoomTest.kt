package com.chiraglabs.meru.plan

import com.chiraglabs.meru.ui.calendar.Gap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** The free time of a day: each minute taken away once, and only where Meru may put something. */
class DayRoomTest {

    private val tuesday = LocalDate.of(2026, 12, 22)
    private val week = DayOfWeek.entries.take(5).toSet()
    private val hours = Hours(week, start = 570, end = 1110, after = 30, until = 1410, before = 30)
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun event(from: Int, to: Int) = Taken("g:$from", "Busy", from, to, What.EVENT)
    private fun room(
        taken: List<Taken> = emptyList(), date: LocalDate = tuesday, now: Int = 1110, on: LocalDate = tuesday, hours: Hours? = this.hours,
        off: Set<LocalDate> = emptySet(), whole: String? = null, wake: Int = 390, bed: Int = 1350, zone: ZoneId = berlin,
    ) = DayRoom.of(date, on.atTime(now / 60, now % 60), wake, bed, Planning(hours, off), taken, whole, zone)

    private val dinner = Taken("t:1", "Cook dinner", 1140, 1185, What.TASK)

    @Test
    fun `the evening example`() {
        val r = room(listOf(dinner, event(1245, 1290)))
        assertEquals(listOf(Gap(1185, 1245), Gap(1290, 1380)), r.free)
        assertEquals(150, r.minutes)
        assertEquals(90, r.longest)
        assertEquals(listOf(What.WORK, What.KEPT, What.TASK, What.EVENT, What.KEPT), r.taken.map { it.what })
        assertEquals(listOf(1110 to 1140, 1380 to 1410), r.taken.filter { it.what == What.KEPT }.map { it.from to it.to })
    }

    @Test
    fun `overlapping things are taken away once, and touching ones leave nothing between`() {
        assertEquals(listOf(Gap(1140, 1200), Gap(1320, 1380)), room(listOf(event(1200, 1260), event(1230, 1290), event(1290, 1320))).free)
        // An event over the end of work and the stretch after it.
        assertEquals(listOf(Gap(1170, 1380)), room(listOf(event(1080, 1170))).free)
    }

    @Test
    fun `gaps under a quarter of an hour aren't counted`() {
        val r = room(listOf(event(1140, 1230), event(1244, 1365)))
        assertEquals(listOf(Gap(1365, 1380)), r.free)
        assertEquals(15, r.minutes)
    }

    @Test
    fun `today starts at the next quarter hour`() {
        assertEquals(1155, room(now = 1141).from)
        assertEquals(1140, room(now = 1140).from)
        assertEquals(1140, room(now = 1000).from)
        assertEquals(390, room(date = LocalDate.of(2026, 12, 26)).from)
        assertEquals(0, room(now = 1420).minutes)
        assertEquals(0, room(now = 1435).minutes)
    }

    @Test
    fun `work days are filled after work, other days from waking up`() {
        assertEquals(listOf(Gap(1140, 1380)), room(date = tuesday.plusDays(1)).free)
        assertEquals(listOf(Gap(390, 1380)), room(date = LocalDate.of(2026, 12, 26)).free)
        val off = room(date = tuesday.plusDays(1), off = setOf(tuesday.plusDays(1)))
        assertEquals(listOf(Gap(390, 1380)), off.free)
        assertTrue(off.taken.none { it.what == What.WORK })
        assertEquals(listOf(Gap(390, 1410)), room(date = tuesday.plusDays(1), hours = Hours(until = 1410)).free)
        // Before the first answer there is no work, and the day runs to bedtime.
        assertEquals(listOf(Gap(390, 1350)), room(date = tuesday.plusDays(1), hours = null).free)
    }

    @Test
    fun `before work is open too, though nothing is placed there`() {
        val wednesday = tuesday.plusDays(1)
        val r = room(listOf(event(420, 450)), date = wednesday)
        assertEquals(listOf(Gap(390, 420), Gap(450, 570), Gap(1140, 1380)), r.open)
        assertEquals(listOf(Gap(1140, 1380)), r.free)
        assertEquals("what has passed isn't", listOf(Gap(480, 570), Gap(1140, 1380)), room(now = 480).open)
        val night = Hours(setOf(DayOfWeek.TUESDAY), start = 1320, end = 360, after = 60, until = 1410)
        assertEquals("a night's work and the rest after it aren't", listOf(Gap(420, 1410)), room(date = wednesday, hours = night).open)
        assertEquals(emptyList<Gap>(), room(date = wednesday, whole = "Trip").open)
    }

    @Test
    fun `work past midnight takes up both days`() {
        val night = Hours(setOf(DayOfWeek.TUESDAY), start = 1320, end = 360, after = 30, until = 1410)
        val first = room(date = tuesday, now = 600, hours = night)
        assertEquals(listOf(1320 to 1440), first.taken.filter { it.what == What.WORK }.map { it.from to it.to })
        assertEquals(listOf(Gap(600, 1320)), first.free)
        val second = room(date = tuesday.plusDays(1), hours = night)
        assertEquals(listOf(0 to 360), second.taken.filter { it.what == What.WORK }.map { it.from to it.to })
        assertEquals(listOf(Gap(390, 1410)), second.free)
        // A day off belongs to the day the work starts on.
        assertTrue(room(date = tuesday.plusDays(1), hours = night, off = setOf(tuesday)).taken.none { it.what == What.WORK })
    }

    @Test
    fun `a day that ends after midnight ends at midnight`() {
        assertEquals(listOf(Gap(1140, 1410)), room(hours = hours.copy(until = 30)).free)
        assertEquals(listOf(Gap(390, 1440)), room(date = tuesday.plusDays(1), hours = null, bed = 20).free)
    }

    @Test
    fun `an all-day event that takes up time leaves none, and is named`() {
        val r = room(whole = "Offsite")
        assertEquals(0, r.minutes)
        assertEquals(0, r.longest)
        assertEquals("Offsite", r.whole)
    }

    @Test
    fun `an hour the clock skips is never free, and one it repeats counts twice`() {
        val early = Hours(until = 600)
        val spring = room(date = LocalDate.of(2027, 3, 28), hours = early, wake = 60)
        assertEquals(listOf(Gap(60, 120), Gap(180, 600)), spring.free)
        assertEquals(480, spring.minutes)
        val autumn = room(date = LocalDate.of(2027, 10, 31), hours = early, wake = 60)
        assertEquals(listOf(Gap(60, 600)), autumn.free)
        assertEquals(600, autumn.minutes)
    }
}
