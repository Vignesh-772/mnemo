import XCTest
@testable import Mnemo

private let catalog = ThemeCatalog.loadBundled(bundle: Bundle(for: ThemeStore.self))

private func theme(_ id: String) -> Theme { catalog.theme(id: id)! }

private let pro = Entitlements(isPro: true, ownedProducts: [ProductIDs.proMonthly], checkedAt: nil)
private func owning(_ playIDs: String...) -> Entitlements {
    Entitlements(isPro: false, ownedProducts: Set(playIDs.map(ProductIDs.appStoreID(forPlayID:))), checkedAt: nil)
}

// MARK: - Product ids (M5.1)

final class ProductIDTests: XCTestCase {
    func testTheAppStoreIdIsTheBundleIdPlusThePlayId() {
        XCTAssertEqual(ProductIDs.appStoreID(forPlayID: "theme_vintage"), "in.vickyapp.mnemo.theme_vintage")
        XCTAssertEqual(ProductIDs.appStoreID(forPlayID: "pro_monthly"), ProductIDs.proMonthly, "Pro follows the same rule")
        XCTAssertEqual(ProductIDs.proMonthly, "in.vickyapp.mnemo.pro_monthly")
    }

    func testOnlyExclusiveThemesHaveAProduct() {
        XCTAssertNil(ProductIDs.appStoreID(for: theme("paper")), "Free themes are not sold")
        XCTAssertNil(ProductIDs.appStoreID(for: theme("rose")), "Pro themes come with the subscription, not a product of their own")
        XCTAssertEqual(ProductIDs.appStoreID(for: theme("starlight")), "in.vickyapp.mnemo.theme_starlight")
    }

    func testTheFourExclusiveProductIdsComeStraightFromThemesJson() {
        XCTAssertEqual(Set(ProductIDs.exclusiveThemeIDs(in: catalog)), [
            "in.vickyapp.mnemo.theme_vintage", "in.vickyapp.mnemo.theme_starlight",
            "in.vickyapp.mnemo.theme_watercolor", "in.vickyapp.mnemo.theme_notebook",
        ])
    }

    func testAProductMapsBackToItsTheme() {
        XCTAssertEqual(ProductIDs.theme(forAppStoreID: "in.vickyapp.mnemo.theme_notebook", in: catalog)?.id, "notebook")
        XCTAssertNil(ProductIDs.theme(forAppStoreID: ProductIDs.proMonthly, in: catalog), "The subscription unlocks no single theme")
        XCTAssertNil(ProductIDs.theme(forAppStoreID: "in.vickyapp.mnemo.theme_nope", in: catalog))
    }
}

// MARK: - Entitlements (M5.1)

final class EntitlementResolverTests: XCTestCase {
    private let now = TestCalendar.date(2026, 10, 24, 12)

    private func resolve(_ records: [EntitlementRecord]) -> Entitlements {
        EntitlementResolver.resolve(records, now: now)
    }

    private func subscription(_ state: SubscriptionState) -> EntitlementRecord {
        EntitlementRecord(productID: ProductIDs.proMonthly, kind: .subscription(state))
    }

    func testNothingOwnedMeansFree() {
        let result = resolve([])
        XCTAssertFalse(result.isPro, "No transactions, no Pro")
        XCTAssertTrue(result.ownedProducts.isEmpty)
        XCTAssertEqual(result.checkedAt, now, "checkedAt records when the store was asked")
    }

    func testProIsOnWhileSubscribedInTheTrialOrInAGraceOrBillingRetryPeriod() {
        for state in [SubscriptionState.subscribed, .inGracePeriod, .inBillingRetry] {
            XCTAssertTrue(resolve([subscription(state)]).isPro, "\\(state) must keep Pro on (spec M5.1)")
        }
    }

    func testProIsOffOnceTheSubscriptionHasExpiredOrBeenRefunded() {
        for state in [SubscriptionState.expired, .revoked] {
            XCTAssertFalse(resolve([subscription(state)]).isPro, "\\(state) must turn Pro off")
        }
    }

