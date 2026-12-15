package com.chiraglabs.meru.meru

import com.chiraglabs.meru.meru.MeruFixtures.hm
import com.chiraglabs.meru.meru.MeruFixtures.inputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5 Nov, Tasks in Meru: the card's Tasks page and which page opens (Prototype board's sample tasks). */
class MeruTasksPageTest {

    private val receipts = MeruTask("t:1", "Submit expense receipts", day = -4, dueWords = "Fri")
    private val rent = MeruTask("t:2", "Pay rent", day = 0, minute = hm(18), note = "monthly on the 6th")
    private val mom = MeruTask("t:3", "Call mom", day = 0, minute = hm(19, 30))
    private val milk = MeruTask("t:4", "Buy milk", day = 0)
    private val dentist = MeruTask("t:5", "Book the dentist", day = 1, minute = hm(10))
    private val passport = MeruTask("t:6", "Renew passport", day = 2, dueWords = "Thu", high = true)
    private val bike = MeruTask("t:7", "Fix the bike light", day = null)
    private val plants = MeruTask("t:8", "Water the plants", day = 0, done = true)
    private val sample = listOf(bike, passport, dentist, milk, mom, rent, receipts, plants)

    private fun page(tasks: List<MeruTask> = sample, lead: String? = null) =
        MeruEngine.tasksPage(inputs(hm(6, 31), emptyList()).copy(weekday = "Tue", tasks = tasks), lead)

    @Test
    fun thePrototypesTuesday() {
        val p = page()
        assertEquals("overdue and today count", "4 tasks today", p.title)
        assertEquals("TUE 6:31 · 1 DONE", p.stamp)
        assertEquals(4, p.left)
        assertEquals(listOf("Overdue", "Today", "Tomorrow", "Upcoming", "Someday"), p.sections.map { it.title })
        assertEquals(listOf("Fri" to "Submit expense receipts"), p.sections[0].rows.map { it.time to it.name })
        assertTrue("overdue squares are red", p.sections[0].rows.single().overdue)
        assertEquals("by time, an all-day one last", listOf("18:00" to "Pay rent", "19:30" to "Call mom", "" to "Buy milk"), p.sections[1].rows.map { it.time to it.name })
        assertEquals("monthly on the 6th", p.sections[1].rows[0].note)
        assertEquals(listOf("10:00" to "Book the dentist"), p.sections[2].rows.map { it.time to it.name })
        assertEquals("upcoming shows its weekday", listOf("Thu" to "Renew passport"), p.sections[3].rows.map { it.time to it.name })
        assertTrue(p.sections[3].rows.single().high)
        assertEquals(listOf("" to "Fix the bike light"), p.sections[4].rows.map { it.time to it.name })
        assertEquals("1 done · Water the plants", p.finishedWords)
    }

    @Test
    fun aTaskThatBloomedLeadsUnderDueNow() {
        val p = page(lead = "t:2")
        assertEquals("Due now", p.sections.first().title)
        assertTrue(p.sections.first().now)
        assertEquals(listOf("Pay rent"), p.sections.first().rows.map { it.name })
        assertTrue("it isn't repeated under Today", p.sections.first { it.key == "today" }.rows.none { it.key == "t:2" })
        assertEquals("still counted once", 4, p.left)
    }

    @Test
    fun aLeadDoneOrMovedOnIsntDueNow() {
        assertEquals("Overdue", page(sample.map { if (it.key == "t:2") it.copy(done = true) else it }, lead = "t:2").sections.first().title)
        assertEquals("Overdue", page(sample.map { if (it.key == "t:2") it.copy(day = 1) else it }, lead = "t:2").sections.first().title)
    }

    @Test
    fun theTitleCounts() {
        assertEquals("Nothing left today", page(listOf(bike, plants)).title)
        assertEquals("1 task today", page(listOf(milk)).title)
        assertEquals("TUE 6:31 · 0 DONE", page(emptyList()).stamp)
        assertTrue(page(emptyList()).sections.isEmpty())
        val many = (1..5).map { MeruTask("t:d$it", "Done $it", day = 0, done = true) }
        assertEquals("5 done · Done 1, Done 2, Done 3 +2", page(many).finishedWords)
    }

    @Test
    fun theHabitsPageLeavesTasksToTheTasksPage() {
        val i = inputs(hm(6, 31), MeruFixtures.tuesday, overdue = listOf(MeruFixtures.receipts), bead = true).copy(weekday = "Tue")
        val mem = MeruMemory(day = MeruFixtures.TODAY, morningDone = true)
        val habits = MeruEngine.dayCard(i, mem, habitsOnly = true)
        assertTrue(habits.overdue.isEmpty())
        assertTrue(habits.later.none { it.key.startsWith("t:") })
        assertTrue(habits.mala.none { it.task })
        assertEquals("${habits.left} left today", habits.title)
        val whole = MeruEngine.dayCard(i, mem)
        assertTrue("without it, as before", whole.later.any { it.key.startsWith("t:") })
    }

    @Test
    fun whichPageOpens() {
        // A bloom opens the page of what bloomed.
        assertEquals(1, MeruEngine.cardPage(listOf("t:2"), morning = false, recent = true, last = 0, opensOnTasks = false))
        assertEquals(0, MeruEngine.cardPage(listOf("h:1"), morning = false, recent = true, last = 1, opensOnTasks = true))
        // The morning card is the habits.
        assertEquals(0, MeruEngine.cardPage(emptyList(), morning = true, recent = true, last = 1, opensOnTasks = true))
        // Back within a minute: the page you left.
        assertEquals(1, MeruEngine.cardPage(emptyList(), morning = false, recent = true, last = 1, opensOnTasks = false))
        assertEquals(0, MeruEngine.cardPage(emptyList(), morning = false, recent = true, last = 0, opensOnTasks = true))
        // Otherwise the setting.
        assertEquals(1, MeruEngine.cardPage(emptyList(), morning = false, recent = false, last = 0, opensOnTasks = true))
        assertEquals(0, MeruEngine.cardPage(emptyList(), morning = false, recent = false, last = 1, opensOnTasks = false))
    }
}
