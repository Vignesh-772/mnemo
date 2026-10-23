import Foundation

/// When ads may show (spec-pro-backup M5.6).
enum AdsPolicy {
    private static let day: TimeInterval = 86_400

    /// All of these must hold: ads are on in Remote Config, the person is not Pro, the
    /// grace period since first launch is over, and the UMP consent flow is complete.
    static func shouldShow(
        adsEnabled: Bool,
        isPro: Bool,
        firstLaunchAt: Date,
        now: Date,
        graceDays: Int,
        consentDone: Bool
    ) -> Bool {
        adsEnabled && !isPro && graceHasPassed(firstLaunchAt: firstLaunchAt, now: now, graceDays: graceDays) && consentDone
    }

    /// Whether to start the consent flow: every condition but the consent itself holds.
    /// With ads off, in the grace period, or for a Pro subscriber, nobody is asked.
    static func shouldRequestConsent(
        adsEnabled: Bool,
        isPro: Bool,
        firstLaunchAt: Date,
        now: Date,
        graceDays: Int,
        consentDone: Bool
    ) -> Bool {
        !consentDone && shouldShow(
            adsEnabled: adsEnabled, isPro: isPro, firstLaunchAt: firstLaunchAt,
            now: now, graceDays: graceDays, consentDone: true
        )
    }

    static func graceHasPassed(firstLaunchAt: Date, now: Date, graceDays: Int) -> Bool {
        now.timeIntervalSince(firstLaunchAt) >= Double(max(graceDays, 0)) * day
    }
}

/// Where native ad cards sit in the Timeline.
enum AdFeed {
    /// If an ad card follows the entry at `index` (0-based, newest first), its ordinal
    /// (0 for the first ad, 1 for the second...); otherwise nil.
    ///
    /// An ad comes after every `interval` entries, never first, and only when another
    /// entry follows, so the feed never ends on an ad.
    static func adOrdinal(afterEntryAt index: Int, entryCount: Int, interval: Int) -> Int? {
        guard interval > 0, index >= 0, index + 1 < entryCount else { return nil }
        let entriesSoFar = index + 1
        guard entriesSoFar % interval == 0 else { return nil }
        return entriesSoFar / interval - 1
    }

    /// Indexes into the combined list of entries and ads where ad cards sit.
    static func positions(entryCount: Int, interval: Int) -> [Int] {
        var result: [Int] = []
        var adsSoFar = 0
        for index in 0..<max(entryCount, 0) {
            if adOrdinal(afterEntryAt: index, entryCount: entryCount, interval: interval) != nil {
                result.append(index + 1 + adsSoFar)
                adsSoFar += 1
            }
        }
        return result
    }

    /// How many ad cards a feed of `entryCount` entries has.
    static func adCount(entryCount: Int, interval: Int) -> Int {
        positions(entryCount: entryCount, interval: interval).count
    }
}
