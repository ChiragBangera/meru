package com.chiraglabs.meru.meru

/**
 * What Meru reads (Meru 0.2 plan, Engine board). Plain data, no Android
 * types: the Android side fills it from the same day Today draws, and every
 * rule can be tested on its own.
 */

/** How often Meru may show itself: the budget between peeks and the bundle window. */
enum class MeruLevel(val budgetMinutes: Int, val bundleMinutes: Int) {
    LIGHT(60, 30),
    BALANCED(20, 15),
    ON_TRACK(10, 10),
    ;

    companion object {
        fun of(name: String?): MeruLevel = entries.firstOrNull { it.name == name } ?: BALANCED
    }
}

/** How Meru nudges one habit or task. Stored as 0, 1, 2 in the nudge column. */
enum class Nudge {
    QUIET,
    NORMAL,
    FIRM,
    ;

    companion object {
        fun of(value: Int): Nudge = entries.getOrElse(value) { NORMAL }
    }
}

enum class MeruKind { TIME, COUNT, CHECK, TOTAL, TASK }

data class MeruStep(val title: String, val done: Boolean)

/** One thing on today's plan: a habit or a task due today. */
data class MeruItem(
    /** "h:12" for a habit, "t:7" for a task. */
    val key: String,
    val title: String,
    val kind: MeruKind,
    val nudge: Nudge = Nudge.NORMAL,
    /** Minute of today it blooms: the habit's nudge time or the task's due time. Null: never on its own. */
    val nudgeAt: Int? = null,
    val windowStart: Int? = null,
    /** On plan until; after it the item drops off as missed. */
    val windowEnd: Int? = null,
    /** "after lunch", "before bedtime"; empty when it has no moment. */
    val anchor: String = "",
    val done: Boolean = false,
    /** Today so far, in the habit's own unit (minutes, pages, glasses). */
    val amount: Double = 0.0,
    val target: Double = 0.0,
    val unit: String = "",
    /** What one +N on a count adds. */
    val step: Int = 1,
    /** Paced through the day: (minute, portion) for each dose. Empty when not paced. */
    val pace: List<Pair<Int, Double>> = emptyList(),
    val steps: List<MeruStep> = emptyList(),
    /** Planned after this key: the chain. */
    val after: String? = null,
    /** The practice's hue for the mala (ARGB). Null for tasks, which have none. */
    val hue: Int? = null,
    /** A task's line: "Monthly on the 6th". */
    val note: String = "",
    /** An all-day task: due at 9:00, but it has no time to show. */
    val allDay: Boolean = false,
) {
    val isTask: Boolean get() = kind == MeruKind.TASK
    val isPaced: Boolean get() = pace.isNotEmpty()

    /** The time it sits at on the rail: its window, else its nudge. */
    val placeAt: Int? get() = windowStart ?: nudgeAt
}

/**
 * 5 Nov, Tasks in Meru: one task for the card's Tasks page, any day. Every open
 * task is here, and the ones done today.
 */
data class MeruTask(
    /** "t:7". */
    val key: String,
    val title: String,
    /** Days from today: below 0 overdue, 0 today, 1 tomorrow. Null: no date (Someday). */
    val day: Int?,
    /** Minute of its day; null for an all-day task or one with no date. */
    val minute: Int? = null,
    /** The time column for an overdue or upcoming one: "Fri", "12 Nov". */
    val dueWords: String = "",
    /** Its repeat, quieter after the name: "monthly on the 6th". */
    val note: String = "",
    /** Priority High: a small red "HIGH" after the name. */
    val high: Boolean = false,
    val done: Boolean = false,
)

/** An open task from before today (Gaps: overdue never blooms on its own). */
data class OverdueTask(val key: String, val title: String, val dueWords: String)

/**
 * A habit from last night that was never answered: the morning question.
 * Its window ("22:00 to 6:00"), minutes of that day; the end may run past midnight.
 */
data class CheckIn(val key: String, val title: String, val windowStart: Int? = null, val windowEnd: Int? = null)

/**
 * Meru's clock words (Cards04): 24-hour without the leading zero ("6:16", "22:00"),
 * as the boards and Today's rail write them; 12-hour as the rest of the app ("7:10 am").
 */
/** A paced count's hours in the time column: "8–20" on a 24-hour phone, "8am–8pm" on a 12-hour one. */
fun paceHours(first: Int, last: Int, is24: Boolean): String {
    val a = Math.floorMod(first, 24 * 60) / 60
    val b = Math.floorMod(last, 24 * 60) / 60
    if (is24) return "$a–$b"
    fun h(x: Int) = "${if (x % 12 == 0) 12 else x % 12}${if (x < 12) "am" else "pm"}"
    return "${h(a)}–${h(b)}"
}

fun meruClock(minute: Int, is24: Boolean): String {
    if (!is24) return com.chiraglabs.meru.data.clockWords(minute, false)
    val m = Math.floorMod(minute, 24 * 60)
    return "${m / 60}:" + (m % 60).toString().padStart(2, '0')
}

