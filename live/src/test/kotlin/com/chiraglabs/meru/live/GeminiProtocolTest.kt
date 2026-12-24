package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class GeminiProtocolTest {
    private fun exercise(block: (FakeGemini, LiveSession, List<String>) -> Unit) {
        val server = FakeGemini()
        val log = CopyOnWriteArrayList<String>()
        val callbacks = object : LiveEvents by Recorder() {
            override fun tokens(total: Int) { log += "usage $total" }
            override fun ready() { log += "ready" }
            override fun searched(queries: String) { log += queries }
            override fun you(text: String, newTurn: Boolean) { log += text }
            override fun gemini(text: String, newTurn: Boolean) { log += text }
            override fun idle(reply: String) { log += "idle" }
        }
        val session = LiveSession("test", "mock", "Kore", "fixed", JSONArray("""[{"name":"timer"}]"""), true,
            { name, _ -> log += name; JSONObject().put("ok", true) }, { null }, callbacks,
            waitMs = 730, talkBack = true, socketUrl = server.url)
        try {
            session.sendMic(byteArrayOf(42))
            session.start()
            repeat(250) { if ("ready" !in log) Thread.sleep(10) }
            assertTrue("ready" in log)
            block(server, session, log)
        } finally {
            session.stop()
            server.close()
        }
    }

    @Test fun setupAndResumeMatchReference() = exercise { server, session, _ ->
        val setup = JSONObject(server.awaitClient("setup")).getJSONObject("setup")
        assertEquals("models/mock", setup.getString("model"))
        assertTrue(setup.getJSONObject("generationConfig").toString().contains("Kore"))
        assertEquals("fixed", setup.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text"))
        assertTrue(setup.getJSONArray("tools").getJSONObject(0).has("googleSearch"))
        assertTrue(setup.getJSONArray("tools").getJSONObject(1).toString().contains("timer"))
        assertEquals(730, setup.getJSONObject("realtimeInputConfig").getJSONObject("automaticActivityDetection").getInt("silenceDurationMs"))
        assertTrue(setup.has("inputAudioTranscription") && setup.has("outputAudioTranscription"))
        val forgets = setup.getJSONObject("contextWindowCompression")
        assertEquals(listOf(25_000, 8_000), listOf(forgets.getInt("triggerTokens"), forgets.getJSONObject("slidingWindow").getInt("targetTokens")))
        assertEquals(0, setup.getJSONObject("sessionResumption").length())
        assertFalse(server.sent("realtimeInput"))
        session.sendMic(byteArrayOf(1, 2))
        assertTrue(server.awaitClient("audio").contains("AQI="))
        session.endAudio()
        server.awaitClient("audioStreamEnd")
        Unit
    }

    @Test fun mixedFramePreservesOrder() = exercise { server, _, log ->
        server.send("broken")
        server.send("""{"unrecognized":true}""")
        server.sendBinary("""{"usageMetadata":{"totalTokenCount":19},"serverContent":{
            "groundingMetadata":{"webSearchQueries":["a","b"]},"inputTranscription":{"text":"hello"},
            "outputTranscription":{"text":"hi"},"turnComplete":true}}""")
        repeat(250) { if ("idle" !in log) Thread.sleep(10) }
        assertEquals(listOf("ready", "usage 19", "a · b", "hello", "hi", "idle"), log)
    }

    @Test fun batchKeepsOriginalToolAndScheduling() = exercise { server, _, log ->
        server.hears("start and stop")
        server.sendToolCalls("timer" to JSONObject().put("do", "start"), "timer" to JSONObject().put("do", "stop"))
        val results = JSONObject(server.awaitClient("functionResponses")).getJSONObject("toolResponse").getJSONArray("functionResponses")
        assertEquals(listOf("start_timer", "stop_timer"), log.takeLast(2))
        assertEquals(listOf("c1", "c2"), (0..1).map { results.getJSONObject(it).getString("id") })
        assertEquals(listOf("timer", "timer"), (0..1).map { results.getJSONObject(it).getString("name") })
        assertEquals(listOf("SILENT", "WHEN_IDLE"), (0..1).map { results.getJSONObject(it).getString("scheduling") })
    }
}
