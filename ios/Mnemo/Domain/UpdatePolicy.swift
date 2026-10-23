import Foundation

enum UpdateDecision: Equatable {
    case force, soft, none
}

enum UpdatePolicy {
    static let snoozeDays = 3

    /// `current`, `min` and `recommended` are build numbers (`CFBundleVersion`).
    /// A zero threshold means "off", which is also what a missing or broken
    /// remote config yields, so a bad config can never lock anyone out.
    static func decide(current: Int, min: Int, recommended: Int, softPromptAt: Date?, now: Date) -> UpdateDecision {
        if min > 0 && current < min { return .force }
        guard recommended > 0 && current < recommended else { return .none }
        guard let softPromptAt else { return .soft }
        let snooze = Double(snoozeDays) * 86_400
        return now.timeIntervalSince(softPromptAt) >= snooze ? .soft : .none
    }
}
