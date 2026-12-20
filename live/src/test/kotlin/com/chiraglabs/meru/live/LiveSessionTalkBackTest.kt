package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Talk back end to end over a local WebSocket: saves stay silent, answers and questions speak. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class LiveSessionTalkBackTest {
    private fun waitFor(timeoutMs: Long = 4000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (cond()) return
            Thread.sleep(20)
        }
        assertTrue("timed out", cond())
    }

    private fun audio() = CallAudio(RuntimeEnvironment.getApplication(), {})

    @Test fun aSavedChangeIsSilent() {
        val events = Recorder()
        val sound = audio()
        val gemini = FakeGemini()
        val session = LiveSession(
            "k", "m", "Kore", "system", JSONArray(), false,
            { name, _ ->
                assertEquals("add_count", name)
                JSONObject().put("ok", true).put("say", "Drink water: 4 of 8 glasses.")
            },
            { sound }, events, 200,
            isWrite = { name, r -> name == "add_count" && r.optBoolean("ok") },
            claimCheck = true, latinOnly = true, numberCheck = true, talkBack = false, socketUrl = gemini.url,
        )
        try {
            session.start()
            waitFor { events.ready }
            session.sendText("I drank two glasses of water.")
            gemini.awaitClient("\"clientContent\"")
            gemini.sendToolCall("add_count", JSONObject().put("habit", "h2").put("amount", 2))
            gemini.awaitClient("\"toolResponse\"")
            gemini.sendReply("Drink water: 4 of 8 glasses.")
            waitFor { events.silentSaves == 1 }
            Thread.sleep(150)
            synchronized(events) {
                assertEquals(listOf("add_count"), events.tools)
                assertTrue("a silent save must not wait for a spoken idle: ${events.idles}", events.idles.isEmpty())
                assertTrue("silent save spoke: ${events.gemini}", events.gemini.isEmpty())
                assertFalse("silent save played audio", sound.speaking)
                assertTrue(events.claims.isEmpty())
                assertFalse("Status Speaking", events.statuses.contains("Speaking"))
            }
        } finally {
            session.stop()
            gemini.close()
        }
    }

    @Test fun aDuplicateNoOpAfterASaveStaysSilent() {
        val events = Recorder()
        val sound = audio()
        val gemini = FakeGemini()
        var calls = 0
        val session = LiveSession(
            "k", "m", "Kore", "system", JSONArray(), false,
            { _, _ ->
                calls++
                if (calls == 1) JSONObject().put("ok", true).put("say", "Timer resumed for Read.")
                else JSONObject().put("ok", true).put("changed", false).put("say", "The timer for Read is already running.")
            },
            { sound }, events, 200,
            isWrite = { name, r -> name == "resume_timer" && r.optBoolean("ok") && r.optBoolean("changed", true) },
            claimCheck = true, latinOnly = true, numberCheck = true, talkBack = false, socketUrl = gemini.url,
        )
        try {
            session.start()
            waitFor { events.ready }
            session.sendText("Resume the timer.")
            gemini.awaitClient("\"clientContent\"")
            gemini.sendToolCall("resume_timer", JSONObject())
            gemini.awaitClient("\"toolResponse\"")
            gemini.sendToolCall("resume_timer", JSONObject())
            gemini.awaitClient("\"toolResponse\"")
            gemini.sendReply("The timer for Read is already running.")
            waitFor { events.silentSaves >= 2 }
            Thread.sleep(150)
            synchronized(events) {
                assertFalse("duplicate no-op made the save speak", sound.speaking)
                assertTrue("duplicate no-op showed words: ${events.gemini}", events.gemini.isEmpty())
                assertTrue("duplicate no-op did not speak: ${events.idles}", events.idles.isEmpty())
                assertTrue(events.claims.isEmpty())
            }
        } finally {
            session.stop()
            gemini.close()
        }
    }

    @Test fun aQuestionIsSpoken() {
        val events = Recorder()
        val sound = audio()
        val gemini = FakeGemini()
        val session = LiveSession(
            "k", "m", "Kore", "system", JSONArray(), false,
            { _, _ -> JSONObject().put("ok", true).put("answer", JSONArray().put("Drink water: 4 glasses on 1 day")) },
            { sound }, events, 200,
            isWrite = { _, _ -> false }, claimCheck = true, latinOnly = true, numberCheck = true,
            talkBack = false, socketUrl = gemini.url,
        )
        try {
            session.start()
            waitFor { events.ready }
            session.sendText("How much water did I drink today?")
            gemini.awaitClient("\"clientContent\"")
            gemini.sendToolCall("report", JSONObject().put("measure", "amount").put("about", "h2").put("range", "today"))
            gemini.awaitClient("\"toolResponse\"")
            gemini.sendReply("You drank four glasses today.")
            waitFor { synchronized(events) { events.idles.isNotEmpty() } }
            synchronized(events) {
                assertEquals(listOf("You drank four glasses today."), events.idles)
                assertTrue(events.gemini.any { it.contains("You drank four glasses today.") })
                assertTrue("question answer was muted", sound.speaking)
                assertTrue(events.statuses.contains("Speaking"))
            }
        } finally {
            session.stop()
            gemini.close()
        }
    }

    @Test fun aFalseClaimIsNeverHeardAndIsCorrectedIntoARealSave() {
        val events = Recorder()
        val sound = audio()
        val gemini = FakeGemini()
        val session = LiveSession(
            "k", "m", "Kore", "system", JSONArray(), false,
            { _, _ -> JSONObject().put("ok", true).put("say", "Run: done for today.") },
            { sound }, events, 200,
            isWrite = { name, r -> name == "check_habit" && r.optBoolean("ok") },
            claimCheck = true, latinOnly = true, numberCheck = true, talkBack = false, socketUrl = gemini.url,
        )
        try {
            session.start()
            waitFor { events.ready }
            session.sendText("Mark Run as done.")
            gemini.awaitClient("\"clientContent\"")
            // The model answers without calling any tool: nothing saved yet.
            gemini.sendReply("I've marked Run as done.")
            val note = gemini.awaitClient("not played")
            assertTrue(note.contains("clientContent"))
            waitFor { synchronized(events) { events.claims.isNotEmpty() } }
            synchronized(events) {
                assertFalse("false claim played audio", sound.speaking)
                assertTrue("false claim shown: ${events.gemini}", events.gemini.isEmpty())
                assertTrue(events.idles.isEmpty())
                assertEquals(1, events.claims.size)
            }
            // After the note it calls the tool; the real save is silent.
            gemini.sendToolCall("check_habit", JSONObject().put("habit", "h4").put("done", true))
            gemini.awaitClient("\"toolResponse\"")
            gemini.sendReply("Run: done for today.")
            waitFor { events.silentSaves == 1 }
            Thread.sleep(150)
            synchronized(events) {
                assertTrue(events.idles.isEmpty())
                assertTrue(events.tools.contains("check_habit"))
                assertFalse("real save played audio", sound.speaking)
                assertTrue(events.gemini.isEmpty())
            }
        } finally {
            session.stop()
            gemini.close()
        }
    }

    @Test fun aClarificationQuestionToACommandIsSpoken() {
        val events = Recorder()
        val sound = audio()
        val gemini = FakeGemini()
        val session = LiveSession(
            "k", "m", "Kore", "system", JSONArray(), false,
            { _, _ -> JSONObject().put("ok", true) },
            { sound }, events, 200,
            claimCheck = true, latinOnly = true, numberCheck = true, talkBack = false, socketUrl = gemini.url,
        )
        try {
            session.start()
            waitFor { events.ready }
            session.sendText("Uncheck Run.")
            gemini.awaitClient("\"clientContent\"")
            gemini.sendReply("Do you want to uncheck Run for today?")
            waitFor { synchronized(events) { events.idles.isNotEmpty() } }
            synchronized(events) {
                assertEquals("Do you want to uncheck Run for today?", events.idles.single())
                assertTrue(events.gemini.any { it.contains("Do you want to uncheck Run") })
                assertTrue("clarification was not played", sound.speaking)
            }
        } finally {
            session.stop()
            gemini.close()
        }
    }

    @Test fun aToolErrorIsSpokenWithNoTalkBack() {
        val events = Recorder()
        val sound = audio()
        val gemini = FakeGemini()
        val session = LiveSession(
            "k", "m", "Kore", "system", JSONArray(), false,
            { _, _ -> JSONObject().put("error", "Drink water is a count habit (glasses); use add_count, not start_timer") },
            { sound }, events, 200,
            isWrite = { _, _ -> false }, claimCheck = true, latinOnly = true, numberCheck = true,
            talkBack = false, socketUrl = gemini.url,
        )
        try {
            session.start()
            waitFor { events.ready }
            session.sendText("Start a timer for drink water.")
            gemini.awaitClient("\"clientContent\"")
            gemini.sendToolCall("start_timer", JSONObject().put("for", "h2").put("said", "drink water"))
            gemini.awaitClient("\"toolResponse\"")
            gemini.sendReply("I can't start a timer for drink water because it is a count habit.")
            waitFor { synchronized(events) { events.idles.isNotEmpty() } }
            synchronized(events) {
                assertEquals(0, events.silentSaves)
                assertTrue(events.gemini.any { it.contains("can't start a timer") })
                assertTrue("an error must be heard", sound.speaking)
                assertTrue(events.idles.single().contains("can't start a timer"))
            }
        } finally {
            session.stop()
            gemini.close()
        }
    }

    @Test fun aToolQuestionIsSpokenWithNoTalkBack() {
        val events = Recorder()
        val sound = audio()
        val gemini = FakeGemini()
        val session = LiveSession(
            "k", "m", "Kore", "system", JSONArray(), false,
            { _, _ -> JSONObject().put("needs_answer", true).put("say", "Check off Lunch and save in Day log?") },
            { sound }, events, 200,
            isWrite = { _, _ -> false }, claimCheck = true, latinOnly = true, numberCheck = true,
            talkBack = false, socketUrl = gemini.url,
        )
        try {
            session.start()
            waitFor { events.ready }
            session.sendText("I had lunch.")
            gemini.awaitClient("\"clientContent\"")
            gemini.sendToolCall("log", JSONObject().put("kind", "meal").put("label", "lunch"))
            gemini.awaitClient("\"toolResponse\"")
            gemini.sendReply("Check off Lunch and save in Day log?")
            waitFor { synchronized(events) { events.idles.isNotEmpty() } }
            synchronized(events) {
                assertEquals(0, events.silentSaves)
                assertEquals(listOf("Check off Lunch and save in Day log?"), events.idles)
                assertTrue(events.gemini.any { it.contains("Check off Lunch") })
                assertTrue("a clarification must be heard", sound.speaking)
            }
        } finally {
            session.stop()
            gemini.close()
        }
    }

    @Test fun aNoOpOtherThanAlreadyDoneIsSpoken() {
        val events = Recorder()
        val sound = audio()
        val gemini = FakeGemini()
        val session = LiveSession(
            "k", "m", "Kore", "system", JSONArray(), false,
            { _, _ -> JSONObject().put("ok", true).put("changed", false).put("say", "Read has no reminder to change.") },
            { sound }, events, 200,
            isWrite = { name, r -> name == "update_habit" && r.optBoolean("ok") && r.optBoolean("changed", true) },
            claimCheck = true, latinOnly = true, numberCheck = true, talkBack = false, socketUrl = gemini.url,
        )
        try {
            session.start()
            waitFor { events.ready }
            session.sendText("Move the reading reminder to nine.")
            gemini.awaitClient("\"clientContent\"")
            gemini.sendToolCall("update_habit", JSONObject())
            gemini.awaitClient("\"toolResponse\"")
            gemini.sendReply("Read has no reminder to change.")
            waitFor { synchronized(events) { events.idles.isNotEmpty() } }
            synchronized(events) {
                assertEquals(0, events.silentSaves)
                assertEquals(listOf("Read has no reminder to change."), events.idles)
                assertTrue("an outcome they did not expect must be heard", sound.speaking)
                assertTrue(events.claims.isEmpty())
            }
        } finally {
            session.stop()
            gemini.close()
        }
    }

    @Test fun aSilentSaveClosesTheTurnWithoutAModelReply() {
        val events = Recorder()
        val sound = audio()
        val gemini = FakeGemini()
        val session = LiveSession(
            "k", "m", "Kore", "system", JSONArray(), false,
            { _, _ -> JSONObject().put("ok", true).put("say", "Drink water: 4 of 8 glasses.") },
            { sound }, events, 200,
            isWrite = { name, r -> name == "add_count" && r.optBoolean("ok") },
            claimCheck = true, latinOnly = true, numberCheck = true, talkBack = false, socketUrl = gemini.url,
        )
        try {
            session.start()
            waitFor { events.ready }
            session.sendText("I drank two glasses of water.")
            gemini.awaitClient("\"clientContent\"")
            gemini.sendToolCall("add_count", JSONObject().put("habit", "h2").put("amount", 2))
            gemini.awaitClient("\"toolResponse\"")
            // No serverContent / final model turn after the tool result: the save itself ends the turn.
            waitFor { events.silentSaves == 1 }
            Thread.sleep(150)
            synchronized(events) {
                assertEquals(1, events.silentSaves)
                assertTrue("silent save did not wait for a spoken idle: ${events.idles}", events.idles.isEmpty())
                assertTrue("silent save spoke: ${events.gemini}", events.gemini.isEmpty())
                assertFalse("silent save played audio", sound.speaking)
            }
        } finally {
            session.stop()
            gemini.close()
        }
    }

    @Test fun talkBackOnSpeaksTheSavedConfirmation() {
        val events = Recorder()
        val sound = audio()
        val gemini = FakeGemini()
        val session = LiveSession(
            "k", "m", "Kore", "system", JSONArray(), false,
            { _, _ -> JSONObject().put("ok", true).put("say", "Drink water: 4 of 8 glasses.") },
            { sound }, events, 200,
            isWrite = { name, r -> name == "add_count" && r.optBoolean("ok") },
            claimCheck = true, latinOnly = true, numberCheck = true, talkBack = true, socketUrl = gemini.url,
        )
        try {
            session.start()
            waitFor { events.ready }
            session.sendText("I drank two glasses of water.")
            gemini.awaitClient("\"clientContent\"")
            gemini.sendToolCall("add_count", JSONObject().put("habit", "h2").put("amount", 2))
            gemini.awaitClient("\"toolResponse\"")
            gemini.sendReply("Drink water: 4 of 8 glasses.")
            waitFor { synchronized(events) { events.idles.isNotEmpty() } }
            synchronized(events) {
                assertEquals("Drink water: 4 of 8 glasses.", events.idles.single())
                assertTrue(events.gemini.any { it.contains("Drink water: 4 of 8 glasses.") })
                assertTrue("talk back off should speak", sound.speaking)
            }
        } finally {
            session.stop()
            gemini.close()
        }
    }
}
