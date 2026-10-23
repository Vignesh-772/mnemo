import Foundation

enum OnboardingDecider {
    /// Onboarding is for new users only: someone who restored a backup, or who
    /// already has entries, has been here before.
    static func shouldShow(completed: Bool, entryCount: Int, restored: Bool) -> Bool {
        !completed && entryCount == 0 && !restored
    }
}
