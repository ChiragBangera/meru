package com.chiraglabs.meru.voice

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.live.Evals
import com.chiraglabs.meru.live.FakeMeru
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceDomainParityTest {
    @Test fun equivalentActionsHaveEquivalentEffects() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val now = Evals.NOW.atZone(Evals.ZONE).toInstant().toEpochMilli()
            val repo = Repository(db)
            val real = VoiceActions(repo, db, now = { now }, zone = Evals.ZONE)
            val fake = FakeMeru({ Evals.NOW }, Evals.ZONE, existingLunch = true)
            val lunch = repo.saveHabit(HabitEntity(title = "Lunch", createdAt = now - 86400000L))
            val water = repo.saveHabit(HabitEntity(title = "Drink water", trackingMode = TrackingMode.COUNT.ordinal,
                unit = "glasses", target = 8.0, createdAt = now - 86400000L))
            suspend fun both(name: String, words: String, args: JSONObject = JSONObject()) {
                val request = args.put("said", words)
                val local = JSONObject(request.toString())
                if (local.optString("habit") == "h2") local.put("habit", "h$water")
                val demo = fake.call(name, request)
                val stored = real.call(name, local, listOf(words))
                assertTrue(demo.toString(), demo.optBoolean("ok"))
                assertTrue(stored.toString(), stored.optBoolean("ok"))
            }
            both("log_day", "I had lunch at one", JSONObject().put("kind", "meal").put("label", "lunch").put("at", "13:00"))
            assertTrue(fake.snapshot().habits.single { it.id == "hLunch" }.checked)
            assertEquals(lunch, repo.effortSessions.first().single().habitId)
            assertEquals(fake.dayLog.size, repo.dayLog.first().size)
            val initialWater = fake.snapshot().habits.single { it.id == "h2" }.amount
            both("add_count", "I drank two glasses of water", JSONObject().put("habit", "h2").put("amount", 2))
            val added = fake.snapshot().habits.single { it.id == "h2" }.amount - initialWater
            assertEquals(2.0, added, 0.0)
            assertEquals(added, repo.completions.first().single { it.habitId == water }.value, 0.0)
            val tasks = fake.snapshot().tasks
            val title = "Book a ferry"
            both("add_task", "Add a task to book a ferry", JSONObject().put("title", title))
            assertEquals(title, fake.snapshot().tasks.single { it.title == title }.title)
            assertEquals(title, db.taskDao().observeAll().first().single().title)
            both("undo", "Undo that")
            assertEquals(tasks, fake.snapshot().tasks)
            assertTrue(db.taskDao().observeAll().first().isEmpty())
            assertEquals(added, repo.completions.first().single { it.habitId == water }.value, 0.0)
            both("undo", "Undo that")
            assertEquals(initialWater, fake.snapshot().habits.single { it.id == "h2" }.amount, 0.0)
            assertTrue(repo.completions.first().none { it.habitId == water })
            assertEquals(1, repo.dayLog.first().size)
            both("undo", "Undo that")
            assertTrue(fake.dayLog.isEmpty())
            assertTrue(repo.dayLog.first().isEmpty())
            assertTrue(repo.effortSessions.first().isEmpty())
        } finally {
            db.close()
        }
    }
}
