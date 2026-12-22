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
}
