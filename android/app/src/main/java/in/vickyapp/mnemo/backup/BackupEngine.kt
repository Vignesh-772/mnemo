package `in`.vickyapp.mnemo.backup

import java.io.File
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/** What to back up, taken first and then handed to the engine, which can run anywhere. */
class BackupSnapshot(
    val document: BackupDocument,
    /** Clip id to the audio file on this device, for the clips whose file is there. */
    val audioFiles: Map<String, File>,
)

class BackupOptions(
    val includeAudio: Boolean,
    /** Overwrite another install's backup instead of stopping with [BackupError.ForeignBackup]. */
    val replaceForeign: Boolean = false,
)

class BackupOutcome(
    val headerCreatedAt: Long,
    /** Everything now in the backup: header, entries and the audio the header lists. */
    val totalBytes: Long,
    val uploadedClips: Int,
)

/** A backup that opened: the entries and settings, and the key that opened it. Nothing is written anywhere until the caller has all of it. */
class RestoredBackup(val document: BackupDocument, val backupKey: ByteArray, val header: BackupHeader)

/**
 * The backup and restore pipelines of spec M6, over any [BackupStorage]; the same algorithm as the iOS engine, so a
 * backup written by either app restores on the other.
 *
 * A backup is written so that an interruption never leaves the previous one unreadable: audio first (each clip
 * once, never changed), then the new entries blob as a new file, then the header, which names it, and only then
 * the clean-up of the old blob and of orphans.
 */
