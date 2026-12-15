package com.chiraglabs.meru.meru

import com.chiraglabs.meru.meru.MeruFixtures.MIN
import com.chiraglabs.meru.meru.MeruFixtures.at
import com.chiraglabs.meru.meru.MeruFixtures.hm
import com.chiraglabs.meru.meru.MeruFixtures.inputs
import com.chiraglabs.meru.meru.MeruFixtures.yesterday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One test per rule on the Engine board, plus the gap check's fixes. */
class MeruEngineTest {

    private fun habit(key: String, minute: Int, nudge: Nudge = Nudge.NORMAL, window: Int = 40, kind: MeruKind = MeruKind.TIME, title: String = key) =
        MeruItem(key = key, title = title, kind = kind, nudge = nudge, nudgeAt = minute, windowStart = minute, windowEnd = minute + window, target = 10.0)

    /** Today, with the morning already behind us, so each test sees only its own rule. */
    private val day = MeruMemory(day = MeruFixtures.TODAY, morningDone = true)

    /** Runs the engine at each minute in turn, carrying memory, and returns the blooms by minute. */
    private fun run(items: List<MeruItem>, minutes: IntRange, level: MeruLevel = MeruLevel.BALANCED, memory: MeruMemory = day, mutate: (Int, MeruMemory) -> MeruMemory = { _, m -> m }): Map<Int, MeruBloom> {
        var mem = memory
        val out = LinkedHashMap<Int, MeruBloom>()
        for (minute in minutes) {
            mem = mutate(minute, mem)
            val f = MeruEngine.decide(inputs(minute, items, level), mem)
            mem = f.memory
            f.bloom?.let { out[minute] = it }
        }
        return out
    }

    @Test
    fun budgetSpacesBlooms() {
        val blooms = run(listOf(habit("a", hm(9)), habit("b", hm(9, 16))), hm(9)..hm(9, 40))
        assertEquals("one at 9:00, the next waits for the 20 min budget", listOf(hm(9), hm(9, 20)), blooms.keys.toList())

        val light = run(listOf(habit("a", hm(9)), habit("b", hm(9, 35), window = 60)), hm(9)..hm(10, 10), MeruLevel.LIGHT)
        assertEquals("Light: once an hour", listOf(hm(9), hm(10)), light.keys.toList())

        val f = MeruEngine.decide(inputs(hm(9, 16), listOf(habit("a", hm(9)), habit("b", hm(9, 16)))), yesterday.copy(day = MeruFixtures.TODAY, lastBudgetedAt = at(hm(9)), bloomed = setOf("a")))
        assertEquals("it wakes when the budget frees up", at(hm(9, 20)), f.nextWakeAt)
    }

    @Test
    fun aBloomRememberedInTheFutureIsForgotten() {
        // The phone's clock went back (or a test clock ran ahead): the last bloom reads as 18:10 at 9:00.
        val ahead = at(hm(18, 10))
        val mem = day.copy(lastBloomAt = ahead, lastBudgetedAt = ahead, beadSeenAt = ahead)
        val f = MeruEngine.decide(inputs(hm(9), listOf(habit("a", hm(9)))), mem)
        assertEquals("it doesn't hold today's blooms back", listOf("a"), f.bloom?.keys)
        assertTrue("nothing later than now stays", (f.memory.beadSeenAt) <= at(hm(9)))
    }

    @Test
    fun bundlesCloseItems() {
        val blooms = run(listOf(habit("a", hm(9)), habit("b", hm(9, 10))), hm(9)..hm(9, 30))
        assertEquals(1, blooms.size)
        assertEquals("the earliest leads", listOf("a", "b"), blooms.values.single().keys)

        val light = run(listOf(habit("a", hm(9)), habit("b", hm(9, 25))), hm(9)..hm(9, 40), MeruLevel.LIGHT)
        assertEquals("Light bundles 30 min", listOf("a", "b"), light.values.single().keys)

        val onTrack = run(listOf(habit("a", hm(9)), habit("b", hm(9, 12))), hm(9)..hm(9, 25), MeruLevel.ON_TRACK)
        assertEquals("Keep me on track bundles 10 min", 2, onTrack.size)
    }