    func testAnExclusiveThemeIsOwnedWithoutPro() {
        let result = resolve([EntitlementRecord(productID: "in.vickyapp.mnemo.theme_vintage", kind: .nonConsumable)])
        XCTAssertFalse(result.isPro, "A theme purchase is not a subscription")
        XCTAssertTrue(result.owns(theme("vintage")), "The theme's product is owned")
        XCTAssertFalse(result.owns(theme("starlight")), "Other exclusives are not")
    }

    func testAnotherSubscriptionProductDoesNotGrantPro() {
        let other = EntitlementRecord(productID: "in.vickyapp.mnemo.something_else", kind: .subscription(.subscribed))
        XCTAssertFalse(resolve([other]).isPro, "Only pro_monthly is Pro")
    }
}

// MARK: - What Pro unlocks (M5.2)

final class ProGateTests: XCTestCase {
    func testFreeThemesAreFreeProThemesNeedProAndExclusivesNeedTheirProduct() {
        XCTAssertTrue(ProGate.isThemeUnlocked(theme("paper"), entitlements: .free), "free tier")
        XCTAssertFalse(ProGate.isThemeUnlocked(theme("rose"), entitlements: .free), "pro tier is locked without Pro")
        XCTAssertTrue(ProGate.isThemeUnlocked(theme("rose"), entitlements: pro), "pro tier opens with Pro")
        XCTAssertFalse(ProGate.isThemeUnlocked(theme("vintage"), entitlements: .free), "an exclusive is locked without its product")
    }

    func testAnExclusiveThemeNeedsItsProductEvenWithPro() {
        XCTAssertFalse(ProGate.isThemeUnlocked(theme("vintage"), entitlements: pro), "paid themes need their product, even with Pro")
        var both = pro
        both.ownedProducts.insert("in.vickyapp.mnemo.theme_vintage")
        XCTAssertTrue(ProGate.isThemeUnlocked(theme("vintage"), entitlements: both), "with the product it is unlocked")
    }

    func testAnExclusiveThemeBoughtWithoutProIsUnlockedButItsNeighbourIsNot() {
        let owned = owning("theme_starlight")
        XCTAssertTrue(ProGate.isThemeUnlocked(theme("starlight"), entitlements: owned))
        XCTAssertFalse(ProGate.isThemeUnlocked(theme("watercolor"), entitlements: owned), "Each exclusive is its own purchase")
        XCTAssertFalse(ProGate.isThemeUnlocked(theme("rose"), entitlements: owned), "A theme purchase does not open the Pro tier")
    }

    func testJournalFontsSystemAndAtkinsonAreFreeAndTheRestArePro() {
        XCTAssertTrue(ProGate.isFontUnlocked("system", isPro: false))
        XCTAssertTrue(ProGate.isFontUnlocked("atkinson", isPro: false), "The accessibility font is always free")
        for id in FontCatalog.proFontIDs {
            XCTAssertFalse(ProGate.isFontUnlocked(id, isPro: false), "\\(id) needs Pro")
            XCTAssertTrue(ProGate.isFontUnlocked(id, isPro: true), "\\(id) opens with Pro")
        }
    }

    func testEveryFontInFontsProIsOfferedAsAProJournalFont() {
        let folder = Bundle(for: ThemeStore.self).url(forResource: "fonts-pro", withExtension: nil)
        let files = (try? FileManager.default.contentsOfDirectory(at: XCTUnwrap(folder), includingPropertiesForKeys: nil)) ?? []
        XCTAssertEqual(files.filter { $0.pathExtension == "ttf" }.count, 9, "fonts-pro/ ships eight families in nine files")
        XCTAssertEqual(Set(FontCatalog.proFontIDs), ["lora", "fraunces", "literata", "ebgaramond", "courierprime", "nunito", "caveat", "kalam", "patrickhand"],
                       "All of fonts-pro/ (and Lora) are journal fonts")
    }

