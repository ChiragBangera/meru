package com.chiraglabs.meru.ui.onboarding

import com.chiraglabs.meru.data.DEFAULT_WINDOW_MINUTES
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MOMENT_NUDGE_MINUTES
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.notifications.Anchor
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
    /** The default moment's name; falls back to the first moment of the day. */
    val anchor: String,
)

object Starters {
    val all: List<Starter> = listOf(
        Starter("med", "Meditate", "10 min a day", "meditation", "indigo", TrackingMode.MINUTES, 10, "min", 5, 5, 60, false, "Coffee"),
        Starter("water", "Drink water", "8 glasses a day", "hydration", "ocean", TrackingMode.COUNT, 8, "glasses", 1, 1, 16, false, "Waking up"),
        Starter("read", "Read", "20 pages a day", "reading", "amber", TrackingMode.COUNT, 20, "pages", 5, 5, 50, false, "Lunch"),
        Starter("journal", "Journal", "One page a day", "journaling", "lavender", TrackingMode.DONE, 1, "", 1, 1, 1, false, "Bedtime"),
        Starter("stretch", "Stretch", "10 min a day", "pushups", "moss", TrackingMode.MINUTES, 10, "min", 5, 5, 60, false, "Waking up"),
        Starter("deep", "Deep work", "50 min on weekdays", "work", "blue", TrackingMode.MINUTES, 50, "min", 10, 10, 120, true, "Coffee"),
        Starter("walk", "Walk", "20 min a day", "walking", "coral", TrackingMode.MINUTES, 20, "min", 5, 5, 60, false, "Dinner"),
        Starter("sunset", "Digital sunset", "Screens off at 10 pm", "digital_detox", "slate", TrackingMode.DONE, 1, "", 1, 1, 1, false, "Bedtime"),
    )

    /** "Pick up to three." */
    const val MAX_PICKS = 3

    fun byId(id: String): Starter? = all.firstOrNull { it.id == id }
}

/** A pick's plan as it is being set on Onboard3. */
data class PickPlan(val momentId: Long, val amount: Int)

/** How the board says a moment: the chip, the sentence opening, the calendar line. */
data class MomentWords(val chip: String, val well: String, val phrase: String, val rel: String, val before: Boolean)

object OnboardWords {

    /** Bedtime is the one moment a habit goes before ("Before bed"). */
    fun isBefore(moment: MomentEntity): Boolean = moment.name.trim().equals("Bedtime", ignoreCase = true)

    fun moment(moment: MomentEntity): MomentWords {
        val name = moment.name.trim()
        val lower = name.replaceFirstChar { it.lowercaseChar() }
        return when (name.lowercase()) {
            "waking up" -> MomentWords("I wake up", "Waking up", "After I wake up", "right after you wake up", false)
            "work ends" -> MomentWords("Work ends", "Work ends", "When work ends", "as work ends", false)
            "bedtime" -> MomentWords("Bedtime", "Bedtime", "Before bed", "just before bed", true)
            else -> MomentWords(name, name, "After $lower", "right after $lower", false)
        }
    }

    /** The plan's offset from its moment: −30 = before (HabitEntity.planMinute). */
    fun offset(moment: MomentEntity): Int = if (isBefore(moment)) -30 else 0

    /** When the window opens. */
    fun windowStart(moment: MomentEntity, minuteOfDay: Int = moment.minuteOfDay): Int =
        (minuteOfDay + offset(moment)).coerceIn(0, 24 * 60 - 1)

    /** "It goes on your calendar at about 6:40 am": the nudge, 10 minutes into the window. */
    fun slot(moment: MomentEntity, minuteOfDay: Int = moment.minuteOfDay): Int =
        (windowStart(moment, minuteOfDay) + MOMENT_NUDGE_MINUTES).coerceIn(0, 24 * 60 - 1)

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

    /** "After coffee, I’ll meditate for 10 minutes." */
    fun sentence(starter: Starter, moment: MomentEntity, amount: Int): String {
        val opening = moment(moment).phrase
        val lead = if (starter.weekdaysOnly) "On weekdays, " + opening.replaceFirstChar { it.lowercaseChar() } else opening
        return "$lead, I’ll ${action(starter, amount)}."
    }

    /** "It goes on your calendar at about 6:40 am, right after coffee." */
    fun calendarLine(moment: MomentEntity, minuteOfDay: Int, is24: Boolean): String =
        "It goes on your calendar at about ${clockWords(slot(moment, minuteOfDay), is24)}, ${moment(moment).rel}."

    /** "Tie Meditate to something you already do. …" */
    fun tieLine(name: String): String =
        "Tie $name to something you already do. A habit with a set moment is far more likely to happen."

    /** Onboard2's footer: "2 of 3 chosen" / "Pick at least one". */
    fun countText(n: Int): String = if (n == 0) "Pick at least one" else "$n of ${Starters.MAX_PICKS} chosen"

    fun countNote(n: Int): String = if (n >= Starters.MAX_PICKS) "That is a strong start." else "You can add more later."

    /** Onboard4: "Meditate 6:40 am · Read 1:10 pm". */
    fun reminderLine(items: List<Pair<String, Int>>, is24: Boolean): String =
        items.joinToString(" · ") { (name, minute) -> name + " " + clockWords(minute, is24) }

