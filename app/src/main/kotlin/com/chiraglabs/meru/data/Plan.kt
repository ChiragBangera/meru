package com.chiraglabs.meru.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

// ── Plans (Build plan §5, Room v18) ─────────────────────────────────────
// What a habit is planned for lives here. On plan, part done, strength and
// streaks are computed from these plus the logs, never stored:
//   plan(day) = override(day) ?: latest version with fromDay ≤ day

/** Where a habit sits in the day. Stored as the ordinal; order is fixed. */
enum class PlanKind { MOMENT, CLOCK, AFTER_HABIT, ANYTIME }

/** Default on-plan window: a start within 40 minutes of the window opening. */
const val DEFAULT_WINDOW_MINUTES = 40

/** An anchor in the day ("Coffee 6:30 am") that habits can be planned at. */
@Entity(tableName = "moments")
data class MomentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val minuteOfDay: Int,
    val sortOrder: Int = 0,
)

/** The moments every install starts with (and the v18 migration seeds). */
val DEFAULT_MOMENTS: List<MomentEntity> = listOf(
    MomentEntity(name = "Waking up", minuteOfDay = 6 * 60 + 15, sortOrder = 0),
    MomentEntity(name = "Coffee", minuteOfDay = 6 * 60 + 30, sortOrder = 1),
    MomentEntity(name = "Shower", minuteOfDay = 8 * 60, sortOrder = 2),
    MomentEntity(name = "Lunch", minuteOfDay = 13 * 60, sortOrder = 3),
    MomentEntity(name = "Work ends", minuteOfDay = 18 * 60, sortOrder = 4),
    MomentEntity(name = "Dinner", minuteOfDay = 20 * 60 + 30, sortOrder = 5),
    MomentEntity(name = "Bedtime", minuteOfDay = 22 * 60 + 30, sortOrder = 6),
)

/**
 * A habit's plan from [fromDay] (local midnight) until the next version.
 * Changing the plan writes a new version from tomorrow, so past days keep
 * the plan they were scored against.
 */
@Entity(
    tableName = "habit_plan_versions",
    foreignKeys = [
        ForeignKey(
            entity = HabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["habitId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["habitId", "fromDay"], unique = true)],
)
data class HabitPlanVersionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val habitId: Long,
    val fromDay: Long,
    val planKind: Int,
    val momentId: Long? = null,
    val afterHabitId: Long? = null,
    val planMinute: Int? = null,
    val windowMinutes: Int = DEFAULT_WINDOW_MINUTES,
)

/** The plan columns of [habit] as a version starting on [fromDay]. */
fun planVersionOf(habit: HabitEntity, fromDay: Long): HabitPlanVersionEntity =
    HabitPlanVersionEntity(
        habitId = habit.id,
        fromDay = fromDay,
        planKind = habit.planKind,
        momentId = habit.momentId,
        afterHabitId = habit.afterHabitId,
        planMinute = habit.planMinute,
        windowMinutes = habit.windowMinutes,
    )

/** True when [habit]'s plan columns differ from [version]. */
fun planDiffers(habit: HabitEntity, version: HabitPlanVersionEntity): Boolean =
    habit.planKind != version.planKind ||
        habit.momentId != version.momentId ||
        habit.afterHabitId != version.afterHabitId ||
        habit.planMinute != version.planMinute ||
        habit.windowMinutes != version.windowMinutes

/**
 * The bad-day minimum the v17 -> v18 migration gives (MIGRATION_17_18), for a
 * backup file from before plans: v17 kept a streak at half the target, so a
 * time or targeted count habit gets half its target, rounded up, at most
 * target - 1. Restoring an old file and upgrading in place then agree.
 */
fun legacyMinimum(h: HabitEntity): Double {
    val counts = h.trackingMode == TrackingMode.MINUTES.ordinal ||
        (h.trackingMode == TrackingMode.COUNT.ordinal && h.countBehavior == CountBehavior.TARGETED.ordinal)
    if (!counts || h.target < 2) return 0.0
    return minOf(h.target - 1, kotlin.math.ceil(h.target / 2.0))
}

/**
 * A habit from before plans existed (a pre-v8 backup) only has a reminder.
 * Give it the plan the v18 migration would have: CLOCK at the reminder, else
 * ANYTIME. MOMENT and AFTER_HABIT plans are left alone.
 */
fun withLegacyPlan(habit: HabitEntity): HabitEntity = when (habit.planKind) {
    PlanKind.MOMENT.ordinal, PlanKind.AFTER_HABIT.ordinal -> habit
    else -> if (habit.reminderMinutes != null) {
        habit.copy(planKind = PlanKind.CLOCK.ordinal, planMinute = habit.reminderMinutes)
    } else {
        habit.copy(planKind = PlanKind.ANYTIME.ordinal, planMinute = null)
    }
}

/** A task's stage kept in step with its done flag: done is always Done, and
 *  reopening a Done task puts it back in Next; other stages are kept. */
fun stageFor(done: Boolean, stage: Int): Int = when {
    done -> TaskStage.DONE.ordinal
    stage == TaskStage.DONE.ordinal -> TaskStage.NEXT.ordinal
    else -> stage
}

/**
 * "Just today": one day's time for a habit, without touching the plan. An
 * [extra] row is a second session that day (Add at a time on a habit already
 * kept): it shows on the calendar but is never scored, so it can sit beside a
 * moved time for the same day.
 */
@Entity(
    tableName = "plan_overrides",
    foreignKeys = [
        ForeignKey(
            entity = HabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["habitId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["habitId", "day", "extra"], unique = true)],
)
data class PlanOverrideEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val habitId: Long,
    val day: Long,
    val minute: Int,
    val durationMinutes: Int,
    val extra: Boolean = false,
    /** Set in a plan with "Remind me at these times": rings then, also without a reminder of its own. */
    val remind: Boolean = false,
)

/** A skipped day that holds streaks. [habitId] null rests the whole day. */
@Entity(
    tableName = "rest_days",
    foreignKeys = [
        ForeignKey(
            entity = HabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["habitId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["day"]), Index(value = ["habitId"])],
)
data class RestDayEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val day: Long,
    val habitId: Long? = null,
)

/** The week's intention, keyed by the week's Monday at local midnight. */
@Entity(tableName = "weekly_focus")
data class WeeklyFocusEntity(
    @PrimaryKey val weekStart: Long,
    val text: String,
)

/** Local midnight of the Monday on or before [epochMillis]. */
fun weekStartMillis(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
        .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        .atStartOfDay(zone).toInstant().toEpochMilli()
