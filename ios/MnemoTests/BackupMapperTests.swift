import SwiftData
import XCTest
@testable import Mnemo

/// Between the diary and the backup's JSON: what is written out, and the merge on the way in.
@MainActor
final class BackupMapperTests: XCTestCase {
    private var fixture: DiaryFixture!

    override func setUpWithError() throws {
        fixture = try DiaryFixture()
    }

    override func tearDown() {
        fixture.cleanUp()
    }

    private var context: ModelContext { fixture.container.mainContext }

    private func backupEntry(
        _ id: String, updatedAt: Int64, title: String? = "From backup", clips: [BackupEntry.Clip] = [],
        entryDate: String = "2026-10-20", mood: Int? = 3, source: String = "voice"
    ) -> BackupEntry {
        BackupEntry(
            id: id, createdAt: 100, updatedAt: updatedAt, entryDate: entryDate, title: title, body: "Backup body",
            mood: mood, tags: ["a", "b"],
            location: BackupEntry.Location(lat: 13, lng: 80, accuracyM: 20, placeName: "Beach", locality: "Chennai", country: "India"),
            audio: clips, source: source, starred: true
        )
    }

    private func localEntry(_ id: String, updatedAt: Int64, title: String = "Local") throws -> Entry {
        let entry = Entry(id: id, createdAt: 100, updatedAt: updatedAt, entryDate: "2026-10-21", title: title, body: "Local body")
        context.insert(entry)
        try context.save()
        return entry
    }

    // MARK: Out

    func testSnapshotCarriesEntriesInOrderWithClipsAndSettings() throws {
        let (settings, _) = makeSettings()
        settings.themeID = "ink"
        settings.reminderTime = TimeOfDay(hour: 20, minute: 30)
        let clip = try fixture.makeClip(durationMs: 4_200)
        var draft = EntryDraft(entryDate: "2026-10-24")
        draft.body = "with a voice note"
        draft.audio = [clip]
        draft.source = .voice
        let saved = try fixture.repository.save(draft)
        try fixture.repository.save(EntryDraft(entryDate: "2026-10-23", body: "typed"))

        let snapshot = try BackupMapper.snapshot(from: context, settings: settings, audio: fixture.audio)

        XCTAssertEqual(snapshot.document.entries.count, 2)
        let withClip = try XCTUnwrap(snapshot.document.entries.first { $0.id == saved.id })
        XCTAssertEqual(withClip.audio, [BackupEntry.Clip(id: clip.id, fileName: clip.fileName, durationMs: 4_200, createdAt: 0)])
        XCTAssertEqual(withClip.source, "voice")
        XCTAssertEqual(snapshot.audioFiles[clip.id], fixture.audio.url(for: clip.fileName), "the clip's file on this phone, for the engine to read")
        XCTAssertEqual(snapshot.document.settings?.themeID, "ink")
        XCTAssertEqual(snapshot.document.settings?.reminderTime, "20:30", "settings travel under the spec's HH:mm form")
    }

    func testAClipWhoseFileIsMissingIsListedButHasNoFileToUpload() throws {
        let (settings, _) = makeSettings()
        let clip = try fixture.makeClip()
        var draft = EntryDraft(entryDate: "2026-10-24")
        draft.audio = [clip]
        try fixture.repository.save(draft)
        fixture.audio.delete(fileName: clip.fileName)

        let snapshot = try BackupMapper.snapshot(from: context, settings: settings, audio: fixture.audio)
        XCTAssertEqual(snapshot.document.entries[0].audio.map(\.id), [clip.id], "the entry still has the clip")
        XCTAssertNil(snapshot.audioFiles[clip.id], "but there is nothing on disk to upload")
    }

    // MARK: Merge

    func testMergeAddsNewEntriesAndTheNewerUpdatedAtWins() throws {
        _ = try localEntry("older-here", updatedAt: 1_000)
        _ = try localEntry("newer-here", updatedAt: 3_000)
        let document = BackupDocument(entries: [
            backupEntry("older-here", updatedAt: 2_000),
            backupEntry("newer-here", updatedAt: 2_000),
            backupEntry("only-in-backup", updatedAt: 500),
        ], settings: nil)

        let summary = try BackupMapper.merge(document, into: context, audio: fixture.audio)

        XCTAssertEqual(summary, MergeSummary(added: 1, updated: 1, kept: 1))
        let replaced = try XCTUnwrap(fixture.repository.entry(id: "older-here"))
        XCTAssertEqual(replaced.title, "From backup", "the backup's copy is newer, so it replaces the local one")
        XCTAssertEqual(replaced.updatedAt, 2_000)
        XCTAssertEqual(replaced.tags, ["a", "b"])
        XCTAssertEqual(replaced.location?.placeName, "Beach")
        XCTAssertTrue(replaced.starred)
        XCTAssertEqual(try XCTUnwrap(fixture.repository.entry(id: "newer-here")).title, "Local", "the local copy is newer and stays")
        XCTAssertNotNil(fixture.repository.entry(id: "only-in-backup"), "an entry that is not here is added")
        XCTAssertEqual(fixture.repository.entryCount, 3)
    }

    func testEqualUpdatedAtKeepsTheLocalEntry() throws {
        _ = try localEntry("same", updatedAt: 2_000)
        let summary = try BackupMapper.merge(BackupDocument(entries: [backupEntry("same", updatedAt: 2_000)], settings: nil), into: context, audio: fixture.audio)
        XCTAssertEqual(summary, MergeSummary(added: 0, updated: 0, kept: 1))
        XCTAssertEqual(try XCTUnwrap(fixture.repository.entry(id: "same")).title, "Local", "ties go to what is already on this phone")
    }

