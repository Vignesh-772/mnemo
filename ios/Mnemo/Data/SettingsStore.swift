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

    var isEmpty: Bool { minBuildIOS == nil && recommendedBuildIOS == nil && paywallEnabled == nil }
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
        keepAudioDefault = defaults.bool(forKey: Key.keepAudioDefault)
        autoLocation = defaults.bool(forKey: Key.autoLocation)
        appLockEnabled = defaults.bool(forKey: Key.appLockEnabled)
        appLockTimeoutS = defaults.object(forKey: Key.appLockTimeoutS) as? Int ?? 60
        themeID = defaults.string(forKey: Key.themeID) ?? "paper"
        appearance = defaults.string(forKey: Key.appearance).flatMap(Appearance.init(rawValue:)) ?? .system
        fontID = defaults.string(forKey: Key.fontID) ?? "system"
        crashReportsEnabled = defaults.object(forKey: Key.crashReportsEnabled) as? Bool ?? true
        coachMarkShown = defaults.bool(forKey: Key.coachMarkShown)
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
