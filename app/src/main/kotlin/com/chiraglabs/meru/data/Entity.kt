package com.chiraglabs.meru.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tasks",
    indices = [
        Index(value = ["sortOrder"]),
        Index(value = ["done"]),
        Index(value = ["dueAt"]),
        Index(value = ["completedAt"]),
        Index(value = ["isPinned"]),
    ],
)
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val notes: String = "",
    val dueAt: Long? = null,
    val allDay: Boolean = false,
    val priority: Int = 1,
    val done: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    /** Optional checklist as JSON array of {title,done,completedAt}. Default "[]"
     *  so the v11→v12 migration is a single safe ALTER TABLE. */
    val checklistJson: String = "[]",
    val isPinned: Boolean = false,
    val reminderEnabled: Boolean = false,
    /** Board column, a [TaskStage] ordinal. Kept in step with [done]: Done ⇔ done. */
    val stage: Int = TaskStage.NEXT.ordinal,
    /** Planned length when the task is placed on the calendar; null = untimed. */
    val durationMinutes: Int? = null,
    /** Fixed repeat as RRULE text, e.g. "FREQ=WEEKLY;BYDAY=MO". */
    val recurrence: String? = null,
    /** Repeat N days after the last completion instead of on fixed dates. */
    val recurAfterDays: Int? = null,
    /** How Meru nudges it: 0 Quiet, 1 Normal. No Firm switch until the Tasks rebuild. */
    val nudge: Int = NUDGE_NORMAL,
    /**
     * When it's done › Never ends (widgets canvas, board 4): a list like Shopping.
     * Its items are ticked, the task itself never closes, so ticking the last one
     * leaves it open. Never repeats.
     */
    val neverEnds: Boolean = false,
    /**
     * Remind this many minutes before a timed due time (17 Dec 2026: "the dentist at 3"
     * reminds at 2:50). Null: at the due time, as every task before v25 did; 0: at the time.
     */
    val remindBefore: Int? = null,
    /**
     * When you mean to do it (22 Dec 2026), beside [dueAt]: a day (as [java.time.LocalDate.toEpochDay])
     * and a clock time, so another time zone keeps "10:15 pm". Read it with [timeOn]; it never makes a task late.
     */
    val plannedDay: Long? = null,
    val plannedMinute: Int? = null,
    val plannedMinutes: Int? = null,
    /** Rings at the planned time. */
    val plannedRemind: Boolean = false,
)

const val NUDGE_QUIET = 0
const val NUDGE_NORMAL = 1
const val NUDGE_FIRM = 2

enum class TaskStage { NEXT, DOING, WAITING, DONE }

enum class FrequencyMode { DAILY, WEEKDAYS, WEEKLY, MONTHLY, INTERVAL }

enum class TrackingMode { DONE, COUNT, MINUTES }

enum class CountBehavior { TARGETED, ACCUMULATING }

data class HabitStep(
    val title: String,
    val done: Boolean = false,
    val lastDoneDay: Long? = null,
    val reminderMinutes: Int? = null,
    /** Only asked Monday to Friday (HabitDetailCheck's "Weekdays only"). */
    val weekdaysOnly: Boolean = false,
) {
    /** Whether this step is part of [day] (local midnight): weekday-only steps sit out weekends. */
    fun appliesOn(day: Long): Boolean =
        !weekdaysOnly || java.time.Instant.ofEpochMilli(day).atZone(java.time.ZoneId.systemDefault()).dayOfWeek.value <= 5
}

/** The steps asked on [day]; weekday-only steps drop out on weekends. */
fun stepsFor(json: String?, day: Long): List<HabitStep> = decodeSteps(json, forDay = day).filter { it.appliesOn(day) }

