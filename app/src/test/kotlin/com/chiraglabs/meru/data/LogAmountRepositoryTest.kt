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

/** Log an amount: earlier-today times and notes stick; a deduction stays in the log. */
@RunWith(RobolectricTestRunner::class)
class LogAmountRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val today = Schedule.startOfDayMillis(System.currentTimeMillis())

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = Repository(db)
    }

    @After
    fun tearDown() = db.close()

    private suspend fun water(): HabitEntity {
        val id = repo.saveHabit(HabitEntity(title = "Water", trackingMode = TrackingMode.COUNT.ordinal, target = 8.0, unit = "glasses"))
        return db.habitDao().getById(id)!!
    }

    @Test
    fun `an amount logged earlier keeps its time and note`() = runBlocking {
        val h = water()
        val at = today + 7 * 3_600_000L + 30 * 60_000L
        repo.addEffort(h, today, 2.0, note = "big bottle", at = at)
        val event = db.countEventDao().observeAll().first().single()
        assertEquals(at, event.createdAt)
        assertEquals("big bottle", event.note)
        val session = repo.effortSessions.first().single()
        assertEquals(at, session.startedAt)
        assertEquals("Count: 2 | big bottle", session.note)
    }

    @Test
    fun `a deduction is a correction and never erases the log`() = runBlocking {
        val h = water()
        repo.addEffort(h, today, 1.0)
        repo.deductCount(h, today, 1.0, note = "double tap")
        assertNull(db.habitDao().completionForDay(h.id, today))
        val events = db.countEventDao().observeAll().first().sortedBy { it.amount }
        assertEquals(listOf(-1.0, 1.0), events.map { it.amount })
        assertEquals(CountEventSource.CORRECTION.ordinal, events.first().source)

        // Never more than was logged.
        repo.addEffort(h, today, 3.0)
        repo.deductCount(h, today, 5.0)
        assertNull(db.habitDao().completionForDay(h.id, today))
        assertEquals(-3.0, db.countEventDao().observeAll().first().minOf { it.amount }, 0.0)
    }
}
