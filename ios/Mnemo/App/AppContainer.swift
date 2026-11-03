import Foundation
import Observation
import SwiftData
import SwiftUI
import UIKit

/// What the editor was asked to do. `Identifiable` so it can drive `fullScreenCover(item:)`.
struct EditorRequest: Identifiable, Equatable {
    enum Kind: Equatable {
        /// `entryDate` pre-selects the day, as when writing from the calendar.
        case new(startWithVoice: Bool, entryDate: String?)
        case edit(entryID: String)
    }

    let id = UUID()
    let kind: Kind
}

/// Which Pro prompt to show. Pro-locked controls open the paywall when
/// `paywall_enabled` is on, the Pro day sheet when a Pro day can be earned, and a small
/// "coming soon" sheet otherwise.
struct ProPrompt: Identifiable, Equatable {
    let id = UUID()
}

/// Short-lived, app-wide UI state that more than one screen drives.
@MainActor @Observable
final class SessionState {
    var editorRequest: EditorRequest?
    var proPrompt: ProPrompt?
    /// Debug menu "Reset onboarding" shows it again at once; after a relaunch the
    /// usual rule applies (§5: only for a diary with no entries).
    var forceOnboarding = false

    func write(startWithVoice: Bool = false, entryDate: String? = nil) {
        editorRequest = EditorRequest(kind: .new(startWithVoice: startWithVoice, entryDate: entryDate))
    }
    func edit(entryID: String) { editorRequest = EditorRequest(kind: .edit(entryID: entryID)) }
    func showProPrompt() { proPrompt = ProPrompt() }
}

/// Manual dependency injection: everything the app needs, built once. It is
/// `@Observable` only so it can travel in the SwiftUI environment; its services
/// are constants, and the observable ones (settings, config, lock...) are tracked
/// on their own as views read them.
@MainActor @Observable
final class AppContainer {
    let settings: SettingsStore
    let catalog: ThemeCatalog
    let entitlements: EntitlementStore
    let wallpapers: WallpaperStore
    let themes: ThemeStore
    let ads: AdsService
    let firebase: FirebaseServicing
    let config: ConfigStore
    let modelContainer: ModelContainer
    let audioStore: AudioStore
    let repository: EntryRepository
    let reminders: ReminderService
    let backup: BackupController
    let lock: AppLockController
    let updates: UpdateController
    let review: ReviewCoordinator
    let location = LocationService()
    let session = SessionState()

    /// Whether any Pro surface shows at all (`ProGate.showsPro`).
    var showsPro: Bool {
        ProGate.showsPro(
            paywallEnabled: config.config.paywallEnabled,
            entitlements: entitlements.entitlements,
            proDayOffered: ads.isProDayOffered
        )
    }

    /// Shows the rewarded ad and, if it was watched to the end, starts a Pro day
    /// (spec-pro-backup M5.4). Started from a theme, that theme is tried for the same
    /// day, which also lets an exclusive one be seen; the selection is left alone, so
    /// the app goes back to it when the day ends.
    func earnProDay(trying theme: Theme? = nil) async -> RewardOutcome {
        let outcome = await ads.showRewarded()
        guard outcome == .earned else { return outcome }
        let end = entitlements.startProDay()
        if let theme { themes.startTrial(for: theme, until: end) }
        return outcome
    }

    @ObservationIgnored private var cover: PrivacyCover?
    @ObservationIgnored private var observers: [NSObjectProtocol] = []

