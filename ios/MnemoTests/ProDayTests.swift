import XCTest
@testable import Mnemo

private let dayCatalog = ThemeCatalog.loadBundled(bundle: Bundle(for: ThemeStore.self))

/// spec-pro-backup M5.4: one rewarded ad unlocks all of Pro for 24 hours.
final class ProTrialRuleTests: XCTestCase {
    private let now = Date(timeIntervalSince1970: 1_800_000_000)
    private let longAgo = Date(timeIntervalSince1970: 1_700_000_000)

    func testAProDayLastsExactly24Hours() {
        let end = ProTrial.end(startingAt: now)
        XCTAssertEqual(end.timeIntervalSince(now), 24 * 3_600, "A Pro day is 24 hours")
        XCTAssertTrue(ProTrial.isActive(now: now, until: end), "It runs from the start")
        XCTAssertTrue(ProTrial.isActive(now: end.addingTimeInterval(-1), until: end), "...until the last second")
        XCTAssertFalse(ProTrial.isActive(now: end, until: end), "...and is over at its end")
        XCTAssertFalse(ProTrial.isActive(now: now, until: nil), "No end stored means no Pro day")
    }

    func testAnEndMoreThanADayAwayMeansTheClockWasSetBackAndCountsAsOver() {
        let end = now.addingTimeInterval(24 * 3_600 + 60)
        XCTAssertFalse(ProTrial.isActive(now: now, until: end), "Setting the clock back must not stretch a Pro day")
    }

    func testAProDayMakesTheStoreAnswerProButOwnsNothingMore() {
        let free = Entitlements(isPro: false, ownedProducts: [], checkedAt: nil)
        let folded = ProTrial.fold(free, until: ProTrial.end(startingAt: now), now: now)
        XCTAssertTrue(folded.isPro, "During a Pro day every Pro gate opens")
        XCTAssertTrue(folded.ownedProducts.isEmpty, "Exclusive themes still need their own purchase")
        XCTAssertFalse(ProTrial.fold(free, until: now, now: now).isPro, "An ended day grants nothing")
        let subscriber = Entitlements(isPro: true, ownedProducts: [ProductIDs.proMonthly], checkedAt: nil)
        XCTAssertEqual(ProTrial.fold(subscriber, until: nil, now: now), subscriber, "A subscriber is left as is")
    }

    func testAProDayIsOfferedOnlyWhenAdsWouldShowAndNoneIsRunning() {
        func offered(ads: Bool = true, storePro: Bool = false, until: Date? = nil, first: Date? = nil, grace: Int = 3, consent: Bool = true) -> Bool {
            ProTrial.isOffered(
                adsEnabled: ads, storeIsPro: storePro, proDayUntil: until, firstLaunchAt: first ?? longAgo,
                now: now, graceDays: grace, consentDone: consent
            )
        }
        XCTAssertTrue(offered(), "Ads on, free, past the grace period, consent done: offered")
        XCTAssertFalse(offered(ads: false), "Not offered with ads off in Remote Config")
        XCTAssertFalse(offered(storePro: true), "Not offered to a subscriber")
        XCTAssertFalse(offered(until: ProTrial.end(startingAt: now)), "Not offered while a Pro day runs")
        XCTAssertTrue(offered(until: now.addingTimeInterval(-1)), "Offered again once the day is over")
        XCTAssertFalse(offered(first: now.addingTimeInterval(-3_600)), "Not offered in the grace period")
        XCTAssertFalse(offered(consent: false), "Not offered before the consent flow has finished")
    }

    func testProSurfacesShowWhenAProDayCanBeEarnedEvenWithThePaywallOff() {
        XCTAssertTrue(ProGate.showsPro(paywallEnabled: false, entitlements: .free, proDayOffered: true), "A Pro day makes Pro something the user can have")
        XCTAssertFalse(ProGate.showsPro(paywallEnabled: false, entitlements: .free, proDayOffered: false), "With neither, no Pro surface (App Review 2.1)")
    }
}

/// The Pro day put to work through the stores the app uses.
@MainActor
final class ProDayStoreTests: XCTestCase {
    private var clock = Date(timeIntervalSince1970: 1_800_000_000)
    private var directory: URL!

    override func setUp() {
        directory = FileManager.default.temporaryDirectory.appendingPathComponent("mnemo-proday-\(UUID().uuidString)", isDirectory: true)
    }

    override func tearDown() {
        try? FileManager.default.removeItem(at: directory)
    }

    func testStartingAProDayUnlocksProAndIsSaved() {
        var saved: Date?? = .none
        let store = EntitlementStore(catalog: dayCatalog, saveProDay: { saved = .some($0) }, now: { [unowned self] in clock })
        XCTAssertFalse(store.isPro, "Free before the ad")
        let end = store.startProDay()
        XCTAssertTrue(store.isPro, "Pro right after the reward")
        XCTAssertTrue(store.isProDayOnly, "...and only because of the Pro day")
        XCTAssertEqual(saved, .some(end), "The end is saved as pro_trial_until, so the day survives a relaunch")
        XCTAssertEqual(ProGate.recordingLimit(isPro: store.isPro), RecordingLimit.pro, "30-minute voice notes during the day")
    }

    func testAProDayEndsOnTimeAndIsForgotten() {
        var saved: Date?? = .none
        let store = EntitlementStore(catalog: dayCatalog, saveProDay: { saved = .some($0) }, now: { [unowned self] in clock })
        let end = store.startProDay()
        clock = end.addingTimeInterval(1)
        store.refreshClock()
        XCTAssertFalse(store.isPro, "Pro lapses when the day ends")
        XCTAssertNil(store.proDayUntil, "An ended day is forgotten")
        XCTAssertEqual(saved, .some(nil), "...in storage too")
    }

    func testASavedProDayIsRestoredAtLaunchUnlessItIsOver() {
        let running = EntitlementStore(catalog: dayCatalog, proDayUntil: clock.addingTimeInterval(3_600), now: { [unowned self] in clock })
        XCTAssertTrue(running.isPro, "A Pro day saved before a relaunch still counts")
        let ended = EntitlementStore(catalog: dayCatalog, proDayUntil: clock.addingTimeInterval(-1), now: { [unowned self] in clock })
        XCTAssertFalse(ended.isPro, "A day that ended while the app was closed does not")
        XCTAssertNil(ended.proDayUntil, "...and is cleared at launch")
    }

    func testAProDayStartedFromAThemeTriesThatThemeAndEndsWithIt() {
        let (settings, _) = makeSettings()
        let store = EntitlementStore(catalog: dayCatalog, now: { [unowned self] in clock })
        let themes = ThemeStore(settings: settings, entitlements: store, wallpapers: WallpaperStore(directory: directory), catalog: dayCatalog)
        let vintage = dayCatalog.theme(id: "vintage")!
        let end = store.startProDay()
        themes.startTrial(for: vintage, until: end)
        XCTAssertEqual(themes.current.id, "vintage", "Even an exclusive theme shows during its trial")
        XCTAssertEqual(settings.themeTrial?.until, end, "The theme trial ends with the Pro day")
        XCTAssertEqual(settings.themeID, "paper", "The selection is left alone, so the app goes back to it")
    }
}