    func testMergingTwiceChangesNothingTheSecondTime() throws {
        let document = BackupDocument(entries: [backupEntry("e1", updatedAt: 500)], settings: nil)
        _ = try BackupMapper.merge(document, into: context, audio: fixture.audio)
        let again = try BackupMapper.merge(document, into: context, audio: fixture.audio)
        XCTAssertEqual(again, MergeSummary(added: 0, updated: 0, kept: 1), "a restore is safe to run again")
        XCTAssertEqual(fixture.repository.entryCount, 1)
    }

    func testMergeAddsClipRowsWithoutFilesAndDropsClipsTheBackupNoLongerHas() throws {
        let local = try fixture.makeClip()
        var draft = EntryDraft(entryDate: "2026-10-24")
        draft.audio = [local]
        let saved = try fixture.repository.save(draft)
        XCTAssertTrue(fixture.audio.exists(fileName: local.fileName))

        let incoming = backupEntry(
            saved.id, updatedAt: saved.updatedAt + 10_000,
            clips: [BackupEntry.Clip(id: "clip-new", fileName: "clip-new.m4a", durationMs: 2_000, createdAt: 7)]
        )
        try BackupMapper.merge(BackupDocument(entries: [incoming], settings: nil), into: context, audio: fixture.audio)

        let entry = try XCTUnwrap(fixture.repository.entry(id: saved.id))
        XCTAssertEqual(entry.audio.map(\.id), ["clip-new"], "the entry now has the backup's clips")
        XCTAssertFalse(fixture.audio.exists(fileName: "clip-new.m4a"), "a restored clip has a row but no file until it is fetched")
        XCTAssertFalse(fixture.audio.exists(fileName: local.fileName), "a clip the newer backup dropped loses its file")
    }

    func testUntrustedFieldsAreSanitisedOnTheWayIn() throws {
        let hostile = BackupEntry.Clip(id: "clip-ok", fileName: "../../escape.m4a", durationMs: 1, createdAt: 1)
        let badID = BackupEntry.Clip(id: "bad/id", fileName: "x.m4a", durationMs: 1, createdAt: 1)
        let entry = backupEntry("e1", updatedAt: 1, clips: [hostile, badID], entryDate: "not-a-date", mood: 9, source: "carrier-pigeon")
        try BackupMapper.merge(BackupDocument(entries: [entry], settings: nil), into: context, audio: fixture.audio)

        let saved = try XCTUnwrap(fixture.repository.entry(id: "e1"))
        XCTAssertEqual(saved.entryDate, DayKey.string(from: Date(timeIntervalSince1970: 0.1)), "a bad date falls back to the creation day")
        XCTAssertNil(saved.mood, "a mood outside 1 to 5 is dropped")
        XCTAssertEqual(saved.source, "typed", "an unknown source reads as typed")
        XCTAssertEqual(saved.audio.map(\.id), ["clip-ok"], "a clip id that is not a plain id is ignored")
        XCTAssertEqual(saved.audio[0].fileName, "clip-ok.m4a", "a path in a file name is replaced, so a backup cannot write outside audio/")
    }

    func testAClipIdAlreadyOwnedByAnotherEntryIsNotClaimedTwice() throws {
        let mine = try fixture.makeClip()
        var draft = EntryDraft(entryDate: "2026-10-24")
        draft.audio = [mine]
        let owner = try fixture.repository.save(draft)

        let thief = backupEntry("thief", updatedAt: 1, clips: [BackupEntry.Clip(id: mine.id, fileName: "x.m4a", durationMs: 1, createdAt: 1)])
        try BackupMapper.merge(BackupDocument(entries: [thief], settings: nil), into: context, audio: fixture.audio)

        XCTAssertEqual(try XCTUnwrap(fixture.repository.entry(id: owner.id)).audio.map(\.id), [mine.id], "the owner keeps its clip")
        XCTAssertEqual(try XCTUnwrap(fixture.repository.entry(id: "thief")).audio.count, 0)
    }

    // MARK: Settings

    func testSettingsAreAppliedOnlyWhereTheBackupHasAValue() {
        let (settings, _) = makeSettings()
        settings.themeID = "sage"
        settings.fontID = "atkinson"
        let backup = BackupSettings(themeID: "ink", fontID: nil, appearance: "dark", reminderEnabled: nil, reminderTime: "19:15", onThisDayEnabled: false)
        BackupMapper.apply(backup, to: settings, allowReminders: true)
        XCTAssertEqual(settings.themeID, "ink")
        XCTAssertEqual(settings.fontID, "atkinson", "a setting the backup does not mention is left alone")
        XCTAssertEqual(settings.appearance, .dark)
        XCTAssertEqual(settings.reminderTime, TimeOfDay(hour: 19, minute: 15))
        XCTAssertFalse(settings.onThisDayEnabled)
    }

    func testRemindersAreSwitchedOnOnlyWhenNotificationsAreAllowed() {
        let (settings, _) = makeSettings()
        let on = BackupSettings(reminderEnabled: true)
        BackupMapper.apply(on, to: settings, allowReminders: false)
        XCTAssertFalse(settings.reminderEnabled, "the setting alone would promise reminders iOS would never deliver")
        BackupMapper.apply(on, to: settings, allowReminders: true)
        XCTAssertTrue(settings.reminderEnabled)
        BackupMapper.apply(BackupSettings(reminderEnabled: false), to: settings, allowReminders: true)
        XCTAssertFalse(settings.reminderEnabled, "off is always honoured")
    }

    func testJunkSettingsValuesAreIgnored() {
        let (settings, _) = makeSettings()
        BackupMapper.apply(BackupSettings(appearance: "neon", reminderTime: "25:99"), to: settings, allowReminders: true)
        XCTAssertEqual(settings.appearance, .system)
        XCTAssertEqual(settings.reminderTime, SettingsStore.defaultReminderTime)
    }
}
