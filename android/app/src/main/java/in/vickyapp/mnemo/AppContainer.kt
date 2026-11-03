package `in`.vickyapp.mnemo

import android.app.Application
import android.os.SystemClock
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import `in`.vickyapp.mnemo.backup.BackupController
import `in`.vickyapp.mnemo.backup.BackupDiary
import `in`.vickyapp.mnemo.backup.BackupError
import `in`.vickyapp.mnemo.backup.BackupScheduler
import `in`.vickyapp.mnemo.backup.BackupVault
import `in`.vickyapp.mnemo.backup.DriveAuthorizer
import `in`.vickyapp.mnemo.backup.DriveClient
import `in`.vickyapp.mnemo.backup.WrappedFileVaultStore
import `in`.vickyapp.mnemo.backup.isOnMeteredNetwork
import `in`.vickyapp.mnemo.data.EntryRepository
import `in`.vickyapp.mnemo.data.WallpaperStore
import `in`.vickyapp.mnemo.data.audio.AudioStore
import `in`.vickyapp.mnemo.data.db.DatabaseFactory
import `in`.vickyapp.mnemo.data.db.MnemoDatabase
import `in`.vickyapp.mnemo.data.security.KeystoreKeyWrapper
import `in`.vickyapp.mnemo.data.security.PassphraseStore
import `in`.vickyapp.mnemo.data.settings.AppSettings
import `in`.vickyapp.mnemo.data.settings.SettingsRepository
import `in`.vickyapp.mnemo.domain.AppearanceResolver
import `in`.vickyapp.mnemo.domain.AppearanceState
import `in`.vickyapp.mnemo.domain.Entitlements
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.domain.RemoteValues
import `in`.vickyapp.mnemo.location.LocationService
import `in`.vickyapp.mnemo.platform.AppLockController
import `in`.vickyapp.mnemo.platform.CrashMarker
import `in`.vickyapp.mnemo.platform.FirebaseServices
import `in`.vickyapp.mnemo.platform.InAppUpdater
import `in`.vickyapp.mnemo.platform.ReviewCoordinator
import `in`.vickyapp.mnemo.platform.Sharing
import `in`.vickyapp.mnemo.platform.SystemDefaultClock
import `in`.vickyapp.mnemo.platform.ads.AdsService
import `in`.vickyapp.mnemo.platform.ads.RewardOutcome
import `in`.vickyapp.mnemo.domain.ProDay
import `in`.vickyapp.mnemo.platform.billing.BillingGateway
import `in`.vickyapp.mnemo.platform.billing.EntitlementCache
import `in`.vickyapp.mnemo.platform.billing.EntitlementStore
import `in`.vickyapp.mnemo.platform.billing.PlayBillingGateway
import `in`.vickyapp.mnemo.platform.createFirebaseServices
import `in`.vickyapp.mnemo.reminders.Notifier
import `in`.vickyapp.mnemo.reminders.ReminderScheduler
import `in`.vickyapp.mnemo.ui.theme.MnemoFonts
import `in`.vickyapp.mnemo.domain.ThemeCatalog
import `in`.vickyapp.mnemo.voice.VoiceRecorder
import `in`.vickyapp.mnemo.voice.whisper.ClipTranscriber
import `in`.vickyapp.mnemo.voice.whisper.WhisperModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.Clock
import java.time.LocalDate
import java.util.Locale

/**
 * Manual dependency injection (spec §2): one object that owns every long-lived service. Things that
 * touch disk or the Keystore are lazy, so the process can start fast and a receiver pays only for
 * what it uses.
 */
class AppContainer(private val app: Application) {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val clock: Clock = SystemDefaultClock

    private val _today = MutableStateFlow(LocalDate.now(clock))
    private val _foregrounds = MutableStateFlow(0)

    /** Counts trips to the foreground, so time-based rules (such as the update snooze) are re-checked on each. */
    val foregrounds: StateFlow<Int> = _foregrounds

    /** Today's date, refreshed whenever the app comes to the foreground so headers roll over at midnight. */
    val today: StateFlow<LocalDate> = _today

