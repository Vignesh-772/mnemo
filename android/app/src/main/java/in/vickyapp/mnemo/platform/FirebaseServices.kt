package `in`.vickyapp.mnemo.platform

import android.content.Context
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.firebase.remoteconfig.ConfigUpdate
import com.google.firebase.remoteconfig.ConfigUpdateListener
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigException
import com.google.firebase.remoteconfig.remoteConfigSettings
import `in`.vickyapp.mnemo.BuildConfig
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.domain.RemoteValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await

/**
 * Everything Firebase does for Mnemo, behind one seam (spec §10). Without google-services.json
 * the no-op implementation is used, so the app builds, runs and stays at its safe defaults.
 *
 * Deliberately narrow: there is no analytics, no custom keys and no logging method, so diary
 * content cannot be passed to Firebase by accident (spec §9).
 */
interface FirebaseServices {
    val remoteConfig: RemoteConfigSource

    /** Crashlytics collection follows the `crash_reports_enabled` setting (spec §4.8). */
    fun setCrashReportsEnabled(enabled: Boolean)
}

interface RemoteConfigSource {
    val values: StateFlow<RemoteValues>

    /** Fetches and activates once. Failures (offline, throttled) keep the last good values. */
    suspend fun fetchAndActivate()

    /** Subscribes to real-time updates; each activated change is published through [values]. */
    fun startListening()
}

object NoOpFirebaseServices : FirebaseServices {
    override val remoteConfig: RemoteConfigSource = object : RemoteConfigSource {
        override val values: StateFlow<RemoteValues> = MutableStateFlow(RemoteValues())
        override suspend fun fetchAndActivate() = Unit
        override fun startListening() = Unit
    }

    override fun setCrashReportsEnabled(enabled: Boolean) = Unit
}

class RealFirebaseServices : FirebaseServices {
    override val remoteConfig: RemoteConfigSource = FirebaseRemoteConfigSource(FirebaseRemoteConfig.getInstance())

    override fun setCrashReportsEnabled(enabled: Boolean) {
        FirebaseCrashlytics.getInstance().isCrashlyticsCollectionEnabled = enabled
    }
}

private class FirebaseRemoteConfigSource(private val rc: FirebaseRemoteConfig) : RemoteConfigSource {
    private val state = MutableStateFlow(read())
    override val values: StateFlow<RemoteValues> = state

    init {
        // Spec §6: one hour between fetches in release, none in debug so overrides are testable.
        rc.setConfigSettingsAsync(
            remoteConfigSettings { minimumFetchIntervalInSeconds = if (BuildConfig.DEBUG) 0 else 3600 },
        )
        rc.setDefaultsAsync(R.xml.remote_config_defaults)
    }

    override suspend fun fetchAndActivate() {
        try {
            rc.fetchAndActivate().await()
        } catch (_: Exception) {
            // Offline or throttled: the cached or default values stay in force.
        }
        state.value = read()
    }

    override fun startListening() {
        rc.addOnConfigUpdateListener(
            object : ConfigUpdateListener {
                override fun onUpdate(configUpdate: ConfigUpdate) {
                    rc.activate().addOnCompleteListener { state.value = read() }
                }

                override fun onError(error: FirebaseRemoteConfigException) = Unit
            },
        )
    }

    // A value that cannot be read or parsed must never break the app (spec §6 "Safety").
    private fun read(): RemoteValues = runCatching { RemoteValues.parse { rc.getString(it) } }.getOrDefault(RemoteValues())
}

/** Picks the real facade when Firebase was configured at build time and initialised at runtime. */
fun createFirebaseServices(context: Context): FirebaseServices {
    if (!BuildConfig.FIREBASE_ENABLED) return NoOpFirebaseServices
    return runCatching {
        check(com.google.firebase.FirebaseApp.getApps(context).isNotEmpty()) { "Firebase is not initialised" }
        RealFirebaseServices()
    }.getOrDefault(NoOpFirebaseServices)
}
