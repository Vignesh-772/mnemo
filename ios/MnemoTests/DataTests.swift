import SwiftData
import XCTest
@testable import Mnemo

@MainActor
final class EntryRepositoryTests: XCTestCase {
    private var fixture: DiaryFixture!

    override func setUp() async throws {
        fixture = try DiaryFixture()
    }

    override func tearDown() async throws {
        fixture.cleanUp()
    }

    private func draft(_ body: String = "A memory", day: String = "2026-10-24") -> EntryDraft {
        var draft = EntryDraft(entryDate: day)
        draft.body = body
        return draft
    }

    func testDeletingAnEntryDeletesItsAudioFiles() throws {
        let clip = try fixture.makeClip()
        var d = draft()
        d.audio = [clip]
        let entry = try fixture.repository.save(d)
        XCTAssertTrue(fixture.audio.exists(fileName: clip.fileName), "Precondition: the clip file exists")

        fixture.repository.delete(entry)

        XCTAssertFalse(fixture.audio.exists(fileName: clip.fileName), "Deleting an entry must delete its audio files")
        XCTAssertEqual(fixture.repository.entryCount, 0, "The entry itself is gone")
        let clips = try fixture.container.mainContext.fetch(FetchDescriptor<AudioClip>())
        XCTAssertTrue(clips.isEmpty, "The clip rows go with the entry")
    }

    func testRemovingAClipFromAnEditedEntryDeletesItsFile() throws {
        let keep = try fixture.makeClip()
        let drop = try fixture.makeClip()
        var d = draft()
        d.audio = [keep, drop]
        let entry = try fixture.repository.save(d)

        var edited = entry.makeDraft()
        edited.audio.removeAll { $0.id == drop.id }
        try fixture.repository.save(edited, editing: entry.id)

        XCTAssertTrue(fixture.audio.exists(fileName: keep.fileName), "The clip that stays keeps its file")
        XCTAssertFalse(fixture.audio.exists(fileName: drop.fileName), "A clip removed in the editor loses its file")
        XCTAssertEqual(fixture.repository.entry(id: entry.id)?.audio.count, 1)
    }

    func testSavingStoresEveryFieldOfTheSpec() throws {
        var d = draft("Body text", day: "2026-10-20")
        d.title = "  Title  "
        d.mood = 4
        d.tags = ["beach", "family"]
        d.starred = true
        d.source = .voice
        d.location = EntryLocation(latitude: 13.08, longitude: 80.27, accuracyM: 1_000, placeName: "Marina", locality: "Chennai", country: "India")
        let entry = try fixture.repository.save(d)

        XCTAssertEqual(entry.entryDate, "2026-10-20", "entryDate is the chosen local day")
        XCTAssertEqual(entry.title, "Title", "The title is trimmed")
        XCTAssertEqual(entry.body, "Body text")
        XCTAssertEqual(entry.mood, 4)
        XCTAssertEqual(entry.tags, ["beach", "family"])
        XCTAssertTrue(entry.starred)
        XCTAssertEqual(entry.entrySource, .voice)
        XCTAssertEqual(entry.location?.placeName, "Marina")
        XCTAssertEqual(entry.location?.locality, "Chennai")
        XCTAssertEqual(entry.createdAt, entry.updatedAt, "A new entry has equal createdAt and updatedAt")
        XCTAssertEqual(entry.createdAt, EntryRepository.millis(TestCalendar.date(2026, 10, 24, 12)), "Times are milliseconds UTC")
    }

    func testAnEmptyTitleIsStoredAsNil() throws {
        var d = draft()
        d.title = "   "
        let entry = try fixture.repository.save(d)
        XCTAssertNil(entry.title, "A blank title is no title")
    }

    func testEditingKeepsCreatedAtAndBumpsUpdatedAt() throws {
        var time = TestCalendar.date(2026, 10, 24, 12)
        let moving = try DiaryFixture(now: { time })
        defer { moving.cleanUp() }
        let entry = try moving.repository.save(draft())
        let created = entry.createdAt

        time = TestCalendar.date(2026, 10, 24, 15)
        var edited = entry.makeDraft()
        edited.body = "Changed"
        try moving.repository.save(edited, editing: entry.id)

        let stored = try XCTUnwrap(moving.repository.entry(id: entry.id))
        XCTAssertEqual(stored.createdAt, created, "createdAt never changes")
        XCTAssertGreaterThan(stored.updatedAt, created, "updatedAt moves forward on edit")
        XCTAssertEqual(moving.repository.entryCount, 1, "Editing must not create a second entry")
    }

