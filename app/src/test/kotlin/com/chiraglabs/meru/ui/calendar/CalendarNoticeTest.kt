package com.chiraglabs.meru.ui.calendar

import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.Asleep
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.calendar.Choice
import com.chiraglabs.meru.calendar.Chosen
import com.chiraglabs.meru.calendar.Sleep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One notice at a time under the buttons in Calendar, and exactly what it says. */
class CalendarNoticeTest {
    private val chosen = Chosen(listOf(Choice("f", "Family", false)), offerClosed = true)
    private fun of(vararg asleep: Asleep, missing: List<String> = emptyList(), access: Access = Access.ON, freeTime: Boolean = true, refused: List<String> = emptyList(), stretch: String = "Today") =
        noticeOf(CalendarRead(access, missing = missing, asleep = asleep.toList(), blind = missing.isNotEmpty() || asleep.any { it.takesUp }), chosen, stretch, freeTime, refused)
    private fun family(state: Sleep) = Asleep("f", "Family", state, takesUp = true)
    private fun football(state: Sleep) = Asleep("r", "Football", state, takesUp = false)
    private fun personal(state: Sleep) = Asleep("p", "Personal", state, takesUp = true)

    @Test fun nothingWrongSaysNothing() = assertNull(of())

    @Test fun aCalendarThatIsntSyncing() {
        val n = of(family(Sleep.OFF))!!
        assertEquals("Family isn’t syncing", n.title)
        assertEquals("Today may be missing meetings, so free time is hidden.", n.words)
        assertEquals(NoticeAct.SYNC to "Turn on sync", n.primary)
        assertEquals(NoticeAct.STOP_THESE to "Stop showing", n.secondary)
        assertNull(n.close)
        assertEquals("This week may be missing meetings.", of(family(Sleep.OFF), freeTime = false, stretch = "This week")!!.words)
    }

    @Test fun oneThatLeavesTheTimeFree() {
        assertEquals("New events and changes won’t arrive.", of(football(Sleep.OFF))!!.words)
        assertEquals("one of them takes up time", "Today may be missing meetings, so free time is hidden.", of(football(Sleep.OFF), family(Sleep.OFF))!!.words)
    }

    @Test fun severalShareANotice() = assertEquals("2 calendars aren’t syncing", of(football(Sleep.OFF), family(Sleep.OFF))!!.title)

    @Test fun thePhonesSyncIsOff() {
        val n = of(personal(Sleep.PHONE), family(Sleep.PHONE), football(Sleep.PHONE))!!
        assertEquals("Sync is off on this phone", n.title)
        assertEquals("Personal, Family and Football may be out of date, so free time is hidden.", n.words)
        assertEquals(NoticeAct.ANDROID to "Open Android settings", n.primary)
        assertEquals("Family may be out of date.", of(family(Sleep.PHONE), freeTime = false)!!.words)
        assertEquals("Football may be out of date.", of(football(Sleep.PHONE))!!.words)
    }

    @Test fun waitingForGoogle() {
        val coming = of(family(Sleep.COMING))!!
        assertEquals("Getting Family from Google" to "Free time is hidden until it’s here.", coming.title to coming.words)
        assertNull(coming.primary)
        assertEquals("Its events will show here once they arrive.", of(football(Sleep.COMING))!!.words)
        val nothing = of(family(Sleep.NOTHING))!!
        assertEquals("Nothing from Family yet" to "Google may still be sending it, or it’s empty.", nothing.title to nothing.words)
        assertNull(nothing.primary)
        assertEquals(NoticeAct.GOOGLE to "Open Google Calendar", nothing.secondary)
        assertEquals(NoticeAct.CLOSE_WAIT, nothing.close)
    }

    @Test fun whenThePhoneDidntTurnItOn() {
        val n = of(family(Sleep.OFF), refused = listOf("f"))!!
        assertEquals("Sync for Family didn’t turn on" to "You can turn it on in Google Calendar’s own settings.", n.title to n.words)
        assertEquals(NoticeAct.GOOGLE to "Open Google Calendar", n.primary)
        assertEquals(NoticeAct.CLOSE_REFUSED, n.close)
        assertNull("it's on by now", of(refused = listOf("f")))
    }

    @Test fun theWorstComesFirst() {
        val all = listOf(family(Sleep.COMING), football(Sleep.OFF))
        assertEquals("Meru can’t read your calendars", of(access = Access.OFF)!!.title)
        assertEquals("Work couldn’t be read", of(*all.toTypedArray(), missing = listOf("Work"))!!.title)
        assertEquals("Football isn’t syncing", of(*all.toTypedArray())!!.title)
    }

    @Test fun anUnreadCalendarThatLeavesTheTimeFreeHidesNothing() {
        val read = CalendarRead(Access.ON, missing = listOf("Football"), blind = false)
        assertEquals("Today may be missing events.", noticeOf(read, chosen, "Today", true, emptyList())!!.words)
    }

    @Test fun theOfferStaysUntilItsAnswered() {
        assertEquals("See Google Calendar here", noticeOf(CalendarRead(Access.NONE), Chosen(), "Today", true, emptyList())!!.title)
        assertNull(noticeOf(CalendarRead(Access.NONE), Chosen(offerClosed = true), "Today", true, emptyList()))
    }

    private fun new(name: String) = com.chiraglabs.meru.calendar.CalendarSource(9, "k$name", "name@gmail.com", name, 0x123456, canEdit = false, syncOn = true)

    @Test fun aNewCalendarIsHere() {
        val read = CalendarRead(Access.ON)
        val n = noticeOf(read, chosen, "Today", true, emptyList(), listOf(new("Riverside Theatre")))!!
        assertEquals("Riverside Theatre is here" to "The calendar you added in Google.", n.title to n.words)
        assertEquals(NoticeAct.SHOW_NEW to "Show it", n.primary)
        assertNull(n.secondary)
        assertEquals(NoticeAct.CLOSE_NEW, n.close)
        assertEquals(0x123456, n.color)
        val two = noticeOf(read, chosen, "Today", true, emptyList(), listOf(new("Riverside Theatre"), new("Holidays")))!!
        assertEquals("2 new calendars are here" to "One of them may be the one you added in Google.", two.title to two.words)
        assertEquals("Show them", two.primary!!.second)
        assertEquals("missing meetings matter more", "Family isn’t syncing", noticeOf(CalendarRead(Access.ON, asleep = listOf(family(Sleep.OFF))), chosen, "Today", true, emptyList(), listOf(new("Holidays")))!!.title)
        assertEquals("but not the offer", "Holidays is here", noticeOf(CalendarRead(Access.NONE), Chosen(), "Today", true, emptyList(), listOf(new("Holidays")))!!.title)
    }
}