    @Test
    fun quietItemsNeverBloom() {
        val quiet = habit("q", hm(9), Nudge.QUIET, title = "Stretch")
        assertTrue(run(listOf(quiet), hm(9)..hm(9, 40)).isEmpty())
        val card = MeruEngine.decide(inputs(hm(9, 5), listOf(quiet)), day).card
        assertEquals("it still changes the card", CardState.NOW, card.state)
        assertEquals("q", card.leadKey)
    }

    @Test
    fun firmIgnoresBudget() {
        val items = listOf(habit("a", hm(9)), habit("pill", hm(9, 5), Nudge.FIRM, title = "Medicine"))
        val blooms = run(items, hm(9)..hm(9, 10))
        assertEquals(listOf(hm(9), hm(9, 5)), blooms.keys.toList())
        assertEquals(BloomKind.FIRM, blooms[hm(9, 5)]!!.kind)

        val first = MeruEngine.decide(inputs(hm(9), items), day)
        assertEquals("armed exactly for the Firm item", at(hm(9, 5)), first.nextWakeAt)
        assertTrue(first.exact)

        val later = MeruEngine.decide(inputs(hm(9, 30), items), day.copy(bloomed = setOf("a", "pill")))
        assertEquals("it leads the card until you act, past its window", CardState.FIRM, later.card.state)
        assertEquals("Medicine · due 9:05", later.card.title)
        assertEquals("Firm · stays first until you act", later.card.body)
    }

    @Test
    fun paceBloomsTwoBehind() {
        val water = MeruFixtures.water
        val blooms = run(listOf(water), hm(7)..hm(10))
        assertEquals("no bloom per dose; one when 2 behind", listOf(hm(9, 43)), blooms.keys.toList())
        assertEquals(BloomReason.PACE, blooms.values.single().reason)

        val card = MeruEngine.decide(inputs(hm(9, 50), listOf(water)), day.copy(paceAlerted = setOf("h:5"))).card
        assertEquals(CardState.BEHIND, card.state)
        assertEquals("Water · 0 of 8", card.title)
        assertEquals("2 behind your pace", card.body)

        val onPace = run(listOf(water.copy(amount = 2.0)), hm(7)..hm(11))
        assertTrue("on pace never peeks", onPace.isEmpty())
    }

    @Test
    fun paceCoversTimeHabits() {
        val focus = MeruItem(key = "h:20", title = "Focus", kind = MeruKind.TIME, target = 60.0, pace = listOf(hm(9) to 20.0, hm(12) to 20.0, hm(15) to 20.0))
        val blooms = run(listOf(focus), hm(8)..hm(13))
        assertEquals(listOf(hm(12)), blooms.keys.toList())
    }

    @Test
    fun stepsStayOnTheCard() {
        val journal = MeruFixtures.journal.copy(after = null, steps = listOf(MeruStep("Today’s top priority", true), MeruStep("Three lines", false), MeruStep("Gratitude", false)))
        val f = MeruEngine.decide(inputs(hm(7, 25), listOf(journal)), day.copy(bloomed = setOf("h:2")))
        assertNull("ticking a step never peeks", f.bloom)
        assertEquals(CardState.STEPS, f.card.state)
        assertEquals("Journal · 2 of 3 steps", f.card.title)
        assertEquals("Next: Three lines", f.card.body)
        assertEquals(listOf("Done", "All done", "Later"), f.card.buttons.map { it.label })
        assertEquals(MeruAction.STEP_DONE, f.card.buttons[0].action)
    }

    @Test
    fun chainLeadsAfterKept() {
        val items = listOf(MeruFixtures.meditate.copy(done = true, amount = 20.0), MeruFixtures.journal)
        val blooms = run(items, hm(6, 50)..hm(7, 50))
        assertTrue("the chain doesn't peek again", blooms.isEmpty())
        val card = MeruEngine.decide(inputs(hm(6, 55), items), day).card
        assertEquals(CardState.NEXT, card.state)
        assertEquals("1 left · next: Journal, after meditating", card.title)

        val kept = MeruEngine.keptCard(inputs(hm(6, 52), items), yesterday, "h:1", onPlan = true)
        assertEquals("Kept on plan · strength 87", kept.title)
        assertEquals("Next: Journal, after meditating", kept.body)
        assertEquals(listOf("Undo kept", "Done"), kept.buttons.map { it.label })
    }