    func testStarringChangesOnlyTheStarFlag() throws {
        let entry = try fixture.repository.save(draft("Keep me"))
        fixture.repository.setStarred(true, for: entry)
        XCTAssertTrue(entry.starred, "The star is set")
        XCTAssertEqual(entry.body, "Keep me", "Nothing else changes")
    }

    func testEntryCountsAreGroupedByLocalDay() throws {
        try fixture.repository.save(draft("a", day: "2026-10-24"))
        try fixture.repository.save(draft("b", day: "2026-10-24"))
        try fixture.repository.save(draft("c", day: "2025-10-24"))
        XCTAssertEqual(fixture.repository.entryCountByDay(), ["2026-10-24": 2, "2025-10-24": 1], "Reminder planning needs per-day counts")
    }

    func testTheDiaryChangedHookFiresAfterSaveAndDelete() throws {
        var calls = 0
        fixture.repository.onDiaryChanged = { calls += 1 }
        let entry = try fixture.repository.save(draft())
        fixture.repository.delete(entry)
        XCTAssertEqual(calls, 2, "Reminders re-plan after every save and delete")
    }

    func testDeleteAllRemovesEveryEntryAndFile() throws {
        let clip = try fixture.makeClip()
        var d = draft()
        d.audio = [clip]
        try fixture.repository.save(d)
        try fixture.repository.save(draft("second"))
        fixture.repository.deleteAll()
        XCTAssertEqual(fixture.repository.entryCount, 0, "No entries remain")
        XCTAssertFalse(fixture.audio.exists(fileName: clip.fileName), "No audio remains")
    }

    func testLocationRoundTripsThroughTheFlatColumns() throws {
        var d = draft()
        d.location = EntryLocation(latitude: 1.5, longitude: 2.5, accuracyM: 3, placeName: nil, locality: "Town", country: nil)
        let entry = try fixture.repository.save(d)
        XCTAssertEqual(entry.location, d.location, "The optional location survives being flattened into columns")
        var cleared = entry.makeDraft()
        cleared.location = nil
        try fixture.repository.save(cleared, editing: entry.id)
        XCTAssertNil(fixture.repository.entry(id: entry.id)?.location, "Removing the place clears every column")
    }
}

@MainActor
final class EntryPresentationTests: XCTestCase {
    private func entry(title: String? = nil, body: String = "") -> Entry {
        Entry(createdAt: 0, updatedAt: 0, entryDate: "2026-10-24", title: title, body: body)
    }

    func testTheCardHeadlineIsTheTitleOrElseTheFirstLine() {
        XCTAssertEqual(entry(title: "My title", body: "First line\nSecond").headline, "My title")
        XCTAssertEqual(entry(body: "First line\nSecond").headline, "First line", "No title: use the first line")
        XCTAssertEqual(entry(body: "\n\n  Padded first\nNext").headline, "Padded first", "Leading blank lines are skipped")
    }

    func testTheExcerptStartsAfterTheFirstLineWhenThatLineWasUsedAsTheHeadline() {
        XCTAssertEqual(entry(body: "Headline\nMore words here").excerpt, "More words here")
        XCTAssertEqual(entry(title: "T", body: "Headline\nMore").excerpt, "Headline More", "With a title the whole body is the excerpt")
    }

    func testSearchableTextCoversTitleBodyTagsAndPlace() {
        let e = entry(title: "Sunrise", body: "Walked far")
        e.tags = ["beach"]
        e.placeName = "Marina"
        e.locality = "Chennai"
        for word in ["Sunrise", "Walked", "beach", "Marina", "Chennai"] {
            XCTAssertTrue(e.searchableText.localizedStandardContains(word), "'\(word)' must be searchable")
        }
    }
}

@MainActor
final class SearchFilterTests: XCTestCase {
    private func matches(_ search: EntrySearch, text: String = "A walk on Marina beach", mood: Int? = 4, audio: Bool = false, starred: Bool = false) -> Bool {
        search.matches(searchableText: text, mood: mood, hasAudio: audio, starred: starred)
    }