    /** Onboard4's lock-screen card, in the shade's own words. */
    fun lockCard(starter: Starter, moment: MomentEntity, minuteOfDay: Int, amount: Int, is24: Boolean): CardWords {
        val anchor = if (isBefore(moment)) Anchor.Before(moment.name) else Anchor.After(moment.name)
        val windowEnd = windowStart(moment, minuteOfDay) + DEFAULT_WINDOW_MINUTES
        return when (starter.tracking) {
            TrackingMode.MINUTES -> NotifWords.timeNudge(starter.name, anchor, amount, windowEnd, is24)
            TrackingMode.COUNT -> CardWords(
                NotifWords.nudgeTitle(starter.name, anchor),
                "$amount ${starter.unit} · on plan until ${clockWords(windowEnd, is24)}",
            )
            TrackingMode.DONE -> NotifWords.checkNudge(starter.name, anchor, "", windowEnd, is24)
        }
    }

    /** Onboard4's card actions: "Start 10m ▶ · In 15 min · Done ✓". */
    fun lockActions(starter: Starter, amount: Int): List<String> = when (starter.tracking) {
        TrackingMode.MINUTES -> listOf("Start ${amount}m ▶", "In 15 min", "Done ✓")
        TrackingMode.COUNT -> listOf("+1", "In 15 min", "Done ✓")
        TrackingMode.DONE -> listOf("Done ✓", "In 15 min")
    }

    /** Onboard5: "Two practices, each tied to a moment you already have." */
    fun firstDayLine(practices: Int): String = when (practices) {
        0 -> "Your day, as you planned it."
        1 -> "One practice, tied to a moment you already have."
        else -> "${numberWord(practices)} practices, each tied to a moment you already have."
    }

    private fun numberWord(n: Int): String = when (n) {
        2 -> "Two"
        3 -> "Three"
        else -> n.toString()
    }

    /** The first-day rail's times, as Today's rail shows them: "6:30", "13:00"; "1:00" on a 12-hour phone. */
    fun railTime(minute: Int, is24: Boolean = true): String = com.chiraglabs.meru.ui.today.railClock(minute, is24, short = true)

    /** "10 min · after coffee", "20 pages · after lunch", "Once · before bed". */
    fun practiceLine(starter: Starter, moment: MomentEntity, amount: Int): String {
        val what = if (starter.tracking == TrackingMode.DONE) "Once" else amountText(starter, amount)
        return what + " · " + moment(moment).phrase.replaceFirstChar { it.lowercaseChar() }
    }
}

/** One row of Onboard5's timeline. */
sealed interface DayRow {
    val minute: Int
    data class Moment(override val minute: Int, val name: String) : DayRow
    data class Practice(override val minute: Int, val starterId: String?, val habitId: Long?, val name: String, val line: String, val icon: String, val colorKey: String, val tracking: TrackingMode) : DayRow
    data class EveningPlan(override val minute: Int, val weekday: String) : DayRow
}

object FirstDay {
    /**
     * The day in time order: each moment once (even with two practices after
     * it), its practices beside it (after it, or before it for Bedtime), and
     * the evening plan where its time falls.
     */
    fun rows(
        picks: List<Pair<Starter, PickPlan>>,
        moments: List<MomentEntity>,
        minuteOf: (MomentEntity) -> Int,
        /** Habits made with Make your own, with the moment each is planned at (if any). */
        own: List<Pair<MomentEntity?, DayRow.Practice>>,
        evening: Int?,
        tomorrowWeekday: String,
    ): List<DayRow> {
        val byId = moments.associateBy { it.id }
        val out = mutableListOf<DayRow>()
        val shown = mutableSetOf<Long>()
        for ((s, plan) in picks) {
            val m = byId[plan.momentId] ?: continue
            val minute = minuteOf(m)
            if (shown.add(m.id)) out += DayRow.Moment(minute, m.name)
            out += DayRow.Practice(OnboardWords.slot(m, minute), s.id, null, s.name, OnboardWords.practiceLine(s, m, plan.amount), s.icon, s.colorKey, s.tracking)
        }
        for ((m, row) in own) {
            if (m != null && shown.add(m.id)) out += DayRow.Moment(minuteOf(m), m.name)
            out += row
        }
        if (evening != null) out += DayRow.EveningPlan(evening, tomorrowWeekday)
        // Stable: at the same minute a moment comes before what follows it.
        return out.sortedWith(compareBy<DayRow> { it.minute }.thenBy { if (it is DayRow.Moment) 0 else 1 })
    }
}

/** The habit a pick becomes: planned at its moment, nudged 10 minutes in when [remind]. */
fun habitFor(starter: Starter, plan: PickPlan, moment: MomentEntity, minuteOfDay: Int, remind: Boolean, sortOrder: Int, now: Long): HabitEntity =
    HabitEntity(
        title = starter.name,
        icon = starter.icon,
        frequencyMode = if (starter.weekdaysOnly) FrequencyMode.WEEKDAYS.ordinal else FrequencyMode.DAILY.ordinal,
        weekdays = "1,2,3,4,5",
        trackingMode = starter.tracking.ordinal,
        target = plan.amount.toDouble(),
        unit = starter.unit,
        reminderMinutes = if (remind) OnboardWords.slot(moment, minuteOfDay) else null,
        // No reminder means Quiet for Meru (plan canvas: "A habit whose reminder was None starts Quiet").
        nudge = if (remind) com.chiraglabs.meru.data.NUDGE_NORMAL else com.chiraglabs.meru.data.NUDGE_QUIET,
        createdAt = now,
        colorKey = starter.colorKey,
        sortOrder = sortOrder,
        planKind = PlanKind.MOMENT.ordinal,
        momentId = moment.id,
        planMinute = OnboardWords.offset(moment),
    )