    func testTheChimeIsFreeAndTheOtherSixSoundsArePro() {
        XCTAssertEqual(ProGate.freeSoundID, "chime")
        XCTAssertEqual(ProGate.proSoundIDs, ["bell", "harp", "marimba", "wind", "piano", "drop"])
        XCTAssertTrue(ProGate.isSoundUnlocked("chime", entitlements: .free, catalog: catalog))
        for id in ProGate.proSoundIDs {
            XCTAssertFalse(ProGate.isSoundUnlocked(id, entitlements: .free, catalog: catalog), "\\(id) needs Pro")
            XCTAssertTrue(ProGate.isSoundUnlocked(id, entitlements: pro, catalog: catalog), "\\(id) opens with Pro")
        }
    }

    func testAnExclusiveThemeBringsItsOwnSoundWithoutPro() {
        // Vintage Letter carries the piano.
        XCTAssertFalse(ProGate.isSoundUnlocked("piano", entitlements: .free, catalog: catalog))
        XCTAssertTrue(ProGate.isSoundUnlocked("piano", entitlements: owning("theme_vintage"), catalog: catalog), "Owning the theme unlocks its sound")
        XCTAssertFalse(ProGate.isSoundUnlocked("wind", entitlements: owning("theme_vintage"), catalog: catalog), "But not another theme's")
    }

    func testVoiceNotesAreThreeMinutesFreeAndThirtyWithPro() {
        XCTAssertEqual(ProGate.recordingLimit(isPro: false), 180)
        XCTAssertEqual(ProGate.recordingLimit(isPro: true), 1_800)
    }

    func testProIsHiddenWhileThePaywallIsOffAndNothingIsOwned() {
        XCTAssertFalse(ProGate.showsPro(paywallEnabled: false, entitlements: .free),
                       "App Review rejects 'coming soon' placeholders, so a free user sees no Pro surface")
        XCTAssertTrue(ProGate.showsPro(paywallEnabled: true, entitlements: .free))
        XCTAssertTrue(ProGate.showsPro(paywallEnabled: false, entitlements: pro), "A subscriber keeps seeing what they pay for")
        XCTAssertTrue(ProGate.showsPro(paywallEnabled: false, entitlements: owning("theme_vintage")),
                      "Someone who bought a theme can still find it")
    }

    func testEveryBundledSoundFileExistsAsACaf() {
        for id in ProGate.allSoundIDs {
            XCTAssertNotNil(Bundle(for: ThemeStore.self).url(forResource: id, withExtension: "caf"),
                            "\\(id).caf must be in the app bundle for UNNotificationSound(named:)")
        }
    }
}

// MARK: - Wallpapers and sounds as they apply (M5.2, M5.4)

final class WallpaperPolicyTests: XCTestCase {
    private func resolve(_ stored: String?, theme id: String = "paper", pro: Bool = false, photo: Bool = false) -> Wallpaper? {
        WallpaperPolicy.resolve(stored: stored, theme: theme(id), isPro: pro, hasCustomPhoto: photo)
    }

    func testWithoutAChoiceTheThemesOwnWallpaperApplies() {
        XCTAssertNil(resolve(nil, theme: "paper"), "A plain theme has no wallpaper")
        XCTAssertEqual(resolve(nil, theme: "starlight"), .bundled("starry"), "An exclusive theme ships with its wallpaper")
    }

    func testNoneTurnsTheWallpaperOffEvenForAThemeThatHasOne() {
        XCTAssertNil(resolve(WallpaperPolicy.none, theme: "starlight", pro: true))
    }

    func testBundledWallpapersAreProAndFallBackToTheThemeDefaultWithoutPro() {
        XCTAssertEqual(resolve("dusk", pro: true), .bundled("dusk"))
        XCTAssertNil(resolve("dusk", pro: false), "Without Pro the choice is ignored")
        XCTAssertEqual(resolve("dusk", theme: "vintage", pro: false), .bundled("kraft"), "and the theme's own wallpaper still shows")
    }

