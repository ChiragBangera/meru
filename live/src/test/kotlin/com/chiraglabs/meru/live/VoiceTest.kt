package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One command, one short session, and a line that says what was saved. */
class VoiceTest {
    private val timer = QuietTimer(0)
    private val chat = Conversation()
    private fun saved(say: String) = chat.result("log", JSONObject().put("ok", true).put("say", say))

    @Test fun aQuietSaveEndsTheSessionSoon() {
        timer.saved(10_000)
        assertFalse("the tick is still on screen", timer.expired(14_900, 8_000, false))
        assertTrue(timer.expired(15_000, 8_000, false))
    }

    @Test fun sayingMoreKeepsItOpen() {
        timer.saved(10_000)
        assertFalse("you are talking", timer.expired(15_100, 15_000, false))
        timer.words(15_600)
        assertFalse("a new sentence has the usual time", timer.expired(40_000, 16_000, false))
        timer.saved(41_000)
        assertTrue("its save ends it soon again", timer.expired(46_000, 16_000, false))
    }

    /**
     * 20 Dec 2026, on the phone: "I had lunch at one" came 4 seconds after breakfast was saved, and
     * the session closed a second after its last word. Google sends the words only after the pause.
     */
    @Test fun aSecondSentenceIsWaitedFor() {
        timer.saved(10_000)
        assertFalse("its words are still on their way", timer.expired(20_100, 16_500, false))
        assertTrue("nothing came of it", timer.expired(20_300, 16_500, false))
    }

    /** 20 Dec 2026, on the phone: "Okay, thanks" after a save kept the mic open for another 30 seconds. */
    @Test fun anOkayAfterASaveDoesNotKeepItOpen() {
        timer.saved(10_000)
        timer.words(13_000, nod = true)
        assertTrue(timer.expired(16_000, 12_000, false))
        timer.saved(20_000)
        timer.words(22_000, nod = true)
        timer.words(22_500, nod = false)
        assertFalse("it turned into a request", timer.expired(30_000, 22_000, false))
    }

    /** Waiting for Google here only pays for a reply nobody hears. */
    @Test fun anOkayEndsItAtOnce() {
        timer.saved(10_000)
        timer.words(12_500, nod = true)
        assertFalse("you may not be done talking", timer.expired(12_600, 12_000, false))
        assertTrue(timer.expired(13_200, 12_000, false))
    }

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

    @Test fun aLongerPauseSettingWaitsLonger() {
        val patient = QuietTimer(0, pauseMs = 2_500)
        patient.saved(10_000)
        assertFalse(patient.expired(21_400, 16_500, false))
        assertTrue(patient.expired(21_500, 16_500, false))
    }

    /** On a train the mic is never quiet: noise alone can't hold a finished session open. */
    @Test fun noiseDoesNotHoldItOpen() {
        timer.saved(10_000)
        assertFalse(timer.expired(29_900, 29_900, false))
        assertTrue(timer.expired(30_000, 30_000, false))
    }

    @Test fun workInProgressIsNeverCutOff() {
        timer.saved(10_000)
        assertFalse(timer.expired(60_000, 8_000, true))
    }

    /** A search or a spoken question after the save: the session isn't over, and your answer gets its time. */
    @Test fun whateverFollowsASaveKeepsItOpen() {
        timer.saved(10_000)
        assertFalse(timer.expired(16_000, 8_000, true))
        assertFalse("it hung up on its own question", timer.expired(16_050, 8_000, false))
        assertFalse(timer.expired(45_900, 8_000, false))
        assertTrue(timer.expired(46_000, 8_000, false))
    }

    @Test fun withNothingSavedItWaitsAsBefore() {
        assertFalse(timer.expired(29_000, 0, false))
        assertTrue(timer.expired(30_000, 0, false))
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
        assertEquals("the question matters more than the tick", Voice.State.Asking, Voice.stateOf(Phase.Asking, active = true, done = true))
        assertEquals(Voice.State.Ended, Voice.stateOf(Phase.Done, active = false, done = true))
    }
}