    @Test
    fun morningFoldsIn() {
        val q = listOf(MeruFixtures.lastNightSunset)
        val o = listOf(MeruFixtures.receipts)
        val f = MeruEngine.decide(inputs(hm(6, 15), overdue = o, checkIns = q), yesterday)
        assertEquals(BloomReason.MORNING, f.bloom?.reason)
        assertEquals("question first", "Did you keep digital sunset?", f.peek?.body)
        assertEquals("1 overdue", f.peek?.alert)

        val answered = MeruEngine.decide(inputs(hm(6, 17), overdue = o), f.memory)
        assertNull(answered.bloom)
        assertEquals("then the overdue task", CardState.OVERDUE, answered.card.state)
        assertEquals(listOf("Done", "Today, 18:30", "Tomorrow"), answered.card.buttons.map { it.label })

        val done = MeruEngine.decide(inputs(hm(6, 20)), answered.memory)
        assertEquals("then the day", CardState.NEXT, done.card.state)

        val several = MeruEngine.decide(inputs(hm(6, 15), checkIns = q + CheckIn("h:8", "Floss")), yesterday).peek!!
        assertEquals(listOf("All kept", "Go through"), several.buttons.map { it.label })
        val manyOverdue = MeruEngine.decide(inputs(hm(6, 15), overdue = o + OverdueTask("t:10", "Renew passport", "Mon") + OverdueTask("t:11", "Book dentist", "Tue")), yesterday).peek!!
        assertEquals("3 overdue", manyOverdue.title)
        assertEquals(listOf("All to today", "Open Tasks"), manyOverdue.buttons.map { it.label })
    }

    @Test
    fun overdueNeverBlooms() {
        val o = listOf(MeruFixtures.receipts)
        var mem = yesterday.copy(day = MeruFixtures.TODAY, morningDone = true)
        for (minute in hm(9)..hm(21)) {
            val f = MeruEngine.decide(inputs(minute, emptyList(), overdue = o), mem)
            assertNull(f.bloom)
            mem = f.memory
        }
        val card = MeruEngine.decide(inputs(hm(12), MeruFixtures.tuesday, overdue = o), mem).card
        assertEquals("a red count on the card", "1 overdue", card.alert)
    }

    @Test
    fun taskBloomsOnce() {
        val blooms = run(listOf(MeruFixtures.rent), hm(17, 50)..hm(20))
        assertEquals(listOf(hm(18)), blooms.keys.toList())
        val card = MeruEngine.decide(inputs(hm(18), listOf(MeruFixtures.rent)), day)
        assertEquals("Pay rent · due now", card.peek?.title)
        assertEquals("Monthly on the 6th", card.peek?.body)
        assertEquals(listOf("Done", "Tomorrow"), card.peek?.buttons?.map { it.label })
    }

    @Test
    fun eveningBalancedAndUp() {
        val items = listOf(MeruFixtures.sunset, MeruFixtures.mom.copy(nudgeAt = hm(21)))
        fun evening(level: MeruLevel) = run(items, hm(21, 45)..hm(22, 20), level, yesterday.copy(day = MeruFixtures.TODAY, bloomed = setOf("t:2"))).values.map { it.reason }
        assertEquals(listOf(BloomReason.EVENING), evening(MeruLevel.BALANCED))
        assertEquals(listOf(BloomReason.EVENING), evening(MeruLevel.ON_TRACK))
        assertFalse(BloomReason.EVENING in evening(MeruLevel.LIGHT))
    }

    @Test
    fun eveningTakesOnlyWhatIsComingUp() {
        // A task from earlier still open doesn't ride along with Close the day; sunset at 22:00 does.
        val items = listOf(MeruFixtures.rent, MeruFixtures.sunset)
        val f = MeruEngine.decide(inputs(hm(21, 50), items), day)
        assertEquals(BloomReason.EVENING, f.bloom?.reason)
        assertEquals(listOf("h:7"), f.bloom?.keys)
    }

    @Test
    fun lastCallOnTrackOnly() {
        val dw = MeruFixtures.deepWork
        val onTrack = run(listOf(dw), hm(9, 30)..hm(10, 15), MeruLevel.ON_TRACK)
        assertEquals(listOf(hm(9, 30), hm(10)), onTrack.keys.toList())
        assertEquals(BloomReason.LAST_CALL, onTrack[hm(10)]!!.reason)
        val f = MeruEngine.decide(inputs(hm(10), listOf(dw), MeruLevel.ON_TRACK), day.copy(bloomed = setOf("h:4"), lastBudgetedAt = at(hm(9, 30))))
        assertEquals("Last 10 min · Deep work", f.peek?.title)
        assertEquals("On plan until 10:10", f.peek?.body)
        assertEquals(listOf("Start", "Not today"), f.peek?.buttons?.map { it.label })

        assertEquals(listOf(hm(9, 30)), run(listOf(dw), hm(9, 30)..hm(10, 15)).keys.toList())

        val after = MeruEngine.decide(inputs(hm(10, 11), listOf(dw), MeruLevel.ON_TRACK), f.memory)
        assertTrue("after the window it drops off as missed", after.card.mala!!.single().state == BeadState.MISSED)
    }