/**
 * The on-plan run behind "12-day run": decided days in a row, newest first, kept on plan.
 * Today counts once it's kept on plan; until then it doesn't break the run. Rest days and
 * unplanned days neither add nor break it.
 */
fun onPlanRun(days: List<com.chiraglabs.meru.data.DayScore>, today: Long): Int {
    var n = 0
    for (d in days.asReversed()) {
        if (d.day > today) continue
        when (d.state) {
            com.chiraglabs.meru.data.DayState.KEPT, com.chiraglabs.meru.data.DayState.PART, com.chiraglabs.meru.data.DayState.MISSED ->
                if (d.onPlan) n++ else if (d.day == today) continue else return n
            com.chiraglabs.meru.data.DayState.OPEN -> if (d.onPlan) n++
            else -> Unit
        }
    }
    return n
}

/** A timer just reached its goal (rule 14). */
data class TimesUp(val key: String, val title: String, val minutes: Int, val at: Long, val sessionId: Long = 0L)

/** The Sunday look-back's words, from the week's numbers. */
data class LookBack(val title: String, val body: String)

/** Something you just kept, here or in the app: gold, then the chain (rule 19). */
data class KeptMoment(val key: String, val at: Long, val onPlan: Boolean = true)

data class MeruInputs(
    val now: Long,
    /** Local midnight that starts today. */
    val today: Long,
    val nowMinute: Int,
    val is24: Boolean = true,
    val level: MeruLevel = MeruLevel.BALANCED,
    val items: List<MeruItem> = emptyList(),
    val overdue: List<OverdueTask> = emptyList(),
    /** 5 Nov: every open task and today's done ones, for the card's Tasks page. */
    val tasks: List<MeruTask> = emptyList(),
    val checkIns: List<CheckIn> = emptyList(),
    /** Waking up and Bedtime: the morning bloom, and quiet hours between them. */
    val wakeMinute: Int = 7 * 60,
    val bedMinute: Int = 22 * 60 + 30,
    val quietOn: Boolean = true,
    /** Close the day (Settings › Your day's evening time). */
    val eveningMinute: Int = 21 * 60,
    val morningOn: Boolean = true,
    val eveningOn: Boolean = true,
    val lookBackOn: Boolean = true,
    val isSunday: Boolean = false,
    /** The habit whose timer is running: its own card takes over. */
    val runningKey: String? = null,
    val timesUp: TimesUp? = null,
    val lookBack: LookBack? = null,
    /** Night: "Wednesday · 8 planned". */
    val nightWords: String = "",
    /** All kept: "Wednesday starts with Meditate after coffee, 6:30". */
    val tomorrowWords: String = "",
    /** The next free half hour today, for "Today, 18:30" on an overdue task. */
    val freeSlotMinute: Int? = null,
    /** Strength per habit key, for "Kept on plan · strength 87". */
    val strength: Map<String, Int> = emptyMap(),
    /** Each habit's on-plan run in days ([onPlanRun]), for "on plan until 7:10 · 12-day run". */
    val run: Map<String, Int> = emptyMap(),
    /** Next local midnight: the memory resets there. */
    val nextMidnight: Long = today + 24 * 60 * 60_000L,
    /**
     * 0.3: the bead can show (Display over other apps allowed and the service
     * up). False keeps 0.2's card and peeks exactly; every bead rule is off.
     */
    val bead: Boolean = false,
    /** The screen is on and unlocked. With the bead, a bloom waits for it (rule 17). */
    val screenOn: Boolean = true,
    /** Do Not Disturb is on: with the bead, night (rule 21). */
    val dnd: Boolean = false,
    /**
     * A call, or another app using the camera (slice 7, state 14): with the
     * bead, a dim still crescent, and what comes due waits until it ends.
     */
    val away: Boolean = false,
    val kept: KeptMoment? = null,
    /** "Tue": the day card's stamp. */
    val weekday: String = "",
    /** "Monday": what last night's check-ins log for (Day 01). */
    val yesterday: String = "",
    /** The running timer: paused, and whole minutes left (or run so far, with no goal). */
    val runningPaused: Boolean = false,
    val runningMinutes: Int = 0,
    val runningHasGoal: Boolean = true,
    /** When the running timer last started or resumed, on Meru's clock: its pill shows for 6 s (Day 05). */
    val runningSince: Long? = null,
    /**
     * 0.4: the last pause, on Meru's clock: an unlock, the home screen, leaving an
     * app, a video or game ending, a call ending, something kept. A bloom that comes
     * due waits for one (at most [MeruEngine.PAUSE_WAIT_MINUTES]); Firm never waits.
     */
    val lastPauseAt: Long = 0L,
    /** 0.4: nothing holds your attention right now (the home screen, the app): a pause that lasts. */
    val atRest: Boolean = true,
    /** 0.4: an app from Tuck in these apps is in front: the bead tucks, blooms wait until you leave it. */
    val tuckApp: Boolean = false,
    /** 0.4 decisions 5 and 6: what the morning card may suggest today (MeruCoach). */
    val coach: List<CoachChange> = emptyList(),
)
