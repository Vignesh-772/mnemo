package `in`.vickyapp.mnemo.backup

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import `in`.vickyapp.mnemo.MnemoApp
import `in`.vickyapp.mnemo.domain.BackupFrequency
import `in`.vickyapp.mnemo.domain.BackupSchedule
import java.util.concurrent.TimeUnit

/**
 * The scheduled backup (spec M6): a WorkManager periodic job that is only allowed to run on an unmetered network when
 * "Wi-Fi only" is on, and never while the battery is low. WorkManager starts itself with the app; there is no
 * dependency injection here, so the worker reaches the app's single container the way the alarm receiver does.
 */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as MnemoApp).container
        return when (container.backup.runScheduledBackup()) {
            ScheduledOutcome.Done -> Result.success()
            ScheduledOutcome.Retry -> Result.retry()
        }
    }
}

object BackupScheduler {
    const val WORK_NAME = "mnemo-backup"

    /**
     * Makes WorkManager's job match the settings: one periodic job while a key is set, Drive is connected and the
     * frequency is not Off; no job otherwise. Safe to call as often as needed.
     */
    fun apply(
        context: Context,
        configured: Boolean,
        connected: Boolean,
        frequency: BackupFrequency,
        wifiOnly: Boolean,
        lastSuccessAt: Long?,
        now: Long,
    ) {
        val work = WorkManager.getInstance(context)
        val interval = frequency.intervalMs
        val delay = BackupSchedule.initialDelayMs(frequency, lastSuccessAt, now)
        if (!configured || !connected || interval == null || delay == null) {
            work.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<BackupWorker>(interval, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BackupSchedule.RETRY_DELAY_MS, TimeUnit.MILLISECONDS)
            .build()
        work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}

/** True when there is a network and it is metered (cellular, or a Wi-Fi marked as a hotspot). No network at all is not "metered": the request simply fails. */
fun isOnMeteredNetwork(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val network = manager.activeNetwork ?: return false
    val capabilities = manager.getNetworkCapabilities(network) ?: return false
    return !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}
