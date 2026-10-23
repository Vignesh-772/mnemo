import SwiftData
import XCTest
@testable import Mnemo

// MARK: Fakes

@MainActor
final class FakeDriveAccount: DriveAuthorizing {
    var email: String?
    var connectError: Error?
    private(set) var connects = 0

    init(connected: Bool = true) { email = connected ? "owner@example.com" : nil }

    func restore() async {}
    func connect() async throws {
        connects += 1
        if let connectError { throw connectError }
        email = "owner@example.com"
    }
    func disconnect() { email = nil }
    func accessToken() async throws -> String { "test-token" }
}

final class InMemoryVaultStore: BackupVaultStore {
    private var data: Data?
    func load() throws -> Data? { data }
    func save(_ data: Data) throws { self.data = data }
    func delete() throws { data = nil }
}

final class TestClock: @unchecked Sendable {
    var date = TestCalendar.date(2026, 10, 24, 12)
    func advance(days: Double = 0, minutes: Double = 0) { date.addTimeInterval(days * 86_400 + minutes * 60) }
}

/// One phone: its own diary, settings and key vault, sharing a Drive with the others.
@MainActor
struct Phone {
    let diary: DiaryFixture
    let settings: SettingsStore
    let account: FakeDriveAccount
    let vaultStore: InMemoryVaultStore
    let clock: TestClock
    let controller: BackupController
    let debugFolder: URL

    init(drive: FakeBackupStorage, connected: Bool = true, vaultStore: InMemoryVaultStore = InMemoryVaultStore(), clock: TestClock = TestClock()) throws {
        diary = try DiaryFixture(now: { clock.date })
        settings = makeSettings(now: { clock.date }).0
        account = FakeDriveAccount(connected: connected)
        self.vaultStore = vaultStore
        self.clock = clock
        debugFolder = FileManager.default.temporaryDirectory.appendingPathComponent("mnemo-debug-\(UUID().uuidString)")
        controller = BackupController(
            settings: settings, context: diary.container.mainContext, audio: diary.audio, account: account,
            keyVault: BackupVault(store: vaultStore), debugFolder: debugFolder,
            makeDriveStorage: { _ in drive }, remindersAllowed: { true }, now: { clock.date }
        )
    }

    func cleanUp() {
        diary.cleanUp()
        try? FileManager.default.removeItem(at: debugFolder)
    }
}

// MARK: Controller

@MainActor
final class BackupControllerTests: XCTestCase {
    private let password = "correct horse battery"
    private var phones: [Phone] = []

    override func tearDown() {
        phones.forEach { $0.cleanUp() }
        phones = []
    }

    private func makePhone(_ drive: FakeBackupStorage, connected: Bool = true, vaultStore: InMemoryVaultStore = InMemoryVaultStore()) throws -> Phone {
        let made = try Phone(drive: drive, connected: connected, vaultStore: vaultStore)
        phones.append(made)
        return made
    }

    /// A phone with a password, an entry and a voice note, ready to back up.
    private func preparedPhone(_ drive: FakeBackupStorage) async throws -> (Phone, clip: AudioClipInfo, entryID: String) {
        let phone = try makePhone(drive)
        try await phone.controller.setSecret(.password(password))
        let clip = try phone.diary.makeClip(durationMs: 2_500)
        var draft = EntryDraft(entryDate: "2026-10-24")
        draft.title = "Beach"
        draft.body = "Salt in the air"
        draft.audio = [clip]
        draft.source = .voice
        let entry = try phone.diary.repository.save(draft)
        return (phone, clip, entry.id)
    }

    func testSettingASecretKeepsTheBackupKeyWhenThePasswordChanges() async throws {
        let phone = try makePhone(FakeBackupStorage())
        XCTAssertFalse(phone.controller.isConfigured)
        try await phone.controller.setSecret(.password(password))
        let first = try XCTUnwrap(phone.controller.vault)
        XCTAssertEqual(first.backupKey.count, 32)

        try await phone.controller.setSecret(.password("a different password"))
        let second = try XCTUnwrap(phone.controller.vault)
        XCTAssertEqual(second.backupKey, first.backupKey, "a new password re-wraps the same key, so audio already in Drive stays readable")
        XCTAssertNotEqual(second.envelope, first.envelope)

        let again = try Phone(drive: FakeBackupStorage(), vaultStore: phone.vaultStore)
        defer { again.cleanUp() }
        XCTAssertEqual(again.controller.vault, second, "the vault is kept on the device and comes back at the next launch")
    }

