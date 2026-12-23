package com.chiraglabs.meru.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** What a sentence says about times and days, and which of them belong to the event as it is now. */
class SaidWordsTest {
    /** A Tuesday. */
    private val today = LocalDate.of(2026, 12, 22)
    private fun said(words: String) = SaidWords(words, today).readings.first()
    private fun at(hour: Int, minute: Int = 0) = LocalTime.of(hour, minute)
    private fun List<SaidTime>.minutes() = map { it.minute }

    @Test fun aTimeSaidIsTheOnlyOneAllowed() {
        val r = said("Move client call to three thirty")
        assertEquals(listOf(3 * 60 + 30), r.new.times.minutes())
        assertTrue(r.allows(at(15, 30)) && r.allows(at(3, 30)))
        assertFalse(r.allows(at(17)))
        assertEquals(setOf("client", "call"), r.names)
    }

    @Test fun waysToSayATime() {
        for ((words, time) in listOf(
            "half past four" to at(16, 30), "quarter to five" to at(16, 45), "quarter past two" to at(14, 15), "15:30" to at(15, 30),
            "noon" to at(12), "4 pm" to at(16), "4pm" to at(16), "four" to at(16), "ten past nine" to at(9, 10), "3.45" to at(15, 45),
            "seven forty five" to at(19, 45), "8 o’clock" to at(8), "eleven p.m." to at(23), "midnight" to at(0),
        )) {
            val r = said("Move it to $words")
            assertEquals(words, 1, r.new.times.size)
            assertTrue(words, r.allows(time))
            assertFalse(words, r.allows(time.plusMinutes(5)))
        }
        assertFalse(said("Move it to 4 pm").allows(at(4)))
        assertFalse(said("Move it to nine in the morning").allows(at(21)))
        assertFalse(said("Move it to 15:30").allows(at(3, 30)))
    }

    @Test fun theOldTimeIsNotTheNewOne() {
        val r = said("Move my 2 o'clock to 3:30")
        assertEquals(listOf(120), r.old.times.minutes())
        assertEquals(listOf(210), r.new.times.minutes())
        val lunch = said("Move lunch from one to two")
        assertEquals(listOf(60), lunch.old.times.minutes())
        assertEquals(listOf(120), lunch.new.times.minutes())
        val range = said("Move the 2 to 3 meeting to four")
        assertEquals(listOf(120, 180), range.old.times.minutes())
        assertEquals(listOf(240), range.new.times.minutes())
        val both = said("Change lunch to 1 to 2")
        assertEquals(listOf(60, 120), both.new.times.minutes())
        assertTrue(both.length)
    }

    @Test fun theNewDayDoesNotDescribeTheOldEvent() {
        val r = said("Move design review to Thursday at 2")
        assertTrue(r.old.days.isEmpty())
        assertEquals(setOf(LocalDate.of(2026, 12, 24)), r.new.days)
        assertTrue(r.allows(LocalDate.of(2026, 12, 24)))
        assertFalse(r.allows(LocalDate.of(2026, 12, 25)))
        assertEquals(setOf(LocalDate.of(2026, 12, 24)), said("Move Thursday’s design review to 4").old.days)
    }

    @Test fun waysToSayADay() {
        for ((words, day) in listOf("tomorrow" to 23, "today" to 22, "the day after tomorrow" to 24, "Friday" to 25, "the 28th" to 28, "28 December" to 28, "December 28th" to 28)) {
            assertTrue(words, said("Move it to $words").allows(LocalDate.of(2026, 12, day)))
            assertFalse(words, said("Move it to $words").allows(LocalDate.of(2026, 12, 30)))
        }
        assertTrue(said("Move it to 3 March").allows(LocalDate.of(2027, 3, 3)))
        assertTrue(said("Move it to next Thursday").allows(LocalDate.of(2026, 12, 31)))
    }

    @Test fun aSumIsNotHeldAgainstTheWords() {
        for (words in listOf("Move it half an hour later", "Push the dentist back an hour", "Move it to after lunch", "Make it an hour earlier")) {
            assertTrue(words, said(words).relative)
            assertTrue(words, said(words).allows(at(17, 5)))
        }
        assertFalse(said("Move it to the day after tomorrow at 4").allows(at(17)))
    }

    @Test fun aLengthIsHeardAndAReminderIsNotOne() {
        assertTrue(said("Put lunch in my calendar at one for an hour").length)
        assertTrue(said("Add a call at 3 until 4:15").length)
        assertTrue(said("Add a 45 minute call at 3").length)
        assertFalse(said("Add a call at 3 and remind me an hour before").length)
        assertFalse(said("Add a call at 3").length)
        assertEquals(listOf(180), said("Add a call at 3, remind me at 2").new.times.minutes())
    }

