package `in`.vickyapp.mnemo.backup

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.Json

/**
 * The wire formats of spec M6, shared with iOS and pinned by `shared-assets/backup-vectors.json`. Everything read
 * from outside is lenient (unknown fields ignored, optional ones defaulted) so a backup from a newer or older
 * writer still opens; everything written lists every key, with explicit `null`s, so the other platform sees them all.
 */
@OptIn(ExperimentalSerializationApi::class)
internal val BackupJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = true
}

/** The plaintext header, `mnemo-backup.json`. It says how the key was wrapped and where the blobs are; nothing in it is secret. */
@Serializable
data class BackupHeader(
    val format: String = FORMAT,
    val version: Int = CURRENT_VERSION,
    /** Milliseconds since the epoch. Also how an install recognises the header it wrote last. */
    val createdAt: Long,
    val app: String = "",
    val appVersion: String = "",
    val kdf: Kdf,
    val wrappedKey: Sealed,
    val entries: Entries,
    val audio: List<Audio> = emptyList(),
) {
    @Serializable
    data class Kdf(
        val name: String,
        /** Unused (0) in key mode. */
        val iterations: Int = 0,
        /** Base64; empty in key mode. */
        val salt: String = "",
    ) {
        companion object {
            const val PASSWORD = "PBKDF2-HMAC-SHA256"
            const val RAW = "raw"
        }
    }

    /** A nonce and the bytes it goes with, both Base64. */
    @Serializable
    data class Sealed(val nonce: String, val data: String)

    @Serializable
    data class Entries(
        val nonce: String,
        /** Lower-case hex SHA-256 of the stored blob, checked before anything is decrypted. */
        val sha256: String,
    )

    @Serializable
    data class Audio(
        val id: String,
        val nonce: String,
        /** The stored size, ciphertext and tag, in bytes. */
        val size: Long,
    )

    fun encode(): ByteArray = BackupJson.encodeToString(serializer(), this).toByteArray(Charsets.UTF_8)

    companion object {
        const val FORMAT = "mnemo-backup"
        const val CURRENT_VERSION = 1

        /** Reads and checks a header: the right format, and a version this app understands. */
        fun decode(bytes: ByteArray): BackupHeader {
            val header = try {
                BackupJson.decodeFromString(serializer(), bytes.toString(Charsets.UTF_8))
            } catch (_: Exception) {
                throw BackupError.Corrupt
            }
            if (header.format != FORMAT) throw BackupError.Corrupt
            if (header.version > CURRENT_VERSION) throw BackupError.UnsupportedVersion(header.version)
            return header
        }
    }
}

/** What the entries blob holds once decrypted and inflated: every entry, and a few settings. */
@Serializable
data class BackupDocument(
    val entries: List<BackupEntry>,
    val settings: BackupSettings? = null,
) {
    fun encode(): ByteArray = BackupJson.encodeToString(serializer(), this).toByteArray(Charsets.UTF_8)

    companion object {
        fun decode(bytes: ByteArray): BackupDocument = try {
            BackupJson.decodeFromString(serializer(), bytes.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            throw BackupError.Corrupt
        }
    }
}

/** One entry, with the field names of spec §3. */
@Serializable
data class BackupEntry(
    val id: String,
    val createdAt: Long,
    /** Missing in a very old writer's file: [createdAt] then. */
    val updatedAt: Long? = null,
    val entryDate: String,
    val title: String? = null,
    val body: String = "",
    val mood: Int? = null,
    val tags: List<String> = emptyList(),
    val location: BackupLocation? = null,
    val audio: List<BackupClip> = emptyList(),
    val source: String = "typed",
    val starred: Boolean = false,
)

@Serializable
data class BackupLocation(
    val lat: Double,
    val lng: Double,
    val accuracyM: Float? = null,
    val placeName: String? = null,
    val locality: String? = null,
    val country: String? = null,
)

@Serializable
data class BackupClip(
    val id: String,
    val fileName: String,
    val durationMs: Long,
    val createdAt: Long,
)

/** The settings that travel with a backup, under the spec's key names. Each is optional on the way in, so a backup missing one leaves it alone. */
@Serializable
data class BackupSettings(
    @SerialName("theme_id") val themeId: String? = null,
    @SerialName("font_id") val fontId: String? = null,
    val appearance: String? = null,
    @SerialName("reminder_enabled") val reminderEnabled: Boolean? = null,
    @SerialName("reminder_time") val reminderTime: String? = null,
    @SerialName("on_this_day_enabled") val onThisDayEnabled: Boolean? = null,
)
