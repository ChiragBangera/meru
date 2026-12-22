package com.chiraglabs.meru.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ExportPayload(
    val exportedAt: Long = System.currentTimeMillis(),
    val habits: List<HabitEntity>,
    /** Daily habit completion rows (streak source) — backed up since v6.1. */
    val completions: List<CompletionEntity> = emptyList(),
    val sessions: List<EffortSessionEntity>,
    val tasks: List<TaskEntity>,
    val tags: List<TagEntity> = emptyList(),
    val habitTags: List<HabitTagCrossRef> = emptyList(),
    val taskTags: List<TaskTagCrossRef> = emptyList(),
    val countEvents: List<CountEventEntity> = emptyList(),
    /** The permanent task accomplishment logbook — backed up since v6.1. */
    val taskCompletions: List<TaskCompletionEntity> = emptyList(),
    /** Plans and moments — backed up since format 8. Null = the file predates
     *  them, and restore fills in what the v18 migration would have. */
    val moments: List<MomentEntity>? = null,
    val planVersions: List<HabitPlanVersionEntity>? = null,
    val planOverrides: List<PlanOverrideEntity> = emptyList(),
    val restDays: List<RestDayEntity> = emptyList(),
    /** Null = the file predates weekly focus; restore keeps what is on the device. */
    val weeklyFocus: List<WeeklyFocusEntity>? = null,
    /** Board stages — backed up since format 9. Null = the file predates them. */
    val stages: List<StageEntity>? = null,
    /** Links saved for a practice — backed up since format 10. */
    val savedLinks: List<SavedLinkEntity>? = null,
    /** The day log and notes, backed up since format 13. Null = the file predates them; restore keeps the device's. */
    val dayLog: List<DayLogEntity>? = null,
    val notes: List<NoteEntity>? = null,
)

object DataExporter {

    /**
     * Backup format version (independent of the Room schema version).
     * v7 restores day fields snapped to local midnight so a backup moved
     * across timezones still joins streak/heatmap lookups.
     * v8 adds moments, plan versions, overrides, rest days, weekly focus and
     * the Room v18 columns (habit plans, task stages, loggedLater).
     * v9 adds the named Board stages (Room v21).
     * v10 adds links saved for a practice (Room v22).
     * v11 adds how Meru nudges each habit and task (Room v23).
     * v12 adds tasks that never end (Room v24).
     * v13 adds reminders before a task's time, the day log and notes (Room v25).
     * v14 adds a task's planned time and whether a one-day time rings (Room v27).
     */
    const val BACKUP_FORMAT_VERSION = 14

    /** Every array section [toJson] can write. At least one must exist for a
     *  file to be considered a Meru backup. */
    private val BACKUP_SECTIONS = listOf(
        "habits",
        "habit_completions",
        "effort_sessions",
        "tasks",
        "tags",
        "habit_tags",
        "task_tags",
        "count_events",
        "task_completions",
        "moments",
        "habit_plan_versions",
        "plan_overrides",
        "rest_days",
        "weekly_focus",
        "stages",
        "saved_links",
        "day_log",
        "notes",
    )

    /**
     * Gate for the destructive restore path. A file is a Meru backup only
     * when it parses, carries a supported integer `version`, and exposes at
     * least one known section array. Without this, any unrelated valid JSON
     * (`{}`, `{"foo":1}`) would pass [parseJson] as an empty payload and wipe
     * every table on restore.
     */
    fun isMeruBackup(json: String): Boolean = try {
        val root = JSONObject(json)
        val version = if (root.has("version")) root.optInt("version", -1) else -1
        version in 1..BACKUP_FORMAT_VERSION && BACKUP_SECTIONS.any { root.optJSONArray(it) != null }
    } catch (_: Exception) {
        false
    }

    private val isoFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME

    private fun formatIso(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis)
            .atZone(ZoneId.systemDefault())
            .format(isoFormatter)

