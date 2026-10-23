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
