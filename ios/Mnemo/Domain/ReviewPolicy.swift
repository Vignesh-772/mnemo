import Foundation

struct ReviewConfig: Equatable {
    var minEntries: Int
    var minDays: Int
    var cooldownDays: Int
}

enum ReviewPolicy {
    private static let day: TimeInterval = 86_400

    /// Evaluate only right after a successful save. A custom "rate us" prompt is
    /// never shown; App Store guideline 5.6.1 forbids it, so the answer only ever
    /// gates the native `requestReview` call.
    static func shouldPrompt(
        now: Date,
        entryCount: Int,
        firstLaunchAt: Date,
        lastPromptAt: Date?,
        crashedThisSession: Bool,
        cfg: ReviewConfig
    ) -> Bool {
        guard entryCount >= cfg.minEntries else { return false }
        guard now.timeIntervalSince(firstLaunchAt) >= Double(cfg.minDays) * day else { return false }
        if let lastPromptAt, now.timeIntervalSince(lastPromptAt) < Double(cfg.cooldownDays) * day {
            return false
        }
        return !crashedThisSession
    }
}
