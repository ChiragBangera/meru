package com.chiraglabs.meru.live

import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** Losing the connection, getting it back, and closing it on purpose. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class GeminiConnectionTest {
    private val gemini = FakeGemini()
    private val seen = CopyOnWriteArrayList<ProviderEvent>()
    @Volatile private var ahead = 0L
    private var renewed = 0
    private val line = GeminiConnection("k", gemini.url, SessionOptions("m", "Kore", "at the start", JSONArray(), false, 200),
        renew = { renewed++; "now" }, waits = listOf(0, 20, 40, 80), giveUp = 500, answerWithin = 300,
        clock = { System.nanoTime() / 1_000_000 + ahead }) { seen += it }

    @After fun close() { line.stop(); gemini.close() }

    private fun until(what: String, yes: () -> Boolean) {
        val end = System.currentTimeMillis() + 4_000
        while (!yes()) { check(System.currentTimeMillis() < end) { "never: $what; saw $seen" }; Thread.sleep(5) }
    }
    private fun ready(n: Int) = until("ready $n times") { seen.count { it === ProviderEvent.Ready } == n }
    private fun start() { line.start(); ready(1) }
    private fun resumedWith(i: Int) = gemini.setups[i].getJSONObject("sessionResumption").optString("handle")
    private fun told(i: Int) = gemini.setups[i].getJSONObject("systemInstruction").toString()

    @Test fun aLostConnectionPicksUpTheSameConversation() {
        start(); gemini.handle("h1"); Thread.sleep(50)
        gemini.drop()
        ready(2)
        assertEquals("h1", resumedWith(1))
        assertTrue(seen.any { it == ProviderEvent.Connecting(true) })
    }

    @Test fun itKeepsTryingWhileTheNetworkIsAwayThenGivesUp() {
        start(); gemini.handle("h1"); Thread.sleep(50)
        gemini.reachable(false); gemini.drop()
        Thread.sleep(250)
        assertFalse("still trying", seen.any { it is ProviderEvent.Ended })
        until("gives up") { seen.any { it is ProviderEvent.Ended } }
        val tries = gemini.server.requestCount
        Thread.sleep(200)
        assertEquals("and stays quiet", tries, gemini.server.requestCount)
        assertTrue("with waits in between: $tries", tries in 4..12)
    }

    @Test fun theNetworkComesBackInTime() {
        start(); gemini.handle("h1"); Thread.sleep(50)
        gemini.reachable(false); gemini.drop()
        Thread.sleep(150)
        gemini.reachable(true)
        ready(2)
        assertFalse(seen.any { it is ProviderEvent.Ended })
    }

    @Test fun aDropBeforeTheFirstHandleStartsAnew() {
        start()
        gemini.drop()
        ready(2)
        assertEquals("", resumedWith(1))
        assertTrue(told(1).contains("now"))
    }

    @Test fun aRefusedHandleStartsAnewWithTheTime() {
        start(); gemini.handle("old"); Thread.sleep(50)
        gemini.refuseNext("handle not found")
        gemini.drop()
        ready(2)
        assertEquals(listOf("old", ""), listOf(resumedWith(1), resumedWith(2)))
        assertTrue(told(2).contains("now"))
        assertEquals(1, renewed)
    }

    @Test fun aWrongKeyIsNotTriedAgain() {
        gemini.refuseNext("API key not valid")
        line.start()
        until("ended") { seen.any { it is ProviderEvent.Ended } }
        Thread.sleep(150)
        assertEquals(1, gemini.setups.size)
    }

    @Test fun theVeryFirstConnectionIsNotTriedAgain() {
        gemini.reachable(false)
        line.start()
        until("ended") { seen.any { it is ProviderEvent.Ended } }
        Thread.sleep(150)
        assertEquals(1, gemini.server.requestCount)
    }

    @Test fun aPauseClosesItAndNothingReconnects() {
        start(); gemini.handle("h1"); Thread.sleep(50)
        line.pause()
        until("closed") { "pause" in gemini.closed }
        Thread.sleep(200)
        assertEquals(1, gemini.setups.size)
        assertFalse(seen.any { it is ProviderEvent.Ended || it == ProviderEvent.Connecting(true) })
        line.resume()
        ready(2)
        assertEquals("h1", resumedWith(1))
    }

    @Test fun aPauseCancelsAWaitingTry() {
        start(); gemini.handle("h1"); Thread.sleep(50)
        gemini.reachable(false); gemini.drop()
        Thread.sleep(60)
        line.pause()
        Thread.sleep(50)
        val tries = gemini.server.requestCount
        Thread.sleep(250)
        assertEquals(tries, gemini.server.requestCount)
        assertFalse(seen.any { it is ProviderEvent.Ended })
    }

    @Test fun afterTwoHoursANewConversationStarts() {
        start(); gemini.handle("h1"); Thread.sleep(50)
        line.pause()
        ahead = 2 * 3_600_000L
        line.resume()
        ready(2)
        assertEquals("", resumedWith(1))
        assertTrue(told(1).contains("now"))
    }

    @Test fun stoppingWhileItReconnectsOpensNothing() {
        start(); gemini.handle("h1"); Thread.sleep(50)
        gemini.reachable(false); gemini.drop()
        Thread.sleep(40)
        line.stop()
        gemini.reachable(true)
        Thread.sleep(250)
        assertEquals(1, gemini.setups.size)
        assertFalse(seen.any { it is ProviderEvent.Ended })
    }

    /** Nothing is written into a connection that isn't set up: it would come before the setup. */
    @Test fun nothingIsSentBeforeItIsReady() {
        line.sendText("too early"); line.correct("too early", false)
        start()
        line.sendText("in time")
        gemini.awaitClient("in time")
        assertFalse(gemini.sent("too early"))
    }
}
