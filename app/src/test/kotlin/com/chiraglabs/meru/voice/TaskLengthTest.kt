package com.chiraglabs.meru.voice

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** A task gets a length only from their own words. */
class TaskLengthTest {
    private val today = LocalDate.of(2026, 12, 16)
    private fun length(words: String, due: String? = "17:00", sent: Int? = null, before: List<String> = emptyList()) =
        TaskLength.of(sent, before + words, due?.let(LocalTime::parse), today)

    @Test fun aStartAndAnEndNeedNoHelp() {
        for ((words, want) in listOf(
            "Add a task to review slides from 5 to 6" to 60, "Remind me to review slides from five to six thirty pm" to 90, "Make a task to review slides 5 to 6 pm" to 60,
            "Review slides at 5 until 7" to 120, "Review slides 5-6" to 60, "Review slides five to six" to 60, "Review slides from 5 to 6 and call mum at 7" to 60, "Remind me to review slides from 5 to 6, ten minutes before" to 60,
        )) assertEquals(words, want, length(words))
        assertEquals(120, length("Pack from 11 pm to 1 am", "23:00"))
        // What they said wins over a wrong sum.
        assertEquals(60, length("Review slides from 5 to 6", sent = 30))
    }

    @Test fun aLengthThatWasSaidIsTaken() {
        assertEquals(60, length("Review slides at 5 for an hour", sent = 60))
        assertEquals(90, length("Review slides at 5 for an hour and a half", sent = 90))
        assertEquals(45, length("Review slides for forty five minutes", due = null, sent = 45))
        assertEquals(60, length("At 5, and it ends at 6", sent = 60))
        assertEquals(30, length("At five", sent = 30, before = listOf("Review slides for half an hour")))
        assertEquals("no transcript: nothing to hold it against", 60, length("", sent = 60))
    }

    @Test fun nothingElseBecomesALength() {
        for (words in listOf("Review slides at 5", "Review slides at 5, remind me 30 minutes before", "Remind me in 30 minutes to review slides", "Add a task to call at 5 and at 6", "Review slides at 5 with a reminder half an hour before")) {
            for (sent in listOf(null, 30, 60)) assertEquals("$words, $sent", null, length(words, sent = sent))
        }
        assertEquals("another task's time", null, length("Review slides from 5 to 6 and call mum at 7", "19:00"))
        assertEquals(null, length("Move the 2 o'clock slides to 5"))
        assertEquals("five to six is a time here", null, length("Review slides at five to six", "17:55"))
        for (sent in listOf(0, -5, 1440)) assertEquals(null, length("", sent = sent))
    }
}
