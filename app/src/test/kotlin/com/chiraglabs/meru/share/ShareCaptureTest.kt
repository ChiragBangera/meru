package com.chiraglabs.meru.share

import com.chiraglabs.meru.data.DEFAULT_MOMENTS
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.ui.tasks.TaskList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class ShareCaptureTest {
    @Test
    fun `subject wins, then words around the link, then the link itself`() {
        assertEquals(Shared("The 20-page rule", "https://example.com/20", false), ShareText.read("The 20-page rule", "https://example.com/20"))
        assertEquals(Shared("Worth a read", "https://example.com/a", false), ShareText.read(null, "Worth a read: https://example.com/a"))
        val guess = ShareText.read(null, "https://www.example.com/20-page-rule/?utm=x")
        assertEquals("example.com/20-page-rule", guess.title)
        assertTrue(guess.titleIsGuess)
        assertEquals(Shared("Call the bank", null, false), ShareText.read(null, " Call the bank "))
    }

    @Test
    fun `tonight is the first moment from 7 pm, else 8 pm, else the next half hour`() {
        val evening = LocalDateTime.of(2026, 10, 20, 14, 0)
        assertEquals(20 * 60 + 30, ShareWhens.tonightMinute(DEFAULT_MOMENTS, evening))
        assertEquals(20 * 60, ShareWhens.tonightMinute(emptyList(), evening))
        assertEquals(21 * 60 + 30, ShareWhens.tonightMinute(DEFAULT_MOMENTS, LocalDateTime.of(2026, 10, 20, 21, 10)))
        assertEquals(23 * 60 + 30, ShareWhens.tonightMinute(DEFAULT_MOMENTS, LocalDateTime.of(2026, 10, 20, 23, 50)))
    }

    @Test
    fun `this weekend is the coming Saturday, or today at the weekend`() {
        assertEquals(LocalDate.of(2026, 10, 24), ShareWhens.weekend(LocalDate.of(2026, 10, 20)))
        assertEquals(LocalDate.of(2026, 10, 25), ShareWhens.weekend(LocalDate.of(2026, 10, 25)))
        val now = LocalDateTime.of(2026, 10, 20, 9, 0)
        assertEquals(ShareDue(null, null), ShareWhens.due(ShareWhen.SOMEDAY, DEFAULT_MOMENTS, now))
        assertEquals(ShareDue(LocalDate.of(2026, 10, 21), null), ShareWhens.due(ShareWhen.TOMORROW, DEFAULT_MOMENTS, now))
        assertEquals("No date. It waits in Someday until you plan it.", ShareWhens.line(ShareWhen.SOMEDAY, DEFAULT_MOMENTS, now, false))
    }

    @Test
    fun `last saved-for practice first, paused and archived left out`() {
        val read = HabitEntity(id = 1, title = "Read", trackingMode = TrackingMode.MINUTES.ordinal)
        val walk = HabitEntity(id = 2, title = "Walk")
        val old = HabitEntity(id = 3, title = "Old", deleted = true)
        val rest = HabitEntity(id = 4, title = "Rest", pausedAt = 5L)
        assertEquals(listOf(2L, 1L), SharePractices.ordered(listOf(read, walk, old, rest), listOf(2L, 1L)).map { it.id })
        assertTrue(SharePractices.note(read).startsWith("Opens next time you start Read"))
        assertTrue(SharePractices.note(walk).startsWith("Waits on Walk’s page"))
        assertEquals("Save for Read", SharePractices.shortcutLabel("Read"))
        assertEquals("Language practice", SharePractices.shortcutLabel("Language practice"))
    }

    @Test
    fun `a task's link is a bare first line`() {
        assertEquals("https://example.com/a", TaskList.linkOf(TaskEntity(title = "x", notes = "https://example.com/a\nmore")))
        assertNull(TaskList.linkOf(TaskEntity(title = "x", notes = "see https://example.com")))
        assertEquals(1L, ShareShortcuts.habitIdOf("share_save_for_1"))
        assertNull(ShareShortcuts.habitIdOf("share_add_task"))
    }
}
