import XCTest
@testable import Mnemo

// MARK: - OnboardingDecider

final class OnboardingDeciderTests: XCTestCase {
    func testOnboardingShowsOnlyForNewUsersWhoHaveNotCompletedItNorRestored() {
        XCTAssertTrue(
            OnboardingDecider.shouldShow(completed: false, entryCount: 0, restored: false),
            "A brand-new user must see onboarding"
        )
    }

    func testOnboardingIsHiddenOnceCompleted() {
        XCTAssertFalse(
            OnboardingDecider.shouldShow(completed: true, entryCount: 0, restored: false),
            "Completing or skipping onboarding must stop it from returning"
        )
    }

    func testOnboardingIsHiddenWhenTheDiaryAlreadyHasEntries() {
        XCTAssertFalse(
            OnboardingDecider.shouldShow(completed: false, entryCount: 1, restored: false),
            "Someone with entries has been here before, so onboarding must not show"
        )
    }

    func testOnboardingIsHiddenAfterABackupRestore() {
        XCTAssertFalse(
            OnboardingDecider.shouldShow(completed: false, entryCount: 0, restored: true),
            "A restored install must skip onboarding even if it has no entries yet"
        )
    }

    func testOnboardingTruthTableMatchesSpecFormula() {
        for completed in [false, true] {
            for count in [0, 3] {
                for restored in [false, true] {
                    let expected = !completed && count == 0 && !restored
                    XCTAssertEqual(
                        OnboardingDecider.shouldShow(completed: completed, entryCount: count, restored: restored),
                        expected,
                        "completed=\(completed) entries=\(count) restored=\(restored)"
                    )
                }
            }
        }
    }
}

// MARK: - ReviewPolicy

final class ReviewPolicyTests: XCTestCase {
    private let now = TestCalendar.date(2026, 10, 24, 12)
    private let cfg = ReviewConfig(minEntries: 5, minDays: 3, cooldownDays: 60)
    private var longAgo: Date { TestCalendar.date(2026, 9, 1) }

    private func decide(
        entries: Int = 5, firstLaunch: Date? = nil, last: Date? = nil, crashed: Bool = false, cfg: ReviewConfig? = nil
    ) -> Bool {
        ReviewPolicy.shouldPrompt(
            now: now, entryCount: entries, firstLaunchAt: firstLaunch ?? longAgo,
            lastPromptAt: last, crashedThisSession: crashed, cfg: cfg ?? self.cfg
        )
    }

    func testReviewPromptsWhenEveryConditionHolds() {
        XCTAssertTrue(decide(), "All four conditions hold, so the native prompt may be requested")
    }

    func testReviewWaitsForTheMinimumNumberOfEntries() {
        XCTAssertFalse(decide(entries: 4), "One entry short of review_min_entries must not prompt")
        XCTAssertTrue(decide(entries: 5), "Exactly review_min_entries must prompt")
    }

    func testReviewWaitsForTheMinimumNumberOfDaysSinceFirstLaunch() {
        let twoDaysAgo = now.addingTimeInterval(-2 * 86_400)
        let threeDaysAgo = now.addingTimeInterval(-3 * 86_400)
        XCTAssertFalse(decide(firstLaunch: twoDaysAgo), "Two days after install is too early for review_min_days = 3")
        XCTAssertTrue(decide(firstLaunch: threeDaysAgo), "Exactly review_min_days after install must prompt")
    }

    func testReviewRespectsTheCooldownSinceTheLastPrompt() {
        let thirtyDaysAgo = now.addingTimeInterval(-30 * 86_400)
        let sixtyDaysAgo = now.addingTimeInterval(-60 * 86_400)
        XCTAssertFalse(decide(last: thirtyDaysAgo), "30 days after a prompt is inside the 60-day cooldown")
        XCTAssertTrue(decide(last: sixtyDaysAgo), "Exactly review_cooldown_days after a prompt must prompt again")
    }

    func testReviewPromptsWhenItHasNeverPromptedBefore() {
        XCTAssertTrue(decide(last: nil), "A nil lastPromptAt means the cooldown does not apply")
    }

    func testReviewNeverPromptsAfterACrash() {
        XCTAssertFalse(decide(crashed: true), "Someone who just crashed must not be asked to rate")
    }

