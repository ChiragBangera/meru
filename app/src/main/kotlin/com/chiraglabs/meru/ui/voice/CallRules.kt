package com.chiraglabs.meru.ui.voice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import com.chiraglabs.meru.live.Voice
import com.chiraglabs.meru.ui.navigation.AppTabs

/** What the call button does next: call, or hang up. */
enum class CallFace { CALL, END }

fun callFace(on: Boolean, paused: Boolean) = if (on && !paused) CallFace.END else CallFace.CALL

/** Whether this page has the bottom mic. Scrolling isn't part of it, so the card's red button never flickers. */
fun micPlace(route: String?, selecting: Boolean, typing: Boolean, dragging: Boolean) =
    route in AppTabs.routes && !(selecting && route == "tasks") && !typing && !dragging

/** A resting mic makes way for a list going down. The red button stays, and so does one that is held or being looked for by touch. */
fun micShown(place: Boolean, scrolling: Boolean, face: CallFace, held: Boolean, touchExploring: Boolean) =
    held || place && (face == CallFace.END || touchExploring || !scrolling)

/** The button at the end of the card's top row. */
enum class CardCorner { HANG_UP, NOTHING, CLOSE }

fun cardCorner(on: Boolean, paused: Boolean, place: Boolean) = when {
    callFace(on, paused) == CallFace.CALL -> CardCorner.CLOSE
    place -> CardCorner.NOTHING
    else -> CardCorner.HANG_UP
}

/** The wave is you, the ring is Meru. [saved]: the ring has the tick until the next thing said. [muted]: nothing is heard, whoever's turn it is. */
fun showsWave(state: Voice.State, typing: Boolean, saved: Boolean, muted: Boolean = false) =
    !typing && !saved && !muted && (state == Voice.State.Listening || state == Voice.State.Asking)

/** What the card says while the microphone is off. */
fun silentLine(state: Voice.State, holding: Boolean, muted: Boolean = state == Voice.State.Muted): String? = when {
    state == Voice.State.Paused -> "Tap to go on"
    // Meru is busy, or speaking: not the moment for it.
    muted && state in listOf(Voice.State.Muted, Voice.State.Asking, Voice.State.Saved) -> if (holding) "Hold the ring to talk, or tap it" else "Tap the ring to talk"
    else -> null
}

/** Watches the pages scroll: [away] while a list moves down, until it stops or goes up. */
class ScrollAway : NestedScrollConnection {
    var away by mutableStateOf(false)
        private set
    /** One more for each step down, to notice when they stop. */
    var steps by mutableIntStateOf(0)
        private set

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y < -1f) { away = true; steps++ } else if (consumed.y > 1f) away = false
        return Offset.Zero
    }

    fun stopped() { away = false }
}
