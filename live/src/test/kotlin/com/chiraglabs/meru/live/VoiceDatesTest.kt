package com.chiraglabs.meru.live

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dates from a page, added once: all of them seen first, and only what is ticked goes in. */
class VoiceDatesTest {
    private val rig = EventRig()
    private val desk get() = rig.events.desk
    private val now get() = desk.now.value!!
    private fun row(title: String, date: String, start: String? = null, vararg more: Pair<String, Any>) = rig.row(title, date, start, *more)
    private val term = listOf(
        row("Term starts", "2027-01-04"), row("Parents’ evening", "2027-01-21", "18:00", "end_time" to "20:00"), row("Half-term holiday", "2027-02-15", null, "end_date" to "2027-02-19"),
        row("School fair", "2027-03-06", "11:00", "end_time" to "15:00"), row("Spring concert", "2027-03-18"), row("Term ends", "2027-07-23"),
    )
    private fun offer(rows: List<JSONObject> = term, words: String = "Add the term dates to my calendar") = rig.add(listOf(words), rows, "listed" to true, "site" to "school.example")
    private val titles get() = rig.book.rows.map { it.event.title }
    private fun seen() { desk.open(); desk.seen() }

    @Test fun sixOrMoreAreShownBeforeAnythingIsSaved() {
        val r = offer()
        assertTrue(rig.book.rows.isEmpty())
        assertTrue(r.optBoolean("needs_answer"))
        assertEquals("school.example", now.site)
        assertEquals("the sheet comes up by itself", true, now.open)
        assertEquals(listOf("Mon 4 January · no time given", "Thu 21 January, 18:00–20:00", "Mon 15 to Fri 19 February", "Sat 6 March, 11:00–15:00", "Thu 18 March · no time given", "Fri 23 July · no time given"), now.rows.map { it.line })
        assertTrue(now.rows.all { it.ticked })
        assertEquals("Work", now.place.name)
        assertEquals(EventCard.Act.SEE_DATES, r.card.buttons.single().act)
        assertFalse("the model has no use for each of them", Brain.forModel(r).toString().contains("Spring concert"))
    }

    /** The site gave no end, so the list doesn't claim one. */
    @Test fun aStartWithoutAnEndIsShownAsJustThat() {
        offer(term.take(5) + row("Summer play", "2027-07-09", "19:00"))
        assertEquals("Fri 9 July, 19:00", now.rows.last().line)
    }

    @Test fun fiveAreAddedAsBefore() {
        val r = offer(term.take(5))
        assertEquals(5, titles.size)
        assertNull(desk.now.value)
        assertEquals(EventCard.Kind.DONE, r.card.kind)
    }

    @Test fun anyListFoundWhileLookingForACalendarIsShown() {
        rig.add(listOf("Add the term dates"), term.take(2), "listed" to true, "review" to true)
        assertTrue(titles.isEmpty())
        assertEquals(2, now.rows.size)
        assertEquals("", now.site)
    }

    @Test fun onesAlreadyThereStartUnticked() {
        rig.book.event("School fair", rig.book.at(java.time.LocalDate.of(2027, 3, 6), 11), rig.book.at(java.time.LocalDate.of(2027, 3, 6), 15))
        offer()
        assertEquals(listOf("School fair"), now.rows.filter { !it.ticked }.map { it.draft.title })
        assertTrue(now.rows[3].already)
        // In another calendar it isn't there yet.
        val family = rig.book.calendar("Family")
        desk.aim(family)
        assertTrue(now.rows.all { it.ticked && !it.already })
        assertEquals("the usual one stays", "Work", rig.book.picked!!.name)
    }

    @Test fun onlyWhatIsTickedGoesInWithTheReminderOnTimedOnes() {
        offer(); seen()
        desk.tick(4); desk.lead(60)
        val r = rig.tap(DatesDesk.ADD)
        assertEquals(listOf("Term starts", "Parents’ evening", "Half-term holiday", "School fair", "Term ends"), titles)
        assertEquals(listOf(NO_REMINDER, 60, NO_REMINDER, 60, NO_REMINDER), rig.book.rows.map { it.lead })
        assertEquals("a day without a time is all day", listOf(true, false, true, false, true), rig.book.rows.map { it.event.allDay })
        assertEquals("5 dates are in Work", r.card.line)
        assertEquals("DONE", r.card.kicker)
        assertEquals(listOf("4 January to 23 July · 1 h before", "They won’t change by themselves."), r.card.texts)
        assertTrue(r.card.undo)
        assertNull("the sheet is done", desk.now.value)
        assertTrue(rig.undo().optBoolean("ok"))
        assertTrue(titles.isEmpty())
    }

