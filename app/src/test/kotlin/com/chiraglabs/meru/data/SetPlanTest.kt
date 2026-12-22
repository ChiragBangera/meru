package com.chiraglabs.meru.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** A plan is stored in one step, and Undo takes back only what is still as the plan left it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SetPlanTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
    private val repo = Repository(db)
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now(zone)
    private fun at(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()
    private val due = at(today.plusDays(1))

    @After fun tearDown() = db.close()

    private suspend fun task(title: String = "Fix the gate", minutes: Int? = null) =
        repo.saveTask(TaskEntity(title = title, dueAt = due, allDay = true, durationMinutes = minutes))

    private suspend fun habit(title: String = "Guitar") = repo.saveHabit(
        HabitEntity(title = title, trackingMode = TrackingMode.MINUTES.ordinal, target = 45.0, planKind = PlanKind.ANYTIME.ordinal, createdAt = at(today.minusDays(9))),
    )

    private suspend fun row(id: Long) = db.taskDao().getById(id)!!
    private suspend fun put(id: Long) = db.planDao().getPlanOverride(id, at(today), extra = false)

    @Test fun `it stores the times, and leaves the due date, the usual plan and what was done alone`() = runBlocking {
        val t = task(); val h = habit()
        val usual = db.habitDao().getById(h)
        val set = repo.setPlan(today, listOf(PlanItem("h:$h", 1185, 45), PlanItem("t:$t", 1335, 30)), mapOf(t to 30), remind = true)
        assertEquals(listOf(PlanItem("h:$h", 1185, 45), PlanItem("t:$t", 1335, 30)), set.items)
        row(t).let {
            assertEquals(listOf(today.toEpochDay(), 1335, 30, true, 30, due, true), listOf(it.plannedDay, it.plannedMinute, it.plannedMinutes, it.plannedRemind, it.durationMinutes, it.dueAt, it.allDay))
        }
        assertEquals(PlanOverrideEntity(habitId = h, day = at(today), minute = 1185, durationMinutes = 45, remind = true), put(h)!!.copy(id = 0))
        assertEquals(usual, db.habitDao().getById(h))
        assertTrue(repo.completions.first().isEmpty())
    }

    @Test fun `a part of a task doesn't change how long the task takes`() = runBlocking {
        val t = task(minutes = 90)
        repo.setPlan(today, listOf(PlanItem("t:$t", 1335, 30)), emptyMap(), remind = false)
        assertEquals(90 to 30, row(t).let { it.durationMinutes to it.plannedMinutes })
    }

    @Test fun `when one can't be saved, none is`() = runBlocking {
        val t = task(); val h = habit()
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER full BEFORE INSERT ON plan_overrides BEGIN SELECT RAISE(ABORT, 'full'); END")
        val failed = runCatching { repo.setPlan(today, listOf(PlanItem("t:$t", 1335, 30), PlanItem("h:$h", 1185, 45)), mapOf(t to 30), remind = true) }
        assertTrue(failed.isFailure)
        assertNull(row(t).plannedDay)
        assertNull(row(t).durationMinutes)
    }

    @Test fun `twice is the same as once`() = runBlocking {
        val t = task(); val h = habit()
        val items = listOf(PlanItem("h:$h", 1185, 45), PlanItem("t:$t", 1335, 30))
        repo.setPlan(today, items, emptyMap(), remind = true)
        val once = row(t).copy(updatedAt = 0) to put(h)!!.copy(id = 0)
        assertEquals(items, repo.setPlan(today, items, emptyMap(), remind = true).items)
        assertEquals(once, row(t).copy(updatedAt = 0) to put(h)!!.copy(id = 0))
        assertEquals(1, db.planDao().getPlanOverrides().size)
    }

    @Test fun `it says only what it stored`() = runBlocking {
        val t = task(); val done = task("Done already"); val h = habit()
        repo.setDoneTasks(setOf(done), true)
        val set = repo.setPlan(today, listOf(PlanItem("t:$t", 1140, 30), PlanItem("t:$done", 1200, 30), PlanItem("t:999", 1260, 30), PlanItem("h:$h", 1300, 45), PlanItem("h:999", 1350, 45)), emptyMap(), remind = false)
        assertEquals(listOf("t:$t", "h:$h"), set.items.map { it.key })
    }

    @Test fun `undo brings back a time that was there before`() = runBlocking {
        val t = task(); val h = habit(); val fresh = habit("Reading")
        val before = listOf(PlanItem("h:$h", 1200, 30), PlanItem("t:$t", 1260, 60))
        repo.setPlan(today, before, emptyMap(), remind = false)
        val was = row(t) to put(h)
        val set = repo.setPlan(today, listOf(PlanItem("h:$h", 1185, 45), PlanItem("t:$t", 1335, 30), PlanItem("h:$fresh", 1140, 45)), mapOf(t to 30), remind = true)
        assertEquals(Undone(back = 3, stays = emptyList()), repo.undoPlan(set))
        assertEquals(was.first.copy(updatedAt = 0) to was.second!!.copy(id = 0), row(t).copy(updatedAt = 0) to put(h)!!.copy(id = 0))
        assertNull(put(fresh))
    }

    @Test fun `what you moved or ticked since stays, and is named`() = runBlocking {
        val a = task("Fix the gate"); val b = task("Pay rent"); val c = task("Call the bank"); val h = habit("Evening walk"); val i = habit("Guitar"); val gone = task("Old")
        val set = repo.setPlan(
            today,
            listOf(PlanItem("t:$a", 1000, 30), PlanItem("t:$b", 1040, 30), PlanItem("t:$c", 1080, 30), PlanItem("h:$h", 1120, 45), PlanItem("h:$i", 1180, 45), PlanItem("t:$gone", 1240, 30)),
            emptyMap(), remind = true,
        )
        repo.movePlannedTask(a, 1300)
        repo.setDoneTasks(setOf(b), true)
        repo.moveForDay(db.habitDao().getById(h)!!, at(today), 1310)
        db.habitDao().insertCompletion(CompletionEntity(habitId = i, day = at(today), value = 45.0))
        db.taskDao().deleteById(gone)
        val undone = repo.undoPlan(set)
        assertEquals(Undone(1, listOf(Stays("Fix the gate", false), Stays("Pay rent", true), Stays("Evening walk", false), Stays("Guitar", true))), undone)
        assertEquals(1300, row(a).plannedMinute)
        assertNull(row(c).plannedDay)
        assertEquals(1310, put(h)!!.minute)
    }

    /** Edited in between, so only what the plan wrote goes back. */
    @Test fun `undo keeps other changes to a task`() = runBlocking {
        val t = task()
        val set = repo.setPlan(today, listOf(PlanItem("t:$t", 1335, 30)), mapOf(t to 30), remind = true)
        repo.saveTask(row(t).copy(title = "Fix the gate and the fence", dueAt = at(today.plusDays(4))))
        assertEquals(Undone(1, emptyList()), repo.undoPlan(set))
        row(t).let { assertEquals(listOf("Fix the gate and the fence", at(today.plusDays(4)), null, null), listOf(it.title, it.dueAt, it.plannedDay, it.durationMinutes)) }
    }

    private suspend fun on(id: Long, date: LocalDate) = db.planDao().getPlanOverride(id, at(date), extra = false)
    private val thursday = today.plusDays(2)

    @Test fun `several days are stored together and undone together`() = runBlocking {
        val t = task(); val h = habit()
        val sets = repo.setPlans(listOf(DayPlan(today, listOf(PlanItem("t:$t", 1140, 30))), DayPlan(thursday, listOf(PlanItem("h:$h", 1200, 45)))), emptyList(), mapOf(t to 30), remind = true)
        assertEquals(listOf(today to listOf("t:$t"), thursday to listOf("h:$h")), sets.map { s -> s.day to s.items.map { it.key } })
        assertEquals(today.toEpochDay() to 1200, row(t).plannedDay to on(h, thursday)!!.minute)
        assertEquals(Undone(2, emptyList()), repo.undoPlans(sets))
        assertNull(row(t).plannedDay)
        assertNull(on(h, thursday))
    }

    @Test fun `a habit that goes to another day leaves the old one, and undo brings it back`() = runBlocking {
        val h = habit()
        repo.setPlan(today, listOf(PlanItem("h:$h", 1140, 45)), emptyMap(), remind = true)
        val sets = repo.setPlans(listOf(DayPlan(thursday, listOf(PlanItem("h:$h", 1200, 45)))), listOf(h to today), emptyMap(), remind = true)
        assertNull(on(h, today))
        assertEquals(1200, on(h, thursday)!!.minute)
        assertEquals(Undone(1, emptyList()), repo.undoPlans(sets))
        assertEquals(1140, on(h, today)!!.minute)
        assertNull(on(h, thursday))
    }

    @Test fun `undo leaves the old day alone when the habit was moved again since`() = runBlocking {
        val h = habit()
        repo.setPlan(today, listOf(PlanItem("h:$h", 1140, 45)), emptyMap(), remind = true)
        val sets = repo.setPlans(listOf(DayPlan(thursday, listOf(PlanItem("h:$h", 1200, 45)))), listOf(h to today), emptyMap(), remind = true)
        repo.moveForDay(db.habitDao().getById(h)!!, at(thursday), 1300)
        assertEquals(Undone(0, listOf(Stays("Guitar", false))), repo.undoPlans(sets))
        assertNull(on(h, today))
        assertEquals(1300, on(h, thursday)!!.minute)
    }

    @Test fun `a task can lose its time, and undo gives it back`() = runBlocking {
        val t = task()
        repo.setPlan(today, listOf(PlanItem("t:$t", 1140, 30)), emptyMap(), remind = true)
        val sets = repo.setPlans(emptyList(), emptyList(), emptyMap(), remind = true, untimed = listOf(t))
        assertNull(row(t).plannedDay)
        assertEquals(Undone(1, emptyList()), repo.undoPlans(sets))
        assertEquals(1140, row(t).plannedMinute)
    }

    @Test fun `when the second day can't be saved, neither is`() = runBlocking {
        val t = task(); val h = habit()
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER full BEFORE INSERT ON plan_overrides BEGIN SELECT RAISE(ABORT, 'full'); END")
        assertTrue(runCatching { repo.setPlans(listOf(DayPlan(today, listOf(PlanItem("t:$t", 1140, 30))), DayPlan(thursday, listOf(PlanItem("h:$h", 1200, 45)))), emptyList(), emptyMap(), remind = true) }.isFailure)
        assertNull(row(t).plannedDay)
    }
}
