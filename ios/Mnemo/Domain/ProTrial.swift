import Foundation

/// A Pro day: all of Pro for 24 hours, earned by watching a rewarded ad
/// (spec-pro-backup M5.4). Only its end is stored, as `pro_trial_until`.
enum ProTrial {
    static let duration: TimeInterval = 24 * 3_600

    /// When a Pro day started now ends.
    static func end(startingAt now: Date) -> Date { now.addingTimeInterval(duration) }

    /// A day ends at `until`. An end more than a day away can only mean the clock was
    /// set back after it started, which would otherwise stretch the day for as long as
    /// the clock stays wrong, so it counts as over.
    static func isActive(now: Date, until: Date?) -> Bool {
        guard let until else { return false }
        let left = until.timeIntervalSince(now)
        return left > 0 && left <= duration
    }

    /// What the store says, with Pro switched on while a Pro day runs. Owned products
    /// are left alone: an exclusive theme still needs its own purchase.
    static func fold(_ entitlements: Entitlements, until: Date?, now: Date) -> Entitlements {
        guard !entitlements.isPro, isActive(now: now, until: until) else { return entitlements }
        var withDay = entitlements
        withDay.isPro = true
        return withDay
    }

    /// A Pro day is offered exactly when ads would show (M5.6: ads on, not Pro, the grace
    /// period over, consent done). A running Pro day makes the person Pro, so it is never
    /// offered on top of itself.
    static func isOffered(
        adsEnabled: Bool,
        storeIsPro: Bool,
        proDayUntil: Date?,
        firstLaunchAt: Date,
        now: Date,
        graceDays: Int,
        consentDone: Bool
    ) -> Bool {
        AdsPolicy.shouldShow(
            adsEnabled: adsEnabled,
            isPro: storeIsPro || isActive(now: now, until: proDayUntil),
            firstLaunchAt: firstLaunchAt, now: now, graceDays: graceDays, consentDone: consentDone
        )
    }
}
