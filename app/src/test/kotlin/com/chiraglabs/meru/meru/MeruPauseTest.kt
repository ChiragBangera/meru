package com.chiraglabs.meru.meru

import com.chiraglabs.meru.meru.MeruFixtures.MIN
import com.chiraglabs.meru.meru.MeruFixtures.at
import com.chiraglabs.meru.meru.MeruFixtures.hm
import com.chiraglabs.meru.meru.MeruFixtures.inputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Meru 0.4 slice 4 (Build board): blooms wait for a pause, listed apps tuck the bead, past-window habits still count. */
class MeruPauseTest {

    private val day = MeruMemory(day = MeruFixtures.TODAY, morningDone = true)
    private val meditate = MeruFixtures.meditate

    private fun busy(minute: Int, items: List<MeruItem> = listOf(meditate), memory: MeruMemory = day, lastPauseAt: Long = 0L, tuckApp: Boolean = false, atRest: Boolean = false) =
        MeruEngine.decide(inputs(minute, items, bead = true, lastPauseAt = lastPauseAt, atRest = atRest, tuckApp = tuckApp), memory)

    @Test
    fun bloomWaitsForAPause() {
        val f = busy(hm(6, 40))
        assertNull("you're in an app: the bloom waits", f.bloom)
        assertEquals("it remembers when it came due", at(hm(6, 40)), f.memory.waitingSince)
        // Main board, decision 8: "Something comes due while you're mid-scroll: the bead shows dawn and waits."
        assertEquals("the bead shows dawn while it waits", BeadSky.DAWN, f.bead!!.sky)
        assertEquals(BeadLight.SOON, f.bead!!.light)
        assertEquals("a wake is armed for the deadline", at(hm(6, 50)), f.nextWakeAt)
        assertTrue("the deadline's wake is exact: never more than 10 minutes", f.exact)

        // You leave the app at 6:44: that's a pause.
        val g = busy(hm(6, 44), memory = f.memory, lastPauseAt = at(hm(6, 44)))
        assertEquals(BloomReason.DUE, g.bloom!!.reason)
        assertEquals(0L, g.memory.waitingSince)
    }

    @Test
    fun aHeldBloomNamesWhatWaits() {
        // Screens04 board 4: the Usage ask names the item that waited.
        assertEquals(listOf("h:1"), busy(hm(6, 40)).waitingKeys)
        assertEquals("held for a listed app too", listOf("h:1"), busy(hm(6, 40), tuckApp = true).waitingKeys)
        assertTrue("nothing waits once it blooms", busy(hm(6, 40), atRest = true).waitingKeys.isEmpty())
    }

    @Test
    fun pauseWaitIsTenMinutesAtMost() {
        val f = busy(hm(6, 40))
        assertNull(busy(hm(6, 49), memory = f.memory).bloom)
        val g = busy(hm(6, 50), memory = f.memory)
        assertNotNull("ten minutes on, it blooms anyway", g.bloom)
    }

    @Test
    fun aRecentPauseCounts() {
        // Unlocked 30 s before it came due: that unlock is the pause.
        assertNotNull(busy(hm(6, 40), lastPauseAt = at(hm(6, 40)) - 30_000L).bloom)
        // On the home screen: a pause that lasts.
        assertNotNull(busy(hm(6, 40), atRest = true).bloom)
    }

    @Test
    fun firmNeverWaits() {
        val firm = meditate.copy(nudge = Nudge.FIRM)
        val f = busy(hm(6, 40), listOf(firm))
        assertEquals(BloomKind.FIRM, f.bloom!!.kind)
    }

    @Test
    fun withoutTheBeadNothingWaits() {
        val f = MeruEngine.decide(inputs(hm(6, 40), listOf(meditate), atRest = false), day)
        assertNotNull("0.2's card and peek exactly", f.peek)
    }

    @Test
    fun waitingForgetsWhatWasKept() {
        val f = busy(hm(6, 40))
        val kept = meditate.copy(done = true, amount = 20.0)
        val g = busy(hm(6, 42), listOf(kept), memory = f.memory)
        assertEquals(0L, g.memory.waitingSince)
    }

