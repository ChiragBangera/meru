package com.chiraglabs.meru.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Adding by voice: only what was said, once, and read back. */
class VoiceEventsAddTest {
    private val rig = EventRig()
    private val rows get() = rig.book.rows

    @Test fun thirtyMinutesUnlessALengthWasSaid() {
        val r = rig.add("put review slides in my calendar at five", rig.row("Review slides", start = "17:00", args = arrayOf("end_time" to "18:30")))
        assertEquals("17:30", rig.hhmm(rig.event("Review slides").end))
        assertEquals("Review slides, today 17:00–17:30", r.card.line)
        assertEquals(listOf("Work · reminder at 16:50"), r.card.texts)
        assertEquals("Added to your calendar", r.card.notice)
        assertTrue(r.card.undo)
        rig.add("add a call to my calendar at three for an hour", rig.row("Call", start = "15:00", args = arrayOf("minutes" to 60)))
        assertEquals("16:00", rig.hhmm(rig.event("Call").end))
        rig.add("add lunch to my calendar from one until two fifteen", rig.row("Lunch", start = "13:00", args = arrayOf("end_time" to "14:15")))
        assertEquals("14:15", rig.hhmm(rig.event("Lunch").end))
    }

    @Test fun anEndBeforeItsStartIsTheNextDay() {
        rig.add("add the party to my calendar at 11 pm until 1 am", rig.row("Party", start = "23:00", args = arrayOf("end_time" to "01:00")))
        val e = rig.event("Party")
        assertEquals(23, rig.day(e.end)); assertEquals("01:00", rig.hhmm(e.end))
    }

    @Test fun theReminderSaidOrTheUsualOneOrTen() {
        rig.usual = 30
        rig.add("event a at five", rig.row("A", start = "17:00")); assertEquals(30, rows.last().lead)
        rig.add("event b at five, remind me an hour before", rig.row("B", start = "17:00"), "remind_before" to 60); assertEquals(60, rows.last().lead)
        assertEquals("Work · no reminder", rig.add("event c at five, no reminder", rig.row("C", start = "17:00"), "remind_before" to -1).card.texts.first())
        rig.usual = -1
        rig.add("event d at five", rig.row("D", start = "17:00")); assertEquals(-1, rows.last().lead)
        rig.usual = null
        rig.add("event e at five past ten", rig.row("E", start = "10:05")); assertEquals("too late to ring early, so at the start", 0, rows.last().lead)
    }

    @Test fun theSameThingTwiceIsAddedOnce() {
        val row = { rig.row("Review slides", start = "17:00") }
        rig.add("add review slides to my calendar at five", row())
        val again = rig.add("add review slides to my calendar at five", row())
        assertEquals(1, rows.size)
        assertFalse(again.getBoolean("changed")); assertTrue(again.say.contains("already in Work")); assertNull(EventCard.of(again))
        rig.add("add another review slides event at five", row())
        assertEquals(2, rows.size)
    }

    @Test fun aTimeNobodySaidIsRefused() {
        assertTrue(rig.add("add a call to my calendar at three thirty", rig.row("Call", start = "17:00")).error.contains("they didn't say 17:00"))
        assertTrue(rig.add("", rig.row("Call", start = "17:00")).error.contains("didn't arrive"))
        assertTrue(rows.isEmpty())
        rig.add("add a call to my calendar in half an hour", rig.row("Call", start = "10:30"))
        assertEquals(1, rows.size)
    }

    @Test fun severalSentencesOfOneRequestCount() {
        rig.add(listOf("put lunch in my calendar", "what about thursday", "at one"), listOf(rig.row("Lunch", "2026-12-24", "13:00")))
        assertEquals(24, rig.day(rig.event("Lunch").begin))
        assertTrue(rig.add(listOf("put lunch in my calendar", "at one"), listOf(rig.row("Lunch", "2026-12-24", "14:00"))).error.isNotEmpty())
    }

    @Test fun whichCalendarIsAskedOnceAndKept() {
        val family = rig.book.calendar("Family")
        rig.book.picked = null
        val asked = rig.add("add a call to my calendar at three", rig.row("Call", start = "15:00"))
        assertTrue(asked.getBoolean("needs_answer")); assertTrue(rows.isEmpty())
        assertEquals(listOf("Work", "Family"), asked.card.choices.map { it.title })
        assertFalse(asked.say.contains("example.com"))
        assertEquals("Call, today 15:00–15:30", rig.add(listOf("add a call to my calendar at three", "family"), listOf(rig.row("Call", start = "15:00"))).card.line)
        assertEquals(family, rig.event("Call").calendar)
        assertEquals(family, rig.book.picked)
    }

    @Test fun theCalendarCanBeTapped() {
        rig.book.calendar("Family"); rig.book.picked = null
        val asked = rig.add("add a call to my calendar at three", rig.row("Call", start = "15:00"))
        rig.tap(asked.card.choices.last().id)
        assertEquals("Family", rig.event("Call").calendar.name)
        assertTrue(rig.tap(asked.card.choices.first().id).error.contains("closed"))
        assertEquals(1, rows.size)
    }

