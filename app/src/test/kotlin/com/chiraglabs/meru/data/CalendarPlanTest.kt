package com.chiraglabs.meru.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Calendar writes: just today, change the plan, extra sessions, repeat a day's plan, and their Undo. */
@RunWith(RobolectricTestRunner::class)
class CalendarPlanTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val zone = java.time.ZoneId.systemDefault()
    private val today = java.time.LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
    private val tomorrow = java.time.LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = Repository(db)
    }

    @After
    fun tearDown() = db.close()

    private suspend fun deepWork(): HabitEntity {
        val id = repo.saveHabit(
            HabitEntity(
                title = "Deep work",
                trackingMode = TrackingMode.MINUTES.ordinal,
                target = 50.0,
                planKind = PlanKind.CLOCK.ordinal,
                planMinute = 570,
                reminderMinutes = 570,
                createdAt = today - 7 * 86_400_000L,
            ),
        )
        return db.habitDao().getById(id)!!
    }

    @Test
    fun `just today moves one day and moving back drops the override`() = runBlocking {
        val h = deepWork()
        val before = repo.moveForDay(h, today, 630)
        assertNull(before)
        val book = repo.planBook.first()
        assertEquals(630, book.windowFor(h, today)!!.startMinute)
        assertEquals(570, book.windowFor(h, tomorrow)!!.startMinute)
        assertEquals(570, book.plannedWindowFor(h, today)!!.startMinute)

        repo.moveForDay(h, today, 570)
        assertNull(repo.planBook.first().overrideFor(h.id, today))
    }

    @Test
    fun `undo puts the earlier move back`() = runBlocking {
        val h = deepWork()
        repo.moveForDay(h, today, 615)
        val before = repo.moveForDay(h, today, 660)
        repo.restoreDayPlan(h.id, today, before)
        assertEquals(615, repo.planBook.first().windowFor(h, today)!!.startMinute)
    }

    @Test
    fun `change the plan holds from today on and keeps past days, with its nudge`() = runBlocking {
        val h = deepWork()
        val (old, before) = repo.changePlanTime(h, 630, today)
        val saved = db.habitDao().getById(h.id)!!
        assertEquals(630, saved.planMinute)
        assertEquals(630, saved.reminderMinutes)
        val book = repo.planBook.first()
        assertEquals(630, book.windowFor(saved, today)!!.startMinute)
        assertEquals(630, book.windowFor(saved, tomorrow)!!.startMinute)
        assertEquals(570, book.windowFor(saved, today - 86_400_000L)!!.startMinute)

        repo.undoPlanChange(old, today, before)
        val back = db.habitDao().getById(h.id)!!
        val after = repo.planBook.first()
        assertEquals(570, back.planMinute)
        assertEquals(570, after.windowFor(back, today)!!.startMinute)
        assertEquals(570, after.windowFor(back, tomorrow)!!.startMinute)
    }

    @Test
    fun `an extra session is shown but never moves the scored window`() = runBlocking {
        val h = deepWork()
        repo.addExtraSession(h, today, 900, 50)
        val book = repo.planBook.first()
        assertEquals(570, book.windowFor(h, today)!!.startMinute)
        assertEquals(listOf(900), book.extrasOn(today).map { it.minute })
        repo.removeExtraSession(h.id, today)
        assertEquals(0, repo.planBook.first().extrasOn(today).size)
    }

    @Test
    fun `repeat today's plan copies today's moves onto tomorrow`() = runBlocking {
        val h = deepWork()
        repo.moveForDay(h, today, 645)
        repo.repeatDayPlan(today, tomorrow)
        assertEquals(645, repo.planBook.first().windowFor(h, tomorrow)!!.startMinute)
        repo.setDayPlan(tomorrow, mapOf(h.id to null))
        assertEquals(570, repo.planBook.first().windowFor(h, tomorrow)!!.startMinute)
    }
}
