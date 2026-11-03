import XCTest
@testable import Mnemo

final class AdsConfigurationTests: XCTestCase {
    private var info: [String: Any] { Bundle(for: ThemeStore.self).infoDictionary ?? [:] }

    #if DEBUG
    func testDebugBuildsUseGooglesSampleIdsSoNoRealAdIsEverTapped() {
        XCTAssertEqual(AdsConfig.current, AdsConfig.test, "Debug builds must request test ads only (invalid traffic)")
        XCTAssertEqual(AdsConfig.test.applicationID, "ca-app-pub-3940256099942544~1458002511", "iOS sample app id (spec M5.6)")
        XCTAssertEqual(AdsConfig.test.nativeUnitID, "ca-app-pub-3940256099942544/3986624511", "iOS sample native ad unit")
        XCTAssertEqual(AdsConfig.test.rewardedUnitID, "ca-app-pub-3940256099942544/1712485313", "iOS sample rewarded ad unit")
    }
    #endif

    func testReleaseIdsAreMnemosOwnAdMobAppAndBelongToOneAccount() {
        let publisher = AdsConfig.release.applicationID.components(separatedBy: "~").first
        XCTAssertEqual(publisher, "ca-app-pub-9895139429144805", "release builds use the owner's AdMob account")
        XCTAssertEqual(AdsConfig.release.nativeUnitID.components(separatedBy: "/").first, publisher, "native unit in the same account")
        XCTAssertEqual(AdsConfig.release.rewardedUnitID.components(separatedBy: "/").first, publisher, "rewarded unit in the same account")
    }

    func testInfoPlistCarriesTheSameApplicationIdTheConfigHolds() {
        XCTAssertEqual(info["GADApplicationIdentifier"] as? String, AdsConfig.applicationID,
                       "project.yml's ADMOB_APP_ID and AdsConfig must be changed together, per configuration")
    }

    func testProjectYmlGivesReleaseTheReleaseApplicationId() throws {
        // The Info.plist check above only sees the Debug value the tests run with.
        let yml = try String(contentsOf: URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().appendingPathComponent("project.yml"), encoding: .utf8)
        XCTAssertTrue(yml.contains("ADMOB_APP_ID: \(AdsConfig.release.applicationID)"), "project.yml Release ADMOB_APP_ID matches AdsConfig.release")
    }

    func testInfoPlistListsGooglesSKAdNetworkIdentifiers() {
        let items = (info["SKAdNetworkItems"] as? [[String: String]] ?? []).compactMap { $0["SKAdNetworkIdentifier"] }
        XCTAssertEqual(items.count, 50, "Google's list has 50 identifiers")
        XCTAssertTrue(items.contains("cstr6suwn9.skadnetwork"), "Google's own identifier is first among them")
        XCTAssertEqual(Set(items).count, items.count, "No duplicates")
        XCTAssertTrue(items.allSatisfy { $0.hasSuffix(".skadnetwork") })
    }

    func testThereIsNoTrackingPrompt() {
        XCTAssertNil(info["NSUserTrackingUsageDescription"], "Mnemo never shows the App Tracking Transparency prompt")
    }

    func testAdsAreOffUntilRemoteConfigSaysOtherwise() {
        XCTAssertFalse(AppConfig.default.adsEnabled, "ads_enabled defaults to false")
        XCTAssertEqual(AppConfig.default.adsFeedInterval, 8, "ads_feed_interval")
        XCTAssertEqual(AppConfig.default.adsGraceDays, 3, "ads_grace_days")
    }
}

#if DEBUG
@MainActor
final class AdsOverrideTests: XCTestCase {
    func testDebugOverridesCanSwitchAdsOnWithNoGracePeriod() {
        let (settings, _) = makeSettings()
        let config = ConfigStore(firebase: NoopFirebaseServices(), settings: settings)
        XCTAssertFalse(config.config.adsEnabled)
        settings.debugOverrides = DebugOverrides(adsEnabled: true, adsGraceDays: 0, adsFeedInterval: 2)
        config.reload()
        XCTAssertTrue(config.config.adsEnabled, "ads_enabled override")
        XCTAssertEqual(config.config.adsGraceDays, 0, "ads_grace_days override")
        XCTAssertEqual(config.config.adsFeedInterval, 2, "ads_feed_interval override")
    }

    func testOverridesRoundTripThroughSettings() {
        let suite = "mnemo-tests-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        SettingsStore(defaults: defaults).debugOverrides = DebugOverrides(paywallEnabled: true, adsEnabled: true, adsGraceDays: 0)
        let reloaded = SettingsStore(defaults: defaults).debugOverrides
        XCTAssertEqual(reloaded.adsEnabled, true)
        XCTAssertEqual(reloaded.adsGraceDays, 0)
        XCTAssertEqual(reloaded.paywallEnabled, true)
        XCTAssertNil(reloaded.minBuildIOS)
    }
}
#endif

@MainActor
final class ProSettingsTests: XCTestCase {
    func testTheM5SettingsStartEmpty() {
        let (settings, _) = makeSettings()
        XCTAssertNil(settings.themeTrial, "No trial")
        XCTAssertNil(settings.wallpaperID, "The wallpaper follows the theme")
        XCTAssertNil(settings.notificationSoundID, "The sound follows the theme, then the chime")
    }

    func testWallpaperAndSoundChoicesPersistUnderTheirKeys() {
        let (settings, defaults) = makeSettings()
        settings.wallpaperID = "starry"
        settings.notificationSoundID = "harp"
        XCTAssertEqual(defaults.string(forKey: "wallpaper_id"), "starry")
        XCTAssertEqual(defaults.string(forKey: "notification_sound_id"), "harp")
        settings.wallpaperID = nil
        XCTAssertNil(defaults.object(forKey: "wallpaper_id"), "Following the theme again removes the key")
    }
}
