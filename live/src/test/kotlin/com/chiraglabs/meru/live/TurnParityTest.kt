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
class TurnParityTest {
    private val options = SessionOptions("model", "Kore", "fixed", JSONArray(), false, 1200)

    @Test fun lateAndMissingWordsKeepTheirTurn() {
        val script = ScriptedProvider()
        val evidence = LinkedBlockingQueue<Pair<Int, List<String>>>()
        lateinit var session: LiveSession
        session = LiveSession(options, script, { _, _ ->
            evidence.add(session.utterance to session.heard())
            JSONObject().put("ok", true)
        }, { null }, Recorder())
        session.start()
        session.sendText("previous")
        fun action() {
            script.emit(ProviderEvent.Content(complete = true))
            script.emit(ProviderEvent.Activity("speech", true))
            script.emit(ProviderEvent.Actions(listOf(ActionCall("a", "find", JSONObject()))) {})
        }
        action()
        assertNull(evidence.poll(80, TimeUnit.MILLISECONDS))
        script.emit(ProviderEvent.Content(input = "during"))
        assertEquals(2 to listOf("previous", "during"), evidence.poll(3, TimeUnit.SECONDS))
        action()
        assertEquals(3 to listOf("previous", "during", ""), evidence.poll(3, TimeUnit.SECONDS))
        session.undone()
        session.sendText("correction")
        assertEquals(4, session.utterance)
        assertEquals(listOf("previous", "during", "correction"), session.heard())
        session.stop()
    }

    @Test fun blankSpeechCannotReuseAPreviousHabitRequest() {
        val request = "Create a habit called Cycling"
        fun creates(current: String): Boolean {
            val meru = FakeMeru({ Evals.NOW }, Evals.ZONE)
            val script = ScriptedProvider()
            val finished = CountDownLatch(1)
            lateinit var session: LiveSession
            val tools = Tools(meru, null, heard = { session.heard() }, turn = { session.utterance })
            session = LiveSession(options, script, tools::run, { null }, Recorder())
            try {
                session.start()
                session.sendText(request)
                script.emit(ProviderEvent.Content(complete = true))
                script.emit(ProviderEvent.Activity("speech", true))
                script.emit(ProviderEvent.Content(input = current))
                val args = JSONObject().put("title", "Cycling").put("kind", "check").put("said", request)
                script.emit(ProviderEvent.Actions(listOf(ActionCall("proposal", "add_habit", args))) { finished.countDown() })
                assertTrue(finished.await(3, TimeUnit.SECONDS))
                return meru.snapshot().habits.any { it.title == "Cycling" }
            } finally {
                session.stop()
            }
        }
        val allowed = List(10) { creates(request) }.count { it }
        val stale = List(10) { creates("  ") }.count { it }
        assertEquals(10 to 0, allowed to stale)
    }

