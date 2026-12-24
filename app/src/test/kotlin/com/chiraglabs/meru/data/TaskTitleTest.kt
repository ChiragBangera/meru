package com.chiraglabs.meru.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** However a task is saved, its name starts with a capital. */
@RunWith(RobolectricTestRunner::class)
class TaskTitleTest {
    @Test fun theFirstLetterIsACapital() {
        for ((given, kept) in listOf(
            "call mum" to "Call mum", "Call mum" to "Call mum", "  buy milk " to "Buy milk", "\u00e9crire" to "\u00c9crire", "\ud83c\udf82 order cake" to "\ud83c\udf82 Order cake", "\"dune\" back to library" to "\"Dune\" back to library",
            // Written that way on purpose, or nothing to make a capital of.
            "iPhone repair" to "iPhone repair", "eBay parcel" to "eBay parcel", "5 pushups" to "5 pushups", "https://a.example/x" to "https://a.example/x", "a.example/x" to "a.example/x",
            "me@a.example about rent" to "me@a.example about rent", "\u0915\u093e\u092e" to "\u0915\u093e\u092e", "" to "", "!!!" to "!!!",
            "dr.smith appointment" to "Dr.smith appointment", "milk,Eggs and bread" to "Milk,Eggs and bread", "call/SMS mum" to "Call/SMS mum", "www.a.example" to "www.a.example", "shop.com order" to "shop.com order",
        )) assertEquals(kept, taskTitle(given))
    }

    @Test fun everyWayOfSavingKeepsTheRule() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        val repo = Repository(db)
        val id = repo.saveTask(TaskEntity(title = "call mum"))
        assertEquals("Call mum", db.taskDao().getById(id)!!.title)
        repo.saveTaskWithTags(db.taskDao().getById(id)!!.copy(title = "call dad"), emptySet())
        assertEquals("Call dad", db.taskDao().getById(id)!!.title)
        db.close()
    }

    @Test fun theNextOfARepeatFollowsTheRuleAndIsStillFound() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        val repo = Repository(db)
        // From before the rule.
        val id = db.taskDao().insertNew(TaskEntity(title = "pay rent", dueAt = System.currentTimeMillis(), recurrence = "FREQ=DAILY"))
        repo.completeTasks(setOf(id))
        assertEquals("Pay rent", repo.nextOf(id)!!.title)
        repo.undoTaskCompletion(setOf(id))
        assertEquals(1, db.taskDao().observeAll().first().size)
        db.close()
    }
}
