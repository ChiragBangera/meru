package com.chiraglabs.meru.meru

import com.chiraglabs.meru.meru.MeruFixtures.at
import com.chiraglabs.meru.meru.MeruFixtures.hm
import com.chiraglabs.meru.meru.MeruFixtures.inputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rules 15 to 23 (Meru 0.3 plan, Bead board): what the bead shows, one test per rule. */
class MeruBeadTest {

    private fun habit(key: String, minute: Int, nudge: Nudge = Nudge.NORMAL, window: Int = 40, kind: MeruKind = MeruKind.TIME, title: String = key) =
        MeruItem(key = key, title = title, kind = kind, nudge = nudge, nudgeAt = minute, windowStart = minute, windowEnd = minute + window, target = 10.0)

    /** Today, with the morning already behind us. */
    private val day = MeruMemory(day = MeruFixtures.TODAY, morningDone = true)

    private fun bead(minute: Int, items: List<MeruItem>, memory: MeruMemory = day, screenOn: Boolean = true, dnd: Boolean = false, kept: KeptMoment? = null, overdue: List<OverdueTask> = emptyList(), now: Long = at(minute), away: Boolean = false) =
        MeruEngine.decide(inputs(minute, items, overdue = overdue, bead = true, screenOn = screenOn, dnd = dnd, kept = kept, now = now, away = away), memory)

    @Test
    fun beadIsOffWithoutPermission() {
        val f = MeruEngine.decide(inputs(hm(6, 40), MeruFixtures.tuesday), day)
        assertNull("no bead: 0.2's card and peek exactly", f.bead)
        assertNotNull(f.peek)
    }

    @Test
    fun dawnFifteenBefore() {
        val deep = MeruFixtures.deepWork
        assertEquals(BeadSky.DUSK, bead(hm(9, 14), listOf(deep)).bead!!.sky)
        val dawn = bead(hm(9, 15), listOf(deep)).bead!!
        assertEquals("15 min before 9:30", BeadSky.DAWN, dawn.sky)
        assertEquals(BeadLight.SOON, dawn.light)
        assertEquals(BeadPose.OUT, dawn.pose)
        assertEquals("its bead glows in the tail", "h:4", dawn.glowKey)
        assertEquals(BeadSky.SUNRISE, bead(hm(9, 30), listOf(deep)).bead!!.sky)

        assertEquals("a wake is armed for dawn", at(hm(9, 15)), bead(hm(9), listOf(deep)).nextWakeAt)
        assertEquals("without the bead, no extra wake", at(hm(9, 30)), MeruEngine.decide(inputs(hm(9), listOf(deep)), day).nextWakeAt)

        // Meditate's window opens at 6:30 but it nudges at 6:40: dawn holds until it's due.
        assertEquals(BeadSky.DAWN, bead(hm(6, 35), listOf(MeruFixtures.meditate)).bead!!.sky)

        val quiet = deep.copy(nudge = Nudge.QUIET)
        assertEquals("Quiet never turns the sky", BeadSky.DUSK, bead(hm(9, 20), listOf(quiet)).bead!!.sky)
    }

