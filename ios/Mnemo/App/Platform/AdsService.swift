import GoogleMobileAds
import UserMessagingPlatform
import Observation
import UIKit

/// One build's AdMob ids.
struct AdIDs: Equatable {
    var applicationID: String
    var nativeUnitID: String
    var rewardedUnitID: String
}

/// Ad ids in one place (spec-pro-backup M5.6). Release builds use Mnemo's own AdMob units;
/// Debug builds keep Google's samples, because tapping a real ad from a development build
/// counts as invalid traffic and can get the AdMob account suspended. The application id
/// also sits in `project.yml` (`ADMOB_APP_ID` per configuration, copied into Info.plist),
/// and a test keeps the two equal.
enum AdsConfig {
    /// Mnemo (iOS) in AdMob account pub-9895139429144805, created 3 Nov 2026.
    static let release = AdIDs(
        applicationID: "ca-app-pub-9895139429144805~8262756444",
        nativeUnitID: "ca-app-pub-9895139429144805/9259931318",
        rewardedUnitID: "ca-app-pub-9895139429144805/9442929992"
    )
    /// Google's samples: they only ever serve test ads.
    static let test = AdIDs(
        applicationID: "ca-app-pub-3940256099942544~1458002511",
        nativeUnitID: "ca-app-pub-3940256099942544/3986624511",
        rewardedUnitID: "ca-app-pub-3940256099942544/1712485313"
    )
    #if DEBUG
    static let current = test
    #else
    static let current = release
    #endif
    static var applicationID: String { current.applicationID }
    static var nativeUnitID: String { current.nativeUnitID }
    static var rewardedUnitID: String { current.rewardedUnitID }
    /// Native ads kept ready for the Timeline; an ad object may be on screen only once.
    static let nativeAdsToKeep = 3
    /// Native ads expire after about an hour; ask again a little before that.
    static let nativeAdLifetime: TimeInterval = 50 * 60
}

enum RewardOutcome: Equatable {
    case earned
    /// The ad was closed before the reward.
    case notEarned
    /// No ad could be loaded or shown.
    case unavailable
}

/// Consent, native ads and the rewarded ad. Nothing here runs unless `AdsPolicy` allows
/// it: ads are on in Remote Config, the person is not Pro and the grace period is over.
/// There is no App Tracking Transparency prompt.
@MainActor @Observable
final class AdsService {
    /// The UMP consent flow has finished and ads may be requested.
    private(set) var consentDone = false
    private(set) var nativeAds: [NativeAd] = []
    private(set) var rewardedReady = false

    @ObservationIgnored private let settings: SettingsStore
    @ObservationIgnored private let configStore: ConfigStore
    @ObservationIgnored private let entitlements: EntitlementStore
    @ObservationIgnored private let now: () -> Date
    @ObservationIgnored private var consentRequested = false
    @ObservationIgnored private var sdkStarted = false
    @ObservationIgnored private var nativeFetcher: NativeAdFetcher?
    @ObservationIgnored private var nativeLoadedAt: Date?
    @ObservationIgnored private var rewarded: RewardedAd?
    @ObservationIgnored private var presenter: RewardedPresenter?

    init(
        settings: SettingsStore,
        configStore: ConfigStore,
        entitlements: EntitlementStore,
        now: @escaping () -> Date = Date.init
    ) {
        self.settings = settings
        self.configStore = configStore
        self.entitlements = entitlements
        self.now = now
    }

    private var policyInputs: (adsEnabled: Bool, isPro: Bool, firstLaunchAt: Date, now: Date, graceDays: Int) {
        (configStore.config.adsEnabled, entitlements.isPro, settings.firstLaunchAt, now(), configStore.config.adsGraceDays)
    }

    /// Whether ad cards and the rewarded offer may show right now.
    var shouldShowAds: Bool {
        let p = policyInputs
        return AdsPolicy.shouldShow(
            adsEnabled: p.adsEnabled, isPro: p.isPro, firstLaunchAt: p.firstLaunchAt,
            now: p.now, graceDays: p.graceDays, consentDone: consentDone
        )
    }

    /// A Pro day can be earned right now (spec-pro-backup M5.4): exactly when ads would
    /// show, which a running Pro day already rules out by making the person Pro.
    var isProDayOffered: Bool {
        let p = policyInputs
        return ProTrial.isOffered(
            adsEnabled: p.adsEnabled, storeIsPro: entitlements.storeEntitlements.isPro,
            proDayUntil: entitlements.proDayUntil, firstLaunchAt: p.firstLaunchAt,
            now: p.now, graceDays: p.graceDays, consentDone: consentDone
        )
    }

    // MARK: Starting

    /// Call after the onboarding gate (never during onboarding), at launch and again
    /// when the config, the entitlements or the foreground state change. Consent is
    /// requested once per launch, and only when ads could actually be shown.
    func start() {
        let p = policyInputs
        if !consentRequested, AdsPolicy.shouldRequestConsent(
            adsEnabled: p.adsEnabled, isPro: p.isPro, firstLaunchAt: p.firstLaunchAt,
            now: p.now, graceDays: p.graceDays, consentDone: consentDone
        ) {
            consentRequested = true
            Task { await runConsent() }
            return
        }
        if shouldShowAds {
            loadNativeAdsIfNeeded()
            if !rewardedReady { Task { await loadRewarded() } }
        } else if !nativeAds.isEmpty {
            // Pro was bought, or ads were switched off: drop what was loaded.
            nativeAds = []
            rewarded = nil
            rewardedReady = false
        }
    }

