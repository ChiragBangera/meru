package com.chiraglabs.meru.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitColorsTest {

    @Test
    fun autoAssignment_isStablePerHabitId() {
        val id = 42L
        assertEquals(
            HabitAccentPalette.accentIndexFor(id),
            HabitAccentPalette.accentIndexFor(id),
        )
        val a = HabitAccentPalette.resolve("auto", id, darkTheme = false)
        val b = HabitAccentPalette.resolve("auto", id, darkTheme = false)
        assertEquals(a.key, b.key)
    }

    @Test
    fun autoAssignment_spreadsAcrossPalette() {
        val seen = (1L..40L).map { HabitAccentPalette.resolve("auto", it, darkTheme = false).key }
            .toSet()
        assertTrue(seen.size >= 4)
        assertTrue(seen.all { it in HabitAccentPalette.keys })
    }

    @Test
    fun pinnedColor_overridesAuto() {
        val habit = HabitAccentPalette.resolve("rose", 1L, darkTheme = false)
        assertEquals("rose", habit.key)
    }

    @Test
    fun unknownKey_fallsBackToAutoAssignment() {
        val auto = HabitAccentPalette.resolve("auto", 7L, darkTheme = false)
        val fallback = HabitAccentPalette.resolve("nonsense", 7L, darkTheme = false)
        assertEquals(auto.key, fallback.key)
    }

    @Test
    fun darkAndLight_resolveDistinctShades() {
        val light = HabitAccentPalette.resolve("moss", 3L, darkTheme = false)
        val dark = HabitAccentPalette.resolve("moss", 3L, darkTheme = true)
        assertNotEquals(light.main, dark.main)
    }

    @Test
    fun everyKey_resolves() {
        HabitAccentPalette.keys.forEach { key ->
            val resolved = HabitAccentPalette.resolve(key, 1L, darkTheme = false)
            assertEquals(key, resolved.key)
        }
    }
}
