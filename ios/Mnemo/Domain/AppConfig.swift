import Foundation

/// Where config values come from. Remote Config implements it in the app; tests
/// use a dictionary. A source returns nil for a key it does not have.
protocol ConfigSource {
    func number(forKey key: String) -> Double?
    func string(forKey key: String) -> String?
    func bool(forKey key: String) -> Bool?
}

/// The Remote Config keys of spec §6 with their in-app defaults. A missing or
/// broken config leaves every feature in its default, off state.
struct AppConfig: Equatable {
    var minBuildIOS = 0
    var recommendedBuildIOS = 0
    var updateMessage = ""
    var reviewMinEntries = 5
    var reviewMinDays = 3
    var reviewCooldownDays = 60
    var paywallEnabled = false
    var adsEnabled = false
    var adsFeedInterval = 8
    var adsGraceDays = 3
    var insightsEnabled = false
    var reminderMessages: [String] = ReminderPlanner.fallbackMessages

    enum Key {
        static let minBuildIOS = "min_build_ios"
        static let recommendedBuildIOS = "recommended_build_ios"
        static let updateMessage = "update_message"
        static let reviewMinEntries = "review_min_entries"
        static let reviewMinDays = "review_min_days"
        static let reviewCooldownDays = "review_cooldown_days"
        static let paywallEnabled = "paywall_enabled"
        static let adsEnabled = "ads_enabled"
        static let adsFeedInterval = "ads_feed_interval"
        static let adsGraceDays = "ads_grace_days"
        static let insightsEnabled = "insights_enabled"
        static let reminderMessages = "reminder_messages"
        // Android-only keys the iOS app does not read, but keeps in its defaults
        // so the table in spec §6 is complete.
        static let minVersionAndroid = "min_version_android"
        static let recommendedVersionAndroid = "recommended_version_android"
    }

    static let `default` = AppConfig()

    var reviewConfig: ReviewConfig {
        ReviewConfig(minEntries: reviewMinEntries, minDays: reviewMinDays, cooldownDays: reviewCooldownDays)
    }

    /// Every key with its default, as handed to `RemoteConfig.setDefaults`.
    static var defaultValues: [String: NSObject] {
        let d = AppConfig.default
        let messagesJSON = (try? JSONEncoder().encode(d.reminderMessages)).flatMap { String(data: $0, encoding: .utf8) } ?? "[]"
        return [
            Key.minVersionAndroid: 0 as NSNumber,
            Key.recommendedVersionAndroid: 0 as NSNumber,
            Key.minBuildIOS: d.minBuildIOS as NSNumber,
            Key.recommendedBuildIOS: d.recommendedBuildIOS as NSNumber,
            Key.updateMessage: d.updateMessage as NSString,
            Key.reviewMinEntries: d.reviewMinEntries as NSNumber,
            Key.reviewMinDays: d.reviewMinDays as NSNumber,
            Key.reviewCooldownDays: d.reviewCooldownDays as NSNumber,
            Key.paywallEnabled: d.paywallEnabled as NSNumber,
            Key.adsEnabled: d.adsEnabled as NSNumber,
            Key.adsFeedInterval: d.adsFeedInterval as NSNumber,
            Key.adsGraceDays: d.adsGraceDays as NSNumber,
            Key.insightsEnabled: d.insightsEnabled as NSNumber,
            Key.reminderMessages: messagesJSON as NSString,
        ]
    }

    /// Reads whatever the source has and falls back to the default for the rest.
    init(source: ConfigSource? = nil) {
        guard let source else { return }
        func wholeNumber(_ key: String, _ fallback: Int) -> Int {
            guard let n = source.number(forKey: key), n.isFinite, n >= 0, n < 1e9 else { return fallback }
            return Int(n)
        }
        minBuildIOS = wholeNumber(Key.minBuildIOS, minBuildIOS)
        recommendedBuildIOS = wholeNumber(Key.recommendedBuildIOS, recommendedBuildIOS)
        updateMessage = source.string(forKey: Key.updateMessage)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        reviewMinEntries = wholeNumber(Key.reviewMinEntries, reviewMinEntries)
        reviewMinDays = wholeNumber(Key.reviewMinDays, reviewMinDays)
        reviewCooldownDays = wholeNumber(Key.reviewCooldownDays, reviewCooldownDays)
        paywallEnabled = source.bool(forKey: Key.paywallEnabled) ?? false
        adsEnabled = source.bool(forKey: Key.adsEnabled) ?? false
        adsFeedInterval = wholeNumber(Key.adsFeedInterval, adsFeedInterval)
        adsGraceDays = wholeNumber(Key.adsGraceDays, adsGraceDays)
        insightsEnabled = source.bool(forKey: Key.insightsEnabled) ?? false
        if let json = source.string(forKey: Key.reminderMessages),
           let data = json.data(using: .utf8),
           let decoded = try? JSONDecoder().decode([String].self, from: data) {
            let usable = decoded.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
            if !usable.isEmpty { reminderMessages = usable }
        }
    }
}