    func testReviewUsesTheThresholdsFromRemoteConfig() {
        let strict = ReviewConfig(minEntries: 50, minDays: 3, cooldownDays: 60)
        XCTAssertFalse(decide(entries: 49, cfg: strict), "A remote review_min_entries of 50 must override the default of 5")
    }
}

// MARK: - UpdatePolicy

final class UpdatePolicyTests: XCTestCase {
    private let now = TestCalendar.date(2026, 10, 24, 12)

    private func decide(current: Int = 10, min: Int = 0, recommended: Int = 0, snoozedAt: Date? = nil) -> UpdateDecision {
        UpdatePolicy.decide(current: current, min: min, recommended: recommended, softPromptAt: snoozedAt, now: now)
    }

    func testUpdateIsForcedWhenTheBuildIsBelowTheMinimum() {
        XCTAssertEqual(decide(current: 10, min: 11), .force, "A build below min_build_ios must be forced to update")
    }

    func testUpdateIsNotForcedWhenTheBuildEqualsTheMinimum() {
        XCTAssertEqual(decide(current: 10, min: 10), .none, "The minimum build itself is still supported")
    }

    func testAMinimumOfZeroNeverForcesAnUpdate() {
        XCTAssertEqual(decide(current: 0, min: 0), .none, "Zero means off, which is also what a broken config yields")
    }

    func testSoftUpdateIsOfferedBelowTheRecommendedBuild() {
        XCTAssertEqual(decide(current: 10, recommended: 12), .soft, "A build below recommended_build_ios gets the soft prompt")
    }

    func testARecommendedBuildOfZeroNeverOffersASoftUpdate() {
        XCTAssertEqual(decide(current: 1, recommended: 0), .none, "Zero means off")
    }

    func testForcedUpdateWinsOverSoftUpdate() {
        XCTAssertEqual(decide(current: 5, min: 8, recommended: 12), .force, "Force takes priority when both apply")
    }

    func testLaterSnoozesTheSoftPromptForThreeDays() {
        let twoDaysAgo = now.addingTimeInterval(-2 * 86_400)
        XCTAssertEqual(decide(current: 10, recommended: 12, snoozedAt: twoDaysAgo), .none, "Two days after Later is still snoozed")
    }

    func testSoftPromptReturnsOnceThreeDaysHavePassed() {
        let threeDaysAgo = now.addingTimeInterval(-3 * 86_400)
        XCTAssertEqual(decide(current: 10, recommended: 12, snoozedAt: threeDaysAgo), .soft, "Exactly three days after Later the prompt returns")
    }

    func testSnoozeNeverSuppressesAForcedUpdate() {
        XCTAssertEqual(decide(current: 5, min: 8, snoozedAt: now), .force, "A snooze applies to the soft prompt only")
    }
}

// MARK: - AppLock

final class AppLockRuleTests: XCTestCase {
    func testAppLockNeverLocksWhenItIsOff() {
        XCTAssertFalse(AppLock.shouldLock(enabled: false, coldStart: true, backgroundMs: 999_999, timeoutS: 0), "Disabled means never")
    }

    func testAppLockAlwaysLocksOnAColdStartWhenOn() {
        XCTAssertTrue(AppLock.shouldLock(enabled: true, coldStart: true, backgroundMs: 0, timeoutS: 300), "A cold start always needs an unlock")
    }

    func testAppLockWaitsForTheTimeoutAfterBackgrounding() {
        XCTAssertFalse(AppLock.shouldLock(enabled: true, coldStart: false, backgroundMs: 59_999, timeoutS: 60), "One ms under the timeout stays unlocked")
        XCTAssertTrue(AppLock.shouldLock(enabled: true, coldStart: false, backgroundMs: 60_000, timeoutS: 60), "Exactly the timeout locks")
    }

    func testAppLockWithZeroTimeoutLocksOnEveryReturn() {
        XCTAssertTrue(AppLock.shouldLock(enabled: true, coldStart: false, backgroundMs: 0, timeoutS: 0), "Immediately means any time away locks")
    }
}

// MARK: - The controller that applies AppLock

@MainActor
final class AppLockControllerTests: XCTestCase {
    private var clock = TestCalendar.date(2026, 10, 24, 12)

    private func make(enabled: Bool, timeout: Int = 60, auth: FakeAuthenticator = FakeAuthenticator()) -> (AppLockController, SettingsStore, FakeAuthenticator) {
        let (settings, _) = makeSettings()
        settings.appLockEnabled = enabled
        settings.appLockTimeoutS = timeout
        let controller = AppLockController(settings: settings, authenticator: auth, now: { [unowned self] in clock })
        return (controller, settings, auth)
    }