    @Test
    fun beadBloomNoPeek() {
        val f = bead(hm(6, 40), listOf(MeruFixtures.meditate))
        assertEquals(BloomReason.DUE, f.bloom!!.reason)
        assertNull("the bead blooms instead of a peek", f.peek)
        val b = f.bead!!
        assertEquals(BeadSky.SUNRISE, b.sky)
        assertTrue(b.lotus)
        val pill = b.pill!!
        assertEquals(PillKind.NOW, pill.kind)
        assertEquals("Meditate", pill.title)
        assertEquals("Day 03: on plan", "20 min · on plan until 7:10", pill.sub)
        assertEquals("tapping the bloom starts it", MeruAction.START, pill.action!!.action)
        assertEquals(MeruEngine.PILL_MS, pill.holdMs)

        val two = bead(hm(8), listOf(MeruFixtures.stretch, MeruFixtures.water)).bead!!.pill!!
        assertEquals(PillKind.BUNDLE, two.kind)
        assertEquals("2 now", two.title)
        assertEquals("Stretch · Water", two.sub)
        assertNull("a bundle opens the card with both on top", two.action)

        val medicine = habit("pill", hm(9), Nudge.FIRM, title = "Medicine")
        val firm = bead(hm(9), listOf(medicine))
        assertNotNull("Firm still peeks", firm.peek)
        assertEquals(PillKind.FIRM, firm.bead!!.pill!!.kind)
        assertNull("and stays out until you act", firm.bead!!.pill!!.holdMs)
        val stillOut = bead(hm(9, 30), listOf(medicine), memory = firm.memory).bead!!
        assertEquals(PillKind.FIRM, stillOut.pill!!.kind)
        assertEquals(BeadPose.OUT, stillOut.pose)
    }

    @Test
    fun bloomWaitsForUnlock() {
        val locked = bead(hm(6, 40), listOf(MeruFixtures.meditate), screenOn = false)
        assertNull("screen off: it waits", locked.bloom)
        assertFalse("and isn't spent", "h:1" in locked.memory.bloomed)
        val unlocked = bead(hm(6, 47), listOf(MeruFixtures.meditate), memory = locked.memory)
        assertEquals("it blooms at the unlock", listOf("h:1"), unlocked.bloom!!.keys)

        val medicine = habit("pill", hm(9), Nudge.FIRM, title = "Medicine")
        val firm = bead(hm(9), listOf(medicine), screenOn = false)
        assertEquals("Firm doesn't wait", BloomKind.FIRM, firm.bloom!!.kind)
        assertNotNull(firm.peek)

        val noBead = MeruEngine.decide(inputs(hm(6, 40), listOf(MeruFixtures.meditate)), day)
        assertNotNull("without the bead, 0.2 peeks on time", noBead.peek)
    }

    @Test
    fun callOrCameraWaits() {
        val parcel = MeruItem(key = "t:3", title = "Pick up parcel", kind = MeruKind.TASK, nudgeAt = hm(18, 10))
        val items = listOf(MeruFixtures.rent, parcel)
        val ringing = bead(hm(17, 58), items, away = true)
        assertTrue("state 14: a dim crescent", ringing.bead!!.shy)
        assertFalse("still", ringing.bead!!.pill != null)

        val rentDue = bead(hm(18), items, memory = ringing.memory, away = true)
        assertNull("in a call nothing blooms", rentDue.bloom)
        assertNull("nor peeks", rentDue.peek)
        assertFalse("and isn't spent", "t:1" in rentDue.memory.bloomed)
        val parcelDue = bead(hm(18, 10), items, memory = rentDue.memory, away = true)
        assertNull(parcelDue.bloom)

        val ended = bead(hm(18, 20), items, memory = parcelDue.memory)
        assertFalse(ended.bead!!.shy)
        assertEquals("one bloom for what came due", listOf("t:1", "t:3"), ended.bloom!!.keys)
        assertNull("and only one", bead(hm(18, 21), items, memory = ended.memory).bloom)

        val out = bead(hm(18), items)
        val call = bead(hm(18), items, memory = out.memory, now = at(hm(18)) + 2_000L, away = true)
        assertNull("a bloom already out folds when the call comes", call.bead!!.pill)

        val medicine = habit("pill", hm(9), Nudge.FIRM, title = "Medicine")
        val firm = bead(hm(9), listOf(medicine), away = true)
        assertEquals("Firm doesn't wait", BloomKind.FIRM, firm.bloom!!.kind)
        assertNotNull("it peeks in the shade", firm.peek)
        assertTrue("the bead stays a crescent", firm.bead!!.shy)
    }

