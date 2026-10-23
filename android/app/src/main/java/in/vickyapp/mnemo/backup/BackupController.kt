package `in`.vickyapp.mnemo.backup

import `in`.vickyapp.mnemo.data.audio.AudioStore
import `in`.vickyapp.mnemo.data.settings.AppSettings
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.data.settings.SettingsRepository
import `in`.vickyapp.mnemo.domain.AudioClip
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.domain.BackupSchedule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Clock

/** Where a restore reads from: the user's Drive, or (debug builds) a folder on this phone. */
sealed interface RestoreSource {
    data object Drive : RestoreSource
    data class Folder(val directory: File) : RestoreSource
}

/** What the screens show about a backup or restore in progress. */
sealed interface BackupPhase {
    data object Idle : BackupPhase

    /** A short, content-free description of what is happening. */
    data class Working(val kind: Kind) : BackupPhase {
        enum class Kind { BackingUp, Restoring, Exporting }
    }

    /** The reason the last attempt failed. */
    data class Failed(val error: BackupError) : BackupPhase
}

/** The diary as the backup sees it: read whole, and written back in one go. */
interface BackupDiary {
    suspend fun entries(): List<Entry>

    /** Saves every entry in one transaction, keeping each one's own `updatedAt`. */
    suspend fun save(entries: List<Entry>)
}

/** How a scheduled run ended, for WorkManager. */
enum class ScheduledOutcome { Done, Retry }

/**
 * Runs the backup and restore of spec M6 for the app: it owns the key vault, takes the snapshot of the diary, hands it
 * to the engine and keeps the result in settings. All the rules live in [BackupEngine], [BackupMapper] and
 * [BackupSchedule]; this is the glue, and the one place that decides what the screens show.
 */
