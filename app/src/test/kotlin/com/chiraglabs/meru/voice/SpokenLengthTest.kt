package com.chiraglabs.meru.voice

import org.junit.Assert.assertEquals
import org.junit.Test

/** A length the voice sends has to be in their words. What the sentence means is not decided here. */
class SpokenLengthTest {
    @Test fun theNumberIsInTheirWords() {
        for ((text, minutes) in listOf("I did 12 minutes" to 12, "Okay, stop. I did twelve minutes" to 12, "stop I did 12min" to 12, "I read for twenty five minutes" to 25, "ninety minutes" to 90,
            "I did an hour" to 60, "I did half an hour" to 30, "about an hour and a half" to 90, "two hours and ten minutes" to 130, "I did 1.5 hours" to 90, "an hour twenty" to 80, "a couple of hours" to 120,
            "one and a half hours" to 90, "two and a half hours" to 150, "a quarter of an hour" to 15, "three quarters of an hour" to 45, "an hour and a quarter" to 75, "1h30" to 90,
            "Stop, I did a full hour" to 60, "I read the whole hour" to 60,
        )) assertEquals(text, true, SpokenLength.holds(minutes.toDouble(), text))
    }

    @Test fun aNumberTheyDidNotSayIsNot() {
        for ((text, minutes) in listOf("Stop" to 12, "I did 12 minutes" to 25, "a few minutes" to 5, "half an hour" to 60, "two and a half hours" to 160, "a quarter of an hour" to 60, "an hour" to 45, "" to 10)) {
            assertEquals(text, false, SpokenLength.holds(minutes.toDouble(), text))
        }
    }
}
