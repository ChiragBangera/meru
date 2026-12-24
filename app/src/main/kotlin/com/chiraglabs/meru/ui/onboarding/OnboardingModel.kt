package com.chiraglabs.meru.ui.onboarding

import com.chiraglabs.meru.data.DEFAULT_WINDOW_MINUTES
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.notifications.CardWords
import com.chiraglabs.meru.notifications.NotifWords

// ── Onboarding (Onboard1-5 boards) ──────────────────────────────────────
// Pure: the starters, the plan sentence, the reminder times and the first
// day's timeline, so the screens only draw what this says.

/** One of the eight starter cards on Onboard2 ("Pick your practices"). */
data class Starter(
    val id: String,
    val name: String,
    val line: String,
    val icon: String,
    /** A stored hue key (HabitAccentPalette): the board's hue for this card. */
    val colorKey: String,
    val tracking: TrackingMode,
    val amount: Int,
    val unit: String,
    val step: Int,
    val min: Int,
    val max: Int,
    val weekdaysOnly: Boolean,
    /** The time it starts with, minute of the day. */
    val minute: Int,
)

object Starters {
    val all: List<Starter> = listOf(
        Starter("med", "Meditate", "10 min a day", "meditation", "indigo", TrackingMode.MINUTES, 10, "min", 5, 5, 60, false, 7 * 60 + 30),
        Starter("water", "Drink water", "8 glasses a day", "hydration", "ocean", TrackingMode.COUNT, 8, "glasses", 1, 1, 16, false, 7 * 60),
        Starter("read", "Read", "20 pages a day", "reading", "amber", TrackingMode.COUNT, 20, "pages", 5, 5, 50, false, 13 * 60),
        Starter("journal", "Journal", "One page a day", "journaling", "lavender", TrackingMode.DONE, 1, "", 1, 1, 1, false, 21 * 60 + 30),
        Starter("stretch", "Stretch", "10 min a day", "pushups", "moss", TrackingMode.MINUTES, 10, "min", 5, 5, 60, false, 6 * 60 + 30),
        Starter("deep", "Deep work", "50 min on weekdays", "work", "blue", TrackingMode.MINUTES, 50, "min", 10, 10, 120, true, 9 * 60 + 30),
        Starter("walk", "Walk", "20 min a day", "walking", "coral", TrackingMode.MINUTES, 20, "min", 5, 5, 60, false, 19 * 60),
        Starter("sunset", "Digital sunset", "Screens off at 10 pm", "digital_detox", "slate", TrackingMode.DONE, 1, "", 1, 1, 1, false, 22 * 60),
    )

    /** "Pick up to three." */
    const val MAX_PICKS = 3

    fun byId(id: String): Starter? = all.firstOrNull { it.id == id }
}

/** A pick's plan as it is being set on Onboard3. */
data class PickPlan(val minute: Int, val amount: Int)

object OnboardWords {

    /** "10 min", "20 pages", "8 glasses". */
    fun amountText(starter: Starter, amount: Int): String = "$amount ${starter.unit}"

    /** "HOW LONG" for time habits, "HOW MUCH" for counts; check habits have no amount. */
    fun amountLabel(starter: Starter): String? = when (starter.tracking) {
        TrackingMode.MINUTES -> "HOW LONG"
        TrackingMode.COUNT -> "HOW MUCH"
        TrackingMode.DONE -> null
    }

    private fun action(starter: Starter, amount: Int): String = when (starter.id) {
        "med" -> "meditate for $amount minutes"
        "water" -> "start on $amount glasses of water"
        "read" -> "read $amount pages"
        "journal" -> "write a page in my journal"
        "stretch" -> "stretch for $amount minutes"
        "deep" -> "do $amount minutes of deep work"
        "walk" -> "walk for $amount minutes"
        "sunset" -> "put my screens away"
        else -> starter.name.lowercase()
    }

    /** "At 7:30 am, I’ll meditate for 10 minutes." */
    fun sentence(starter: Starter, plan: PickPlan, is24: Boolean): String {
        val at = "t ${clockWords(plan.minute, is24)}"
        return (if (starter.weekdaysOnly) "On weekdays a$at" else "A$at") + ", I’ll ${action(starter, plan.amount)}."
    }

    /** When starting it still counts as on plan. */
    fun windowEnd(plan: PickPlan): Int = (plan.minute + DEFAULT_WINDOW_MINUTES).coerceAtMost(24 * 60)

    /** "It goes on your calendar. Starting by 9 am counts as on plan." */
    fun calendarLine(plan: PickPlan, is24: Boolean): String =
        "It goes on your calendar. Starting by ${clockWords(windowEnd(plan), is24)} counts as on plan."