    fun toJson(payload: ExportPayload): String {
        val root = JSONObject()
        root.put("version", BACKUP_FORMAT_VERSION)
        root.put("exportedAt", formatIso(payload.exportedAt))

        val habitsArr = JSONArray()
        payload.habits.forEach { h ->
            val o = JSONObject()
            o.put("id", h.id)
            o.put("title", h.title)
            o.put("icon", h.icon)
            o.put("category", h.category)
            o.put("trackingMode", h.trackingMode)
            o.put("countBehavior", h.countBehavior)
            o.put("unitLabel", h.unitLabel ?: JSONObject.NULL)
            o.put("liveAction", h.liveAction ?: JSONObject.NULL)
            o.put("logActivity", h.logActivity ?: JSONObject.NULL)
            o.put("linkedTagId", h.linkedTagId ?: JSONObject.NULL)
            o.put("target", h.target)
            o.put("unit", h.unit)
            o.put("frequencyMode", h.frequencyMode)
            o.put("weekdays", h.weekdays)
            o.put("timesPerWeek", h.timesPerWeek)
            o.put("timesPerMonth", h.timesPerMonth)
            o.put("intervalDays", h.intervalDays)
            o.put("reminderMinutes", h.reminderMinutes ?: JSONObject.NULL)
            o.put("distributedReminderJson", h.distributedReminderJson ?: JSONObject.NULL)
            o.put("stepsJson", h.stepsJson)
            o.put("sortOrder", h.sortOrder)
            o.put("colorKey", h.colorKey)
            o.put("pausedAt", h.pausedAt?.let { formatIso(it) } ?: JSONObject.NULL)
            o.put("resumeAt", h.resumeAt?.let { formatIso(it) } ?: JSONObject.NULL)
            o.put("deleted", h.deleted)
            o.put("createdAt", formatIso(h.createdAt))
            o.put("planKind", h.planKind)
            o.put("momentId", h.momentId ?: JSONObject.NULL)
            o.put("afterHabitId", h.afterHabitId ?: JSONObject.NULL)
            o.put("planMinute", h.planMinute ?: JSONObject.NULL)
            o.put("windowMinutes", h.windowMinutes)
            o.put("minimumAmount", h.minimumAmount)
            o.put("why", h.why)
            o.put("nudge", h.nudge)
            habitsArr.put(o)
        }
        root.put("habits", habitsArr)

        val sessionsArr = JSONArray()
        payload.sessions.forEach { s ->
            val o = JSONObject()
            o.put("id", s.id)
            o.put("habitId", s.habitId ?: JSONObject.NULL)
            o.put("habitTitle", s.habitTitle)
            o.put("habitIcon", s.habitIcon)
            o.put("day", formatIso(s.day))
            o.put("startedAt", formatIso(s.startedAt))
            o.put("endedAt", formatIso(s.endedAt))
            o.put("minutes", s.minutes)
            o.put("source", s.source)
            o.put("note", s.note)
            o.put("loggedLater", s.loggedLater)
            sessionsArr.put(o)
        }
        root.put("effort_sessions", sessionsArr)

        val tasksArr = JSONArray()
        payload.tasks.forEach { t ->
            val o = JSONObject()
            o.put("id", t.id)
            o.put("title", t.title)
            o.put("notes", t.notes)
            o.put("dueAt", t.dueAt?.let { formatIso(it) } ?: JSONObject.NULL)
            o.put("allDay", t.allDay)
            o.put("priority", t.priority)
            o.put("sortOrder", t.sortOrder)
            o.put("done", t.done)
            o.put("completedAt", t.completedAt?.let { formatIso(it) } ?: JSONObject.NULL)
            o.put("reminderEnabled", t.reminderEnabled)
            o.put("checklistJson", t.checklistJson)
            o.put("isPinned", t.isPinned)
            o.put("createdAt", formatIso(t.createdAt))
            o.put("updatedAt", formatIso(t.updatedAt))
            o.put("stage", t.stage)
            o.put("durationMinutes", t.durationMinutes ?: JSONObject.NULL)
            o.put("remindBefore", t.remindBefore ?: JSONObject.NULL)
            o.put("recurrence", t.recurrence ?: JSONObject.NULL)
            o.put("recurAfterDays", t.recurAfterDays ?: JSONObject.NULL)
            o.put("nudge", t.nudge)
            o.put("neverEnds", t.neverEnds)
            o.put("plannedDay", t.plannedDay?.let { java.time.LocalDate.ofEpochDay(it).toString() } ?: JSONObject.NULL)
            o.put("plannedMinute", t.plannedMinute ?: JSONObject.NULL)
            o.put("plannedMinutes", t.plannedMinutes ?: JSONObject.NULL)
            o.put("plannedRemind", t.plannedRemind)
            tasksArr.put(o)
        }
        root.put("tasks", tasksArr)

        val tagsArr = JSONArray()
        payload.tags.forEach { tag ->
            val o = JSONObject()
            o.put("id", tag.id)
            o.put("name", tag.name)
            o.put("normalizedName", tag.normalizedName)
            o.put("colorKey", tag.colorKey ?: JSONObject.NULL)
            o.put("icon", tag.icon ?: JSONObject.NULL)
            o.put("createdAt", formatIso(tag.createdAt))
            tagsArr.put(o)
        }
        root.put("tags", tagsArr)

        val habitTagsArr = JSONArray()
        payload.habitTags.forEach { ht ->
            val o = JSONObject()
            o.put("habitId", ht.habitId)
            o.put("tagId", ht.tagId)
            habitTagsArr.put(o)
        }
        root.put("habit_tags", habitTagsArr)

        val taskTagsArr = JSONArray()
        payload.taskTags.forEach { tt ->
            val o = JSONObject()
            o.put("taskId", tt.taskId)
            o.put("tagId", tt.tagId)
            taskTagsArr.put(o)
        }
        root.put("task_tags", taskTagsArr)

        val countEventsArr = JSONArray()
        payload.countEvents.forEach { ce ->
            val o = JSONObject()
            o.put("id", ce.id)
            o.put("habitId", ce.habitId)
            o.put("day", formatIso(ce.day))
            o.put("amount", ce.amount)
            o.put("source", ce.source)
            o.put("sourceTaskId", ce.sourceTaskId ?: JSONObject.NULL)
            o.put("note", ce.note)
            o.put("createdAt", formatIso(ce.createdAt))
            countEventsArr.put(o)
        }
        root.put("count_events", countEventsArr)

        val completionsArr = JSONArray()
        payload.completions.forEach { c ->
            val o = JSONObject()
            o.put("id", c.id)
            o.put("habitId", c.habitId)
            o.put("day", formatIso(c.day))
            o.put("value", c.value)
            o.put("createdAt", formatIso(c.createdAt))
            o.put("loggedLater", c.loggedLater)
            completionsArr.put(o)
        }
        root.put("habit_completions", completionsArr)

        val taskCompletionsArr = JSONArray()
        payload.taskCompletions.forEach { tc ->
            val o = JSONObject()
            o.put("id", tc.id)
            o.put("taskId", tc.taskId ?: JSONObject.NULL)
            o.put("titleSnapshot", tc.titleSnapshot)
            o.put("prioritySnapshot", tc.prioritySnapshot)
            o.put("completedAt", formatIso(tc.completedAt))
            o.put("detailSnapshot", tc.detailSnapshot ?: JSONObject.NULL)
            taskCompletionsArr.put(o)
        }
        root.put("task_completions", taskCompletionsArr)

        root.put(
            "moments",
            JSONArray().apply {
                payload.moments.orEmpty().forEach { m ->
                    put(
                        JSONObject()
                            .put("id", m.id)
                            .put("name", m.name)
                            .put("minuteOfDay", m.minuteOfDay)
                            .put("sortOrder", m.sortOrder),
                    )
                }
            },
        )
        root.put(
            "habit_plan_versions",
            JSONArray().apply {
                payload.planVersions.orEmpty().forEach { v ->
                    put(
                        JSONObject()
                            .put("id", v.id)
                            .put("habitId", v.habitId)
                            .put("fromDay", formatIso(v.fromDay))
                            .put("planKind", v.planKind)
                            .put("momentId", v.momentId ?: JSONObject.NULL)
                            .put("afterHabitId", v.afterHabitId ?: JSONObject.NULL)
                            .put("planMinute", v.planMinute ?: JSONObject.NULL)
                            .put("windowMinutes", v.windowMinutes),
                    )
                }
            },
        )
        root.put(
            "plan_overrides",
            JSONArray().apply {
                payload.planOverrides.forEach { po ->
                    put(
                        JSONObject()
                            .put("id", po.id)
                            .put("habitId", po.habitId)
                            .put("day", formatIso(po.day))
                            .put("minute", po.minute)
                            .put("durationMinutes", po.durationMinutes)
                            .put("extra", po.extra)
                            .put("remind", po.remind),
                    )
                }
            },
        )
        root.put(
            "rest_days",
            JSONArray().apply {
                payload.restDays.forEach { r ->
                    put(
                        JSONObject()
                            .put("id", r.id)
                            .put("day", formatIso(r.day))
                            .put("habitId", r.habitId ?: JSONObject.NULL),
                    )
                }
            },
        )
        root.put(
            "weekly_focus",
            JSONArray().apply {
                payload.weeklyFocus.orEmpty().forEach { w ->
                    put(JSONObject().put("weekStart", formatIso(w.weekStart)).put("text", w.text))
                }
            },
        )
        root.put(
            "stages",
            JSONArray().apply {
                payload.stages.orEmpty().forEach { st ->
                    put(
                        JSONObject()
                            .put("id", st.id)
                            .put("name", st.name)
                            .put("colorKey", st.colorKey)
                            .put("sortOrder", st.sortOrder),
                    )
                }
            },
        )
        root.put(
            "saved_links",
            JSONArray().apply {
                payload.savedLinks.orEmpty().forEach { l ->
                    put(
                        JSONObject()
                            .put("id", l.id)
                            .put("habitId", l.habitId)
                            .put("title", l.title)
                            .put("url", l.url)
                            .put("savedAt", formatIso(l.savedAt))
                            .put("doneAt", l.doneAt?.let { formatIso(it) } ?: JSONObject.NULL),
                    )
                }
            },
        )
        payload.dayLog?.let { log ->
            root.put("day_log", JSONArray().apply {
                log.forEach { e ->
                    put(JSONObject().put("id", e.id).put("kind", e.kind).put("at", formatIso(e.at)).put("label", e.label)
                        .put("sessionId", e.sessionId ?: JSONObject.NULL).put("what", e.what).put("timeGiven", e.timeGiven).put("createdAt", formatIso(e.createdAt)))
                }
            })
        }
        payload.notes?.let { notes ->
            root.put("notes", JSONArray().apply {
                notes.forEach { n ->
                    put(JSONObject().put("id", n.id).put("text", n.text).put("habitId", n.habitId ?: JSONObject.NULL)
                        .put("taskId", n.taskId ?: JSONObject.NULL).put("createdAt", formatIso(n.createdAt)))
                }
            })
        }

        return root.toString(2)
    }

