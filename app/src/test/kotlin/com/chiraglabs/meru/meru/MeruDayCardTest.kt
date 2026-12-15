package com.chiraglabs.meru.meru

import com.chiraglabs.meru.meru.MeruFixtures.at
import com.chiraglabs.meru.meru.MeruFixtures.hm
import com.chiraglabs.meru.meru.MeruFixtures.inputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The day card over other apps (0.3 slice 5): the Day04Card, CardJournal, CardEarly and DayCard03 boards on the sample Tuesday. */
class MeruDayCardTest {

    private val day = MeruMemory(day = MeruFixtures.TODAY, morningDone = true)

    private fun card(minute: Int, items: List<MeruItem> = MeruFixtures.tuesday, memory: MeruMemory = day, overdue: List<OverdueTask> = emptyList(), lead: List<String> = emptyList(), runningKey: String? = null) =
        MeruEngine.dayCard(inputs(minute, items, overdue = overdue, runningKey = runningKey, bead = true).copy(weekday = "Tue", runningMinutes = 12), memory, lead)

    private fun Map<String, MeruItem>.keep(vararg keys: String) = values.map { if (it.key in keys) it.copy(done = true, amount = it.target) else it }

    @Test
    fun theWholeDayAt631() {
        val c = card(hm(6, 31), overdue = listOf(MeruFixtures.receipts))
        assertEquals("9 left today", c.title)
        assertEquals("the board's 24-hour clock has no leading zero", "TUE 6:31 · 0 KEPT", c.stamp)
        val now = c.now!!
        assertEquals("inside dawn's 15 min, Meditate is now", "NOW · AFTER COFFEE", now.label)
        assertEquals("Meditate", now.title)
        assertEquals("20 min · on plan until 7:10", now.sub)
        assertEquals(listOf("Start 20 min", "Done", "Later"), now.buttons.map { it.label })
        assertEquals(listOf("An hour later", "Not today"), now.links.map { it.label })
        assertEquals(MeruEngine.HOUR_LATER_MINUTES, now.links[0].amount)
        assertEquals(ThenLine("h:2", "Journal", ", 3 steps, after meditating"), now.then)

        assertEquals(listOf("Fri" to "Submit expense receipts"), c.overdue.map { it.time to it.name })
        assertEquals(listOf("Done", "Today, 18:30", "Tomorrow"), c.overdue.single().choices.map { it.label })

        assertEquals(
            "Day04Card's order: the chain's next link, then the day; Water at its first dose",
            listOf("then" to "Journal", "8:00" to "Stretch", "8–20" to "Water", "9:30" to "Deep work", "13:20" to "Read", "18:00" to "Pay rent", "19:30" to "Call mom", "22:00" to "Digital sunset"),
            c.later.map { it.time to it.name },
        )
        val water = c.later.first { it.name == "Water" }
        assertEquals("0 of 8, paced", water.sub)
        assertNull("a count shows its ring, not a circle", water.tick)
        assertEquals(0f, water.progress)
        assertEquals("+1", water.plus!!.label)
        assertEquals(listOf("−1", "+1", "Not today"), water.choices.map { it.label })

        val stretch = c.later.first { it.name == "Stretch" }
        assertEquals("Mark Stretch done, early", stretch.tickSay)
        assertEquals(listOf("Start", "Done now", "An hour later", "Not today"), stretch.choices.map { it.label })
        assertEquals("Early still counts, and Meru will not bloom for it today.", stretch.note)

        val journal = c.later.first { it.name == "Journal" }
        assertEquals(RowKind.STEPS, journal.kind)
        assertEquals("0 of 3 steps", journal.sub)
        assertEquals(MeruAction.ALL_STEPS, journal.tick!!.action)

        val rent = c.later.first { it.name == "Pay rent" }
        assertEquals(listOf("Done", "Tomorrow", "Open in the app"), rent.choices.map { it.label })
        assertEquals("", c.finishedWords)
        assertEquals("Tuck away for 1 hour", c.tuck.label)
    }

