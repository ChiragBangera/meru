package com.chiraglabs.meru.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Backup v11 carries how Meru nudges each habit and task; older files get what the v23 migration gives. */
class BackupNudgeTest {

    private val firm = HabitEntity(id = 1L, title = "Medicine", reminderMinutes = 480, nudge = NUDGE_FIRM)
    private val quiet = HabitEntity(id = 2L, title = "Floss", reminderMinutes = 1320, nudge = NUDGE_QUIET)
    private val quietTask = TaskEntity(id = 3L, title = "Someday", reminderEnabled = true, nudge = NUDGE_QUIET)

    private fun roundTrip(p: ExportPayload) = DataExporter.parseJson(DataExporter.toJson(p))

    @Test
    fun `nudge survives the round trip`() {
        val parsed = roundTrip(ExportPayload(habits = listOf(firm, quiet), sessions = emptyList(), tasks = listOf(quietTask)))
        assertEquals(listOf(NUDGE_FIRM, NUDGE_QUIET), parsed.habits.map { it.nudge })
        assertEquals(NUDGE_QUIET, parsed.tasks.single().nudge)
    }

    @Test
    fun `a backup from before Meru gets Normal, or Quiet where the reminder was off`() {
        val noReminder = HabitEntity(id = 4L, title = "Read", reminderMinutes = null)
        val paced = HabitEntity(
            id = 5L, title = "Water", reminderMinutes = null, trackingMode = TrackingMode.COUNT.ordinal, target = 8.0,
            distributedReminderJson = encodeDistributedReminders(DistributedReminderConfig(enabled = true, startMinutes = 480, endMinutes = 1200)),
        )
        val reminded = HabitEntity(id = 6L, title = "Meditate", reminderMinutes = 400)
        val offTask = TaskEntity(id = 7L, title = "Later maybe", reminderEnabled = false)
        val onTask = TaskEntity(id = 8L, title = "Pay rent", reminderEnabled = true)
        val json = JSONObject(DataExporter.toJson(ExportPayload(habits = listOf(noReminder, paced, reminded), sessions = emptyList(), tasks = listOf(offTask, onTask))))
        json.put("version", 10)
        for (key in listOf("habits", "tasks")) {
            val arr = json.getJSONArray(key)
            for (i in 0 until arr.length()) arr.getJSONObject(i).remove("nudge")
        }
        val parsed = DataExporter.parseJson(json.toString())
        assertEquals(listOf(NUDGE_QUIET, NUDGE_NORMAL, NUDGE_NORMAL), parsed.habits.map { it.nudge })
        assertEquals(listOf(NUDGE_QUIET, NUDGE_NORMAL), parsed.tasks.map { it.nudge })
    }

    @Test
    fun `the CSV export has the nudge column`() {
        val csv = DataExporter.toCsvFiles(ExportPayload(habits = listOf(firm), sessions = emptyList(), tasks = listOf(quietTask)))
        val habits = csv.getValue("habits.csv").lines()
        assertTrue(habits[0].endsWith(",nudge"))
        assertTrue(habits[1].endsWith(",2"))
        // Never ends follows nudge (Room v24).
        val tasks = csv.getValue("tasks.csv").lines()
        assertTrue(tasks[0].endsWith(",nudge,never_ends,planned_day,planned_minute,planned_minutes"))
        assertTrue(tasks[1].endsWith(",0,false,,,"))
    }
}
