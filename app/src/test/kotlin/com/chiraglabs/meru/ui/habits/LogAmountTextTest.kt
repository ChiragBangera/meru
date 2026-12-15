package com.chiraglabs.meru.ui.habits

import org.junit.Assert.assertEquals
import org.junit.Test

class LogAmountTextTest {

    // 8 glasses paced 8 am–8 pm: one every ~100 minutes.
    private val doses = listOf(480 to 2, 600 to 2, 720 to 2, 840 to 2)

    @Test
    fun `units read singular for one`() {
        assertEquals("glass", LogAmountText.unitWord("glasses", 1))
        assertEquals("glasses", LogAmountText.unitWord("glasses", 2))
        assertEquals("rep", LogAmountText.unitWord("reps", 1))
        assertEquals("time", LogAmountText.unitWord("", 1))
        assertEquals("story", LogAmountText.unitWord("stories", 1))
    }

    @Test
    fun `subtitle shows the count before and after`() {
        assertEquals("3 of 8 today → 5 after this", LogAmountText.subtitle(3.0, 8.0, 5.0, yesterday = false))
        assertEquals("40 today → 41 after this", LogAmountText.subtitle(40.0, null, 41.0, yesterday = false))
        assertEquals("2 of 8 yesterday → 4 after this", LogAmountText.subtitle(2.0, 8.0, 4.0, yesterday = true))
    }

    @Test
    fun `hint names the next dose, as on the board`() {
        assertEquals(
            "Your next planned dose is +2 at 10:00. Logging it now keeps you on pace.",
            LogAmountText.hint(add = true, accumulating = false, doses, current = 3.0, goal = 8.0, nowMinute = 581, unit = "glasses", is24 = true),
        )
        assertEquals(
            "Goal met today. Extra glasses still count.",
            LogAmountText.hint(true, false, doses, 8.0, 8.0, 581, "glasses", true),
        )
        assertEquals("3 more pages reaches yesterday's goal.", LogAmountText.hint(true, false, doses, 2.0, 5.0, 581, "pages", true, yesterday = true))
        assertEquals("3 more pages reaches today's goal.", LogAmountText.hint(true, false, emptyList(), 2.0, 5.0, 581, "pages", true))
    }

    @Test
    fun `when notes follow the board`() {
        assertEquals(
            "Counts at 09:41, on pace for your 10:00 dose.",
            LogAmountText.whenNote(true, LogWhen.NOW, 2, after = 5.0, doses, nowMinute = 581, earlierMinute = 450, yesterdayWords = "Mon, Oct 5", is24 = true),
        )
        assertEquals("Counts at 09:41.", LogAmountText.whenNote(true, LogWhen.NOW, 1, 3.0, doses, 581, 450, "Mon, Oct 5", true))
        assertEquals("At 7:30 am. Your pace line is redrawn from there.", LogAmountText.whenNote(true, LogWhen.EARLIER, 2, 5.0, doses, 581, 450, "Mon, Oct 5", false))
        assertEquals("Counts toward Mon, Oct 5. Marked as logged later.", LogAmountText.whenNote(true, LogWhen.YESTERDAY, 2, 5.0, doses, 581, 450, "Mon, Oct 5", false))
        assertEquals("Takes 1 off Mon, Oct 5.", LogAmountText.whenNote(false, LogWhen.YESTERDAY, 1, 2.0, doses, 581, 450, "Mon, Oct 5", false))
        assertEquals("Takes it off today's count.", LogAmountText.whenNote(false, LogWhen.NOW, 1, 2.0, doses, 581, 450, "Mon, Oct 5", false))
    }

    @Test
    fun `button words`() {
        assertEquals("Log +2 glasses", LogAmountText.cta(true, 2, "glasses"))
        assertEquals("Log +1 glass", LogAmountText.cta(true, 1, "glasses"))
        assertEquals("Deduct 1 as a correction", LogAmountText.cta(false, 1, "glasses"))
    }
}
