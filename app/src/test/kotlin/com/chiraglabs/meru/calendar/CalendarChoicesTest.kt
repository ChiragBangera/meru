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
}
