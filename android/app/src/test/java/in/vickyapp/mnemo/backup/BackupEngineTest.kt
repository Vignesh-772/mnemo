package `in`.vickyapp.mnemo.backup

import `in`.vickyapp.mnemo.data.settings.AppSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupEngineTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val storage = MemoryStorage()
    private var now = 10_000L
    private val engine = BackupEngine(storage, appVersion = "1.0.0", now = { now })
    private val password = "correct horse battery"

    private fun snapshot(vararg entries: `in`.vickyapp.mnemo.domain.Entry, audio: Map<String, ByteArray> = emptyMap()): BackupSnapshot {
        val files = audio.mapValues { (id, bytes) -> tmp.newFile("$id.m4a").also { it.writeBytes(bytes) } }
        return BackupSnapshot(BackupMapper.document(entries.toList(), AppSettings()), files)
    }

    private fun run(block: suspend () -> Unit) = runBlocking { block() }

    @Test
    fun `a backup opens with the same password and holds the same entries`() = run {
        val vault = vaultOf(password)
        val snap = snapshot(testEntry("e1"), testEntry("e2"))
        engine.backUp(snap, vault, BackupOptions(includeAudio = true))

        val restored = engine.restore(password)
        assertEquals("the diary comes back whole", snap.document, restored.document)
        assertArrayEquals("with the backup key that opened it", vault.backupKey, restored.backupKey)
        assertEquals("the header says who wrote it", "android", restored.header.app)
    }

    @Test
    fun `a wrong password fails before any entry is read, and nothing is written`() = run {
        engine.backUp(snapshot(testEntry("e1")), vaultOf(password), BackupOptions(true))
        val writesBefore = storage.writes
        storage.downloads.clear()

        assertEquals(BackupError.WrongSecret, assertThrows(BackupError::class.java) { runBlocking { engine.restore("not the password") } })
        assertEquals("only the header was fetched, never the entries blob", listOf(BackupFiles.HEADER), storage.downloads)
        assertEquals("a restore never writes to Drive", writesBefore, storage.writes)
    }

    @Test
    fun `the header is written last, so an interrupted backup leaves the previous one readable`() = run {
        val vault = vaultOf(password)
        engine.backUp(snapshot(testEntry("e1", body = "first")), vault, BackupOptions(true))
        val first = engine.restore(password).document

        storage.failUpload = { name, _ -> name == BackupFiles.HEADER }
        assertThrows(BackupError::class.java) {
            runBlocking { engine.backUp(snapshot(testEntry("e1", body = "second")), vault, BackupOptions(true)) }
        }
        storage.failUpload = { _, _ -> false }

        assertEquals("still the first backup, whole", first, engine.restore(password).document)
        assertEquals("the new entries blob was added beside the old one, never over it", 2, storage.names.count { it == BackupFiles.ENTRIES })
    }

    @Test
    fun `a finished backup leaves one header and one entries blob`() = run {
        val vault = vaultOf(password)
        engine.backUp(snapshot(testEntry("e1")), vault, BackupOptions(true))
        engine.backUp(snapshot(testEntry("e1", body = "again")), vault.copy(lastHeaderAt = null), BackupOptions(true))
        assertEquals(1, storage.names.count { it == BackupFiles.HEADER })
        assertEquals(1, storage.names.count { it == BackupFiles.ENTRIES })
    }

    @Test
    fun `an audio clip is uploaded once and skipped on every later backup`() = run {
        val vault = vaultOf(password)
        val snap = snapshot(testEntry("e1", clips = listOf("clip1")), audio = mapOf("clip1" to ByteArray(300) { it.toByte() }))
        val first = engine.backUp(snap, vault, BackupOptions(true))
        assertEquals(1, first.uploadedClips)

        now += 1000
        val second = engine.backUp(snap, vault.copy(lastHeaderAt = first.headerCreatedAt), BackupOptions(true))
        assertEquals("the clip is already there", 0, second.uploadedClips)
        assertEquals("one upload of the clip in all", 1, storage.uploads.count { it == BackupFiles.audio("clip1") })
        assertEquals("and the header still lists it", listOf("clip1"), engine.peekHeader().audio.map { it.id })
    }

    @Test
    fun `a clip comes back decrypted when fetched later`() = run {
        val vault = vaultOf(password)
        val bytes = ByteArray(1000) { (it * 3).toByte() }
        engine.backUp(snapshot(testEntry("e1", clips = listOf("clip1")), audio = mapOf("clip1" to bytes)), vault, BackupOptions(true))
        assertArrayEquals(bytes, engine.fetchAudio("clip1", vault.backupKey))
        assertEquals("a clip nobody backed up", BackupError.NoBackup, assertThrows(BackupError::class.java) { runBlocking { engine.fetchAudio("other", vault.backupKey) } })
        assertEquals("an id that could name a path", BackupError.Corrupt, assertThrows(BackupError::class.java) { runBlocking { engine.fetchAudio("../x", vault.backupKey) } })
    }

    @Test
    fun `the audio of a deleted entry is removed from Drive`() = run {
        val vault = vaultOf(password)
        val first = engine.backUp(snapshot(testEntry("e1", clips = listOf("clip1")), audio = mapOf("clip1" to ByteArray(50))), vault, BackupOptions(true))
        assertTrue(storage.names.contains(BackupFiles.audio("clip1")))

        now += 1000
        engine.backUp(snapshot(testEntry("e2")), vault.copy(lastHeaderAt = first.headerCreatedAt), BackupOptions(true))
        assertFalse("orphans go", storage.names.contains(BackupFiles.audio("clip1")))
        assertEquals(emptyList<String>(), engine.peekHeader().audio.map { it.id })
    }

    @Test
    fun `with voice recordings off, no audio is uploaded and what is there stays`() = run {
        val vault = vaultOf(password)
        val withClip = snapshot(testEntry("e1", clips = listOf("clip1", "clip2")), audio = mapOf("clip1" to ByteArray(20), "clip2" to ByteArray(20)))
        val first = engine.backUp(withClip, vault, BackupOptions(includeAudio = true))
        storage.uploads.clear()

        now += 1000
        val second = engine.backUp(withClip, vault.copy(lastHeaderAt = first.headerCreatedAt), BackupOptions(includeAudio = false))
        assertEquals(0, second.uploadedClips)
        assertFalse("no audio upload", storage.uploads.any { it.startsWith("audio-") })
        assertEquals("already-uploaded clips are kept", listOf("clip1", "clip2"), engine.peekHeader().audio.map { it.id })
    }

    @Test
    fun `a clip whose file is not on this phone is left alone`() = run {
        val outcome = engine.backUp(snapshot(testEntry("e1", clips = listOf("away"))), vaultOf(password), BackupOptions(true))
        assertEquals(0, outcome.uploadedClips)
        assertTrue(engine.peekHeader().audio.isEmpty())
    }

    @Test
    fun `another phone's backup is never overwritten without confirmation`() = run {
        val other = vaultOf("the other phone's password", key = ByteArray(32) { (it + 100).toByte() })
        BackupEngine(storage, "1.0.0", { 5_000 }, app = "ios").backUp(snapshot(testEntry("theirs")), other, BackupOptions(true))
        val headersBefore = storage.bytesOf(BackupFiles.HEADER)

        val mine = vaultOf(password)
        assertEquals(BackupError.ForeignBackup, assertThrows(BackupError::class.java) { runBlocking { engine.backUp(snapshot(testEntry("mine")), mine, BackupOptions(true)) } })
        assertArrayEquals("nothing changed in Drive", headersBefore, storage.bytesOf(BackupFiles.HEADER))

        engine.backUp(snapshot(testEntry("mine")), mine, BackupOptions(true, replaceForeign = true))
        assertEquals("confirmed: now it is this phone's", listOf("mine"), engine.restore(password).document.entries.map { it.id })
    }

    @Test
    fun `a phone recognises its own backup by the header it wrote, or by the key wrapping it restored`() = run {
        val vault = vaultOf(password)
        val first = engine.backUp(snapshot(testEntry("e1")), vault, BackupOptions(true))
        now += 1000
        // The same install, remembering the header it wrote:
        engine.backUp(snapshot(testEntry("e1")), vault.copy(lastHeaderAt = first.headerCreatedAt), BackupOptions(true))
        // A phone that restored this backup holds the same wrapped key but never wrote the header:
        now += 1000
        engine.backUp(snapshot(testEntry("e1")), vault.copy(lastHeaderAt = null), BackupOptions(true))
        assertEquals(1, storage.names.count { it == BackupFiles.HEADER })
    }

    @Test
    fun `a backup in a newer format is never overwritten by this older app`() = run {
        val header = BackupHeader(createdAt = 1, kdf = BackupHeader.Kdf(BackupHeader.Kdf.RAW), wrappedKey = BackupHeader.Sealed("", ""), entries = BackupHeader.Entries("", ""))
        storage.plant(BackupFiles.HEADER, String(header.encode()).replace("\"version\":1", "\"version\":2").toByteArray())
        assertEquals(BackupError.UnsupportedVersion(2), assertThrows(BackupError::class.java) { runBlocking { engine.peekHeader() } })
        assertEquals(BackupError.UnsupportedVersion(2), assertThrows(BackupError::class.java) { runBlocking { engine.backUp(snapshot(testEntry("e1")), vaultOf(password), BackupOptions(true)) } })
        assertEquals("nothing was written", 0, storage.writes)
    }

    @Test
    fun `an unreadable header is replaced by a fresh backup`() = run {
        storage.plant(BackupFiles.HEADER, "not json at all".toByteArray())
        engine.backUp(snapshot(testEntry("e1")), vaultOf(password), BackupOptions(true))
        assertEquals(listOf("e1"), engine.restore(password).document.entries.map { it.id })
        assertEquals(1, storage.names.count { it == BackupFiles.HEADER })
    }

    @Test
    fun `a damaged entries blob is caught by the digest before it is decrypted`() = run {
        engine.backUp(snapshot(testEntry("e1")), vaultOf(password), BackupOptions(true))
        storage.corrupt(BackupFiles.ENTRIES)
        assertEquals(BackupError.ChecksumMismatch, assertThrows(BackupError::class.java) { runBlocking { engine.restore(password) } })
    }

    @Test
    fun `when an interrupted backup left two entries blobs, the one the header describes is read`() = run {
        engine.backUp(snapshot(testEntry("e1", body = "described")), vaultOf(password), BackupOptions(true))
        storage.plant(BackupFiles.ENTRIES, "half of a newer blob".toByteArray())
        assertEquals("described", engine.restore(password).document.entries.single().body)
    }

    @Test
    fun `a backup protected by a written-down key opens with that key and only that key`() = run {
        val key = BackupCrypto.makeKey()
        val backupKey = ByteArray(32) { (it * 5).toByte() }
        val vault = BackupVaultContents(backupKey, BackupKeys.makeEnvelope(backupKey, BackupSecret.Key(key)), null)
        assertEquals("raw", vault.envelope.kdf.name)
        assertEquals("iOS writes the same: no iterations", 0, vault.envelope.kdf.iterations)
        assertEquals("and no salt", "", vault.envelope.kdf.salt)

        engine.backUp(snapshot(testEntry("e1")), vault, BackupOptions(true))
        assertEquals(BackupHeader.Kdf.RAW, engine.peekHeader().kdf.name)
        assertEquals(listOf("e1"), engine.restore(BackupCrypto.displayKey(key)).document.entries.map { it.id })
        assertEquals(BackupError.WrongSecret, assertThrows(BackupError::class.java) { runBlocking { engine.restore(BackupCrypto.displayKey(BackupCrypto.makeKey())) } })
    }

    @Test
    fun `the header's timestamp always moves forward, even if the clock does not`() = run {
        val vault = vaultOf(password)
        val first = engine.backUp(snapshot(testEntry("e1")), vault, BackupOptions(true))
        val second = engine.backUp(snapshot(testEntry("e1")), vault.copy(lastHeaderAt = first.headerCreatedAt), BackupOptions(true))
        assertTrue("a backup is always newer than the one before", second.headerCreatedAt > first.headerCreatedAt)
    }

    @Test
    fun `the reported size is the header, the entries and the audio together`() = run {
        val outcome = engine.backUp(snapshot(testEntry("e1", clips = listOf("c")), audio = mapOf("c" to ByteArray(100))), vaultOf(password), BackupOptions(true))
        val expected = storage.bytesOf(BackupFiles.HEADER).size + storage.bytesOf(BackupFiles.ENTRIES).size + storage.bytesOf(BackupFiles.audio("c")).size
        assertEquals(expected.toLong(), outcome.totalBytes)
    }
}
