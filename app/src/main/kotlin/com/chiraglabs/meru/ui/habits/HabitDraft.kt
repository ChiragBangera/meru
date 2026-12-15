package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.data.BEFORE_MOMENT_MINUTES
import com.chiraglabs.meru.data.CHECKLIST_ENABLED_EMPTY
import com.chiraglabs.meru.data.CountBehavior
import com.chiraglabs.meru.data.DEFAULT_WINDOW_MINUTES
import com.chiraglabs.meru.data.DistributedReminderConfig
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitLineParser
import com.chiraglabs.meru.data.HabitStep
import com.chiraglabs.meru.data.MOMENT_NUDGE_MINUTES
import com.chiraglabs.meru.data.NUDGE_NORMAL
import com.chiraglabs.meru.data.NUDGE_QUIET
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockRange
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.data.decodeDistributedReminders
import com.chiraglabs.meru.data.decodeSteps
import com.chiraglabs.meru.data.encodeDistributedReminders
import com.chiraglabs.meru.data.encodeSteps
import com.chiraglabs.meru.data.hasChecklistFeature
import com.chiraglabs.meru.data.planVersionOf

/** How a habit reminds: one nudge at the window, paced through the day (counts), or not at all. */
enum class ReminderStyle { AT, PACED, NONE }

/** Days, as the Schedule sheet offers them. */
enum class DaysMode(val label: String) { DAILY("Daily"), DAYS("Days"), WEEK("Week"), MONTH("Month") }

/** Time, as the Schedule sheet offers it. */
enum class TimeMode(val label: String) { MOMENT("After a moment"), CLOCK("At a time"), ANY("Any time") }

/** Any-time habits with a nudge get it at 9 am. */
const val ANYTIME_NUDGE_MINUTE = 9 * 60

/**
 * Everything the New and Edit habit sheet holds, as one value: the sheet
 * compares it with the starting draft to know whether anything changed, and
 * [toHabit] writes it back without touching columns it doesn't own.
 */
