package `in`.vickyapp.mnemo.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/**
 * `seq` is a real INTEGER primary key on purpose. The full-text index is an external-content
 * table keyed by rowid, and a table without an integer key may have its rowids renumbered
 * by VACUUM, which would silently detach every search hit from its entry. `id` (the
 * UUIDv7 of spec §3) stays the identity everything else uses.
 */
@Entity(
    tableName = "entries",
    indices = [Index(value = ["id"], unique = true), Index(value = ["entryDate"])],
)
data class EntryEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val id: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** `yyyy-MM-dd`, which sorts and compares correctly as plain text. */
    val entryDate: String,
    val title: String?,
    val body: String,
    val mood: Int?,
    /** Space-separated; tags never contain whitespace (see Tags.normalize), so this is lossless. */
    val tags: String,
    val lat: Double?,
    val lng: Double?,
    val accuracyM: Float?,
    val placeName: String?,
    val locality: String?,
    val country: String?,
    val source: String,
    val starred: Boolean,
)

@Entity(
    tableName = "audio_clips",
    foreignKeys = [
        ForeignKey(
            entity = EntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entryId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("entryId")],
)
data class AudioClipEntity(
    @PrimaryKey val id: String,
    val entryId: String,
    val fileName: String,
    val durationMs: Long,
    val createdAt: Long,
)

/** Search index over title, body, tags and place (spec §4.7). Room keeps it in sync with `entries`. */
@Fts4(contentEntity = EntryEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "entries_fts")
data class EntryFts(
    val title: String?,
    val body: String,
    val tags: String,
    val placeName: String?,
    val locality: String?,
    val country: String?,
)

data class EntryWithClips(
    @Embedded val entry: EntryEntity,
    @Relation(parentColumn = "id", entityColumn = "entryId") val clips: List<AudioClipEntity>,
)