    @Test
    fun morningAtFirstUnlock() {
        val fresh = MeruMemory(day = MeruFixtures.TODAY)
        val asleep = bead(hm(6, 15), MeruFixtures.tuesday, memory = fresh, screenOn = false)
        assertNull("at Waking up the phone is still locked", asleep.bloom)
        val first = bead(hm(6, 16), MeruFixtures.tuesday, memory = asleep.memory)
        assertEquals(BloomReason.MORNING, first.bloom!!.reason)
        assertTrue("the day card opens by itself", first.bead!!.opensCard)
        assertEquals("Meditate's window opens at 6:30: dawn", BeadSky.DAWN, first.bead!!.sky)

        val awake = bead(hm(6, 15), MeruFixtures.tuesday, memory = fresh)
        assertEquals("screen already on: at Waking up", BloomReason.MORNING, awake.bloom!!.reason)
    }

    @Test
    fun chainBloomsAfterGold() {
        val items = listOf(MeruFixtures.meditate.copy(done = true, amount = 20.0), MeruFixtures.journal)
        val kept = KeptMoment("h:1", at(hm(6, 52)))
        val spent = day.copy(lastBudgetedAt = at(hm(6, 40)), bloomed = setOf("h:1"))

        val gold = bead(hm(6, 52), items, memory = spent, kept = kept)
        assertNull("gold first, nothing over it", gold.bloom)
        assertEquals(BeadSky.GOLD, gold.bead!!.sky)
        assertEquals(BeadLight.CHECK, gold.bead!!.light)
        assertEquals("Kept on plan · strength 87", gold.bead!!.pill!!.title)
        assertEquals("it wakes when the gold ends", kept.at + MeruEngine.GOLD_MS, gold.nextWakeAt)

        val chain = bead(hm(6, 52), items, memory = gold.memory, kept = kept, now = kept.at + MeruEngine.GOLD_MS)
        assertEquals(BloomReason.CHAIN, chain.bloom!!.reason)
        assertEquals(listOf("h:2"), chain.bloom!!.keys)
        assertEquals("outside the budget", spent.lastBudgetedAt, chain.memory.lastBudgetedAt)
        val pill = chain.bead!!.pill!!
        assertEquals("Next: Journal", pill.title)
        assertEquals("after meditating", pill.sub)
        assertEquals(listOf("Undo kept"), pill.more.map { it.label })
        assertEquals("h:2", chain.bead!!.glowKey)
        assertEquals("Undo kept stays 10 s", MeruEngine.UNDO_HOLD_MS, pill.holdMs)
        val held = bead(hm(6, 52), items, memory = chain.memory, kept = kept, now = kept.at + MeruEngine.GOLD_MS + 8_000L)
        assertEquals("still out at 8 s, past a plain pill's 6", PillKind.CHAIN, held.bead!!.pill?.kind)

        val again = bead(hm(6, 53), items, memory = chain.memory, kept = kept)
        assertNull("once", again.bloom)

        val noBead = MeruEngine.decide(inputs(hm(6, 53), items, kept = kept), spent)
        assertNull("without the bead the chain stays on the card, as in 0.2", noBead.bloom)
    }

    @Test
    fun overdueIsACount() {
        val owed = listOf(MeruFixtures.receipts, OverdueTask("t:8", "Renew passport", "Mon"))
        var mem = day
        for (minute in hm(7)..hm(21)) {
            val f = bead(minute, emptyList(), memory = mem, overdue = owed)
            mem = f.memory
            assertNull("overdue never blooms on its own", f.bloom)
            assertEquals(2, f.bead!!.owed)
            assertEquals("the red count rests fully out; the window tucks it after 8 s", BeadPose.OUT, f.bead!!.pose)
        }
        assertEquals("plain dusk rests tucked", BeadPose.TUCKED, bead(hm(10), emptyList()).bead!!.pose)
        val closed = bead(hm(22), emptyList())
        val eve = bead(hm(22, 1), emptyList(), memory = closed.memory).bead!!
        assertEquals(BeadSky.EVENING, eve.sky)
        assertNull(eve.pill)
        assertEquals("the evening's moon rests fully out", BeadPose.OUT, eve.pose)
        assertEquals("not at night", 0, bead(hm(23), emptyList(), overdue = owed).bead!!.owed)
    }

