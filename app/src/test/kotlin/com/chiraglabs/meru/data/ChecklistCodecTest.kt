package com.chiraglabs.meru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM contract for the task-checklist JSON column and its helper math.
 * Mirrors ChecklistStep-style guarantees: corrupt input degrades to empty,
 * never crashes, and helpers are Android-free.
 */
class ChecklistCodecTest {

    // ── Codec ────────────────────────────────────────────────────────────

    @Test
    fun `encode then decode preserves titles, flags, timestamps`() {
        val items = listOf(
            ChecklistItem("Milk"),
            ChecklistItem("Eggs", done = true, completedAt = 1700000000000L),
            ChecklistItem("Bread", done = true),
        )
        assertEquals(items, decodeChecklist(encodeChecklist(items)))
    }

    @Test
    fun `decode tolerates null, blank, literal empty array, garbage`() {
        assertEquals(emptyList<ChecklistItem>(), decodeChecklist(null))
        assertEquals(emptyList<ChecklistItem>(), decodeChecklist(""))
        assertEquals(emptyList<ChecklistItem>(), decodeChecklist("[]"))
        assertEquals(emptyList<ChecklistItem>(), decodeChecklist("not json at all"))
        assertEquals(emptyList<ChecklistItem>(), decodeChecklist("[{broken"))
    }

    @Test
    fun `decode skips entries with blank titles and fills defaults`() {
        val json = """[
            {"title":"  Milk  ","done":true,"completedAt":123},
            {"title":""},
            {"title":"   "},
            {"title":"Eggs"}
        ]"""
        val decoded = decodeChecklist(json)
        assertEquals(2, decoded.size)
        assertEquals(ChecklistItem("Milk", done = true, completedAt = 123L), decoded[0])
        assertEquals(ChecklistItem("Eggs"), decoded[1])
        assertNull(decoded[1].completedAt)
    }

    @Test
    fun `decode ignores non-object elements`() {
        assertEquals(1, decodeChecklist("""["junk",{"title":"Milk"}]""").size)
    }

    @Test
    fun `encode of empty list is canonical empty array`() {
        assertEquals("[]", encodeChecklist(emptyList()))
    }

    @Test
    fun `enabled-empty sentinel flags the feature but decodes to no items`() {
        assertEquals(emptyList<ChecklistItem>(), decodeChecklist(CHECKLIST_ENABLED_EMPTY))
        assertTrue(hasChecklistFeature(CHECKLIST_ENABLED_EMPTY))
        assertFalse(hasChecklistFeature("[]"))
        assertFalse(hasChecklistFeature(null))
        assertTrue(hasChecklistFeature(encodeChecklist(listOf(ChecklistItem("Milk")))))
    }

    // ── Helpers ──────────────────────────────────────────────────────────

    @Test
    fun `progress counts done over total`() {
        val items = listOf(
            ChecklistItem("A", done = true),
            ChecklistItem("B"),
            ChecklistItem("C", done = true),
        )
        assertEquals(2 to 3, checklistProgress(items))
    }

    @Test
    fun `habit steps encode and decode with lastDoneDay and reminderMinutes`() {
        val steps = listOf(
            HabitStep("Morning skincare", done = true, lastDoneDay = 1700000000000L, reminderMinutes = 480),
            HabitStep("Evening skincare", done = false, reminderMinutes = 1260),
        )
        val json = encodeSteps(steps)
        val decoded = decodeSteps(json)
        assertEquals(steps, decoded)
    }

    @Test
    fun `habit steps automatically rollover to unchecked on subsequent days`() {
        val yesterday = 1700000000000L
        val today = yesterday + 86_400_000L
        val steps = listOf(
            HabitStep("Step A", done = true, lastDoneDay = yesterday),
            HabitStep("Step B", done = true, lastDoneDay = today),
        )
        val json = encodeSteps(steps)

        // Decoded for today: Step A was done yesterday so it resets; Step B was done today so it stays checked
        val todayDecoded = decodeSteps(json, forDay = today)
        assertEquals(false, todayDecoded[0].done)
        assertEquals(true, todayDecoded[1].done)
    }

    @Test
    fun `a weekday-only step round trips and sits out weekends`() {
        val json = encodeSteps(listOf(HabitStep("Write"), HabitStep("Clear clutter", weekdaysOnly = true)))
        val steps = decodeSteps(json)
        assertFalse(steps[0].weekdaysOnly)
        assertTrue(steps[1].weekdaysOnly)
        val zone = java.time.ZoneId.systemDefault()
        val saturday = java.time.LocalDate.of(2026, 10, 10).atStartOfDay(zone).toInstant().toEpochMilli()
        val monday = java.time.LocalDate.of(2026, 10, 12).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(listOf("Write"), stepsFor(json, saturday).map { it.title })
        assertEquals(2, stepsFor(json, monday).size)
    }
}