    @Test
    fun quietHoursNoPeek() {
        val late = habit("late", hm(23), title = "Read")
        assertTrue(run(listOf(late), hm(22, 30)..hm(23, 59)).isEmpty())
        val f = MeruEngine.decide(inputs(hm(23, 5), listOf(late)), yesterday)
        assertEquals(CardState.NIGHT, f.card.state)
        assertEquals("Wednesday · 8 planned", f.card.body)
        assertNull("no mala at night", f.card.mala)

        val firmAtNight = habit("pill", hm(23), Nudge.FIRM)
        assertTrue("a Firm item due at night waits in the shade", run(listOf(firmAtNight), hm(22, 30)..hm(23, 30)).isEmpty())
    }

    @Test
    fun laterTwiceQuietsToday() {
        val a = habit("a", hm(9), window = 120)
        val blooms = run(listOf(a), hm(9)..hm(11)) { minute, mem ->
            when (minute) {
                hm(9, 2) -> MeruEngine.later(mem, "a", at(minute))
                hm(9, 18) -> MeruEngine.later(mem, "a", at(minute))
                else -> mem
            }
        }
        assertEquals("back once in 15 min, then quiet", listOf(hm(9), hm(9, 17)), blooms.keys.toList())
        assertEquals(BloomReason.LATER, blooms[hm(9, 17)]!!.reason)
    }

    @Test
    fun notTodayStopsBloomsAndCountsAsMissed() {
        val a = habit("a", hm(9), window = 120)
        val mem = MeruEngine.notToday(day, "a")
        assertNull(MeruEngine.decide(inputs(hm(9), listOf(a)), mem).bloom)
        val card = MeruEngine.decide(inputs(hm(9), listOf(a)), mem).card
        assertEquals(BeadState.MISSED, card.mala!!.single().state)
    }

    @Test
    fun sundayLookBack() {
        val lb = LookBack("Your week", "6 of 7 days on plan · Read drifted")
        val sunday = MeruEngine.decide(inputs(hm(18), emptyList(), isSunday = true, lookBack = lb), yesterday.copy(day = MeruFixtures.TODAY, morningDone = true, eveningDone = true))
        assertEquals(BloomReason.LOOK_BACK, sunday.bloom?.reason)
        assertEquals(listOf("Look back"), sunday.peek?.buttons?.map { it.label })
        val monday = MeruEngine.decide(inputs(hm(18), emptyList(), isSunday = false, lookBack = lb), yesterday.copy(day = MeruFixtures.TODAY, morningDone = true))
        assertNull(monday.bloom)
    }

    @Test
    fun tuckStopsPeeksButNotTheCard() {
        val mem = MeruEngine.tuck(MeruMemory(day = MeruFixtures.TODAY, morningDone = true), at(hm(13, 5)))
        val f = MeruEngine.decide(inputs(hm(13, 30)), mem)
        assertNull(f.bloom)
        assertEquals(CardState.TUCKED, f.card.state)
        assertEquals("Tucked until 14:05 · no peeks", f.card.body)
        assertEquals(listOf("Wake now"), f.card.buttons.map { it.label })
        assertEquals("Read · after lunch, until 14:00", f.card.title)

        val woken = MeruEngine.decide(inputs(hm(13, 31)), MeruEngine.wake(f.memory))
        assertNotNull("waking brings back what came due", woken.bloom)
    }

