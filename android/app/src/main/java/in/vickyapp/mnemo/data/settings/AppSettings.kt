package `in`.vickyapp.mnemo.data.settings

import `in`.vickyapp.mnemo.domain.BackupFrequency
import `in`.vickyapp.mnemo.domain.DebugOverrides
import `in`.vickyapp.mnemo.domain.Entitlements
import `in`.vickyapp.mnemo.domain.ThemeTrial
import java.time.LocalTime

enum class Appearance(val wire: String) {
    System("system"),
    Light("light"),
    Dark("dark");

    companion object {
        fun fromWire(value: String?): Appearance = entries.firstOrNull { it.wire == value } ?: System
    }
}

/** Every setting of spec §3 with its default, plus [coachSpeakShown] for the one-time coach mark. */
data class AppSettings(
    val onboardingCompleted: Boolean = false,
    val firstLaunchAt: Long? = null,
    val restored: Boolean = false,
    val reminderEnabled: Boolean = false,
    val reminderTime: LocalTime = DEFAULT_REMINDER_TIME,
    val onThisDayEnabled: Boolean = true,
    val keepAudioDefault: Boolean = true,
    /** BCP-47 tag. Defaults to the device locale, resolved when the settings are read. */
    val voiceLocale: String = "en-US",
    val autoLocation: Boolean = false,
    val appLockEnabled: Boolean = false,
    val appLockTimeoutS: Int = 60,
    val hideInRecents: Boolean = false,
    val themeId: String = "paper",
    val appearance: Appearance = Appearance.System,
    val fontId: String = "system",
    val crashReportsEnabled: Boolean = true,
    val reviewLastPromptAt: Long? = null,
    val updateSoftPromptAt: Long? = null,
    val debugOverrides: DebugOverrides? = null,
    val coachSpeakShown: Boolean = false,
    /** M5: the running 24-hour theme trial, if any (`theme_trial_id` and `theme_trial_until`). */
    val themeTrial: ThemeTrial? = null,
    /** The end of the Pro day a rewarded ad paid for (`pro_trial_until`, spec M5.4), if one was ever earned. */
    val proTrialUntil: Long? = null,
    /** M5: null follows the theme; `"none"`, `"custom"` or a bundled wallpaper id otherwise. */
    val wallpaperId: String? = null,
    /** M5: null follows the theme's own sound, then the chime. */
    val notificationSoundId: String? = null,
    /** M5: what the store last said, kept for offline use (trusted for 7 days, see [Entitlements.trusted]). */
    val cachedEntitlements: Entitlements = Entitlements.FREE,
    // M6: the Drive backup. The key itself is in the Keystore-wrapped vault, never here.
    val backupFrequency: BackupFrequency = BackupFrequency.DEFAULT,
    val backupWifiOnly: Boolean = true,
    val backupIncludeAudio: Boolean = true,
    val backupLastAt: Long? = null,
    val backupLastSizeBytes: Long? = null,
    val backupLastFailureAt: Long? = null,
    /** The Google account the backup was connected with, or null when not connected. Access tokens are never kept. */
    val backupAccountEmail: String? = null,
    val backupConnected: Boolean = false,
) {
    companion object {
        val DEFAULT_REMINDER_TIME: LocalTime = LocalTime.of(21, 0)
    }
}
