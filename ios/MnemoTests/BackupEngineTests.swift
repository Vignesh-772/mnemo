import CryptoKit
import XCTest
@testable import Mnemo

/// The backup and restore pipelines against a Drive stand-in. The crypto itself is pinned by the
/// conformance vectors in `BackupCryptoTests`; these tests are about what is written where, in
/// what order, and what survives when something goes wrong.
final class BackupEngineTests: XCTestCase {
    private let password = "correct horse battery"
    private var tempFiles: [URL] = []

    override func tearDown() {
        tempFiles.forEach { try? FileManager.default.removeItem(at: $0) }
        tempFiles = []
    }

    // MARK: Helpers

    private func makeVault(password: String? = nil, lastHeaderAt: Int64? = nil) throws -> BackupVaultContents {
        let key = try BackupCrypto.randomData(32)
        let envelope = try BackupKeys.makeEnvelope(backupKey: key, secret: .password(password ?? self.password), iterations: 1000)
        return BackupVaultContents(backupKey: key, envelope: envelope, lastHeaderAt: lastHeaderAt)
    }

    private func entry(_ id: String, updatedAt: Int64 = 1_000, title: String? = "A title", clips: [String] = []) -> BackupEntry {
        BackupEntry(
            id: id, createdAt: 500, updatedAt: updatedAt, entryDate: "2026-10-24", title: title, body: "Body of \(id)",
            mood: 4, tags: ["sea"], location: nil,
            audio: clips.map { BackupEntry.Clip(id: $0, fileName: "\($0).m4a", durationMs: 1_000, createdAt: 600) },
            source: "typed", starred: false
        )
    }

    private func document(_ entries: [BackupEntry]) -> BackupDocument {
        BackupDocument(
            entries: entries,
            settings: BackupSettings(themeID: "ink", fontID: "system", appearance: "dark", reminderEnabled: true,
                                     reminderTime: "20:30", onThisDayEnabled: false)
        )
    }

    private func audioFile(_ text: String) throws -> URL {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("clip-\(UUID().uuidString).m4a")
        try Data(text.utf8).write(to: url)
        tempFiles.append(url)
        return url
    }

    private func engine(_ storage: BackupStorage, at date: Date = Date(timeIntervalSince1970: 1_800_000_000)) -> BackupEngine {
        BackupEngine(storage: storage, appVersion: "1.0.0", now: { date })
    }

    // MARK: Round trip

    func testBackupThenRestoreReturnsTheSameDiaryAndTheSameKey() async throws {
        let storage = FakeBackupStorage()
        let vault = try makeVault()
        let doc = document([entry("e1", clips: ["clip-1"]), entry("e2", title: nil)])
        let clip = try audioFile("voice note one")
        let snapshot = BackupSnapshot(document: doc, audioFiles: ["clip-1": clip])

        let outcome = try await engine(storage).backUp(snapshot: snapshot, vault: vault, options: BackupOptions(includeAudio: true))

        let names = await storage.names()
        XCTAssertEqual(names, ["audio-clip-1.bin", "mnemo-backup.json", "mnemo-entries.bin"],
                       "a backup is a header, one entries blob and one blob per audio clip, with the spec's names")
        XCTAssertEqual(outcome.uploadedClips, 1)

        let header = try await engine(storage).peekHeader()
        XCTAssertEqual(header.kdf.name, BackupHeader.KDF.passwordName, "the screen can tell it must ask for a password")
        XCTAssertEqual(header.app, "ios")
        XCTAssertEqual(header.audio.map(\.id), ["clip-1"])

        let restored = try await engine(storage).restore(entering: password)
        XCTAssertEqual(restored.document, doc, "every entry and setting comes back exactly")
        XCTAssertEqual(restored.backupKey, vault.backupKey, "the restore recovers the backup key, so backups can continue")

        let audio = try await engine(storage).fetchAudio(clipID: "clip-1", backupKey: restored.backupKey)
        XCTAssertEqual(audio, Data("voice note one".utf8), "audio is fetched later, one clip at a time")
    }

    func testStoredBlobsAreEncryptedAndTheHeaderHoldsNoSecrets() async throws {
        let storage = FakeBackupStorage()
        let vault = try makeVault()
        let secretText = "my very private diary sentence"
        let secretAudio = "private audio bytes"
        var e = entry("e1", clips: ["clip-1"])
        e.body = secretText
        let snapshot = BackupSnapshot(document: document([e]), audioFiles: ["clip-1": try audioFile(secretAudio)])
        _ = try await engine(storage).backUp(snapshot: snapshot, vault: vault, options: BackupOptions(includeAudio: true))

        for name in await storage.names() where name != BackupFiles.header {
            let stored = await storage.data(named: name)
            let blob = try XCTUnwrap(stored)
            XCTAssertNil(blob.range(of: Data(secretText.utf8)), "\(name) must not hold the diary text in the clear")
            XCTAssertNil(blob.range(of: Data(secretAudio.utf8)), "\(name) must not hold audio in the clear")
        }
        let headerData = await storage.data(named: BackupFiles.header)
        let headerText = String(decoding: try XCTUnwrap(headerData), as: UTF8.self)
        XCTAssertFalse(headerText.contains(secretText), "the header is plaintext, so it holds no content")
        XCTAssertFalse(headerText.contains(vault.backupKey.hexString), "and never the backup key")
        XCTAssertFalse(headerText.contains(vault.backupKey.base64EncodedString()), "in any encoding")
    }