    init(
        modelContainer: ModelContainer,
        audioDirectory: URL,
        wallpaperDirectory: URL,
        backupDebugDirectory: URL,
        settings: SettingsStore,
        firebase: FirebaseServicing,
        scheduler: NotificationScheduling,
        authenticator: Authenticating
    ) {
        self.modelContainer = modelContainer
        self.settings = settings
        self.firebase = firebase
        let catalog = ThemeCatalog.loadBundled()
        self.catalog = catalog
        let entitlements = EntitlementStore(
            catalog: catalog,
            proDayUntil: settings.proTrialUntil,
            saveProDay: { settings.proTrialUntil = $0 }
        )
        self.entitlements = entitlements
        let wallpapers = WallpaperStore(directory: wallpaperDirectory)
        self.wallpapers = wallpapers
        let themes = ThemeStore(settings: settings, entitlements: entitlements, wallpapers: wallpapers, catalog: catalog)
        self.themes = themes
        config = ConfigStore(firebase: firebase, settings: settings)
        ads = AdsService(settings: settings, configStore: config, entitlements: entitlements)
        audioStore = AudioStore(directory: audioDirectory)
        repository = EntryRepository(context: modelContainer.mainContext, audio: audioStore)
        let reminders = ReminderService(
            scheduler: scheduler, settings: settings, configStore: config, repository: repository,
            soundID: { themes.effectiveSoundID }
        )
        self.reminders = reminders
        let account = DriveAccount()
        backup = BackupController(
            settings: settings, context: modelContainer.mainContext, audio: audioStore, account: account,
            keyVault: BackupVault(store: BackupVaultStores.live(fallbackFile: backupDebugDirectory.deletingLastPathComponent().appendingPathComponent("backup-vault.debug"))),
            debugFolder: backupDebugDirectory,
            makeDriveStorage: { wifiOnly in DriveClient(wifiOnly: wifiOnly) { try await account.accessToken() } },
            // A restored "reminders on" is honoured only if this phone lets Mnemo notify.
            remindersAllowed: { [.authorized, .provisional, .ephemeral].contains(await reminders.authorizationStatus()) }
        )
        lock = AppLockController(settings: settings, authenticator: authenticator)
        updates = UpdateController(configStore: config, settings: settings)
        review = ReviewCoordinator(settings: settings, configStore: config, repository: repository, firebase: firebase)
    }

    /// The real app: on-disk store in Application Support, real Firebase if the
    /// plist is bundled, real notifications and device authentication.
    static func live() throws -> AppContainer {
        let storage = try StorageLocations.applicationSupport()
        try storage.prepare()
        let model = try Persistence.makeContainer(storeURL: storage.storeURL)
        storage.protectStoreFiles()
        return AppContainer(
            modelContainer: model,
            audioDirectory: storage.audioDirectory,
            wallpaperDirectory: storage.wallpaperDirectory,
            backupDebugDirectory: storage.root.appendingPathComponent("debug-backup", isDirectory: true),
            settings: SettingsStore(),
            firebase: FirebaseServices.make(),
            scheduler: SystemNotificationScheduler(),
            authenticator: DeviceAuthenticator()
        )
    }

    /// Starts everything that runs for the life of the app.
    func start() {
        DiaryExport.removeStaleFiles()
        // Before StoreKit is first asked, so a Debug build can run the local configuration.
        StoreKitTesting.startIfRequested()
        entitlements.start()
        // Crashlytics collection follows the setting from the first moment.
        firebase.setCrashReportsEnabled(settings.crashReportsEnabled)

        repository.onDiaryChanged = { [weak self] in self?.reminders.replan() }
        backup.onRestored = { [weak self] in self?.reminders.replan() }
        backup.start()
        installPrivacyCover()
        observeLifecycle()

        firebase.startListeningForConfigUpdates { [weak self] in
            Task { @MainActor in self?.configChanged() }
        }
        refreshConfig()
        reminders.replan()
    }

    private func configChanged() {
        config.reload()
        updates.evaluate()
        reminders.replan()
    }

    private func refreshConfig() {
        Task {
            await firebase.fetchAndActivate()
            configChanged()
        }
    }

    // MARK: Cover and lifecycle

    private func installPrivacyCover() {
        let cover = PrivacyCover { [unowned self] in
            AnyView(
                LockCoverContent().environment(self)
            )
        }
        self.cover = cover
        lock.onCoverNeededChange = { [weak cover] needed in cover?.setVisible(needed) }
    }

    private func observeLifecycle() {
        let center = NotificationCenter.default
        func observe(_ name: Notification.Name, _ handler: @escaping @MainActor (AppContainer) -> Void) {
            observers.append(center.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                // Delivered on the main queue, which is the main actor's executor.
                MainActor.assumeIsolated { if let self { handler(self) } }
            })
        }
        observe(UIApplication.willResignActiveNotification) { $0.lock.willResignActive() }
        observe(UIApplication.didEnterBackgroundNotification) { container in
            container.lock.didEnterBackground()
            container.backup.attemptWhenBackgrounded()
        }
        observe(UIApplication.didBecomeActiveNotification) { container in
            container.lock.didBecomeActive()
            if !container.backup.isConnected { Task { await container.backup.account.restore() } }
            container.themes.refreshClock()
            container.entitlements.refreshClock()
            Task { await container.entitlements.refresh() }
            container.reminders.replan()
            container.updates.evaluate()
            container.refreshConfig()
        }
    }
}