    /** "Undo that", so soon after "Yes" that its words were joined to it: they are a sentence of their own. */
    @Test fun undoSaidRightAfterAnActionWorksOnce() {
        val meru = FakeMeru({ Evals.NOW }, Evals.ZONE)
        val script = ScriptedProvider()
        val replies = LinkedBlockingQueue<JSONObject>()
        lateinit var session: LiveSession
        val tools = Tools(meru, null, heard = { session.heard() }, turn = { session.utterance })
        session = LiveSession(options, script, tools::run, { null }, Recorder(), isWrite = Brain::changed)
        fun act(name: String, vararg kv: Pair<String, Any>): JSONObject {
            script.emit(ProviderEvent.Actions(listOf(ActionCall("$name${System.nanoTime()}", name, JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } }))) { r -> r.forEach { replies.add(it.result) } })
            return requireNotNull(replies.poll(4, TimeUnit.SECONDS)).also { script.emit(ProviderEvent.Content(complete = true)) }
        }
        fun says(words: String) = script.emit(ProviderEvent.Content(input = words))
        fun water() = meru.snapshot().habits.single { it.id == "h2" }.amount
        val before = water()
        try {
            session.start()
            session.sendText("I drank a glass of water")
            assertTrue(act("add_count", "habit" to "h2", "amount" to 1, "said" to "a glass of water").optBoolean("ok"))
            session.sendText("Yes")
            assertTrue(act("add_task", "title" to "Buy milk", "said" to "Yes").optBoolean("ok"))
            // Its words come before Google says that anyone spoke.
            says(" Undo that")
            script.emit(ProviderEvent.Activity("speech", true))
            val undone = act("undo")
            assertTrue(undone.toString(), undone.optBoolean("ok"))
            assertTrue(meru.snapshot().tasks.none { it.title == "Buy milk" })
            assertEquals(listOf("I drank a glass of water", "Yes", "Undo that"), session.heard())
            // The rest of the sentence, a second call for it and a noise in the room undo nothing more.
            says(" please")
            act("undo")
            script.emit(ProviderEvent.Activity("speech", true))
            act("undo")
            assertEquals(before + 1, water(), 0.0)
            assertEquals(3, session.heard().filter { it.isNotEmpty() }.size)
        } finally {
            session.stop()
        }
    }

    @Test fun lastFinisherDecidesOnce() {
        for (first in listOf("a", "b", "both")) {
            for (failure in listOf(false, true)) {
                val script = ScriptedProvider()
                val recorder = Recorder()
                val entered = CountDownLatch(2)
                val gates = mapOf("a" to CountDownLatch(1), "b" to CountDownLatch(1))
                val replies = LinkedBlockingQueue<ActionReply>()
                val session = LiveSession(options, script, { _, a ->
                    entered.countDown()
                    val id = a.getString("habit")
                    check(gates.getValue(id).await(3, TimeUnit.SECONDS))
                    if (failure && id == "a") JSONObject().put("error", "missing")
                    else JSONObject().put("ok", true).put("say", "Saved")
                }, { null }, recorder, isWrite = Brain::changed)
                session.start()
                session.sendText("Save both")
                for (id in gates.keys) {
                    script.emit(ProviderEvent.Actions(listOf(ActionCall(id, "add_count", JSONObject().put("habit", id)))) {
                        replies.add(it.single())
                    })
                }
                assertTrue(entered.await(3, TimeUnit.SECONDS))
                if (first != "both") {
                    gates.getValue(first).countDown()
                    val reply = requireNotNull(replies.poll(3, TimeUnit.SECONDS))
                    assertFalse(reply.whenIdle)
                    assertEquals(first, reply.call.id)
                    assertEquals(0, recorder.silentSaves)
                }
                gates.values.forEach { it.countDown() }
                if (first == "both") assertFalse(requireNotNull(replies.poll(3, TimeUnit.SECONDS)).whenIdle)
                assertEquals(failure, requireNotNull(replies.poll(3, TimeUnit.SECONDS)).whenIdle)
                if (!failure) repeat(100) { if (recorder.silentSaves == 0) Thread.sleep(5) }
                assertEquals(if (failure) 0 else 1, recorder.silentSaves)
                assertEquals(2, recorder.tools.size)
                session.stop()
            }
        }
    }

    @Test fun interruptionDropsOnlyUnheardMedia() {
        val events = Recorder()
        val script = ScriptedProvider()
        val session = LiveSession(options, script, { _, _ -> error("unexpected") }, { null }, events, talkBack = true)
        session.start()
        session.sendText("What is next?")
        script.emit(ProviderEvent.Content(output = "First", audio = listOf(byteArrayOf(0, 1))))
        session.localBargeIn()
        script.emit(ProviderEvent.Content(output = "unheard", interrupted = true, complete = true))
        assertEquals(listOf("First"), events.gemini)
        assertEquals(1, script.corrections.size)
        session.sendText("And now?")
        script.emit(ProviderEvent.Content(output = "Next", complete = true))
        assertEquals(listOf("First", "Next"), events.gemini)
        assertEquals("Next", events.idles.last())
        session.stop()
    }
}
