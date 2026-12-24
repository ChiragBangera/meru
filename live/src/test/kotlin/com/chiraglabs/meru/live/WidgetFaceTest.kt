package com.chiraglabs.meru.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the widget shows and says at every moment of a call (PRD 6, WID). */
class WidgetFaceTest {
    private val quiet = Seen(active = true, phase = Phase.Listening)

    @Test fun atRestThereAreNoWords() {
        val f = WidgetFace.of(Seen(active = false, phase = Phase.Ready))
        assertEquals(WidgetLook.Idle, f.look)
        assertEquals("", f.label)
        assertNull(f.hint)
        assertFalse(f.live)
    }

    @Test fun callingSaysYouCanTalkAlready() {
        val f = WidgetFace.of(quiet.copy(phase = Phase.Connecting))
        assertEquals("Calling…" to "You can talk already", f.label to f.hint)
        assertTrue(f.live)
    }

    @Test fun talkingWhileItCallsShowsYourWave() =
        assertEquals(WidgetLook.Hearing, WidgetFace.of(quiet.copy(phase = Phase.Connecting, heard = true)).look)

    @Test fun moreThanItCanKeepIsSaid() =
        assertEquals("Wait, then say the rest again", WidgetFace.of(quiet.copy(phase = Phase.Connecting, heard = true, overflow = true)).hint)

    @Test fun aLostConnectionIsNamed() =
        assertEquals("Reconnecting…", WidgetFace.of(quiet.copy(phase = Phase.Connecting, again = true)).label)

    @Test fun quietAndTalkingAreOneLook() {
        assertEquals("Hearing you", WidgetFace.of(quiet).label)
        assertEquals(WidgetFace.of(quiet), WidgetFace.of(quiet.copy(heard = true)))
    }

    @Test fun workingSaysWhatItDoes() {
        assertEquals("Looking it up…", WidgetFace.of(quiet.copy(phase = Phase.Working, doing = doingOf("web_search"))).label)
        assertEquals("Looking it up…", doingOf("read_page"))
        assertEquals("Checking your day…", doingOf("plan"))
        assertEquals("Checking your day…", doingOf("find_events"))
        assertEquals("Working…", doingOf("add_task"))
    }

    @Test fun yourTurnShowsTheQuestionAlone() {
        val f = WidgetFace.of(quiet.copy(phase = Phase.Asking, question = "Guitar fits at eight. Reading fits at nine. Shall I set those two?"))
        assertEquals("Your turn" to "Shall I set those two?", f.label to f.hint)
    }

    @Test fun aSaveShowsForAMomentThenYourWaveAgain() {
        val saved = quiet.copy(done = "Guitar practice · 8 pm", sinceSave = 100)
        assertEquals(WidgetLook.Saved, WidgetFace.of(saved).look)
        assertEquals("Guitar practice · 8 pm", WidgetFace.of(saved).hint)
        assertTrue(WidgetFace.of(saved).live)
        assertEquals(WidgetLook.Hearing, WidgetFace.of(saved.copy(sinceSave = 2_400)).look)
    }

    @Test fun aQuestionComesBeforeTheTick() =
        assertEquals(WidgetLook.Asking, WidgetFace.of(quiet.copy(phase = Phase.Asking, done = "Lunch", sinceSave = 0)).look)

    @Test fun hungUpWhileSavingStillShowsTheSaveWithACallButton() {
        val f = WidgetFace.of(Seen(active = false, phase = Phase.Done, done = "Lunch", sinceSave = 300))
        assertEquals(WidgetLook.Saved, f.look)
        assertFalse(f.live)
        assertEquals(WidgetLook.Idle, WidgetFace.of(Seen(active = false, phase = Phase.Done, done = "Lunch", sinceSave = 9_000)).look)
    }

