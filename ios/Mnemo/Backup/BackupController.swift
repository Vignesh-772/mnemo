import Foundation
import Observation
import SwiftData
import UIKit
import UserNotifications

/// Where a restore reads from: the user's Drive, or (debug builds) a folder on this phone.
enum RestoreSource: Equatable {
    case drive
    case folder(URL)
}

/// Runs the backup and restore of spec-pro-backup M6 for the app: it owns the key vault, takes
/// the snapshot of the diary, hands it to the engine, and keeps the result in settings. All the
/// rules live in `BackupEngine`, `BackupMapper` and `BackupSchedule`; this is the glue, and the
/// one place that decides what the screens show.
@MainActor @Observable
final class BackupController {
    enum Phase: Equatable {
        case idle
        /// A short, content-free description of what is happening.
        case working(String)
        /// The reason the last attempt failed, ready to show.
        case failed(String)
    }

    private(set) var phase: Phase = .idle
    private(set) var vault: BackupVaultContents?
    /// True after a backup stopped because another phone's backup is in this Google account.
    private(set) var foreignBackupFound = false
    /// Bumped whenever an audio file arrives, so a "download recording" row can refresh.
    private(set) var audioVersion = 0

    let account: DriveAuthorizing

    @ObservationIgnored private let settings: SettingsStore
    @ObservationIgnored private let context: ModelContext
    @ObservationIgnored private let audio: AudioStore
    @ObservationIgnored private let keyVault: BackupVault
    @ObservationIgnored private let makeDriveStorage: @MainActor (_ wifiOnly: Bool) -> BackupStorage
    @ObservationIgnored private let remindersAllowed: @MainActor () async -> Bool
    @ObservationIgnored private let now: () -> Date
    @ObservationIgnored private var running: Task<Void, Never>?

    /// What a debug build's "Export backup to file" writes to and "Import from file" reads.
    let debugFolder: URL

    /// Called after a restore changed the diary, so reminders can be planned again.
    @ObservationIgnored var onRestored: (() -> Void)?

    init(
        settings: SettingsStore,
        context: ModelContext,
        audio: AudioStore,
        account: DriveAuthorizing,
        keyVault: BackupVault,
        debugFolder: URL,
        makeDriveStorage: @escaping @MainActor (_ wifiOnly: Bool) -> BackupStorage,
        remindersAllowed: @escaping @MainActor () async -> Bool,
        now: @escaping () -> Date = Date.init
    ) {
        self.settings = settings
        self.context = context
        self.audio = audio
        self.account = account
        self.keyVault = keyVault
        self.debugFolder = debugFolder
        self.makeDriveStorage = makeDriveStorage
        self.remindersAllowed = remindersAllowed
        self.now = now
        vault = keyVault.load()
    }

    var isConfigured: Bool { vault != nil }
    var isConnected: Bool { account.isConnected }
    var isBusy: Bool { if case .working = phase { true } else { false } }

    /// The key is wrapped by a written-down key, not a password.
    var usesRawKey: Bool { vault?.envelope.kdf.name == BackupHeader.KDF.rawName }

    var isDue: Bool {
        isConfigured && isConnected && BackupSchedule.isDue(
            frequency: settings.backupFrequency, lastSuccess: settings.backupLastAt,
            lastFailure: settings.backupLastFailureAt, now: now()
        )
    }

    // MARK: Life of the app

    func start() {
        BackupScheduler.controller = self
        Task { await account.restore() }
        scheduleBackgroundTask()
    }

    /// Asks iOS for the next background run, or withdraws the request when backups are off.
    func scheduleBackgroundTask() {
        guard isConfigured else { BackupScheduler.schedule(at: nil); return }
        BackupScheduler.schedule(at: BackupSchedule.nextRun(
            frequency: settings.backupFrequency, lastSuccess: settings.backupLastAt, now: now()
        ))
    }

    /// The `BGProcessingTask`'s work. Nothing due counts as success.
    func runScheduledBackup() async -> Bool {
        guard isDue else { return true }
        await backUpNow()
        return phase == .idle
    }

    /// Whenever the app goes to the background with a backup due, try now, for as long as iOS
    /// lets the app run. An interrupted backup is safe: the header is written last.
    func attemptWhenBackgrounded() {
        guard isDue, !isBusy else { return }
        let assertion = BackgroundAssertion()
        assertion.begin(name: "mnemo-backup") { [weak self] in self?.running?.cancel() }
        running = Task { [weak self] in
            await self?.backUpNow()
            assertion.end()
        }
    }

    // MARK: Setting a password or key

    /// Wraps the backup key under what the person chose. The key is created the first time and
    /// kept after that, so a new password re-wraps it and the audio already in Drive stays good.
    func setSecret(_ secret: BackupSecret) async throws {
        let backupKey = try vault?.backupKey ?? BackupCrypto.randomData(BackupCrypto.keyLength)
        // 600,000 PBKDF2 rounds take a moment, so not on the main actor.
        let envelope = try await Task.detached { try BackupKeys.makeEnvelope(backupKey: backupKey, secret: secret) }.value
        try store(BackupVaultContents(backupKey: backupKey, envelope: envelope, lastHeaderAt: vault?.lastHeaderAt))
        scheduleBackgroundTask()
    }

