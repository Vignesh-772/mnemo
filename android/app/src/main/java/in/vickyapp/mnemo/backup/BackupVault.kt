package `in`.vickyapp.mnemo.backup

import `in`.vickyapp.mnemo.data.security.KeyUnwrapException
import `in`.vickyapp.mnemo.data.security.KeyWrapper
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException

/**
 * What stays on the device: the backup key and how it was wrapped, together so they cannot drift apart. Signing out
 * of Google leaves them alone (spec M6).
 */
@Serializable
class BackupVaultContents(
    val backupKey: ByteArray,
    val envelope: BackupEnvelope,
    /** `createdAt` of the header this install wrote last, or adopted from a restore: how it tells its own backup from another phone's. */
    val lastHeaderAt: Long? = null,
) {
    fun copy(lastHeaderAt: Long?) = BackupVaultContents(backupKey, envelope, lastHeaderAt)

    override fun equals(other: Any?) = other is BackupVaultContents && backupKey.contentEquals(other.backupKey) &&
        envelope == other.envelope && lastHeaderAt == other.lastHeaderAt

    override fun hashCode() = 31 * (31 * backupKey.contentHashCode() + envelope.hashCode()) + (lastHeaderAt?.hashCode() ?: 0)

    // Never printed: the key must not reach a log or a crash report through a stray toString.
    override fun toString() = "BackupVaultContents(lastHeaderAt=$lastHeaderAt)"
}

/** Where the vault's bytes rest. Production wraps them with an Android Keystore key; tests use memory. */
interface BackupVaultStore {
    fun load(): ByteArray?
    fun save(bytes: ByteArray)
    fun delete()
}

/**
 * A file in `filesDir` holding the vault wrapped by the Keystore ([KeyWrapper]), the same arrangement as the
 * database key (`db.key`, spec §9): without this device's Keystore key the file is noise.
 */
class WrappedFileVaultStore(private val file: File, private val wrapper: KeyWrapper) : BackupVaultStore {
    override fun load(): ByteArray? {
        if (!file.isFile) return null
        return try {
            wrapper.unwrap(file.readBytes())
        } catch (_: KeyUnwrapException) {
            // A vault that cannot be opened is no vault: the person sets a password again.
            null
        }
    }

    /** Write-then-rename: a crash leaves the old vault or the new one, never half of one. */
    override fun save(bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeBytes(wrapper.wrap(bytes))
        if (!temp.renameTo(file)) {
            temp.delete()
            throw IOException("Could not store the backup key")
        }
    }

    override fun delete() {
        file.delete()
    }
}

/** Reads and writes the vault through a store. Bytes that no longer decode count as no vault at all, the safe reading. */
class BackupVault(private val store: BackupVaultStore) {
    fun load(): BackupVaultContents? {
        val bytes = runCatching { store.load() }.getOrNull() ?: return null
        return try {
            BackupJson.decodeFromString(BackupVaultContents.serializer(), bytes.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    fun save(contents: BackupVaultContents) {
        store.save(BackupJson.encodeToString(BackupVaultContents.serializer(), contents).toByteArray(Charsets.UTF_8))
    }

    fun clear() {
        store.delete()
    }
}
