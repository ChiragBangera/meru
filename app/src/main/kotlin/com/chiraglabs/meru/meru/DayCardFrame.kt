package com.chiraglabs.meru.meru

/**
 * The day card over other apps (Meru 0.3 plan, slice 5): the DayCard03
 * board, and Day04Card, CardJournal, CardEarly, Flows and UX pass on the Meru
 * canvas. One level deep: every row acts, and opens its choices in place.
 * MeruEngine.dayCard builds it from the same day the bead and the shade use.
 */
data class DayCardFrame(
    /** "5 left today", "All 9 kept", "Nothing left today". */
    val title: String,
    /** "TUE 13:05 · 4 KEPT". */
    val stamp: String,
    /** Today's mala in the day's order. */
    val mala: List<MalaDot>,
    /** What the card leads with: what's due now, else what comes next. Null once nothing is left. */
    val now: NowPanel?,
    val overdue: List<DayRow>,
    val later: List<DayRow>,
    /** 0.4 decision 7: habits past their window, not kept and not skipped. They still count, so they're in "N left". */
    val stillCounts: List<DayRow> = emptyList(),
    /** Everything kept or skipped today, each with Undo. */
    val finished: List<DayRow>,
    /** "4 kept · Meditate, Journal, Stretch +1"; empty when nothing is finished. */
    val finishedWords: String,
    /** The footer: Tuck away for 1 hour, or Wake now while tucked; Quiet until morning in the evening. */
    val tuck: MeruButton,
    /** Day 13: after the evening bloom the card closes the day: Still open, then one look at tomorrow. */
    val evening: Boolean = false,
    val tomorrow: TomorrowLine? = null,
    /** Day 01: the morning summary, opened once on its own; the overdue row starts open. */
    val morning: Boolean = false,
    /** 0.4, Day 14: "Two small changes" at the top of the morning card, in place of the now panel. */
    val changes: List<ChangeRow> = emptyList(),
    /** The phone's clock: 12-hour times ("7:10 am") need a wider time column. */
    val is24: Boolean = true,
    /** 5 Nov: what's left today, for "Habits N" on the switch above the card. */
    val left: Int = 0,
)

/**
 * 5 Nov, Tasks in Meru (Prototype board): the card's second page. A header
 * ("3 tasks today" / "TUE 6:31 · 2 DONE"), the sections and Finished today.
 */
data class TasksFrame(
    /** "3 tasks today", "1 task today", "Nothing left today". */
    val title: String,
    /** "TUE 6:31 · 2 DONE". */
    val stamp: String,
    /** Open tasks overdue or due today: "Tasks N" on the switch. */
    val left: Int,
    /** Due now (a bloom), Overdue, Today, Tomorrow, Upcoming, Someday; the empty ones left out. */
    val sections: List<TaskGroup>,
    /** "2 done · Water the plants, Pay rent"; empty when nothing is done today. */
    val finishedWords: String = "",
    val is24: Boolean = true,
)

/** One section of the Tasks page. [now]: Due now, its head in saffron. */
data class TaskGroup(val key: String, val title: String, val rows: List<TaskLine>, val now: Boolean = false)

/** One task on the Tasks page. */
data class TaskLine(
    val key: String,
    val name: String,
    /** After the name, quieter: its repeat. */
    val note: String,
    /** "18:00", "Fri", "Thu"; empty for an all-day one or Someday. */
    val time: String,
    /** Overdue: its square in red. */
    val overdue: Boolean,
    val high: Boolean,
    val done: Boolean,
)

/** One suggestion: "Meditate has become a habit", its line, yes and no. */
data class ChangeRow(
    val key: String,
    val name: String,
    val title: String,
    val line: String,
    val yes: MeruButton,
    val no: MeruButton,
    /** A step back's strength, 0 to 100, drawn as the ring round its icon; null for a better time. */
    val strength: Int? = null,
)

/** Day 13: "Wednesday starts with [Meditate] after coffee, 6:30. 8 planned." and Shape it. */
data class TomorrowLine(val before: String, val bold: String, val after: String, val shape: MeruButton)

enum class DotState { KEPT, OPEN, NOW, MISSED }

/** One bead of the header's mala: filled when kept, a ring when open, glowing for now, a square for a task. */
data class MalaDot(val key: String, val hue: Int?, val task: Boolean, val state: DotState)

/** The Flows board's row types. */
enum class RowKind { TIMED, CHECK, STEPS, COUNT, TASK, OVERDUE, RUNNING, FINISHED }

/** The top of the card. */
data class NowPanel(
    val key: String,
    /** "NOW · AFTER LUNCH", "NEXT · 8:00". */
    val label: String,
    val title: String,
    /** "20 min · on plan until 7:10 · strength 87", "1 of 3 steps". */
    val sub: String,
    val kind: RowKind,
    /** The first is the sunrise button: Start 20 min, Done, All done, +1. */
    val buttons: List<MeruButton>,
    /** The quiet links under them: An hour later · Not today. */
    val links: List<MeruButton>,
    /** A steps habit's steps, each ticked in place. */
    val steps: List<MeruStep> = emptyList(),
    /** The chain's next link: "Then Journal, 3 steps, after meditating". */
    val then: ThenLine? = null,
    /** Day 07: the second thing due now, a line on the same glass: "ALSO NOW · Water 0 of 8 · first by 9:00 · +2". */
    val also: AlsoLine? = null,
)

/** "ALSO NOW · [name] [sub]" and its one button (a count's +2, else Done). */
data class AlsoLine(val key: String, val name: String, val sub: String, val button: MeruButton)

/** "Then [name][words]". */
data class ThenLine(val key: String, val name: String, val words: String, val lead: String = "Then")

data class DayRow(
    val key: String,
    val kind: RowKind,
    /** The time column: "8:00", "then", "8–20", "Fri". */
    val time: String,
    val name: String,
    /** After the name, quieter: "before the shower", "5 of 8, on pace". */
    val sub: String,
    /** One tap on its circle or square keeps it. Null for a count (its ring shows) and finished rows. */
    val tick: MeruButton? = null,
    /** TalkBack for the tick: "Mark Pay rent done, early". */
    val tickSay: String = "",
    /** A count's ring, 0 to 1. */
    val progress: Float? = null,
    /** A count's "5 of 8", for the home-screen widget, which has no ring to show it. */
    val count: String? = null,
    /** A count's +1 beside the row. */
    val plus: MeruButton? = null,
    /** What the row opens to, in place. */
    val choices: List<MeruButton> = emptyList(),
    /** Under the choices: "Early still counts, and Meru will not bloom for it today." */
    val note: String? = null,
    /** A steps habit's steps, ticked in place when the row is open. */
    val steps: List<MeruStep> = emptyList(),
)