    @Test fun yesAddThemIsTheButton() {
        offer(); seen(); desk.tick(0)
        val r = rig.add(listOf("Add the term dates to my calendar", "Yes, add them"), emptyList())
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertEquals(5, titles.size)
        assertFalse("Term starts" in titles)
        rig.add(listOf("Yes, add them"), emptyList())
        assertEquals("once", 5, titles.size)
    }

    @Test fun aYesBeforeTheyWereSeenAddsNothing() {
        offer()
        val r = rig.add(listOf("Add the term dates to my calendar", "Yes, add them"), emptyList())
        assertTrue(titles.isEmpty())
        assertTrue(r.say, r.say.contains("haven't seen"))
        seen()
        assertTrue(rig.add(listOf("Yes"), emptyList()).optBoolean("ok"))
        assertEquals(6, titles.size)
    }

    /** The button on a card that isn't in Meru: Meru's sheet comes up, and a yes counts once it has. */
    @Test fun seeTheDatesOpensThemAndAddsNothing() {
        offer(); desk.hide()
        rig.tap(DatesDesk.SEE)
        assertTrue(now.open); assertTrue(titles.isEmpty())
        desk.seen()
        assertTrue(rig.add(listOf("Yes"), emptyList()).optBoolean("ok"))
        assertEquals(6, titles.size)
    }

    @Test fun theSameRequestTwiceIsNotAYes() {
        offer(); seen(); offer()
        assertTrue(titles.isEmpty())
    }

    @Test fun noPutsTheListAway() {
        offer(); seen()
        rig.add(listOf("Add the term dates", "No"), emptyList())
        assertNull(desk.now.value)
        assertTrue(titles.isEmpty())
    }

    @Test fun onlyTheRefusedOnesAreTriedAgain() {
        offer(); seen()
        rig.book.refuseAdd = { it.title.startsWith("Term") }
        val part = rig.tap(DatesDesk.ADD)
        assertEquals("4 OF 6 ADDED", part.card.kicker)
        assertEquals("4 dates are in Work", part.card.line)
        assertEquals(listOf("Your phone’s calendar didn’t take the other 2.", "Trying again won’t add any twice."), part.card.texts)
        // One of them went in after all, from somewhere else.
        rig.book.event("Term starts", rig.utc(java.time.LocalDate.of(2027, 1, 4)), rig.utc(java.time.LocalDate.of(2027, 1, 5)), allDay = true)
        rig.book.refuseAdd = { false }
        val all = rig.tap(part.card.button("Add the other 2").value)
        assertEquals("6 dates are in Work", all.card.line)
        assertEquals("no second copy", 1, titles.count { it == "Term starts" })
        assertEquals(6, titles.size)
        assertFalse("one entry to undo, not two", Brain.changed(EventActions.CHANGE, all))
        assertTrue(rig.undo().optBoolean("ok"))
        assertEquals("what Meru didn’t add stays", listOf("Term starts"), titles)
    }

    @Test fun oneWhoseAnswerWasLostIsNotAddedTwice() {
        offer(); seen()
        rig.book.loseAnswer = true
        rig.tap(DatesDesk.ADD)
        assertEquals(6, titles.size)
        assertEquals(6, titles.distinct().size)
    }

    @Test fun whenNoneGoInItSaysSo() {
        offer(); seen()
        rig.book.refuseAdd = { true }
        val r = rig.tap(DatesDesk.ADD)
        assertEquals(EventCard.Kind.FAIL, r.card.kind)
        assertEquals("NOT CHANGED", r.card.kicker)
        assertTrue(r.has("error"))
    }

    @Test fun nothingTickedAddsNothing() {
        offer(); seen()
        now.rows.indices.forEach { desk.tick(it) }
        assertEquals(0, now.count)
        assertFalse(Brain.changed(EventActions.CHANGE, rig.tap(DatesDesk.ADD)))
        assertTrue(titles.isEmpty())
    }

    @Test fun aReminderThatHasPassedWaitsForTheStart() {
        offer(listOf(row("Soon", "2026-12-22", "10:05")) + term); seen()
        rig.tap(DatesDesk.ADD)
        assertEquals(0, rig.book.rows.first().lead)
    }

    @Test fun afterOnlyDatesWereFoundYesShowsThem() {
        val request = JSONObject().put("want", "term dates").put("events", JSONArray(term)).put("site", "school.example").put("by", "the school")
        runBlocking { rig.events.follow(request, listOf("Add the school’s term dates")) }
        assertFalse(now.open)
        val r = runBlocking { rig.events.follow(JSONObject().put("want", "term dates"), listOf("Add the school’s term dates", "Yes please")) }.json
        assertTrue(r.toString(), now.open)
        assertTrue(titles.isEmpty())
    }
}
