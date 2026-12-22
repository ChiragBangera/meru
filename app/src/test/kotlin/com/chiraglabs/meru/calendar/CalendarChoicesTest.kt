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

    // ------------------------------------------------------------ waiting for a new calendar

    private val day = 86_400_000L

    @Test fun waitingForANewCalendarIsKept() {
        val file = folder.root.resolve("wait.json")
        CalendarChoices(file).expect("Riverside Theatre", setOf("a\n1", "a\n2"), 5_000)
        assertEquals(Expected(5_000, "Riverside Theatre", setOf("a\n1", "a\n2")), CalendarChoices(file).state.value.expected)
        CalendarChoices(file).stopExpecting()
        assertEquals(null, CalendarChoices(file).state.value.expected)
    }

    @Test fun waitingEndsAfterAWeekOrWhenTheNewOneIsShown() {
        val c = CalendarChoices(folder.root.resolve("week.json"))
        c.expect("Tides", setOf("a\n1"), 0)
        assertEquals("Tides", c.expected(7 * day - 1)?.name)
        assertEquals(null, c.expected(7 * day))
        c.save(listOf(Choice("a\n1", "One", false)))
        assertEquals("another choice doesn't end it", "Tides", c.state.value.expected?.name)
        c.save(listOf(Choice("a\n1", "One", false), Choice("a\n9", "Tides", false)))
        assertEquals(null, c.state.value.expected)
    }

    @Test fun aSecondLinkKeepsWhatWasHereBeforeTheFirst() {
        val c = CalendarChoices(folder.root.resolve("two.json"))
        c.expect("Tides", setOf("a\n1"), 0)
        c.expect("Moon phases", setOf("a\n1", "a\n2"), day)
        assertEquals(Expected(day, "Moon phases", setOf("a\n1")), c.state.value.expected)
        c.expect("Later", setOf("a\n1", "a\n2"), 9 * day)
        assertEquals("the old wait was over", setOf("a\n1", "a\n2"), c.state.value.expected?.before)
    }

    @Test fun aLinkIsNeverKeptAsAName() {
        val file = folder.root.resolve("link.json")
        file.writeText("""{"offerClosed":true,"calendars":[{"key":"a\\n1","name":"https://council.example/feeds/9f8b7c6d5e4f3a2b1c0d.ics","busyOnly":false}]}""")
        val c = CalendarChoices(file)
        assertEquals("council.example", c.state.value.calendars.single().name)
        assertEquals(null, c.state.value.expected)
        c.expect("webcal://council.example/9f8b7c6d5e4f3a2b1c0d.ics", emptySet(), 0)
        c.save(listOf(Choice("a\n1", "https://council.example/feeds/9f8b7c6d5e4f3a2b1c0d.ics", false)))
        assertFalse(file.readText(), "9f8b7c6d" in file.readText())
    }
}
