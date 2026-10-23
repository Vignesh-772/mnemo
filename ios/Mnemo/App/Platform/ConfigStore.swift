import Foundation
import Observation

/// The live app config: Remote Config over the in-app defaults, and in debug
/// builds the Debug menu's overrides over both (spec §6).
@MainActor @Observable
final class ConfigStore {
    private(set) var config = AppConfig.default

    @ObservationIgnored private let firebase: FirebaseServicing
    @ObservationIgnored private let settings: SettingsStore

    init(firebase: FirebaseServicing, settings: SettingsStore) {
        self.firebase = firebase
        self.settings = settings
        reload()
    }

    /// Re-reads Remote Config. Call after a fetch, an activation or an override.
    func reload() {
        var next = AppConfig(source: firebase.configSource)
        #if DEBUG
        let overrides = settings.debugOverrides
        if let value = overrides.minBuildIOS { next.minBuildIOS = value }
        if let value = overrides.recommendedBuildIOS { next.recommendedBuildIOS = value }
        if let value = overrides.paywallEnabled { next.paywallEnabled = value }
        if let value = overrides.adsEnabled { next.adsEnabled = value }
        if let value = overrides.adsGraceDays { next.adsGraceDays = value }
        if let value = overrides.adsFeedInterval { next.adsFeedInterval = value }
        #endif
        config = next
    }
}

/// Decides, from the config and the running build, whether to block the app
/// behind a forced update or offer a soft one (spec §4.10).
@MainActor @Observable
final class UpdateController {
    static let defaultForcedMessage = "This version of Mnemo is no longer supported. Update to keep writing."
    static let defaultSoftMessage = "A newer version of Mnemo is ready in the App Store."

    private(set) var decision: UpdateDecision = .none
    /// Set when "Update" is tapped so the alert does not reopen on top of the
    /// App Store; nothing is persisted, so it returns next launch if still due.
    private var softPromptHandledThisSession = false

    let currentBuild: Int
    let appStoreID: String

    @ObservationIgnored private let configStore: ConfigStore
    @ObservationIgnored private let settings: SettingsStore
    @ObservationIgnored private let now: () -> Date

    init(
        configStore: ConfigStore,
        settings: SettingsStore,
        currentBuild: Int = UpdateController.build(from: Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion")),
        appStoreID: String = Bundle.main.object(forInfoDictionaryKey: "MnemoAppStoreID") as? String ?? "",
        now: @escaping () -> Date = Date.init
    ) {
        self.configStore = configStore
        self.settings = settings
        self.now = now
        self.currentBuild = currentBuild
        self.appStoreID = appStoreID
        evaluate()
    }

    /// `CFBundleVersion` as a number. Anything unreadable counts as 0, which is
    /// below every minimum: an unreadable build can only err towards updating.
    nonisolated static func build(from value: Any?) -> Int {
        if let text = value as? String { return Int(text) ?? 0 }
        if let number = value as? NSNumber { return number.intValue }
        return 0
    }

    var shouldShowSoftPrompt: Bool { decision == .soft && !softPromptHandledThisSession }

    var message: String {
        let custom = configStore.config.updateMessage
        if !custom.isEmpty { return custom }
        return decision == .force ? Self.defaultForcedMessage : Self.defaultSoftMessage
    }

    var storeURL: URL { StoreLinks.update(appStoreID: appStoreID) }

    /// Re-run whenever the config changes or the app returns to the foreground.
    func evaluate() {
        let config = configStore.config
        decision = UpdatePolicy.decide(
            current: currentBuild,
            min: config.minBuildIOS,
            recommended: config.recommendedBuildIOS,
            softPromptAt: settings.updateSoftPromptAt,
            now: now()
        )
    }

    /// "Later" snoozes the soft prompt for three days.
    func snoozeSoftPrompt() {
        settings.updateSoftPromptAt = now()
        softPromptHandledThisSession = true
        evaluate()
    }

    func softPromptOpenedStore() {
        softPromptHandledThisSession = true
    }
}

/// Asks for the native review prompt, and only right after a successful save.
/// The prompt itself is Apple's `requestReview`; there is never a custom
/// "rate us" screen (App Store guideline 5.6.1).
@MainActor @Observable
final class ReviewCoordinator {
    /// Bumped whenever the native prompt should be requested; the root view
    /// observes it because `requestReview` needs a view's environment.
    private(set) var requestToken = 0

    @ObservationIgnored private let settings: SettingsStore
    @ObservationIgnored private let configStore: ConfigStore
    @ObservationIgnored private let repository: EntryRepository
    @ObservationIgnored private let firebase: FirebaseServicing
    @ObservationIgnored private let now: () -> Date

    init(
        settings: SettingsStore,
        configStore: ConfigStore,
        repository: EntryRepository,
        firebase: FirebaseServicing,
        now: @escaping () -> Date = Date.init
    ) {
        self.settings = settings
        self.configStore = configStore
        self.repository = repository
        self.firebase = firebase
        self.now = now
    }

    func entrySaved() {
        let current = now()
        let should = ReviewPolicy.shouldPrompt(
            now: current,
            entryCount: repository.entryCount,
            firstLaunchAt: settings.firstLaunchAt,
            lastPromptAt: settings.reviewLastPromptAt,
            // A crash ends the session, so the nearest signal is that the last
            // one did; someone who just hit a crash should not be asked to rate.
            crashedThisSession: firebase.didCrashDuringPreviousExecution,
            cfg: configStore.config.reviewConfig
        )
        guard should else { return }
        settings.reviewLastPromptAt = current
        requestToken += 1
    }
}