    private func store(_ contents: BackupVaultContents) throws {
        try keyVault.save(contents)
        vault = contents
    }

    // MARK: Backing up

    func backUpNow(replaceForeign: Bool = false) async {
        guard !isBusy else { return }
        guard isConfigured else { return fail(BackupError.notConfigured) }
        guard isConnected else { return fail(BackupError.notSignedIn) }
        phase = .working("Backing up…")
        do {
            try await runBackup(to: makeDriveStorage(settings.backupWifiOnly), replaceForeign: replaceForeign)
            foreignBackupFound = false
            settings.backupLastFailureAt = nil
            phase = .idle
            scheduleBackgroundTask()
        } catch is CancellationError {
            phase = .idle
        } catch {
            fail(error)
        }
    }

    /// The debug "Export backup to file": the same pipeline, into a folder.
    func debugExport() async throws {
        guard !isBusy else { return }
        phase = .working("Exporting…")
        defer { phase = .idle }
        try await runBackup(to: FolderBackupStorage(directory: debugFolder), replaceForeign: true)
    }

    private func runBackup(to storage: BackupStorage, replaceForeign: Bool) async throws {
        guard let vault else { throw BackupError.notConfigured }
        let snapshot = try BackupMapper.snapshot(from: context, settings: settings, audio: audio)
        let options = BackupOptions(includeAudio: settings.backupIncludeAudio, replaceForeign: replaceForeign)
        let outcome = try await BackupEngine(storage: storage).backUp(snapshot: snapshot, vault: vault, options: options)
        var updated = vault
        updated.lastHeaderAt = outcome.headerCreatedAt
        try store(updated)
        settings.backupLastAt = now()
        settings.backupLastSize = outcome.totalBytes
    }

    // MARK: Restoring

    /// Reads the header, so the screen can ask for a password or a key.
    func peekHeader(from source: RestoreSource) async throws -> BackupHeader {
        try await BackupEngine(storage: storage(for: source)).peekHeader()
    }

    /// Opens the backup with what was typed, merges it into the diary, and only then takes over
    /// its key. A wrong password fails before anything is written.
    func restore(from source: RestoreSource, entering text: String) async throws -> MergeSummary {
        guard !isBusy else { throw BackupError.cancelled }
        if source == .drive, !isConnected { throw BackupError.notSignedIn }
        phase = .working("Restoring…")
        defer { phase = .idle }

        let restored = try await BackupEngine(storage: storage(for: source)).restore(entering: text)
        let summary = try BackupMapper.merge(restored.document, into: context, audio: audio)
        if let backed = restored.document.settings {
            BackupMapper.apply(backed, to: settings, allowReminders: await remindersAllowed())
        }
        // This phone now backs up into the same set, with the same password, with no further setup.
        try store(BackupVaultContents(
            backupKey: restored.backupKey,
            envelope: BackupEnvelope(kdf: restored.header.kdf, wrappedKey: restored.header.wrappedKey),
            lastHeaderAt: restored.header.createdAt
        ))
        settings.restored = true
        foreignBackupFound = false
        onRestored?()
        scheduleBackgroundTask()
        return summary
    }

    /// One voice note, fetched when it is first wanted rather than all at once after a restore.
    func fetchAudio(for clip: AudioClip) async throws {
        guard let vault else { throw BackupError.notConfigured }
        guard isConnected else { throw BackupError.notSignedIn }
        let storage = makeDriveStorage(settings.backupWifiOnly)
        let data = try await BackupEngine(storage: storage).fetchAudio(clipID: clip.id, backupKey: vault.backupKey)
        try audio.write(data, fileName: clip.fileName)
        audioVersion += 1
    }

    // MARK: Account

    func connect() async throws {
        try await account.connect()
    }

    func disconnect() {
        account.disconnect()
        foreignBackupFound = false
        if case .failed = phase { phase = .idle }
    }

    func dismissFailure() {
        if case .failed = phase { phase = .idle }
    }

    // MARK: Pieces

    private func storage(for source: RestoreSource) -> BackupStorage {
        switch source {
        case .drive: makeDriveStorage(settings.backupWifiOnly)
        case .folder(let url): FolderBackupStorage(directory: url)
        }
    }

    private func fail(_ error: Error) {
        if let backup = error as? BackupError {
            if backup == .foreignBackup { foreignBackupFound = true }
            phase = .failed(backup.errorDescription ?? "The backup didn't finish.")
        } else {
            phase = .failed("The backup didn't finish.")
        }
        settings.backupLastFailureAt = now()
    }
}

/// A `UIApplication` background-task assertion: a little extra time to finish a backup after
/// the app has left the screen.
@MainActor
private final class BackgroundAssertion {
    private var identifier = UIBackgroundTaskIdentifier.invalid

    func begin(name: String, onExpiry: @escaping @MainActor () -> Void) {
        identifier = UIApplication.shared.beginBackgroundTask(withName: name) { [weak self] in
            MainActor.assumeIsolated {
                onExpiry()
                self?.end()
            }
        }
    }

    func end() {
        guard identifier != .invalid else { return }
        UIApplication.shared.endBackgroundTask(identifier)
        identifier = .invalid
    }
}