    /** A habit from before Meru: Quiet when nothing reminded (no reminder, not paced, no step alert), else Normal (as MIGRATION_22_23). */
    fun legacyNudge(h: HabitEntity): Int {
        val paced = decodeDistributedReminders(h.distributedReminderJson)?.enabled == true
        val stepAlert = decodeSteps(h.stepsJson).any { it.reminderMinutes != null }
        return if (h.reminderMinutes == null && !paced && !stepAlert) NUDGE_QUIET else NUDGE_NORMAL
    }

    fun toCsvFiles(payload: ExportPayload): Map<String, String> {
        val habitsCsv = buildString {
            appendLine("id,title,icon,category,tracking_mode,count_behavior,unit_label,linked_tag_id,target,unit,frequency_mode,weekdays,times_per_week,times_per_month,interval_days,reminder_minutes,distributed_reminder_json,steps_json,sort_order,color_key,paused_at,deleted,created_at,plan_kind,moment_id,after_habit_id,plan_minute,window_minutes,minimum_amount,why,nudge")
            payload.habits.forEach { h ->
                appendLine(
                    listOf(
                        h.id,
                        escapeCsv(h.title),
                        escapeCsv(h.icon),
                        escapeCsv(h.category),
                        h.trackingMode,
                        h.countBehavior,
                        escapeCsv(h.unitLabel ?: ""),
                        h.linkedTagId ?: "",
                        h.target,
                        escapeCsv(h.unit),
                        h.frequencyMode,
                        escapeCsv(h.weekdays),
                        h.timesPerWeek,
                        h.timesPerMonth,
                        h.intervalDays,
                        h.reminderMinutes ?: "",
                        escapeCsv(h.distributedReminderJson ?: ""),
                        escapeCsv(h.stepsJson),
                        h.sortOrder,
                        h.colorKey,
                        h.pausedAt?.let { formatIso(it) } ?: "",
                        h.deleted,
                        formatIso(h.createdAt),
                        h.planKind,
                        h.momentId ?: "",
                        h.afterHabitId ?: "",
                        h.planMinute ?: "",
                        h.windowMinutes,
                        h.minimumAmount,
                        escapeCsv(h.why),
                        h.nudge,
                    ).joinToString(","),
                )
            }
        }

        val sessionsCsv = buildString {
            appendLine("id,habit_id,habit_title,habit_icon,day,started_at,ended_at,minutes,source,note,logged_later")
            payload.sessions.forEach { s ->
                appendLine(
                    listOf(
                        s.id,
                        s.habitId ?: "",
                        escapeCsv(s.habitTitle),
                        escapeCsv(s.habitIcon),
                        formatIso(s.day),
                        formatIso(s.startedAt),
                        formatIso(s.endedAt),
                        s.minutes,
                        s.source,
                        escapeCsv(s.note),
                        s.loggedLater,
                    ).joinToString(","),
                )
            }
        }

        val tasksCsv = buildString {
            appendLine("id,title,notes,due_at,all_day,priority,done,completed_at,checklist_json,created_at,sort_order,reminder_enabled,is_pinned,updated_at,stage,duration_minutes,recurrence,recur_after_days,nudge,never_ends,planned_day,planned_minute,planned_minutes")
            payload.tasks.forEach { t ->
                appendLine(
                    listOf(
                        t.id,
                        escapeCsv(t.title),
                        escapeCsv(t.notes),
                        t.dueAt?.let { formatIso(it) } ?: "",
                        t.allDay,
                        t.priority,
                        t.done,
                        t.completedAt?.let { formatIso(it) } ?: "",
                        escapeCsv(t.checklistJson),
                        formatIso(t.createdAt),
                        t.sortOrder,
                        t.reminderEnabled,
                        t.isPinned,
                        formatIso(t.updatedAt),
                        t.stage,
                        t.durationMinutes ?: "",
                        escapeCsv(t.recurrence ?: ""),
                        t.recurAfterDays ?: "",
                        t.nudge,
                        t.neverEnds,
                        t.plannedDay?.let { java.time.LocalDate.ofEpochDay(it) } ?: "",
                        t.plannedMinute ?: "",
                        t.plannedMinutes ?: "",
                    ).joinToString(","),
                )
            }
        }

        val tagsCsv = buildString {
            appendLine("id,name,normalized_name,color_key,icon,created_at")
            payload.tags.forEach { tag ->
                appendLine(
                    listOf(
                        tag.id,
                        escapeCsv(tag.name),
                        escapeCsv(tag.normalizedName),
                        tag.colorKey ?: "",
                        escapeCsv(tag.icon ?: ""),
                        formatIso(tag.createdAt),
                    ).joinToString(","),
                )
            }
        }

        val countEventsCsv = buildString {
            appendLine("id,habit_id,day,amount,source,source_task_id,note,created_at")
            payload.countEvents.forEach { ce ->
                appendLine(
                    listOf(
                        ce.id,
                        ce.habitId,
                        formatIso(ce.day),
                        ce.amount,
                        ce.source,
                        ce.sourceTaskId ?: "",
                        escapeCsv(ce.note),
                        formatIso(ce.createdAt),
                    ).joinToString(","),
                )
            }
        }

        val habitCompletionsCsv = buildString {
            appendLine("id,habit_id,day,value,created_at,logged_later")
            payload.completions.forEach { c ->
                appendLine(
                    listOf(
                        c.id,
                        c.habitId,
                        formatIso(c.day),
                        c.value,
                        formatIso(c.createdAt),
                        c.loggedLater,
                    ).joinToString(","),
                )
            }
        }

        val taskCompletionsCsv = buildString {
            appendLine("id,task_id,title_snapshot,priority_snapshot,completed_at,detail_snapshot")
            payload.taskCompletions.forEach { tc ->
                appendLine(
                    listOf(
                        tc.id,
                        tc.taskId ?: "",
                        escapeCsv(tc.titleSnapshot),
                        tc.prioritySnapshot,
                        formatIso(tc.completedAt),
                        escapeCsv(tc.detailSnapshot ?: ""),
                    ).joinToString(","),
                )
            }
        }

        val habitTagsCsv = buildString {
            appendLine("habit_id,tag_id")
            payload.habitTags.forEach { ht ->
                appendLine("${ht.habitId},${ht.tagId}")
            }
        }

        val taskTagsCsv = buildString {
            appendLine("task_id,tag_id")
            payload.taskTags.forEach { tt ->
                appendLine("${tt.taskId},${tt.tagId}")
            }
        }

        return mapOf(
            "habits.csv" to habitsCsv,
            "habit_completions.csv" to habitCompletionsCsv,
            "effort_sessions.csv" to sessionsCsv,
            "tasks.csv" to tasksCsv,
            "tags.csv" to tagsCsv,
            "habit_tags.csv" to habitTagsCsv,
            "task_tags.csv" to taskTagsCsv,
            "count_events.csv" to countEventsCsv,
            "task_completions.csv" to taskCompletionsCsv,
        )
    }