    func testAShortPasswordIsRefusedAndNothingIsStored() async throws {
        let phone = try makePhone(FakeBackupStorage())
        do {
            try await phone.controller.setSecret(.password("short"))
            XCTFail("a 5-character password must be refused")
        } catch {
            XCTAssertEqual(error as? BackupError, .passwordTooShort)
        }
        XCTAssertFalse(phone.controller.isConfigured)
    }

    func testBackUpNowWritesToDriveAndRecordsWhenAndHowBig() async throws {
        let drive = FakeBackupStorage()
        let (phone, _, _) = try await preparedPhone(drive)
        await phone.controller.backUpNow()

        XCTAssertEqual(phone.controller.phase, .idle)
        let names = await drive.names()
        XCTAssertEqual(names.count, 3, "header, entries and one audio blob")
        XCTAssertEqual(phone.settings.backupLastAt, phone.clock.date)
        XCTAssertGreaterThan(phone.settings.backupLastSize ?? 0, 0)
        XCTAssertNotNil(phone.controller.vault?.lastHeaderAt, "the phone remembers which header is its own")
    }

    func testBackUpNowNeedsASecretAndAConnection() async throws {
        let unconfigured = try makePhone(FakeBackupStorage())
        await unconfigured.controller.backUpNow()
        XCTAssertEqual(unconfigured.controller.phase, .failed(BackupError.notConfigured.errorDescription!))

        let disconnected = try makePhone(FakeBackupStorage(), connected: false)
        try await disconnected.controller.setSecret(.password(password))
        await disconnected.controller.backUpNow()
        XCTAssertEqual(disconnected.controller.phase, .failed(BackupError.notSignedIn.errorDescription!))
        XCTAssertNil(disconnected.settings.backupLastAt, "nothing was backed up")
    }

    func testAnotherPhonesBackupStopsTheBackupUntilTheUserChooses() async throws {
        let drive = FakeBackupStorage()
        let (theirs, _, _) = try await preparedPhone(drive)
        await theirs.controller.backUpNow()

        let mine = try makePhone(drive)
        try await mine.controller.setSecret(.password("my own password"))
        await mine.controller.backUpNow()
        XCTAssertTrue(mine.controller.foreignBackupFound, "this phone's key did not wrap the backup in Drive")
        XCTAssertEqual(mine.controller.phase, .failed(BackupError.foreignBackup.errorDescription!))

        await mine.controller.backUpNow(replaceForeign: true)
        XCTAssertEqual(mine.controller.phase, .idle)
        XCTAssertFalse(mine.controller.foreignBackupFound)
    }

    func testRestoreMergesAdoptsTheKeyAndMarksTheAppRestored() async throws {
        let drive = FakeBackupStorage()
        let (old, _, entryID) = try await preparedPhone(drive)
        await old.controller.backUpNow()

        let fresh = try makePhone(drive)
        XCTAssertFalse(fresh.settings.restored)
        let summary = try await fresh.controller.restore(from: .drive, entering: password)

        XCTAssertEqual(summary.added, 1)
        XCTAssertEqual(try XCTUnwrap(fresh.diary.repository.entry(id: entryID)).title, "Beach")
        XCTAssertTrue(fresh.settings.restored, "restored is set, so onboarding never shows again")
        XCTAssertEqual(fresh.controller.vault?.backupKey, old.controller.vault?.backupKey, "the restore adopts the backup's key")

        await fresh.controller.backUpNow()
        XCTAssertEqual(fresh.controller.phase, .idle,
                       "the restored phone carries on backing up into the same set: no new password and no 'another phone' prompt")
    }

    func testAWrongPasswordRestoresNothingAndChangesNothing() async throws {
        let drive = FakeBackupStorage()
        let (old, _, _) = try await preparedPhone(drive)
        await old.controller.backUpNow()

        let fresh = try makePhone(drive)
        do {
            _ = try await fresh.controller.restore(from: .drive, entering: "not the password")
            XCTFail("a wrong password must not restore")
        } catch {
            XCTAssertEqual(error as? BackupError, .wrongSecret)
        }
        XCTAssertEqual(fresh.diary.repository.entryCount, 0, "no entry was written")
        XCTAssertFalse(fresh.settings.restored)
        XCTAssertFalse(fresh.controller.isConfigured, "and no key was taken over")
        XCTAssertEqual(fresh.controller.phase, .idle)
    }