    @Test fun noConnectionIsSaidPlainlyWithACallButton() {
        for (reason in listOf(whyEnded("Connection failed: Unable to resolve host"), NO_ANSWER)) {
            val f = WidgetFace.of(Seen(active = false, phase = Phase.Done, error = reason))
            assertEquals("No connection" to "Tap to try again", f.label to f.hint)
            assertFalse(f.live)
        }
        val key = WidgetFace.of(Seen(active = false, phase = Phase.Done, error = "Add your Google key in Settings."))
        assertEquals("Stopped" to "Add your Google key in Settings", key.label to key.hint)
    }

    @Test fun aLockedScreenNamesNothing() {
        assertNull(WidgetFace.of(quiet.copy(done = "Lunch", sinceSave = 0, locked = true)).hint)
        assertNull(WidgetFace.of(quiet.copy(phase = Phase.Asking, question = "Move the dentist?", locked = true)).hint)
    }

    // --- taps ---

    @Test fun aFastDoubleTapStillCalls() {
        assertEquals(Tap.Start, Tap.of(wantsCall = true, active = false, sinceStart = Long.MAX_VALUE))
        assertEquals("the home screen has not turned red yet: both taps mean start", Tap.Redraw, Tap.of(wantsCall = true, active = true, sinceStart = 120))
        assertEquals("red, but too soon to be meant", Tap.Redraw, Tap.of(wantsCall = false, active = true, sinceStart = 599))
        assertEquals(Tap.End, Tap.of(wantsCall = false, active = true, sinceStart = 600))
    }

    @Test fun aLeftoverRedButtonOnlyGoesBackToRest() =
        assertEquals(Tap.Redraw, Tap.of(wantsCall = false, active = false, sinceStart = Long.MAX_VALUE))

    // --- the wave ---

    @Test fun theNewestLoudnessComesInOnTheRight() {
        val w = Wave(4)
        w.push(0f); w.push(1f)
        val l = w.levels(4)
        assertEquals(10_000, l.last())
        assertTrue(l[2] < 1_500)
        w.push(0f)
        assertEquals("one step to the left", 10_000, w.levels(4)[2])
        assertEquals("a narrower widget shows the newest", w.levels(4).takeLast(2), w.levels(2))
    }

    @Test fun anOrdinaryVoiceIsTallAndARoomIsLow() {
        fun height(level: Float) = Wave(1).apply { push(level) }.levels(1)[0]
        assertTrue(height(.3f) > 5_000)
        assertTrue(height(.004f) in 1..1_500)
    }

    /** A loud voice, or one close to the phone, must not become a row of equal bars. */
    @Test fun aLoudVoiceKeepsItsShapeAndASoftOneAfterItGrowsAgain() {
        val w = Wave(3)
        w.push(1.6f); w.push(.9f); w.push(.3f)
        val (a, b, c) = w.levels(3)
        assertTrue("$a $b $c", a == 10_000 && b in 5_000..8_000 && c in 1_500..4_000)
        repeat(100) { w.push(0f) }
        w.push(.3f)
        assertTrue(w.levels(1)[0] > 8_000)
    }

    @Test fun nothingIsSentWhenNothingMoved() {
        val w = Wave(3)
        repeat(3) { w.push(0f) }
        assertFalse(w.push(0f))
        assertTrue(w.push(.5f))
    }

    @Test fun wordsThatWereLostHaveToBeSaidAgain() =
        assertEquals("Tap and say it again", WidgetFace.of(Seen(active = false, phase = Phase.Done, heard = true, lost = true, error = NO_ANSWER)).hint)

    /** Saying it again would save it twice. */
    @Test fun aSaveIsShownBeforeTheConnectionThatWasLostAfterIt() {
        val s = Seen(active = false, phase = Phase.Done, heard = true, done = "Buy milk", sinceSave = 100, error = whyEnded("Connection failed"))
        assertEquals(WidgetLook.Saved to "Buy milk", WidgetFace.of(s).let { it.look to it.hint })
        assertEquals("No connection" to "Tap to try again", WidgetFace.of(s.copy(sinceSave = 9_000)).let { it.label to it.hint })
    }
}
