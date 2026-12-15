package com.chiraglabs.meru.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotifWordsTest {

    @Test
    fun `nudge titles follow the plan, as the catalogue words them`() {
        assertEquals("Coffee done? Time to meditate.", NotifWords.nudgeTitle("Meditate", Anchor.After("Coffee")))
        assertEquals("Bedtime soon. Time for digital sunset.", NotifWords.nudgeTitle("Digital sunset", Anchor.Before("Bedtime")))
        assertEquals("Time to read.", NotifWords.nudgeTitle("Read", null))
    }

    @Test
    fun `time nudge says the minutes and the window`() {
        val w = NotifWords.timeNudge("Meditate", Anchor.After("Coffee"), 20, 7 * 60 + 10, is24 = false)
        assertEquals("20 min · on plan until 7:10 am", w.body)
    }

    @Test
    fun `check nudge leads with the why`() {
        val w = NotifWords.checkNudge("Digital sunset", Anchor.Before("Bedtime"), "No screens until morning", 22 * 60 + 40, is24 = true)
        assertEquals("No screens until morning · on plan until 22:40", w.body)
        assertEquals("Once today", NotifWords.checkNudge("Floss", null, "", null, false).body)
    }

    @Test
    fun `count card paces, updates in place and closes at the goal`() {
        val behind = NotifWords.countCard("Water", 3.0, 8.0, 2, 11 * 60, 0.0, null, justLogged = false, is24 = true)
        assertEquals("Water · 3 of 8", behind.title)
        assertEquals("Next +2 by 11:00 · you’re on pace", behind.body)
        val logged = NotifWords.countCard("Water", 5.0, 8.0, 2, 11 * 60, 0.0, null, justLogged = true, is24 = true)
        assertEquals("Logged. Next +2 by 11:00.", logged.body)
        val met = NotifWords.countCard("Water", 8.0, 8.0, null, null, 0.0, null, justLogged = true, is24 = true)
        assertEquals("Water · goal met, 8 of 8", met.title)
        assertEquals("Nudges stop for today.", met.body)
    }

    @Test
    fun `morning check-in is one card however many are open`() {
        assertEquals("Did you keep digital sunset last night?", NotifWords.checkIn(listOf("Digital sunset")).title)
        val two = NotifWords.checkIn(listOf("Digital sunset", "Journal"))
        assertEquals("2 left open last night", two.title)
        assertEquals("Digital sunset · Journal. One tap, logged for yesterday.", two.body)
        assertEquals("Both logged for last night", NotifWords.checkInLogged(2).title)
    }

    @Test
    fun `focus card counts down with plan words`() {
        val w = NotifWords.focus("Stretch", 162, 600, paused = false, anchor = Anchor.Before("Shower"), dndOn = true)
        assertEquals("Stretch · 7:18 left of 10:00", w.title)
        assertEquals("Before shower · Do Not Disturb is on until it ends", w.body)
    }

    @Test
    fun `time's up names what was logged`() {
        assertEquals("20 min logged · on plan · strength 87", NotifWords.timesUp("Meditate", 20, true, 87).body)
    }

    @Test
    fun `quiet runs across midnight from bedtime to waking up`() {
        val wake = 6 * 60 + 15
        val bed = 22 * 60 + 30
        assertTrue(ReminderPolicy.inQuiet(23 * 60, wake, bed))
        assertTrue(ReminderPolicy.inQuiet(3 * 60, wake, bed))
        assertFalse(ReminderPolicy.inQuiet(7 * 60, wake, bed))
        assertFalse(ReminderPolicy.inQuiet(22 * 60, wake, bed))
    }

    @Test
    fun `sunday look-back says the week and one thing`() {
        assertEquals(CardWords("Your week: 82% on plan", "Read drifted late. One suggestion inside."), NotifWords.lookBack(82, "Read", late = true, focusSet = false))
        assertEquals(CardWords("Your week: 60% on plan", "Pick one focus for next week."), NotifWords.lookBack(60, null, late = false, focusSet = false))
        assertEquals("Your week in Meru", NotifWords.lookBack(null, null, late = false, focusSet = true).title)
        assertEquals("Meditate drifted early. One suggestion inside.", NotifWords.lookBack(70, "Meditate", late = false, focusSet = true).body)
    }
}
