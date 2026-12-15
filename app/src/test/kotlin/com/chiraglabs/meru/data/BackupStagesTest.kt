package com.chiraglabs.meru.data

import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Backup format 9 carries the Board's stages; an older file gets the four defaults. */
class BackupStagesTest {
    private val stages = DEFAULT_STAGES + StageEntity(id = 4L, name = "Review", colorKey = "coral", sortOrder = 3)
    private val task = TaskEntity(id = 7L, title = "Draft", stage = 4)

    private fun repo(stageDao: FakeStageDao) = Repository(
        taskDao = FakeTaskDao(),
        habitDao = FakeHabitDao(),
        effortSessionDao = FakeEffortSessionDao(),
        tagDao = FakeTagDao(),
        countEventDao = FakeCountEventDao(),
        completionDao = FakeTaskCompletionDao(),
        runInTransaction = { it() },
        stageDao = stageDao,
    )

    @Test
    fun `stages and a task in a named stage survive the round trip`() = runTest {
        val json = DataExporter.toJson(ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = listOf(task), stages = stages))
        val payload = DataExporter.parseJson(json)
        assertEquals(stages, payload.stages)
        val dao = FakeStageDao(emptyList())
        repo(dao).restoreFromPayload(payload)
        assertEquals(listOf("Next", "Doing", "Waiting", "Review", "Done"), Stages.ordered(dao.getAll()).map { it.name })
        assertEquals(4, payload.tasks.single().stage)
    }

    @Test
    fun `a format 8 file restores the four default stages`() = runTest {
        val root = JSONObject(DataExporter.toJson(ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = listOf(task.copy(stage = 1)))))
        root.put("version", 8)
        root.remove("stages")
        val payload = DataExporter.parseJson(root.toString())
        assertNull(payload.stages)
        val dao = FakeStageDao(stages)
        repo(dao).restoreFromPayload(payload)
        assertEquals(DEFAULT_STAGES, dao.getAll())
        assertEquals(1, payload.tasks.single().stage)
    }
}