    private func runConsent() async {
        let parameters = RequestParameters()
        #if DEBUG
        // MNEMO_UMP_EEA=1 makes the consent form appear outside the EEA, to see it.
        if ProcessInfo.processInfo.environment["MNEMO_UMP_EEA"] == "1" {
            let debug = DebugSettings()
            debug.geography = .EEA
            parameters.debugSettings = debug
        }
        #endif
        do {
            try await ConsentInformation.shared.requestConsentInfoUpdate(with: parameters)
            try await ConsentForm.loadAndPresentIfRequired(from: Self.topViewController())
        } catch {
            // No consent information, no ads. The flow is tried again at the next launch.
        }
        guard ConsentInformation.shared.canRequestAds else { return }
        consentDone = true
        startSDK()
        start()
    }

    private func startSDK() {
        guard !sdkStarted else { return }
        sdkStarted = true
        MobileAds.shared.start(completionHandler: nil)
    }

    // MARK: Native ads

    private func loadNativeAdsIfNeeded() {
        if let loadedAt = nativeLoadedAt, !nativeAds.isEmpty, now().timeIntervalSince(loadedAt) < AdsConfig.nativeAdLifetime { return }
        guard nativeFetcher == nil else { return }
        let fetcher = NativeAdFetcher(count: AdsConfig.nativeAdsToKeep, rootViewController: Self.topViewController()) { [weak self] ads in
            guard let self else { return }
            self.nativeFetcher = nil
            guard !ads.isEmpty else { return }
            self.nativeAds = ads
            self.nativeLoadedAt = self.now()
        }
        nativeFetcher = fetcher
        fetcher.load()
    }

    // MARK: Rewarded

    func loadRewarded() async {
        guard shouldShowAds, rewarded == nil else { return }
        do {
            rewarded = try await RewardedAd.load(with: AdsConfig.rewardedUnitID, request: Request())
            rewardedReady = true
        } catch {
            rewarded = nil
            rewardedReady = false
        }
    }

    /// Shows the rewarded ad and says how it went: watched to the end, closed early, or
    /// no ad to show (which deserves a "try again" message; closing early does not).
    func showRewarded() async -> RewardOutcome {
        if rewarded == nil { await loadRewarded() }
        guard shouldShowAds, let ad = rewarded, let controller = Self.topViewController() else { return .unavailable }
        rewarded = nil
        rewardedReady = false
        let earned = await withCheckedContinuation { (continuation: CheckedContinuation<Bool, Never>) in
            let presenter = RewardedPresenter(ad: ad, continuation: continuation)
            self.presenter = presenter
            presenter.present(from: controller)
        }
        presenter = nil
        Task { await loadRewarded() }
        return earned ? .earned : .notEarned
    }

    // MARK: Presenting

    static func topViewController(base: UIViewController? = nil) -> UIViewController? {
        let root = base ?? UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap(\.windows)
            .first(where: \.isKeyWindow)?.rootViewController
        if let presented = root?.presentedViewController { return topViewController(base: presented) }
        if let navigation = root as? UINavigationController { return topViewController(base: navigation.visibleViewController) }
        if let tab = root as? UITabBarController { return topViewController(base: tab.selectedViewController) }
        return root
    }
}

/// Loads a few native ads at once and hands them over together.
final class NativeAdFetcher: NSObject, NativeAdLoaderDelegate, @unchecked Sendable {
    private var loader: AdLoader?
    private var received: [NativeAd] = []
    private let completion: @MainActor ([NativeAd]) -> Void
    private let count: Int
    private weak var rootViewController: UIViewController?

    @MainActor
    init(count: Int, rootViewController: UIViewController?, completion: @escaping @MainActor ([NativeAd]) -> Void) {
        self.count = count
        self.rootViewController = rootViewController
        self.completion = completion
        super.init()
    }

    @MainActor
    func load() {
        let options = MultipleAdsAdLoaderOptions()
        options.numberOfAds = count
        let loader = AdLoader(adUnitID: AdsConfig.nativeUnitID, rootViewController: rootViewController, adTypes: [.native], options: [options])
        loader.delegate = self
        self.loader = loader
        loader.load(Request())
    }

    func adLoader(_ adLoader: AdLoader, didReceive nativeAd: NativeAd) {
        received.append(nativeAd)
    }

    func adLoaderDidFinishLoading(_ adLoader: AdLoader) {
        let ads = received
        Task { @MainActor in completion(ads) }
    }

    func adLoader(_ adLoader: AdLoader, didFailToReceiveAdWithError error: Error) {
        // Called once for a failed request; ads that did arrive are still handed over by
        // adLoaderDidFinishLoading, which follows.
        if received.isEmpty {
            Task { @MainActor in completion([]) }
        }
    }
}

/// Presents one rewarded ad and reports whether the reward was earned when it closes.
@MainActor
final class RewardedPresenter: NSObject, FullScreenContentDelegate {
    private let ad: RewardedAd
    private var continuation: CheckedContinuation<Bool, Never>?
    private var earned = false

    init(ad: RewardedAd, continuation: CheckedContinuation<Bool, Never>) {
        self.ad = ad
        self.continuation = continuation
        super.init()
        ad.fullScreenContentDelegate = self
    }

    func present(from controller: UIViewController) {
        ad.present(from: controller) { [weak self] in self?.earned = true }
    }

    private func finish() {
        continuation?.resume(returning: earned)
        continuation = nil
    }

    nonisolated func adDidDismissFullScreenContent(_ ad: FullScreenPresentingAd) {
        Task { @MainActor in finish() }
    }

    nonisolated func ad(_ ad: FullScreenPresentingAd, didFailToPresentFullScreenContentWithError error: Error) {
        Task { @MainActor in finish() }
    }
}
