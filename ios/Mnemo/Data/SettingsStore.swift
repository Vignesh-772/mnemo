import Foundation
import Observation
import SwiftUI

enum Appearance: String, CaseIterable, Identifiable {
    case system, light, dark

    var id: String { rawValue }
    var label: String { rawValue.capitalized }

    /// nil follows the system.
    var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }
}

/// Debug builds can override Remote Config values (spec §4.8). Release builds
/// never read these, whatever is stored.
struct DebugOverrides: Codable, Equatable {
    var minBuildIOS: Int?
    var recommendedBuildIOS: Int?
    var paywallEnabled: Bool?
    var adsEnabled: Bool?
    var adsGraceDays: Int?
    var adsFeedInterval: Int?

    init(
        minBuildIOS: Int? = nil, recommendedBuildIOS: Int? = nil, paywallEnabled: Bool? = nil,
        adsEnabled: Bool? = nil, adsGraceDays: Int? = nil, adsFeedInterval: Int? = nil
    ) {
        self.minBuildIOS = minBuildIOS
        self.recommendedBuildIOS = recommendedBuildIOS
        self.paywallEnabled = paywallEnabled
        self.adsEnabled = adsEnabled
        self.adsGraceDays = adsGraceDays
        self.adsFeedInterval = adsFeedInterval
    }

    var isEmpty: Bool { self == DebugOverrides() }
}

/// The settings of spec §3, backed by `UserDefaults` under the spec's key names.
@MainActor @Observable
final class SettingsStore {
    enum Key {
        static let onboardingCompleted = "onboarding_completed"
        static let firstLaunchAt = "first_launch_at"
        static let restored = "restored"
        static let reminderEnabled = "reminder_enabled"
        static let reminderTime = "reminder_time"
        static let onThisDayEnabled = "on_this_day_enabled"
        static let keepAudioDefault = "keep_audio_default"
        static let voiceLocale = "voice_locale"
        static let autoLocation = "auto_location"
        static let appLockEnabled = "app_lock_enabled"
        static let appLockTimeoutS = "app_lock_timeout_s"
        static let themeID = "theme_id"
        static let appearance = "appearance"
        static let fontID = "font_id"
        static let crashReportsEnabled = "crash_reports_enabled"
        static let reviewLastPromptAt = "review_last_prompt_at"
        static let updateSoftPromptAt = "update_soft_prompt_at"
        static let debugOverrides = "debug_overrides"
        // Not in spec §3: the coach mark is shown once, after onboarding.
        static let coachMarkShown = "coach_mark_shown"
        // M5 (spec-pro-backup M5.4): a 24-hour theme try-out earned with a rewarded ad.
        static let themeTrialUntil = "theme_trial_until"
        static let themeTrialID = "theme_trial_id"
        // A Pro day (spec-pro-backup M5.4): all of Pro for 24 hours, earned with a rewarded ad.
        static let proTrialUntil = "pro_trial_until"
        // M5 choices that follow from M5.2: a wallpaper (nil follows the theme) and a
        // reminder sound (nil follows the theme, then the chime).
        static let wallpaperID = "wallpaper_id"
        static let notificationSoundID = "notification_sound_id"
        // M6 (spec-pro-backup M6): the Drive backup's choices and what happened last.
        static let backupFrequency = "backup_frequency"
        static let backupWifiOnly = "backup_wifi_only"
        static let backupIncludeAudio = "backup_include_audio"
        static let backupLastAt = "backup_last_at"
        static let backupLastSize = "backup_last_size"
        static let backupLastFailureAt = "backup_last_failure_at"
    }

    static let defaultReminderTime = TimeOfDay(hour: 21, minute: 0)
    static let lockTimeoutChoices = [0, 60, 300]

    @ObservationIgnored private let defaults: UserDefaults

