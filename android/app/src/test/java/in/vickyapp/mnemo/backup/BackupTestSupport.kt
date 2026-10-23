package `in`.vickyapp.mnemo.backup

import `in`.vickyapp.mnemo.domain.AudioClip
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.domain.EntrySource
import java.time.LocalDate

/** Drive in memory: files have ids, a name may be used by several files (as in Drive), and every write is counted. */
class MemoryStorage : BackupStorage {
    private class Stored(var file: RemoteFile, var bytes: ByteArray)

    private val files = LinkedHashMap<String, Stored>()
    private var counter = 0
    private var clock = 1_000L

    val uploads = mutableListOf<String>()
    val deletes = mutableListOf<String>()
    val downloads = mutableListOf<String>()
    val writes: Int get() = uploads.size + deletes.size

    /** Make an upload fail: called with the name and how many uploads of that name came before. */
    var failUpload: (name: String, earlier: Int) -> Boolean = { _, _ -> false }

    val names: List<String> get() = files.values.map { it.file.name }

    fun bytesOf(name: String): ByteArray = files.values.last { it.file.name == name }.bytes

    fun corrupt(name: String) {
        val stored = files.values.last { it.file.name == name }
        stored.bytes = stored.bytes.copyOf().also { it[0] = (it[0].toInt() xor 0x55).toByte() }
        stored.file = stored.file.copy(sha256 = BackupCrypto.sha256Hex(stored.bytes))
    }

    /** Puts a file straight in, as if another install or an interrupted backup had. */
    fun plant(name: String, bytes: ByteArray) {
        val id = "f${++counter}"
        files[id] = Stored(RemoteFile(id, name, bytes.size.toLong(), BackupCrypto.sha256Hex(bytes), ++clock), bytes)
    }

    override suspend fun list(): List<RemoteFile> = files.values.map { it.file }

    override suspend fun download(file: RemoteFile): ByteArray {
        downloads += file.name
        return (files[file.id] ?: throw BackupError.NoBackup).bytes
    }

    override suspend fun upload(name: String, data: ByteArray, replacing: RemoteFile?): RemoteFile {
        if (failUpload(name, uploads.count { it == name })) throw BackupError.Network
        uploads += name
        plant(name, data)
        val created = files.values.last().file
        if (replacing != null) {
            files.remove(replacing.id)
            deletes += replacing.name
        }
        return created
    }

    override suspend fun delete(file: RemoteFile) {
        deletes += file.name
        files.remove(file.id)
    }
}

fun testEntry(id: String, updatedAt: Long = 1_000, body: String = "body of $id", clips: List<String> = emptyList()) = Entry(
    id = id,
    createdAt = 500,
    updatedAt = updatedAt,
    entryDate = LocalDate.of(2026, 10, 24),
    title = "title of $id",
    body = body,
    mood = 4,
    tags = listOf("a", "b"),
    location = null,
    audio = clips.map { AudioClip(it, "$it.m4a", 4200, 600) },
    source = EntrySource.Typed,
    starred = false,
)

fun fastEnvelope(backupKey: ByteArray, password: String = "correct horse battery") =
    BackupKeys.makeEnvelope(backupKey, BackupSecret.Password(password), iterations = 1000)

fun vaultOf(password: String = "correct horse battery", lastHeaderAt: Long? = null, key: ByteArray = ByteArray(32) { it.toByte() }) =
    BackupVaultContents(key, fastEnvelope(key, password), lastHeaderAt)