    @Test
    fun tuckAppHoldsAndTucks() {
        val f = busy(hm(6, 40), tuckApp = true, atRest = true)
        assertNull("a listed app in front: nothing blooms", f.bloom)
        assertTrue("tucked to the crescent", f.bead!!.shy)
        assertTrue("something waits, so Meru watches for you leaving", f.memory.waitingSince > 0L)
        // You leave the video at 6:52: one bloom, bundling what came due meanwhile.
        val stretch = MeruFixtures.stretch.copy(nudgeAt = hm(6, 50), windowStart = hm(6, 50))
        val g = busy(hm(6, 52), listOf(meditate, stretch), memory = f.memory, lastPauseAt = at(hm(6, 52)))
        assertEquals(listOf("h:1", "h:3"), g.bloom!!.keys)
        // Firm still blooms over a video.
        assertEquals(BloomKind.FIRM, busy(hm(6, 40), listOf(meditate.copy(nudge = Nudge.FIRM)), tuckApp = true).bloom!!.kind)
    }

    @Test
    fun pastWindowStillCounts() {
        // 7:30: Meditate's window closed at 7:10 and it wasn't kept.
        val items = listOf(meditate, MeruFixtures.stretch)
        val card = MeruEngine.dayCard(inputs(hm(7, 30), items, bead = true), day)
        assertEquals("both still count today", "2 left today", card.title)
        assertEquals(listOf("h:1"), card.stillCounts.map { it.key })
        assertTrue("not in Later today too", card.later.none { it.key == "h:1" })
        // Not today takes it off.
        val skipped = MeruEngine.notToday(day, "h:1")
        val c2 = MeruEngine.dayCard(inputs(hm(7, 30), items, bead = true), skipped)
        assertEquals("1 left today", c2.title)
        assertTrue(c2.stillCounts.isEmpty())
    }

    @Test
    fun sampleTuesdayUnchangedAtRest() {
        // The phone at rest all day: 0.4's waiting changes nothing.
        val f = MeruEngine.decide(inputs(hm(6, 40), MeruFixtures.tuesday, bead = true), day)
        assertEquals(BloomReason.DUE, f.bloom!!.reason)
        @Suppress("UNUSED_VARIABLE") val unused = MIN
    }

    @Test
    fun screenOffWaitStaysSunrise() {
        // Beads04 state 03: waiting for the unlock with the screen off is still sunrise.
        val f = MeruEngine.decide(inputs(hm(6, 40), listOf(meditate), bead = true, screenOn = false, atRest = false), day)
        assertNull(f.bloom)
        assertEquals(BeadSky.SUNRISE, f.bead!!.sky)
    }

    @Test
    fun firmBloomDoesNotRestartTheWait() {
        val f = busy(hm(6, 40))
        val firm = MeruFixtures.stretch.copy(key = "h:9", title = "Pills", nudge = Nudge.FIRM, nudgeAt = hm(6, 45), windowStart = hm(6, 45), windowEnd = hm(7, 30))
        val g = busy(hm(6, 45), listOf(meditate, firm), memory = f.memory)
        assertEquals(BloomKind.FIRM, g.bloom!!.kind)
        assertEquals("the held bloom's 10 minutes still run from 6:40", at(hm(6, 40)), g.memory.waitingSince)
        assertNull(busy(hm(6, 46), listOf(meditate, firm.copy(done = true)), memory = g.memory).bloom)
        val h = busy(hm(6, 50), listOf(meditate, firm.copy(done = true)), memory = g.memory)
        assertEquals("6:50 deadline holds", BloomReason.DUE, h.bloom?.reason)
    }

    @Test
    fun withoutUsageAccessItStillBloomsAtTen() {
        // No Usage access: never at rest, only the unlock, a call ending or something kept count.
        val f = busy(hm(6, 40), atRest = false, lastPauseAt = at(hm(6, 20)))
        assertNull("an unlock 20 minutes ago isn't this pause", f.bloom)
        assertNull(busy(hm(6, 49), memory = f.memory, atRest = false, lastPauseAt = at(hm(6, 20))).bloom)
        assertNotNull(busy(hm(6, 50), memory = f.memory, atRest = false, lastPauseAt = at(hm(6, 20))).bloom)
    }

