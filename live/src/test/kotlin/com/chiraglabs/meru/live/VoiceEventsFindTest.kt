package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The only way an event's text reaches the model, and how little of it does. */
class VoiceEventsFindTest {
    private val rig = EventRig()
    private fun JSONObject.rows() = getJSONArray("events").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

    @Test fun twelveAtMostAndHowManyMore() {
        repeat(15) { rig.event("Slot $it", 23, 6 + it, length = 30) }
        val found = rig.find("from" to "2026-12-23")
        assertEquals(12, found.rows().size)
        assertEquals(3, found.getInt("more"))
        assertEquals("Wed 2026-12-23 06:00-06:30", found.rows().first().getString("when"))
    }

    @Test fun aReferenceKeepsItsEventAndIsNeverReused() {
        rig.event("Dentist", 23, 9); rig.event("Client call", 24, 14)
        assertEquals("e1", rig.ref("dentist"))
        assertEquals("e2", rig.ref("client call"))
        assertEquals("e1", rig.ref("dentist"))
    }

    @Test fun wordsWithoutDatesLookNinetyDaysAheadAndSaySo() {
        rig.book.event("Conference", rig.book.at(rig.today.plusDays(60), 9), rig.book.at(rig.today.plusDays(60), 10))
        val found = rig.find("words" to "conference")
        assertEquals(1, found.rows().size)
        assertEquals("2026-12-22 to 2027-03-22", found.getString("searched"))
        assertEquals("2026-12-22 to 2026-12-29", rig.find().getString("searched"))
        assertTrue(rig.find("from" to "Friday").error.contains("YYYY-MM-DD"))
    }

    @Test fun aDayMayComeWithATime() {
        rig.event("Dentist", 23, 9); rig.event("Client call", 24, 14)
        val one = rig.find("from" to "2026-12-23T06:00:00Z")
        assertEquals("2026-12-23 to 2026-12-23", one.getString("searched"))
        assertEquals("Dentist", one.rows().single().getString("title"))
        assertEquals("2026-12-23 to 2026-12-23", rig.find("from" to "2026-12-23T12:00:00Z", "to" to "2026-12-23T23:59:59Z").getString("searched"))
        // Up to midnight is up to the end of the day before.
        assertEquals("2026-12-23 to 2026-12-23", rig.find("from" to "2026-12-23T00:00:00", "to" to "2026-12-24T00:00:00").getString("searched"))
        assertTrue(rig.find("from" to "2026-13-45T06:00:00Z").error.contains("YYYY-MM-DD"))
        assertTrue(rig.find("from" to "2026-12-23 or later").error.contains("YYYY-MM-DD"))
    }

    @Test fun aPartOfTheDayIsNotAName() {
        rig.event("Dentist", 23, 9); rig.event("Morning run", 23, 7)
        assertEquals(2, rig.find("from" to "2026-12-23", "words" to "morning").rows().size)
        assertEquals("Dentist", rig.find("from" to "2026-12-23", "words" to "dentist in the morning").rows().single().getString("title"))
        assertEquals("Morning run", rig.find("from" to "2026-12-23", "words" to "morning run").rows().single().getString("title"))
        // Without a day it can only be part of a name.
        assertEquals("Morning run", rig.find("words" to "morning").rows().single().getString("title"))
        assertTrue(rig.find("from" to "2026-12-23", "words" to "lunch").rows().isEmpty())
    }

    @Test fun aDayInTheWordsIsNotANameEither() {
        rig.event("Dentist", 24, 9); rig.event("Friday prayers", 25, 13); rig.event("Lunch with Sam", 25, 12)
        fun titles(day: Int, words: String) = rig.find("from" to "2026-12-${day}T06:00:00Z", "words" to words).rows().map { it.getString("title") }
        for (words in listOf("Thursday morning", "tomorrow morning", "this Thursday")) assertEquals(words, listOf("Dentist"), titles(24, words))
        assertEquals(listOf("Dentist"), titles(24, "dentist on Thursday"))
        assertEquals(listOf("Friday prayers"), titles(25, "friday prayers"))
        assertTrue(titles(24, "Thursday lunch").isEmpty())
    }

    @Test fun theWholeNameIsTriedFirst() {
        for (d in 23..29) rig.event("Day shift", d, 9)
        rig.event("Night shift", 30, 21)
        val found = rig.find("words" to "night shift", "from" to "2026-12-22", "to" to "2027-01-22")
        assertEquals("Night shift", found.rows().single().getString("title"))
    }

    @Test fun aNameInAnotherScriptNeverBringsEverything() {
        rig.event("Dentist", 23, 9)
        for (words in listOf("योग", "योग morning")) assertTrue(words, rig.find("from" to "2026-12-23", "words" to words).rows().isEmpty())
    }

