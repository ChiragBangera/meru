package com.chiraglabs.meru.meru

/** What the card shows (Card board: sixteen states). */
enum class CardState {
    MORNING, NOW, TWO_AT_ONCE, NEXT, BEHIND, STEPS, TASK_DUE, OVERDUE, LAST_CALL,
    KEPT_NEXT, TIMES_UP, CLOSE_DAY, ALL_KEPT, NIGHT, TUCKED, FIRM, LOOK_BACK,
}

/** What a button on the card does. [MeruButton.key] names the item it acts on. */
enum class MeruAction {
    START, DONE, PLUS, STEP_DONE, ALL_STEPS, LATER, NOT_TODAY, TUCK, TUCK_TOMORROW, WAKE,
    /** 0.3's day card: tick one step ([MeruButton.amount] is its index), take one off a count, undo a finished row. */
    STEP_TOGGLE, MINUS, UNDO_ITEM,
    /** The running timer, from the card. */
    TIMER_PAUSE, TIMER_RESUME, TIMER_FINISH, TIMER_CANCEL,
    /** Open Meru on this item (the card window handles it). */
    OPEN_ITEM,
    CHECKIN_YES, CHECKIN_NO, CHECKIN_ALL_KEPT, CHECKIN_GO_THROUGH,
    TASK_DONE, TASK_TODAY, TASK_TOMORROW, ALL_TO_TODAY, OPEN_TASKS,
    /** 5 Nov, the Tasks page: a done task's square ticked again. */
    TASK_NOT_DONE,
    SHAPE_TOMORROW, LOOK_BACK, UNDO,
    /** 0.4, the morning card's two small changes: Sounds good, Keep blooming, Move to, Leave it. */
    COACH_STEP_BACK, COACH_KEEP, COACH_MOVE, COACH_LEAVE,
}

data class MeruButton(
    val label: String,
    val action: MeruAction,
    val key: String? = null,
    val amount: Int = 0,
    /** What TalkBack says for it on the bead, where the label alone isn't enough: "Start Meditate". */
    val say: String? = null,
)

enum class BeadState { KEPT, OPEN, MISSED }

/** One bead of today's mala: kept is filled in its hue, open a ring, a task an ink square. */
data class Bead(val state: BeadState, val hue: Int?, val task: Boolean, val key: String = "")

data class MeruCard(
    val state: CardState,
    val title: String,
    val body: String,
    /** Shown after the body in red: "1 overdue" (red is only for overdue). */
    val alert: String? = null,
    val buttons: List<MeruButton> = emptyList(),
    /** Null when the mala doesn't belong (night). */
    val mala: List<Bead>? = null,
    val kept: Int = 0,
    val total: Int = 0,
    /** The item the card leads with, if any. */
    val leadKey: String? = null,
)

enum class BloomKind { PEEK, FIRM }

/** CHAIN and ALL_KEPT bloom only on the bead (rules 19 and 23). */
enum class BloomReason { MORNING, DUE, LATER, PACE, LAST_CALL, FIRM, TIMES_UP, EVENING, LOOK_BACK, CHAIN, ALL_KEPT }

data class MeruBloom(val kind: BloomKind, val reason: BloomReason, val keys: List<String>)

/**
 * One decision: the card as it rests in the shade, what to peek with now
 * (null: no peek), and when to look again.
 */
data class MeruFrame(
    val card: MeruCard,
    val peek: MeruCard? = null,
    val bloom: MeruBloom? = null,
    val nextWakeAt: Long,
    /** Firm items wake on an exact alarm; everything else may land within a few minutes. */
    val exact: Boolean = false,
    val memory: MeruMemory,
    /** What the bead shows; null when it can't show and Meru is the card alone, as in 0.2. */
    val bead: BeadFrame? = null,
    /** 0.4: what a held bloom (waiting for a pause, or for you leaving a listed app) would show. */
    val waitingKeys: List<String> = emptyList(),
)

/**
 * What Meru remembers about today (MeruPrefs keeps it). Resets at midnight;
 * [day] 0 means Meru was just turned on, so nothing that already passed
 * catches up.
 */
data class MeruMemory(
    val day: Long = 0L,
    /** When the last bloom that counts against the budget showed. */
    val lastBudgetedAt: Long? = null,
    val lastBloomAt: Long? = null,
    val lastReason: BloomReason? = null,
    val lastKeys: List<String> = emptyList(),
    /** Items that had their bloom today. A task blooms once. */
    val bloomed: Set<String> = emptySet(),
    val lastCalled: Set<String> = emptySet(),
    /** Paced items that bloomed for being behind; cleared once they catch up. */
    val paceAlerted: Set<String> = emptySet(),
    /** Later: the moment each item comes back. */
    val later: Map<String, Long> = emptyMap(),
    val laterCount: Map<String, Int> = emptyMap(),
    val notToday: Set<String> = emptySet(),
    val tuckedUntil: Long = 0L,
    val morningDone: Boolean = false,
    val eveningDone: Boolean = false,
    val lookBackDone: Boolean = false,
    /** The last Time's up that peeked. */
    val timesUpShown: Long = 0L,
    val bloomsToday: Int = 0,
    /** The bead's All kept bloom showed today (rule 23). */
    val allKeptDone: Boolean = false,
    /** When you last looked at a bloom on the bead (slice 6): a bloom before it stays folded. */
    val beadSeenAt: Long = 0L,
    /** 0.4: a bloom came due at this moment and waits for a pause; 0 when nothing waits. */
    val waitingSince: Long = 0L,
)
