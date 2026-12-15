package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.settings.HabitSortMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** The HabitFilter board's numbers, on a cut of its own sample habits. */
class HabitFilterTest {

    private val mind = 1L
    private val health = 2L
    private val quiet = 3L

    private fun item(id: Long, name: String, kind: TypeChip, status: HabitShow, tags: Set<Long>, strength: Int?, streak: Int) =
        FilterItem(id, name, kind, status, tags, strength, streak, rank = id.toInt())

    private val items = listOf(
        item(1, "Meditate", TypeChip.TIME, HabitShow.ACTIVE, setOf(mind), 86, 10),
        item(2, "Journal", TypeChip.CHECK, HabitShow.ACTIVE, setOf(mind), 71, 21),
        item(3, "Read", TypeChip.COUNT, HabitShow.ACTIVE, setOf(quiet), 48, 2),
        item(4, "Digital sunset", TypeChip.CHECK, HabitShow.ACTIVE, setOf(mind, quiet), 58, 3),
        item(5, "Problems solved", TypeChip.COUNT, HabitShow.ACTIVE, emptySet(), null, 0),
        item(6, "Daily sketch", TypeChip.TIME, HabitShow.PAUSED, setOf(quiet), 31, 0),
        item(7, "Cold shower", TypeChip.CHECK, HabitShow.ARCHIVED, setOf(health), null, 0),
    )

    @Test
    fun `default shows active and paused, not archived`() {
        val f = HabitFilter()
        assertTrue(f.isDefault)
        assertEquals(6, HabitFilters.result(items, f).size)
        assertEquals("Show 6 habits", HabitFilters.showLabel(6))
        assertEquals(2, HabitFilters.kindCount(items, f, TypeChip.TIME))
        assertEquals(1, HabitFilters.statusCount(items, HabitShow.ARCHIVED))
    }

    @Test
    fun `tags match any picked, counted within the kind`() {
        val f = HabitFilter(tagIds = setOf(mind, health))
        assertEquals(listOf("Meditate", "Journal", "Digital sunset"), HabitFilters.result(items, f).map { it.name })
        val checks = HabitFilter(kind = TypeChip.CHECK)
        assertEquals(2, HabitFilters.tagCount(items, checks, mind))
        assertEquals(0, HabitFilters.tagCount(items, checks, health)) // archived is hidden
        assertEquals("ANY OF 2", HabitFilters.tagNote(2))
        assertEquals(2, f.changes)
    }

    @Test
    fun `orders and the first up preview`() {
        val attention = HabitFilter(order = HabitSortMode.ATTENTION)
        assertEquals("Daily sketch 31 · Read 48 · Digital sunset 58 …", HabitFilters.preview(items, attention))
        val streak = HabitFilter(order = HabitSortMode.STREAK)
        assertEquals("Journal 21 · Meditate 10 · Digital sunset 3 …", HabitFilters.preview(items, streak))
        val name = HabitFilter(order = HabitSortMode.NAME, show = setOf(HabitShow.ARCHIVED))
        assertEquals("Cold shower", HabitFilters.preview(items, name))
        assertEquals("Nothing yet", HabitFilters.preview(items, HabitFilter(show = emptySet())))
        // Running totals have no strength, so they never come first for attention.
        assertEquals("Problems solved", HabitFilters.sort(HabitFilters.result(items, attention), HabitSortMode.ATTENTION).last().name)
    }

    @Test
    fun `status notes`() {
        assertEquals("Paused habits sit in their own section at the end.", HabitFilters.statusNote(HabitFilter.DEFAULT_SHOW))
        assertEquals("Pick at least one to see any habits.", HabitFilters.statusNote(emptySet()))
        assertEquals("Only paused habits, with when each comes back.", HabitFilters.statusNote(setOf(HabitShow.PAUSED)))
        assertFalse(HabitFilter(show = setOf(HabitShow.ACTIVE)).isDefault)
    }

    @Test
    fun `task only tags note`() {
        assertEquals("Home and Admin are only on tasks, so they stay off this list.", taskOnlyNote(listOf("Home", "Admin")))
        assertEquals("Home is only on tasks, so it stays off this list.", taskOnlyNote(listOf("Home")))
    }

    @Test
    fun `paused line names the day it comes back`() {
        val zone = ZoneId.of("UTC")
        fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val h = HabitEntity(title = "Language practice", pausedAt = ms(LocalDate.of(2026, 9, 28)), resumeAt = ms(LocalDate.of(2026, 10, 12)))
        assertEquals("Paused Sep 28 · back Mon, Oct 12", pausedLine(h, zone))
        assertEquals("Paused Sep 28 · no end date", pausedLine(h.copy(resumeAt = null), zone))
    }
}
