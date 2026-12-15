package com.chiraglabs.meru.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Backup format 10 carries links saved for a practice; an older file restores none. */
class BackupSavedLinksTest {
    private val links = listOf(
        SavedLinkEntity(id = 1L, habitId = 3L, title = "The 20-page rule", url = "https://example.com/20", savedAt = 1_000L),
        SavedLinkEntity(id = 2L, habitId = 3L, title = "Slow reading", url = "https://notes.example.org/s", savedAt = 2_000L, doneAt = 3_000L),
    )

    private fun repo(dao: FakeSavedLinkDao) = Repository(
        taskDao = FakeTaskDao(),
        habitDao = FakeHabitDao(),
        effortSessionDao = FakeEffortSessionDao(),
        tagDao = FakeTagDao(),
        countEventDao = FakeCountEventDao(),
        completionDao = FakeTaskCompletionDao(),
        runInTransaction = { it() },
        savedLinkDao = dao,
    )

    @Test
    fun `saved links survive the round trip, done ones included`() = runTest {
        val json = DataExporter.toJson(ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = emptyList(), savedLinks = links))
        val payload = DataExporter.parseJson(json)
        assertEquals(links, payload.savedLinks)
        val dao = FakeSavedLinkDao()
        val repo = repo(dao)
        repo.restoreFromPayload(payload)
        assertEquals(links, dao.getAll())
        assertEquals(listOf("The 20-page rule"), repo.savedLinks(3L).first().map { it.title })
    }

    @Test
    fun `a format 9 file clears saved links`() = runTest {
        val root = JSONObject(DataExporter.toJson(ExportPayload(habits = emptyList(), sessions = emptyList(), tasks = emptyList())))
        root.put("version", 9)
        root.remove("saved_links")
        assertTrue(DataExporter.isMeruBackup(root.toString()))
        val payload = DataExporter.parseJson(root.toString())
        assertNull(payload.savedLinks)
        val dao = FakeSavedLinkDao(links)
        repo(dao).restoreFromPayload(payload)
        assertEquals(emptyList<SavedLinkEntity>(), dao.getAll())
    }

    @Test
    fun `save, done, undo and delete`() = runTest {
        val dao = FakeSavedLinkDao()
        val repo = repo(dao)
        val id = repo.saveLink(4L, " Essay ", " https://example.com/e ", now = 5L)
        assertEquals("Essay", repo.savedLinks(4L).first().single().title)
        repo.setSavedLinkDone(id, 9L)
        assertEquals(0, repo.savedLinks(4L).first().size)
        repo.setSavedLinkDone(id, null)
        assertEquals(1, repo.savedLinks(4L).first().size)
        repo.saveLink(7L, "Other", "https://x.org", now = 6L)
        assertEquals(listOf(7L, 4L), repo.recentlySavedForHabitIds())
        repo.deleteSavedLink(id)
        assertEquals(listOf(7L), repo.recentlySavedForHabitIds())
    }

    @Test
    fun `site of a link`() {
        assertEquals("example.com", siteOf("https://www.example.com/20-page-rule?x=1"))
        assertEquals("notes.example.org", siteOf("notes.example.org/a"))
    }
}
