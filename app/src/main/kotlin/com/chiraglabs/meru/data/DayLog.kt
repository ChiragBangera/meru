package com.chiraglabs.meru.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

// ── The day log and notes (Room v25, PRD "The day log" and "Notes", 17 Dec 2026) ──
// "Good night" is when you went to sleep, "good morning" when you woke, "had dal and rice
// for lunch" a meal and what was in it. Not habits: nothing to keep or miss, no goal, any
// number a day. Notes are things worth keeping that aren't tasks.

enum class DayLogKind { SLEEP, WAKE, MEAL, SNACK, DRINK }

@Entity(tableName = "day_log", indices = [Index("at")])
data class DayLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    /** A [DayLogKind] ordinal. */
    val kind: Int,
    /** When it happened, epoch millis: the moment it was said, or the time the user gave. */
    val at: Long,
    /** For a meal: breakfast, lunch, dinner, or empty. */
    val label: String = "",
    /** What was had, in the user's words ("dal, rice"), or empty. */
    val what: String = "",
    /** The user gave the time ("I slept at 11"), rather than it being the moment they said it. */
    val timeGiven: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /** Link to this particular check-in, never to a later re-check of the same habit. */
    val sessionId: Long? = null,
)

@Dao
interface DayLogDao {
    @Query("SELECT * FROM day_log ORDER BY at ASC, id ASC")
    fun observeAll(): Flow<List<DayLogEntity>>

    @Query("SELECT * FROM day_log ORDER BY at ASC, id ASC")
    suspend fun getAll(): List<DayLogEntity>

    @androidx.room.Update
    suspend fun update(entry: DayLogEntity): Int

    @Query("SELECT * FROM day_log WHERE id = :id")
    suspend fun getById(id: Long): DayLogEntity?

    @Query("UPDATE day_log SET at = :at, timeGiven = 1 WHERE sessionId = :sessionId")
    suspend fun retimeLinked(sessionId: Long, at: Long)

    @Insert
    suspend fun insert(entry: DayLogEntity): Long

    @Insert
    suspend fun insertAll(entries: List<DayLogEntity>)

    @Query("DELETE FROM day_log WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM day_log")
    suspend fun clearAll()
}

@Entity(tableName = "notes", indices = [Index("createdAt")])
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val text: String,
    /** The habit or task it's about, if any. Kept if that one is deleted: the note is still the user's. */
    val habitId: Long? = null,
    val taskId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY createdAt ASC, id ASC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes ORDER BY createdAt ASC, id ASC")
    suspend fun getAll(): List<NoteEntity>

    @Insert
    suspend fun insert(note: NoteEntity): Long

    @Insert
    suspend fun insertAll(notes: List<NoteEntity>)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM notes")
    suspend fun clearAll()
}