    private fun escapeCsv(value: String): String {
        // Spreadsheet formula injection: user text starting with =, +, -, @,
        // tab or CR is executed as a formula by Excel/Sheets. Prefix with an
        // apostrophe so it imports as inert text.
        val leading = value.firstOrNull()
        val guarded = if (leading == '=' || leading == '+' || leading == '-' ||
            leading == '@' || leading == '\t' || leading == '\r'
        ) {
            "'$value"
        } else {
            value
        }
        return if (guarded.contains(",") || guarded.contains("\"") ||
            guarded.contains("\n") || guarded.contains("\r")
        ) {
            "\"" + guarded.replace("\"", "\"\"") + "\""
        } else {
            guarded
        }
    }

    // ── Import ──────────────────────────────────────────────────────────

    private fun parseMillis(o: JSONObject, key: String): Long = try {
        java.time.OffsetDateTime.parse(o.getString(key)).toInstant().toEpochMilli()
    } catch (_: Exception) {
        o.optLong(key)
    }

    private fun optMillis(o: JSONObject, key: String): Long? =
        if (o.isNull(key)) null else try {
            java.time.OffsetDateTime.parse(o.getString(key)).toInstant().toEpochMilli()
        } catch (_: Exception) {
            o.optLong(key).takeIf { it != 0L }
        }

