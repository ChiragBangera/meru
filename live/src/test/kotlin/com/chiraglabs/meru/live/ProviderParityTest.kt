package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class ProviderParityTest {
    private val options = SessionOptions("model", "Kore", "fixed", Brain.tools(), false, 1200)

    private fun trace(script: ScriptedProvider?): List<String> {
        val server = if (script == null) FakeGemini() else null
        val provider = script ?: VoiceProviderFactory { config, emit ->
            GeminiConnection("test", server!!.url, config, emit = emit)
        }
        val meru = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE, existingLunch = true)
        val events = Recorder()
        lateinit var session: LiveSession
        val tools = Tools(meru, null, heard = { session.heard() }, turn = { session.utterance })
        session = LiveSession(options, provider, tools::run, { null }, events, isWrite = Brain::changed)
        val trace = mutableListOf<String>()
        fun step(words: String, name: String, payload: String) {
            session.sendText(words)
            val args = JSONObject(payload)
            val result = if (script != null) {
                val queue = LinkedBlockingQueue<ActionReply>()
                script.emit(ProviderEvent.Actions(listOf(ActionCall("c1", name, args))) { queue.add(it.single()) })
                val reply = requireNotNull(queue.poll(4, TimeUnit.SECONDS))
                assertEquals(words, script.text.last())
                assertEquals("c1", reply.call.id)
                "${reply.whenIdle} ${reply.result}"
            } else {
                server!!.awaitClient("clientContent")
                server.sendToolCall(name, args)
                val reply = JSONObject(server.awaitClient("functionResponses")).getJSONObject("toolResponse")
                    .getJSONArray("functionResponses").getJSONObject(0)
                "${reply.getString("scheduling") == "WHEN_IDLE"} ${reply.getJSONObject("response")}"
            }
            trace += "$name $result"
        }
        try {
            session.start()
            repeat(250) { if (!events.ready) Thread.sleep(10) }
            assertTrue(events.ready)
            step("I had lunch at one", "log", """{"kind":"meal","label":"lunch","at":"13:00","said":"I had lunch at one"}""")
            step("I drank two glasses of water", "add_count", """{"habit":"h2","amount":2,"said":"I drank two glasses of water"}""")
            step("How much water?", "find", """{"query":"water"}""")
            step("Start my meditation timer", "timer", """{"do":"start","habit":"h1","said":"Start my meditation timer"}""")
            step("No, don't add that", "add_habit", """{"title":"Cycling","said":"Create Cycling"}""")
            assertEquals(1, meru.snapshot().dayLog.size)
            assertEquals(4.0, meru.snapshot().habits.single { it.id == "h2" }.amount, 0.0)
            assertFalse(meru.snapshot().habits.any { it.title == "Cycling" })
            assertTrue(trace.last().contains("error"))
            return trace + events.tools.toList()
        } finally {
            session.stop()
            server?.close()
        }
    }

    @Test fun sameConversationThroughTwoProviders() {
        assertEquals(trace(null), trace(ScriptedProvider()))
    }

    @Test fun oldConnectionCannotFinishNewCall() {
        val old = ScriptedProvider()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val responded = CountDownLatch(1)
        val original = Recorder()
        val session = LiveSession(options, old, { _, _ ->
            entered.countDown()
            release.await(4, TimeUnit.SECONDS)
            JSONObject().put("ok", true)
        }, { null }, original, isWrite = Brain::changed)
        session.start()
        old.emit(ProviderEvent.Actions(listOf(ActionCall("old", "add_count", JSONObject()))) {
            if (it.single().call.id == "old") responded.countDown()
        })
        assertTrue(entered.await(4, TimeUnit.SECONDS))
        session.stop()
        val new = ScriptedProvider()
        val recorder = Recorder()
        val next = LiveSession(options, new, { _, _ -> error("stale") }, { null }, recorder)
        next.start()
        release.countDown()
        old.emit(ProviderEvent.Content(output = "late", complete = true))
        old.emit(ProviderEvent.Ended("late close"))
        assertTrue(responded.await(4, TimeUnit.SECONDS))
        assertTrue(original.tools.isEmpty() && original.gemini.isEmpty())
        assertTrue(recorder.tools.isEmpty() && recorder.gemini.isEmpty())
        assertTrue(new.started)
        next.stop()
    }

    @Test fun missingCapabilityDoesNotStartAConnection() {
        val script = ScriptedProvider(ProviderCapabilities(true, false, false))
        var endedWith = ""
        val callbacks = object : LiveEvents by Recorder() {
            override fun ended(reason: String) { endedWith = reason }
        }
        LiveSession(options, script, { _, _ -> error("unexpected write") }, { null }, callbacks).start()
        assertTrue(endedWith.contains("actions"))
        assertFalse(script.started)
    }

    @Test fun transferAndFailureResumeUsingOnlyTheLatestValidHandle() {
        val server = okhttp3.mockwebserver.MockWebServer()
        val connections = LinkedBlockingQueue<okhttp3.WebSocket>()
        val setups = LinkedBlockingQueue<JSONObject>()
        val replies = LinkedBlockingQueue<JSONObject>()
        repeat(3) {
            server.enqueue(okhttp3.mockwebserver.MockResponse().withWebSocketUpgrade(object : okhttp3.WebSocketListener() {
                override fun onOpen(webSocket: okhttp3.WebSocket, response: okhttp3.Response) { connections.add(webSocket) }
                override fun onMessage(webSocket: okhttp3.WebSocket, text: String) {
                    val frame = JSONObject(text)
                    frame.optJSONObject("setup")?.let {
                        setups.add(it.getJSONObject("sessionResumption"))
                        webSocket.send("""{"setupComplete":{}}""")
                    }
                    frame.optJSONObject("toolResponse")?.let {
                        replies.add(it.getJSONArray("functionResponses").getJSONObject(0))
                    }
                }
                override fun onClosing(webSocket: okhttp3.WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
            }))
        }
        server.start()
        val events = Recorder()
        val meru = FakeMeru({ Evals.NOW }, Evals.ZONE)
        lateinit var session: LiveSession
        val tools = Tools(meru, null, heard = { session.heard() }, turn = { session.utterance })
        session = LiveSession("test", "mock", "Kore", "fixed", Brain.tools(), false, tools::run,
            { null }, events, isWrite = Brain::changed, socketUrl = server.url("/").toString().replaceFirst("http", "ws"))
        fun addWater(connection: okhttp3.WebSocket): JSONObject {
            val call = """{"id":"water","name":"add_count","args":{"habit":"h2","amount":2,"said":"I drank two glasses of water"}}"""
            assertTrue(connection.send("""{"toolCall":{"functionCalls":[$call]}}"""))
            val reply = requireNotNull(replies.poll(4, TimeUnit.SECONDS))
            assertEquals("water", reply.getString("id"))
            return reply.getJSONObject("response")
        }
        try {
            session.start()
            assertEquals(0, requireNotNull(setups.poll(4, TimeUnit.SECONDS)).length())
            val first = requireNotNull(connections.poll())
            first.send("""{"serverContent":{"inputTranscription":{"text":"I drank two glasses of water"}}}""")
            assertTrue(addWater(first).getBoolean("ok"))
            first.send("""{"sessionResumptionUpdate":{"resumable":true,"newHandle":"first"}}""")
            first.send("""{"goAway":{"timeLeft":"2s"}}""")
            assertEquals("first", requireNotNull(setups.poll(4, TimeUnit.SECONDS)).getString("handle"))
            val second = requireNotNull(connections.poll())
            val replay = addWater(second)
            assertTrue(replay.getBoolean("ok"))
            assertFalse(replay.getBoolean("changed"))
            assertEquals(4.0, meru.snapshot().habits.single { it.id == "h2" }.amount, 0.0)
            second.send("""{"sessionResumptionUpdate":{"resumable":true,"newHandle":"second"}}""")
            second.send("""{"sessionResumptionUpdate":{"resumable":false,"newHandle":"ignore"}}""")
            second.close(1000, "retry")
            assertEquals("second", requireNotNull(setups.poll(4, TimeUnit.SECONDS)).getString("handle"))
            assertEquals(2, synchronized(events) { events.statuses.count { it == "Reconnecting…" } })
        } finally {
            session.stop()
            server.shutdown()
        }
    }
}
