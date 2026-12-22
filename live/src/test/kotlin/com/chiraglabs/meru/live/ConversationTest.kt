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

    @Test fun lookedUpEventsWithoutTimesShowReminderChoices() {
        val c = Conversation()
        c.result("add_events", JSONObject("""{"needs_answer":true}"""))
        c.finishReply("No start time. Add them anyway?")
        assertTrue(c.reminderChoice)
        c.result("add_events", JSONObject("""{"ok":true,"say":"Added 1 event."}"""))
        assertFalse(c.reminderChoice)
    }

    @Test fun completedCountsOnlyRealChangesAndUndo() {
        chat.result("get_today", JSONObject("""{"ok":true,"say":"Today"}"""))
        chat.result("log", JSONObject("""{"ok":true,"changed":false,"say":"Nothing saved."}"""))
        assertEquals(0, chat.completed)
        chat.result("log", JSONObject("""{"ok":true,"say":"Lunch logged at 12:00."}"""))
        assertEquals(1, chat.completed)
        chat.result("undo", JSONObject("""{"ok":true,"say":"Undone (log lunch)."}"""))
        assertEquals(2, chat.completed)
    }

    @Test fun aQuestionAndACancellationAreNeverReceipts() {
        chat.result("log", JSONObject("""{"needs_answer":true,"say":"Check off Lunch?"}"""))
        chat.finishReply("")
        assertEquals(Phase.Asking, chat.phase)
        assertEquals("Check off Lunch?", chat.caption)
        chat.result("log", JSONObject("""{"ok":true,"changed":false,"say":"Cancelled. Nothing saved."}"""))
        assertTrue(chat.saved.isEmpty())
    }

    @Test fun wordsThatArriveAfterTheReceiptJoinTheSentenceAboveIt() {
        val c = Conversation()
        c.speech(true, "I had breakfast", true)
        c.result("log", JSONObject().put("ok", true).put("say", "Breakfast checked off."))
        c.speech(true, " at 10:30.", false)
        assertEquals(listOf("I had breakfast at 10:30.", "Breakfast checked off."), c.turns.map { it.text })
        assertTrue(c.receiptVisible)
    }

    @Test fun alreadyDoneShowsTheTickWithoutCountingAChange() {
        val c = Conversation()
        c.result("check_habit", JSONObject().put("ok", true).put("changed", false).put("say", "Run is already done today."))
        assertEquals(1, c.completed)
        assertEquals(0, c.saved.size)
        assertEquals("Run is already done today.", c.caption)
        c.result("log", JSONObject().put("ok", true).put("changed", false).put("say", "Nothing saved."))
        assertEquals(1, c.completed)
    }

    // ------------------------------------------------------------ events and their card

    private fun card(kind: EventCard.Kind, line: String, notice: String? = null, undo: Boolean = false, choices: List<EventCard.Choice> = emptyList()) =
        EventCard(kind, "X", line, choices = choices, undo = undo, notice = notice).json()
    private fun added() = JSONObject().put("ok", true).put("say", "Added Salary review, today 17:00–17:30, in Work.").put(EventCard.KEY, card(EventCard.Kind.DONE, "Salary review, today 5–5:30 pm", "Added to your calendar", undo = true))

    @Test fun anEventShowsItsCardAndTellsOthersNoName() {
        chat.result("add_events", added())
        assertEquals("Salary review, today 5–5:30 pm", chat.card!!.line)
        assertEquals("Added to your calendar", chat.doneLine)
        chat.speech(true, "And", true)
        assertNull("the card goes when you say the next thing", chat.card)
        assertNull(chat.doneLine)
    }

    @Test fun okayKeepsTheCard() {
        chat.result("add_events", added())
        chat.speech(true, "Okay", true)
        chat.stands(true)
        assertEquals("Salary review, today 5–5:30 pm", chat.card!!.line)
        chat.speech(true, ", and move it", false)
        chat.stands(false)
        assertNull(chat.card)
    }

    @Test fun anotherSaveTakesTheCardAway() {
        chat.result("add_events", added())
        chat.result("log", JSONObject().put("ok", true).put("say", "Lunch logged at 12:00."))
        assertNull(chat.card)
        assertEquals("Lunch logged at 12:00", chat.doneLine)
    }

    @Test fun anEventThatWasThereAlreadyIsNotNamedOutside() {
        chat.result("add_events", JSONObject().put("ok", true).put("changed", false).put("say", "Salary review is already in Work, today 17:00. Nothing added."))
        assertEquals("Already in your calendar", chat.doneLine)
        assertTrue("it is named on the card, in Meru", chat.card!!.line.contains("Salary review"))
    }

    @Test fun aQuestionWaitsForAnAnswerWithItsCard() {
        chat.result("update_event", JSONObject().put("needs_answer", true).put("say", "Two fit.").put(EventCard.KEY,
            card(EventCard.Kind.ASK, "Which design review?", choices = listOf(EventCard.Choice("a1", "Design review", "Today, 5–6 pm · Work")))))
        assertFalse("not the looked-up list's question", chat.reminderChoice)
        chat.finishReply("")
        assertEquals(Phase.Asking, chat.phase)
        assertEquals("a1", chat.card!!.choices.single().id)
        chat.result("add_events", JSONObject().put("needs_answer", true).put("say", "Which calendar?").put(EventCard.KEY, card(EventCard.Kind.ASK, "Which calendar should new events go to?")))
        assertFalse(chat.reminderChoice)
    }

    @Test fun undoReplacesTheCard() {
        chat.result("add_events", added())
        chat.result("undo", JSONObject().put("ok", true).put("say", "Undone.").put(EventCard.KEY, card(EventCard.Kind.DONE, "Undone. Salary review is out of Work")))
        assertEquals("Undone. Salary review is out of Work", chat.card!!.line)
        assertEquals("Undone", chat.doneLine)
        assertEquals(-1, chat.lastChange)
    }

    @Test fun anUndoWithNoAnswerCanBeTriedAgain() {
        chat.result("add_events", added())
        chat.result("undo", JSONObject().put("error", "no answer").put("again", true).put(EventCard.KEY, card(EventCard.Kind.FAIL, "Try Undo again", undo = true)))
        assertEquals(EventCard.Kind.FAIL, chat.card!!.kind)
        assertEquals(0, chat.lastChange)
        assertNull("nothing was done", chat.doneLine)
    }

    @Test fun anUndoMeruGaveUpOnNeverReachesTheChangeBeforeIt() {
        chat.result("log", JSONObject().put("ok", true).put("say", "Lunch logged at 12:00."))
        chat.result("add_events", added())
        chat.result("undo", JSONObject().put("error", "changed since").put(EventCard.KEY, card(EventCard.Kind.FAIL, "Salary review was changed since, so it’s still in Work")))
        assertEquals(2, chat.saved.size)
        assertEquals("Undo now would take back lunch", 0, chat.lastChange)
        assertFalse("so it isn't offered here", chat.receiptVisible)
    }

    @Test fun halfAnUndoCanBeFinished() {
        chat.result("add_events", added())
        chat.result("undo", JSONObject().put("ok", true).put("again", true).put("say", "Removed 1 of 3.").put(EventCard.KEY, card(EventCard.Kind.DONE, "Two couldn’t be removed", undo = true)))
        assertEquals(0, chat.lastChange)
        assertTrue(chat.receiptVisible)
    }

    @Test fun anOlderMeruWithNoCardShowsAsBefore() {
        chat.result("add_task", JSONObject().put("ok", true).put("say", "Added \"Milk\", tomorrow."))
        assertNull(chat.card)
        assertEquals("Added \"Milk\", tomorrow", chat.doneLine)
    }

    @Test fun endingBringsBackWhatWasSavedWithItsCard() {
        chat.result("add_events", added())
        chat.speech(true, "Hmm", true)
        chat.end()
        assertEquals("Added to your calendar", chat.doneLine)
        assertEquals("Salary review, today 5–5:30 pm", chat.card!!.line)
    }

    @Test fun leaveItTakesTheQuestionAway() {
        chat.result("update_event", JSONObject().put("needs_answer", true).put("say", "Still move it?").put(EventCard.KEY, card(EventCard.Kind.ASK, "Still move it to 3:30?")))
        chat.result("update_event", JSONObject().put("ok", true).put("changed", false).put("say", "Okay. Nothing changed."))
        assertNull("its buttons do nothing any more", chat.card)
        chat.finishReply("")
        assertFalse(chat.question)
    }
}