    @Test fun aRepeatingEventIsShownOnceAtItsNextTime() {
        val past = rig.event("Standup", 22, 9, length = 15, repeats = "Every day").event
        for (d in 23..25) rig.book.rows += PretendEventBook.Row(past.copy(begin = rig.at(d, 9), end = rig.at(d, 9, 15)), hold = BookHold.REPEATS)
        val one = rig.find("words" to "standup").rows().single()
        assertEquals("Wed 2026-12-23 09:00-09:15", one.getString("when"))
        assertEquals("every day", one.getString("repeats"))
        assertFalse(one.getBoolean("can_change"))
    }

    @Test fun busyStaysBusy() {
        rig.book.event("Busy", rig.at(23, 9), rig.at(23, 10), place = "Secret Street", busyOnly = true)
        val found = rig.find("from" to "2026-12-23")
        assertEquals("Busy", found.rows().single().getString("title"))
        assertFalse(found.toString().contains("Secret"))
        assertTrue(rig.find("words" to "secret").rows().isEmpty())
    }

    @Test fun aCalendarThatCantBeReadIsNamed() {
        rig.book.calendar("Family")
        rig.book.unread += "Family"
        val found = rig.find("from" to "2026-12-23")
        assertEquals("Family", found.getJSONArray("couldnt_read").getString(0))
        assertTrue(found.getString("careful").contains("Never say a time is empty"))
    }

    @Test fun twoOfOneNameAreNumberedAndNothingPrivateIsSent() {
        val a = rig.book.calendar("Personal")
        val b = rig.book.calendar("Personal", "alex@example.com")
        rig.event("Gym", 23, 7, calendar = a); rig.event("Swim", 23, 8, calendar = b)
        val found = rig.find("from" to "2026-12-23")
        assertEquals(listOf("Personal 1", "Personal 2"), found.rows().map { it.getString("calendar") })
        for (secret in listOf("example.com", "\"id\"", rig.event("Gym").id.toString(), "key")) assertFalse(secret, found.toString().contains(secret))
    }

    @Test fun whatCantBeChangedSaysSo() {
        rig.event("Client call", 23, 9).guests = 3
        rig.event("Dentist", 23, 11)
        assertEquals(listOf(true, false), rig.find("from" to "2026-12-23").rows().map { it.has("can_change") })
    }

    @Test fun placeAllDayAndPastMidnight() {
        rig.event("Party", 31, 21, length = 240, place = "Riverside")
        rig.allDay("Trip", rig.today.plusDays(2), rig.today.plusDays(4))
        val rows = rig.find("words" to "party").rows() + rig.find("words" to "trip").rows()
        assertEquals("Riverside", rows[0].getString("place"))
        assertEquals("Thu 2026-12-31 21:00-01:00 (ends 2027-01-01)", rows[0].getString("when"))
        assertEquals("Thu 2026-12-24 to 2026-12-26, all day", rows[1].getString("when"))
    }

    @Test fun whenVoiceMayNotLook() {
        rig.event("Dentist", 23, 9)
        rig.book.state = BookState.OFF
        val off = rig.find(heard = "what's on tomorrow")
        assertTrue(off.error.contains("isn't allowed")); assertNull(EventCard.of(off))
        val named = rig.find(heard = "what's in my google calendar tomorrow")
        assertEquals("Voice can’t use Google Calendar yet", named.card.line)
        rig.book.state = BookState.ASK_AGAIN
        assertEquals(EventCard.Act.TURN_ON, rig.find().card.button("Turn on").act)
        rig.book.state = BookState.NO_ACCESS
        assertEquals(EventCard.Act.ANDROID_SETTINGS, rig.find().card.button("Open Android settings").act)
        rig.book.state = BookState.NO_CALENDARS
        assertEquals("No calendars are shown in Meru yet", rig.find().card.line)
        assertTrue(rig.book.looked.isEmpty())
    }

    @Test fun aQuestionAskedBeforeVoiceCouldLookIsAnsweredAfterTheTap() {
        rig.event("Dentist", 23, 9); rig.event("Client call", 23, 14)
        rig.book.state = BookState.OFF
        val first = rig.find("from" to "2026-12-23", heard = "what's on my google calendar tomorrow")
        // Turned on, with nothing chosen yet: the question waits for that too.
        rig.book.state = BookState.NO_CALENDARS
        val none = rig.tap(first.card.button("Turn on").value)
        assertEquals("No calendars are shown in Meru yet", none.card.line)
        assertTrue(rig.book.looked.isEmpty())
        rig.book.state = BookState.READY
        val r = rig.tap(none.card.button("Choose calendars").value)
        assertEquals(EventCard.Kind.ANSWER, r.card.kind)
        assertEquals("2 events", r.card.line)
        assertEquals(listOf("Dentist · tomorrow 09:00–10:00", "Client call · tomorrow 14:00–15:00"), r.card.texts)
        // Nothing was saved, and it isn't said as if it was.
        assertFalse(ActionResults.changed(EventActions.CHANGE, r) || ActionResults.alreadyDone(EventActions.CHANGE, r))
        assertFalse("names stay on the card", r.say.contains("Dentist"))
    }