    var onboardingCompleted: Bool { didSet { defaults.set(onboardingCompleted, forKey: Key.onboardingCompleted) } }
    var restored: Bool { didSet { defaults.set(restored, forKey: Key.restored) } }
    var reminderEnabled: Bool { didSet { defaults.set(reminderEnabled, forKey: Key.reminderEnabled) } }
    var reminderTime: TimeOfDay { didSet { defaults.set(reminderTime.string, forKey: Key.reminderTime) } }
    var onThisDayEnabled: Bool { didSet { defaults.set(onThisDayEnabled, forKey: Key.onThisDayEnabled) } }
    var keepAudioDefault: Bool { didSet { defaults.set(keepAudioDefault, forKey: Key.keepAudioDefault) } }
    var autoLocation: Bool { didSet { defaults.set(autoLocation, forKey: Key.autoLocation) } }
    var appLockEnabled: Bool { didSet { defaults.set(appLockEnabled, forKey: Key.appLockEnabled) } }
    var appLockTimeoutS: Int { didSet { defaults.set(appLockTimeoutS, forKey: Key.appLockTimeoutS) } }
    var themeID: String { didSet { defaults.set(themeID, forKey: Key.themeID) } }
    var appearance: Appearance { didSet { defaults.set(appearance.rawValue, forKey: Key.appearance) } }
    var fontID: String { didSet { defaults.set(fontID, forKey: Key.fontID) } }
    var crashReportsEnabled: Bool { didSet { defaults.set(crashReportsEnabled, forKey: Key.crashReportsEnabled) } }
    var coachMarkShown: Bool { didSet { defaults.set(coachMarkShown, forKey: Key.coachMarkShown) } }

    var themeTrialID: String? {
        didSet { Self.store(themeTrialID, forKey: Key.themeTrialID, in: defaults) }
    }

    var themeTrialUntil: Date? {
        didSet { Self.store(themeTrialUntil, forKey: Key.themeTrialUntil, in: defaults) }
    }

    /// When the running Pro day ends; nil when there is none. `EntitlementStore` reads it.
    var proTrialUntil: Date? {
        didSet { Self.store(proTrialUntil, forKey: Key.proTrialUntil, in: defaults) }
    }

    /// nil follows the theme; `"none"`, `"custom"` or a bundled wallpaper id otherwise.
    var wallpaperID: String? {
        didSet { Self.store(wallpaperID, forKey: Key.wallpaperID, in: defaults) }
    }

    /// nil follows the theme's own sound, then the chime.
    var notificationSoundID: String? {
        didSet { Self.store(notificationSoundID, forKey: Key.notificationSoundID, in: defaults) }
    }

    /// Weekly unless changed (spec-pro-backup M6).
    var backupFrequency: BackupFrequency {
        didSet { defaults.set(backupFrequency.rawValue, forKey: Key.backupFrequency) }
    }

    /// On by default: a backup should not spend mobile data unasked.
    var backupWifiOnly: Bool { didSet { defaults.set(backupWifiOnly, forKey: Key.backupWifiOnly) } }

    /// On by default: a backup without the voice notes would not be much of a backup.
    var backupIncludeAudio: Bool { didSet { defaults.set(backupIncludeAudio, forKey: Key.backupIncludeAudio) } }

    var backupLastAt: Date? { didSet { Self.store(backupLastAt, forKey: Key.backupLastAt, in: defaults) } }
    var backupLastFailureAt: Date? { didSet { Self.store(backupLastFailureAt, forKey: Key.backupLastFailureAt, in: defaults) } }

    /// Bytes now in Drive after the last backup.
    var backupLastSize: Int? {
        didSet {
            if let backupLastSize { defaults.set(backupLastSize, forKey: Key.backupLastSize) } else { defaults.removeObject(forKey: Key.backupLastSize) }
        }
    }

    var themeTrial: ThemeTrial? {
        get { ThemeTrial(themeID: themeTrialID, until: themeTrialUntil) }
        set {
            themeTrialID = newValue?.themeID
            themeTrialUntil = newValue?.until
        }
    }

    /// nil means "the device language"; see `voiceLocaleIdentifier`.
    var voiceLocale: String? {
        didSet {
            if let voiceLocale { defaults.set(voiceLocale, forKey: Key.voiceLocale) } else { defaults.removeObject(forKey: Key.voiceLocale) }
        }
    }

    var reviewLastPromptAt: Date? {
        didSet { Self.store(reviewLastPromptAt, forKey: Key.reviewLastPromptAt, in: defaults) }
    }

    var updateSoftPromptAt: Date? {
        didSet { Self.store(updateSoftPromptAt, forKey: Key.updateSoftPromptAt, in: defaults) }
    }

