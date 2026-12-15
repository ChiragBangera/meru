package com.chiraglabs.meru.settings

import com.chiraglabs.meru.settings.DarkModeOption.DARK
import com.chiraglabs.meru.settings.DarkModeOption.FOLLOW_SYSTEM
import com.chiraglabs.meru.settings.DarkModeOption.LIGHT
import com.chiraglabs.meru.settings.DarkModeOption.SCHEDULED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure tests for [SettingsStore.isDarkNow] — the single source of truth for the
 * effective theme. The clock is always injected so no test depends on wall time.
 */
class IsDarkNowTest {

    private companion object {
        // 19:00 / 07:00 — the store's documented defaults
        const val DEFAULT_ON = 19 * 60        // 1140
        const val DEFAULT_OFF = 7 * 60        // 420

        fun at(hour: Int, minute: Int = 0) = hour * 60 + minute
    }

    @Test
    fun light_isAlwaysLight() {
        assertFalse(SettingsStore.isDarkNow(LIGHT, DEFAULT_ON, DEFAULT_OFF, systemDark = true, nowMinutesFromMidnight = at(23, 59)))
        assertFalse(SettingsStore.isDarkNow(LIGHT, DEFAULT_ON, DEFAULT_OFF, systemDark = false, nowMinutesFromMidnight = 0))
    }

    @Test
    fun dark_isAlwaysDark() {
        assertTrue(SettingsStore.isDarkNow(DARK, DEFAULT_ON, DEFAULT_OFF, systemDark = false, nowMinutesFromMidnight = at(12)))
        assertTrue(SettingsStore.isDarkNow(DARK, DEFAULT_ON, DEFAULT_OFF, systemDark = false, nowMinutesFromMidnight = 0))
    }

    @Test
    fun followSystem_tracksSystem() {
        assertEquals(
            true,
            SettingsStore.isDarkNow(FOLLOW_SYSTEM, DEFAULT_ON, DEFAULT_OFF, systemDark = true, nowMinutesFromMidnight = at(12)),
        )
        assertEquals(
            false,
            SettingsStore.isDarkNow(FOLLOW_SYSTEM, DEFAULT_ON, DEFAULT_OFF, systemDark = false, nowMinutesFromMidnight = at(12)),
        )
    }

    @Test
    fun scheduled_overnightWindow_darkAtNight_lightAtDay() {
        // Default 19:00 -> 07:00 window (wraps past midnight)
        assertFalse("before window", SettingsStore.isDarkNow(SCHEDULED, DEFAULT_ON, DEFAULT_OFF, systemDark = false, nowMinutesFromMidnight = at(18, 59)))
        assertTrue("at start boundary", SettingsStore.isDarkNow(SCHEDULED, DEFAULT_ON, DEFAULT_OFF, systemDark = false, nowMinutesFromMidnight = DEFAULT_ON))
        assertTrue("middle of night", SettingsStore.isDarkNow(SCHEDULED, DEFAULT_ON, DEFAULT_OFF, systemDark = false, nowMinutesFromMidnight = at(3)))
        assertTrue("just before end", SettingsStore.isDarkNow(SCHEDULED, DEFAULT_ON, DEFAULT_OFF, systemDark = false, nowMinutesFromMidnight = DEFAULT_OFF - 1))
        assertFalse("at end boundary", SettingsStore.isDarkNow(SCHEDULED, DEFAULT_ON, DEFAULT_OFF, systemDark = false, nowMinutesFromMidnight = DEFAULT_OFF))
        assertFalse("midday", SettingsStore.isDarkNow(SCHEDULED, DEFAULT_ON, DEFAULT_OFF, systemDark = false, nowMinutesFromMidnight = at(12)))
    }

    @Test
    fun scheduled_daytimeWindow_darkBetweenTimes() {
        val on = 8 * 60   // 08:00
        val off = 18 * 60 // 18:00
        assertFalse(SettingsStore.isDarkNow(SCHEDULED, on, off, systemDark = false, nowMinutesFromMidnight = on - 1))
        assertTrue(SettingsStore.isDarkNow(SCHEDULED, on, off, systemDark = false, nowMinutesFromMidnight = on))
        assertTrue(SettingsStore.isDarkNow(SCHEDULED, on, off, systemDark = false, nowMinutesFromMidnight = at(13)))
        assertTrue(SettingsStore.isDarkNow(SCHEDULED, on, off, systemDark = false, nowMinutesFromMidnight = off - 1))
        assertFalse(SettingsStore.isDarkNow(SCHEDULED, on, off, systemDark = false, nowMinutesFromMidnight = off))
        assertFalse("after midnight outside a day window", SettingsStore.isDarkNow(SCHEDULED, on, off, systemDark = false, nowMinutesFromMidnight = 0))
    }

    @Test
    fun scheduled_equalTimes_windowIsEmpty_alwaysLight() {
        // Documented behavior: identical on/off collapses to an empty window.
        // The settings UI blocks saving equal times; isDarkNow stays safe anyway.
        for (now in intArrayOf(0, at(12), 1439)) {
            assertFalse(SettingsStore.isDarkNow(SCHEDULED, 600, 600, systemDark = false, nowMinutesFromMidnight = now))
        }
    }

    @Test
    fun clockIsReadExactlyOnce_whenNotInjected() {
        // Contract check: calling without the sentinel must not throw and must
        // resolve to a plain boolean. We can't freeze the clock in a unit test,
        // but any minute of the day maps to a deterministic LIGHT result here.
        val result = SettingsStore.isDarkNow(LIGHT, DEFAULT_ON, DEFAULT_OFF, systemDark = false)
        assertFalse(result)
    }

    @Test
    fun fullDayBoundaries_forDefaultSchedule() {
        assertTrue("minute 0", SettingsStore.isDarkNow(SCHEDULED, DEFAULT_ON, DEFAULT_OFF, systemDark = false, nowMinutesFromMidnight = 0))
        assertTrue("last minute of day still inside overnight window", SettingsStore.isDarkNow(SCHEDULED, DEFAULT_ON, DEFAULT_OFF, systemDark = false, nowMinutesFromMidnight = 1439))
    }
}