    func testTheOwnPhotoNeedsProAndAFileOnDisk() {
        XCTAssertEqual(resolve(WallpaperPolicy.custom, pro: true, photo: true), .custom)
        XCTAssertNil(resolve(WallpaperPolicy.custom, pro: false, photo: true), "Pro only")
        XCTAssertNil(resolve(WallpaperPolicy.custom, pro: true, photo: false), "No photo, no wallpaper")
    }

    func testAnUnknownWallpaperIdIsIgnored() {
        XCTAssertNil(resolve("no-such-wallpaper", pro: true))
    }

    func testEveryBundledWallpaperHasAThumbnailAndLoads() {
        let bundle = Bundle(for: ThemeStore.self)
        for id in WallpaperPolicy.bundledIDs {
            XCTAssertNotNil(WallpaperImages.bundled(id, bundle: bundle), "\\(id).webp must decode")
            XCTAssertNotNil(WallpaperImages.bundled(id, thumbnail: true, bundle: bundle), "\\(id)-thumb.webp must decode")
        }
        let folder = bundle.url(forResource: "wallpapers", withExtension: nil)
        let shipped = ((try? FileManager.default.contentsOfDirectory(atPath: folder?.path ?? "")) ?? [])
            .filter { $0.hasSuffix(".webp") && !$0.hasSuffix("-thumb.webp") }
        XCTAssertEqual(Set(shipped.map { String($0.dropLast(5)) }), Set(WallpaperPolicy.bundledIDs), "wallpapers/ and the id list must agree")
    }
}

final class SoundPolicyTests: XCTestCase {
    private func sound(_ stored: String?, theme id: String = "paper", _ entitlements: Entitlements = .free) -> String {
        SoundPolicy.effectiveSound(stored: stored, theme: theme(id), entitlements: entitlements, catalog: catalog)
    }

    func testTheChimeIsTheDefault() {
        XCTAssertEqual(sound(nil), "chime")
    }

    func testAProSoundNeedsPro() {
        XCTAssertEqual(sound("bell", pro), "bell")
        XCTAssertEqual(sound("bell"), "chime", "A locked choice falls back to the chime")
    }

    func testAnOwnedExclusiveThemesSoundFollowsTheThemeUnlessTheChoiceSaysOtherwise() {
        let owned = owning("theme_starlight")
        XCTAssertEqual(sound(nil, theme: "starlight", owned), "wind", "Starlight's own sound")
        XCTAssertEqual(sound("chime", theme: "starlight", owned), "chime", "An explicit choice wins")
    }

    func testAThemeSoundThatIsNotOwnedIsNotUsed() {
        XCTAssertEqual(sound(nil, theme: "starlight"), "chime", "Not owned (say, on a trial), so no sound comes with it")
    }

    func testAnUnknownSoundFallsBackToTheChime() {
        XCTAssertEqual(sound("gong", pro), "chime")
    }

    func testTheNotificationFileIsTheIdWithACafExtension() {
        XCTAssertEqual(SoundPolicy.fileName(for: "marimba"), "marimba.caf")
    }
}

// MARK: - Theme trial (M5.4)

@MainActor
final class ThemeTrialTests: XCTestCase {
    private let start = TestCalendar.date(2026, 10, 24, 12)

    func testATrialLastsExactlyTwentyFourHours() {
        let trial = ThemeTrial.start(themeID: "rose", now: start)
        XCTAssertEqual(trial.until, start.addingTimeInterval(24 * 3_600))
        XCTAssertTrue(trial.isActive(at: start.addingTimeInterval(24 * 3_600 - 1)), "One second before the end it is still on")
        XCTAssertFalse(trial.isActive(at: start.addingTimeInterval(24 * 3_600)), "At the end it is over")
    }

