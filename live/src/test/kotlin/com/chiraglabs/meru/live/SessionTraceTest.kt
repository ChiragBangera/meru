package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class SessionTraceTest {
    @Test fun oneTurnKeepsOneOutcome() {
        val server = FakeGemini()
        val events = Recorder()
        val meru = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE, existingLunch = true)
        lateinit var session: LiveSession
        val engine = Tools(meru, null, heard = { session.heard() }, turn = { session.utterance })
        session = LiveSession("test", "mock", "Kore", "fixed", JSONArray(), false,
            engine::run, { null }, events, isWrite = Brain::changed, socketUrl = server.url)
        try {
            session.start()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!events.ready && System.nanoTime() < deadline) Thread.sleep(10)
            assertTrue(events.ready)
            server.hears("I drank two glasses of water")
            val add = JSONObject().put("habit", "h2").put("amount", 2).put("said", "two glasses of water")
            server.sendToolCalls("add_count" to add, "add_count" to add)
            val replies = JSONObject(server.awaitClient("functionResponses")).getJSONObject("toolResponse")
                .getJSONArray("functionResponses")
            assertEquals(2, replies.length())
            for (index in 0..1) {
                val result = replies.getJSONObject(index)
                assertEquals("c${index + 1}", result.getString("id"))
                assertEquals("SILENT", result.getString("scheduling"))
                assertEquals(index == 0, Brain.changed("add_count", result.getJSONObject("response")))
            }
            assertEquals(4.0, meru.snapshot().habits.single { it.id == "h2" }.amount, 0.0)
            assertEquals(listOf("add_count", "add_count"), events.tools)
            assertEquals(1, events.silentSaves)
            assertTrue(events.gemini.isEmpty())
        } finally {
            session.stop()
            server.close()
        }
    }
}