    private val settingsStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        produceFile = { app.preferencesDataStoreFile("mnemo_settings") },
    )
    val settings = SettingsRepository(settingsStore) { Locale.getDefault().toLanguageTag() }

    /** Latest settings for code that cannot suspend, such as lifecycle callbacks. `null` until the first read. */
    val settingsState: StateFlow<AppSettings?> =
        settings.settings.stateIn(applicationScope, SharingStarted.Eagerly, null)

    val audioStore = AudioStore(File(app.filesDir, "audio"))

    val database: MnemoDatabase by lazy {
        DatabaseFactory.create(app, PassphraseStore(File(app.filesDir, PassphraseStore.FILE_NAME), KeystoreKeyWrapper()))
    }

    val entries: EntryRepository by lazy {
        EntryRepository(database.entryDao(), audioStore, clock, onChanged = {
            applicationScope.launch(Dispatchers.IO) { reminders.rescheduleAll() }
        })
    }

    val themes: ThemeCatalog by lazy {
        runCatching { ThemeCatalog.parse(app.assets.open("themes.json").bufferedReader().use { it.readText() }) }
            .getOrDefault(ThemeCatalog.BUILT_IN)
    }
    val fonts = MnemoFonts(app.assets)

    val firebase: FirebaseServices = createFirebaseServices(app)

    /** Remote Config with the Debug menu's overrides applied on top, in debug builds only (spec §6). */
    val config: StateFlow<RemoteValues> = combine(
        firebase.remoteConfig.values,
        settings.settings.map { it.debugOverrides }.distinctUntilChanged(),
    ) { remote, overrides -> if (BuildConfig.DEBUG) remote.withOverrides(overrides) else remote }
        .stateIn(applicationScope, SharingStarted.Eagerly, RemoteValues())

    // ---- M5: Pro, entitlements, appearance ----

    val wallpapers = WallpaperStore(File(app.filesDir, "wallpaper"), app.contentResolver)

    private val billing: BillingGateway by lazy { PlayBillingGateway(app) }

    private val entitlementCache = object : EntitlementCache {
        override val cached: Flow<Entitlements> = settings.settings.map { it.cachedEntitlements }.distinctUntilChanged()

        override suspend fun save(entitlements: Entitlements) = settings.saveEntitlements(entitlements)
    }

    val entitlements: EntitlementStore by lazy {
        EntitlementStore(
            gateway = billing,
            cache = entitlementCache,
            debugOverrides = settings.settings.map { it.debugOverrides }.distinctUntilChanged(),
            catalog = themes,
            clock = clock,
            allowPretend = BuildConfig.DEBUG,
            scope = applicationScope,
            ticks = foregrounds,
            proDayUntil = settings.settings.map { it.proTrialUntil },
        )
    }

    val ads: AdsService by lazy {
        AdsService(app, settings, config, entitlements.entitlements, foregrounds, clock, applicationScope)
    }

    /**
     * Shows a rewarded ad and, once it is earned, starts a Pro day (spec M5.4). From a theme card or preview,
     * [themeId] is also tried for the same day.
     */
    suspend fun earnProDay(activity: android.app.Activity, themeId: String? = null): RewardOutcome {
        val outcome = ads.showRewarded(activity)
        if (outcome == RewardOutcome.Earned) settings.startProDay(ProDay.endFrom(clock.millis()), themeId)
        return outcome
    }

    /** Emits the current time now, and again the moment a running theme trial ends, so the look reverts on time. */
    private val trialClock: Flow<Long> = settings.settings.map { it.themeTrial }.distinctUntilChanged().flatMapLatest { trial ->
        flow {
            emit(clock.millis())
            if (trial != null) {
                val wait = trial.untilMs - clock.millis()
                if (wait > 0) {
                    delay(wait + 50)
                    emit(clock.millis())
                }
            }
        }
    }

    private fun resolveAppearance(s: AppSettings, e: Entitlements, photoVersion: Long, now: Long): AppearanceState =
        AppearanceResolver.resolve(
            selectedThemeId = s.themeId,
            storedFontId = s.fontId,
            storedWallpaperId = s.wallpaperId,
            storedSoundId = s.notificationSoundId,
            trial = s.themeTrial,
            entitlements = e,
            catalog = themes,
            now = now,
            hasCustomPhoto = photoVersion != 0L,
            dynamicAvailable = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S,
        )

    /** Theme, font, wallpaper and reminder sound after every Pro, purchase and trial rule (spec M5.2, M5.4). */
    val appearance: StateFlow<AppearanceState?> = combine(
        settings.settings,
        entitlements.entitlements,
        wallpapers.version,
        trialClock,
    ) { s, e, photoVersion, now -> resolveAppearance(s, e, photoVersion, now) }
        .stateIn(applicationScope, SharingStarted.Eagerly, null)

    // ---- M6: end-to-end encrypted Google Drive backup ----

    private val driveAuthorizer: DriveAuthorizer by lazy { DriveAuthorizer(app, settings) }

    val backup: BackupController by lazy {
        BackupController(
            settings = settings,
            diary = object : BackupDiary {
                override suspend fun entries() = this@AppContainer.entries.all()

                override suspend fun save(entries: List<Entry>) = this@AppContainer.entries.insertAll(entries)
            },
            audio = audioStore,
            // The backup key lives beside the database key: wrapped by an Android Keystore key, in filesDir.
            vaultStore = BackupVault(WrappedFileVaultStore(File(app.filesDir, "backup.vault"), KeystoreKeyWrapper(BACKUP_KEY_ALIAS))),
            authorizer = driveAuthorizer,
            driveStorage = { wifiOnly ->
                DriveClient(driveAuthorizer, beforeRequest = { if (wifiOnly && isOnMeteredNetwork(app)) throw BackupError.WifiRequired })
            },
            debugFolder = File(app.filesDir, "backup-debug"),
            clock = clock,
            appVersion = BuildConfig.VERSION_NAME,
            remindersAllowed = { notifier.canPost() },
            onRestored = { applicationScope.launch(Dispatchers.IO) { reminders.rescheduleAll() } },
            scope = applicationScope,
        )
    }

    val notifier = Notifier(app)
    val reminders: ReminderScheduler by lazy {
        ReminderScheduler(
            app, settings, entries, config, notifier, clock,
            // Read from storage rather than from [appearance], which may not have its first answer yet when an alarm
            // wakes a cold process.
            soundId = { resolveAppearance(settings.settings.first(), entitlements.current(), wallpapers.version.value, clock.millis()).soundId },
        )
    }
    val location = LocationService(app)
    val voice = VoiceRecorder(app, audioStore, clock) {
        BuildConfig.DEBUG && settingsState.value?.debugOverrides?.legacyVoicePath == true
    }

    // ---- Spec §12: kept clips written down on the phone below API 33 ----
    val whisperModel: WhisperModel by lazy { WhisperModel(app, applicationScope) }
    val transcriber: ClipTranscriber by lazy {
        ClipTranscriber(app, audioStore, whisperModel, saveToEntry = entries::appendTranscript, scope = applicationScope)
    }
    val appLock = AppLockController { SystemClock.elapsedRealtime() }
    val updater = InAppUpdater(app)
    val crashMarker = CrashMarker(File(app.filesDir, "last_run_crashed"))
    val review: ReviewCoordinator by lazy { ReviewCoordinator(app, settings, entries, config, crashMarker, clock) }

    fun start() {
        crashMarker.install()
        notifier.removeLegacyChannels()
        Sharing.sweepExports(app)
        sweepScratchRecordings()
        // Clips still waiting for their text when the process last ended are picked up again.
        applicationScope.launch { transcriber }

        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    _today.value = LocalDate.now(clock)
                    _foregrounds.value += 1
                    settingsState.value?.let { appLock.onForeground(it.appLockEnabled, it.appLockTimeoutS) }
                }

                override fun onStop(owner: LifecycleOwner) = appLock.onBackground()
            },
        )

        applicationScope.launch {
            settings.ensureFirstLaunch(clock.millis())
            // Open the encrypted database now, off the main thread, so the first screen does not wait for the Keystore.
            launch(Dispatchers.IO) { database }
        }
        applicationScope.launch {
            settings.settings.distinctUntilChanged { a, b ->
                a.appLockEnabled == b.appLockEnabled && a.appLockTimeoutS == b.appLockTimeoutS
            }.collect { appLock.onSettingsChanged(it.appLockEnabled, it.appLockTimeoutS) }
        }
        applicationScope.launch {
            settings.settings.map { it.crashReportsEnabled }.distinctUntilChanged()
                .collect { firebase.setCrashReportsEnabled(it) }
        }
        applicationScope.launch(Dispatchers.IO) {
            // Whatever the user configures, the alarms follow; this one place keeps them honest.
            settings.settings.map { Triple(it.reminderEnabled, it.reminderTime, it.onThisDayEnabled) }
                .distinctUntilChanged()
                .collect { reminders.rescheduleAll() }
        }
        applicationScope.launch {
            firebase.remoteConfig.fetchAndActivate()
            firebase.remoteConfig.startListening()
        }
        // Spec M6: WorkManager's job follows the backup settings, the key and the Drive connection.
        applicationScope.launch {
            combine(settings.settings, backup.vault) { s, vault ->
                BackupPlan(vault != null, s.backupConnected, s.backupFrequency, s.backupWifiOnly)
            }.distinctUntilChanged().collect { plan ->
                val s = settings.settings.first()
                BackupScheduler.apply(app, plan.configured, plan.connected, plan.frequency, plan.wifiOnly, s.backupLastAt, clock.millis())
            }
        }
        // Spec M5.1: ask Play what the person holds at launch and each time the app comes to the front, and
        // again whenever Play says a purchase changed (for example a pending one was approved).
        applicationScope.launch { foregrounds.collect { entitlements.refresh() } }
        applicationScope.launch { billing.purchaseUpdates.collect { entitlements.refresh() } }
    }

    private data class BackupPlan(
        val configured: Boolean,
        val connected: Boolean,
        val frequency: `in`.vickyapp.mnemo.domain.BackupFrequency,
        val wifiOnly: Boolean,
    )

    /** Recordings are written to the cache first; a crash mid-recording leaves one behind. */
    private fun sweepScratchRecordings() {
        applicationScope.launch(Dispatchers.IO) {
            app.cacheDir.listFiles { f -> f.name.startsWith("rec-") && f.name.endsWith(".m4a") }?.forEach { it.delete() }
        }
    }

    private companion object {
        /** The Keystore key that wraps the backup vault, next to `mnemo_db_key` which wraps the database key. */
        const val BACKUP_KEY_ALIAS = "mnemo_backup_key"
    }
}
