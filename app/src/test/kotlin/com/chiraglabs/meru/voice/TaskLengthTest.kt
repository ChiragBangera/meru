package com.chiraglabs.meru.voice

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** The voice sends how long a task takes. It counts only when their words hold that length, or the end it gives. */
class TaskLengthTest {
    private val today = LocalDate.of(2026, 12, 16)
    private fun said(words: String, sent: Int, due: String? = "17:00", before: List<String> = emptyList()) =
        TaskLength.said(sent, before + words, due?.let(LocalTime::parse), today)

    @Test fun aStartAndAnEndGiveALength() {
        for ((words, sent) in listOf(
            "Add a task to review slides from 5 to 6" to 60, "Remind me to review slides from five to six thirty pm" to 90, "Make a task to review slides 5 to 6 pm" to 60, "Between 5 and 6, review slides" to 60,
            "Review slides at 5 until 7" to 120, "Review slides 5-6" to 60, "Review slides five to six" to 60, "Review slides from 5 to 6 and call mum at 7" to 60, "Remind me to review slides from 5 to 6, ten minutes before" to 60,
            "Review slides at 5, and it ends at 6" to 60, "Review slides from 5pm to 6pm" to 60, "Review slides from 5 o'clock to 6 o'clock" to 60,
        )) assertEquals(words, true, said(words, sent))
        assertEquals(true, said("Pack from 11 pm to 1 am", 120, "23:00"))
        for (sent in listOf(30, 120)) assertEquals("$sent: a wrong sum", false, said("Review slides from 5 to 6", sent))
    }

    @Test fun aLengthThatWasSaidIsTaken() {
        for ((words, sent) in listOf("Review slides at 5 for an hour" to 60, "Review slides at 5 for an hour and a half" to 90, "Review slides at 5 for forty five minutes" to 45,
            "Add a task to review slides at 5 today for two and a half hours" to 150, "Review slides at 5 for one and a half hours" to 90, "Review slides at 5 for three quarters of an hour" to 45,
            "Remind me about the slides at 5, for half an hour" to 30)) assertEquals(words, true, said(words, sent))
        assertEquals(true, said("Review slides for forty five minutes", 45, due = null))
        assertEquals(true, said("At five", 30, before = listOf("Review slides for half an hour")))
        assertEquals("no transcript: nothing to hold it against", true, said("", 60))
    }

    @Test fun nothingElseIsALength() {
        for (words in listOf("Review slides at 5", "Review slides at 5, remind me 30 minutes before", "Remind me in 30 minutes to review slides", "Add a task to call at 5 and at 6", "Review slides at 5 with a reminder half an hour before")) {
            for (sent in listOf(30, 60)) assertEquals("$words, $sent", false, said(words, sent))
        }
        assertEquals("another task's time", false, said("Review slides from 5 to 6 and call mum at 7", 60, "19:00"))
        assertEquals("five to six is a time here", false, said("Review slides at five to six", 60, "17:55"))
        for (sent in listOf(-5, 1440)) assertEquals(false, said("", sent))
    }
}