    @Test
    fun nightSkyRules() {
        val night = bead(hm(23), MeruFixtures.tuesday).bead!!
        assertEquals(BeadSky.NIGHT, night.sky)
        assertEquals(BeadLight.STAR, night.light)
        assertEquals(BeadPose.NIGHT, night.pose)
        assertTrue("tail folded", night.tail.isEmpty())

        val stretch = listOf(MeruFixtures.stretch)
        val dnd = bead(hm(8), stretch, dnd = true)
        assertNull("Do Not Disturb: no bloom", dnd.bloom)
        assertEquals(BeadSky.NIGHT, dnd.bead!!.sky)

        val tucked = bead(hm(8), stretch, memory = day.copy(tuckedUntil = at(hm(8, 30))))
        assertNull(tucked.bloom)
        assertEquals(BeadSky.NIGHT, tucked.bead!!.sky)

        val medicine = habit("pill", hm(8), Nudge.FIRM, title = "Medicine")
        val firm = bead(hm(8), listOf(medicine), dnd = true)
        assertEquals("only Firm gets through", BloomKind.FIRM, firm.bloom!!.kind)
        assertEquals(BeadSky.SUNRISE, firm.bead!!.sky)

        val lateFirm = bead(hm(23), listOf(habit("pill", hm(23), Nudge.FIRM, title = "Medicine")))
        assertNull("quiet hours hold even Firm, as in 0.2", lateFirm.bloom)
        assertEquals(BeadSky.NIGHT, lateFirm.bead!!.sky)
    }

    @Test
    fun holdPicksMostBehind() {
        val pushups = MeruItem(key = "h:8", title = "Pushups", kind = MeruKind.COUNT, target = 4.0, pace = listOf(hm(8) to 1.0, hm(10) to 1.0, hm(12) to 1.0, hm(14) to 1.0))
        val water = MeruFixtures.water.copy(amount = 3.0)
        val hold = bead(hm(12, 30), listOf(water, pushups)).bead!!.hold!!
        assertEquals("Pushups is 3 behind, Water 0", "h:8", hold.key)
        assertEquals("+1 Pushups", hold.label)
        assertEquals(MeruAction.PLUS, hold.action)

        val tie = bead(hm(12, 30), listOf(water, pushups.copy(amount = 3.0))).bead!!.hold!!
        assertEquals("both on pace: the one whose next dose comes first", "h:5", tie.key)

        val pages = MeruItem(key = "h:9", title = "Read", kind = MeruKind.COUNT, nudgeAt = hm(13, 30), windowStart = hm(13, 20), windowEnd = hm(14), target = 20.0, unit = "pages", step = 5)
        val lead = bead(hm(13, 30), listOf(pages)).bead!!.hold!!
        assertEquals("none paced: the count leading the card", "+5 Read", lead.label)

        assertNull("nothing to count", bead(hm(9, 30), listOf(MeruFixtures.deepWork)).bead!!.hold)
    }

    @Test
    fun allKeptOnce() {
        val done = MeruFixtures.tuesday.map { it.copy(done = true, amount = it.target) }
        val f = bead(hm(20), done)
        assertEquals(BloomReason.ALL_KEPT, f.bloom!!.reason)
        val b = f.bead!!
        assertEquals(BeadSky.GOLD, b.sky)
        assertEquals(BeadLight.SUN, b.light)
        assertEquals("All 9 kept", b.pill!!.title)
        assertTrue("an empty string", b.tail.isEmpty())

        val after = bead(hm(20, 1), done, memory = f.memory)
        assertNull("once a day", after.bloom)
        assertEquals("then it tucks in, nothing left to show", BeadPose.TUCKED, after.bead!!.pose)

        assertNull("without the bead there is no All kept bloom", MeruEngine.decide(inputs(hm(20), done), day).bloom)
    }