fun encodeSteps(steps: List<HabitStep>): String {
    if (steps.isEmpty()) return "[]"
    val arr = org.json.JSONArray()
    steps.forEach { s ->
        val o = org.json.JSONObject()
        o.put("title", s.title)
        o.put("done", s.done)
        if (s.lastDoneDay != null) o.put("lastDoneDay", s.lastDoneDay)
        if (s.reminderMinutes != null) o.put("reminderMinutes", s.reminderMinutes)
        if (s.weekdaysOnly) o.put("weekdaysOnly", true)
        arr.put(o)
    }
    return arr.toString()
}

fun decodeSteps(json: String?, forDay: Long? = null): List<HabitStep> {
    if (json.isNullOrBlank() || json == "[]") return emptyList()
    return try {
        val arr = org.json.JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val t = o.optString("title", "").trim()
            if (t.isEmpty()) null else {
                val done = o.optBoolean("done", false)
                val lastDoneDay = if (o.has("lastDoneDay") && !o.isNull("lastDoneDay")) o.optLong("lastDoneDay", 0L).takeIf { it > 0L } else null
                val reminderMinutes = if (o.has("reminderMinutes") && !o.isNull("reminderMinutes")) o.optInt("reminderMinutes").takeIf { it in 0..1439 } else null
                val effectiveDone = if (forDay != null && lastDoneDay != null && lastDoneDay < forDay) {
                    false
                } else {
                    done
                }
                HabitStep(
                    title = t,
                    done = effectiveDone,
                    lastDoneDay = lastDoneDay,
                    reminderMinutes = reminderMinutes,
                    weekdaysOnly = o.optBoolean("weekdaysOnly", false),
                )
            }
        }
    } catch (_: Exception) { emptyList() }
}

// ── Task checklists ──────────────────────────────────────────────────────
// Same storage philosophy as habits.stepsJson: a lightweight JSON column that
// travels inside the parent row through save/export/restore untouched. Items
// are capped well above the habit-step limit because shopping lists run long.

/** Maximum items in one task checklist. */
const val MAX_CHECKLIST_ITEMS = 30

/**
 * Sentinel for "checklist feature is ON but has no items yet" — written by the
 * editor switch so a freshly-enabled task still shows the quick-add teaser on
 * its card. decodeChecklist skips it (no title), export round-trips it
 * opaquely, and no schema change is needed.
 */
const val CHECKLIST_ENABLED_EMPTY = "[{\"enabled\":true}]"

/** True when the checklist feature is present: has items, or flagged enabled-empty. */
fun hasChecklistFeature(json: String?): Boolean {
    if (decodeChecklist(json).isNotEmpty()) return true
    return json != null && json.contains("\"enabled\"")
}

/** Maximum characters per checklist item title. */
const val MAX_CHECKLIST_TITLE_LENGTH = 80

data class ChecklistItem(
    val title: String,
    val done: Boolean = false,
    /** Epoch ms when the item was ticked; null while open. Captured from v1 so
     *  future sorting/analytics never require a JSON schema migration. */
    val completedAt: Long? = null,
)

fun encodeChecklist(items: List<ChecklistItem>): String {
    if (items.isEmpty()) return "[]"
    val arr = org.json.JSONArray()
    items.forEach { item ->
        val o = org.json.JSONObject()
        o.put("title", item.title)
        o.put("done", item.done)
        if (item.completedAt != null) o.put("completedAt", item.completedAt)
        arr.put(o)
    }
    return arr.toString()
}

/** Tolerant decoder: blank/"[]"/corrupt JSON all degrade to an empty list,
 *  mirroring [decodeSteps] — a bad cell must hide the feature, never crash. */
fun decodeChecklist(json: String?): List<ChecklistItem> {
    if (json.isNullOrBlank() || json == "[]") return emptyList()
    return try {
        val arr = org.json.JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val t = o.optString("title", "").trim()
            if (t.isEmpty()) {
                null
            } else {
                ChecklistItem(
                    title = t,
                    done = o.optBoolean("done", false),
                    completedAt = if (o.has("completedAt") && !o.isNull("completedAt")) o.optLong("completedAt") else null,
                )
            }
        }
    } catch (_: Exception) { emptyList() }
}

