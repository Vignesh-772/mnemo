package `in`.vickyapp.mnemo.data

import `in`.vickyapp.mnemo.domain.Paragraphs
import `in`.vickyapp.mnemo.data.audio.AudioStore
import `in`.vickyapp.mnemo.data.db.EntryDao
import `in`.vickyapp.mnemo.data.db.EntryWithClips
import `in`.vickyapp.mnemo.data.db.clipEntities
import `in`.vickyapp.mnemo.data.db.toDomain
import `in`.vickyapp.mnemo.data.db.toEntity
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.domain.EntryDraft
import `in`.vickyapp.mnemo.domain.OnThisDay
import `in`.vickyapp.mnemo.domain.SearchQuery
import `in`.vickyapp.mnemo.domain.Tags
import `in`.vickyapp.mnemo.domain.Uuid7
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalDate

class EntryRepository(
    private val dao: EntryDao,
    private val audio: AudioStore,
    private val clock: Clock,
    /** Told after every change that can affect which days have entries, so reminders can be re-armed. */
    private val onChanged: () -> Unit = {},
) {
    fun observeAll(): Flow<List<Entry>> = dao.observeAll().mapEntries()

    fun observe(id: String): Flow<Entry?> = dao.observeById(id).map { it?.toDomain() }

    suspend fun get(id: String): Entry? = dao.getById(id)?.toDomain()

    fun observeCount(): Flow<Int> = dao.observeCount()

    suspend fun count(): Int = dao.count()

    suspend fun countOn(date: LocalDate): Int = dao.countOn(date.toString())

    /** Dates on or after [from] that already have an entry, for the reminder planner. */
    suspend fun datesWithEntriesFrom(from: LocalDate): Set<LocalDate> =
        dao.datesFrom(from.toString()).map(LocalDate::parse).toSet()

    fun observeBetween(from: LocalDate, to: LocalDate): Flow<List<Entry>> =
        dao.observeBetween(from.toString(), to.toString()).mapEntries()

    fun observeOnThisDay(today: LocalDate): Flow<List<Entry>> =
        dao.observeWithMonthDay(OnThisDay.monthDay(today)).map { rows ->
            OnThisDay.select(rows.map { it.toDomain() }, today)
        }

    suspend fun onThisDay(today: LocalDate): List<Entry> =
        OnThisDay.select(dao.getWithMonthDay(OnThisDay.monthDay(today)).map { it.toDomain() }, today)

    fun search(query: String, mood: Int?, hasAudio: Boolean, starredOnly: Boolean): Flow<List<Entry>> =
        dao.search(SearchQuery.toMatch(query), mood, hasAudio, starredOnly)
            // A malformed query must never take the screen down; treat it as "no results".
            .catch { emit(emptyList()) }
            .mapEntries()

    suspend fun all(): List<Entry> = dao.getAllOldestFirst().map { it.toDomain() }

    /** Saves the draft as a new entry, or over the entry it came from. Returns what was stored. */
    suspend fun save(draft: EntryDraft): Entry {
        val now = clock.millis()
        val previous = draft.id?.let { dao.getById(it)?.toDomain() }
        val entry = Entry(
            id = draft.id ?: Uuid7.generate(now),
            createdAt = previous?.createdAt ?: draft.createdAt ?: now,
            updatedAt = now,
            entryDate = draft.entryDate,
            title = draft.title.trim().ifEmpty { null },
            body = draft.body.trim(),
            mood = draft.mood,
            tags = draft.tags.mapNotNull(Tags::normalize).distinct(),
            location = draft.location,
            audio = draft.audio,
            source = draft.source,
            starred = draft.starred,
        )
        dao.save(entry.toEntity(), entry.clipEntities())

        // Clips the user dropped in the editor: the rows are gone, so the files must go too.
        val kept = entry.audio.map { it.id }.toSet()
        previous?.audio?.filter { it.id !in kept }?.forEach { audio.delete(it.fileName) }
        onChanged()
        return entry
    }

    /**
     * Spec §4.4: text written down from a kept clip after its entry was saved goes in as a new paragraph. False
     * when no entry holds the clip any more.
     */
    suspend fun appendTranscript(clipId: String, text: String): Boolean {
        val entryId = dao.entryIdForClip(clipId) ?: return false
        val entry = get(entryId) ?: return false
        val draft = EntryDraft.from(entry)
        save(draft.copy(body = Paragraphs.append(draft.body, text)))
        return true
    }

    suspend fun insertAll(entries: List<Entry>) {
        dao.saveAll(entries.map { it.toEntity() to it.clipEntities() })
        onChanged()
    }

    suspend fun setStarred(id: String, starred: Boolean) = dao.setStarred(id, starred, clock.millis())

    /** Spec §3: deleting an entry deletes its audio files. */
    suspend fun delete(id: String) {
        val clips = dao.getById(id)?.clips.orEmpty()
        dao.delete(id)
        clips.forEach { audio.delete(it.fileName) }
        onChanged()
    }

    private fun Flow<List<EntryWithClips>>.mapEntries(): Flow<List<Entry>> = map { rows -> rows.map { it.toDomain() } }
}