    @Test
    fun tailIsWhatIsLeftNextFirst() {
        val items = listOf(MeruFixtures.meditate.copy(done = true), MeruFixtures.journal, MeruFixtures.stretch, MeruFixtures.rent)
        val tail = bead(hm(7, 0), items).bead!!.tail
        assertEquals("kept beads have climbed into Meru; the chain's next link leads", listOf("h:2", "h:3", "t:1"), tail.map { it.key })
        assertTrue(tail.last().task)
    }

    // ── Slice 4: the tuck targets and TalkBack's words ─────────────────

    @Test
    fun tuckTargets() {
        val stretch = listOf(MeruFixtures.stretch)
        val hour = MeruEngine.tuck(day, at(hm(7, 50)))
        val tucked = bead(hm(8), stretch, memory = hour).bead!!
        assertEquals("Tuck for 1 hour: night", BeadSky.NIGHT, tucked.sky)
        assertTrue("a tap on the crescent wakes it", tucked.tuckedByYou)
        assertFalse("an hour later it is back", bead(hm(8, 50), stretch, memory = hour).bead!!.tuckedByYou)

        val i = inputs(hm(14), stretch, bead = true)
        assertEquals("till Waking up tomorrow", MeruFixtures.TODAY + 24 * 60 * MeruFixtures.MIN + hm(6, 15) * MeruFixtures.MIN, MeruEngine.tomorrowMorning(i))
        val tomorrow = MeruEngine.tuckTill(day, MeruEngine.tomorrowMorning(i))
        val evening = bead(hm(21, 50), MeruFixtures.tuesday, memory = tomorrow)
        assertNull("no evening bloom while tucked", evening.bloom)
        assertEquals(BeadSky.NIGHT, evening.bead!!.sky)
        assertTrue(evening.bead!!.tuckedByYou)

        val medicine = habit("pill", hm(15), Nudge.FIRM, title = "Medicine")
        assertEquals("Firm still gets through a tuck, as in 0.2", BloomKind.FIRM, bead(hm(15), listOf(medicine), memory = tomorrow).bloom!!.kind)

        val quiet = bead(hm(23), MeruFixtures.tuesday).bead!!
        assertFalse("quiet hours aren't a tuck you chose: a tap doesn't wake them", quiet.tuckedByYou)
        assertFalse(MeruEngine.wake(tomorrow).tuckedUntil > at(hm(15)))
    }

    @Test
    fun talkBackWords() {
        val pill = bead(hm(6, 40), listOf(MeruFixtures.meditate)).bead!!.pill!!
        assertEquals("Start Meditate", pill.action!!.say)
        assertEquals("the pill's own label stays short", "Start", pill.action!!.label)

        val glasses = MeruFixtures.water.copy(unit = "glasses", amount = 1.0)
        assertEquals("Add 1 glass to Water", bead(hm(12, 30), listOf(glasses)).bead!!.hold!!.say)
        assertEquals("WaterHold: the chip after the hold", "+1 Water · 2 of 8", bead(hm(12, 30), listOf(glasses)).bead!!.holdWords)
        assertEquals("no unit: the habit's name", "Add 1 to Water", bead(hm(12, 30), listOf(MeruFixtures.water)).bead!!.hold!!.say)

        val rent = bead(hm(18), listOf(MeruFixtures.rent)).bead!!.pill!!
        assertEquals("Mark Pay rent done", rent.action!!.say)
    }

    // ── Slice 6: a bloom stays out for its time ────────────────────────

