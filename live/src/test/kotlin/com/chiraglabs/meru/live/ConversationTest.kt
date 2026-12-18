package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ConversationTest {
    private val chat = Conversation()

    @Test fun transcriptCombinesStreamedFragmentsAndTrimsCutOffReply() {
        chat.speech(true, "I drank ", true)
        chat.speech(true, "two glasses.", false)
        chat.speech(false, "Done. The rest is unheard.", true)
        chat.cut("Done.")
        assertEquals(listOf("I drank two glasses.", "Done. —"), chat.turns.map { it.text })
        assertEquals(Phase.Listening, chat.phase)
    }

    @Test fun onlyConfirmedWritesCreateReceipts() {
        chat.result("get_today", JSONObject("""{"ok":true,"say":"Today"}"""))
        chat.result("add_task", JSONObject("""{"error":"unavailable"}"""))
        chat.result("tick_step", JSONObject("""{"ok":true,"say":"Already ticked, nothing changed."}"""))
        chat.result("add_events", JSONObject("""{"needs_answer":true}"""))
        chat.finishReply("Choose a reminder.")
        assertTrue(chat.saved.isEmpty())
        assertTrue(chat.reminderChoice)
        assertEquals(Phase.Asking, chat.phase)
        chat.result("add_events", JSONObject("""{"ok":true,"say":"One event saved.","problems":["Another was skipped."]}"""))
        assertEquals("One event saved.\nAnother was skipped.", chat.saved.single().text)
        assertFalse(chat.reminderChoice)
    }

    @Test fun newestChangeIsUndoneFirstAndFailuresAreVisible() {
        val engine = Tools(FakeMeru(), null)
        repeat(2) {
            chat.result("add_count", engine.run("add_count", JSONObject("""{"habit":"h2","said":"water","amount":2}""")))
        }
        chat.result("undo", JSONObject("""{"error":"unavailable"}"""))
        assertEquals(2, chat.saved.size)
        chat.result("undo", engine.run("undo", JSONObject()))
        assertTrue(chat.turns.last().undone)
        assertEquals(0, chat.lastChange)
        chat.end()
        assertEquals(Phase.Done, chat.phase)
        assertEquals(1, chat.saved.size)
    }

    @Test fun quietLimitDoesNotExpireMidSpeechOrDuringWork() {
        val timer = QuietTimer(0)
        assertFalse(timer.expired(30_000, 21_000, false))
        assertFalse(timer.expired(52_000, 21_000, true))
        assertFalse(timer.expired(81_999, 21_000, false))
        assertTrue(timer.expired(82_000, 21_000, false))
    }

    @Test fun aQuestionAndACancellationAreNeverReceipts() {
        chat.result("log", JSONObject("""{"needs_answer":true,"say":"Check off Lunch?"}"""))
        chat.finishReply("")
        assertEquals(Phase.Asking, chat.phase)
        assertEquals("Check off Lunch?", chat.caption)
        chat.result("log", JSONObject("""{"ok":true,"changed":false,"say":"Cancelled. Nothing saved."}"""))
        assertTrue(chat.saved.isEmpty())
    }
}