    @Test
    fun timesUpPeeksOutsideTheBudget() {
        val items = listOf(MeruFixtures.meditate.copy(done = true, amount = 20.0), MeruFixtures.journal)
        val tu = TimesUp("h:1", "Meditate", 20, at(hm(6, 52)))
        val mem = MeruMemory(day = MeruFixtures.TODAY, lastBudgetedAt = at(hm(6, 40)), morningDone = true)
        val f = MeruEngine.decide(inputs(hm(6, 52), items, timesUp = tu), mem)
        assertEquals(BloomReason.TIMES_UP, f.bloom?.reason)
        assertEquals("Meditate · 20 min, kept", f.peek?.title)
        assertEquals("Next: Journal, after meditating", f.peek?.body)
        assertEquals(listOf("Done", "Undo"), f.peek?.buttons?.map { it.label })
        assertNull("once", MeruEngine.decide(inputs(hm(6, 53), items, timesUp = tu), f.memory).bloom)
    }

    @Test
    fun turnedOnMidDayDoesNotCatchUp() {
        val f = MeruEngine.decide(inputs(hm(13, 45), overdue = listOf(MeruFixtures.receipts)), MeruMemory())
        assertNull("Read's 13:30 nudge passed before Meru was on", f.bloom)
        assertTrue(f.memory.morningDone)
        assertEquals(CardState.NOW, f.card.state)
    }

    @Test
    fun theShadeCardFromTheShadeBoard() {
        val items = MeruFixtures.tuesday.map {
            when (it.key) {
                "h:1", "h:2", "h:3", "h:4" -> it.copy(done = true, amount = it.target)
                "h:5" -> it.copy(amount = 5.0)
                else -> it
            }
        }
        val f = MeruEngine.decide(inputs(hm(13, 5), items), MeruMemory(day = MeruFixtures.TODAY, morningDone = true))
        assertEquals(CardState.NEXT, f.card.state)
        assertEquals("5 left · next: Read, after lunch", f.card.title)
        assertEquals("4 of 9 kept today · Water 5 of 8, on pace", f.card.body)
        assertEquals(listOf("Start Read", "+1 water", "Tuck 1 h"), f.card.buttons.map { it.label })
        assertEquals(
            "kept first, then open in the day's order, as on the Shade board",
            listOf(BeadState.KEPT, BeadState.KEPT, BeadState.KEPT, BeadState.KEPT, BeadState.OPEN, BeadState.OPEN),
            f.card.mala!!.take(6).map { it.state },
        )
        assertEquals("Water, any time, opens the open beads", 0xFF008C8D.toInt(), f.card.mala!![4].hue)
    }

    @Test
    fun aClockThatWentBackDoesNotBlockTheBudget() {
        val mem = day.copy(lastBudgetedAt = at(hm(21, 50)))
        val f = MeruEngine.decide(inputs(hm(18), listOf(MeruFixtures.rent)), mem)
        assertEquals(BloomReason.DUE, f.bloom?.reason)
    }

    @Test
    fun anOpenWindowIsNextBeforeItsNudge() {
        // Read's window opened at 13:20; its nudge is at 13:30. At 13:25 it's still what's next, not Pay rent.
        val items = listOf(MeruFixtures.read, MeruFixtures.rent)
        val f = MeruEngine.decide(inputs(hm(13, 25), items), day)
        assertEquals("2 left · next: Read, after lunch", f.card.title)
    }

    @Test
    fun allKeptThenNight() {
        val items = MeruFixtures.tuesday.map { it.copy(done = true, amount = it.target) }
        val f = MeruEngine.decide(inputs(hm(20, 12), items), MeruMemory(day = MeruFixtures.TODAY, morningDone = true))
        assertEquals(CardState.ALL_KEPT, f.card.state)
        assertEquals("All 9 kept today", f.card.title)
        assertEquals("Wednesday starts with Meditate after coffee, 6:30", f.card.body)
        assertTrue(f.card.buttons.isEmpty())
    }

    @Test
    fun timesFollowTheTwelveHourPhone() {
        val f = MeruEngine.decide(inputs(hm(13, 30), listOf(MeruFixtures.read), is24 = false), day)
        assertEquals("Read · after lunch, until 2 pm", f.peek?.title)
    }

    @Test
    fun midnightResetsMemory() {
        val mem = MeruMemory(day = MeruFixtures.TODAY - 24 * 60 * MIN, bloomed = setOf("h:6"), notToday = setOf("h:1"), morningDone = true)
        val f = MeruEngine.decide(inputs(hm(0, 1)), mem)
        assertEquals(MeruFixtures.TODAY, f.memory.day)
        assertTrue(f.memory.bloomed.isEmpty())
        assertTrue(f.memory.notToday.isEmpty())
        assertFalse(f.memory.morningDone)
    }
}