    @Test
    fun malaInTheDaysOrder() {
        val items = MeruFixtures.tuesday.associateBy { it.key }.keep("h:1", "h:2", "h:3", "h:4").map { if (it.key == "h:5") it.copy(amount = 5.0) else it }
        val c = card(hm(13, 5), items)
        assertEquals("5 left today", c.title)
        assertEquals("TUE 13:05 · 4 KEPT", c.stamp)
        assertEquals(
            listOf(DotState.KEPT, DotState.KEPT, DotState.KEPT, DotState.OPEN, DotState.KEPT, DotState.NOW, DotState.OPEN, DotState.OPEN, DotState.OPEN),
            c.mala.map { it.state },
        )
        assertEquals(listOf("h:1", "h:2", "h:3", "h:5", "h:4", "h:6", "t:1", "t:2", "h:7"), c.mala.map { it.key })
        assertTrue("tasks are squares", c.mala.filter { it.key.startsWith("t:") }.all { it.task })
        assertEquals("NOW · AFTER LUNCH", c.now!!.label)
        assertEquals("Read", c.now!!.title)
        assertEquals("4 kept · Meditate, Journal, Stretch +1", c.finishedWords)
        assertEquals(listOf("Undo"), c.finished.first().choices.map { it.label })
        assertEquals("5 of 8, on pace", c.later.first { it.name == "Water" }.sub)
        assertEquals(.625f, c.later.first { it.name == "Water" }.progress)
    }

    @Test
    fun journalOpensInsideTheCard() {
        val items = MeruFixtures.tuesday.map {
            when (it.key) {
                "h:1" -> it.copy(done = true, amount = it.target)
                "h:2" -> it.copy(steps = listOf(MeruStep("Three things I am grateful for", true), MeruStep("Today's top priority", false), MeruStep("One worry, written down", false)))
                else -> it
            }
        }
        val now = card(hm(6, 53), items).now!!
        assertEquals("NOW · AFTER MEDITATING", now.label)
        assertEquals("Journal", now.title)
        assertEquals("1 of 3 steps", now.sub)
        assertEquals(listOf("All done", "Later"), now.buttons.map { it.label })
        assertEquals(listOf("Not today"), now.links.map { it.label })
        assertEquals(3, now.steps.size)
    }

    @Test
    fun bundleOpensWithBothOnTop() {
        // Day 07: the second is an "Also now" line on the hero's glass, not a row below it.
        val c = card(hm(7, 58), lead = listOf("h:3", "h:5"))
        assertEquals("Stretch", c.now!!.title)
        assertEquals("NOW", c.now!!.label)
        val also = c.now!!.also!!
        assertEquals("Water", also.name)
        assertEquals("0 of 8 · first by 9:00", also.sub)
        assertEquals(MeruAction.PLUS, also.button.action)
        assertEquals("+1", also.button.label)
        assertTrue("Water isn't repeated under Later today", c.later.none { it.name == "Water" })
        assertEquals(listOf("Deep work", "Read", "Pay rent", "Call mom", "Digital sunset"), c.later.map { it.name }.filter { it != "Journal" && it != "Meditate" })
        val dots = c.mala.associate { it.key to it.state }
        assertEquals("both have saffron now dots", DotState.NOW, dots["h:3"])
        assertEquals(DotState.NOW, dots["h:5"])
    }

    @Test
    fun twoDueTogetherWithoutABundle() {
        // A paced count that peeked with the lead shares the card (TWO_AT_ONCE) even with no keys asked.
        val mem = day.copy(lastReason = BloomReason.DUE, lastBloomAt = at(hm(8)), lastKeys = listOf("h:3", "h:5"))
        val c = card(hm(8, 2), memory = mem)
        assertEquals("Stretch", c.now!!.title)
        assertEquals("Water", c.now!!.also?.name)
        assertTrue(c.later.none { it.name == "Water" })
    }

    @Test
    fun theRunOnPlanNotStrength() {
        val i = inputs(hm(6, 31), bead = true).copy(weekday = "Tue", run = mapOf("h:1" to 12))
        assertEquals("20 min · on plan until 7:10 · 12-day run", MeruEngine.dayCard(i, day, emptyList()).now!!.sub)
        val one = inputs(hm(6, 31), bead = true).copy(run = mapOf("h:1" to 1))
        assertEquals("one day isn't a run yet", "20 min · on plan until 7:10", MeruEngine.dayCard(one, day, emptyList()).now!!.sub)
    }