/**
 * Where the item a screen or widget showed is now: [index] as drawn if it
 * still reads [title], else the first item with that title; -1 if it's gone.
 */
fun checklistPlace(items: List<ChecklistItem>, index: Int, title: String): Int =
    if (items.getOrNull(index)?.title == title) index else items.indexOfFirst { it.title == title }

/** What the task widget's + did with a name ([Repository.addToList]), for the sheet's one line. */
data class ListAdd(val kind: Kind, val title: String) {
    enum class Kind { ADDED, BACK, ALREADY, FULL, NONE }

    /** "Added Butter" · "Eggs is back on the list" · "Milk is already on the list" · "" */
    val words: String get() = when (kind) {
        Kind.ADDED -> "Added $title"
        Kind.BACK -> "$title is back on the list"
        Kind.ALREADY -> "$title is already on the list"
        Kind.FULL -> "The list is full at $MAX_CHECKLIST_ITEMS. Clear some done first."
        Kind.NONE -> ""
    }
}

/** (doneCount, totalCount) for chips and headers. */
fun checklistProgress(items: List<ChecklistItem>): Pair<Int, Int> =
    items.count { it.done } to items.size

@Entity(
    tableName = "habits",
    indices = [Index(value = ["sortOrder"]), Index(value = ["deleted"]), Index(value = ["pausedAt"])],
)
data class HabitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val icon: String = "meditation",
    val frequencyMode: Int = FrequencyMode.DAILY.ordinal,
    val weekdays: String = "1,2,3,4,5",
    val timesPerWeek: Int = 3,
    val timesPerMonth: Int = 10,
    val intervalDays: Int = 2,
    val trackingMode: Int = TrackingMode.DONE.ordinal,
    val target: Double = 1.0,
    val unit: String = "",
    val reminderMinutes: Int? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Soft-delete: keeps completions/sessions so history survives in Effort. */
    val deleted: Boolean = false,
    /** Accent color key; "auto" = stable palette assignment from habit id. */
    val colorKey: String = "auto",
    /** Sub-task hierarchy: JSON array of {title,done}. Default "[]" so v3→v4 migration is safe. */
    val stepsJson: String = "[]",
    /** Epoch ms when habit was paused, or null if active. Paused habits hide from Today. */
    val pausedAt: Long? = null,
    /** Local midnight of the day a paused habit comes back on its own, or null
     *  for "until I resume it". */
    val resumeAt: Long? = null,
    /** Manual display ordering; lower values appear first. */
    val sortOrder: Int = 0,
    /** Life-area category (legacy, preserved for schema compat; tags now replace this). */
    val category: String = "",
    /** Accumulating count vs Targeted count. Only meaningful when trackingMode == COUNT. */
    val countBehavior: Int = CountBehavior.TARGETED.ordinal,
    /** Optional unit label for accumulating habits, e.g. "problems", "pages", "reps". */
    val unitLabel: String? = null,
    /** Optional tag ID for auto-incrementing when a task with this tag is completed. */
    val linkedTagId: Long? = null,
    /** Smart distributed reminders configuration JSON for pacing counter habits across the day. */
    val distributedReminderJson: String? = null,
    /** Where the habit sits in the day, a [PlanKind] ordinal. The plan that scores a
     *  given day lives in habit_plan_versions; these columns are the current plan. */
    val planKind: Int = PlanKind.ANYTIME.ordinal,
    /** Unused since Room v28, always null: Android 12 can't drop a column. */
    @androidx.room.ColumnInfo(name = "momentId") val retiredMoment: Long? = null,
    val afterHabitId: Long? = null,
    /** Minute of day for CLOCK plans. */
    val planMinute: Int? = null,
    /** How long after the window opens a start still counts as on plan. */
    val windowMinutes: Int = DEFAULT_WINDOW_MINUTES,
    /** Bad-day minimum; at least this much is "part done". 0 = off. */
    val minimumAmount: Double = 0.0,
    val why: String = "",
    /** How Meru nudges it: 0 Quiet, 1 Normal, 2 Firm (Meru 0.2, Room v23). */
    val nudge: Int = NUDGE_NORMAL,
    /** Live defaults for reports of this activity. Null asks, "check" also ticks, "log" only logs. */
    val liveAction: String? = null,
    /** Stable report category for habits created from the Day log, even after a rename. */
    val logActivity: String? = null,
) {
    val isAccumulating: Boolean
        get() = trackingMode == TrackingMode.COUNT.ordinal && countBehavior == CountBehavior.ACCUMULATING.ordinal
}

