package com.chiraglabs.meru.live

import kotlin.math.pow

/** The widget's pictures. The ring is Meru's, the wave is yours. */
internal enum class WidgetLook(val label: String) {
    /** The blue ring, and no words. */
    Idle(""),
    /** A light runs from the red button through a row of dots. */
    Calling("Calling…"),
    /** Your turn to talk, or talking: one wave, low while you're quiet and tall while you talk. */
    Hearing("Hearing you"),
    /** Your last words stand still, and a light reads through them. */
    Working("Working…"),
    Speaking("Meru is speaking"),
    /** Meru asked something: your wave, and the question. */
    Asking("Your turn"),
    Muted("Mic off"),
    /** The green ring, a tick and what was saved. */
    Saved("Done"),
    /** A still ring. A tap goes on. */
    Paused("Paused"),
    Failed("Stopped");

    val yours get() = this == Calling || this == Hearing || this == Working || this == Asking
}

/** What is going on, read once from the call: everything a [WidgetFace] depends on. */
internal data class Seen(
    val active: Boolean,
    val phase: Phase,
    /** The microphone and the connection are off until the next tap. */
    val paused: Boolean = false,
    /** You have been heard since the tap. */
    val heard: Boolean = false,
    /** What you said never reached Gemini. */
    val lost: Boolean = false,
    /** Connecting for a second time in this call. */
    val again: Boolean = false,
    /** More was said while connecting than Meru can keep. */
    val overflow: Boolean = false,
    /** What Meru is doing, in words. */
    val doing: String? = null,
    /** What Meru said last, when it asked something. */
    val question: String? = null,
    val done: String? = null,
    /** Milliseconds since the last save. */
    val sinceSave: Long = Long.MAX_VALUE,
    val error: String? = null,
    /** The phone is locked: say that something was saved or asked, not what. */
    val locked: Boolean = false,
)

/** One moment of the widget: the picture, its words, and whether the button hangs up. */
internal data class WidgetFace(val look: WidgetLook, val label: String = look.label, val hint: String? = null, val live: Boolean = true,
    /** The hint is the news itself: where there is no room for it and the wave, the wave gives way. */
    val told: Boolean = false,
) {
    companion object {
        /** How long a save is shown before your wave comes back. */
        const val TICK = 2_400L

        fun of(s: Seen): WidgetFace {
            val saved = s.done != null && s.sinceSave < TICK
            fun private(line: String?) = line?.takeUnless { s.locked }?.trimEnd('.')?.ifBlank { null }
            if (!s.active) return when {
                // Also when the connection was lost right after it: saying it again would save it twice.
                saved -> WidgetFace(WidgetLook.Saved, hint = private(s.done), live = false)
                s.error != null && ("network" in s.error) -> WidgetFace(WidgetLook.Failed, "No connection", if (s.lost) "Tap and say it again" else "Tap to try again", live = false)
                s.error != null -> WidgetFace(WidgetLook.Failed, hint = s.error.trimEnd('.'), live = false)
                s.paused -> WidgetFace(WidgetLook.Paused, hint = "Tap to go on", live = false, told = true)
                else -> WidgetFace(WidgetLook.Idle, live = false)
            }
            if (s.error != null) return WidgetFace(WidgetLook.Asking, hint = s.error.trimEnd('.'), told = true)
            if (saved && s.phase != Phase.Asking && s.phase != Phase.Connecting) return WidgetFace(WidgetLook.Saved, hint = private(s.done))
            return when (s.phase) {
                Phase.Connecting -> when {
                    s.overflow -> WidgetFace(WidgetLook.Calling, "One moment…", "Wait, then say the rest again", told = true)
                    s.again -> WidgetFace(WidgetLook.Calling, "Reconnecting…", "You can keep talking")
                    s.heard -> WidgetFace(WidgetLook.Hearing)
                    else -> WidgetFace(WidgetLook.Calling, hint = "You can talk already")
                }
                Phase.Working -> WidgetFace(WidgetLook.Working, s.doing ?: WidgetLook.Working.label)
                Phase.Speaking -> WidgetFace(WidgetLook.Speaking)
                Phase.Asking -> WidgetFace(WidgetLook.Asking, hint = private(s.question?.let(::asked)))
                Phase.Muted -> WidgetFace(WidgetLook.Muted)
                Phase.Listening, Phase.Ready, Phase.Paused, Phase.Done -> WidgetFace(WidgetLook.Hearing)
            }
        }

        /** The question itself, without what was said before it. */
        private fun asked(said: String) = said.trim().split(Regex("""(?<=[.!?？])\s+""")).lastOrNull { it.endsWith('?') || it.endsWith('？') }
    }
}

/** What an action is doing, for the widget. Only what is worth telling apart while you wait. */
internal fun doingOf(action: String): String = when {
    action == "web_search" || action == "read_page" -> "Looking it up…"
    action == PlanActions.NAME || action == "find_events" || action == "report" || action == "get_today" -> "Checking your day…"
    else -> WidgetLook.Working.label
}

/** What a tap on the widget's button means. The home screen flips the button before Meru knows of it. */
internal enum class Tap {
    Start, End,
    /** Nothing to do but show the button as it really is. */
    Redraw;

    companion object {
        /** An impatient second tap isn't a hang-up. */
        const val TOO_SOON = 600L

        /** [wantsCall]: the button that was tapped showed a call, not a hang-up. */
        fun of(wantsCall: Boolean, active: Boolean, sinceStart: Long) = when {
            wantsCall -> if (active) Redraw else Start
            !active || sinceStart < TOO_SOON -> Redraw
            else -> End
        }
    }
}

/** The loudness of your voice, one bar for each step, the newest on the right. Heights as Android's drawable levels, 0..10000. */
internal class Wave(private val size: Int = BARS) {
    private val bars = IntArray(size) { LOW }
    /** The loudest lately fills the wave; it fades, so a softer voice grows again. */
    private var top = QUIET

    /** False: every bar is where it was. */
    fun push(level: Float): Boolean {
        val before = bars.copyOf()
        bars.copyInto(bars, 0, 1)
        // Measured against this voice, not against a fixed number: near and far, soft and loud all have a shape.
        top = maxOf(QUIET, level, top * FADE)
        bars[size - 1] = LOW + ((10_000 - LOW) * (level.coerceAtLeast(0f) / top).pow(.75f) / STEP).toInt() * STEP
        return !before.contentEquals(bars)
    }

    fun levels(count: Int): List<Int> = bars.takeLast(count.coerceAtMost(size))

    companion object {
        /** As many as the widest layout has. */
        const val BARS = 44
        private const val LOW = 700
        private const val STEP = 300
        /** An ordinary voice from a little way off. Below it is the room, which stays low. */
        private const val QUIET = .25f
        private const val FADE = .985f
    }
}
