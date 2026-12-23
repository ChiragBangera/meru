package com.chiraglabs.meru.voice

import org.junit.Assert.assertEquals
import org.junit.Test

/** How long they say they did something, and only that. */
class SpokenLengthTest {
    @Test fun aLengthThatWasDone() {
        for ((text, want) in listOf("I did 12 minutes" to 12.0, "Okay, stop. I did twelve minutes" to 12.0, "Stop, 12 mins" to 12.0, "stop I did 12min" to 12.0, "I read for twenty five minutes" to 25.0,
            "I did an hour" to 60.0, "I did half an hour" to 30.0, "about an hour and a half" to 90.0, "two hours and ten minutes" to 130.0, "I did 1.5 hours" to 90.0, "that was 12 minutes in total" to 12.0)) {
            assertEquals(text, want, SpokenLength.done(text)?.minutes)
        }
    }

    @Test fun anythingElseIsNotOne() {
        for (text in listOf("Stop", "I did 12", "Stop the 12 minute timer", "Remind me in 12 minutes", "12 minutes more", "I'll do 12 minutes", "I did a few minutes", "Did I do 12 minutes?",
            "I did 12 minutes, no, 14 minutes", "Start again for 12 minutes", "I stopped 12 minutes ago", "I did half a minute or so")) assertEquals(text, null, SpokenLength.done(text))
    }
}
