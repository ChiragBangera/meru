package com.chiraglabs.meru.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What you say before Gemini is there is kept, in order, and nowhere but in memory (TALK-R02). */
class KeptWordsTest {
    private val sent = mutableListOf<Int>()
    private val kept = KeptWords(limit = 3)
    private fun say(vararg n: Int) = n.forEach { kept.add(byteArrayOf(it.toByte())) }
    private fun open() = kept.release { sent += it[0].toInt() }

    @Test fun whatWasSaidFirstGoesFirst() {
        say(1, 2)
        assertEquals(emptyList<Int>(), sent)
        open()
        say(3)
        assertEquals(listOf(1, 2, 3), sent)
    }

    @Test fun whenMoreIsSaidThanFitsTheBeginningStaysWholeAndItIsKnown() {
        say(1, 2, 3)
        assertFalse(kept.full)
        say(4)
        assertTrue(kept.full)
        open()
        assertEquals(listOf(1, 2, 3), sent)
        assertFalse(kept.full)
    }

    @Test fun aLostConnectionKeepsWordsAgain() {
        open()
        say(1)
        kept.hold()
        say(2)
        assertEquals(listOf(1), sent)
        open()
        assertEquals(listOf(1, 2), sent)
    }

    @Test fun aCallThatEndsLeavesNothingBehind() {
        say(1, 2)
        kept.drop()
        say(3)
        open()
        assertEquals(emptyList<Int>(), sent)
    }

    @Test fun halfAMinuteFits() = assertEquals(30_000, KeptWords.FRAMES * 40)
}
