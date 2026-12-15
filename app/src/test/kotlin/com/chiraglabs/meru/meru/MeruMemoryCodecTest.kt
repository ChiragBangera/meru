package com.chiraglabs.meru.meru

import org.junit.Assert.assertEquals
import org.junit.Test

class MeruMemoryCodecTest {

    @Test
    fun `memory survives being saved`() {
        val m = MeruMemory(
            day = 1_791_331_200_000L,
            lastBudgetedAt = 1_791_355_000_000L,
            lastBloomAt = 1_791_356_000_000L,
            lastReason = BloomReason.DUE,
            lastKeys = listOf("h:3", "h:5"),
            bloomed = setOf("h:1", "h:3"),
            lastCalled = setOf("h:4"),
            paceAlerted = setOf("h:5"),
            later = mapOf("h:6" to 1_791_357_000_000L),
            laterCount = mapOf("h:6" to 1),
            notToday = setOf("t:2"),
            tuckedUntil = 1_791_360_000_000L,
            morningDone = true,
            eveningDone = false,
            lookBackDone = true,
            timesUpShown = 1_791_350_000_000L,
            bloomsToday = 4,
            allKeptDone = true,
        )
        assertEquals(m, MeruMemoryCodec.decode(MeruMemoryCodec.encode(m)))
    }

    @Test
    fun `nothing saved, or something unreadable, is a fresh memory`() {
        assertEquals(MeruMemory(), MeruMemoryCodec.decode(null))
        assertEquals(MeruMemory(), MeruMemoryCodec.decode("not json"))
        assertEquals(MeruMemory(), MeruMemoryCodec.decode(MeruMemoryCodec.encode(MeruMemory())))
    }
}
