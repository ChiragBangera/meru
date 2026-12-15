package com.chiraglabs.meru.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Logging a past day writes the amounts, marks them logged later and can rest the day. */
@RunWith(RobolectricTestRunner::class)
class BackfillDayTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val zone = java.time.ZoneId.systemDefault()
    private val threeDaysAgo = java.time.LocalDate.now(zone).minusDays(3).atStartOfDay(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = Repository(db)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `amounts and check-offs land on the day, marked logged later`() = runBlocking {
        val run = repo.saveHabit(HabitEntity(title = "Run", createdAt = threeDaysAgo - 86_400_000L))
        val med = repo.saveHabit(HabitEntity(title = "Meditate", trackingMode = TrackingMode.MINUTES.ordinal, target = 20.0, createdAt = threeDaysAgo - 86_400_000L))

        repo.backfillDay(threeDaysAgo, rest = false, amounts = mapOf(run to 1.0, med to 15.0))
        val runDay = db.habitDao().completionForDay(run, threeDaysAgo)!!
        assertTrue(runDay.loggedLater)
        assertEquals(15.0, db.habitDao().completionForDay(med, threeDaysAgo)!!.value, 0.0)

        // Fixing it down again takes the minutes back and un-keeps the run.
        repo.backfillDay(threeDaysAgo, rest = false, amounts = mapOf(run to 0.0, med to 5.0))
        assertNull(db.habitDao().completionForDay(run, threeDaysAgo))
        assertEquals(5.0, db.habitDao().completionForDay(med, threeDaysAgo)!!.value, 0.0)
    }

    @Test
    fun `a rest day is stored once and can be cleared`() = runBlocking {
        repo.backfillDay(threeDaysAgo, rest = true, amounts = emptyMap())
        repo.backfillDay(threeDaysAgo, rest = true, amounts = emptyMap())
        assertEquals(1, db.planDao().getRestDays().size)
        repo.backfillDay(threeDaysAgo, rest = false, amounts = emptyMap())
        assertEquals(0, db.planDao().getRestDays().size)
    }
}