@Entity(
    tableName = "tags",
    indices = [Index(value = ["normalizedName"], unique = true)],
)
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val normalizedName: String,
    val colorKey: String? = null,
    val icon: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "habit_tag_cross_ref",
    primaryKeys = ["habitId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = HabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["habitId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["tagId"]), Index(value = ["habitId"])],
)
data class HabitTagCrossRef(
    val habitId: Long,
    val tagId: Long,
)

@Entity(
    tableName = "task_tag_cross_ref",
    primaryKeys = ["taskId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["tagId"]), Index(value = ["taskId"])],
)
data class TaskTagCrossRef(
    val taskId: Long,
    val tagId: Long,
)

/**
 * The permanent task accomplishment record. Append-only and idempotent: one row
 * per task, written on FIRST completion (unique taskId + INSERT OR IGNORE).
 * Carries a title snapshot so deleting the task never erases the fact that it
 * was finished — the task is a container, the completed effort is the reward.
 */
@Entity(
    tableName = "task_completions",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["taskId"], unique = true),
        Index(value = ["completedAt"]),
    ],
)
data class TaskCompletionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val taskId: Long?,
    val titleSnapshot: String,
    val prioritySnapshot: Int = 1,
    val completedAt: Long,
    val detailSnapshot: String? = null,
)

/** Where a +1 came from; stored by ordinal, so new sources go on the end. */
enum class CountEventSource { MANUAL, LINKED_TASK, CORRECTION, NOTIFICATION }

@Entity(
    tableName = "count_events",
    foreignKeys = [
        ForeignKey(
            entity = HabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["habitId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceTaskId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["habitId"]),
        Index(value = ["sourceTaskId"]),
        Index(value = ["habitId", "sourceTaskId"], unique = true),
        Index(value = ["day"]),
    ],
)
data class CountEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val habitId: Long,
    val day: Long,
    val amount: Double,
    val source: Int = CountEventSource.MANUAL.ordinal,
    val sourceTaskId: Long? = null,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "habit_completions",
    indices = [
        Index(value = ["habitId", "day"], unique = true),
        Index(value = ["day"]),
    ],
)
data class CompletionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val habitId: Long,
    val day: Long,
    val value: Double = 1.0,
    val createdAt: Long = System.currentTimeMillis(),
    /** Entered for a day already past when it was written. */
    val loggedLater: Boolean = false,
)

enum class EffortSource { TIMER, MANUAL, CHECKIN }

/**
 * The permanent practice record. Append-only: one row per real effort event
 * (timed session, manual log, or simple check-in). Stores title/icon snapshots
 * so a deleted habit's effort stays visible in Practice forever — the habit
 * is a container, the effort is the reward.
 */
@Entity(
    tableName = "effort_sessions",
    indices = [Index(value = ["habitId"]), Index(value = ["day"])],
)
data class EffortSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val habitId: Long?,
    val habitTitle: String,
    val habitIcon: String,
    val day: Long,
    val startedAt: Long,
    val endedAt: Long,
    /** Tracked minutes (timer sessions and MINUTES-mode logs); 0 for pure check-ins. */
    val minutes: Double = 0.0,
    val source: Int = EffortSource.CHECKIN.ordinal,
    /** Optional user note captured at session completion. */
    val note: String = "",
    /** Entered for a day already past when it was written. */
    val loggedLater: Boolean = false,
)
