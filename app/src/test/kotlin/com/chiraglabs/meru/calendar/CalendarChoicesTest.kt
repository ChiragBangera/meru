package com.chiraglabs.meru.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Which calendars the person chose: kept on this phone, and never the events themselves. */
class CalendarChoicesTest {
    @get:Rule val folder = TemporaryFolder()
    private val file get() = folder.root.resolve("calendars.json")

    @Test fun nothingIsChosenAtFirstAndTheOfferIsOpen() {
        val state = CalendarChoices(file).state.value
        assertTrue(state.calendars.isEmpty())
        assertFalse(state.offerClosed)
    }

    @Test fun aChoiceIsKept() {
        val work = Choice("sam@example.com\ncal1", "Work", busyOnly = true)
        CalendarChoices(file).save(listOf(work))
        assertEquals(listOf(work), CalendarChoices(file).state.value.calendars)
    }

    @Test fun choosingClosesTheOfferForGood() {
        val choices = CalendarChoices(file)
        choices.save(listOf(Choice("a", "Work", false)))
        choices.save(emptyList())
        assertTrue(CalendarChoices(file).state.value.offerClosed)
    }

    @Test fun notNowIsRemembered() {
        CalendarChoices(file).closeOffer()
        assertTrue(CalendarChoices(file).state.value.offerClosed)
    }

    @Test fun aDamagedFileMeansNothingIsChosen() {
        file.writeText("{\"calendars\":[{\"key\"")
        assertTrue(CalendarChoices(file).state.value.calendars.isEmpty())
    }

    @Test fun newEventsKeepTheirCalendarWhileItsShown() {
        val file = folder.root.resolve("target.json")
        val work = Choice("a\nwork", "Work", false); val family = Choice("a\nfamily", "Family", false)
        CalendarChoices(file).apply { save(listOf(work, family)); aim(family.key) }
        assertEquals(family.key, CalendarChoices(file).state.value.target)
        CalendarChoices(file).apply { save(listOf(work, family.copy(busyOnly = true))) }
        assertEquals(family.key, CalendarChoices(file).state.value.target)
        CalendarChoices(file).apply { save(listOf(work)) }
        assertEquals("not another one instead", null, CalendarChoices(file).state.value.target)
    }

    @Test fun aCalendarThatFollowsALinkLeavesTheTimeFreeUntilYouSayOtherwise() {
        val football = Choice("sam@example.com\nabc@import.calendar.google.com", "Football", false)
        val work = Choice("sam@example.com\nwork@example.com", "Work", false)
        assertFalse(football.takesUp)
        assertTrue(work.takesUp)
        assertTrue(football.copy(takesTime = true).takesUp)
        assertFalse(work.copy(takesTime = false).takesUp)
    }

    @Test fun whetherItTakesUpTimeIsKept() {
        val choices = listOf(Choice("a", "Work", false, takesTime = false), Choice("b", "Family", false, takesTime = true), Choice("c", "Personal", false))
        CalendarChoices(file).save(choices)
        assertEquals(choices, CalendarChoices(file).state.value.calendars)
    }

    @Test fun aFileFromBeforeSaysItWasNeverSet() {
        file.writeText("""{"offerClosed":true,"calendars":[{"key":"a","name":"Work","busyOnly":false}]}""")
        assertEquals(null, CalendarChoices(file).state.value.calendars.single().takesTime)
    }

    @Test fun aCalendarNoLongerShownIsntWaitedFor() {
        val choices = CalendarChoices(file)
        choices.save(listOf(Choice("a", "Work", false), Choice("b", "Family", false)))
        choices.await("a", had = false, now = 5); choices.await("b", had = true, now = 6)
        choices.save(listOf(Choice("b", "Family", true)))
        assertEquals(mapOf("b" to Waiting(6, true)), CalendarChoices(file).state.value.waiting)
    }
}
