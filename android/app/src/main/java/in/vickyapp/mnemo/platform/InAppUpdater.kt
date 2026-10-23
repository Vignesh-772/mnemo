package `in`.vickyapp.mnemo.platform

import android.app.Activity
import android.content.Context
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.google.android.play.core.ktx.requestAppUpdateInfo
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.tasks.await

/** Play in-app updates (spec §4.10). Every call can fail on a sideloaded or emulator build; callers fall back to the store link. */
class InAppUpdater(private val context: Context) {
    private val manager: AppUpdateManager by lazy { AppUpdateManagerFactory.create(context) }

    private val _downloaded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits once a FLEXIBLE update has finished downloading and only needs a restart. */
    val downloaded: SharedFlow<Unit> = _downloaded.asSharedFlow()

    private val listener = InstallStateUpdatedListener { state ->
        if (state.installStatus() == InstallStatus.DOWNLOADED) _downloaded.tryEmit(Unit)
    }

    /** Starts a blocking, full-screen Play update. Returns false when Play cannot do it, so the caller can open the store. */
    suspend fun startImmediate(activity: Activity): Boolean = start(activity, AppUpdateType.IMMEDIATE)

    /** Starts a background download. The [downloaded] flow fires when it is ready to install. */
    suspend fun startFlexible(activity: Activity): Boolean {
        manager.registerListener(listener)
        val started = start(activity, AppUpdateType.FLEXIBLE)
        if (!started) manager.unregisterListener(listener)
        return started
    }

    private suspend fun start(activity: Activity, type: Int): Boolean = runCatching {
        val info = manager.requestAppUpdateInfo()
        if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE || !info.isUpdateTypeAllowed(type)) {
            return@runCatching false
        }
        val result = manager.startUpdateFlow(info, activity, AppUpdateOptions.newBuilder(type).build()).await()
        result == Activity.RESULT_OK
    }.getOrDefault(false)

    /** Call when the app returns to the foreground: resumes an interrupted IMMEDIATE update, or reports a finished download. */
    suspend fun resume(activity: Activity) {
        runCatching {
            val info = manager.requestAppUpdateInfo()
            if (info.installStatus() == InstallStatus.DOWNLOADED) {
                _downloaded.tryEmit(Unit)
            } else if (info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
                manager.startUpdateFlow(info, activity, AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build()).await()
            }
        }
    }

    /** The snackbar's "Restart": installs the downloaded update and relaunches. */
    fun completeFlexible() {
        runCatching { manager.completeUpdate() }
    }
}
