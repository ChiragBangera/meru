package com.chiraglabs.meru.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM round-trip: ExportPayload -> toJson -> parseJson must preserve
 * every field the app can restore, including nulls and epoch-millis times.
 */
class BackupRoundTripTest {

    @Test
    fun `full payload survives toJson then parseJson`() {
        val habit = HabitEntity(
            id = 7L,
            title = "Meditate",
            icon = "self_improvement",
            frequencyMode = FrequencyMode.WEEKLY.ordinal,
            weekdays = "1,3,5",
            timesPerWeek = 3,
            timesPerMonth = 12,
            intervalDays = 4,
            trackingMode = TrackingMode.COUNT.ordinal,
            target = 20.0,
            unit = "min",
            reminderMinutes = 390,
            createdAt = 1700000000000L,
            deleted = true,
            colorKey = "nord",
            stepsJson = "[{\"title\":\"Sit\",\"done\":true}]",
            pausedAt = 1700000100000L,
            sortOrder = 2,
            category = "",
            countBehavior = CountBehavior.ACCUMULATING.ordinal,
            unitLabel = "sessions",
            linkedTagId = 10L,
        )
        // Day keys are always local midnights on device; derive them via
        // startOfDayMillis so normalizeDay() on import is the identity here
        // in every runner timezone (raw instants would shift at midnight).
        val day = Schedule.startOfDayMillis(1700054400000L)
        val completion = CompletionEntity(
            id = 70L, habitId = 7L, day = day, value = 15.0, createdAt = 1700058000000L,
        )
        val session = EffortSessionEntity(
            id = 71L, habitId = 7L, habitTitle = "Meditate", habitIcon = "self_improvement",
            day = day, startedAt = 1700055000000L, endedAt = 1700060000000L,
            minutes = 8.0, source = EffortSource.CHECKIN.ordinal, note = "calm",
        )
        val task = TaskEntity(
            id = 9L, title = "Email Sam", notes = "cc boss", dueAt = 1700141400000L, allDay = false,
            priority = 3, sortOrder = 5, done = true, completedAt = 1700142000000L,
            createdAt = 1700010000000L, updatedAt = 1700142100000L, stage = TaskStage.DONE.ordinal,
        )
        val tag = TagEntity(id = 10L, name = "Admin", normalizedName = "admin", colorKey = null, icon = null, createdAt = 1700000000000L)
        val taskCompletion = TaskCompletionEntity(
            id = 91L, taskId = 9L, titleSnapshot = "Email Sam", prioritySnapshot = 3,
            completedAt = 1700142000000L, detailSnapshot = "sent",
        )
        val orphanTaskCompletion = TaskCompletionEntity(
            id = 92L, taskId = null, titleSnapshot = "Quick errand", prioritySnapshot = 1,
            completedAt = 1700143000000L, detailSnapshot = null,
        )
        val countEvent = CountEventEntity(
            id = 100L, habitId = 7L, day = day, amount = 2.5,
            source = CountEventSource.LINKED_TASK.ordinal, sourceTaskId = 9L, note = "x2", createdAt = 1700059000000L,
        )

        val payload = ExportPayload(
            exportedAt = 1700999999999L,
            habits = listOf(habit),
            completions = listOf(completion),
            sessions = listOf(session),
            tasks = listOf(task),
            tags = listOf(tag),
            habitTags = listOf(HabitTagCrossRef(habitId = 7L, tagId = 10L)),
            taskTags = listOf(TaskTagCrossRef(taskId = 9L, tagId = 10L)),
            countEvents = listOf(countEvent),
            taskCompletions = listOf(taskCompletion, orphanTaskCompletion),
        )

        val parsed = DataExporter.parseJson(DataExporter.toJson(payload))

        assertEquals(listOf(habit), parsed.habits)
        assertEquals(listOf(completion), parsed.completions)
        assertEquals(listOf(session), parsed.sessions)
        assertEquals(listOf(task), parsed.tasks)
        assertEquals(listOf(tag), parsed.tags)
        assertEquals(payload.habitTags, parsed.habitTags)
        assertEquals(payload.taskTags, parsed.taskTags)
        assertEquals(listOf(countEvent), parsed.countEvents)
        // Order preserved for the two-entry logbook.
        assertEquals(listOf(taskCompletion, orphanTaskCompletion), parsed.taskCompletions)
    }

