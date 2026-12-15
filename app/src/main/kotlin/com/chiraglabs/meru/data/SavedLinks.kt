package com.chiraglabs.meru.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

// ── Saved for a practice (Room v22) ──────────────────────────────────────
// A link shared into the app with "For a practice". It is not a task: nothing
// to check off. It waits on the practice's timer and habit page until you
// say "Done with it", which stamps doneAt (Undo clears it again).

@Entity(tableName = "saved_links", indices = [Index("habitId")])
data class SavedLinkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val habitId: Long,
    val title: String,
    val url: String,
    val savedAt: Long = System.currentTimeMillis(),
    /** When "Done with it" was tapped; null while it still waits. */
    val doneAt: Long? = null,
)

@Dao
interface SavedLinkDao {
    /** What still waits for [habitId], oldest first. */
    @Query("SELECT * FROM saved_links WHERE habitId = :habitId AND doneAt IS NULL ORDER BY savedAt ASC, id ASC")
    fun observeOpen(habitId: Long): Flow<List<SavedLinkEntity>>

    /** Practices saved for, most recent first (the share sheet's shortcuts). */
    @Query("SELECT habitId FROM saved_links GROUP BY habitId ORDER BY MAX(savedAt) DESC")
    suspend fun recentHabitIds(): List<Long>

    @Query("SELECT * FROM saved_links ORDER BY id ASC")
    suspend fun getAll(): List<SavedLinkEntity>

    @Insert
    suspend fun insert(link: SavedLinkEntity): Long

    @Insert
    suspend fun insertAll(links: List<SavedLinkEntity>)

    @Query("UPDATE saved_links SET doneAt = :doneAt WHERE id = :id")
    suspend fun setDoneAt(id: Long, doneAt: Long?)

    @Query("DELETE FROM saved_links WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM saved_links")
    suspend fun clearAll()
}

/** The link's site for a subtitle: "example.com" from "https://www.example.com/a". */
fun siteOf(url: String): String {
    val noScheme = url.substringAfter("://", url)
    return noScheme.substringBefore('/').substringBefore('?').removePrefix("www.").ifBlank { url }
}
