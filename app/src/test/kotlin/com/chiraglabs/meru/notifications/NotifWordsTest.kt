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
    fun `a planned time isn't called due`() {
        assertEquals(CardWords("Fix the gate · planned for now", "You planned it for this time"), NotifWords.taskPlanned("Fix the gate", " "))
        assertEquals("Bring the drill", NotifWords.taskPlanned("Fix the gate", "Bring the drill").body)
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

    private val rest = java.time.ZoneId.of("America/Los_Angeles")
    private fun on(at: String) = java.time.LocalDateTime.parse(at).atZone(rest).toInstant().toEpochMilli()
    private fun said(news: com.chiraglabs.meru.calendar.News, now: String, is24: Boolean = false) = NotifWords.event(news, "Football", on(now), is24, rest)

    @Test
    fun `an event's reminder says what starts, when, and whose it is`() {
        val eight = on("2026-12-26T20:00")
        assertEquals(CardWords("City v Spurs at 8 pm", "In 10 min · Football"), said(com.chiraglabs.meru.calendar.News.Starts("City v Spurs", eight, null), "2026-12-26T19:50:03"))
        assertEquals(CardWords("City v Spurs at 20:00", "In 1 h · Football"), said(com.chiraglabs.meru.calendar.News.Starts("City v Spurs", eight, null), "2026-12-26T19:00", is24 = true))
        assertEquals(CardWords("City v Spurs at 8 pm", "Starting now · Football"), said(com.chiraglabs.meru.calendar.News.Starts("City v Spurs", eight, null), "2026-12-26T20:00:05"))
        assertEquals(CardWords("City v Spurs tomorrow at 8 pm", "In 1 day · Football"), said(com.chiraglabs.meru.calendar.News.Starts("City v Spurs", eight, null), "2026-12-25T20:00"))
        assertEquals(CardWords("An event starts at 8 pm", "In 10 min · Football"), said(com.chiraglabs.meru.calendar.News.Starts(null, eight, null), "2026-12-26T19:50"))
    }

    @Test
    fun `an event that moved says what time it was`() {
        val eight = on("2026-12-26T20:00")
        assertEquals(
            CardWords("City v Spurs at 9 pm", "In 10 min · moved from 8 pm · Football"),
            said(com.chiraglabs.meru.calendar.News.Starts("City v Spurs", on("2026-12-26T21:00"), eight), "2026-12-26T20:50"),
        )
        assertEquals(
            CardWords("City v Spurs at 9 pm", "In 10 min · moved from Sat 8 pm · Football"),
            said(com.chiraglabs.meru.calendar.News.Starts("City v Spurs", on("2026-12-27T21:00"), eight), "2026-12-27T20:50"),
        )
        assertEquals(
            CardWords("City v Spurs started at 7:30 pm", "It was 8 pm when you set this · Football"),
            said(com.chiraglabs.meru.calendar.News.Started("City v Spurs", on("2026-12-26T19:30"), eight), "2026-12-26T19:40"),
        )
    }

    @Test
    fun `late, gone and unread events are said plainly`() {
        val eight = on("2026-12-26T20:00")
        assertEquals(CardWords("City v Spurs started at 8 pm", "Football"), said(com.chiraglabs.meru.calendar.News.Started("City v Spurs", eight, null), "2026-12-26T21:00"))
        assertEquals(CardWords("An event started at 8 pm", "Football"), said(com.chiraglabs.meru.calendar.News.Started(null, eight, null), "2026-12-26T20:30"))
        assertEquals(CardWords("The event you set this for is gone", "It was at 8 pm · Football"), said(com.chiraglabs.meru.calendar.News.Gone(eight), "2026-12-26T19:50"))
    }

    @Test
    fun `the evening notification plans a day by its name`() {
        assertEquals(CardWords("Plan Wednesday", "One minute: tell Meru what matters, and it finds the time"), NotifWords.eveningPlan("Wednesday", voice = true))
        assertEquals(CardWords("Plan Wednesday", "One minute: check tomorrow’s moments"), NotifWords.eveningPlan("Wednesday", voice = false))
    }
}