    func testSearchMatchesWordsIgnoringCaseAndAccents() {
        XCTAssertTrue(matches(EntrySearch(text: "MARINA")), "Case is ignored")
        XCTAssertTrue(matches(EntrySearch(text: "cafe"), text: "Coffee at the café"), "Accents are ignored")
    }

    func testSearchRequiresEveryWordToAppear() {
        XCTAssertTrue(matches(EntrySearch(text: "walk beach")), "Both words are present")
        XCTAssertFalse(matches(EntrySearch(text: "walk mountain")), "One missing word fails the match")
    }

    func testMoodFilterKeepsOnlyThatMood() {
        XCTAssertTrue(matches(EntrySearch(mood: .good), mood: 4), "Mood 4 is 'good'")
        XCTAssertFalse(matches(EntrySearch(mood: .good), mood: 2), "Another mood is filtered out")
        XCTAssertFalse(matches(EntrySearch(mood: .good), mood: nil), "No mood is filtered out when a mood is chosen")
    }

    func testAudioAndStarFiltersEachNarrowTheResults() {
        XCTAssertFalse(matches(EntrySearch(onlyAudio: true), audio: false), "Has-audio keeps only entries with audio")
        XCTAssertTrue(matches(EntrySearch(onlyAudio: true), audio: true))
        XCTAssertFalse(matches(EntrySearch(onlyStarred: true), starred: false), "Starred keeps only starred entries")
        XCTAssertTrue(matches(EntrySearch(onlyStarred: true), starred: true))
    }

    func testFiltersWorkWithoutAnyText() {
        XCTAssertTrue(EntrySearch(onlyStarred: true).isActive, "A filter alone is a search")
        XCTAssertFalse(EntrySearch(text: "   ").isActive, "Blank text with no filter is not a search")
    }
}

@MainActor
final class ExportBuilderTests: XCTestCase {
    func testTheExportListsEntriesOldestFirstWithTheirDetails() throws {
        let fixture = try DiaryFixture()
        defer { fixture.cleanUp() }
        var older = EntryDraft(entryDate: "2025-01-02")
        older.body = "Older body"
        older.mood = 5
        older.tags = ["start"]
        var newer = EntryDraft(entryDate: "2026-03-04")
        newer.title = "Newer title"
        newer.body = "Newer body"
        try fixture.repository.save(newer)
        try fixture.repository.save(older)

        let text = ExportBuilder.text(from: fixture.container.mainContext)
        let olderAt = try XCTUnwrap(text.range(of: "Older body"))
        let newerAt = try XCTUnwrap(text.range(of: "Newer body"))
        XCTAssertLessThan(olderAt.lowerBound, newerAt.lowerBound, "Oldest entries come first, so the file reads as a diary")
        XCTAssertTrue(text.contains("2 entries"), "The header counts the entries")
        XCTAssertTrue(text.contains("#start"), "Tags are included")
        XCTAssertTrue(text.contains("Newer title"), "Titles are included")
    }

    func testTheExportOfAnEmptyDiaryIsStillAValidFile() throws {
        let fixture = try DiaryFixture()
        defer { fixture.cleanUp() }
        XCTAssertFalse(ExportBuilder.text(from: fixture.container.mainContext).isEmpty, "Exporting nothing must not produce an empty file")
    }
}

@MainActor
final class SettingsStoreTests: XCTestCase {
    func testDefaultsMatchSpecSection3() {
        let (settings, _) = makeSettings()
        XCTAssertFalse(settings.onboardingCompleted, "onboarding_completed defaults to false")
        XCTAssertFalse(settings.restored, "restored defaults to false")
        XCTAssertFalse(settings.reminderEnabled, "reminder_enabled defaults to false")
        XCTAssertEqual(settings.reminderTime.string, "21:00", "reminder_time defaults to 21:00")
        XCTAssertTrue(settings.onThisDayEnabled, "on_this_day_enabled defaults to true")
        XCTAssertTrue(settings.keepAudioDefault, "keep_audio_default defaults to true: a voice note keeps its audio unless the user opts out")
        XCTAssertFalse(settings.autoLocation, "auto_location defaults to false")
        XCTAssertFalse(settings.appLockEnabled, "app_lock_enabled defaults to false")
        XCTAssertEqual(settings.appLockTimeoutS, 60, "app_lock_timeout_s defaults to 60")
        XCTAssertEqual(settings.themeID, "paper", "theme_id defaults to paper")
        XCTAssertEqual(settings.appearance, .system, "appearance defaults to system")
        XCTAssertEqual(settings.fontID, "system", "font_id defaults to system")
        XCTAssertTrue(settings.crashReportsEnabled, "crash_reports_enabled defaults to true")
        XCTAssertNil(settings.reviewLastPromptAt, "review_last_prompt_at defaults to null")
        XCTAssertNil(settings.updateSoftPromptAt, "update_soft_prompt_at defaults to null")
        XCTAssertNil(settings.voiceLocale, "voice_locale defaults to the device locale")
    }

