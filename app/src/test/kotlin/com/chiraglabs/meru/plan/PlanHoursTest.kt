package com.chiraglabs.meru.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class PlanHoursTest {
    @get:Rule val folder = TemporaryFolder()
    private val file get() = folder.root.resolve("plan.json")
    private val today = LocalDate.of(2026, 12, 22)
    private fun open(day: LocalDate = today) = PlanHours(file) { day }
    private val week = DayOfWeek.entries.take(5).toSet()
    private val hours = Hours(week, start = 570, end = 1110, after = 30, until = 1410, before = 30)

    @Test
    fun `nothing is known at first, and reminders are on`() {
        val s = open().state.value
        assertNull(s.hours)
        assertTrue(s.remind)
        assertFalse(s.works(today))
    }

    @Test
    fun `everything is still there after closing Meru`() {
        open().apply { save(hours); work(today, false); remind(false); keep(today, "t:4") }
        val s = open().state.value
        assertEquals(Planning(hours, off = setOf(today), remind = false, kept = mapOf(today to setOf("t:4"))), s)
        assertFalse(s.works(today))
        assertTrue(s.works(today.plusDays(1)))
        assertFalse(s.works(LocalDate.of(2026, 12, 26)))
        open().work(today, true)
        assertTrue(open().state.value.works(today))
    }

    @Test
    fun `no set hours is an answer too`() {
        open().save(Hours(until = 1410))
        assertEquals(Hours(until = 1410), open().state.value.hours)
        assertFalse(open().state.value.works(today))
    }

    @Test
    fun `days that are over are forgotten`() {
        open().apply { work(today, false); keep(today, "t:4") }
        open(today.plusDays(2)).remind(true)
        val s = open(today.plusDays(2)).state.value
        assertTrue(s.off.isEmpty() && s.kept.isEmpty())
    }

    @Test
    fun `a file cut short or with odd values starts afresh`() {
        open().save(hours)
        file.writeText(file.readText().dropLast(20))
        assertEquals(Planning(), open().state.value)
        file.writeText("""{"hours":{"days":[1,9],"start":-5,"end":99999,"until":1410}}""")
        assertNull(open().state.value.hours)
    }
}