    @Test fun aNamedCalendarIsForThisOneOnly() {
        rig.book.calendar("Family")
        rig.add("add dinner to my family calendar at seven", rig.row("Dinner", start = "19:00"))
        assertEquals("Family", rig.event("Dinner").calendar.name)
        assertEquals("Work", rig.book.picked!!.name)
    }

    @Test fun threeOfFourWithOneUndo() {
        rig.book.refuseAdd = { it.title == "Stage 3" }
        val r = rig.add(listOf("add all of them to my calendar"), (1..4).map { rig.row("Stage $it", "2026-12-2${it + 3}", "14:00") }, "listed" to true)
        assertEquals("3 OF 4 ADDED", r.card.kicker)
        assertEquals("Stage 1, Stage 2 and 1 more are in Work", r.card.line)
        assertTrue(r.card.texts.any { it.contains("Stage 3 wasn’t added") })
        assertTrue(r.getJSONArray("problems").getString(0).contains("Stage 3"))
        assertEquals(3, rows.size)
        assertEquals("Undone. Stage 1, Stage 2 and 1 more are out of Work", rig.undo().card.line)
        assertTrue(rows.isEmpty())
    }

    @Test fun undoLeavesTheOneSomeoneChangedAndNamesIt() {
        rig.add(listOf("add all of them to my calendar"), (1..3).map { rig.row("Stage $it", "2026-12-2${it + 3}", "14:00") }, "listed" to true)
        rows[1].event = rows[1].event.copy(place = "Hall")
        val r = rig.undo()
        assertEquals("2 OF 3 REMOVED", r.card.kicker)
        assertTrue(r.card.line, r.card.line.startsWith("Stage 2 was changed since"))
        assertEquals("Stage 2", rows.single().event.title)
    }

    @Test fun undoWithNoAnswerCanBeTriedAgain() {
        rig.add("add a call to my calendar at three", rig.row("Call", start = "15:00"))
        rig.book.deaf = true
        assertTrue(rig.undo().getBoolean("again")); assertEquals(1, rows.size)
        rig.book.deaf = false
        assertTrue(rig.undo().getBoolean("ok")); assertTrue(rows.isEmpty())
    }

    @Test fun noClearAnswerIsLookedAtBeforeAddingAgain() {
        rig.book.loseAnswer = true; rig.book.blind = true
        val row = { rig.row("Call", start = "15:00") }
        val r = rig.add("add a call to my calendar at three", row())
        assertEquals("NOT SURE", r.card.kicker); assertFalse(r.has("ok"))
        rig.book.blind = false
        assertEquals("DONE", rig.tap(r.card.button("Check again").value).card.kicker)
        assertEquals(1, rows.size)
        rig.undo(); assertTrue(rows.isEmpty())

        rig.book.blind = true
        rig.add("add a call to my calendar at three", row())
        rig.book.blind = false
        assertTrue(rig.add("add a call to my calendar at three", row()).getBoolean("ok"))
        assertEquals("asked again, it was found and not added twice", 1, rows.size)
    }

    @Test fun aRefusedReminderIsSaidAndCanBeTriedAgain() {
        rig.book.refuseReminder = true
        val r = rig.add("add a call to my calendar at three", rig.row("Call", start = "15:00"))
        assertEquals("In Work, but without its 14:50 reminder", r.card.texts.first())
        assertFalse(r.card.undo)
        assertEquals(EventCard.Act.UNDO, r.card.button("Undo").act)
        val still = rig.tap(r.card.button("Try the reminder again").value)
        assertTrue(still.error.isNotEmpty())
        rig.book.refuseReminder = false
        assertEquals("Work · reminder at 14:50", rig.tap(still.card.button("Try the reminder again").value).card.texts.first())
        assertEquals(10, rows.single().lead)
    }

    @Test fun theFirstOverlapIsNamedAndNotWhenACalendarCantBeRead() {
        rig.event("Standup", 22, 15, length = 15); rig.event("Budget", 22, 15, 10)
        val r = rig.add("add a call to my calendar at three", rig.row("Call", start = "15:00"))
        assertTrue(r.card.texts.contains("Overlaps Standup, 15:00–15:15, and 1 more"))
        rig.book.calendar("Family"); rig.book.unread += "Family"
        assertFalse(rig.add("add chat to my calendar at three", rig.row("Chat", start = "15:00")).toString().contains("verlap"))
    }

