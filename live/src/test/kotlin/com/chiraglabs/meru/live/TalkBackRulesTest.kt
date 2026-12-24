package com.chiraglabs.meru.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Talk back: saves stay quiet; only the user's questions and the assistant's clarifications are heard. */
class TalkBackRulesTest {
    @Test fun commandsAndQuestionsAreToldApart() {
        assertTrue(TalkBackRules.isCommand("I drank two glasses of water."))
        assertTrue(TalkBackRules.isCommand("Add a task to buy milk tomorrow at 5 pm."))
        assertTrue(TalkBackRules.isCommand("Yes."))
        assertTrue(TalkBackRules.isCommand("Good night."))
        assertFalse(TalkBackRules.isCommand("How much water did I drink today?"))
        assertFalse(TalkBackRules.isCommand("What time did I have lunch?"))
        assertFalse(TalkBackRules.isCommand("Show me my log for today."))
        assertFalse(TalkBackRules.isCommand("Tell me my logs."))
        assertFalse(TalkBackRules.isCommand("Give me the full details for today."))
        assertFalse(TalkBackRules.isCommand("Can you check Run?"))
    }

    @Test fun savedChangesAreSilentOnlyWithNoTalkBackAndNoQuestion() {
        assertTrue(TalkBackRules.isSilent(false, wrote = true, queried = false, needsSpeech = false))
        assertFalse(TalkBackRules.isSilent(true, wrote = true, queried = false, needsSpeech = false))
        assertFalse(TalkBackRules.isSilent(false, wrote = false, queried = false, needsSpeech = false))
        assertFalse(TalkBackRules.isSilent(false, wrote = true, queried = true, needsSpeech = false))
        assertFalse(TalkBackRules.isSilent(false, wrote = true, queried = false, needsSpeech = true))
    }

    @Test fun unclearCommandsAreHeldUntilTheyResolve() {
        assertTrue(TalkBackRules.holds(false, wrote = false, queried = false, needsSpeech = false, command = true))
        assertFalse(TalkBackRules.holds(true, wrote = false, queried = false, needsSpeech = false, command = true))
        assertFalse(TalkBackRules.holds(false, wrote = true, queried = false, needsSpeech = false, command = true))
        assertFalse(TalkBackRules.holds(false, wrote = false, queried = false, needsSpeech = false, command = false))
        assertFalse(TalkBackRules.holds(false, wrote = false, queried = false, needsSpeech = true, command = true))
    }

    @Test fun heldRepliesSpeakOnlyWhenTheyAreQuestionsOrProblems() {
        assertEquals(TalkBackRules.Held.SILENT, TalkBackRules.held("Lunch logged.", false, wrote = true, queried = false, needsSpeech = false))
        assertEquals(TalkBackRules.Held.SPEAK, TalkBackRules.held("Which habit do you mean?", false, wrote = false, queried = false, needsSpeech = false))
        assertEquals(TalkBackRules.Held.SPEAK, TalkBackRules.held("I couldn't find that habit.", false, wrote = false, queried = false, needsSpeech = false))
        assertEquals(TalkBackRules.Held.SPEAK, TalkBackRules.held("Lunch already checked.", false, wrote = false, queried = false, needsSpeech = true))
        assertEquals(TalkBackRules.Held.DROP, TalkBackRules.held("Great, I have saved Lunch in your Day log.", false, wrote = false, queried = false, needsSpeech = false))
        assertTrue(TalkBackRules.looksLikeFailure("Sorry, I can't do that."))
        assertFalse(TalkBackRules.looksLikeFailure("Done."))
    }

    /** There is nothing to save in a greeting, so its answer needn't wait until all of it is there. */
    @Test fun aGreetingIsNotACommand() {
        for (w in listOf("Hello.", "Hi", "Hey Meru!", "Hello, hello?", "Hi there, Meru.", "Hello Meru, are you there?")) assertFalse(w, TalkBackRules.isCommand(w))
        for (w in listOf("Hello, add milk", "Hey Meru, I had lunch", "Good night.", "Meru, yes", "Hi, pause Run")) assertTrue(w, TalkBackRules.isCommand(w))
    }
}