    /**
     * Snaps a restored day boundary to local midnight. Day fields are
     * exported as instants with the writer's UTC offset; restoring the raw
     * instant on a device in another timezone would land off-midnight and
     * break day-equality joins (streaks, heatmap, today's progress).
     */
    fun normalizeDay(epochMillis: Long): Long = try {
        val zone = ZoneId.systemDefault()
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
    } catch (_: Exception) {
        epochMillis
    }

    /**
     * Parses a backup produced by [toJson]. Tolerant of older files: any
     * missing section simply yields an empty list. Throws on structurally
     * invalid JSON — callers treat that as "not a Meru backup".
     */
    fun parseJson(json: String): ExportPayload {
        val root = JSONObject(json)
        // Restore is a destructive full replace: an unrelated JSON file (or
        // "{}") would otherwise parse as an empty backup and wipe every table.
        // Every Meru export, old or new, carries both of these arrays.
        require(root.optJSONArray("habits") != null && root.optJSONArray("tasks") != null) {
            "Not a Meru backup"
        }

        fun <T> listOrNull(key: String, map: (JSONObject) -> T): List<T>? {
            val arr = root.optJSONArray(key) ?: return null
            return (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let {
                    try { map(it) } catch (_: Exception) { null }
                }
            }
        }

        fun <T> list(key: String, map: (JSONObject) -> T): List<T> = listOrNull(key, map).orEmpty()

        fun optIntOrNull(o: JSONObject, key: String): Int? =
            if (!o.has(key) || o.isNull(key)) null else o.optInt(key)

        fun optLongOrNull(o: JSONObject, key: String): Long? =
            if (!o.has(key) || o.isNull(key)) null else o.optLong(key)

        val habits = list("habits") { o ->
            HabitEntity(
                id = o.getLong("id"),
                title = o.getString("title"),
                icon = o.optString("icon", "meditation"),
                frequencyMode = o.optInt("frequencyMode", FrequencyMode.DAILY.ordinal),
                weekdays = o.optString("weekdays", "1,2,3,4,5"),
                timesPerWeek = o.optInt("timesPerWeek", 3),
                timesPerMonth = o.optInt("timesPerMonth", 10),
                intervalDays = o.optInt("intervalDays", 2),
                trackingMode = o.optInt("trackingMode", TrackingMode.DONE.ordinal),
                target = o.optDouble("target", 1.0),
                unit = o.optString("unit", ""),
                reminderMinutes = if (o.isNull("reminderMinutes")) null else o.optInt("reminderMinutes"),
                createdAt = parseMillis(o, "createdAt"),
                deleted = o.optBoolean("deleted", false),
                colorKey = o.optString("colorKey", "auto"),
                stepsJson = o.optString("stepsJson", "[]"),
                pausedAt = optMillis(o, "pausedAt"),
                resumeAt = optMillis(o, "resumeAt"),
                sortOrder = o.optInt("sortOrder", 0),
                category = o.optString("category", ""),
                countBehavior = o.optInt("countBehavior", CountBehavior.TARGETED.ordinal),
                unitLabel = if (o.isNull("unitLabel")) null else o.optString("unitLabel"),
                logActivity = LogTopic.byKey(o.optString("logActivity"))?.key,
                liveAction = o.optString("liveAction").takeIf { it == "check" || it == "log" },
                linkedTagId = if (o.isNull("linkedTagId")) null else o.optLong("linkedTagId"),
                distributedReminderJson = if (o.isNull("distributedReminderJson")) null else o.optString("distributedReminderJson"),
                momentId = optLongOrNull(o, "momentId"),
                afterHabitId = optLongOrNull(o, "afterHabitId"),
                planMinute = optIntOrNull(o, "planMinute"),
                windowMinutes = o.optInt("windowMinutes", DEFAULT_WINDOW_MINUTES),
                minimumAmount = o.optDouble("minimumAmount", 0.0),
                why = o.optString("why", ""),
            ).let { h ->
                // A file from before plans gets the plan and bad-day minimum the v18 migration gives.
                val m = (if (o.has("minimumAmount")) h else h.copy(minimumAmount = legacyMinimum(h)))
                    // Before Meru: Normal, or Quiet when its reminder was None, as the v23 migration does.
                    .let { if (o.has("nudge")) it.copy(nudge = o.optInt("nudge", NUDGE_NORMAL).coerceIn(NUDGE_QUIET, NUDGE_FIRM)) else it.copy(nudge = legacyNudge(it)) }
                if (o.has("planKind")) m.copy(planKind = o.optInt("planKind", PlanKind.ANYTIME.ordinal)) else withLegacyPlan(m)
            }
        }

        val completions = list("habit_completions") { o ->
            CompletionEntity(
                id = o.getLong("id"),
                habitId = o.getLong("habitId"),
                day = normalizeDay(parseMillis(o, "day")),
                value = o.optDouble("value", 1.0),
                createdAt = parseMillis(o, "createdAt"),
                loggedLater = o.optBoolean("loggedLater", false),
            )
        }

        val sessions = list("effort_sessions") { o ->
            EffortSessionEntity(
                id = o.getLong("id"),
                habitId = if (o.isNull("habitId")) null else o.optLong("habitId"),
                habitTitle = o.getString("habitTitle"),
                habitIcon = o.optString("habitIcon", "meditation"),
                day = normalizeDay(parseMillis(o, "day")),
                startedAt = parseMillis(o, "startedAt"),
                endedAt = parseMillis(o, "endedAt"),
                minutes = o.optDouble("minutes", 0.0),
                source = o.optInt("source", EffortSource.CHECKIN.ordinal),
                note = o.optString("note", ""),
                loggedLater = o.optBoolean("loggedLater", false),
            )
        }

        val tasks = list("tasks") { o ->
            TaskEntity(
                id = o.getLong("id"),
                title = o.getString("title"),
                notes = o.optString("notes", ""),
                dueAt = optMillis(o, "dueAt"),
                allDay = o.optBoolean("allDay", false),
                priority = o.optInt("priority", 1),
                sortOrder = o.optInt("sortOrder", 0),
                done = o.optBoolean("done", false),
                completedAt = optMillis(o, "completedAt"),
                reminderEnabled = o.optBoolean("reminderEnabled", false),
                checklistJson = o.optString("checklistJson", "[]"),
                isPinned = o.optBoolean("isPinned", false),
                createdAt = parseMillis(o, "createdAt"),
                updatedAt = optMillis(o, "updatedAt") ?: parseMillis(o, "createdAt"),
                durationMinutes = optIntOrNull(o, "durationMinutes"),
                remindBefore = optIntOrNull(o, "remindBefore"),
                recurrence = if (!o.has("recurrence") || o.isNull("recurrence")) null else o.optString("recurrence"),
                recurAfterDays = optIntOrNull(o, "recurAfterDays"),
                neverEnds = o.optBoolean("neverEnds", false),
            ).let { t ->
                val stage = if (o.has("stage")) o.optInt("stage", TaskStage.NEXT.ordinal) else TaskStage.NEXT.ordinal
                val nudge = if (o.has("nudge")) o.optInt("nudge", NUDGE_NORMAL).coerceIn(NUDGE_QUIET, NUDGE_NORMAL) else if (t.reminderEnabled) NUDGE_NORMAL else NUDGE_QUIET
                val day = runCatching { java.time.LocalDate.parse(o.getString("plannedDay")).toEpochDay() }.getOrNull()
                val minute = optIntOrNull(o, "plannedMinute")?.takeIf { it in 0 until 24 * 60 }
                val planned = if (day == null || minute == null) t else t.copy(plannedDay = day, plannedMinute = minute, plannedMinutes = optIntOrNull(o, "plannedMinutes"), plannedRemind = o.optBoolean("plannedRemind", false))
                planned.copy(stage = stageFor(t.done, stage), nudge = nudge)
            }
        }

        val tags = list("tags") { o ->
            TagEntity(
                id = o.getLong("id"),
                name = o.getString("name"),
                normalizedName = o.getString("normalizedName"),
                colorKey = if (o.isNull("colorKey")) null else o.optString("colorKey"),
                icon = if (o.isNull("icon")) null else o.optString("icon"),
                createdAt = parseMillis(o, "createdAt"),
            )
        }

        val habitTags = list("habit_tags") { o ->
            HabitTagCrossRef(habitId = o.getLong("habitId"), tagId = o.getLong("tagId"))
        }

        val taskTags = list("task_tags") { o ->
            TaskTagCrossRef(taskId = o.getLong("taskId"), tagId = o.getLong("tagId"))
        }

        val countEvents = list("count_events") { o ->
            CountEventEntity(
                id = o.getLong("id"),
                habitId = o.getLong("habitId"),
                day = normalizeDay(parseMillis(o, "day")),
                amount = o.getDouble("amount"),
                source = o.optInt("source", CountEventSource.MANUAL.ordinal),
                sourceTaskId = if (o.isNull("sourceTaskId")) null else o.optLong("sourceTaskId"),
                note = o.optString("note", ""),
                createdAt = parseMillis(o, "createdAt"),
            )
        }

        val taskCompletions = list("task_completions") { o ->
            TaskCompletionEntity(
                id = o.getLong("id"),
                taskId = if (o.isNull("taskId")) null else o.optLong("taskId"),
                titleSnapshot = o.getString("titleSnapshot"),
                prioritySnapshot = o.optInt("prioritySnapshot", 1),
                completedAt = parseMillis(o, "completedAt"),
                detailSnapshot = if (o.isNull("detailSnapshot")) null else o.optString("detailSnapshot"),
            )
        }

        val moments = listOrNull("moments") { o ->
            MomentEntity(
                id = o.getLong("id"),
                name = o.getString("name"),
                minuteOfDay = o.getInt("minuteOfDay"),
                sortOrder = o.optInt("sortOrder", 0),
            )
        }

        val planVersions = listOrNull("habit_plan_versions") { o ->
            HabitPlanVersionEntity(
                id = o.getLong("id"),
                habitId = o.getLong("habitId"),
                fromDay = normalizeDay(parseMillis(o, "fromDay")),
                planKind = o.optInt("planKind", PlanKind.ANYTIME.ordinal),
                momentId = optLongOrNull(o, "momentId"),
                afterHabitId = optLongOrNull(o, "afterHabitId"),
                planMinute = optIntOrNull(o, "planMinute"),
                windowMinutes = o.optInt("windowMinutes", DEFAULT_WINDOW_MINUTES),
            )
        }

        val planOverrides = list("plan_overrides") { o ->
            PlanOverrideEntity(
                id = o.getLong("id"),
                habitId = o.getLong("habitId"),
                day = normalizeDay(parseMillis(o, "day")),
                minute = o.getInt("minute"),
                durationMinutes = o.optInt("durationMinutes", 0),
                extra = o.optBoolean("extra", false),
                remind = o.optBoolean("remind", false),
            )
        }

        val restDays = list("rest_days") { o ->
            RestDayEntity(
                id = o.getLong("id"),
                day = normalizeDay(parseMillis(o, "day")),
                habitId = optLongOrNull(o, "habitId"),
            )
        }

        val weeklyFocus = listOrNull("weekly_focus") { o ->
            WeeklyFocusEntity(
                weekStart = weekStartMillis(parseMillis(o, "weekStart")),
                text = o.getString("text"),
            )
        }

        val stages = listOrNull("stages") { o ->
            StageEntity(
                id = o.getLong("id"),
                name = o.getString("name"),
                colorKey = o.optString("colorKey", "ink3"),
                sortOrder = o.optInt("sortOrder", 0),
            )
        }

        val savedLinks = listOrNull("saved_links") { o ->
            SavedLinkEntity(
                id = o.getLong("id"),
                habitId = o.getLong("habitId"),
                title = o.getString("title"),
                url = o.getString("url"),
                savedAt = parseMillis(o, "savedAt"),
                doneAt = optMillis(o, "doneAt"),
            )
        }

        return ExportPayload(
            exportedAt = try {
                java.time.OffsetDateTime.parse(root.getString("exportedAt")).toInstant().toEpochMilli()
            } catch (_: Exception) {
                System.currentTimeMillis()
            },
            habits = habits,
            completions = completions,
            sessions = sessions,
            tasks = tasks,
            tags = tags,
            habitTags = habitTags,
            taskTags = taskTags,
            countEvents = countEvents,
            taskCompletions = taskCompletions,
            moments = moments,
            planVersions = planVersions,
            planOverrides = planOverrides,
            restDays = restDays,
            weeklyFocus = weeklyFocus,
            stages = stages,
            savedLinks = savedLinks,
            dayLog = listOrNull("day_log") { o ->
                DayLogEntity(id = o.getLong("id"), kind = o.getInt("kind").coerceIn(0, DayLogKind.entries.size - 1), at = parseMillis(o, "at"),
                    sessionId = optLongOrNull(o, "sessionId"), label = o.optString("label", ""), what = o.optString("what", ""), timeGiven = o.optBoolean("timeGiven", false),
                    createdAt = parseMillis(o, "createdAt"))
            },
            notes = listOrNull("notes") { o ->
                NoteEntity(id = o.getLong("id"), text = o.getString("text"), habitId = optLongOrNull(o, "habitId"),
                    taskId = optLongOrNull(o, "taskId"), createdAt = parseMillis(o, "createdAt"))
            },
        )
    }

    private fun optLongOrNull(o: JSONObject, key: String): Long? = if (!o.has(key) || o.isNull(key)) null else o.optLong(key)
}