    @Test
    fun waitInTheFutureIsForgotten() {
        // The clock was set back: a wait that "began" at 7:00 doesn't hold until 7:10.
        val f = busy(hm(6, 41), memory = day.copy(waitingSince = at(hm(7, 0))))
        assertEquals(at(hm(6, 41)), f.memory.waitingSince)
        assertNotNull(busy(hm(6, 51), memory = f.memory).bloom)
    }

    @Test
    fun pacedCountPastItsWindowNeverBlooms() {
        // Water 8:00 to 20:00, nothing in: at 20:05 it is past its window (decision 7).
        val water = MeruFixtures.water.copy(windowStart = hm(8), windowEnd = hm(20))
        val f = MeruEngine.decide(inputs(hm(20, 5), listOf(water), bead = true), day.copy(eveningDone = true, lookBackDone = true))
        assertTrue("no pace bloom past the window", f.bloom?.reason != BloomReason.PACE)
        assertNull("no behind count on the bead", f.bead!!.behindKey)
        assertTrue("the card isn't Behind", f.card.state != CardState.BEHIND)
        // No window, only its pace (8:00 to 20:00): the last dose ends its day the same way.
        val paceOnly = MeruFixtures.water.copy(windowStart = null, windowEnd = null)
        val lastDose = paceOnly.pace.maxOf { it.first }
        val p = MeruEngine.decide(inputs(lastDose + 5, listOf(paceOnly), bead = true), day.copy(eveningDone = true, lookBackDone = true))
        assertTrue("no pace bloom after the last dose", p.bloom?.reason != BloomReason.PACE)
        assertNull("no behind count after the last dose", p.bead!!.behindKey)
        // Inside the window it still blooms two behind.
        val g = MeruEngine.decide(inputs(hm(10), listOf(water), bead = true), day)
        assertEquals(BloomReason.PACE, g.bloom?.reason)
    }

    @Test
    fun appInFrontReadOnlyWhenSomethingWouldBloom() {
        assertTrue("Meditate is due at 6:40", MeruEngine.wouldBloom(inputs(hm(6, 40), listOf(meditate), bead = true), day))
        assertTrue("one already waits", MeruEngine.wouldBloom(inputs(hm(6, 20), listOf(meditate), bead = true), day.copy(waitingSince = at(hm(6, 15)))))
        assertTrue("nothing due at 6:00", !MeruEngine.wouldBloom(inputs(hm(6, 0), listOf(meditate), bead = true), day))
        assertTrue("Firm never waits, so no read", !MeruEngine.wouldBloom(inputs(hm(6, 40), listOf(meditate.copy(nudge = Nudge.FIRM)), bead = true), day))
    }

    @Test
    fun unknownAppInFrontIsNotAPause() {
        val launchers = setOf("com.home")
        assertTrue(!MeruPauses.frontOf(null, "com.chiraglabs.meru", launchers, emptySet()).atRest)
        assertTrue(MeruPauses.frontOf("com.home", "com.chiraglabs.meru", launchers, emptySet()).atRest)
        val video = MeruPauses.frontOf("com.video", "com.chiraglabs.meru", launchers, setOf("com.video"))
        assertTrue(!video.atRest && video.tuckApp)
    }

    @Test
    fun watchStopsTenMinutesFromTheCurrentWait() {
        val since = 1_000_000L
        val until = since + MeruPauses.WATCH_MS
        assertTrue(MeruPauses.shouldWatch(true, true, since + 9 * MIN, until))
        assertTrue("ten minutes, listed app or not", !MeruPauses.shouldWatch(true, true, until, until))
        assertTrue("no Usage access: nothing read", !MeruPauses.shouldWatch(true, false, since, until))
        assertTrue("nothing waits: nothing read", !MeruPauses.shouldWatch(false, true, since, until))
    }
}