    // MARK: Audio

    func testAnAudioClipIsUploadedOnceAndSkippedWhenAlreadyThere() async throws {
        let storage = FakeBackupStorage()
        var vault = try makeVault()
        let snapshot = BackupSnapshot(document: document([entry("e1", clips: ["clip-1"])]), audioFiles: ["clip-1": try audioFile("once")])

        let first = try await engine(storage).backUp(snapshot: snapshot, vault: vault, options: BackupOptions(includeAudio: true))
        vault.lastHeaderAt = first.headerCreatedAt
        let second = try await engine(storage, at: Date(timeIntervalSince1970: 1_800_086_400))
            .backUp(snapshot: snapshot, vault: vault, options: BackupOptions(includeAudio: true))

        XCTAssertEqual(first.uploadedClips, 1)
        XCTAssertEqual(second.uploadedClips, 0, "the second backup finds the clip in Drive and leaves it alone")
        let audioUploads = await storage.uploadCount(named: "audio-clip-1.bin")
        XCTAssertEqual(audioUploads, 1, "the clip crossed the network exactly once")
        let header = try await engine(storage).peekHeader()
        XCTAssertEqual(header.audio.map(\.id), ["clip-1"], "the header still lists the clip it did not upload this time")
        let restored = try await engine(storage).restore(entering: password)
        let audio = try await engine(storage).fetchAudio(clipID: "clip-1", backupKey: restored.backupKey)
        XCTAssertEqual(audio, Data("once".utf8), "and it still decrypts with the nonce from the header")
    }

    func testAudioWhoseClipIsGoneIsDeletedFromDrive() async throws {
        let storage = FakeBackupStorage()
        var vault = try makeVault()
        let withClip = BackupSnapshot(document: document([entry("e1", clips: ["clip-1", "clip-2"])]),
                                      audioFiles: ["clip-1": try audioFile("one"), "clip-2": try audioFile("two")])
        let first = try await engine(storage).backUp(snapshot: withClip, vault: vault, options: BackupOptions(includeAudio: true))
        vault.lastHeaderAt = first.headerCreatedAt

        let withoutSecond = BackupSnapshot(document: document([entry("e1", updatedAt: 2_000, clips: ["clip-1"])]),
                                           audioFiles: ["clip-1": try audioFile("one")])
        _ = try await engine(storage, at: Date(timeIntervalSince1970: 1_800_086_400))
            .backUp(snapshot: withoutSecond, vault: vault, options: BackupOptions(includeAudio: true))

        let names = await storage.names()
        XCTAssertEqual(names, ["audio-clip-1.bin", "mnemo-backup.json", "mnemo-entries.bin"],
                       "the orphaned clip's blob is gone, and the entries blob was replaced, not added to")
    }

    func testWithRecordingsTurnedOffNoAudioIsUploaded() async throws {
        let storage = FakeBackupStorage()
        let vault = try makeVault()
        let snapshot = BackupSnapshot(document: document([entry("e1", clips: ["clip-1"])]), audioFiles: ["clip-1": try audioFile("x")])
        let outcome = try await engine(storage).backUp(snapshot: snapshot, vault: vault, options: BackupOptions(includeAudio: false))
        XCTAssertEqual(outcome.uploadedClips, 0)
        let names = await storage.names()
        XCTAssertEqual(names, ["mnemo-backup.json", "mnemo-entries.bin"], "text only")
        let header = try await engine(storage).peekHeader()
        XCTAssertEqual(header.audio, [], "and the header lists no audio")
        let restored = try await engine(storage).restore(entering: password)
        XCTAssertEqual(restored.document.entries[0].audio.map(\.id), ["clip-1"], "the entry still remembers it had a recording")
    }

