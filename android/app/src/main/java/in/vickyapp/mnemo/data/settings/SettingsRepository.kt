package `in`.vickyapp.mnemo.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import `in`.vickyapp.mnemo.domain.BackupFrequency
import `in`.vickyapp.mnemo.domain.DebugOverrides
import `in`.vickyapp.mnemo.domain.Entitlements
import `in`.vickyapp.mnemo.domain.ThemeTrial
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Typed keys, named exactly as in spec §3. */
object SettingKeys {
    val OnboardingCompleted = booleanPreferencesKey("onboarding_completed")
    val FirstLaunchAt = longPreferencesKey("first_launch_at")
    val Restored = booleanPreferencesKey("restored")
    val ReminderEnabled = booleanPreferencesKey("reminder_enabled")
    val ReminderTime = stringPreferencesKey("reminder_time")
    val OnThisDayEnabled = booleanPreferencesKey("on_this_day_enabled")
    val KeepAudioDefault = booleanPreferencesKey("keep_audio_default")
    val VoiceLocale = stringPreferencesKey("voice_locale")
    val AutoLocation = booleanPreferencesKey("auto_location")
    val AppLockEnabled = booleanPreferencesKey("app_lock_enabled")
    val AppLockTimeoutS = intPreferencesKey("app_lock_timeout_s")
    val HideInRecents = booleanPreferencesKey("hide_in_recents")
    val ThemeId = stringPreferencesKey("theme_id")
    val Appearance = stringPreferencesKey("appearance")
    val FontId = stringPreferencesKey("font_id")
    val CrashReportsEnabled = booleanPreferencesKey("crash_reports_enabled")
    val ReviewLastPromptAt = longPreferencesKey("review_last_prompt_at")
    val UpdateSoftPromptAt = longPreferencesKey("update_soft_prompt_at")
    val DebugOverrides = stringPreferencesKey("debug_overrides")

    /** Not in the spec's list: the "Tap to speak your first memory" coach mark must show only once. */
    val CoachSpeakShown = booleanPreferencesKey("coach_speak_shown")

    // M5. The names match iOS, which keeps the same four settings.
    val ThemeTrialId = stringPreferencesKey("theme_trial_id")
    val ThemeTrialUntil = longPreferencesKey("theme_trial_until")
    val ProTrialUntil = longPreferencesKey("pro_trial_until")
    val WallpaperId = stringPreferencesKey("wallpaper_id")
    val NotificationSoundId = stringPreferencesKey("notification_sound_id")

    // The entitlement cache (spec M5.1): what Play last said, so Pro keeps working offline.
    val EntitlementPro = booleanPreferencesKey("entitlement_pro")
    val EntitlementOwned = stringSetPreferencesKey("entitlement_owned")
    val EntitlementCheckedAt = longPreferencesKey("entitlement_checked_at")

    // M6: the Drive backup (spec-pro-backup M6).
    val BackupFrequency = stringPreferencesKey("backup_frequency")
    val BackupWifiOnly = booleanPreferencesKey("backup_wifi_only")
    val BackupIncludeAudio = booleanPreferencesKey("backup_include_audio")
    val BackupLastAt = longPreferencesKey("backup_last_at")
    val BackupLastSize = longPreferencesKey("backup_last_size")
    val BackupLastFailureAt = longPreferencesKey("backup_last_failure_at")
    val BackupAccountEmail = stringPreferencesKey("backup_account_email")
    val BackupConnected = booleanPreferencesKey("backup_connected")
}

