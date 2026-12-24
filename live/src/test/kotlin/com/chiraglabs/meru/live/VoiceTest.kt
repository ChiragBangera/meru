package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the screen says of a call, and a line that says what was saved. */
class VoiceTest {
    private val chat = Conversation()
    private fun saved(say: String) = chat.result("log", JSONObject().put("ok", true).put("say", say))

    @Test fun anOkayKeepsTheTickOnScreen() {
        saved("Drink water: 1 of 8 glasses.")
        chat.speech(true, "Okay", true)
        assertEquals(null, chat.doneLine)
        chat.stands(true)
        assertEquals("Drink water: 1 of 8 glasses", chat.doneLine)
        chat.speech(true, ", and move the match", false)
        chat.stands(false)
        assertEquals("a new request has no tick yet", null, chat.doneLine)
    }

    /** 20 Dec 2026, on screen: ended in the middle of a second sentence, the card said Done and not what. */
    @Test fun theEndNamesWhatWasSaved() {
        saved("Drink water: 1 of 8 glasses.")
        chat.speech(true, "And move the", true)
        chat.end()
        assertEquals("Drink water: 1 of 8 glasses", chat.doneLine)
        val nothing = Conversation()
        nothing.speech(true, "And move the", true)
        nothing.end()
        assertEquals(null, nothing.doneLine)
    }

    /** What Google answers to a wrong key, word for word (20 Dec 2026). */
    @Test fun aWrongKeyIsNamedAsTheProblem() {
        assertEquals("Google didn’t accept this key. Check it in Settings.", whyEnded("Closed (1007) API key not valid. Please pass a valid API key."))
        assertEquals("Connection lost. Check your network and try again.", whyEnded("Connection failed:  Unable to resolve host"))
        assertEquals(null, whyEnded("Closed (1000)"))
    }

    @Test fun theLineSaysWhatWasSaved() {
        saved("Lunch checked off at 13:00 and saved in Day log.")
        assertEquals("Lunch checked off at 13:00", chat.doneLine)
        chat.result("add_events", JSONObject().put("ok", true)
            .put("say", "Added 1 event. Dinner with Sam, Fri 25 Dec 2026, 20:00, reminder 10 minutes before. Saved in Meru as a task."))
        assertEquals("Dinner with Sam, Fri 25 Dec 2026, 20:00, reminder 10 minutes before", chat.doneLine)
        chat.result("add_count", JSONObject().put("ok", true).put("say", "Drink water: 2 of 8 glasses."))
        assertEquals("Drink water: 2 of 8 glasses", chat.doneLine)
    }

    /** "At one" comes back as Meru writes times on this phone, not as the 13:00 the voice is told. */
    @Test fun timesReadTheWayThePhoneShowsThem() {
        assertEquals("Lunch checked off at 1 pm", clock("Lunch checked off at 13:00", is24 = false))
        assertEquals("Breakfast checked off at 10:30 am", clock("Breakfast checked off at 10:30", is24 = false))
        assertEquals("Snack logged at 12:05 am", clock("Snack logged at 00:05", is24 = false))
        assertEquals("Dinner with Sam, Fri 25 Dec at 8 pm", clock("Dinner with Sam, Fri 25 Dec at 8:00 PM", is24 = false))
        assertEquals("Lunch checked off at 13:00", clock("Lunch checked off at 13:00", is24 = true))
        assertEquals("Read: 15 of 20 minutes", clock("Read: 15 of 20 minutes", is24 = false))
        assertEquals("Call Sam, today at 15:00", clock("Call Sam, today at 3:00 PM", is24 = true))
        assertEquals("Snack logged at 00:05", clock("Snack logged at 12:05 AM", is24 = true))
        assertEquals("a title is left as it was said", "Added Run 5:30 club", clock("Added Run 5:30 club", is24 = false))
    }

    @Test fun theLineGoesWhenYouSayTheNextThing() {
        saved("Lunch checked off at 13:00 and saved in Day log.")
        chat.speech(true, "at one", false)
        assertEquals("the rest of the same sentence keeps it", "Lunch checked off at 13:00", chat.doneLine)
        chat.speech(true, "I drank", true)
        assertNull(chat.doneLine)
    }

    @Test fun aQuestionHasNoTick() {
        saved("Drink water: 2 of 8 glasses.")
        chat.speech(true, "Add the running club meet", true)
        chat.result("add_events", JSONObject().put("needs_answer", true).put("say", "There's no start time."))
        assertNull(chat.doneLine)
    }

    @Test fun alreadyDoneIsDoneToo() {
        chat.result("log", JSONObject().put("ok", true).put("changed", false).put("say", "Already saved. Lunch at 13:00."))
        assertEquals("Already saved. Lunch at 13:00", chat.doneLine)
    }

    @Test fun whatTheCardShows() {
        assertEquals(Voice.State.Off, Voice.stateOf(Phase.Ready, active = false, done = false))
        assertEquals(Voice.State.Connecting, Voice.stateOf(Phase.Connecting, active = true, done = false))
        assertEquals(Voice.State.Listening, Voice.stateOf(Phase.Listening, active = true, done = false))
        assertEquals("a save shows while it listens on", Voice.State.Saved, Voice.stateOf(Phase.Listening, active = true, done = true))
        assertEquals("said while holding, saved after letting go", Voice.State.Saved, Voice.stateOf(Phase.Muted, active = true, done = true))
        assertEquals("the question matters more than the tick", Voice.State.Asking, Voice.stateOf(Phase.Asking, active = true, done = true))
        assertEquals(Voice.State.Ended, Voice.stateOf(Phase.Done, active = false, done = true))
    }
}