    func testAClipWhoseFileIsNotOnThisPhoneKeepsItsBlobInDrive() async throws {
        let storage = FakeBackupStorage()
        var vault = try makeVault()
        let full = BackupSnapshot(document: document([entry("e1", clips: ["clip-1"])]), audioFiles: ["clip-1": try audioFile("kept")])
        let first = try await engine(storage).backUp(snapshot: full, vault: vault, options: BackupOptions(includeAudio: true))
        vault.lastHeaderAt = first.headerCreatedAt

        // After a restore the entry has its clip row but not yet the file.
        let restoredPhone = BackupSnapshot(document: document([entry("e1", clips: ["clip-1"])]), audioFiles: [:])
        _ = try await engine(storage, at: Date(timeIntervalSince1970: 1_800_086_400))
            .backUp(snapshot: restoredPhone, vault: vault, options: BackupOptions(includeAudio: true))

        let names = await storage.names()
        XCTAssertTrue(names.contains("audio-clip-1.bin"), "an unfetched recording must not be deleted from the only place it is kept")
        let header = try await engine(storage).peekHeader()
        XCTAssertEqual(header.audio.map(\.id), ["clip-1"])
    }

    // MARK: Interruptions and damage

    func testAnInterruptedBackupLeavesThePreviousOneRestorable() async throws {
        let storage = FakeBackupStorage()
        var vault = try makeVault()
        let old = document([entry("old")])
        let first = try await engine(storage).backUp(snapshot: BackupSnapshot(document: old, audioFiles: [:]), vault: vault, options: BackupOptions(includeAudio: true))
        vault.lastHeaderAt = first.headerCreatedAt

        // The new entries blob goes up, then the connection drops before the header is written.
        await storage.failUploads(named: BackupFiles.header)
        do {
            _ = try await engine(storage, at: Date(timeIntervalSince1970: 1_800_086_400)).backUp(
                snapshot: BackupSnapshot(document: document([entry("new")]), audioFiles: [:]), vault: vault, options: BackupOptions(includeAudio: true)
            )
            XCTFail("the header upload was set to fail")
        } catch {
            XCTAssertEqual(error as? BackupError, .network)
        }

        let entriesFiles = await storage.count(named: BackupFiles.entries)
        XCTAssertEqual(entriesFiles, 2, "the old blob is still there next to the new one, because the header never named the new one")
        let restored = try await engine(storage).restore(entering: password)
        XCTAssertEqual(restored.document, old, "the old header's digest picks the old blob: the previous backup restores intact")
    }

    func testADamagedEntriesBlobIsCaughtByItsDigestBeforeDecrypting() async throws {
        let storage = FakeBackupStorage()
        _ = try await engine(storage).backUp(
            snapshot: BackupSnapshot(document: document([entry("e1")]), audioFiles: [:]), vault: try makeVault(), options: BackupOptions(includeAudio: true)
        )
        await storage.damage(named: BackupFiles.entries)
        do {
            _ = try await engine(storage).restore(entering: password)
            XCTFail("a changed blob must not restore")
        } catch {
            XCTAssertEqual(error as? BackupError, .checksumMismatch, "the header's sha256 of the stored blob is checked first")
        }
    }

    func testAWrongPasswordFailsBeforeAnythingIsRead() async throws {
        let storage = FakeBackupStorage()
        _ = try await engine(storage).backUp(
            snapshot: BackupSnapshot(document: document([entry("e1")]), audioFiles: [:]), vault: try makeVault(), options: BackupOptions(includeAudio: true)
        )
        do {
            _ = try await engine(storage).restore(entering: "not the password")
            XCTFail("a wrong password must not restore")
        } catch {
            XCTAssertEqual(error as? BackupError, .wrongSecret)
        }
    }

    func testRestoringFromAnEmptyDriveSaysThereIsNoBackup() async throws {
        do {
            _ = try await engine(FakeBackupStorage()).restore(entering: password)
            XCTFail("there is nothing to restore")
        } catch {
            XCTAssertEqual(error as? BackupError, .noBackup)
        }
    }

    // MARK: Whose backup is it

    func testAnotherInstallsBackupIsNotOverwrittenUnlessTheUserAllowsIt() async throws {
        let storage = FakeBackupStorage()
        let other = try makeVault(password: "the other phone")
        let otherClip = try audioFile("other phone audio")
        _ = try await engine(storage).backUp(
            snapshot: BackupSnapshot(document: document([entry("theirs", clips: ["clip-9"])]), audioFiles: ["clip-9": otherClip]),
            vault: other, options: BackupOptions(includeAudio: true)
        )

        let mine = try makeVault()
        let snapshot = BackupSnapshot(document: document([entry("mine")]), audioFiles: [:])
        do {
            _ = try await engine(storage).backUp(snapshot: snapshot, vault: mine, options: BackupOptions(includeAudio: true))
            XCTFail("a different key wrapped the backup that is there")
        } catch {
            XCTAssertEqual(error as? BackupError, .foreignBackup, "scheduled backups must never silently destroy another phone's backup")
        }
        let untouched = try await engine(storage).restore(entering: "the other phone")
        XCTAssertEqual(untouched.document.entries.map(\.id), ["theirs"], "the refusal changed nothing")

        _ = try await engine(storage, at: Date(timeIntervalSince1970: 1_800_086_400))
            .backUp(snapshot: snapshot, vault: mine, options: BackupOptions(includeAudio: true, replaceForeign: true))
        let replaced = try await engine(storage).restore(entering: password)
        XCTAssertEqual(replaced.document.entries.map(\.id), ["mine"], "after the user chose to replace it, this phone's backup is the one in Drive")
        let names = await storage.names()
        XCTAssertFalse(names.contains("audio-clip-9.bin"), "and the other phone's audio, now orphaned, is removed")
    }