class SettingsRepository(
    private val store: DataStore<Preferences>,
    private val deviceLocaleTag: () -> String,
) {
    val settings: Flow<AppSettings> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it.toSettings(deviceLocaleTag()) }

    /** Writes one setting; `null` clears it back to its default. */
    suspend fun <T> set(key: Preferences.Key<T>, value: T?) {
        store.edit { if (value == null) it.remove(key) else it[key] = value }
    }

    suspend fun setReminderTime(time: LocalTime) = set(SettingKeys.ReminderTime, time.format(TIME_FORMAT))

    suspend fun setAppearance(value: Appearance) = set(SettingKeys.Appearance, value.wire)

    suspend fun setDebugOverrides(overrides: DebugOverrides?) =
        set(SettingKeys.DebugOverrides, overrides?.encode())

    /** A backup finished: remember when and how big, and forget an earlier failure, in one write. */
    suspend fun recordBackupSuccess(at: Long, sizeBytes: Long) {
        store.edit {
            it[SettingKeys.BackupLastAt] = at
            it[SettingKeys.BackupLastSize] = sizeBytes
            it.remove(SettingKeys.BackupLastFailureAt)
        }
    }

    suspend fun recordBackupFailure(at: Long) = set(SettingKeys.BackupLastFailureAt, at)

    /** Connecting or disconnecting Google Drive. Only the account's email is kept, never a token. */
    suspend fun setBackupAccount(connected: Boolean, email: String?) {
        store.edit {
            it[SettingKeys.BackupConnected] = connected
            if (connected && email != null) it[SettingKeys.BackupAccountEmail] = email else it.remove(SettingKeys.BackupAccountEmail)
            if (!connected) it.remove(SettingKeys.BackupLastFailureAt)
        }
    }

    /** Replaces the cached store answer in one write, so a reader never sees Pro with the old check time. */
    suspend fun saveEntitlements(entitlements: Entitlements) {
        store.edit {
            it[SettingKeys.EntitlementPro] = entitlements.isPro
            it[SettingKeys.EntitlementOwned] = entitlements.ownedProducts
            if (entitlements.checkedAt == null) it.remove(SettingKeys.EntitlementCheckedAt)
            else it[SettingKeys.EntitlementCheckedAt] = entitlements.checkedAt
        }
    }

    /**
     * A rewarded ad paid for a Pro day (spec M5.4). Started from a theme, that theme is also tried until the same
     * end, which leaves the selection alone so the look returns to the last owned theme when the day is over.
     */
    suspend fun startProDay(untilMs: Long, themeId: String?) {
        store.edit {
            it[SettingKeys.ProTrialUntil] = untilMs
            if (themeId != null) {
                it[SettingKeys.ThemeTrialId] = themeId
                it[SettingKeys.ThemeTrialUntil] = untilMs
            }
        }
    }

    suspend fun startThemeTrial(trial: ThemeTrial) {
        store.edit {
            it[SettingKeys.ThemeTrialId] = trial.themeId
            it[SettingKeys.ThemeTrialUntil] = trial.untilMs
        }
    }

    /**
     * The person chose [themeId] on purpose, so a running trial of some other theme has done its job: it ends
     * with the same write, rather than silently outranking what they just picked.
     */
    suspend fun selectTheme(themeId: String) {
        store.edit {
            it[SettingKeys.ThemeId] = themeId
            it.remove(SettingKeys.ThemeTrialId)
            it.remove(SettingKeys.ThemeTrialUntil)
        }
    }

    suspend fun clearThemeTrial() {
        store.edit {
            it.remove(SettingKeys.ThemeTrialId)
            it.remove(SettingKeys.ThemeTrialUntil)
        }
    }

    /** Spec §3: `first_launch_at` is set once, on the first launch, and never moved. */
    suspend fun ensureFirstLaunch(nowMs: Long) {
        store.edit { if (it[SettingKeys.FirstLaunchAt] == null) it[SettingKeys.FirstLaunchAt] = nowMs }
    }

    private fun Preferences.toSettings(deviceLocale: String): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            onboardingCompleted = this[SettingKeys.OnboardingCompleted] ?: defaults.onboardingCompleted,
            firstLaunchAt = this[SettingKeys.FirstLaunchAt],
            restored = this[SettingKeys.Restored] ?: defaults.restored,
            reminderEnabled = this[SettingKeys.ReminderEnabled] ?: defaults.reminderEnabled,
            reminderTime = this[SettingKeys.ReminderTime]?.let(::parseTime) ?: defaults.reminderTime,
            onThisDayEnabled = this[SettingKeys.OnThisDayEnabled] ?: defaults.onThisDayEnabled,
            keepAudioDefault = this[SettingKeys.KeepAudioDefault] ?: defaults.keepAudioDefault,
            voiceLocale = this[SettingKeys.VoiceLocale] ?: deviceLocale,
            autoLocation = this[SettingKeys.AutoLocation] ?: defaults.autoLocation,
            appLockEnabled = this[SettingKeys.AppLockEnabled] ?: defaults.appLockEnabled,
            appLockTimeoutS = this[SettingKeys.AppLockTimeoutS] ?: defaults.appLockTimeoutS,
            hideInRecents = this[SettingKeys.HideInRecents] ?: defaults.hideInRecents,
            themeId = this[SettingKeys.ThemeId] ?: defaults.themeId,
            appearance = Appearance.fromWire(this[SettingKeys.Appearance]),
            fontId = this[SettingKeys.FontId] ?: defaults.fontId,
            crashReportsEnabled = this[SettingKeys.CrashReportsEnabled] ?: defaults.crashReportsEnabled,
            reviewLastPromptAt = this[SettingKeys.ReviewLastPromptAt],
            updateSoftPromptAt = this[SettingKeys.UpdateSoftPromptAt],
            debugOverrides = DebugOverrides.decode(this[SettingKeys.DebugOverrides]),
            coachSpeakShown = this[SettingKeys.CoachSpeakShown] ?: defaults.coachSpeakShown,
            themeTrial = ThemeTrial.of(this[SettingKeys.ThemeTrialId], this[SettingKeys.ThemeTrialUntil]),
            proTrialUntil = this[SettingKeys.ProTrialUntil],
            wallpaperId = this[SettingKeys.WallpaperId],
            notificationSoundId = this[SettingKeys.NotificationSoundId],
            cachedEntitlements = Entitlements(
                isPro = this[SettingKeys.EntitlementPro] ?: false,
                ownedProducts = this[SettingKeys.EntitlementOwned] ?: emptySet(),
                checkedAt = this[SettingKeys.EntitlementCheckedAt],
            ),
            backupFrequency = BackupFrequency.fromWire(this[SettingKeys.BackupFrequency]),
            backupWifiOnly = this[SettingKeys.BackupWifiOnly] ?: defaults.backupWifiOnly,
            backupIncludeAudio = this[SettingKeys.BackupIncludeAudio] ?: defaults.backupIncludeAudio,
            backupLastAt = this[SettingKeys.BackupLastAt],
            backupLastSizeBytes = this[SettingKeys.BackupLastSize],
            backupLastFailureAt = this[SettingKeys.BackupLastFailureAt],
            backupAccountEmail = this[SettingKeys.BackupAccountEmail],
            backupConnected = this[SettingKeys.BackupConnected] ?: defaults.backupConnected,
        )
    }

    companion object {
        private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")

        fun parseTime(value: String): LocalTime? = runCatching { LocalTime.parse(value, TIME_FORMAT) }.getOrNull()
    }
}