    func testRestoringNeedsAGoogleConnection() async throws {
        let fresh = try makePhone(FakeBackupStorage(), connected: false)
        do {
            _ = try await fresh.controller.restore(from: .drive, entering: password)
            XCTFail("signed out")
        } catch {
            XCTAssertEqual(error as? BackupError, .notSignedIn)
        }
    }

    func testAVoiceNoteIsFetchedOnlyWhenWantedAndPlaysFromTheRestoredFile() async throws {
        let drive = FakeBackupStorage()
        let (old, clip, entryID) = try await preparedPhone(drive)
        await old.controller.backUpNow()

        let fresh = try makePhone(drive)
        _ = try await fresh.controller.restore(from: .drive, entering: password)
        let row = try XCTUnwrap(fresh.diary.repository.entry(id: entryID)?.audio.first)
        XCTAssertFalse(fresh.diary.audio.exists(fileName: row.fileName), "a restore brings the entry, not the audio")

        let before = fresh.controller.audioVersion
        try await fresh.controller.fetchAudio(for: row)
        XCTAssertEqual(try Data(contentsOf: fresh.diary.audio.url(for: row.fileName)), Data("audio".utf8),
                       "the clip decrypts to the bytes that were recorded")
        XCTAssertGreaterThan(fresh.controller.audioVersion, before, "screens showing the row are told to look again")
        _ = clip
    }

    func testTheDebugFileRoundTripRestoresTheSeededEntries() async throws {
        let (phone, _, _) = try await preparedPhone(FakeBackupStorage())
        DebugSeeder.seed(into: phone.diary.repository)
        let total = phone.diary.repository.entryCount
        XCTAssertGreaterThan(total, 30)

        try await phone.controller.debugExport()
        phone.diary.repository.deleteAll()
        XCTAssertEqual(phone.diary.repository.entryCount, 0)

        let header = try await phone.controller.peekHeader(from: .folder(phone.debugFolder))
        XCTAssertEqual(header.kdf.name, BackupHeader.KDF.passwordName)
        let summary = try await phone.controller.restore(from: .folder(phone.debugFolder), entering: password)
        XCTAssertEqual(summary.added, total)
        XCTAssertEqual(phone.diary.repository.entryCount, total, "every seeded entry is back, through the same format Drive uses")
    }

    func testABackupIsDueOnItsScheduleAndOnlyWhenSetUpAndConnected() async throws {
        let (phone, _, _) = try await preparedPhone(FakeBackupStorage())
        XCTAssertTrue(phone.controller.isDue, "never backed up, and weekly is the default")
        await phone.controller.backUpNow()
        XCTAssertFalse(phone.controller.isDue, "just done")
        phone.clock.advance(days: 6)
        XCTAssertFalse(phone.controller.isDue, "weekly: not yet")
        phone.clock.advance(days: 1.1)
        XCTAssertTrue(phone.controller.isDue)
        phone.settings.backupFrequency = .off
        XCTAssertFalse(phone.controller.isDue, "off never runs by itself")
        phone.settings.backupFrequency = .daily
        phone.account.disconnect()
        XCTAssertFalse(phone.controller.isDue, "nothing to do while signed out")
    }

    func testAFailedBackupWaitsBeforeTryingAgainInTheBackground() async throws {
        let drive = FakeBackupStorage()
        let (phone, _, _) = try await preparedPhone(drive)
        await drive.failUploads(named: BackupFiles.entries)
        await phone.controller.backUpNow()
        guard case .failed = phone.controller.phase else { return XCTFail("the upload was set to fail") }
        XCTAssertFalse(phone.controller.isDue, "after a failure it does not retry every time the app goes to the background")
        phone.clock.advance(minutes: 31)
        XCTAssertTrue(phone.controller.isDue, "but it does try again after a while")
    }
}

// MARK: Pure rules

final class BackupScheduleTests: XCTestCase {
    private let now = TestCalendar.date(2026, 10, 24, 12)