    /** 22 Dec 2026, on the emulator: "the Thursday one" was read as Thursday at one, so it fitted neither choice. */
    @Test fun oneIsOnlyATimeWhereATimeGoes() {
        for (words in listOf("the thursday one", "that tomorrow one", "thursday’s one", "today’s one please")) assertTrue(words, said(words).new.times.isEmpty() && said(words).old.times.isEmpty())
        for (words in listOf("move it to thursday one", "thursday at one", "the thursday one thirty", "thursday’s one o’clock")) {
            val r = said(words)
            assertEquals(words, 1, (r.new.times + r.old.times).size)
        }
    }

    @Test fun numbersThatAreNotTimes() {
        assertTrue(said("Rename it to four people").new.times.isEmpty())
        assertTrue(said("Add my to do list").new.times.isEmpty())
        val stage = said("Move stage 4 to 3 pm")
        assertEquals(setOf("stage", "4"), stage.names)
        assertEquals(listOf(180), stage.new.times.minutes())
        val second = said("Move the second one to 4")
        assertEquals(1, second.ordinal)
        assertEquals(listOf(240), second.new.times.minutes())
        assertTrue(second.old.times.isEmpty())
        assertEquals(-1, said("Move the last one to 4").ordinal)
    }

    @Test fun whoAsksForAChange() {
        fun asks(words: String) = SaidWords(words, today).asksChange
        for (words in listOf("Move client call to 4", "Can you push the dentist to Friday?", "No, four o'clock", "Actually make it five", "What's on Thursday, and move lunch to 1", "Delete the dentist"))
            assertTrue(words, asks(words))
        for (words in listOf("What's on tomorrow?", "Okay, thanks", "", "Is lunch set for one?", "Yes", "No", "When does the move start?")) assertFalse(words, asks(words))
    }

    @Test fun shortAnswers() {
        fun w(words: String) = SaidWords(words, today)
        assertTrue(w("No.").refuses && w("Never mind").refuses && w("cancel").refuses && w("No, leave it").refuses)
        assertFalse(w("No, four o'clock").refuses)
        assertTrue(w("Yes, please").agrees && w("Go ahead").agrees && w("Yes, move it").agrees)
        assertFalse(w("Yes but at five").agrees)
        assertTrue(w("Add another call at 3").another)
    }

    @Test fun twoChangesInOneSentenceAreReadApart() {
        val r = SaidWords("Move lunch to one and dentist to three", today).readings
        assertTrue(r.any { it.names == setOf("lunch") && it.allows(at(13)) })
        assertTrue(r.any { it.names == setOf("dentist") && it.allows(at(15)) && !it.allows(at(13)) })
        assertTrue(SaidWords("Move lunch and learn to four", today).readings.any { "learn" in it.names && "lunch" in it.names })
    }

    @Test fun nothingNamedPointsBack() {
        assertTrue(said("Move it to 4").pointsBack)
        assertTrue(said("No, four o'clock").pointsBack)
        assertTrue(said("Move the meeting to 4").pointsBack)
        assertFalse(said("Move the dentist to 4").pointsBack)
        assertFalse(said("Move my 2 o'clock to 4").pointsBack)
    }

    @Test fun aPartOfTheDayBelongsToTheTimeBesideIt() {
        val r = said("Move my morning run to Thursday at 7 in the evening")
        assertTrue(r.allows(at(19)))
        assertFalse(r.allows(at(7)))
        assertTrue("a name", said("Move my morning standup to 4").allows(at(16)))
        assertFalse(said("Move it to tomorrow morning at 9").allows(at(21)))
        assertFalse(said("Move it to this evening, at 7").allows(at(7)))
        val both = said("Add a call from 9 to 10 in the morning")
        assertTrue(both.new.times.all { it.pm == false })
        val apart = said("Add a call at 9 in the morning and lunch at 5 in the evening")
        assertEquals(listOf(false, true), apart.new.times.map { it.pm })
    }

    @Test fun theDaysOwnPartCountsForATimeALittleFurtherOn() {
        assertFalse(said("Add dinner with Priya tomorrow evening at Toit at 8").allows(at(8)))
        assertFalse(said("Add dinner at 8 at Toit tomorrow evening").allows(at(8)))
        assertTrue("another thing", said("Add a call at 9 and dinner tomorrow evening").allows(at(9)))
        assertTrue("where it was", said("Move tomorrow morning's standup to 2").allows(at(14)))
        assertTrue("another day", said("Add dinner tomorrow evening at Toit, breakfast Friday at 9").allows(at(9)))
    }
}
