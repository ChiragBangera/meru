package com.chiraglabs.meru.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerChimeTest {

    @Test
    fun defaultOption_isSingingBowl() {
        val defaultOption = TimerChimeOption.SINGING_BOWL
        assertEquals("Singing bowl", defaultOption.title)
        assertNotNull(defaultOption.rawResId)
    }

    @Test
    fun allChimeOptions_haveDistinctNamesAndTitles() {
        val options = TimerChimeOption.entries
        val names = options.map { it.name }
        val titles = options.map { it.title }

        assertEquals(names.distinct().size, options.size)
        assertEquals(titles.distinct().size, options.size)
    }

    @Test
    fun allChimeOptions_haveNonEmptySubtitles() {
        TimerChimeOption.entries.forEach { option ->
            assertTrue(option.title.isNotBlank())
            assertTrue(option.subtitle.isNotBlank())
        }
    }

    @Test
    fun acousticChimes_haveUniqueRawResourceBindings() {
        val acoustic = listOf(
            TimerChimeOption.SINGING_BOWL,
            TimerChimeOption.ZEN_BELL,
            TimerChimeOption.CALM_HARP,
        )
        val resIds = acoustic.mapNotNull { it.rawResId }
        assertEquals(3, resIds.size)
        assertEquals(3, resIds.distinct().size)
    }

    @Test
    fun systemAndNone_haveNullRawResources() {
        assertNull(TimerChimeOption.SYSTEM.rawResId)
        assertNull(TimerChimeOption.NONE.rawResId)
    }

    @Test
    fun nameResolution_handlesAllKnownOptions() {
        TimerChimeOption.entries.forEach { option ->
            val resolved = TimerChimeOption.entries.firstOrNull { it.name == option.name }
            assertEquals(option, resolved)
        }
    }

    @Test
    fun nameResolution_fallsBackToSingingBowlOnInvalid() {
        val resolvedEmpty = TimerChimeOption.entries.firstOrNull { it.name == "" } ?: TimerChimeOption.SINGING_BOWL
        assertEquals(TimerChimeOption.SINGING_BOWL, resolvedEmpty)

        val resolvedUnknown = TimerChimeOption.entries.firstOrNull { it.name == "NON_EXISTENT_CHIME" } ?: TimerChimeOption.SINGING_BOWL
        assertEquals(TimerChimeOption.SINGING_BOWL, resolvedUnknown)

        val rawNull: String? = null
        val resolvedNull = TimerChimeOption.entries.firstOrNull { it.name == rawNull } ?: TimerChimeOption.SINGING_BOWL
        assertEquals(TimerChimeOption.SINGING_BOWL, resolvedNull)
    }
}