    @Test
    fun pillHoldsSixSecondsThenFolds() {
        val med = MeruFixtures.meditate
        val first = bead(hm(6, 40), listOf(med))
        assertEquals(BloomReason.DUE, first.bloom!!.reason)
        val t0 = at(hm(6, 40))
        val later = bead(hm(6, 40), listOf(med), memory = first.memory, now = t0 + 3_000L)
        assertNull("nothing new blooms", later.bloom)
        val held = later.bead!!
        assertEquals("the pill is still out 3 s in", first.bead!!.pill, held.pill)
        assertEquals(BeadSky.SUNRISE, held.sky)
        assertTrue("the lotus stays open with it", held.lotus)
        assertNull("folded at 6 s", bead(hm(6, 40), listOf(med), memory = first.memory, now = t0 + MeruEngine.PILL_MS).bead!!.pill)
        assertNull("no peek while it holds", later.peek)
    }

    @Test
    fun pillFoldsAtOnceWhenYouAct() {
        val med = MeruFixtures.meditate
        val first = bead(hm(6, 40), listOf(med))
        val t = at(hm(6, 40)) + 2_000L
        assertNull("kept (with more still to do, so not All kept)", bead(hm(6, 40), listOf(med.copy(done = true), MeruFixtures.deepWork), memory = first.memory, now = t).bead!!.pill)
        val later = first.memory.copy(later = mapOf(med.key to at(hm(6, 55))))
        assertNull("pushed into the edge for Later", bead(hm(6, 40), listOf(med), memory = later, now = t).bead!!.pill)
        assertNull("Not today", bead(hm(6, 40), listOf(med), memory = first.memory.copy(notToday = setOf(med.key)), now = t).bead!!.pill)
        assertNull("its timer started", MeruEngine.decide(inputs(hm(6, 40), listOf(med), bead = true, runningKey = med.key, now = t), first.memory).bead!!.pill)
        assertNull("you opened the card from it", bead(hm(6, 40), listOf(med), memory = MeruEngine.seen(first.memory, t), now = t + 1_000L).bead!!.pill)
        assertNull("the screen went off: no pill to come back to", bead(hm(6, 40), listOf(med), memory = first.memory.copy(tuckedUntil = t + 60_000L), now = t).bead!!.pill)
    }

    @Test
    fun bundleHoldsWhileOneIsOpen() {
        val items = listOf(MeruFixtures.stretch.copy(nudgeAt = hm(8), windowStart = hm(8)), MeruFixtures.water)
        val first = bead(hm(8), items)
        val pill = first.bead!!.pill!!
        assertEquals(PillKind.BUNDLE, pill.kind)
        val oneKept = listOf(items[0].copy(done = true), items[1])
        val held = bead(hm(8), oneKept, memory = first.memory, now = at(hm(8)) + 2_000L).bead!!.pill
        assertNotNull("one of the two still open: the pill stays, now for that one", held)
    }

    @Test
    fun timesUpStaysUntilYouLook() {
        val items = listOf(MeruFixtures.meditate.copy(done = true, amount = 20.0), MeruFixtures.journal)
        val tu = TimesUp("h:1", "Meditate", 20, at(hm(6, 52)))
        val first = MeruEngine.decide(inputs(hm(6, 52), items, timesUp = tu, bead = true), day)
        assertEquals(PillKind.TIMES_UP, first.bead!!.pill!!.kind)
        val tenLater = MeruEngine.decide(inputs(hm(7, 2), items, timesUp = tu, bead = true), first.memory)
        assertEquals("ten minutes on, still gold and open", PillKind.TIMES_UP, tenLater.bead!!.pill?.kind)
        val seen = MeruEngine.seen(first.memory, at(hm(7, 3)))
        assertNull("looked at: folded", MeruEngine.decide(inputs(hm(7, 4), items, timesUp = tu, bead = true), seen).bead!!.pill)
    }

    @Test
    fun taskPillRepeatsInLowerCase() {
        val pill = bead(hm(18), listOf(MeruFixtures.rent)).bead!!.pill!!
        assertEquals("Pay rent · due now", pill.title)
        assertEquals("Beads board, Task due", "monthly on the 6th", pill.sub)
    }
}