data class HabitDraft(
    val title: String = "",
    val icon: String = "meditation",
    /** True once an icon is chosen (picked, from a starter, or an existing habit's): the name no longer guesses it. */
    val iconPicked: Boolean = false,
    val colorKey: String = "auto",
    val tracking: TrackingMode = TrackingMode.DONE,
    /** Count habits only: a running total with no goal. */
    val runningTotal: Boolean = false,
    val target: Int = 1,
    val unit: String = "",
    val linkedTagId: Long? = null,
    val floorOn: Boolean = false,
    val minimum: Int = 0,
    val days: DaysMode = DaysMode.DAILY,
    val weekdays: Set<Int> = setOf(1, 2, 3, 4, 5),
    val timesPerWeek: Int = 3,
    val timesPerMonth: Int = 10,
    val time: TimeMode = TimeMode.ANY,
    /** A moment for [TimeMode.MOMENT] … */
    val momentId: Long? = null,
    /** … or a habit it follows (also [TimeMode.MOMENT] in the sheet: "After Journal"). */
    val afterHabitId: Long? = null,
    val beforeMoment: Boolean = false,
    val clockMinute: Int = 7 * 60,
    val windowMinutes: Int = DEFAULT_WINDOW_MINUTES,
    /** New habits start with one nudge, as the boards draw them (9 am when there's no set time). */
    val reminder: ReminderStyle = ReminderStyle.AT,
    val steps: List<HabitStep> = emptyList(),
    val stepsOn: Boolean = false,
    val tagIds: Set<Long> = emptySet(),
    val why: String = "",
    /** How Meru nudges it: Quiet, Normal or Firm (NUDGE_*). New habits are Normal. */
    val nudge: Int = NUDGE_NORMAL,
) {
    val isCount get() = tracking == TrackingMode.COUNT
    val isTime get() = tracking == TrackingMode.MINUTES
    val isCheck get() = tracking == TrackingMode.DONE
    val hasFloor get() = isTime || (isCount && !runningTotal)
    /** Pacing spreads a daily goal through the day: time, or a count with a goal. */
    val canPace get() = isTime || (isCount && !runningTotal)

    /** A new habit's icon until one is picked: read from its name ("Walk" walks, "Read" reads). */
    val shownIcon: String get() = if (iconPicked) icon else HabitIconGuess.from(title) ?: icon

    /** A new habit's colour until one is picked: Iris for time, Teal for counts, Plum for check-offs. */
    val shownColorKey: String
        get() = if (colorKey != "auto") colorKey else when (tracking) {
            TrackingMode.MINUTES -> "indigo"
            TrackingMode.COUNT -> "ocean"
            TrackingMode.DONE -> "lavender"
        }

    /** The bad-day minimum the switch suggests: a quarter of the goal. */
    val suggestedMinimum: Int get() = if (isTime) maxOf(2, Math.round(target / 4f)) else maxOf(1, Math.round(target / 4f))

    companion object {
        /** Defaults per tracking type, as the boards draw a fresh sheet. */
        fun goalFor(tracking: TrackingMode): Int = when (tracking) {
            TrackingMode.MINUTES -> 20
            TrackingMode.COUNT -> 8
            TrackingMode.DONE -> 1
        }

        fun from(h: HabitEntity, tagIds: Set<Long>): HabitDraft {
            val tracking = TrackingMode.entries.getOrElse(h.trackingMode) { TrackingMode.DONE }
            val kind = PlanKind.entries.getOrElse(h.planKind) { PlanKind.ANYTIME }
            val dist = decodeDistributedReminders(h.distributedReminderJson)
            val days = when (h.frequencyMode) {
                FrequencyMode.WEEKDAYS.ordinal -> DaysMode.DAYS
                FrequencyMode.WEEKLY.ordinal -> DaysMode.WEEK
                FrequencyMode.MONTHLY.ordinal -> DaysMode.MONTH
                else -> DaysMode.DAILY
            }
            val time = when (kind) {
                PlanKind.MOMENT, PlanKind.AFTER_HABIT -> TimeMode.MOMENT
                PlanKind.CLOCK -> TimeMode.CLOCK
                PlanKind.ANYTIME -> TimeMode.ANY
            }
            val isCheck = tracking == TrackingMode.DONE
            return HabitDraft(
                title = h.title,
                icon = h.icon,
                iconPicked = true,
                colorKey = h.colorKey,
                tracking = tracking,
                runningTotal = h.isAccumulating,
                target = h.target.toInt().coerceAtLeast(1),
                unit = (if (h.isAccumulating) h.unitLabel else h.unit).orEmpty(),
                linkedTagId = h.linkedTagId,
                floorOn = h.minimumAmount > 0.0,
                minimum = h.minimumAmount.toInt(),
                days = days,
                weekdays = h.weekdays.split(",").mapNotNull { it.trim().toIntOrNull() }.toSet(),
                timesPerWeek = h.timesPerWeek,
                timesPerMonth = h.timesPerMonth,
                time = time,
                momentId = h.momentId.takeIf { kind == PlanKind.MOMENT },
                afterHabitId = h.afterHabitId.takeIf { kind == PlanKind.AFTER_HABIT },
                beforeMoment = kind == PlanKind.MOMENT && (h.planMinute ?: 0) < 0,
                clockMinute = if (kind == PlanKind.CLOCK) h.planMinute ?: h.reminderMinutes ?: (7 * 60) else (h.reminderMinutes ?: 7 * 60),
                windowMinutes = h.windowMinutes,
                reminder = when {
                    dist?.enabled == true -> ReminderStyle.PACED
                    h.reminderMinutes != null -> ReminderStyle.AT
                    else -> ReminderStyle.NONE
                },
                steps = if (isCheck) decodeSteps(h.stepsJson) else emptyList(),
                stepsOn = isCheck && hasChecklistFeature(h.stepsJson),
                tagIds = tagIds,
                why = h.why,
                nudge = h.nudge,
            )
        }
    }

    /**
     * Picks a reminder style. No reminder means Quiet for Meru; a reminder
     * picked again after None brings a Quiet habit back to Normal.
     */
    fun withReminder(style: ReminderStyle): HabitDraft = copy(
        reminder = style,
        nudge = when {
            style == ReminderStyle.NONE -> NUDGE_QUIET
            reminder == ReminderStyle.NONE && nudge == NUDGE_QUIET -> NUDGE_NORMAL
            else -> nudge
        },
    )

    /**
     * Applies what the typed line says. Fields it doesn't mention are left as they are,
     * except what the line itself set a keystroke ago ([prev]) and no longer says: typing
     * "Gym 3 times a week" passes through "Gym 3 times", and that count must not stick.
     * Anything changed by hand since is kept.
     */
    fun withLine(r: HabitLineParser.Result, prev: HabitLineParser.Result? = null): HabitDraft {
        var d = copy(title = r.name)
        if (prev != null) {
            val fresh = HabitDraft()
            val pt = prev.tracking
            if (pt != null && r.tracking == null && tracking == pt && target == (prev.target ?: goalFor(pt))) {
                d = d.copy(tracking = fresh.tracking, target = fresh.target, runningTotal = false, floorOn = fresh.floorOn, minimum = fresh.minimum)
                if (prev.unit != null && unit == prev.unit) d = d.copy(unit = fresh.unit)
            }
            val hadTime = prev.anchor != null || prev.clockMinute != null
            val stillLineTime = when {
                prev.anchor != null -> time == TimeMode.MOMENT && momentId == prev.anchor.momentId && afterHabitId == prev.anchor.habitId
                prev.clockMinute != null -> time == TimeMode.CLOCK && clockMinute == prev.clockMinute
                else -> false
            }
            if (hadTime && r.anchor == null && r.clockMinute == null && stillLineTime) {
                d = d.copy(time = fresh.time, momentId = null, afterHabitId = null, beforeMoment = false, clockMinute = fresh.clockMinute)
            }
            if (prev.frequency != null && r.frequency == null) {
                val stillLineDays = when (prev.frequency) {
                    FrequencyMode.WEEKLY -> days == DaysMode.WEEK
                    FrequencyMode.WEEKDAYS -> days == DaysMode.DAYS
                    else -> days == DaysMode.DAILY
                }
                if (stillLineDays) d = d.copy(days = fresh.days)
            }
        }
        r.tracking?.let { t ->
            d = d.copy(tracking = t, target = r.target ?: goalFor(t), runningTotal = false)
            // A fresh goal gets a bad-day minimum of a quarter, as the boards suggest.
            if (d.hasFloor) d = d.copy(floorOn = true, minimum = d.suggestedMinimum)
        }
        r.unit?.let { d = d.copy(unit = it) }
        when {
            r.anchor != null -> d = d.copy(
                time = TimeMode.MOMENT,
                momentId = r.anchor.momentId,
                afterHabitId = r.anchor.habitId,
                beforeMoment = r.anchor.before && r.anchor.momentId != null,
                reminder = if (d.reminder == ReminderStyle.NONE) ReminderStyle.AT else d.reminder,
            )
            r.clockMinute != null -> d = d.copy(
                time = TimeMode.CLOCK,
                clockMinute = r.clockMinute,
                reminder = if (d.reminder == ReminderStyle.NONE) ReminderStyle.AT else d.reminder,
            )
        }
        r.frequency?.let { f ->
            d = when (f) {
                FrequencyMode.WEEKLY -> d.copy(days = DaysMode.WEEK, timesPerWeek = r.timesPerWeek ?: d.timesPerWeek)
                FrequencyMode.WEEKDAYS -> d.copy(days = DaysMode.DAYS, weekdays = r.weekdays?.split(",")?.map { it.toInt() }?.toSet() ?: d.weekdays)
                else -> d.copy(days = DaysMode.DAILY)
            }
        }
        return d
    }

    /** The plan kind these settings save as. */
    val planKind: PlanKind
        get() = when (time) {
            TimeMode.ANY -> PlanKind.ANYTIME
            TimeMode.CLOCK -> PlanKind.CLOCK
            TimeMode.MOMENT -> when {
                afterHabitId != null -> PlanKind.AFTER_HABIT
                momentId != null -> PlanKind.MOMENT
                else -> PlanKind.ANYTIME
            }
        }

    /** Writes the draft onto [base] (a new habit or the one being edited). */
    fun toHabit(base: HabitEntity, moments: List<MomentEntity>, others: List<HabitEntity>): HabitEntity {
        val kind = planKind
        val accumulating = isCount && runningTotal
        val planned = base.copy(
            title = title.trim(),
            icon = if (base.id == 0L) shownIcon else icon,
            colorKey = if (base.id == 0L) shownColorKey else colorKey,
            trackingMode = tracking.ordinal,
            countBehavior = if (accumulating) CountBehavior.ACCUMULATING.ordinal else CountBehavior.TARGETED.ordinal,
            // Steps write a share of 1.0, so a check-off's goal is always 1.
            target = if (isCheck) 1.0 else target.coerceAtLeast(1).toDouble(),
            unit = if (isCount && !accumulating) unit.trim().ifEmpty { "times" } else if (isTime) "min" else "",
            unitLabel = if (accumulating) unit.trim().ifEmpty { null } else null,
            linkedTagId = if (isCount) linkedTagId else null,
            minimumAmount = if (hasFloor && floorOn) minimum.coerceIn(1, maxOf(1, target - 1)).toDouble() else 0.0,
            frequencyMode = when (days) {
                DaysMode.DAILY -> FrequencyMode.DAILY
                DaysMode.DAYS -> FrequencyMode.WEEKDAYS
                DaysMode.WEEK -> FrequencyMode.WEEKLY
                DaysMode.MONTH -> FrequencyMode.MONTHLY
            }.ordinal,
            weekdays = weekdays.sorted().joinToString(","),
            timesPerWeek = timesPerWeek.coerceIn(1, 7),
            timesPerMonth = timesPerMonth.coerceIn(1, 28),
            planKind = kind.ordinal,
            momentId = momentId.takeIf { kind == PlanKind.MOMENT },
            afterHabitId = afterHabitId.takeIf { kind == PlanKind.AFTER_HABIT },
            planMinute = when (kind) {
                PlanKind.CLOCK -> clockMinute
                PlanKind.MOMENT -> if (beforeMoment) -BEFORE_MOMENT_MINUTES else null
                else -> null
            },
            windowMinutes = windowMinutes,
            // Steps belong to check-offs only; a time or count habit has none.
            stepsJson = if (isCheck && (stepsOn || steps.isNotEmpty())) {
                if (steps.isEmpty()) CHECKLIST_ENABLED_EMPTY else encodeSteps(steps)
            } else {
                "[]"
            },
            why = why.trim(),
            nudge = nudge,
        )
        val paced = reminder == ReminderStyle.PACED && canPace
        return planned.copy(
            reminderMinutes = if (reminder == ReminderStyle.AT) nudgeMinute(planned, moments, others) else null,
            distributedReminderJson = if (paced) encodeDistributedReminders(DistributedReminderConfig(enabled = true)) else null,
        )
    }

    /** When the single nudge comes: 10 minutes into a moment's window, at a clock time, or 9 am. */
    fun nudgeMinute(planned: HabitEntity, moments: List<MomentEntity>, others: List<HabitEntity>): Int {
        val start = windowStart(planned, moments, others) ?: return ANYTIME_NUDGE_MINUTE
        return when (planned.planKind) {
            PlanKind.CLOCK.ordinal -> start
            else -> (start + MOMENT_NUDGE_MINUTES).coerceAtMost(24 * 60 - 1)
        }
    }
}

