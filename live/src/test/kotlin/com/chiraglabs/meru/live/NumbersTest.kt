package com.chiraglabs.meru.live

import org.junit.Assert.assertEquals
import org.junit.Test

class NumbersTest {
    private val meru = """{"ok":true,"range":"Last 30 days (Tue 17 Nov – Wed 16 Dec)","basis":"12 records in this range",
        "answer":["Lunch: usually 13:27 (middle of 12 days), earliest 13:00, latest 14:30",
                  "Read: 2 h 35 min on 5 days; daily goal of 20 min met on 4 days"]}"""

    private fun bad(reply: String, user: String = "when do I usually have lunch?") = Numbers.unbacked(reply, meru + "\n" + user)

    @Test fun meruNumbersSaidAnyWayPass() {
        assertEquals(emptyList<String>(), bad("You usually have lunch around 1:27 PM, over 12 days in the last 30."))
        assertEquals(emptyList<String>(), bad("Usually at 13:27; the earliest was 1 PM and the latest 2:30 pm."))
        assertEquals(emptyList<String>(), bad("You read for two hours and thirty-five minutes on five days."))
        assertEquals(emptyList<String>(), bad("That's 155 minutes of reading, and you met your 20 minute goal on 4 days."))
        assertEquals(emptyList<String>(), bad("From Tuesday the 17th of November to Wednesday the 16th of December."))
    }

    @Test fun anythingItMadeUpIsCaught() {
        assertEquals(listOf("13:30"), bad("You usually have lunch around 1:30 PM."))
        assertEquals(listOf("31"), bad("You read about 31 minutes a day."))
        assertEquals(listOf("45"), bad("About forty-five minutes on average."))
    }

    @Test fun theUsersOwnNumbersAndOneArentFlagged() {
        assertEquals(emptyList<String>(), bad("Yes, 7 glasses is a good target.", user = "set water to 7 glasses"))
        assertEquals(emptyList<String>(), bad("That's one of your habits."))
    }

    @Test fun aClockTimeTranscribedWithASpaceStillMatchesItsSource() {
        val added = """{"ok":true,"say":"Added \"Call the plumber\", tomorrow at 10:00 AM, reminder at 09:50 (10 minutes before)."}"""
        val reply = "I've added a task to call the plumber tomorrow at 10 00 AM."
        assertEquals(emptyList<String>(), Numbers.unbacked(reply, added + "\n" + "Add a task tomorrow at 10 a.m."))
        assertEquals(listOf("11:00"), Numbers.unbacked("I added it at 11 00 AM.", added))
    }

    /** The real Gemini, 24 Dec: right, and corrected all the same. */
    @Test fun aRangeSharesItsAfternoon() {
        val free = "Tomorrow: free 06:15–06:30, 07:30–09:30 and 18:45–23:00."
        assertEquals(emptyList<String>(), Numbers.unbacked("You are free between 6:15 and 6:30 AM, 7:30 and 9:30 AM, or between 6:45 and 11:00 PM.", free))
        assertEquals(emptyList<String>(), Numbers.unbacked("Free 6:45 to 11:00 p.m. and 6:45–11:00 pm.", free))
        assertEquals(listOf("05:45"), Numbers.unbacked("Free from 5:45 to 11:00 PM.", free))
        assertEquals(listOf("06:45"), Numbers.unbacked("Free from 6:45 AM to 11:00 PM.", free))
        assertEquals(emptyList<String>(), Numbers.unbacked("Busy 10:00 to 1:00 PM.", "10:00–13:00"))
    }
}
