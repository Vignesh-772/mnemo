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
import `in`.vickyapp.mnemo.data.EntryRepository
import `in`.vickyapp.mnemo.data.audio.AudioStore
import `in`.vickyapp.mnemo.data.db.DatabaseFactory
import `in`.vickyapp.mnemo.data.db.MnemoDatabase
import `in`.vickyapp.mnemo.data.security.KeystoreKeyWrapper
import `in`.vickyapp.mnemo.data.security.PassphraseStore
import `in`.vickyapp.mnemo.data.settings.AppSettings
import `in`.vickyapp.mnemo.data.settings.SettingsRepository
import `in`.vickyapp.mnemo.domain.RemoteValues
import `in`.vickyapp.mnemo.location.LocationService
import `in`.vickyapp.mnemo.platform.AppLockController
import `in`.vickyapp.mnemo.platform.CrashMarker
import `in`.vickyapp.mnemo.platform.FirebaseServices
import `in`.vickyapp.mnemo.platform.InAppUpdater
import `in`.vickyapp.mnemo.platform.ReviewCoordinator
import `in`.vickyapp.mnemo.platform.Sharing
import `in`.vickyapp.mnemo.platform.SystemDefaultClock
import `in`.vickyapp.mnemo.platform.createFirebaseServices
import `in`.vickyapp.mnemo.reminders.Notifier
import `in`.vickyapp.mnemo.reminders.ReminderScheduler
import `in`.vickyapp.mnemo.ui.theme.MnemoFonts
import `in`.vickyapp.mnemo.ui.theme.ThemeCatalog
import `in`.vickyapp.mnemo.voice.VoiceRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

    val notifier = Notifier(app)
    val reminders: ReminderScheduler by lazy { ReminderScheduler(app, settings, entries, config, notifier, clock) }
    val location = LocationService(app)
    val voice = VoiceRecorder(app, audioStore, clock)
    val appLock = AppLockController { SystemClock.elapsedRealtime() }
    val updater = InAppUpdater(app)
    val crashMarker = CrashMarker(File(app.filesDir, "last_run_crashed"))
    val review: ReviewCoordinator by lazy { ReviewCoordinator(app, settings, entries, config, crashMarker, clock) }

    private val _today = MutableStateFlow(LocalDate.now(clock))
    private val _foregrounds = MutableStateFlow(0)

    /** Counts trips to the foreground, so time-based rules (such as the update snooze) are re-checked on each. */
    val foregrounds: StateFlow<Int> = _foregrounds

    /** Today's date, refreshed whenever the app comes to the foreground so headers roll over at midnight. */
    val today: StateFlow<LocalDate> = _today

    fun start() {
        crashMarker.install()
        notifier.createChannels()
        Sharing.sweepExports(app)
        sweepScratchRecordings()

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
    }

    /** Recordings are written to the cache first; a crash mid-recording leaves one behind. */
    private fun sweepScratchRecordings() {
        applicationScope.launch(Dispatchers.IO) {
            app.cacheDir.listFiles { f -> f.name.startsWith("rec-") && f.name.endsWith(".m4a") }?.forEach { it.delete() }
        }
    }
}