    var debugOverrides: DebugOverrides {
        didSet {
            if debugOverrides.isEmpty {
                defaults.removeObject(forKey: Key.debugOverrides)
            } else {
                defaults.set(try? JSONEncoder().encode(debugOverrides), forKey: Key.debugOverrides)
            }
        }
    }

    /// Set once, on first launch. Review timing counts from here.
    let firstLaunchAt: Date

    init(defaults: UserDefaults = .standard, now: () -> Date = Date.init) {
        self.defaults = defaults
        onboardingCompleted = defaults.bool(forKey: Key.onboardingCompleted)
        restored = defaults.bool(forKey: Key.restored)
        reminderEnabled = defaults.bool(forKey: Key.reminderEnabled)
        reminderTime = defaults.string(forKey: Key.reminderTime).flatMap(TimeOfDay.init(string:)) ?? Self.defaultReminderTime
        onThisDayEnabled = defaults.object(forKey: Key.onThisDayEnabled) as? Bool ?? true
        keepAudioDefault = defaults.object(forKey: Key.keepAudioDefault) as? Bool ?? true
        autoLocation = defaults.bool(forKey: Key.autoLocation)
        appLockEnabled = defaults.bool(forKey: Key.appLockEnabled)
        appLockTimeoutS = defaults.object(forKey: Key.appLockTimeoutS) as? Int ?? 60
        themeID = defaults.string(forKey: Key.themeID) ?? "paper"
        appearance = defaults.string(forKey: Key.appearance).flatMap(Appearance.init(rawValue:)) ?? .system
        fontID = defaults.string(forKey: Key.fontID) ?? "system"
        crashReportsEnabled = defaults.object(forKey: Key.crashReportsEnabled) as? Bool ?? true
        coachMarkShown = defaults.bool(forKey: Key.coachMarkShown)
        themeTrialID = defaults.string(forKey: Key.themeTrialID)
        themeTrialUntil = Self.load(Key.themeTrialUntil, from: defaults)
        proTrialUntil = Self.load(Key.proTrialUntil, from: defaults)
        wallpaperID = defaults.string(forKey: Key.wallpaperID)
        notificationSoundID = defaults.string(forKey: Key.notificationSoundID)
        backupFrequency = defaults.string(forKey: Key.backupFrequency).flatMap(BackupFrequency.init(rawValue:)) ?? .weekly
        backupWifiOnly = defaults.object(forKey: Key.backupWifiOnly) as? Bool ?? true
        backupIncludeAudio = defaults.object(forKey: Key.backupIncludeAudio) as? Bool ?? true
        backupLastAt = Self.load(Key.backupLastAt, from: defaults)
        backupLastFailureAt = Self.load(Key.backupLastFailureAt, from: defaults)
        backupLastSize = defaults.object(forKey: Key.backupLastSize) as? Int
        voiceLocale = defaults.string(forKey: Key.voiceLocale)
        reviewLastPromptAt = Self.load(Key.reviewLastPromptAt, from: defaults)
        updateSoftPromptAt = Self.load(Key.updateSoftPromptAt, from: defaults)
        debugOverrides = defaults.data(forKey: Key.debugOverrides)
            .flatMap { try? JSONDecoder().decode(DebugOverrides.self, from: $0) } ?? DebugOverrides()

        if let stored = Self.load(Key.firstLaunchAt, from: defaults) {
            firstLaunchAt = stored
        } else {
            let launch = now()
            Self.store(launch, forKey: Key.firstLaunchAt, in: defaults)
            firstLaunchAt = launch
        }
    }

    /// The recognizer language: the person's choice, else the device language.
    var voiceLocaleIdentifier: String {
        voiceLocale ?? Locale.current.identifier.replacingOccurrences(of: "_", with: "-")
    }

    private static func store(_ text: String?, forKey key: String, in defaults: UserDefaults) {
        if let text { defaults.set(text, forKey: key) } else { defaults.removeObject(forKey: key) }
    }

    private static func store(_ date: Date?, forKey key: String, in defaults: UserDefaults) {
        if let date {
            defaults.set(Int64(date.timeIntervalSince1970 * 1000), forKey: key)
        } else {
            defaults.removeObject(forKey: key)
        }
    }

    private static func load(_ key: String, from defaults: UserDefaults) -> Date? {
        guard let millis = defaults.object(forKey: key) as? NSNumber else { return nil }
        return Date(timeIntervalSince1970: millis.doubleValue / 1000)
    }
}