    @Test fun anAnswerAfterATapSaysWhatItDoesntKnow() {
        fun asked(vararg args: Pair<String, Any>): EventCard {
            rig.book.state = BookState.ASK_AGAIN
            val on = rig.find(*args).card.button("Turn on")
            rig.book.state = BookState.READY
            return rig.tap(on.value).card
        }
        assertEquals("Nothing on your calendar then", asked("from" to "2026-12-23").line)
        assertEquals("Nothing found", asked("words" to "recital").line)
        rig.event("Dentist", 23, 9)
        assertEquals("Dentist, tomorrow 09:00–10:00", asked("from" to "2026-12-23").line)
        rig.book.unread += "Family"
        assertEquals(listOf("Family couldn’t be read."), asked("from" to "2026-12-23").texts)
        assertEquals("I can’t say for sure", asked("from" to "2026-12-24").line)
    }

    @Test fun anAnswerAfterATapShowsTheEventsAndWhatIsntSyncing() {
        rig.book.calendar("Family")
        rig.book.asleep += "Family"
        fun asked(): EventCard {
            rig.book.state = BookState.ASK_AGAIN
            val on = rig.find("from" to "2026-12-23").card.button("Turn on")
            rig.book.state = BookState.READY
            return rig.tap(on.value).card
        }
        assertEquals("nothing found", "I can’t say for sure. Family isn’t syncing on this phone.", asked().line)
        rig.event("Dentist", 23, 9)
        val one = asked()
        assertEquals("Dentist, tomorrow 09:00–10:00", one.line)
        assertEquals(listOf("Family isn’t syncing on this phone."), one.texts)
        assertEquals(EventCard.Act.CHOOSE_CALENDARS, one.button("Choose calendars").act)
        rig.event("Client call", 23, 14)
        assertEquals(listOf("Dentist · tomorrow 09:00–10:00", "Client call · tomorrow 14:00–15:00", "Family isn’t syncing on this phone."), asked().texts)
    }

    @Test fun aCalendarThatIsntSyncingIsNamedAndNothingIsCalledFree() {
        rig.book.calendar("Family")
        rig.book.asleep += "Family"
        rig.event("Dentist", 23, 9)
        val found = rig.find("from" to "2026-12-23")
        assertEquals("Family", found.getJSONArray("not_syncing").getString(0))
        assertTrue(found.getString("careful").contains("Never say a time is empty"))
        val card = found.card
        assertEquals("MERU", card.kicker)
        assertEquals("I can’t say for sure. Family isn’t syncing on this phone.", card.line)
        assertEquals(listOf("Turn on sync in Calendars to show."), card.texts)
        assertEquals(EventCard.Act.CHOOSE_CALENDARS, card.button("Choose calendars").act)
        assertNull("the one they asked for was found", EventCard.of(rig.find("words" to "dentist")))
        assertEquals("not found, but it may only be missing here", "MERU", rig.find("words" to "recital").card.kicker)
    }

    @Test fun oneThatLeavesTheirTimeFreeOnlyMattersWhenSomethingIsntFound() {
        rig.book.calendar("Football")
        rig.book.stale += "Football"
        val day = rig.find("from" to "2026-12-23")
        assertEquals("Football", day.getJSONArray("not_syncing").getString(0))
        assertFalse(day.getString("careful").contains("empty"))
        assertNull(EventCard.of(day))
        assertEquals("I can’t say for sure. Football isn’t syncing on this phone.", rig.find("words" to "spurs").card.line)
    }

    @Test fun severalThatArentSyncingAreCounted() {
        rig.book.calendar("Family"); rig.book.calendar("Football")
        rig.book.asleep += "Family"; rig.book.stale += "Football"
        assertEquals("I can’t say for sure. Family and Football aren’t syncing on this phone.", rig.find("words" to "spurs").card.line)
        assertEquals("I can’t say for sure. Family isn’t syncing on this phone.", rig.find("from" to "2026-12-23").card.line)
    }

    @Test fun whatDoesntTakeUpTimeSaysSo() {
        rig.event("Dentist", 23, 9)
        val game = rig.event("City v Spurs", 23, 11)
        game.event = game.event.copy(free = true)
        val rows = rig.find("from" to "2026-12-23").rows()
        assertFalse(rows[0].has("takes_up_time"))
        assertFalse(rows[1].getBoolean("takes_up_time"))
    }

    @Test fun oneThatCanOnlyBeSeenCanStillGetAReminder() {
        rig.event("City v Spurs", 26, 20, hold = BookHold.SEE_ONLY)
        rig.event("Earlier game", 22, 9, hold = BookHold.SEE_ONLY)
        rig.event("Google rings", 26, 12, hold = BookHold.SEE_ONLY).lead = 15
        rig.event("Client call", 26, 9, hold = BookHold.OTHERS)
        fun can(words: String) = rig.find("words" to words, "from" to "2026-12-22", "to" to "2026-12-27").rows().single().optBoolean("can_remind")
        assertEquals(listOf(true, false, false, false), listOf("spurs", "earlier", "google", "client").map(::can))
    }
}