/** The window's opening minute for [habit]'s current plan, or null for any time. */
fun windowStart(habit: HabitEntity, moments: List<MomentEntity>, others: List<HabitEntity>): Int? {
    val all = others.filter { it.id != habit.id } + habit
    val book = PlanBook(moments, all.map { planVersionOf(it, 0L) }, emptyList(), emptyList(), all)
    return book.windowFor(habit, 0L)?.startMinute
}

// ── Words for the sheet's rows ───────────────────────────────────────────

fun HabitDraft.daysText(): String = when (days) {
    DaysMode.DAILY -> "Every day"
    DaysMode.DAYS -> when (weekdays) {
        setOf(1, 2, 3, 4, 5) -> "Weekdays"
        setOf(6, 7) -> "Weekends"
        else -> weekdays.sorted().joinToString(", ") { DAY_SHORT[it - 1] }.ifEmpty { "No days picked" }
    }
    DaysMode.WEEK -> "$timesPerWeek time${if (timesPerWeek == 1) "" else "s"} a week"
    DaysMode.MONTH -> "$timesPerMonth day${if (timesPerMonth == 1) "" else "s"} a month"
}

fun HabitDraft.daysNote(): String = when (days) {
    DaysMode.DAILY -> "Every day. Rest days you plan ahead never count against it."
    DaysMode.DAYS -> if (weekdays.isEmpty()) "Pick at least one day." else
        "Only on ${weekdays.sorted().joinToString(", ") { DAY_SHORT[it - 1] }}. Other days stay quiet."
    DaysMode.WEEK -> "It shows on Today until you’ve done it $timesPerWeek times; then the rest of the week stays quiet."
    DaysMode.MONTH -> "It shows on Today until you’ve done it $timesPerMonth times; then the rest of the month stays quiet."
}