class BackupController(
    private val settings: SettingsRepository,
    private val diary: BackupDiary,
    private val audio: AudioStore,
    private val vaultStore: BackupVault,
    private val authorizer: DriveAccount,
    private val driveStorage: (wifiOnly: Boolean) -> BackupStorage,
    val debugFolder: File,
    private val clock: Clock,
    private val appVersion: String,
    private val remindersAllowed: () -> Boolean,
    /** Called after a restore changed the diary, so reminders can be planned again. */
    private val onRestored: () -> Unit,
    private val scope: CoroutineScope,
) {
    private val _phase = MutableStateFlow<BackupPhase>(BackupPhase.Idle)
    val phase: StateFlow<BackupPhase> = _phase.asStateFlow()

    private val _vault = MutableStateFlow(vaultStore.load())

    /** What is kept on this phone, or null before a password or key is set. */
    val vault: StateFlow<BackupVaultContents?> = _vault.asStateFlow()

    private val _foreignBackupFound = MutableStateFlow(false)

    /** True after a backup stopped because another phone's backup is in this Google account. */
    val foreignBackupFound: StateFlow<Boolean> = _foreignBackupFound.asStateFlow()

    private val _audioVersion = MutableStateFlow(0)

    /** Bumped whenever an audio file arrives, so a "download recording" row can refresh. */
    val audioVersion: StateFlow<Int> = _audioVersion.asStateFlow()

    private var running: Job? = null

    val isConfigured: Boolean get() = _vault.value != null

    /** The key is wrapped by a written-down key, not a password. */
    val usesRawKey: Boolean get() = _vault.value?.envelope?.kdf?.name == BackupHeader.Kdf.RAW

    private val isBusy: Boolean get() = _phase.value is BackupPhase.Working

    // ---- setting a password or key ----

    /**
     * Wraps the backup key under what the person chose. The key is created the first time and kept after that, so a
     * new password re-wraps it and the audio already in Drive stays good.
     */
    suspend fun setSecret(secret: BackupSecret) {
        val current = _vault.value
        val backupKey = current?.backupKey ?: BackupCrypto.randomBytes(BackupCrypto.KEY_LENGTH)
        // 600,000 PBKDF2 rounds take a moment, so not on the main thread.
        val envelope = withContext(Dispatchers.Default) { BackupKeys.makeEnvelope(backupKey, secret) }
        store(BackupVaultContents(backupKey, envelope, current?.lastHeaderAt))
    }

    private fun store(contents: BackupVaultContents) {
        try {
            vaultStore.save(contents)
        } catch (_: IOException) {
            throw BackupError.CryptoFailure
        }
        _vault.value = contents
    }

    // ---- account ----

    suspend fun beginConnect(): AuthStep = authorizer.begin()

    suspend fun finishConnect(data: android.content.Intent?): AuthStep.Granted = authorizer.finish(data)

    suspend fun disconnect() {
        authorizer.disconnect()
        _foreignBackupFound.value = false
        if (_phase.value is BackupPhase.Failed) _phase.value = BackupPhase.Idle
    }

    fun dismissFailure() {
        if (_phase.value is BackupPhase.Failed) _phase.value = BackupPhase.Idle
    }

    // ---- backing up ----

    /** Whether the schedule says a backup is due right now. */
    suspend fun isDue(): Boolean {
        val s = settings.settings.first()
        return isConfigured && s.backupConnected &&
            BackupSchedule.isDue(s.backupFrequency, s.backupLastAt, s.backupLastFailureAt, clock.millis())
    }

    /** "Back up now": runs in the app's scope, so leaving the screen does not stop it. */
    fun backUpNowInBackground(replaceForeign: Boolean = false) {
        if (isBusy) return
        running = scope.launch { backUpNow(replaceForeign) }
    }

    suspend fun backUpNow(replaceForeign: Boolean = false) {
        if (isBusy) return
        if (!isConfigured) return fail(BackupError.NotConfigured)
        if (!settings.settings.first().backupConnected) return fail(BackupError.NotSignedIn)
        _phase.value = BackupPhase.Working(BackupPhase.Working.Kind.BackingUp)
        try {
            runBackup(driveStorage(settings.settings.first().backupWifiOnly), replaceForeign)
            _foreignBackupFound.value = false
            _phase.value = BackupPhase.Idle
        } catch (e: CancellationException) {
            _phase.value = BackupPhase.Idle
            throw e
        } catch (e: Exception) {
            fail(e)
        }
    }

    /** The WorkManager job: nothing due counts as done, and only a network failure is worth retrying soon. */
    suspend fun runScheduledBackup(): ScheduledOutcome {
        if (!isDue()) return ScheduledOutcome.Done
        backUpNow()
        val failure = (_phase.value as? BackupPhase.Failed)?.error
        return if (failure == BackupError.Network) ScheduledOutcome.Retry else ScheduledOutcome.Done
    }

    /** The debug "Export backup to file": the same pipeline, into a folder. */
    suspend fun debugExport() {
        if (isBusy) return
        _phase.value = BackupPhase.Working(BackupPhase.Working.Kind.Exporting)
        try {
            runBackup(FolderBackupStorage(debugFolder), replaceForeign = true, record = false)
        } finally {
            _phase.value = BackupPhase.Idle
        }
    }

    private suspend fun runBackup(storage: BackupStorage, replaceForeign: Boolean, record: Boolean = true) {
        val vault = _vault.value ?: throw BackupError.NotConfigured
        val s: AppSettings = settings.settings.first()
        val snapshot = BackupMapper.snapshot(diary.entries(), s, audio)
        val options = BackupOptions(includeAudio = s.backupIncludeAudio, replaceForeign = replaceForeign)
        val outcome = BackupEngine(storage, appVersion, clock::millis).backUp(snapshot, vault, options)
        store(vault.copy(lastHeaderAt = outcome.headerCreatedAt))
        if (record) settings.recordBackupSuccess(clock.millis(), outcome.totalBytes)
    }

    // ---- restoring ----

    /** Reads the header, so the screen can ask for a password or a key. */
    suspend fun peekHeader(source: RestoreSource): BackupHeader = BackupEngine(storage(source), appVersion).peekHeader()

    /**
     * Opens the backup with what was typed, merges it into the diary, and only then takes over its key. A wrong
     * password fails before anything is written.
     */
    suspend fun restore(source: RestoreSource, entering: String): MergeSummary {
        if (isBusy) throw BackupError.Cancelled
        if (source is RestoreSource.Drive && !settings.settings.first().backupConnected) throw BackupError.NotSignedIn
        _phase.value = BackupPhase.Working(BackupPhase.Working.Kind.Restoring)
        try {
            val restored = BackupEngine(storage(source), appVersion).restore(entering)
            val plan = BackupMapper.merge(restored.document, diary.entries())
            diary.save(plan.toSave)
            plan.filesToDelete.forEach(audio::delete)
            restored.document.settings?.let { BackupMapper.apply(it, settings, allowReminders = remindersAllowed()) }
            // This phone now backs up into the same set, with the same password, with no further setup.
            store(BackupVaultContents(restored.backupKey, BackupEnvelope(restored.header.kdf, restored.header.wrappedKey), restored.header.createdAt))
            settings.set(SettingKeys.Restored, true)
            _foreignBackupFound.value = false
            onRestored()
            return plan.summary
        } finally {
            _phase.value = BackupPhase.Idle
        }
    }

    /** One voice note, fetched when it is first wanted rather than all at once after a restore. */
    suspend fun fetchAudio(clip: AudioClip) {
        val vault = _vault.value ?: throw BackupError.NotConfigured
        val s = settings.settings.first()
        if (!s.backupConnected) throw BackupError.NotSignedIn
        val data = BackupEngine(driveStorage(s.backupWifiOnly), appVersion).fetchAudio(clip.id, vault.backupKey)
        withContext(Dispatchers.IO) {
            val target = audio.file(clip.fileName)
            val temp = File(target.parentFile, "${target.name}.part")
            temp.writeBytes(data)
            if (!temp.renameTo(target)) {
                temp.delete()
                throw IOException("Could not store the recording")
            }
        }
        _audioVersion.update { it + 1 }
    }

    // ---- pieces ----

    // A restore is the person asking for it on this very screen, perhaps on a new phone that is not on Wi-Fi yet,
    // so "Wi-Fi only" (which is about the automatic backup) does not hold it back.
    private fun storage(source: RestoreSource): BackupStorage = when (source) {
        RestoreSource.Drive -> driveStorage(false)
        is RestoreSource.Folder -> FolderBackupStorage(source.directory)
    }

    private suspend fun fail(error: Throwable) {
        val backup = error as? BackupError ?: BackupError.Network.takeIf { error is IOException } ?: BackupError.Corrupt
        if (backup == BackupError.ForeignBackup) _foreignBackupFound.value = true
        _phase.value = BackupPhase.Failed(backup)
        settings.recordBackupFailure(clock.millis())
    }
}
