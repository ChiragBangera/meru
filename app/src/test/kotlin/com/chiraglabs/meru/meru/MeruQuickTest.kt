package com.chiraglabs.meru.meru

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Meru's quick add (5 Nov, Tasks in Meru): reading, chips, Someday default, the words. */
class MeruQuickTest {

    // Tuesday 6:31, as the Prototype board.
    private val now = LocalDateTime.of(2026, 11, 3, 6, 31)
    private val today: LocalDate = now.toLocalDate()

    @Test fun readsTomorrowAtTen() {
        val q = MeruQuick("call bank tomorrow 10am")
        val d = q.draft(now)
        assertEquals("Call bank", d.title)
        assertEquals(today.plusDays(1), d.day)
        assertEquals(10 * 60, d.minute)
        assertEquals("tomorrow 10am", q.read(now)?.phrase)
        assertEquals("Tomorrow, 10:00 am", MeruQuick.whenWords(d, today, is24 = false))
        assertEquals(QuickPick.TOMORROW, q.litDay(now))
    }

    @Test fun noDateGoesToSomedayNeverToday() {
        val q = MeruQuick("buy stamps")
        val d = q.draft(now)
        assertNull(d.day)
        assertNull(d.minute)
        assertEquals("Someday", MeruQuick.whenWords(d, today, is24 = false))
        assertNull(q.litDay(now))
        assertNull(q.toTask(now).dueAt)
    }

    @Test fun keepAsTextLeavesTheDateInTheTitle() {
        val q = MeruQuick("call bank tomorrow 10am", keep = true)
        assertNull(q.read(now))
        assertEquals("Call bank tomorrow 10am", q.draft(now).title)
        assertNull(q.draft(now).day)
    }

    @Test fun aChipOverridesTheReadingAndKeepsItsTime() {
        val q = MeruQuick("call bank tomorrow 10am").tap(QuickPick.TODAY)
        val d = q.draft(now)
        assertEquals(today, d.day)
        assertEquals(10 * 60, d.minute)
        assertEquals(QuickPick.TODAY, q.litDay(now))
    }

    @Test fun somedayChipDropsTheDate() {
        val q = MeruQuick("call bank tomorrow 10am").tap(QuickPick.SOMEDAY)
        assertNull(q.draft(now).day)
        assertEquals(QuickPick.SOMEDAY, q.litDay(now))
        assertFalse(q.remindOn(now))
    }

    @Test fun tappingTheLitChipAgainLetsGo() {
        val q = MeruQuick("buy stamps").tap(QuickPick.TOMORROW).tap(QuickPick.TOMORROW)
        assertNull(q.pick)
        assertNull(q.draft(now).day)
    }

    @Test fun remindFollowsATimeUntilTapped() {
        val timed = MeruQuick("call bank tomorrow 10am")
        assertTrue(timed.remindOn(now))
        assertFalse(timed.tapRemind(now).remindOn(now))
        // All day: off until tapped, then 9 am on the day as the app.
        val allDay = MeruQuick("buy stamps").tap(QuickPick.TOMORROW)
        assertFalse(allDay.remindOn(now))
        assertTrue(allDay.tapRemind(now).toTask(now).reminderEnabled)
    }

    @Test fun highIsTheAppsHighPriority() {
        assertEquals(2, MeruQuick("file taxes", high = true).toTask(now).priority)
        assertEquals(1, MeruQuick("file taxes").toTask(now).priority)
    }

    @Test fun clearedIsEmpty() {
        val q = MeruQuick("x", keep = true, pick = QuickPick.TODAY, remind = true, high = true).cleared()
        assertEquals(MeruQuick(), q)
        assertFalse(q.hasText)
    }
}