fun HabitDraft.whenText(moments: List<MomentEntity>, others: List<HabitEntity>, is24: Boolean): String = when (planKind) {
    PlanKind.ANYTIME -> "Any time"
    PlanKind.CLOCK -> clockWords(clockMinute, is24).replaceFirstChar { it.uppercase() }
    PlanKind.MOMENT -> {
        val name = moments.firstOrNull { it.id == momentId }?.name?.lowercase() ?: "a moment"
        (if (beforeMoment) "Before " else "After ") + name
    }
    PlanKind.AFTER_HABIT -> "After " + (others.firstOrNull { it.id == afterHabitId }?.title ?: "another habit")
}

fun HabitDraft.planText(start: Int?, is24: Boolean): String =
    if (start == null) "No set time · it waits in All day on Today" else "On plan " + clockRange(start, start + windowMinutes, is24)

fun HabitDraft.amountText(): String = when {
    isTime -> "$target min"
    isCount && runningTotal -> "a running total"
    isCount -> "$target ${unit.ifBlank { "times" }}"
    stepsOn && steps.isNotEmpty() -> "${steps.size} steps"
    else -> "once a day"
}

private val DAY_SHORT = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")


/**
 * An icon read from a habit's name, so a typed habit isn't always the meditation
 * figure. First word that matches wins; null when nothing does.
 */