    func testDailyAndWeeklyFollowTheirInterval() {
        let yesterday = now.addingTimeInterval(-86_400)
        XCTAssertTrue(BackupSchedule.isDue(frequency: .daily, lastSuccess: yesterday, lastFailure: nil, now: now))
        XCTAssertFalse(BackupSchedule.isDue(frequency: .daily, lastSuccess: now.addingTimeInterval(-3_600), lastFailure: nil, now: now))
        XCTAssertFalse(BackupSchedule.isDue(frequency: .weekly, lastSuccess: yesterday, lastFailure: nil, now: now))
        XCTAssertTrue(BackupSchedule.isDue(frequency: .weekly, lastSuccess: now.addingTimeInterval(-7 * 86_400), lastFailure: nil, now: now))
    }

    func testNeverBackedUpIsDueUnlessOff() {
        XCTAssertTrue(BackupSchedule.isDue(frequency: .weekly, lastSuccess: nil, lastFailure: nil, now: now))
        XCTAssertFalse(BackupSchedule.isDue(frequency: .off, lastSuccess: nil, lastFailure: nil, now: now))
    }

    func testAFailureHoldsOffTheNextAttemptForThirtyMinutes() {
        let recent = now.addingTimeInterval(-29 * 60)
        let old = now.addingTimeInterval(-31 * 60)
        XCTAssertFalse(BackupSchedule.isDue(frequency: .daily, lastSuccess: nil, lastFailure: recent, now: now))
        XCTAssertTrue(BackupSchedule.isDue(frequency: .daily, lastSuccess: nil, lastFailure: old, now: now))
    }

    func testTheBackgroundTaskIsRequestedForWhenTheNextBackupFalls() {
        let last = now.addingTimeInterval(-3 * 86_400)
        XCTAssertEqual(BackupSchedule.nextRun(frequency: .weekly, lastSuccess: last, now: now), last.addingTimeInterval(7 * 86_400))
        XCTAssertEqual(BackupSchedule.nextRun(frequency: .daily, lastSuccess: last, now: now), now.addingTimeInterval(15 * 60),
                       "an overdue backup is requested for 15 minutes from now, never in the past")
        XCTAssertNil(BackupSchedule.nextRun(frequency: .off, lastSuccess: last, now: now), "off withdraws the request")
    }

    func testTheSecretSheetsRules() {
        XCTAssertNil(BackupSecretRules.passwordMessage(password: "", confirmation: ""), "quiet until there is something to say")
        XCTAssertNotNil(BackupSecretRules.passwordMessage(password: "1234567", confirmation: ""), "7 characters is too short")
        XCTAssertNil(BackupSecretRules.passwordMessage(password: "12345678", confirmation: ""))
        XCTAssertNotNil(BackupSecretRules.passwordMessage(password: "12345678", confirmation: "1234567x"), "the two must match")
        XCTAssertFalse(BackupSecretRules.passwordIsValid(password: "1234567", confirmation: "1234567"))
        XCTAssertFalse(BackupSecretRules.passwordIsValid(password: "12345678", confirmation: "12345679"))
        XCTAssertTrue(BackupSecretRules.passwordIsValid(password: "12345678", confirmation: "12345678"))
        XCTAssertTrue(BackupSecretRules.passwordIsValid(password: "நினைவு-நினைவு-2026", confirmation: "நினைவு-நினைவு-2026"),
                      "length counts characters the person sees, not bytes")
        XCTAssertFalse(BackupSecretRules.passwordIsValid(password: "நினைவு", confirmation: "நினைவு"),
                       "six Tamil letters are three characters, however many bytes they take")

        let key = Data(repeating: 0xAB, count: 32)
        XCTAssertTrue(BackupSecretRules.keyMatches(typed: BackupCrypto.displayKey(key), expected: key))
        XCTAssertFalse(BackupSecretRules.keyMatches(typed: "abcd", expected: key))
        XCTAssertNil(BackupSecretRules.keyMessage(typed: "abcd", expected: key), "no complaint while the key is still being typed")
        XCTAssertNotNil(BackupSecretRules.keyMessage(typed: String(repeating: "cd", count: 32), expected: key), "a full-length wrong key is called out")
        XCTAssertNil(BackupSecretRules.keyMessage(typed: key.hexString, expected: key))
    }