    @Test fun anAllDayEventWithATimeToBeReminded() {
        val r = rig.add("add sam's birthday on 3 march to my calendar every year, remind me at nine", rig.row("Sam's birthday", "2027-03-03", null, "repeat" to "yearly"), "remind_at" to "09:00")
        assertTrue(rows.single().yearly)
        assertEquals("Sam's birthday, Wed 3 March, all day", r.card.line)
        assertEquals(listOf("Work · every year", "Meru reminds you at 09:00 that day"), r.card.texts)
        assertEquals("every year", rig.jobs.added.single().getString("repeat"))
        rig.undo()
        assertTrue(rows.isEmpty() && rig.jobs.added.isEmpty())
    }

    @Test fun otherRepeatsAreOfferedInMeru() {
        assertTrue(rig.add("add standup to my calendar every monday at nine", rig.row("Standup", "2026-12-28", "09:00")).error.contains("repeating task"))
        assertTrue(rig.add("add standup to my calendar at nine", rig.row("Standup", "2026-12-28", "09:00", "repeat" to "weekly")).error.contains("repeating task"))
        assertTrue(rows.isEmpty())
    }

    @Test fun tomorrowIsThePhonesTomorrow() {
        rig.now = rig.today.atTime(23, 30).atZone(rig.zone).toInstant().toEpochMilli()
        rig.add("add a call to my calendar tomorrow at nine", rig.row("Call", "2026-12-23", "09:00"))
        assertEquals(23, rig.day(rig.event("Call").begin))
        assertTrue(rig.add("add a call to my calendar yesterday at nine", rig.row("Old", "2026-12-21", "09:00")).error.contains("has passed"))
    }

    @Test fun aClockChangeKeepsTheClockTime() {
        rig.add("add brunch to my calendar on 14 march at nine", rig.row("Brunch", LocalDate.of(2027, 3, 14).toString(), "09:00"))
        assertEquals("09:00", rig.hhmm(rig.event("Brunch").begin))
    }

    @Test fun withTheSwitchOffACalendarWordMeansATask() {
        rig.book.state = BookState.OFF
        assertEquals("tasks", rig.add("put a call in my calendar at three", rig.row("Call", start = "15:00")).getString("elsewhere"))
        assertTrue(rows.isEmpty())
    }

    @Test fun namingGoogleAsksToTurnItOn() {
        rig.book.state = BookState.OFF
        val say = "put a call in my google calendar at three"
        val r = rig.add(say, rig.row("Call", start = "15:00"))
        assertEquals("Voice can’t use Google Calendar yet", r.card.line)
        assertEquals("Nothing is saved so far.", r.card.texts.single())
        val on = r.card.button("Turn on")
        assertEquals(EventCard.Act.TURN_ON, on.act)
        rig.book.state = BookState.READY
        assertEquals("Call, today 15:00–15:30", rig.tap(on.value).card.line)
        assertEquals(1, rows.size)
    }

    @Test fun choosingCalendarsCarriesOnWithTheEventToo() {
        rig.book.state = BookState.NO_CALENDARS
        val r = rig.add("add a call to my calendar at three", rig.row("Call", start = "15:00"))
        assertTrue(rows.isEmpty())
        rig.book.state = BookState.READY
        assertEquals("Call, today 15:00–15:30", rig.tap(r.card.button("Choose calendars").value).card.line)
        assertEquals(1, rows.size)
    }

    @Test fun keepItInMeruSavesATask() {
        rig.book.state = BookState.ASK_AGAIN
        val r = rig.add("put a call in my calendar at three", rig.row("Call", start = "15:00", args = arrayOf("place" to "Riverside")))
        rig.tap(r.card.button("Keep it in Meru").value)
        val t = rig.jobs.added.single()
        assertEquals("15:00", t.getString("due_time")); assertEquals("At Riverside", t.getString("notes"))
        assertTrue(rows.isEmpty())
        rig.add("put a chat in my calendar at three", rig.row("Chat", start = "15:00"))
        rig.add(listOf("put a chat in my calendar at three", "keep it in meru"), listOf(rig.row("Chat", start = "15:00")))
        assertEquals("Chat", rig.jobs.added.last().getString("title"))
    }

    @Test fun accessTurnedOffInTheMiddle() {
        rig.book.state = BookState.NO_ACCESS
        val r = rig.add("add a call to my calendar at three", rig.row("Call", start = "15:00"))
        assertEquals("Android has calendar access turned off for Meru", r.card.line)
        rig.book.state = BookState.READY
        rig.book.seeOnly += rig.work.key
        assertEquals(EventCard.Act.CHOOSE_CALENDARS, rig.add("add a call to my calendar at three", rig.row("Call", start = "15:00")).card.buttons.single().act)
    }

    @Test fun aCardSurvivesTheDoorBetweenTheApps() {
        rig.book.calendar("Family"); rig.book.picked = null
        val r = rig.add("add a call to my calendar at three", rig.row("Call", start = "15:00"))
        val there = EventCard.of(org.json.JSONObject(r.toString()))!!
        assertEquals(r.card, there)
        assertEquals(0xFF3366CC.toInt(), there.choices.first().color)
    }
}
