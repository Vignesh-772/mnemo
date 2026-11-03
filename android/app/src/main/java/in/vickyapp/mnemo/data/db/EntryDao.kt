package `in`.vickyapp.mnemo.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
abstract class EntryDao {
    @Transaction
    @Query("SELECT * FROM entries ORDER BY entryDate DESC, createdAt DESC")
    abstract fun observeAll(): Flow<List<EntryWithClips>>

    @Transaction
    @Query("SELECT * FROM entries ORDER BY entryDate ASC, createdAt ASC")
    abstract suspend fun getAllOldestFirst(): List<EntryWithClips>

    @Transaction
    @Query("SELECT * FROM entries WHERE id = :id")
    abstract fun observeById(id: String): Flow<EntryWithClips?>

    @Transaction
    @Query("SELECT * FROM entries WHERE id = :id")
    abstract suspend fun getById(id: String): EntryWithClips?

    @Query("SELECT COUNT(*) FROM entries")
    abstract fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM entries")
    abstract suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM entries WHERE entryDate = :date")
    abstract suspend fun countOn(date: String): Int

    @Query("SELECT DISTINCT entryDate FROM entries WHERE entryDate >= :from")
    abstract suspend fun datesFrom(from: String): List<String>

    @Transaction
    @Query(
        "SELECT * FROM entries WHERE entryDate BETWEEN :from AND :to " +
            "ORDER BY entryDate DESC, createdAt DESC",
    )
    abstract fun observeBetween(from: String, to: String): Flow<List<EntryWithClips>>

    /** `monthDay` is `MM-dd`. The year filter lives in OnThisDay.matches, where it is unit-tested. */
    @Transaction
    @Query(
        "SELECT * FROM entries WHERE substr(entryDate, 6, 5) = :monthDay " +
            "ORDER BY entryDate DESC, createdAt DESC",
    )
    abstract fun observeWithMonthDay(monthDay: String): Flow<List<EntryWithClips>>

    @Transaction
    @Query(
        "SELECT * FROM entries WHERE substr(entryDate, 6, 5) = :monthDay " +
            "ORDER BY entryDate DESC, createdAt DESC",
    )
    abstract suspend fun getWithMonthDay(monthDay: String): List<EntryWithClips>

    @Transaction
    @Query(
        """
        SELECT * FROM entries
        WHERE (:match IS NULL OR seq IN (SELECT docid FROM entries_fts WHERE entries_fts MATCH :match))
          AND (:mood IS NULL OR mood = :mood)
          AND (:hasAudio = 0 OR EXISTS (SELECT 1 FROM audio_clips WHERE audio_clips.entryId = entries.id))
          AND (:starredOnly = 0 OR starred = 1)
        ORDER BY entryDate DESC, createdAt DESC
        """,
    )
    abstract fun search(match: String?, mood: Int?, hasAudio: Boolean, starredOnly: Boolean): Flow<List<EntryWithClips>>

    @Query("SELECT entryId FROM audio_clips WHERE id = :clipId")
    abstract suspend fun entryIdForClip(clipId: String): String?

    @Query("SELECT seq FROM entries WHERE id = :id")
    abstract suspend fun seqOf(id: String): Long?

    @Insert
    abstract suspend fun insert(entry: EntryEntity): Long

    @Update
    abstract suspend fun update(entry: EntryEntity)

    @Insert
    abstract suspend fun insertClips(clips: List<AudioClipEntity>)

    @Query("DELETE FROM audio_clips WHERE entryId = :entryId")
    abstract suspend fun deleteClips(entryId: String)

    /**
     * Insert-or-update by `id`. Deliberately not `INSERT OR REPLACE`: replacing deletes the old
     * row first, which would cascade away the entry's audio rows and change its rowid.
     */
    @Transaction
    open suspend fun save(entry: EntryEntity, clips: List<AudioClipEntity>) {
        val existing = seqOf(entry.id)
        if (existing == null) insert(entry) else update(entry.copy(seq = existing))
        deleteClips(entry.id)
        if (clips.isNotEmpty()) insertClips(clips)
    }

    @Transaction
    open suspend fun saveAll(items: List<Pair<EntryEntity, List<AudioClipEntity>>>) {
        items.forEach { (entry, clips) -> save(entry, clips) }
    }

    @Query("UPDATE entries SET starred = :starred, updatedAt = :now WHERE id = :id")
    abstract suspend fun setStarred(id: String, starred: Boolean, now: Long)

    @Query("DELETE FROM entries WHERE id = :id")
    abstract suspend fun delete(id: String)
}