    @MainActor
    func testBackupSettingsDefaultToWeeklyWifiOnlyWithRecordings() {
        let (settings, defaults) = makeSettings()
        XCTAssertEqual(settings.backupFrequency, .weekly)
        XCTAssertTrue(settings.backupWifiOnly)
        XCTAssertTrue(settings.backupIncludeAudio)
        XCTAssertNil(settings.backupLastAt)

        settings.backupFrequency = .daily
        settings.backupWifiOnly = false
        settings.backupLastSize = 1_234
        let reopened = SettingsStore(defaults: defaults)
        XCTAssertEqual(reopened.backupFrequency, .daily, "the choices are remembered")
        XCTAssertFalse(reopened.backupWifiOnly)
        XCTAssertEqual(reopened.backupLastSize, 1_234)
    }
}

// MARK: Configuration

final class BackupConfigTests: XCTestCase {
    private var info: [String: Any] { Bundle.main.infoDictionary ?? [:] }

    func testGoogleSignInIsConfiguredFromTheFirebaseOAuthClient() throws {
        let url = try XCTUnwrap(Bundle.main.url(forResource: "GoogleService-Info", withExtension: "plist"), "GoogleService-Info.plist is bundled")
        let plist = try XCTUnwrap(NSDictionary(contentsOf: url) as? [String: Any])
        let clientID = try XCTUnwrap(plist["CLIENT_ID"] as? String, "the Drive OAuth client is in the Firebase config")
        let reversed = try XCTUnwrap(plist["REVERSED_CLIENT_ID"] as? String)

        XCTAssertEqual(info["GIDClientID"] as? String, clientID, "Info.plist GIDClientID matches the Firebase iOS OAuth client")
        let schemes = (info["CFBundleURLTypes"] as? [[String: Any]] ?? []).flatMap { $0["CFBundleURLSchemes"] as? [String] ?? [] }
        XCTAssertTrue(schemes.contains(reversed), "the reversed client id is a URL scheme, so Google can return to the app")
    }

    func testTheBackgroundBackupTaskIsDeclared() {
        let identifiers = info["BGTaskSchedulerPermittedIdentifiers"] as? [String] ?? []
        XCTAssertTrue(identifiers.contains(BackupScheduler.identifier), "iOS only runs task identifiers listed in Info.plist")
        XCTAssertTrue((info["UIBackgroundModes"] as? [String] ?? []).contains("processing"), "a BGProcessingTask needs the processing mode")
    }

    func testExportComplianceStillHoldsWithOnlyAppleCrypto() {
        XCTAssertEqual(info["ITSAppUsesNonExemptEncryption"] as? Bool, false)
    }

    func testTheKeychainVaultRoundTripsAndDeletes() throws {
        let store = KeychainBackupVaultStore(service: "in.vickyapp.mnemo.tests.\(UUID().uuidString)", account: "vault")
        defer { try? store.delete() }
        do {
            let empty = try store.load()
            try store.save(Data("one".utf8))
            try store.save(Data("two".utf8))
            let saved = try store.load()
            try store.delete()
            let gone = try store.load()
            XCTAssertNil(empty)
            XCTAssertEqual(saved, Data("two".utf8), "saving again replaces the item")
            XCTAssertNil(gone)
        } catch BackupVaultError.keychain(let status) where status == errSecMissingEntitlement {
            throw XCTSkip("This test host is an unsigned simulator build, which has no Keychain access; a signed build does.")
        }
    }

    func testTheSimulatorFallbackKeepsTheVaultInAFileWhenTheKeychainIsUnavailable() throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("mnemo-vault-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: folder) }
        let store = FileFallbackVaultStore(
            primary: UnavailableVaultStore(), file: folder.appendingPathComponent("vault"), fallsBackOn: errSecMissingEntitlement
        )
        XCTAssertNil(try store.load())
        try store.save(Data("kept".utf8))
        XCTAssertEqual(try store.load(), Data("kept".utf8), "the Keychain refuses, so the file holds it")
        try store.delete()
        XCTAssertNil(try store.load())
    }
}

private struct UnavailableVaultStore: BackupVaultStore {
    func load() throws -> Data? { throw BackupVaultError.keychain(errSecMissingEntitlement) }
    func save(_ data: Data) throws { throw BackupVaultError.keychain(errSecMissingEntitlement) }
    func delete() throws { throw BackupVaultError.keychain(errSecMissingEntitlement) }
}