    func testChangingThePasswordKeepsTheBackupOursAndKeepsTheAudio() async throws {
        let storage = FakeBackupStorage()
        var vault = try makeVault()
        let snapshot = BackupSnapshot(document: document([entry("e1", clips: ["clip-1"])]), audioFiles: ["clip-1": try audioFile("keep me")])
        let first = try await engine(storage).backUp(snapshot: snapshot, vault: vault, options: BackupOptions(includeAudio: true))
        vault.lastHeaderAt = first.headerCreatedAt

        // A new password re-wraps the same backup key.
        vault.envelope = try BackupKeys.makeEnvelope(backupKey: vault.backupKey, secret: .password("a brand new password"), iterations: 1000)
        let second = try await engine(storage, at: Date(timeIntervalSince1970: 1_800_086_400))
            .backUp(snapshot: snapshot, vault: vault, options: BackupOptions(includeAudio: true))

        XCTAssertEqual(second.uploadedClips, 0, "the audio was encrypted with the same backup key, so it is still good")
        let restored = try await engine(storage).restore(entering: "a brand new password")
        XCTAssertEqual(restored.document.entries.map(\.id), ["e1"])
        do {
            _ = try await engine(storage).restore(entering: password)
            XCTFail("the old password no longer opens the backup")
        } catch {
            XCTAssertEqual(error as? BackupError, .wrongSecret)
        }
    }

    func testAHeaderFromANewerFormatIsNeverOverwritten() async throws {
        let storage = FakeBackupStorage()
        let newer = """
        {"format":"mnemo-backup","version":2,"createdAt":1,"app":"android","appVersion":"9.0.0",
         "kdf":{"name":"raw"},"wrappedKey":{"nonce":"AAAA","data":"AAAA"},"entries":{"nonce":"AAAA","sha256":"00"}}
        """
        await storage.plant(name: BackupFiles.header, data: Data(newer.utf8))
        do {
            _ = try await engine(storage).backUp(
                snapshot: BackupSnapshot(document: document([entry("e1")]), audioFiles: [:]), vault: try makeVault(), options: BackupOptions(includeAudio: true)
            )
            XCTFail("an older app must not replace a newer app's backup")
        } catch {
            XCTAssertEqual(error as? BackupError, .unsupportedVersion(2))
        }
        let names = await storage.names()
        XCTAssertEqual(names, [BackupFiles.header], "nothing was uploaded")
    }

    func testHeaderTimeAlwaysMovesForwardEvenWithAFrozenClock() async throws {
        let storage = FakeBackupStorage()
        var vault = try makeVault()
        let snapshot = BackupSnapshot(document: document([entry("e1")]), audioFiles: [:])
        let frozen = Date(timeIntervalSince1970: 1_800_000_000)
        let first = try await engine(storage, at: frozen).backUp(snapshot: snapshot, vault: vault, options: BackupOptions(includeAudio: true))
        vault.lastHeaderAt = first.headerCreatedAt
        let second = try await engine(storage, at: frozen).backUp(snapshot: snapshot, vault: vault, options: BackupOptions(includeAudio: true))
        XCTAssertGreaterThan(second.headerCreatedAt, first.headerCreatedAt, "the header's time tells this install's own backups apart")
    }

    // MARK: Files on disk

    func testTheSameFormatRoundTripsThroughAFolderOnDisk() async throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("mnemo-folder-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: folder) }
        let storage = FolderBackupStorage(directory: folder)
        let vault = try makeVault()
        let doc = document([entry("e1", clips: ["clip-1"])])
        _ = try await engine(storage).backUp(
            snapshot: BackupSnapshot(document: doc, audioFiles: ["clip-1": try audioFile("on disk")]), vault: vault, options: BackupOptions(includeAudio: true)
        )
        let names = try FileManager.default.contentsOfDirectory(atPath: folder.path).sorted()
        XCTAssertEqual(names, ["audio-clip-1.bin", "mnemo-backup.json", "mnemo-entries.bin"])
        let restored = try await engine(storage).restore(entering: password)
        XCTAssertEqual(restored.document, doc)
    }
}
