package com.chiraglabs.meru.live

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A call stays open until you end it. Left alone, it pauses. */
class QuietTimerTest {
    private val timer = QuietTimer(0)
    private val minute = 60_000L

    @Test fun tenMinutesWithNothingForMeruPauses() {
        assertFalse(timer.expired(10 * minute - 1, 0, false))
        assertTrue(timer.expired(10 * minute, 0, false))
        timer.forMeru(10 * minute)
        assertFalse(timer.expired(19 * minute, 0, false))
        assertTrue(timer.expired(20 * minute, 0, false))
    }

    @Test fun someoneTalkingAtTheLimitIsLetFinish() {
        assertFalse(timer.expired(10 * minute + 2_000, 10 * minute - 500, false))
        assertTrue(timer.expired(10 * minute + 4_000, 10 * minute - 500, false))
    }

    /** What is heard isn't what is meant for Meru: only a request, an answer or a tap counts. */
    @Test fun aTelevisionDoesNotKeepItOpen() {
        assertFalse(timer.expired(10 * minute + 29_000, 10 * minute + 29_000, false))
        assertTrue(timer.expired(10 * minute + 30_000, 10 * minute + 30_000, false))
    }

    @Test fun workNeverPauses() {
        assertFalse(timer.expired(25 * minute, 0, true))
        assertFalse("and the ten minutes start after it", timer.expired(34 * minute, 0, false))
        assertTrue(timer.expired(35 * minute, 0, false))
    }

    /** Google closes a silent connection after two minutes. */
    @Test fun theMicrophoneOffPausesAfterNinetySeconds() {
        assertFalse(timer.expired(100_000, 0, false, micOffSince = 11_000))
        assertTrue(timer.expired(101_000, 0, false, micOffSince = 11_000))
        timer.forMeru(101_000)
        assertFalse("typing counts", timer.expired(190_000, 0, false, micOffSince = 11_000))
    }

    @Test fun aLongerPauseSettingWaitsLongerForTheLastWords() {
        val patient = QuietTimer(0, pauseMs = 2_500)
        assertFalse(patient.expired(10 * minute + 4_900, 10 * minute, false))
        assertTrue(patient.expired(10 * minute + 5_000, 10 * minute, false))
    }
}