    @Test
    fun onPlanRunCountsDecidedDaysInARow() {
        val d = 24 * 60 * MeruFixtures.MIN
        val t = MeruFixtures.TODAY
        fun score(back: Int, state: com.chiraglabs.meru.data.DayState, onPlan: Boolean) = com.chiraglabs.meru.data.DayScore(t - back * d, state, onPlan)
        val k = com.chiraglabs.meru.data.DayState.KEPT
        val days = listOf(
            score(5, k, true), score(4, com.chiraglabs.meru.data.DayState.MISSED, false), score(3, k, true),
            score(2, com.chiraglabs.meru.data.DayState.SKIPPED, false), score(1, k, true), score(0, com.chiraglabs.meru.data.DayState.OPEN, false),
        )
        assertEquals("a rest day doesn't break it, an open today doesn't count yet", 2, onPlanRun(days, t))
        assertEquals("kept on plan today adds one", 3, onPlanRun(days.dropLast(1) + score(0, k, true), t))
        assertEquals("kept late yesterday ends it", 0, onPlanRun(days.dropLast(2) + score(1, k, false), t))
    }

    @Test
    fun twelveHourPhones() {
        val i = inputs(hm(13, 5), is24 = false, bead = true).copy(weekday = "Tue")
        val c = MeruEngine.dayCard(i, day, emptyList())
        assertTrue(c.stamp, c.stamp.startsWith("TUE 1:05 pm"))
        assertTrue("rows use the header's clock", c.later.any { it.time == "6 pm" && it.name == "Pay rent" })
        assertTrue(!c.is24)
        val morning = MeruEngine.dayCard(inputs(hm(6, 31), MeruFixtures.tuesday, is24 = false, bead = true), day, emptyList())
        assertEquals("a paced count's hours read 12 h too", "8am–8pm", morning.later.first { it.name == "Water" }.time)
    }

    @Test
    fun paceHoursReadTheClock() {
        assertEquals("8–20", paceHours(hm(8), hm(20), is24 = true))
        assertEquals("8am–8pm", paceHours(hm(8), hm(20), is24 = false))
        assertEquals("12am–12pm", paceHours(hm(0, 30), hm(12), is24 = false))
    }

    @Test
    fun quietedRowSaysSo() {
        // Day 14: waved off twice, Meru went quiet for Stretch; its row says so.
        val c = card(hm(9), memory = day.copy(laterCount = mapOf("h:3" to 2)))
        val stretch = (c.later + c.stillCounts).first { it.name == "Stretch" }
        assertEquals("quiet after 8:40, waved off twice", stretch.sub)
    }

    @Test
    fun runningTimerAndFinished() {
        val c = card(hm(9, 40), runningKey = "h:4", memory = day.copy(notToday = setOf("h:3")))
        val run = c.later.first()
        assertEquals(RowKind.RUNNING, run.kind)
        assertEquals("now", run.time)
        assertEquals("12 min left", run.sub)
        assertEquals(listOf("Pause", "Finish and log", "Stop, don't log"), run.choices.map { it.label })
        assertTrue("not leading the card while it runs", c.now!!.key != "h:4")
        assertEquals("1 not today · Stretch", c.finishedWords)
        assertEquals("not today", c.finished.single().sub)
        assertEquals(MeruAction.UNDO_ITEM, c.finished.single().choices.single().action)
    }

    @Test
    fun tuckedAndAllKept() {
        val tucked = card(hm(10), memory = MeruEngine.tuck(day, at(hm(9, 50))))
        assertEquals("Wake now", tucked.tuck.label)
        val all = card(hm(20), MeruFixtures.tuesday.map { it.copy(done = true, amount = it.target) })
        assertEquals("All 9 kept", all.title)
        assertNull(all.now)
        assertTrue(all.later.isEmpty())
    }

    @Test
    fun anHourLater() {
        val m = MeruEngine.later(day, "h:6", at(hm(13, 30)), MeruEngine.HOUR_LATER_MINUTES)
        assertEquals(at(hm(14, 30)), m.later["h:6"])
    }