    func testTheDiaryIsLockedFromTheFirstFrameOfAColdStartWhenAppLockIsOn() {
        let (controller, _, _) = make(enabled: true)
        XCTAssertTrue(controller.isLocked, "Content must never flash before the lock check")
    }

    func testTheDiaryIsNotLockedWhenAppLockIsOff() {
        let (controller, _, _) = make(enabled: false)
        controller.didBecomeActive()
        XCTAssertFalse(controller.isLocked, "No lock when app lock is off")
    }

    func testAShortTripToTheBackgroundDoesNotRelock() async {
        let (controller, _, _) = make(enabled: true, timeout: 60)
        controller.didBecomeActive()
        await controller.unlock()
        XCTAssertFalse(controller.isLocked)

        controller.didEnterBackground()
        clock = clock.addingTimeInterval(30)
        controller.didBecomeActive()
        XCTAssertFalse(controller.isLocked, "30 s away is inside the 60 s timeout")
    }

    func testALongTripToTheBackgroundRelocks() async {
        let (controller, _, auth) = make(enabled: true, timeout: 60)
        controller.didBecomeActive()
        await controller.unlock()
        auth.succeeds = false

        controller.didEnterBackground()
        clock = clock.addingTimeInterval(61)
        controller.didBecomeActive()
        XCTAssertTrue(controller.isLocked, "61 s away is past the 60 s timeout")
    }

    func testTheSystemAuthenticationSheetDoesNotCountAsLeavingTheApp() async {
        let (controller, _, _) = make(enabled: true, timeout: 0)
        controller.didBecomeActive()
        await controller.unlock()
        XCTAssertFalse(controller.isLocked)

        // The Face ID sheet makes the app inactive and active again, with no
        // background in between; with a zero timeout this must not loop.
        controller.willResignActive()
        controller.didBecomeActive()
        XCTAssertFalse(controller.isLocked, "Inactive-then-active without a background trip must not relock")
    }

    func testThePrivacyBlurFollowsAppActivityWhileAppLockIsOn() {
        let (controller, _, _) = make(enabled: true)
        controller.willResignActive()
        XCTAssertTrue(controller.privacyBlurActive, "The app switcher must show the blur while app lock is on")
        controller.didBecomeActive()
        XCTAssertFalse(controller.privacyBlurActive, "The blur goes away when the app is active again")
    }

    func testThereIsNoBlurWhenAppLockIsOff() {
        let (controller, _, _) = make(enabled: false)
        controller.willResignActive()
        XCTAssertFalse(controller.privacyBlurActive, "On iOS the blur exists only while app lock is on")
    }

    func testUnlockingNeedsSuccessfulAuthentication() async {
        let auth = FakeAuthenticator()
        auth.succeeds = false
        let (controller, _, _) = make(enabled: true, auth: auth)
        await controller.unlock()
        XCTAssertTrue(controller.isLocked, "A failed or cancelled prompt must leave the diary locked")
        auth.succeeds = true
        await controller.unlock()
        XCTAssertFalse(controller.isLocked, "A successful prompt unlocks")
    }

    func testAppLockCannotBeEnabledWithoutADeviceCredential() {
        let auth = FakeAuthenticator()
        auth.available = false
        let (controller, settings, _) = make(enabled: false, auth: auth)
        XCTAssertFalse(controller.enableAppLock(), "No passcode means app lock must refuse, not lock the person out")
        XCTAssertFalse(settings.appLockEnabled, "The setting must stay off")
    }

    func testCoverChangesAreReportedSynchronouslyForTheAppSwitcherSnapshot() async {
        let (controller, _, _) = make(enabled: true)
        controller.didBecomeActive()
        await controller.unlock()
        XCTAssertFalse(controller.coverNeeded, "Unlocked and active: nothing to cover")

        var reported: [Bool] = []
        controller.onCoverNeededChange = { reported.append($0) }
        controller.willResignActive()
        XCTAssertEqual(reported, [true], "The cover must be requested the moment the app resigns, before the snapshot")
        controller.didBecomeActive()
        XCTAssertEqual(reported, [true, false], "The cover must go when the app is active and unlocked")
    }
}
