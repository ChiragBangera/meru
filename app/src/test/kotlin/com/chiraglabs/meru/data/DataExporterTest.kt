package com.chiraglabs.meru.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DataExporterTest {

    @Test
    fun `toJson includes tags, cross refs, and count events in the current format`() {
        val habit = HabitEntity(
            id = 1L,
            title = "Solve LeetCode",
            trackingMode = TrackingMode.COUNT.ordinal,
            countBehavior = CountBehavior.ACCUMULATING.ordinal,
            unitLabel = "problems",
            linkedTagId = 10L,
        )
        val tag = TagEntity(id = 10L, name = "Coding", normalizedName = "coding")
        val habitTag = HabitTagCrossRef(habitId = 1L, tagId = 10L)
        val countEvent = CountEventEntity(
            id = 100L,
            habitId = 1L,
            amount = 2.0,
            source = CountEventSource.MANUAL.ordinal,
            day = 1700000000000L,
            note = "2 Hard problems",
        )

        val payload = ExportPayload(
            habits = listOf(habit),
            sessions = emptyList(),
            tasks = emptyList(),
            tags = listOf(tag),
            habitTags = listOf(habitTag),
            taskTags = emptyList(),
            countEvents = listOf(countEvent),
        )

        val jsonString = DataExporter.toJson(payload)
        val root = JSONObject(jsonString)

        assertEquals(DataExporter.BACKUP_FORMAT_VERSION, root.getInt("version"))

        val habitsArr = root.getJSONArray("habits")
        assertEquals(1, habitsArr.length())
        val habitObj = habitsArr.getJSONObject(0)
        assertEquals("Solve LeetCode", habitObj.getString("title"))
        assertEquals(CountBehavior.ACCUMULATING.ordinal, habitObj.getInt("countBehavior"))
        assertEquals("problems", habitObj.getString("unitLabel"))
        assertEquals(10L, habitObj.getLong("linkedTagId"))

        val tagsArr = root.getJSONArray("tags")
        assertEquals(1, tagsArr.length())
        assertEquals("Coding", tagsArr.getJSONObject(0).getString("name"))

        val countEventsArr = root.getJSONArray("count_events")
        assertEquals(1, countEventsArr.length())
        assertEquals(2.0, countEventsArr.getJSONObject(0).getDouble("amount"), 0.001)
    }

    @Test
    fun `toCsvFiles exports count_events and tags csvs`() {
        val habit = HabitEntity(id = 1L, title = "Reading", trackingMode = TrackingMode.COUNT.ordinal)
        val tag = TagEntity(id = 5L, name = "Books", normalizedName = "books")
        val countEvent = CountEventEntity(
            id = 50L,
            habitId = 1L,
            amount = 1.0,
            source = CountEventSource.MANUAL.ordinal,
            day = 1700000000000L,
        )

        val payload = ExportPayload(
            habits = listOf(habit),
            sessions = emptyList(),
            tasks = emptyList(),
            tags = listOf(tag),
            countEvents = listOf(countEvent),
        )

        val csvs = DataExporter.toCsvFiles(payload)
        assertTrue(csvs.containsKey("count_events.csv"))
        assertTrue(csvs.containsKey("tags.csv"))
        assertTrue(csvs["count_events.csv"]!!.contains("50,1,"))
        assertTrue(csvs["tags.csv"]!!.contains("Books"))
    }

    @Test
    fun `toCsvFiles exports habit icon, tag links, and session icons`() {
        val habit = HabitEntity(id = 2L, title = "Meditate", icon = "lotus")
        val session = EffortSessionEntity(
            id = 7L,
            habitId = 2L,
            habitTitle = "Meditate",
            habitIcon = "lotus",
            day = 1700000000000L,
            startedAt = 1700000000000L,
            endedAt = 1700000600000L,
            minutes = 10.0,
            source = EffortSource.TIMER.ordinal,
        )
        val payload = ExportPayload(
            habits = listOf(habit),
            sessions = listOf(session),
            tasks = emptyList(),
            tags = listOf(TagEntity(id = 3L, name = "Calm", normalizedName = "calm")),
            habitTags = listOf(HabitTagCrossRef(habitId = 2L, tagId = 3L)),
            taskTags = listOf(TaskTagCrossRef(taskId = 9L, tagId = 3L)),
        )
        val csvs = DataExporter.toCsvFiles(payload)
        assertTrue(csvs["habits.csv"]!!.contains("lotus"))
        assertTrue(csvs["effort_sessions.csv"]!!.startsWith("id,habit_id,habit_title,habit_icon,day,started_at,ended_at,minutes,source,note"))
        assertTrue(csvs["effort_sessions.csv"]!!.contains("lotus"))
        assertTrue(csvs.containsKey("habit_tags.csv"))
        assertTrue(csvs.containsKey("task_tags.csv"))
        assertTrue(csvs["habit_tags.csv"]!!.contains("2,3"))
        assertTrue(csvs["task_tags.csv"]!!.contains("9,3"))
    }

    @Test
    fun `parseJson snaps day fields to local midnight for timezone moves`() {
        // 1700000000000 = Tue Nov 14 2023 22:13:20 UTC — off-midnight by design.
        val offMidnight = 1700000000000L
        val json = DataExporter.toJson(
            ExportPayload(
                habits = emptyList(),
                sessions = listOf(
                    EffortSessionEntity(
                        id = 1L, habitId = 1L, habitTitle = "T", habitIcon = "i",
                        day = offMidnight, startedAt = offMidnight, endedAt = offMidnight,
                        minutes = 1.0, source = EffortSource.CHECKIN.ordinal,
                    ),
                ),
                tasks = emptyList(),
                countEvents = listOf(
                    CountEventEntity(
                        id = 1L, habitId = 1L, day = offMidnight, amount = 1.0,
                        source = CountEventSource.MANUAL.ordinal, createdAt = offMidnight,
                    ),
                ),
            ),
        )
        val parsed = DataExporter.parseJson(json)
        val expectedMidnight = DataExporter.normalizeDay(offMidnight)
        assertEquals(expectedMidnight, parsed.sessions.single().day)
        assertEquals(expectedMidnight, parsed.countEvents.single().day)
        // startedAt/endedAt are instants, not day keys — untouched.
        assertEquals(offMidnight, parsed.sessions.single().startedAt)
    }

    @Test
    fun `tasks csv carries an escaped checklist column and json round-trips it`() {
        val task = TaskEntity(
            id = 9L,
            title = "Shopping",
            checklistJson = "[{\"title\":\"Milk, whole\",\"done\":false}]",
        )
        val payload = ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = listOf(task))

        val csv = DataExporter.toCsvFiles(payload)["tasks.csv"]!!
        assertTrue(csv.startsWith("id,title,notes,due_at,all_day,priority,done,completed_at,checklist_json,created_at"))
        // The comma inside the item title forces quoting; inner quotes double.
        assertTrue(csv.contains("\"[{\"\"title\"\":\"\"Milk, whole\"\",\"\"done\"\":false}]\"")) 

        val parsed = DataExporter.parseJson(DataExporter.toJson(payload))
        assertEquals(task.checklistJson, parsed.tasks.single().checklistJson)
    }

    @Test
    fun `a reminder some minutes early survives a backup, and old backups keep at-the-time`() {
        val early = TaskEntity(id = 3L, title = "Dentist", dueAt = 1_800_000_000_000L, reminderEnabled = true, remindBefore = 10)
        val atTime = TaskEntity(id = 4L, title = "Call", dueAt = 1_800_000_000_000L, reminderEnabled = true)
        val parsed = DataExporter.parseJson(DataExporter.toJson(ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = listOf(early, atTime))))
        assertEquals(10, parsed.tasks.first { it.id == 3L }.remindBefore)
        assertEquals(null, parsed.tasks.first { it.id == 4L }.remindBefore)
    }

    @Test
    fun `a planned time survives a backup by its day and clock time, and half of one is dropped`() {
        val day = java.time.LocalDate.of(2026, 12, 22).toEpochDay()
        val planned = TaskEntity(id = 3L, title = "Pack", plannedDay = day, plannedMinute = 1335, plannedMinutes = 30, plannedRemind = true)
        val walk = PlanOverrideEntity(id = 1L, habitId = 7L, day = Schedule.startOfDayMillis(1_800_000_000_000L), minute = 1290, durationMinutes = 30, remind = true)
        val json = DataExporter.toJson(ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = listOf(planned), planOverrides = listOf(walk)))
        assertTrue(json.contains("2026-12-22"))
        val back = DataExporter.parseJson(json)
        assertEquals(planned.copy(updatedAt = 0, createdAt = 0), back.tasks.single().copy(updatedAt = 0, createdAt = 0))
        assertEquals(listOf(walk), back.planOverrides)

        fun read(change: (org.json.JSONObject) -> Unit): TaskEntity {
            val root = org.json.JSONObject(json)
            change(root.getJSONArray("tasks").getJSONObject(0))
            return DataExporter.parseJson(root.toString()).tasks.single()
        }
        val broken = listOf<(org.json.JSONObject) -> Unit>({ it.remove("plannedMinute") }, { it.remove("plannedDay") }, { it.put("plannedDay", "soon") }, { it.put("plannedMinute", 1440) })
        broken.forEach { change ->
            val t = read(change)
            assertEquals(listOf(null, null, null, false), listOf(t.plannedDay, t.plannedMinute, t.plannedMinutes, t.plannedRemind))
            assertEquals("Pack", t.title)
        }
    }

    @Test
    fun `a backup from before planned times opens without any`() {
        val root = org.json.JSONObject(DataExporter.toJson(ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = listOf(TaskEntity(id = 3L, title = "Pack", dueAt = 1_800_000_000_000L)))))
        root.put("version", 13)
        root.getJSONArray("tasks").getJSONObject(0).apply { listOf("plannedDay", "plannedMinute", "plannedMinutes", "plannedRemind").forEach { remove(it) } }
        val t = DataExporter.parseJson(root.toString()).tasks.single()
        assertEquals(1_800_000_000_000L, t.dueAt)
        assertEquals(null, t.plannedDay)
    }

    @Test
    fun `the day log and notes survive a backup, and an older file leaves them alone`() {
        val log = listOf(DayLogEntity(id = 1, kind = DayLogKind.SLEEP.ordinal, at = 1_800_000_000_000L, timeGiven = true, createdAt = 1_800_000_100_000L),
            DayLogEntity(id = 2, kind = DayLogKind.MEAL.ordinal, at = 1_800_000_500_000L, label = "lunch", what = "dal, rice", createdAt = 1_800_000_500_000L))
        val notes = listOf(NoteEntity(id = 7, text = "Plumber said Thursday", taskId = 3, createdAt = 1_800_000_000_000L))
        val parsed = DataExporter.parseJson(DataExporter.toJson(ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = emptyList(), dayLog = log, notes = notes)))
        assertEquals(log, parsed.dayLog)
        assertEquals(notes, parsed.notes)
        val older = DataExporter.parseJson(DataExporter.toJson(ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = emptyList())))
        assertEquals(null, older.dayLog)
        assertEquals(null, older.notes)
    }

    @Test
    fun `csv export neutralizes formula-leading values`() {
        val task = TaskEntity(
            id = 1L,
            title = "=HYPERLINK(\"http://evil.example\",\"click\")",
            notes = "+SUM(A1:A9)",
        )
        val atTask = TaskEntity(id = 2L, title = "@mention")
        val csv = DataExporter.toCsvFiles(
            ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = listOf(task, atTask)),
        )["tasks.csv"]!!

        assertTrue(csv.contains("'=HYPERLINK"))
        assertTrue(csv.contains("'+SUM(A1:A9)"))
        assertTrue(csv.contains("'@mention"))
    }

    @Test
    fun `csv export quotes lone carriage returns`() {
        val task = TaskEntity(id = 2L, title = "line1\rline2")
        val csv = DataExporter.toCsvFiles(
            ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = listOf(task)),
        )["tasks.csv"]!!

        assertTrue(csv.contains("\"line1\rline2\""))
    }
}