    @Test
    fun closingTheDayAt2150() {
        // Day 13: everything kept but Call mom and Digital sunset; the evening bloom has been.
        val kept = MeruFixtures.tuesday.associateBy { it.key }.keep("h:1", "h:2", "h:3", "h:4", "h:5", "h:6", "t:1")
        val c = card(hm(21, 50), items = kept, memory = day.copy(eveningDone = true))
        assertTrue(c.evening)
        assertEquals("2 left today", c.title)
        val now = c.now!!
        assertEquals("NEXT · 22:00, IN 10 MIN", now.label)
        assertEquals("Digital sunset", now.title)
        assertEquals("its own words, until when, and night (the window runs past Bedtime)", "Before bedtime, until 22:40 · the bead turns to night", now.sub)
        assertTrue("Day 13: no chevron, but Finished today stays", c.finished.isNotEmpty())
        assertEquals(listOf("Start now", "Not today"), now.buttons.map { it.label })
        assertTrue("no links row in the evening", now.links.isEmpty())
        val mom = c.later.single()
        assertEquals("Call mom", mom.name)
        assertEquals("still open after its time", "since 19:30", mom.sub)
        val tm = c.tomorrow!!
        assertEquals("Wednesday starts with ", tm.before)
        assertEquals("Meditate", tm.bold)
        assertEquals(" after coffee, 6:30. 8 planned.", tm.after)
        assertEquals("Quiet until morning", c.tuck.label)
        assertEquals(MeruAction.TUCK_TOMORROW, c.tuck.action)

        val afternoon = card(hm(15))
        assertTrue("not before the evening", !afternoon.evening && afternoon.tomorrow == null)
        assertEquals("Tuck away for 1 hour", afternoon.tuck.label)
    }

    @Test
    fun theMorningSummaryAt616() {
        // Day 01: the morning bloom at Waking up opens the card; last night's question leads.
        val mem = day.copy(lastReason = BloomReason.MORNING, lastBloomAt = at(hm(6, 16)), lastBudgetedAt = at(hm(6, 16)))
        val i = inputs(hm(6, 16), MeruFixtures.tuesday, overdue = listOf(MeruFixtures.receipts), checkIns = listOf(CheckIn("ci:7", "Digital sunset", hm(22), hm(30))), bead = true)
            .copy(weekday = "Tue", yesterday = "Monday")
        val c = MeruEngine.dayCard(i, mem, emptyList())
        assertTrue(c.morning)
        assertEquals("Good morning", c.title)
        assertEquals("TUE 6:16 · 9 TODAY", c.stamp)
        val q = c.now!!
        assertEquals("LAST NIGHT · ONE TAP", q.label)
        assertEquals("Did you keep digital sunset?", q.title)
        assertEquals("22:00 to 6:00 · logged for Monday", q.sub)
        assertEquals(listOf("Yes, kept it", "No"), q.buttons.map { it.label })
        assertEquals(MeruAction.CHECKIN_YES, q.buttons[0].action)
        assertEquals("Next", q.then!!.lead)
        assertEquals("Meditate", q.then!!.name)
        assertEquals(", 6:30 after coffee", q.then!!.words)
        assertEquals("Next Meditate is still listed under Later today", "Meditate", c.later.first().name)
        assertEquals("6:30", c.later.first().time)
        assertEquals("no saffron dot: only the check-in is now", DotState.OPEN, c.mala.first { it.key == "h:1" }.state)
        assertTrue(c.mala.none { it.state == DotState.NOW })
        assertEquals("Done clears the red count on the bead.", c.overdue.single().note)

        val noon = MeruEngine.dayCard(inputs(hm(12, 30), MeruFixtures.tuesday, bead = true), mem, emptyList())
        assertTrue("the day card again after noon", !noon.morning && noon.title != "Good morning")
    }

    @Test
    fun whatComesNextIsNotNow() {
        // Phone, 2 Nov: tapping the bead while nothing was due opened the card on the next
        // habit as "NOW", with the saffron button meant for now only.
        val items = MeruFixtures.tuesday.map {
            when (it.key) {
                "h:1", "h:2", "h:3", "h:4" -> it.copy(done = true, amount = it.target)
                "h:5" -> it.copy(amount = 5.0)
                else -> it
            }
        }
        val state = MeruEngine.decide(inputs(hm(11, 0), items), day).card.state
        assertEquals(CardState.NEXT, state)
        val now = card(hm(11, 0), items).now!!
        assertTrue("the next habit is labelled NEXT: ${now.label}", now.label.startsWith("NEXT"))
    }
}
