package `in`.vickyapp.mnemo.backup

import java.io.File
import java.io.IOException

/** A file in the backup location: Drive's `appDataFolder`, or a folder on disk in debug builds. */
data class RemoteFile(
    val id: String,
    val name: String,
    val size: Long? = null,
    /** Lower-case hex, when the store reports one (Drive does for binary files). */
    val sha256: String? = null,
    /** Milliseconds since the epoch. */
    val modifiedAt: Long? = null,
)

/**
 * Where the backup files live. The engine needs only these four operations, which is what lets the same code back
 * up to Drive, to a folder (the debug round trip) and to a fake in tests.
 */
interface BackupStorage {
    suspend fun list(): List<RemoteFile>

    suspend fun download(file: RemoteFile): ByteArray

    /**
     * Writes [data] as [name]: in place of [replacing] when given, as a new file otherwise. Drive allows several
     * files with one name, which is what lets the engine add the new entries blob before the header names it and
     * only then remove the old one.
     */
    suspend fun upload(name: String, data: ByteArray, replacing: RemoteFile? = null): RemoteFile

    suspend fun delete(file: RemoteFile)
}

/** The file names of spec M6. */
object BackupFiles {
    const val HEADER = "mnemo-backup.json"
    const val ENTRIES = "mnemo-entries.bin"
    private const val AUDIO_PREFIX = "audio-"
    private const val AUDIO_SUFFIX = ".bin"

    fun audio(clipId: String) = "$AUDIO_PREFIX$clipId$AUDIO_SUFFIX"

    /** The clip id inside `audio-<clipId>.bin`, or null for any other name. */
    fun clipId(audioName: String): String? {
        if (!audioName.startsWith(AUDIO_PREFIX) || !audioName.endsWith(AUDIO_SUFFIX)) return null
        if (audioName.length <= AUDIO_PREFIX.length + AUDIO_SUFFIX.length) return null
        return audioName.substring(AUDIO_PREFIX.length, audioName.length - AUDIO_SUFFIX.length)
    }

    /** Clip ids name files and go into associated data, so only plain id characters are accepted. */
    fun isSafeClipId(id: String): Boolean =
        id.isNotEmpty() && id.length <= 64 && id.all { it.code < 128 && (it.isLetterOrDigit() || it == '-' || it == '_') }
}

/**
 * A folder on disk standing in for Drive: the debug "Export backup to file" and "Import from file" actions, and
 * tests that want real files. A name is a file, so writing over a name replaces it and there are never two files
 * with one name.
 */
class FolderBackupStorage(private val directory: File) : BackupStorage {
    override suspend fun list(): List<RemoteFile> =
        directory.listFiles { f -> f.isFile && !f.name.endsWith(".tmp") }.orEmpty().sortedBy { it.name }.map {
            RemoteFile(id = it.name, name = it.name, size = it.length(), sha256 = null, modifiedAt = it.lastModified())
        }

    override suspend fun download(file: RemoteFile): ByteArray {
        val target = File(directory, File(file.id).name)
        if (!target.isFile) throw BackupError.NoBackup
        return target.readBytes()
    }

    override suspend fun upload(name: String, data: ByteArray, replacing: RemoteFile?): RemoteFile {
        directory.mkdirs()
        val target = File(directory, File(name).name)
        val temp = File(directory, "${target.name}.tmp")
        temp.writeBytes(data)
        if (!temp.renameTo(target)) {
            temp.delete()
            throw IOException("Could not write the backup file")
        }
        return RemoteFile(id = target.name, name = target.name, size = data.size.toLong(), sha256 = BackupCrypto.sha256Hex(data), modifiedAt = target.lastModified())
    }

    override suspend fun delete(file: RemoteFile) {
        File(directory, File(file.id).name).delete()
    }
}
