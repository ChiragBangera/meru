package com.chiraglabs.meru.meru

import com.chiraglabs.meru.meru.MeruFixtures.hm
import com.chiraglabs.meru.meru.MeruFixtures.inputs
import com.chiraglabs.meru.meru.MeruFixtures.meditate
import com.chiraglabs.meru.meru.MeruFixtures.read
import com.chiraglabs.meru.meru.MeruFixtures.stretch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 16 Nov canvas pass: the words a card row (and the widget) shows for a running total and a part-sat timer. */
class MeruCardWordsTest {

    private val problems = MeruItem(key = "h:8", title = "Problems solved", kind = MeruKind.TOTAL, amount = 3.0, target = 1.0, unit = "problems")

    private fun rows(vararg items: MeruItem) =
        MeruEngine.dayCard(inputs(hm(11), items.toList()), MeruMemory()).let { it.later + it.stillCounts }

    @Test
    fun `a running total says how many today, never N of its step`() {
        val row = rows(problems).first { it.key == "h:8" }
        assertEquals("3 today", row.sub)
        // The widget adds no "3 of 1" in front of it.
        assertNull(row.count)
    }

    @Test
    fun `a part-sat timer reads in whole minutes`() {
        // Read (13:20) leads as next; Stretch, part sat, waits in the list at 18:00.
        val part = stretch.copy(amount = 1.4, nudgeAt = hm(18), windowStart = hm(18), windowEnd = hm(18, 40))
        val row = rows(part, read, meditate.copy(done = true)).first { it.key == "h:3" }
        assertEquals("1 of 10 min", row.sub)
    }
}