    func testFirstLaunchIsRecordedOnceAndNeverMoves() {
        let suite = "mnemo-tests-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let first = SettingsStore(defaults: defaults, now: { TestCalendar.date(2026, 1, 1) })
        let second = SettingsStore(defaults: defaults, now: { TestCalendar.date(2026, 6, 1) })
        XCTAssertEqual(first.firstLaunchAt, TestCalendar.date(2026, 1, 1), "first_launch_at is set on first launch")
        XCTAssertEqual(second.firstLaunchAt, first.firstLaunchAt, "A later launch must not overwrite it")
    }

    func testValuesPersistUnderTheSpecKeyNames() {
        let (settings, defaults) = makeSettings()
        settings.onboardingCompleted = true
        settings.reminderTime = TimeOfDay(hour: 7, minute: 5)
        settings.themeID = "ink"
        settings.appearance = .dark
        settings.voiceLocale = "ta-IN"
        settings.reviewLastPromptAt = TestCalendar.date(2026, 5, 5)

        XCTAssertTrue(defaults.bool(forKey: "onboarding_completed"), "onboarding_completed key")
        XCTAssertEqual(defaults.string(forKey: "reminder_time"), "07:05", "reminder_time is stored as HH:mm")
        XCTAssertEqual(defaults.string(forKey: "theme_id"), "ink", "theme_id key")
        XCTAssertEqual(defaults.string(forKey: "appearance"), "dark", "appearance key")
        XCTAssertEqual(defaults.string(forKey: "voice_locale"), "ta-IN", "voice_locale key")
        XCTAssertEqual((defaults.object(forKey: "review_last_prompt_at") as? NSNumber)?.int64Value,
                       Int64(TestCalendar.date(2026, 5, 5).timeIntervalSince1970 * 1000), "Times are stored as milliseconds")
    }

    func testSettingsSurviveARelaunch() {
        let suite = "mnemo-tests-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let before = SettingsStore(defaults: defaults)
        before.appLockEnabled = true
        before.appLockTimeoutS = 300
        before.onThisDayEnabled = false
        let after = SettingsStore(defaults: defaults)
        XCTAssertTrue(after.appLockEnabled, "app lock persists")
        XCTAssertEqual(after.appLockTimeoutS, 300, "timeout persists")
        XCTAssertFalse(after.onThisDayEnabled, "A false that differs from the true default must persist")
    }

    func testDebugOverridesRoundTripAndClear() {
        let suite = "mnemo-tests-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let settings = SettingsStore(defaults: defaults)
        settings.debugOverrides = DebugOverrides(minBuildIOS: 999, recommendedBuildIOS: nil, paywallEnabled: true)
        XCTAssertEqual(SettingsStore(defaults: defaults).debugOverrides.minBuildIOS, 999, "Overrides persist")
        settings.debugOverrides = DebugOverrides()
        XCTAssertNil(defaults.data(forKey: "debug_overrides"), "Clearing removes the key")
    }

    func testTheVoiceLocaleFallsBackToTheDeviceLanguage() {
        let (settings, _) = makeSettings()
        XCTAssertEqual(settings.voiceLocaleIdentifier, Locale.current.identifier.replacingOccurrences(of: "_", with: "-"))
        settings.voiceLocale = "hi-IN"
        XCTAssertEqual(settings.voiceLocaleIdentifier, "hi-IN", "An explicit choice wins")
    }

    func testABrokenReminderTimeFallsBackToTheDefault() {
        let suite = "mnemo-tests-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        defaults.set("25:99", forKey: "reminder_time")
        XCTAssertEqual(SettingsStore(defaults: defaults).reminderTime.string, "21:00", "Garbage must not reach the planner")
    }
}