    func testAnActiveTrialShowsTheTriedThemeWithoutChangingTheSelection() {
        let trial = ThemeTrial.start(themeID: "vintage", now: start)
        let during = start.addingTimeInterval(3_600)
        let shown = ThemeSelection.effectiveTheme(selectedID: "ink", trial: trial, entitlements: .free, catalog: catalog, now: during)
        XCTAssertEqual(shown.id, "vintage", "The trial wins while it runs")
        XCTAssertTrue(ThemeSelection.isOnTrial(shown, trial: trial, entitlements: .free, now: during))
    }

    func testWhenTheTrialExpiresTheAppReturnsToTheLastThemeTheUserOwned() {
        let trial = ThemeTrial.start(themeID: "vintage", now: start)
        let after = start.addingTimeInterval(25 * 3_600)
        let shown = ThemeSelection.effectiveTheme(selectedID: "ink", trial: trial, entitlements: .free, catalog: catalog, now: after)
        XCTAssertEqual(shown.id, "ink", "Back to the selected theme")
    }

    func testIfTheSelectionIsNoLongerAllowedTheFreeDefaultTakesOver() {
        // Pro lapsed while Rose was selected.
        let shown = ThemeSelection.effectiveTheme(selectedID: "rose", trial: nil, entitlements: .free, catalog: catalog, now: start)
        XCTAssertEqual(shown.id, "paper")
    }

    func testATrialForAThemeTheUserOwnsIsNotReportedAsATrial() {
        let trial = ThemeTrial.start(themeID: "rose", now: start)
        XCTAssertFalse(ThemeSelection.isOnTrial(theme("rose"), trial: trial, entitlements: pro, now: start), "Pro already has it")
    }

    func testATrialForAnUnknownThemeIsIgnored() {
        let trial = ThemeTrial.start(themeID: "gone", now: start)
        let shown = ThemeSelection.effectiveTheme(selectedID: "sage", trial: trial, entitlements: .free, catalog: catalog, now: start)
        XCTAssertEqual(shown.id, "sage")
    }

    func testTheTrialIsStoredUnderThemeTrialKeys() {
        let suite = "mnemo-tests-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let trial = ThemeTrial.start(themeID: "vintage", now: start)
        let settings = SettingsStore(defaults: defaults)
        settings.themeTrial = trial
        XCTAssertEqual(defaults.string(forKey: "theme_trial_id"), "vintage")
        XCTAssertEqual((defaults.object(forKey: "theme_trial_until") as? NSNumber)?.int64Value, Int64(trial.until.timeIntervalSince1970 * 1000))
        XCTAssertEqual(SettingsStore(defaults: defaults).themeTrial, trial, "It survives a relaunch")
    }
}

// MARK: - Ads (M5.6)

final class AdsPolicyTests: XCTestCase {
    private let first = TestCalendar.date(2026, 10, 1)
    private let now = TestCalendar.date(2026, 10, 24)

    private func show(enabled: Bool = true, pro: Bool = false, first: Date? = nil, now: Date? = nil, grace: Int = 3, consent: Bool = true) -> Bool {
        AdsPolicy.shouldShow(adsEnabled: enabled, isPro: pro, firstLaunchAt: first ?? self.first, now: now ?? self.now, graceDays: grace, consentDone: consent)
    }

    func testAdsShowWhenAllFourConditionsHold() {
        XCTAssertTrue(show())
    }

    func testAdsStayOffUnlessRemoteConfigTurnsThemOn() {
        XCTAssertFalse(show(enabled: false), "ads_enabled is false by default")
    }

    func testProNeverSeesAds() {
        XCTAssertFalse(show(pro: true))
    }

    func testAdsWaitForTheGracePeriodAfterFirstLaunch() {
        let launch = TestCalendar.date(2026, 10, 22, 12)
        let almost = launch.addingTimeInterval(3 * 86_400 - 1)
        let exactly = launch.addingTimeInterval(3 * 86_400)
        XCTAssertFalse(show(first: launch, now: almost), "One second inside the grace period")
        XCTAssertTrue(show(first: launch, now: exactly), "Exactly ads_grace_days after install")
    }