class BackupEngine(
    private val storage: BackupStorage,
    private val appVersion: String,
    private val now: () -> Long = System::currentTimeMillis,
    private val app: String = "android",
) {
    suspend fun backUp(snapshot: BackupSnapshot, vault: BackupVaultContents, options: BackupOptions): BackupOutcome {
        val remote = storage.list()
        val headerFile = newest(BackupFiles.HEADER, remote)

        // Whose backup is already there? An unreadable header is replaced; one from a newer format
        // (UnsupportedVersion) is never overwritten by this older app.
        var previous: BackupHeader? = null
        if (headerFile != null) {
            val data = storage.download(headerFile)
            previous = try {
                BackupHeader.decode(data)
            } catch (_: BackupError.Corrupt) {
                null
            }
        }
        val isOurs = previous?.let { it.createdAt == vault.lastHeaderAt || it.wrappedKey == vault.envelope.wrappedKey } ?: true
        if (previous != null && !isOurs && !options.replaceForeign) throw BackupError.ForeignBackup

        val remoteByName = remote.groupBy { it.name }.mapValues { it.value.first() }
        val wanted = snapshot.document.entries.flatMap { e -> e.audio.map { it.id } }.filter(BackupFiles::isSafeClipId).toSet()

        // Clips already in Drive under this key are kept as they are: uploaded once, never again.
        val audio = sortedMapOf<String, BackupHeader.Audio>()
        if (isOurs && previous != null) {
            for (clip in previous.audio) {
                if (clip.id !in wanted) continue
                val file = remoteByName[BackupFiles.audio(clip.id)] ?: continue
                if (file.size == null || file.size == clip.size) audio[clip.id] = clip
            }
        }

        var uploadedClips = 0
        if (options.includeAudio) {
            for (id in wanted.sorted()) {
                if (id in audio) continue
                coroutineContext.ensureActive()
                // A clip whose file is not on this phone (restored, not fetched yet) is left alone.
                val plain = snapshot.audioFiles[id]?.let { runCatching(it::readBytes).getOrNull() } ?: continue
                val nonce = BackupCrypto.randomBytes(BackupCrypto.NONCE_LENGTH)
                val blob = BackupCrypto.seal(plain, vault.backupKey, nonce, BackupCrypto.audioAad(id))
                val name = BackupFiles.audio(id)
                storage.upload(name, blob, remoteByName[name])
                audio[id] = BackupHeader.Audio(id, BackupKeys.b64(nonce), blob.size.toLong())
                uploadedClips++
            }
        }

        // The entries blob goes up as a new file; the old one stays until the header names this one.
        coroutineContext.ensureActive()
        val entriesNonce = BackupCrypto.randomBytes(BackupCrypto.NONCE_LENGTH)
        val entriesBlob = BackupCrypto.seal(
            BackupCrypto.deflate(snapshot.document.encode()), vault.backupKey, entriesNonce, BackupCrypto.ENTRIES_AAD,
        )
        val newEntries = storage.upload(BackupFiles.ENTRIES, entriesBlob, replacing = null)

        var createdAt = now()
        if (previous != null) createdAt = maxOf(createdAt, previous.createdAt + 1)
        vault.lastHeaderAt?.let { createdAt = maxOf(createdAt, it + 1) }
        val header = BackupHeader(
            createdAt = createdAt,
            app = app,
            appVersion = appVersion,
            kdf = vault.envelope.kdf,
            wrappedKey = vault.envelope.wrappedKey,
            entries = BackupHeader.Entries(BackupKeys.b64(entriesNonce), BackupCrypto.sha256Hex(entriesBlob)),
            audio = audio.values.toList(),
        )
        val headerData = header.encode()
        val newHeader = storage.upload(BackupFiles.HEADER, headerData, headerFile)

        // The backup is complete. What follows is tidying, and a failure here costs nothing.
        for (file in remote) {
            val stale = when {
                file.name == BackupFiles.ENTRIES -> file.id != newEntries.id
                file.name == BackupFiles.HEADER -> file.id != newHeader.id
                else -> BackupFiles.clipId(file.name)?.let { it !in wanted } ?: false
            }
            if (stale) runCatching { storage.delete(file) }
        }

        val total = headerData.size + entriesBlob.size + audio.values.sumOf { it.size }
        return BackupOutcome(createdAt, total, uploadedClips)
    }

    /** The header alone, so the screen knows whether to ask for a password or a key. */
    suspend fun peekHeader(): BackupHeader = readHeader(storage.list())

    /**
     * Opens the backup with what the person typed. It fails with [BackupError.WrongSecret] before any entry is read,
     * and it writes nothing; the caller applies the result.
     */
    suspend fun restore(entering: String): RestoredBackup {
        val files = storage.list()
        val header = readHeader(files)
        val keyBytes = BackupKeys.unwrap(header.kdf, header.wrappedKey, entering)

        val blob = entriesBlob(header, files)
        val nonce = BackupKeys.unb64(header.entries.nonce) ?: throw BackupError.Corrupt
        val deflated = BackupCrypto.open(blob, keyBytes, nonce, BackupCrypto.ENTRIES_AAD)
        val document = BackupDocument.decode(BackupCrypto.inflate(deflated))
        return RestoredBackup(document, keyBytes, header)
    }

    /** One audio clip, decrypted, for the lazy fetch after a restore. */
    suspend fun fetchAudio(clipId: String, backupKey: ByteArray): ByteArray {
        if (!BackupFiles.isSafeClipId(clipId)) throw BackupError.Corrupt
        val files = storage.list()
        val header = readHeader(files)
        val info = header.audio.firstOrNull { it.id == clipId } ?: throw BackupError.NoBackup
        val nonce = BackupKeys.unb64(info.nonce) ?: throw BackupError.NoBackup
        val file = files.firstOrNull { it.name == BackupFiles.audio(clipId) } ?: throw BackupError.NoBackup
        return BackupCrypto.open(storage.download(file), backupKey, nonce, BackupCrypto.audioAad(clipId))
    }

    private suspend fun readHeader(files: List<RemoteFile>): BackupHeader {
        val file = newest(BackupFiles.HEADER, files) ?: throw BackupError.NoBackup
        return BackupHeader.decode(storage.download(file))
    }

    /**
     * The entries blob the header describes. If an interrupted backup left a second file with the same name, the one
     * with the right digest is read, never a half-finished newer one.
     */
    private suspend fun entriesBlob(header: BackupHeader, files: List<RemoteFile>): ByteArray {
        val expected = header.entries.sha256.lowercase()
        val candidates = files.filter { it.name == BackupFiles.ENTRIES }
        if (candidates.isEmpty()) throw BackupError.Corrupt
        for (file in candidates.sortedByDescending { it.sha256 == expected }) {
            val data = storage.download(file)
            if (BackupCrypto.sha256Hex(data) == expected) return data
        }
        throw BackupError.ChecksumMismatch
    }

    private fun newest(name: String, files: List<RemoteFile>): RemoteFile? =
        files.filter { it.name == name }.maxByOrNull { it.modifiedAt ?: Long.MIN_VALUE }
}
