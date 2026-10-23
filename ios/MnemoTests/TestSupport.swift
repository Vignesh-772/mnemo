import CryptoKit
import Foundation
import SwiftData
import UserNotifications
import XCTest
@testable import Mnemo

/// A fixed calendar with no daylight saving, so day maths in tests is exact.
enum TestCalendar {
    static let india: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Asia/Kolkata")!
        return calendar
    }()

    static let newYork: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "America/New_York")!
        return calendar
    }()

    static func date(_ year: Int, _ month: Int, _ day: Int, _ hour: Int = 0, _ minute: Int = 0, in calendar: Calendar = india) -> Date {
        calendar.date(from: DateComponents(year: year, month: month, day: day, hour: hour, minute: minute))!
    }
}

/// A config source backed by a dictionary.
struct DictionaryConfigSource: ConfigSource {
    var values: [String: Any] = [:]

    func number(forKey key: String) -> Double? { (values[key] as? NSNumber)?.doubleValue }
    func string(forKey key: String) -> String? { values[key] as? String }
    func bool(forKey key: String) -> Bool? { values[key] as? Bool }
}

/// A key-encryption-key store that lives in memory, instead of the Keychain.
final class FakeKEKStore: KeyEncryptionKeyStore {
    private(set) var key: SymmetricKey?
    private(set) var createCount = 0

    func loadOrCreateKey() throws -> SymmetricKey {
        if let key { return key }
        createCount += 1
        let created = SymmetricKey(size: .bits256)
        key = created
        return created
    }
}

final class FakeAuthenticator: Authenticating {
    var available = true
    var succeeds = true
    private(set) var attempts = 0

    func canAuthenticate() -> Bool { available }

    func authenticate(reason: String) async -> Bool {
        attempts += 1
        return succeeds
    }
}

/// Records what the reminder logic asks the notification center to do.
final class FakeScheduler: NotificationScheduling {
    var status: UNAuthorizationStatus = .authorized
    private(set) var held: [String: PlannedNotification] = [:]
    private(set) var soundFiles: [String: String] = [:]
    private(set) var removedIdentifiers: [String] = []
    /// Notifications that something else (not Mnemo's planner) scheduled.
    var foreign: [String] = []

    func requestAuthorization() async -> Bool { status == .authorized }
    func authorizationStatus() async -> UNAuthorizationStatus { status }

    func pending() async -> [PendingNotificationSummary] {
        held.values.map { PendingNotificationSummary(id: $0.id, fireDate: $0.fireDate) }
            + foreign.map { PendingNotificationSummary(id: $0, fireDate: nil) }
    }

    func remove(identifiers: [String]) {
        removedIdentifiers.append(contentsOf: identifiers)
        for id in identifiers { held[id] = nil }
        foreign.removeAll { identifiers.contains($0) }
    }

    func add(_ notification: PlannedNotification, calendar: Calendar, soundFile: String) async {
        held[notification.id] = notification
        soundFiles[notification.id] = soundFile
    }

    func hold(_ notification: PlannedNotification) { held[notification.id] = notification }
}

/// Everything a repository test needs: an in-memory store and a temp audio folder.
@MainActor
struct DiaryFixture {
    let container: ModelContainer
    let audio: AudioStore
    let repository: EntryRepository
    let directory: URL

    init(now: @escaping () -> Date = { TestCalendar.date(2026, 10, 24, 12) }) throws {
        container = try Persistence.makeContainer(storeURL: nil)
        directory = FileManager.default.temporaryDirectory.appendingPathComponent("mnemo-tests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        audio = AudioStore(directory: directory)
        repository = EntryRepository(context: container.mainContext, audio: audio, now: now)
    }

    func cleanUp() { try? FileManager.default.removeItem(at: directory) }

    /// Writes a small file into `audio/` and returns its clip description.
    func makeClip(durationMs: Int = 3_000) throws -> AudioClipInfo {
        let name = "\(UUIDv7.generate()).m4a"
        try Data("audio".utf8).write(to: audio.url(for: name))
        return AudioClipInfo(id: UUIDv7.generate(), fileName: name, durationMs: durationMs, createdAt: 0)
    }
}

/// A `SettingsStore` on a throwaway `UserDefaults` suite.
@MainActor
func makeSettings(now: @escaping () -> Date = { TestCalendar.date(2026, 10, 24, 12) }) -> (SettingsStore, UserDefaults) {
    let suite = "mnemo-tests-\(UUID().uuidString)"
    let defaults = UserDefaults(suiteName: suite)!
    defaults.removePersistentDomain(forName: suite)
    return (SettingsStore(defaults: defaults, now: now), defaults)
}

/// A Drive stand-in that, like Drive, allows several files with one name, so the engine's
/// "add the new blob, then the header, then remove the old blob" order is really exercised.
actor FakeBackupStorage: BackupStorage {
    struct Stored {
        var id: String
        var name: String
        var data: Data
        var modified: Date
    }

    private(set) var files: [Stored] = []
    private(set) var uploads: [String] = []
    private(set) var deletions: [String] = []
    private var clock = Date(timeIntervalSince1970: 1_800_000_000)
    private var counter = 0
    private var failingName: String?

    func list() async throws -> [RemoteFile] {
        files.map {
            RemoteFile(id: $0.id, name: $0.name, size: $0.data.count, sha256: BackupCrypto.sha256Hex($0.data), modifiedAt: $0.modified)
        }
    }

    func download(_ file: RemoteFile) async throws -> Data {
        guard let stored = files.first(where: { $0.id == file.id }) else { throw BackupError.noBackup }
        return stored.data
    }

    func upload(name: String, data: Data, replacing existing: RemoteFile?) async throws -> RemoteFile {
        if name == failingName { throw BackupError.network }
        uploads.append(name)
        clock.addTimeInterval(1)
        if let existing, let index = files.firstIndex(where: { $0.id == existing.id }) {
            files[index].data = data
            files[index].modified = clock
            return RemoteFile(id: existing.id, name: name, size: data.count, sha256: BackupCrypto.sha256Hex(data), modifiedAt: clock)
        }
        counter += 1
        let stored = Stored(id: "file-\(counter)", name: name, data: data, modified: clock)
        files.append(stored)
        return RemoteFile(id: stored.id, name: name, size: data.count, sha256: BackupCrypto.sha256Hex(data), modifiedAt: clock)
    }

    func delete(_ file: RemoteFile) async throws {
        deletions.append(file.name)
        files.removeAll { $0.id == file.id }
    }

    // MARK: For tests

    func names() -> [String] { files.map(\.name).sorted() }
    func count(named name: String) -> Int { files.filter { $0.name == name }.count }
    func data(named name: String) -> Data? { files.last(where: { $0.name == name })?.data }
    func uploadCount(named name: String) -> Int { uploads.filter { $0 == name }.count }
    func failUploads(named name: String?) { failingName = name }

    /// Puts a file in place as if another install or an older app had written it.
    func plant(name: String, data: Data) {
        counter += 1
        clock.addTimeInterval(1)
        files.append(Stored(id: "file-\(counter)", name: name, data: data, modified: clock))
    }

    func damage(named name: String) {
        guard let index = files.lastIndex(where: { $0.name == name }), !files[index].data.isEmpty else { return }
        files[index].data[files[index].data.startIndex] ^= 0xFF
    }
}