    @Test
    fun `legacy file without completion sections parses to empty lists`() {
        val root = JSONObject()
        root.put("version", 6)
        root.put("exportedAt", "2023-11-15T10:00:00.000+05:30")
        root.put("habits", org.json.JSONArray())
        root.put("effort_sessions", org.json.JSONArray())
        root.put("tasks", org.json.JSONArray())

        val parsed = DataExporter.parseJson(root.toString())

        assertTrue(parsed.habits.isEmpty())
        assertTrue(parsed.completions.isEmpty())
        assertTrue(parsed.taskCompletions.isEmpty())
        assertTrue(parsed.countEvents.isEmpty())
    }

    @Test
    fun `garbage json throws so callers can reject it`() {
        var threw = false
        try {
            DataExporter.parseJson("this is not json")
        } catch (_: Exception) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun `valid json that is not a Meru backup is rejected before it can wipe data`() {
        for (foreign in listOf("{}", "{\"version\":7}", "{\"habits\":[]}", "{\"name\":\"other app\",\"items\":[]}")) {
            var threw = false
            try {
                DataExporter.parseJson(foreign)
            } catch (_: Exception) {
                threw = true
            }
            assertTrue("Expected rejection for $foreign", threw)
        }
    }

    @Test
    fun `task checklist survives the round trip and legacy tasks default empty`() {
        val checklisted = TaskEntity(
            id = 11L,
            title = "Shopping",
            checklistJson = "[{\"title\":\"Milk\",\"done\":true,\"completedAt\":1700142000000},{\"title\":\"Eggs\"}]",
        )
        val bare = TaskEntity(id = 12L, title = "Legacy")

        val parsed = DataExporter.parseJson(
            DataExporter.toJson(ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = listOf(checklisted, bare))),
        )

        assertEquals(checklisted.checklistJson, parsed.tasks.first().checklistJson)
        assertEquals(listOf(ChecklistItem("Milk", done = true, completedAt = 1700142000000L), ChecklistItem("Eggs")), decodeChecklist(parsed.tasks.first().checklistJson))
        assertEquals("[]", parsed.tasks.last().checklistJson)
    }

    @Test
    fun `null optional fields stay null through the round trip`() {
        val habit = HabitEntity(id = 1L, title = "No frills", reminderMinutes = null, pausedAt = null, unitLabel = null, linkedTagId = null)
        val task = TaskEntity(id = 2L, title = "Bare", dueAt = null, completedAt = null)
        val tc = TaskCompletionEntity(id = 3L, taskId = null, titleSnapshot = "Solo", completedAt = 1700000000000L, detailSnapshot = null)

        val parsed = DataExporter.parseJson(
            DataExporter.toJson(ExportPayload(habits = listOf(habit), sessions = emptyList(), tasks = listOf(task), taskCompletions = listOf(tc))),
        )

        assertNull(parsed.habits.single().reminderMinutes)
        assertNull(parsed.habits.single().pausedAt)
        assertNull(parsed.habits.single().unitLabel)
        assertNull(parsed.habits.single().linkedTagId)
        assertNull(parsed.tasks.single().dueAt)
        assertNull(parsed.tasks.single().completedAt)
        assertNull(parsed.taskCompletions.single().taskId)
        assertNull(parsed.taskCompletions.single().detailSnapshot)
    }

    @Test
    fun `unrelated valid json is rejected as a backup`() {
        // The restore path is destructive; anything that is not shaped like a
        // Meru backup must fail validation instead of wiping every table.
        assertFalse(DataExporter.isMeruBackup("{}"))
        assertFalse(DataExporter.isMeruBackup("{\"foo\":1}"))
        assertFalse(DataExporter.isMeruBackup("this is not json"))
        assertFalse(DataExporter.isMeruBackup("{\"version\":7}"))
        assertFalse(DataExporter.isMeruBackup("{\"habits\":[]}"))
        assertFalse(DataExporter.isMeruBackup("{\"version\":999,\"habits\":[]}"))
        assertFalse(DataExporter.isMeruBackup("{\"version\":0,\"habits\":[]}"))
    }

    @Test
    fun `real backups pass the restore gate`() {
        val exported = DataExporter.toJson(
            ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = emptyList()),
        )
        assertTrue(DataExporter.isMeruBackup(exported))
        // Legacy version-6 files (missing the newer sections) still restore.
        assertTrue(DataExporter.isMeruBackup("{\"version\":6,\"habits\":[]}"))
    }
}
