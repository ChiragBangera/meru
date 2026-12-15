package com.chiraglabs.meru.meru

/**
 * What the bead shows (Meru 0.3 plan, Bead board; the Meru canvas's Bead
 * study and Every state boards). MeruEngine.decide returns it beside the
 * card whenever the bead can show; the drawing only paints it.
 */

/** The sky inside the bead: it tells the time of your day. */
enum class BeadSky { DUSK, DAWN, SUNRISE, GOLD, DAYLIGHT, EVENING, NIGHT }

/** The light at its heart. */
enum class BeadLight { CORE, SOON, NOW, CHECK, SUN, TIMER, MOON, STAR }

/** Where it rests: fully out, half into the edge, or tucked further for the night. */
enum class BeadPose { OUT, TUCKED, NIGHT }

/** RUNNING: the timer you just started, with Pause and Finish, for its 6 s (Day 05). */
enum class PillKind { NOW, BUNDLE, CHAIN, LAST_CALL, PACE, FIRM, KEPT, TIMES_UP, EVENING, LOOK_BACK, ALL_KEPT, RUNNING }

/** The words that slide out of a bloom. */
data class BeadPill(
    val kind: PillKind,
    val title: String,
    val sub: String = "",
    /** Tapping the bloom: Start, Done or +1. Null: it opens the day card with [keys] on top. */
    val action: MeruButton? = null,
    /** Buttons on the pill itself, beside the words: "Undo kept". */
    val more: List<MeruButton> = emptyList(),
    val keys: List<String> = emptyList(),
    /** How long it holds before folding back; null stays until you act or look. */
    val holdMs: Long? = MeruEngine.PILL_MS,
)

data class BeadFrame(
    val sky: BeadSky,
    val light: BeadLight,
    val pose: BeadPose,
    /** The red count: overdue tasks (rule 20). None at night. */
    val owed: Int = 0,
    /** Today's open beads, the next one first. Empty at night and once everything is kept. */
    val tail: List<Bead> = emptyList(),
    /** The tail bead that glows: what dawn is for, or the chain's next link. */
    val glowKey: String? = null,
    /** A paced count 2 or more behind: the bead glows in its hue. */
    val behindKey: String? = null,
    /** The lotus is open behind the bead. */
    val lotus: Boolean = false,
    val pill: BeadPill? = null,
    /** What holding the bead adds (rule 22). Null: no count to add to. */
    val hold: MeruButton? = null,
    /** The chip once it's added: "+1 Water · 3 of 8" (WaterHold board). */
    val holdWords: String? = null,
    /** The morning summary opens the day card by itself (Day 01). */
    val opensCard: Boolean = false,
    /** The habit whose timer runs: daylight, with a ring in its hue. */
    val runningKey: String? = null,
    /** A tuck you chose is on (Tuck for 1 hour, Tuck till tomorrow): a tap on the crescent wakes it. */
    val tuckedByYou: Boolean = false,
    /** A call or the camera has the phone (state 14): only a dim crescent shows, still. */
    val shy: Boolean = false,
)