    func testAGraceOfZeroDaysMeansAdsFromTheStart() {
        XCTAssertTrue(show(first: now, now: now, grace: 0))
    }

    func testAdsNeedTheConsentFlowToHaveCompleted() {
        XCTAssertFalse(show(consent: false))
    }

    func testConsentIsRequestedOnlyWhenAdsCouldOtherwiseShow() {
        func ask(enabled: Bool = true, pro: Bool = false, grace: Int = 3, consent: Bool = false, now: Date? = nil) -> Bool {
            AdsPolicy.shouldRequestConsent(adsEnabled: enabled, isPro: pro, firstLaunchAt: first, now: now ?? self.now, graceDays: grace, consentDone: consent)
        }
        XCTAssertTrue(ask(), "Ads would show, consent is missing: ask")
        XCTAssertFalse(ask(consent: true), "Already done: do not ask again")
        XCTAssertFalse(ask(enabled: false), "With ads off nobody is asked")
        XCTAssertFalse(ask(pro: true), "Nor a Pro subscriber")
        XCTAssertFalse(ask(now: first.addingTimeInterval(86_400)), "Nor someone still in the grace period")
    }
}

final class AdFeedTests: XCTestCase {
    func testAnAdFollowsEveryEighthEntryAndNeverLeadsTheFeed() {
        // 20 entries, interval 8: ads after the 8th and the 16th.
        XCTAssertEqual(AdFeed.positions(entryCount: 20, interval: 8), [8, 17], "Combined-list indexes of the ad cards")
        XCTAssertNotEqual(AdFeed.positions(entryCount: 20, interval: 8).first, 0, "Never the first item")
    }

    func testTheFeedNeverEndsOnAnAd() {
        XCTAssertEqual(AdFeed.positions(entryCount: 16, interval: 8), [8], "The 16th entry is last, so no ad follows it")
        XCTAssertEqual(AdFeed.positions(entryCount: 8, interval: 8), [], "Exactly one interval of entries has no ad yet")
        XCTAssertEqual(AdFeed.positions(entryCount: 9, interval: 8), [8], "The ninth entry earns the first ad")
    }

    func testShortFeedsAndOddIntervals() {
        XCTAssertEqual(AdFeed.positions(entryCount: 0, interval: 8), [])
        XCTAssertEqual(AdFeed.positions(entryCount: 7, interval: 8), [])
        XCTAssertEqual(AdFeed.positions(entryCount: 7, interval: 3), [3, 7], "Interval 3: after entries 3 and 6")
        XCTAssertEqual(AdFeed.positions(entryCount: 3, interval: 1), [1, 3], "Interval 1: between every pair, not after the last")
    }

    func testAZeroOrNegativeIntervalMeansNoAds() {
        XCTAssertEqual(AdFeed.positions(entryCount: 30, interval: 0), [])
        XCTAssertEqual(AdFeed.positions(entryCount: 30, interval: -4), [])
    }

    func testAnAdOrdinalIsTheAdsPlaceInTheFeed() {
        XCTAssertEqual(AdFeed.adOrdinal(afterEntryAt: 7, entryCount: 20, interval: 8), 0, "After the 8th entry: the first ad")
        XCTAssertEqual(AdFeed.adOrdinal(afterEntryAt: 15, entryCount: 20, interval: 8), 1, "After the 16th: the second")
        XCTAssertNil(AdFeed.adOrdinal(afterEntryAt: 6, entryCount: 20, interval: 8))
        XCTAssertNil(AdFeed.adOrdinal(afterEntryAt: 19, entryCount: 20, interval: 8), "Nothing after the last entry")
    }

    func testTheNumberOfAdsMatchesThePositions() {
        XCTAssertEqual(AdFeed.adCount(entryCount: 100, interval: 8), 12)
    }
}
