package com.chiraglabs.meru.ui.voice

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.live.Voice
import com.chiraglabs.meru.ui.components.BottomButtons
import com.chiraglabs.meru.ui.navigation.AppTabs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallButtonTest {
    private fun place(route: String?, selecting: Boolean = false, typing: Boolean = false, dragging: Boolean = false) =
        micPlace(route, selecting, typing, dragging)

    private fun shown(place: Boolean = true, scrolling: Boolean = false, face: CallFace = CallFace.CALL, held: Boolean = false, touchExploring: Boolean = false) =
        micShown(place, scrolling, face, held, touchExploring)

    @Test fun `the mic is on all five tabs and nowhere else`() {
        assertEquals(5, AppTabs.routes.count { place(it) })
        for (route in listOf(null, "settings", "settings/voice", "dayLog", "logReports/{day}", "timer/{habitId}")) assertFalse("$route", place(route))
    }

    @Test fun `a habit's page keeps the mic in its header`() {
        assertFalse(place("habitHistory/{id}"))
        assertEquals(CardCorner.HANG_UP, cardCorner(on = true, paused = false, place = false))
    }

    @Test fun `selecting tasks hides it and gives the card the red button`() {
        val place = place("tasks", selecting = true)
        assertFalse(shown(place, face = CallFace.END))
        assertEquals(CardCorner.HANG_UP, cardCorner(on = true, paused = false, place = place))
    }

    @Test fun `selecting that has not reset yet doesn't hide it on the next tab`() = assertTrue(place("habits", selecting = true))

    @Test fun `typing hides it and gives the card the red button`() {
        val place = place("today", typing = true)
        assertFalse(shown(place, face = CallFace.END))
        assertEquals(CardCorner.HANG_UP, cardCorner(on = true, paused = false, place = place))
    }

    @Test fun `moving a block in Calendar hides it`() = assertFalse(place("calendar", dragging = true))

    @Test fun `scrolling hides the mic but never the red button`() {
        assertFalse(shown(scrolling = true))
        assertTrue(shown(scrolling = true, face = CallFace.END))
    }

    @Test fun `scrolling never moves the red button into the card`() =
        assertEquals(CardCorner.NOTHING, cardCorner(on = true, paused = false, place = place("tasks")))

    @Test fun `it stays while it is held`() = assertTrue(shown(place = false, scrolling = true, held = true))

    @Test fun `it stays while TalkBack explores`() = assertTrue(shown(scrolling = true, touchExploring = true))

    @Test fun `a call shows the red button and a paused call a call button`() {
        assertEquals(CallFace.CALL, callFace(on = false, paused = false))
        assertEquals(CallFace.END, callFace(on = true, paused = false))
        assertEquals(CallFace.CALL, callFace(on = false, paused = true))
        assertEquals(CallFace.CALL, callFace(on = true, paused = true))
    }

    @Test fun `a paused or ended card can be closed`() {
        for (place in listOf(true, false)) {
            assertEquals(CardCorner.CLOSE, cardCorner(on = false, paused = true, place = place))
            assertEquals(CardCorner.CLOSE, cardCorner(on = false, paused = false, place = place))
        }
    }

    @Test fun `the last row clears both buttons`() {
        assertEquals(84.dp, BottomButtons.MicBottom)
        assertEquals(152.dp, BottomButtons.Clear)
    }

    private fun ScrollAway.move(dy: Float, dx: Float = 0f) = onPostScroll(Offset(dx, dy), Offset.Zero, NestedScrollSource.UserInput)

    @Test fun `going down a list hides it and going up brings it back`() {
        val scroll = ScrollAway()
        scroll.move(-20f)
        assertTrue(scroll.away)
        scroll.move(20f)
        assertFalse(scroll.away)
    }

    @Test fun `it comes back when the list stops`() {
        val scroll = ScrollAway()
        scroll.move(-20f)
        scroll.stopped()
        assertFalse(scroll.away)
    }

    @Test fun `a sideways scroll leaves it alone`() {
        val scroll = ScrollAway()
        scroll.move(0f, dx = -40f)
        assertFalse(scroll.away)
    }

    @Test fun `the wave is there on your turn and the ring otherwise`() {
        val waves = Voice.State.entries.filter { showsWave(it, typing = false, saved = false) }
        assertEquals(listOf(Voice.State.Listening, Voice.State.Asking), waves)
        assertFalse("nothing to hear while typing", showsWave(Voice.State.Listening, typing = true, saved = false))
        assertFalse("a question, and the mic is off", showsWave(Voice.State.Asking, typing = false, saved = false, muted = true))
        assertFalse("the tick stays", showsWave(Voice.State.Listening, typing = false, saved = true))
    }

    @Test fun `what a silent card tells you to do`() {
        assertEquals("Tap to go on", silentLine(Voice.State.Paused, holding = false))
        assertEquals("Tap the ring to talk", silentLine(Voice.State.Muted, holding = false))
        assertEquals("Hold the ring to talk, or tap it", silentLine(Voice.State.Muted, holding = true))
        assertEquals("Hold the ring to talk, or tap it", silentLine(Voice.State.Asking, holding = true, muted = true))
        assertEquals("Hold the ring to talk, or tap it", silentLine(Voice.State.Saved, holding = true, muted = true))
        assertEquals(null, silentLine(Voice.State.Asking, holding = true, muted = false))
        assertEquals(null, silentLine(Voice.State.Listening, holding = true))
    }
}
