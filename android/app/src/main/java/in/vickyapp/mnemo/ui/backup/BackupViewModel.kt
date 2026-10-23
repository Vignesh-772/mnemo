package `in`.vickyapp.mnemo.ui.backup

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.backup.AuthStep
import `in`.vickyapp.mnemo.backup.BackupError
import `in`.vickyapp.mnemo.backup.BackupPhase
import `in`.vickyapp.mnemo.backup.BackupSecret
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.domain.BackupFrequency
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class BackupScreenState(
    val configured: Boolean = false,
    val usesRawKey: Boolean = false,
    val connected: Boolean = false,
    val email: String? = null,
    val frequency: BackupFrequency = BackupFrequency.DEFAULT,
    val wifiOnly: Boolean = true,
    val includeAudio: Boolean = true,
    val lastAt: Long? = null,
    val lastSizeBytes: Long? = null,
    val phase: BackupPhase = BackupPhase.Idle,
    val foreignBackupFound: Boolean = false,
) {
    val busy: Boolean get() = phase is BackupPhase.Working
}

class BackupViewModel(private val container: AppContainer) : ViewModel() {
    private val controller = container.backup

    val state: StateFlow<BackupScreenState> = combine(
        container.settings.settings,
        controller.vault,
        controller.phase,
        controller.foreignBackupFound,
    ) { s, vault, phase, foreign ->
        BackupScreenState(
            configured = vault != null,
            usesRawKey = vault?.envelope?.kdf?.name == `in`.vickyapp.mnemo.backup.BackupHeader.Kdf.RAW,
            connected = s.backupConnected,
            email = s.backupAccountEmail,
            frequency = s.backupFrequency,
            wifiOnly = s.backupWifiOnly,
            includeAudio = s.backupIncludeAudio,
            lastAt = s.backupLastAt,
            lastSizeBytes = s.backupLastSizeBytes,
            phase = phase,
            foreignBackupFound = foreign,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BackupScreenState())

    fun setFrequency(value: BackupFrequency) = set(SettingKeys.BackupFrequency, value.wire)

    fun setWifiOnly(value: Boolean) = set(SettingKeys.BackupWifiOnly, value)

    fun setIncludeAudio(value: Boolean) = set(SettingKeys.BackupIncludeAudio, value)

    private fun <T> set(key: androidx.datastore.preferences.core.Preferences.Key<T>, value: T) {
        viewModelScope.launch { container.settings.set(key, value) }
    }

    fun backUpNow(replaceForeign: Boolean = false) = controller.backUpNowInBackground(replaceForeign)

    fun dismissFailure() = controller.dismissFailure()

    // ---- Google ----

    suspend fun beginConnect(): AuthStep = controller.beginConnect()

    suspend fun finishConnect(data: Intent?) = controller.finishConnect(data)

    fun disconnect() {
        viewModelScope.launch { controller.disconnect() }
    }

    // ---- the secret ----

    @Throws(BackupError::class)
    suspend fun setSecret(secret: BackupSecret) = controller.setSecret(secret)
}
