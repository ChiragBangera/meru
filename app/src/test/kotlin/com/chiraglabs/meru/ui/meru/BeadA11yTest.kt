package com.chiraglabs.meru.ui.meru

import com.chiraglabs.meru.meru.BeadEdge
import com.chiraglabs.meru.meru.BeadFrame
import com.chiraglabs.meru.meru.BeadLight
import com.chiraglabs.meru.meru.BeadPill
import com.chiraglabs.meru.meru.BeadPose
import com.chiraglabs.meru.meru.BeadSky
import com.chiraglabs.meru.meru.MeruAction
import com.chiraglabs.meru.meru.MeruButton
import com.chiraglabs.meru.meru.PillKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Slice 4: every gesture on the Bead board has a TalkBack action, and a tap does what the board says. */
class BeadA11yTest {

    private val dusk = BeadFrame(BeadSky.DUSK, BeadLight.CORE, BeadPose.TUCKED)
    private val start = MeruButton("Start", MeruAction.START, "h:1", say = "Start Meditate")
    private val bloom = BeadFrame(
        BeadSky.SUNRISE, BeadLight.NOW, BeadPose.OUT, lotus = true,
        pill = BeadPill(PillKind.NOW, "Meditate", "20 min · until 07:10", start, keys = listOf("h:1")),
        hold = MeruButton("+1 Water", MeruAction.PLUS, "h:5", 1, say = "Add 1 glass to Water"),
    )

    private fun labels(a: BeadA11yActions) = listOf(a.click.label) + listOfNotNull(a.longClick?.label) + a.more.map { it.label }

    @Test
    fun bloomOffersEveryGesture() {
        val a = beadA11y(bloom, BeadEdge.RIGHT)
        assertEquals(
            listOf("Open today", "Add 1 glass to Water", "Start Meditate", "Later", "Move to the left edge", "Tuck for 1 hour", "Tuck till tomorrow"),
            labels(a),
        )
        assertEquals(BeadCommand.Open(listOf("h:1")), a.click.command)
        assertEquals(BeadCommand.Later(listOf("h:1")), a.more.first { it.label == "Later" }.command)
        assertEquals(BeadCommand.Move(BeadEdge.RIGHT), beadA11y(bloom, BeadEdge.LEFT).more.first { it.label.startsWith("Move") }.command)
    }

    @Test
    fun restingBeadHasNoLaterAndNoHold() {
        val a = beadA11y(dusk, BeadEdge.RIGHT)
        assertNull(a.longClick)
        assertFalse(labels(a).contains("Later"))
        assertFalse(pushable(dusk))
        assertTrue(pushable(bloom))
    }

    @Test
    fun paceBloomSaysItsPlusOnce() {
        val plus = MeruButton("+1", MeruAction.PLUS, "h:5", 1, say = "Add 1 to Water")
        val pace = BeadFrame(BeadSky.SUNRISE, BeadLight.NOW, BeadPose.OUT, pill = BeadPill(PillKind.PACE, "Water · 2 behind", "3 of 8", plus, keys = listOf("h:5")), hold = plus)
        assertEquals(1, labels(beadA11y(pace, BeadEdge.RIGHT)).count { it == "Add 1 to Water" })
    }

    @Test
    fun crescentWakesOnlyATuckYouChose() {
        val tucked = BeadFrame(BeadSky.NIGHT, BeadLight.STAR, BeadPose.NIGHT, tuckedByYou = true)
        assertTrue(tapWakes(tucked))
        assertEquals(BeadCommand.Wake, beadA11y(tucked, BeadEdge.RIGHT).click.command)
        assertEquals("Wake the bead", beadA11y(tucked, BeadEdge.RIGHT).click.label)

        val quiet = tucked.copy(tuckedByYou = false)
        assertFalse(tapWakes(quiet))
        assertEquals("Open today", beadA11y(quiet, BeadEdge.RIGHT).click.label)
    }

    @Test
    fun goldAndAllKeptAreNotPills() {
        val gold = BeadFrame(BeadSky.GOLD, BeadLight.CHECK, BeadPose.OUT, pill = BeadPill(PillKind.KEPT, "Kept on plan", keys = listOf("h:1")))
        assertFalse(pillShows(gold))
        assertFalse(pushable(gold))
        assertTrue(pillShows(bloom))
        assertEquals("the go button sits 37 in", 37f, beadInset(bloom))
        assertEquals(30f, beadInset(gold))
        assertEquals(2f, beadInset(dusk))
        assertEquals(-2f, beadInset(nightOf(dusk)))
    }
}
