package `in`.vickyapp.mnemo.backup

import android.content.Intent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import `in`.vickyapp.mnemo.data.audio.AudioStore
import `in`.vickyapp.mnemo.data.settings.AppSettings
import `in`.vickyapp.mnemo.data.settings.Appearance
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.data.settings.SettingsRepository
import `in`.vickyapp.mnemo.domain.BackupFrequency
import `in`.vickyapp.mnemo.domain.Entry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

private class TestClock(var millis: Long) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = Instant.ofEpochMilli(millis)
}

private class FakeDiary(var entries: List<Entry> = emptyList()) : BackupDiary {
    var saves = 0

    override suspend fun entries() = entries

    override suspend fun save(entries: List<Entry>) {
        saves++
        val byId = this.entries.associateBy { it.id }.toMutableMap()
        entries.forEach { byId[it.id] = it }
        this.entries = byId.values.toList()
    }
}

private class FakeAccount : DriveAccount {
    override suspend fun begin(): AuthStep = AuthStep.Granted("me@example.com")
    override suspend fun finish(data: Intent?) = AuthStep.Granted("me@example.com")
    override suspend fun disconnect() = Unit
    override suspend fun token(forceRefresh: Boolean) = "token"
}

private class MemoryVaultStore : BackupVaultStore {
    var bytes: ByteArray? = null
    override fun load() = bytes
    override fun save(bytes: ByteArray) { this.bytes = bytes }
    override fun delete() { bytes = null }
}

/** One phone: its own diary, vault, settings and audio folder, over a Drive shared between phones. */
private class Phone(
    folder: File,
    val drive: MemoryStorage,
    val clock: TestClock,
    initialEntries: List<Entry> = emptyList(),
) {
    val diary = FakeDiary(initialEntries)
    val vaultStore = MemoryVaultStore()
    val audioDir = File(folder, "audio").also { it.mkdirs() }
    val audio = AudioStore(audioDir)
    val settings = SettingsRepository(
        PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob() + Dispatchers.IO), produceFile = { File(folder, "settings.preferences_pb") }),
    ) { "en-US" }
    var restoredCalls = 0
    var remindersAllowed = true
    val wifiOnlyAsked = mutableListOf<Boolean>()
    var failWith: BackupError? = null

    val controller = BackupController(
        settings = settings,
        diary = diary,
        audio = audio,
        vaultStore = BackupVault(vaultStore),
        authorizer = FakeAccount(),
        driveStorage = { wifiOnly ->
            wifiOnlyAsked += wifiOnly
            failWith?.let { error -> object : BackupStorage by drive { override suspend fun list(): List<RemoteFile> = throw error } } ?: drive
        },
        debugFolder = File(folder, "debug"),
        clock = clock,
        appVersion = "1.0.0",
        remindersAllowed = { remindersAllowed },
        onRestored = { restoredCalls++ },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    )

    suspend fun connect() = settings.setBackupAccount(connected = true, email = "me@example.com")
}

class BackupControllerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val drive = MemoryStorage()
    private val clock = TestClock(1_000_000)
    private val password = "correct horse battery"

    private fun phone(name: String, entries: List<Entry> = emptyList()) = Phone(tmp.newFolder(name), drive, clock, entries)

    @After
    fun noop() = Unit

    private suspend fun configuredPhone(name: String, entries: List<Entry>): Phone = phone(name, entries).also {
        it.connect()
        it.controller.setSecret(BackupSecret.Password(password))
    }

    private fun run(block: suspend () -> Unit) = runBlocking { block() }

    @Test
    fun `a wrong password writes nothing`() = run {
        configuredPhone("old", listOf(testEntry("e1"), testEntry("e2"))).controller.backUpNow()

        val fresh = phone("new")
        fresh.connect()
        val failure = assertThrows(BackupError::class.java) { runBlocking { fresh.controller.restore(RestoreSource.Drive, "not the password") } }

        assertEquals(BackupError.WrongSecret, failure)
        assertEquals("no entry was saved", 0, fresh.diary.saves)
        assertTrue(fresh.diary.entries.isEmpty())
        assertNull("no key was taken over", fresh.controller.vault.value)
        assertFalse("not marked as restored", fresh.settings.settings.first().restored)
        assertEquals(0, fresh.restoredCalls)
        assertEquals(BackupPhase.Idle, fresh.controller.phase.value)
    }

    @Test
    fun `the right password brings the diary back and the phone takes over the backup`() = run {
        val old = configuredPhone("old", listOf(testEntry("e1"), testEntry("e2")))
        old.controller.backUpNow()
        val header = BackupHeader.decode(drive.bytesOf(BackupFiles.HEADER))

        val fresh = phone("new")
        fresh.connect()
        val summary = fresh.controller.restore(RestoreSource.Drive, password)

        assertEquals(MergeSummary(added = 2), summary)
        assertEquals(setOf("e1", "e2"), fresh.diary.entries.map { it.id }.toSet())
        assertEquals("the key is adopted with the header it came from", header.createdAt, fresh.controller.vault.value?.lastHeaderAt)
        assertTrue(fresh.settings.settings.first().restored)
        assertEquals(1, fresh.restoredCalls)

        // The restored phone backs up into the same set at once: no "another phone's backup" question.
        clock.millis += 60_000
        fresh.controller.backUpNow()
        assertEquals(BackupPhase.Idle, fresh.controller.phase.value)
        assertFalse(fresh.controller.foreignBackupFound.value)
    }

    @Test
    fun `a restore keeps what is newer on this phone`() = run {
        configuredPhone("old", listOf(testEntry("shared", updatedAt = 1_000, body = "old text"), testEntry("only-there"))).controller.backUpNow()
        val fresh = phone("new", listOf(testEntry("shared", updatedAt = 5_000, body = "newer local text")))
        fresh.connect()

        val summary = fresh.controller.restore(RestoreSource.Drive, password)

        assertEquals(MergeSummary(added = 1, kept = 1), summary)
        assertEquals("newer local text", fresh.diary.entries.first { it.id == "shared" }.body)
    }

    @Test
    fun `a restore puts the settings back, and a reminder only where notifications are allowed`() = run {
        val old = configuredPhone("old", listOf(testEntry("e1")))
        old.settings.set(SettingKeys.ThemeId, "ocean")
        old.settings.set(SettingKeys.FontId, "literata")
        old.settings.setAppearance(Appearance.Dark)
        old.settings.set(SettingKeys.ReminderEnabled, true)
        old.settings.setReminderTime(java.time.LocalTime.of(7, 30))
        old.controller.backUpNow()

        val blocked = phone("blocked").also { it.connect(); it.remindersAllowed = false }
        blocked.controller.restore(RestoreSource.Drive, password)
        blocked.settings.settings.first().let {
            assertEquals("ocean", it.themeId)
            assertEquals("literata", it.fontId)
            assertEquals(Appearance.Dark, it.appearance)
            assertEquals(java.time.LocalTime.of(7, 30), it.reminderTime)
            assertFalse("a reminder Android would never deliver is not switched on", it.reminderEnabled)
        }

        val allowed = phone("allowed").also { it.connect() }
        allowed.controller.restore(RestoreSource.Drive, password)
        assertTrue(allowed.settings.settings.first().reminderEnabled)
    }

    @Test
    fun `a backup records when it ran and how big it was, and a failure records when it failed`() = run {
        val phone = configuredPhone("p", listOf(testEntry("e1")))
        phone.controller.backUpNow()
        phone.settings.settings.first().let {
            assertEquals(clock.millis, it.backupLastAt)
            assertTrue((it.backupLastSizeBytes ?: 0) > 0)
            assertNull(it.backupLastFailureAt)
        }

        clock.millis += 1000
        phone.failWith = BackupError.Network
        phone.controller.backUpNow()
        assertEquals(BackupPhase.Failed(BackupError.Network), phone.controller.phase.value)
        assertEquals(clock.millis, phone.settings.settings.first().backupLastFailureAt)

        phone.failWith = null
        clock.millis += 1000
        phone.controller.backUpNow()
        assertEquals("success clears the failure", null, phone.settings.settings.first().backupLastFailureAt)
    }

    @Test
    fun `backing up needs a key and a Google account`() = run {
        val bare = phone("bare")
        bare.controller.backUpNow()
        assertEquals(BackupPhase.Failed(BackupError.NotConfigured), bare.controller.phase.value)

        val unconnected = phone("unconnected")
        unconnected.controller.setSecret(BackupSecret.Password(password))
        unconnected.controller.backUpNow()
        assertEquals(BackupPhase.Failed(BackupError.NotSignedIn), unconnected.controller.phase.value)
        assertTrue("nothing was sent", drive.writes == 0)
    }

    @Test
    fun `another phone's backup is flagged, and replaced only when the person confirms`() = run {
        configuredPhone("theirs", listOf(testEntry("theirs"))).controller.backUpNow()

        val mine = phone("mine", listOf(testEntry("mine")))
        mine.connect()
        mine.controller.setSecret(BackupSecret.Password("a different password"))
        mine.controller.backUpNow()
        assertEquals(BackupPhase.Failed(BackupError.ForeignBackup), mine.controller.phase.value)
        assertTrue(mine.controller.foreignBackupFound.value)

        mine.controller.dismissFailure()
        mine.controller.backUpNow(replaceForeign = true)
        assertEquals(BackupPhase.Idle, mine.controller.phase.value)
        assertFalse(mine.controller.foreignBackupFound.value)
        val restored = BackupEngine(drive, "1.0.0").restore("a different password")
        assertEquals(listOf("mine"), restored.document.entries.map { it.id })
    }

    @Test
    fun `the debug export and import round trip through a folder`() = run {
        val old = configuredPhone("old", listOf(testEntry("e1"), testEntry("e2")))
        old.controller.debugExport()
        assertTrue("the same files as Drive", File(old.controller.debugFolder, BackupFiles.HEADER).isFile)
        assertEquals("an export is not a Drive backup", null, old.settings.settings.first().backupLastAt)

        val fresh = phone("new")
        val source = RestoreSource.Folder(old.controller.debugFolder)
        assertEquals(BackupError.WrongSecret, assertThrows(BackupError::class.java) { runBlocking { fresh.controller.restore(source, "wrong password") } })
        assertTrue("a wrong password writes nothing", fresh.diary.entries.isEmpty())

        fresh.controller.restore(source, password)
        assertEquals(setOf("e1", "e2"), fresh.diary.entries.map { it.id }.toSet())
    }

    @Test
    fun `a restore is not held back by Wi-Fi only`() = run {
        configuredPhone("old", listOf(testEntry("e1"))).controller.backUpNow()
        val fresh = phone("new")
        fresh.connect()
        fresh.controller.restore(RestoreSource.Drive, password)
        assertEquals(listOf(false), fresh.wifiOnlyAsked)
    }

    @Test
    fun `a restore needs a Google account`() = run {
        val fresh = phone("new")
        assertEquals(BackupError.NotSignedIn, assertThrows(BackupError::class.java) { runBlocking { fresh.controller.restore(RestoreSource.Drive, password) } })
    }

    @Test
    fun `a new password re-wraps the same backup key, so the audio already in Drive stays good`() = run {
        val phone = configuredPhone("p", emptyList())
        val before = phone.controller.vault.value!!
        phone.controller.setSecret(BackupSecret.Password("a brand new password"))
        val after = phone.controller.vault.value!!
        assertArrayEquals(before.backupKey, after.backupKey)
        assertTrue(before.envelope != after.envelope)
        assertEquals("raw is not password", false, phone.controller.usesRawKey)

        phone.controller.setSecret(BackupSecret.Key(BackupCrypto.makeKey()))
        assertTrue(phone.controller.usesRawKey)
    }

    @Test
    fun `a password that is too short is refused before anything is stored`() = run {
        val phone = phone("p")
        assertEquals(BackupError.PasswordTooShort, assertThrows(BackupError::class.java) { runBlocking { phone.controller.setSecret(BackupSecret.Password("short")) } })
        assertNull(phone.controller.vault.value)
        assertNull(phone.vaultStore.bytes)
    }

    @Test
    fun `due means configured, connected and past the interval`() = run {
        val phone = phone("p")
        assertFalse("nothing set up", phone.controller.isDue())
        phone.connect()
        assertFalse("no key yet", phone.controller.isDue())
        phone.controller.setSecret(BackupSecret.Password(password))
        assertTrue("never backed up", phone.controller.isDue())
        phone.controller.backUpNow()
        assertFalse("just backed up", phone.controller.isDue())
        clock.millis += 8L * 24 * 60 * 60 * 1000
        assertTrue("a week later", phone.controller.isDue())
        phone.settings.set(SettingKeys.BackupFrequency, BackupFrequency.Off.wire)
        assertFalse("off", phone.controller.isDue())
    }

    @Test
    fun `the scheduled job does nothing when nothing is due, and retries only a network failure`() = run {
        val phone = configuredPhone("p", listOf(testEntry("e1")))
        assertEquals(ScheduledOutcome.Done, phone.controller.runScheduledBackup())
        assertTrue("it ran the first backup", phone.settings.settings.first().backupLastAt != null)

        val writes = drive.writes
        assertEquals(ScheduledOutcome.Done, phone.controller.runScheduledBackup())
        assertEquals("nothing was due, so nothing was sent", writes, drive.writes)

        clock.millis += 8L * 24 * 60 * 60 * 1000
        phone.failWith = BackupError.Network
        assertEquals(ScheduledOutcome.Retry, phone.controller.runScheduledBackup())
        clock.millis += BackupSchedule_RETRY
        phone.failWith = BackupError.Drive(500)
        assertEquals("a Drive refusal waits for the next period", ScheduledOutcome.Done, phone.controller.runScheduledBackup())
    }

    @Test
    fun `an audio clip is fetched, decrypted and stored where the entry expects it`() = run {
        val old = configuredPhone("old", listOf(testEntry("e1", clips = listOf("clip1"))))
        val bytes = ByteArray(500) { (it % 251).toByte() }
        File(old.audioDir, "clip1.m4a").writeBytes(bytes)
        old.controller.backUpNow()

        val fresh = phone("new")
        fresh.connect()
        fresh.controller.restore(RestoreSource.Drive, password)
        val clip = fresh.diary.entries.single().audio.single()
        assertFalse("restored lazily: no audio yet", fresh.audio.exists(clip.fileName))

        fresh.controller.fetchAudio(clip)

        assertArrayEquals(bytes, fresh.audio.file(clip.fileName).readBytes())
        assertEquals(1, fresh.controller.audioVersion.value)
        assertNotNull(fresh.audio.file(clip.fileName))
    }

    @Test
    fun `settings in a default install leave the backup on weekly, Wi-Fi only and with voice`() = run {
        val defaults = AppSettings()
        assertEquals(BackupFrequency.Weekly, defaults.backupFrequency)
        assertTrue(defaults.backupWifiOnly)
        assertTrue(defaults.backupIncludeAudio)
        assertFalse(defaults.backupConnected)
    }

    private companion object {
        const val BackupSchedule_RETRY = 31L * 60 * 1000
    }
}