    /** "Give Meditate a time. …" */
    fun timeLine(name: String): String =
        "Give $name a time. A habit with a set time is far more likely to happen."

    /** Onboard2's footer: "2 of 3 chosen" / "Pick at least one". */
    fun countText(n: Int): String = if (n == 0) "Pick at least one" else "$n of ${Starters.MAX_PICKS} chosen"

    fun countNote(n: Int): String = if (n >= Starters.MAX_PICKS) "That is a strong start." else "You can add more later."

    /** Onboard4: "Meditate 6:40 am · Read 1:10 pm". */
    fun reminderLine(items: List<Pair<String, Int>>, is24: Boolean): String =
        items.joinToString(" · ") { (name, minute) -> name + " " + clockWords(minute, is24) }

    /** Onboard4's lock-screen card, in the shade's own words. */
    fun lockCard(starter: Starter, plan: PickPlan, is24: Boolean): CardWords {
        val end = windowEnd(plan)
        return when (starter.tracking) {
            TrackingMode.MINUTES -> NotifWords.timeNudge(starter.name, null, plan.amount, end, is24)
            TrackingMode.COUNT -> CardWords(
                NotifWords.nudgeTitle(starter.name, null),
                "${plan.amount} ${starter.unit} · on plan until ${clockWords(end, is24)}",
            )
            TrackingMode.DONE -> NotifWords.checkNudge(starter.name, null, "", end, is24)
        }
    }

    /** Onboard4's card actions: "Start 10m ▶ · In 15 min · Done ✓". */
    fun lockActions(starter: Starter, amount: Int): List<String> = when (starter.tracking) {
        TrackingMode.MINUTES -> listOf("Start ${amount}m ▶", "In 15 min", "Done ✓")
        TrackingMode.COUNT -> listOf("+1", "In 15 min", "Done ✓")
        TrackingMode.DONE -> listOf("Done ✓", "In 15 min")
    }

    /** Onboard5: "Two practices, each at its own time." */
    fun firstDayLine(practices: Int): String = when (practices) {
        0 -> "Your day, as you planned it."
        1 -> "One practice, at its own time."
        else -> "${numberWord(practices)} practices, each at its own time."
    }

    private fun numberWord(n: Int): String = when (n) {
        2 -> "Two"
        3 -> "Three"
        else -> n.toString()
    }

    /** The first-day rail's times, as Today's rail shows them: "6:30", "13:00"; "1:00" on a 12-hour phone. */
    fun railTime(minute: Int, is24: Boolean = true): String = com.chiraglabs.meru.ui.today.railClock(minute, is24, short = true)

    /** "10 min", "20 pages", "Once". */
    fun practiceLine(starter: Starter, amount: Int): String =
        if (starter.tracking == TrackingMode.DONE) "Once" else amountText(starter, amount)
}

/** One row of Onboard5's timeline: a practice at its time. */
data class DayRow(val minute: Int, val starterId: String?, val habitId: Long?, val name: String, val line: String, val icon: String, val colorKey: String, val tracking: TrackingMode)

object FirstDay {
    /** The day in time order: the picks, and [own], the habits made with Make your own. */
    fun rows(picks: List<Pair<Starter, PickPlan>>, own: List<DayRow>): List<DayRow> =
        (picks.map { (s, plan) -> DayRow(plan.minute, s.id, null, s.name, OnboardWords.practiceLine(s, plan.amount), s.icon, s.colorKey, s.tracking) } + own)
            .sortedBy { it.minute }
}

/** The habit a pick becomes: planned at its time, with its nudge then when [remind]. */
fun habitFor(starter: Starter, plan: PickPlan, remind: Boolean, sortOrder: Int, now: Long): HabitEntity =
    HabitEntity(
        title = starter.name,
        icon = starter.icon,
        frequencyMode = if (starter.weekdaysOnly) FrequencyMode.WEEKDAYS.ordinal else FrequencyMode.DAILY.ordinal,
        weekdays = "1,2,3,4,5",
        trackingMode = starter.tracking.ordinal,
        target = plan.amount.toDouble(),
        unit = starter.unit,
        reminderMinutes = if (remind) plan.minute else null,
        // No reminder means Quiet for Meru (plan canvas: "A habit whose reminder was None starts Quiet").
        nudge = if (remind) com.chiraglabs.meru.data.NUDGE_NORMAL else com.chiraglabs.meru.data.NUDGE_QUIET,
        createdAt = now,
        colorKey = starter.colorKey,
        sortOrder = sortOrder,
        planKind = PlanKind.CLOCK.ordinal,
        planMinute = plan.minute,
    )
