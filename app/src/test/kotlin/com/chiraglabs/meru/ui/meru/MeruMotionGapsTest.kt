package com.chiraglabs.meru.ui.meru

import com.chiraglabs.meru.meru.BeadFrame
import com.chiraglabs.meru.meru.BeadLight
import com.chiraglabs.meru.meru.BeadPill
import com.chiraglabs.meru.meru.BeadPose
import com.chiraglabs.meru.meru.BeadSky
import com.chiraglabs.meru.meru.PillKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 3 Nov motion pass: arrivals ease out, the stand-in's touches, the pill scene, the tilt's range. */
class MeruMotionGapsTest {

    @Test
    fun arrivalsStartAtFullSpeedAndNeverHesitate() {
        // Ease-out: well past a straight line on the first frames (CssIn starts at zero speed).
        val e = MeruMotion.ArriveEasing
        assertTrue(e.transform(.1f) > .3f)
        assertTrue(e.transform(.1f) > MeruMotion.CssIn.transform(.1f))
        // Never past the end: no bounce.
        for (i in 0..100) assertTrue(e.transform(i / 100f) <= 1.0001f)
        assertEquals(240, MeruMotion.ARRIVE_MS)
        assertEquals(260, MeruMotion.OPEN_MS)
        assertEquals(180, MeruMotion.EXIT_MS)
    }

    @Test
    fun exitsEaseIn() {
        val e = MeruMotion.Exit
        assertTrue(e.transform(.2f) < .2f)
        for (i in 0..100) assertTrue(e.transform(i / 100f) <= 1.0001f)
    }

    @Test
    fun theStandInTakesTouchesOnlyUnderAFinger() {
        assertTrue(standInTakesTouch(shows = true, dragging = true, pushing = false))
        assertTrue(standInTakesTouch(shows = true, dragging = false, pushing = true))
        // Sliding in or out, back after Later, handing back: every tap reaches the app below.
        assertFalse(standInTakesTouch(shows = true, dragging = false, pushing = false))
        assertFalse(standInTakesTouch(shows = false, dragging = true, pushing = true))
    }

    private val pill = BeadPill(PillKind.NOW, "Meditate", keys = listOf("h:1"))
    private val bloom = BeadFrame(BeadSky.SUNRISE, BeadLight.NOW, BeadPose.OUT, lotus = true, pill = pill)

    @Test
    fun thePillSceneHasNoBeadPart() {
        assertTrue(drawsPillScene(bloom, BeadMoment.BLOOM))
        assertTrue(drawsPillScene(bloom, BeadMoment.PILL))
        assertTrue(drawsPillScene(bloom, BeadMoment.FOLD))
        assertFalse(drawsPillScene(bloom, BeadMoment.HELD))
        assertFalse(drawsPillScene(bloom.copy(pill = null), BeadMoment.PILL))
        assertFalse(drawsPillScene(bloom.copy(pill = BeadPill(PillKind.KEPT, "Kept", keys = listOf("h:1"))), BeadMoment.PILL))
        assertFalse(drawsPillScene(bloom.copy(shy = true), BeadMoment.PILL))
    }
}
