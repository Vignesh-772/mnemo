package `in`.vickyapp.mnemo.data.settings

import `in`.vickyapp.mnemo.domain.DebugOverrides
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
    val keepAudioDefault: Boolean = false,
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
) {
    companion object {
        val DEFAULT_REMINDER_TIME: LocalTime = LocalTime.of(21, 0)
    }
}
