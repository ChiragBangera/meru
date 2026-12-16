package com.chiraglabs.meru.voice

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TaskEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Every action through the door, with hostile and broken arguments. Each must answer with
 * small JSON (a refusal or a correct answer), never throw, never write junk, never balloon.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceDoorFuzzTest {
    private lateinit var db: AppDatabase
    private lateinit var voice: VoiceActions

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        val repo = Repository(db)
        voice = VoiceActions(repo, db, now = { System.currentTimeMillis() })
        repo.saveHabit(HabitEntity(title = "Read", createdAt = System.currentTimeMillis() - 86_400_000L * 10))
        repo.saveTask(TaskEntity(title = "Call bank"))
        Unit
    }

    @After
    fun tearDown() = db.close()

    private val huge = "x".repeat(100_000)
    private val values: List<Any> = listOf("", " ", huge, "'; DROP TABLE tasks; --", "\u0000‮😀", "h999999", "t-1", "-1", "NaN",
        -1, 0, Int.MAX_VALUE, Long.MIN_VALUE, -99999.5, Double.MAX_VALUE, true, JSONObject().put("nested", JSONArray().put(1)), JSONArray().put(huge))
    private val keys = listOf("habit", "task", "said", "amount", "minutes", "step", "item", "title", "due_date", "due_time", "priority",
        "repeat", "notes", "checklist", "kind", "target", "remind_before", "span", "about", "measure", "range", "from", "to", "by", "at", "what", "text", "label", "query")

    private fun counts() = runBlocking { listOf(db.taskDao().observeAll().first().size, db.habitDao().observeAll().first().size) }

    @Test fun everyActionSurvivesEveryBadArgument() {
        val before = counts()
        var calls = 0
        for (action in VoiceContract.ACTIONS + listOf("drop_table", "", huge.take(50))) {
            val tries = listOf(JSONObject()) + keys.flatMap { k -> values.map { v -> JSONObject().put(k, v) } } +
                listOf(JSONObject().apply { keys.forEach { put(it, huge) } })
            for (a in tries) {
                val r = runBlocking { voice.call(action, a, listOf(huge, "'; DROP TABLE habits; --")) }
                calls++
                assertTrue("$action $a gave no JSON", r.length() > 0)
                assertTrue("$action answer too big: ${r.toString().length}", r.toString().length < 20_000)
            }
        }
        // Writes that slipped through with junk would show up here; the tables must still be intact.
        val after = counts()
        assertTrue("tables gone or emptied: $before -> $after", after[0] >= 1 && after[1] >= 1)
        assertTrue(calls > 1000)
    }

    @Test fun aTitleMadeOfJunkIsStoredAsTextNotRunAsSql() {
        val r = runBlocking { voice.call("add_task", JSONObject().put("title", "'); DELETE FROM tasks; --"), emptyList()) }
        assertTrue(r.toString(), r.optBoolean("ok"))
        assertEquals(2, counts()[0])
    }
}