object HabitIconGuess {
    private val WORDS: List<Pair<String, List<String>>> = listOf(
        "hydration" to listOf("water", "hydrate", "drink"),
        "meditation" to listOf("meditat", "sit ", "zazen", "mindful"),
        "breathing" to listOf("breath", "pranayama"),
        "prayer" to listOf("pray", "puja", "chant", "japa", "mantra"),
        "gratitude" to listOf("gratitude", "grateful", "thank"),
        "journaling" to listOf("journal", "diary"),
        "writing" to listOf("write", "writing", "blog", "essay"),
        "reading" to listOf("read", "book", "pages"),
        "running" to listOf("run", "jog", "sprint"),
        "walking" to listOf("walk", "steps", "hike", "stroll"),
        "cycling" to listOf("cycl", "bike", "ride"),
        "swimming" to listOf("swim", "laps"),
        "pushups" to listOf("push-up", "pushup", "push up", "plank", "squat", "sit-up", "situp"),
        "strength" to listOf("gym", "lift", "workout", "work out", "strength", "weights", "exercise"),
        "sports" to listOf("tennis", "football", "cricket", "badminton", "basketball", "sport"),
        "wellness" to listOf("stretch", "yoga", "mobility", "massage"),
        "sleep" to listOf("sleep", "bed by", "nap", "lights out"),
        "digital_detox" to listOf("screen", "phone", "digital", "no social", "scroll"),
        "medicine" to listOf("medicine", "meds", "pill", "vitamin", "tablet", "supplement"),
        "teeth" to listOf("floss", "teeth", "brush"),
        "skincare" to listOf("skin", "sunscreen", "moistur"),
        "nutrition" to listOf("eat", "fruit", "vegetable", "protein", "sugar", "diet", "meal", "fast"),
        "cooking" to listOf("cook", "meal prep"),
        "coffee" to listOf("coffee", "tea", "caffeine"),
        "programming" to listOf("code", "coding", "leetcode", "program", "problems", "commit"),
        "study" to listOf("study", "revise", "homework", "exam"),
        "learning" to listOf("learn", "language", "spanish", "french", "german", "duolingo", "course", "practice"),
        "work" to listOf("deep work", "work", "focus", "inbox", "email"),
        "finance" to listOf("budget", "expense", "save", "invest", "money", "spend"),
        "cleaning" to listOf("clean", "tidy", "laundry", "dishes", "declutter"),
        "music" to listOf("guitar", "piano", "music", "sing", "violin", "drum"),
        "art" to listOf("draw", "sketch", "paint", "art"),
        "pet" to listOf("dog", "cat", "pet"),
        "family" to listOf("call mom", "call dad", "family", "kids", "parents", "friend"),
        "nature" to listOf("garden", "plants", "outside", "nature", "sun"),
        "morning" to listOf("wake", "morning", "make bed"),
        "night" to listOf("evening", "night", "wind down"),
        "schedule" to listOf("plan", "review", "todo"),
    )

    fun from(title: String): String? {
        val t = " " + title.trim().lowercase() + " "
        if (t.isBlank()) return null
        // Whole-word starts only: "run" must not fire inside "prune".
        var best: Pair<Int, String>? = null
        for ((key, words) in WORDS) {
            for (w in words) {
                val at = Regex("(?<![a-z])" + Regex.escape(w.trim())).find(t)?.range?.first ?: continue
                if (best == null || at < best.first) best = at to key
            }
        }
        return best?.second
    }
}
