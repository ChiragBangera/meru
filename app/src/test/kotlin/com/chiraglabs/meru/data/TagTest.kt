package com.chiraglabs.meru.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagTest {

    private class Fixture {
        val taskDao = FakeTaskDao()
        val habitDao = FakeHabitDao()
        val effortDao = FakeEffortSessionDao()
        val tagDao = FakeTagDao()
        val countEventDao = FakeCountEventDao()
        val repo = Repository(taskDao, habitDao, effortDao, tagDao, countEventDao)
    }

    @Test
    fun `createOrGetTag trims and returns existing tag case-insensitively`() = runTest {
        val f = Fixture()
        val tag1 = f.repo.createOrGetTag("Health")
        assertEquals("Health", tag1.name)
        assertEquals("health", tag1.normalizedName)

        val tag2 = f.repo.createOrGetTag("  health  ")
        assertEquals(tag1.id, tag2.id)
        assertEquals("Health", tag2.name)

        val allTags = f.repo.tags.first()
        assertEquals(1, allTags.size)
    }

    @Test
    fun `renameTag updates display name and normalized name`() = runTest {
        val f = Fixture()
        val tag = f.repo.createOrGetTag("Wrk")
        f.repo.renameTag(tag.id, "Work")

        val updated = f.tagDao.getById(tag.id)
        assertNotNull(updated)
        assertEquals("Work", updated?.name)
        assertEquals("work", updated?.normalizedName)
    }

    @Test
    fun `saveHabitWithTags on a brand-new habit returns a real id and attaches tags`() = runTest {
        val f = Fixture()
        val tag = f.repo.createOrGetTag("Learning")

        // Regression (C1): new entities arrive with id = 0; the saved row id
        // must come back so tags bind to the actual habit, not id 0.
        val savedId = f.repo.saveHabitWithTags(HabitEntity(title = "Reading"), setOf(tag.id))

        assertTrue(savedId != 0L)
        assertNotNull(f.habitDao.getById(savedId))
        val attached = f.tagDao.getTagsForHabit(savedId).map { it.id }
        assertEquals(listOf(tag.id), attached)
    }

    @Test
    fun `saveTaskWithTags on a brand-new task returns a real id and attaches tags`() = runTest {
        val f = Fixture()
        val tag = f.repo.createOrGetTag("Errands")

        val savedId = f.repo.saveTaskWithTags(TaskEntity(title = "Buy rice"), setOf(tag.id))

        assertTrue(savedId != 0L)
        assertNotNull(f.taskDao.getById(savedId))
        val attached = f.tagDao.getTagsForTask(savedId).map { it.id }
        assertEquals(listOf(tag.id), attached)
    }

    @Test
    fun `renameTag refuses a name owned by another tag instead of crashing`() = runTest {
        val f = Fixture()
        val a = f.repo.createOrGetTag("Health")
        val b = f.repo.createOrGetTag("Wealth")

        val renamed = f.repo.renameTag(b.id, "health")

        assertTrue(!renamed)
        assertEquals("Wealth", f.tagDao.getById(b.id)?.name)
        assertEquals(a.id, f.tagDao.findByNormalizedName("health")?.id)
    }

    @Test
    fun `setTagsForHabit updates habit associations`() = runTest {
        val f = Fixture()
        val habit = HabitEntity(id = 10L, title = "Reading")
        f.habitDao.upsert(habit)

        val tag1 = f.repo.createOrGetTag("Learning")
        val tag2 = f.repo.createOrGetTag("Books")
        val tag3 = f.repo.createOrGetTag("Evening")

        f.repo.setTagsForHabit(habit.id, setOf(tag1.id, tag2.id))
        val habitTags1 = f.tagDao.getTagsForHabit(habit.id)
        assertEquals(listOf(tag2.id, tag1.id).sorted(), habitTags1.map { it.id }.sorted())

        // Replaces previous
        f.repo.setTagsForHabit(habit.id, setOf(tag3.id))
        val habitTags2 = f.tagDao.getTagsForHabit(habit.id)
        assertEquals(listOf(tag3.id), habitTags2.map { it.id })
    }

    @Test
    fun `setTagsForTask updates task associations`() = runTest {
        val f = Fixture()
        val task = TaskEntity(id = 20L, title = "Buy groceries")
        f.taskDao.upsert(task)

        val tag1 = f.repo.createOrGetTag("Errands")
        val tag2 = f.repo.createOrGetTag("Food")

        f.repo.setTagsForTask(task.id, setOf(tag1.id, tag2.id))
        val taskTags = f.tagDao.getTagsForTask(task.id)
        assertEquals(2, taskTags.size)
        assertTrue(taskTags.any { it.id == tag1.id })
        assertTrue(taskTags.any { it.id == tag2.id })
    }

    @Test
    fun `addTagToTasks and removeTagFromTasks perform batch operations`() = runTest {
        val f = Fixture()
        val t1 = TaskEntity(id = 1L, title = "Task 1")
        val t2 = TaskEntity(id = 2L, title = "Task 2")
        val t3 = TaskEntity(id = 3L, title = "Task 3")
        f.taskDao.upsert(t1)
        f.taskDao.upsert(t2)
        f.taskDao.upsert(t3)

        val tagWork = f.repo.createOrGetTag("Work")
        val tagUrgent = f.repo.createOrGetTag("Urgent")

        f.repo.addTagToTasks(setOf(1L, 2L, 3L), tagWork.id)
        assertEquals(3, f.tagDao.taskTags.size)

        f.repo.addTagToTasks(setOf(1L, 2L), tagUrgent.id)
        assertEquals(5, f.tagDao.taskTags.size)

        // Remove Urgent from Task 1
        f.repo.removeTagFromTasks(setOf(1L), tagUrgent.id)
        val tagsForT1 = f.tagDao.getTagsForTask(1L)
        assertEquals(listOf(tagWork.id), tagsForT1.map { it.id })

        val tagsForT2 = f.tagDao.getTagsForTask(2L)
        assertEquals(2, tagsForT2.size)
    }

    @Test
    fun `deleteTagForUndo removes cross-references across habits and tasks`() = runTest {
        val f = Fixture()
        val h = HabitEntity(id = 1L, title = "Habit")
        val t = TaskEntity(id = 2L, title = "Task")
        f.habitDao.upsert(h)
        f.taskDao.upsert(t)

        val tag = f.repo.createOrGetTag("Focus")
        f.repo.setTagsForHabit(h.id, setOf(tag.id))
        f.repo.setTagsForTask(t.id, setOf(tag.id))

        assertEquals(1, f.tagDao.habitTags.size)
        assertEquals(1, f.tagDao.taskTags.size)

        f.repo.deleteTagForUndo(tag.id)

        assertEquals(0, f.tagDao.tags.size)
        assertEquals(0, f.tagDao.habitTags.size)
        assertEquals(0, f.tagDao.taskTags.size)
    }

    @Test
    fun `createOrGetTag with custom colorKey and updateTagColor`() = runTest {
        val f = Fixture()
        val tag = f.repo.createOrGetTag("Design", colorKey = "lavender")
        assertEquals("Design", tag.name)
        assertEquals("lavender", tag.colorKey)

        f.repo.updateTagColor(tag.id, "emerald")
        val updated = f.tagDao.getById(tag.id)
        assertEquals("emerald", updated?.colorKey)
    }
}
