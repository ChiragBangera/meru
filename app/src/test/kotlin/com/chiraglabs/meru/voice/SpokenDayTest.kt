package com.chiraglabs.meru.voice

import com.chiraglabs.meru.voice.SpokenDay.Day.*
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which day someone's own words put a thing on. */
class SpokenDayTest {
    private fun day(text: String, about: String = "", said: String = "") = SpokenDay.of(text, said) { about.isNotEmpty() && about in it }

    @Test fun aSentenceAboutOneThing() {
        for ((text, want) in listOf(
            "I ran" to null, "I ran today" to TODAY, "I ran this morning" to TODAY, "I ran yesterday" to YESTERDAY, "I ran yesterday morning" to YESTERDAY,
            "I had dinner last night" to LAST_NIGHT, "I had dinner yesterday evening" to LAST_NIGHT, "Tick off yesterday's run" to YESTERDAY,
            "I ran the day before yesterday" to OLDER, "I ran two days ago" to OLDER, "I ran last week" to OLDER, "I had dinner the night before last" to OLDER,
            "I ran more than yesterday" to null, "I ran for the first time since last week" to null, "I had the same as last night" to null,
            "I had yesterday's leftovers" to null, "I had the rice from last night for lunch" to null, "I had yesterday's dinner for lunch" to null,
        )) assertEquals(text, want, day(text))
    }

    @Test fun theDayStaysWithWhatItWasSaidAbout() {
        val both = "I had dinner last night and lunch today"
        assertEquals(UNCLEAR, day(both, "dinner"))
        assertEquals(LAST_NIGHT, day(both, "dinner", said = "I had dinner last night"))
        assertEquals(TODAY, day(both, "lunch", said = "lunch today"))
        // Said first, it is about all of it. At the end, only when nothing new was said on the way.
        assertEquals(YESTERDAY, day("Yesterday I ran and read for ten minutes", "read"))
        assertEquals(YESTERDAY, day("I had breakfast at 9 and lunch at 1 yesterday", "breakfast"))
        assertEquals(YESTERDAY, day("I read for one and a half hours yesterday", "read"))
        assertEquals(YESTERDAY, day("I ran yesterday and drank two glasses", "ran"))
        assertEquals(UNCLEAR, day("I ran yesterday and drank two glasses", "drank"))
        assertEquals(UNCLEAR, day("I had lunch and last night I had pizza", "lunch"))
        // What the voice passes on counts only as a piece of what they said.
        assertEquals(UNCLEAR, day(both, "dinner", said = "dinner yesterday"))
    }

    @Test fun lastNightIsAnEveningOrTheSmallHours() {
        fun at(h: Int, m: Int = 0, text: String = "last night") = SpokenDay.lastNight(java.time.LocalTime.of(h, m), text).let { (back, t) -> back to t.toString() }
        assertEquals(1L to "21:00", at(21)); assertEquals(1L to "21:00", at(9)); assertEquals(1L to "23:30", at(23, 30)); assertEquals(1L to "18:00", at(18))
        assertEquals(0L to "01:00", at(1)); assertEquals(0L to "00:30", at(0, 30)); assertEquals(0L to "00:15", at(12, 15))
        assertEquals(0L to "05:00", at(5, 0, "at 5 am last night"))
    }
}
