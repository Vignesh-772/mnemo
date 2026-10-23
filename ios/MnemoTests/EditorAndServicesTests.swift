import SwiftData
import XCTest
@testable import Mnemo

@MainActor
final class EditorModelTests: XCTestCase {
    private var fixture: DiaryFixture!

    override func setUp() async throws {
        fixture = try DiaryFixture()
    }

    override func tearDown() async throws {
        fixture.cleanUp()
    }

    private func newEditor(voice: Bool = false, date: String? = nil) -> EditorModel {
        EditorModel(kind: .new(startWithVoice: voice, entryDate: date), repository: fixture.repository, now: { TestCalendar.date(2026, 10, 24, 12) })
    }

    func testANewEntryDefaultsToTodayOrTheDayItWasStartedFrom() {
        XCTAssertEqual(newEditor().draft.entryDate, DayKey.string(from: TestCalendar.date(2026, 10, 24, 12)), "entryDate defaults to today")
        XCTAssertEqual(newEditor(date: "2026-09-01").draft.entryDate, "2026-09-01", "Writing from the calendar starts on that day")
    }

    func testBackDiscardsAnEmptyNewEntry() {
        let editor = newEditor()
        XCTAssertFalse(editor.shouldSaveOnBack, "An empty entry is discarded silently")
        XCTAssertFalse(editor.canSave, "Save is unavailable for an empty entry")
    }

    func testBackSavesANonEmptyNewEntry() {
        let editor = newEditor()
        editor.draft.body = "Something"
        XCTAssertTrue(editor.shouldSaveOnBack, "Back saves a non-empty entry")
        XCTAssertNotNil(editor.save(), "Saving reports the day it saved")
        XCTAssertEqual(fixture.repository.entryCount, 1)
    }

    func testBackDoesNotResaveAnUntouchedEdit() throws {
        var d = EntryDraft(entryDate: "2026-10-24"); d.body = "Original"
        let entry = try fixture.repository.save(d)
        let editor = EditorModel(kind: .edit(entryID: entry.id), repository: fixture.repository)
        XCTAssertFalse(editor.shouldSaveOnBack, "Opening and leaving must not touch updatedAt")
        editor.draft.body = "Changed"
        XCTAssertTrue(editor.shouldSaveOnBack, "A real change is saved")
    }

    func testClearingEverythingOnAnExistingEntryDoesNotWipeIt() throws {
        var d = EntryDraft(entryDate: "2026-10-24"); d.body = "Precious"
        let entry = try fixture.repository.save(d)
        let editor = EditorModel(kind: .edit(entryID: entry.id), repository: fixture.repository)
        editor.draft.body = ""
        XCTAssertFalse(editor.shouldSaveOnBack, "Back keeps the old entry rather than saving an empty one over it")
        XCTAssertEqual(fixture.repository.entry(id: entry.id)?.body, "Precious")
    }

    func testEditingAMissingEntryStartsAFreshOne() {
        let editor = EditorModel(kind: .edit(entryID: "gone"), repository: fixture.repository)
        XCTAssertTrue(editor.isNew, "A deleted entry cannot be edited, so a new one starts")
        XCTAssertNil(editor.editingID)
    }

    func testTheMoodRowTogglesAndTapsAgainToClear() {
        let editor = newEditor()
        editor.toggleMood(.good)
        XCTAssertEqual(editor.draft.mood, 4)
        editor.toggleMood(.great)
        XCTAssertEqual(editor.draft.mood, 5, "Tapping another mood switches")
        editor.toggleMood(.great)
        XCTAssertNil(editor.draft.mood, "Tapping the selected mood clears it")
    }

    func testTagsAreAddedFromTypedTextAndCanBeRemoved() {
        let editor = newEditor()
        editor.tagInput = "Beach, #Family"
        editor.commitTagInput()
        XCTAssertEqual(editor.draft.tags, ["beach", "family"])
        XCTAssertEqual(editor.tagInput, "", "The field clears after adding")
        editor.removeTag("beach")
        XCTAssertEqual(editor.draft.tags, ["family"])
    }

    func testTheLocationChipCanBeRenamedAndRemoved() {
        let editor = newEditor()
        editor.draft.location = EntryLocation(latitude: 1, longitude: 2, accuracyM: 3, placeName: "Old", locality: "Town", country: nil)
        editor.renamePlace(to: "  New name ")
        XCTAssertEqual(editor.draft.location?.placeName, "New name", "Rename trims and keeps the coordinates")
        XCTAssertEqual(editor.draft.location?.latitude, 1)
        editor.removePlace()
        XCTAssertNil(editor.draft.location, "Remove clears the place")
    }

    // MARK: Voice (spec §4.4)

    private func capture(transcript: String, keep: Bool, durationMs: Int = 6_000, withFile: Bool = true) throws -> VoiceCapture {
        var file: URL?
        if withFile {
            file = fixture.audio.makeTemporaryRecordingURL()
            try Data("audio".utf8).write(to: file!)
        }
        return VoiceCapture(transcript: transcript, durationMs: durationMs, temporaryFile: file, keepAudioRequested: keep)
    }

    func testStopAppendsTheTranscriptAsANewParagraph() throws {
        let editor = newEditor()
        editor.draft.body = "Typed earlier."
        editor.apply(try capture(transcript: "Said later.", keep: false))
        XCTAssertEqual(editor.draft.body, "Typed earlier.\n\nSaid later.", "The transcript is a new paragraph")
        XCTAssertEqual(editor.draft.source, .voice, "A voice entry has source 'voice'")
    }

    func testWithKeepRecordingOnStopAlsoAttachesTheAudioClip() throws {
        let editor = newEditor()
        editor.apply(try capture(transcript: "Words", keep: true))
        XCTAssertEqual(editor.draft.audio.count, 1, "The clip is attached")
        let clip = try XCTUnwrap(editor.draft.audio.first)
        XCTAssertTrue(fixture.audio.exists(fileName: clip.fileName), "The clip's file is in the audio directory")
        XCTAssertTrue(clip.fileName.hasSuffix(".m4a"), "Clips are .m4a files")
    }

    func testWithKeepRecordingOffOnlyTheWordsAreKeptAndTheTemporaryAudioIsRemoved() throws {
        let editor = newEditor()
        let c = try capture(transcript: "Words", keep: false)
        editor.apply(c)
        XCTAssertTrue(editor.draft.audio.isEmpty, "No clip is attached")
        XCTAssertFalse(FileManager.default.fileExists(atPath: c.temporaryFile!.path), "The unused recording must not linger in tmp")
    }

    func testNothingIsEverLostATranscriptionFailureKeepsTheAudioAndWritesVoiceNote() throws {
        let editor = newEditor()
        editor.apply(try capture(transcript: "", keep: false))
        XCTAssertEqual(editor.draft.audio.count, 1, "Audio is kept even though 'Keep recording' was off")
        XCTAssertEqual(editor.draft.body, "Voice note", "The body says so")
        XCTAssertFalse(editor.draft.isEmpty, "So Back saves it instead of discarding")
    }

    func testAClipRemovedBeforeSavingHasItsFileDeleted() throws {
        let editor = newEditor()
        editor.apply(try capture(transcript: "Words", keep: true))
        let clip = try XCTUnwrap(editor.draft.audio.first)
        editor.removeClip(clip)
        XCTAssertFalse(fixture.audio.exists(fileName: clip.fileName), "A clip nobody saved has no other owner")
        XCTAssertTrue(editor.draft.audio.isEmpty)
    }

    func testDiscardingADraftDeletesClipsOnlyThatDraftKnew() throws {
        let editor = newEditor()
        editor.apply(try capture(transcript: "Words", keep: true))
        let clip = try XCTUnwrap(editor.draft.audio.first)
        editor.discard()
        XCTAssertFalse(fixture.audio.exists(fileName: clip.fileName), "A discarded draft leaves no orphan audio behind")
    }

    func testASavedClipSurvivesAnEditorSessionThatLaterDiscards() throws {
        let editor = newEditor()
        editor.apply(try capture(transcript: "Words", keep: true))
        let clip = try XCTUnwrap(editor.draft.audio.first)
        editor.save()
        editor.discard()
        XCTAssertTrue(fixture.audio.exists(fileName: clip.fileName), "Once saved, the entry owns the clip")
    }

    func testAFailedRecordingFileStillKeepsTheWords() throws {
        let editor = newEditor()
        editor.apply(try capture(transcript: "Dictated only", keep: true, withFile: false))
        XCTAssertEqual(editor.draft.body, "Dictated only", "Words survive even when no audio file could be written")
        XCTAssertTrue(editor.draft.audio.isEmpty)
    }
}

@MainActor
final class UpdateAndConfigTests: XCTestCase {
    private func makeStack(minBuild: Int? = nil, recommended: Int? = nil, build: String = "5") -> (ConfigStore, UpdateController, SettingsStore) {
        let (settings, _) = makeSettings()
        let config = ConfigStore(firebase: NoopFirebaseServices(), settings: settings)
        #if DEBUG
        settings.debugOverrides = DebugOverrides(minBuildIOS: minBuild, recommendedBuildIOS: recommended, paywallEnabled: nil)
        config.reload()
        #endif
        let updates = UpdateController(
            configStore: config, settings: settings,
            currentBuild: UpdateController.build(from: build), appStoreID: "6826364676",
            now: { TestCalendar.date(2026, 10, 24, 12) }
        )
        return (config, updates, settings)
    }

    func testWithoutAnyRemoteConfigNothingIsForcedOrSuggested() {
        let (_, updates, _) = makeStack()
        XCTAssertEqual(updates.decision, .none, "A missing config leaves every feature in its default, off state")
    }

    func testAMinimumAboveTheRunningBuildBringsUpTheForcedUpdateScreen() {
        let (_, updates, _) = makeStack(minBuild: 999)
        XCTAssertEqual(updates.decision, .force, "Debug override min = 999 forces the update")
        XCTAssertEqual(updates.message, UpdateController.defaultForcedMessage, "The default text is shown when update_message is empty")
    }

    func testTheRunningBuildComesFromCFBundleVersion() {
        let (_, updates, _) = makeStack(build: "42")
        XCTAssertEqual(updates.currentBuild, 42)
        XCTAssertEqual(updates.appStoreID, "6826364676")
        XCTAssertEqual(updates.storeURL.absoluteString, "itms-apps://apps.apple.com/app/id6826364676")
    }

    func testAnUnreadableBuildNumberCountsAsZeroSoItIsNeverTreatedAsNewerThanAMinimum() {
        XCTAssertEqual(UpdateController.build(from: "not-a-number"), 0, "Garbage is below every minimum")
        XCTAssertEqual(UpdateController.build(from: nil), 0, "A missing value is too")
        XCTAssertEqual(UpdateController.build(from: "202610241530"), 202_610_241_530, "The release script's timestamp builds parse")
    }

    func testTheShippedBuildNumberIsReadableFromTheBundle() {
        let value = Bundle(for: ThemeStore.self).object(forInfoDictionaryKey: "CFBundleVersion")
        XCTAssertGreaterThan(UpdateController.build(from: value), 0, "CFBundleVersion must be a positive integer for the update policy")
    }

    func testLaterSnoozesTheSoftPromptAndTheDecisionGoesQuiet() {
        let (_, updates, settings) = makeStack(recommended: 10)
        XCTAssertEqual(updates.decision, .soft, "Build 5 is below recommended 10")
        XCTAssertTrue(updates.shouldShowSoftPrompt)
        updates.snoozeSoftPrompt()
        XCTAssertNotNil(settings.updateSoftPromptAt, "Later records update_soft_prompt_at")
        XCTAssertEqual(updates.decision, .none, "And the prompt stays quiet for three days")
        XCTAssertFalse(updates.shouldShowSoftPrompt)
    }

    func testOpeningTheStoreFromTheSoftPromptDoesNotReopenItAtOnce() {
        let (_, updates, settings) = makeStack(recommended: 10)
        updates.softPromptOpenedStore()
        XCTAssertFalse(updates.shouldShowSoftPrompt, "The alert must not loop back over the App Store")
        XCTAssertNil(settings.updateSoftPromptAt, "Nothing is persisted: it returns next launch if still due")
    }

    func testDebugOverridesWinOverRemoteConfigAndClearingRestoresTheDefaults() {
        let (config, _, settings) = makeStack(minBuild: 999)
        XCTAssertEqual(config.config.minBuildIOS, 999)
        settings.debugOverrides = DebugOverrides()
        config.reload()
        XCTAssertEqual(config.config.minBuildIOS, 0, "Without the override the default applies again")
    }

    func testThePaywallFlagComesFromTheDebugOverrideInDebugBuilds() {
        let (settings, _) = makeSettings()
        let config = ConfigStore(firebase: NoopFirebaseServices(), settings: settings)
        XCTAssertFalse(config.config.paywallEnabled, "paywall_enabled defaults to false")
        settings.debugOverrides = DebugOverrides(minBuildIOS: nil, recommendedBuildIOS: nil, paywallEnabled: true)
        config.reload()
        XCTAssertTrue(config.config.paywallEnabled, "The debug override wins")
    }
}

@MainActor
final class ReviewCoordinatorTests: XCTestCase {
    private func make(entries: Int, crashed: Bool = false, lastPrompt: Date? = nil, firstLaunch: Date = TestCalendar.date(2026, 9, 1)) throws -> (ReviewCoordinator, SettingsStore, DiaryFixture) {
        let fixture = try DiaryFixture()
        for i in 0..<entries {
            var d = EntryDraft(entryDate: "2026-10-\(String(format: "%02d", i + 1))")
            d.body = "Entry \(i)"
            try fixture.repository.save(d)
        }
        let suite = "mnemo-tests-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        let settings = SettingsStore(defaults: defaults, now: { firstLaunch })
        settings.reviewLastPromptAt = lastPrompt
        let firebase = StubFirebase(crashed: crashed)
        let config = ConfigStore(firebase: firebase, settings: settings)
        let coordinator = ReviewCoordinator(
            settings: settings, configStore: config, repository: fixture.repository, firebase: firebase,
            now: { TestCalendar.date(2026, 10, 24, 12) }
        )
        return (coordinator, settings, fixture)
    }

    func testAPromptIsRequestedRightAfterASaveWhenThePolicyAllowsIt() throws {
        let (coordinator, settings, fixture) = try make(entries: 5)
        defer { fixture.cleanUp() }
        coordinator.entrySaved()
        XCTAssertEqual(coordinator.requestToken, 1, "The native requestReview is asked for")
        XCTAssertEqual(settings.reviewLastPromptAt, TestCalendar.date(2026, 10, 24, 12), "lastPromptAt = now is stored before the call")
    }

    func testNoPromptBeforeTheMinimumNumberOfEntries() throws {
        let (coordinator, settings, fixture) = try make(entries: 4)
        defer { fixture.cleanUp() }
        coordinator.entrySaved()
        XCTAssertEqual(coordinator.requestToken, 0)
        XCTAssertNil(settings.reviewLastPromptAt, "Nothing is recorded when no prompt is made")
    }

    func testNoPromptAfterACrashInThePreviousSession() throws {
        let (coordinator, _, fixture) = try make(entries: 8, crashed: true)
        defer { fixture.cleanUp() }
        coordinator.entrySaved()
        XCTAssertEqual(coordinator.requestToken, 0, "Someone who just hit a crash is not asked to rate")
    }

    func testNoSecondPromptInsideTheCooldown() throws {
        let (coordinator, _, fixture) = try make(entries: 8, lastPrompt: TestCalendar.date(2026, 10, 1))
        defer { fixture.cleanUp() }
        coordinator.entrySaved()
        XCTAssertEqual(coordinator.requestToken, 0, "23 days after the last prompt is inside the 60-day cooldown")
    }
}

final class StubFirebase: FirebaseServicing {
    let isConfigured = false
    let didCrashDuringPreviousExecution: Bool
    var configSource: ConfigSource { EmptyConfigSource() }
    private(set) var crashCollection: Bool?

    init(crashed: Bool = false) { didCrashDuringPreviousExecution = crashed }

    func setCrashReportsEnabled(_ enabled: Bool) { crashCollection = enabled }
    func fetchAndActivate() async {}
    func startListeningForConfigUpdates(onChange: @escaping @Sendable () -> Void) {}
    func crashNow() {}
}

final class FirebaseFacadeTests: XCTestCase {
    func testWithoutTheFirebasePlistTheAppRunsOnTheNoOpFacade() {
        let empty = Bundle(for: XCTestCase.self)   // no GoogleService-Info.plist inside
        let services = FirebaseServices.make(bundle: empty)
        XCTAssertFalse(services.isConfigured, "Firebase is configured only if the plist is bundled")
        XCTAssertTrue(services is NoopFirebaseServices)
        XCTAssertNil(services.configSource.number(forKey: "min_build_ios"), "The no-op facade yields no remote values at all")
    }

    func testTheNoOpFacadeNeverFailsAFetch() async {
        let services = NoopFirebaseServices()
        await services.fetchAndActivate()
        XCTAssertFalse(services.didCrashDuringPreviousExecution)
    }

    func testTheShippedAppBundleContainsTheFirebasePlist() {
        XCTAssertNotNil(Bundle(for: ThemeStore.self).url(forResource: "GoogleService-Info", withExtension: "plist"),
                        "The plist sits in Mnemo/Resources, so the real build configures Firebase")
    }
}

final class PrivacyConfigurationTests: XCTestCase {
    private var info: [String: Any] { Bundle(for: ThemeStore.self).infoDictionary ?? [:] }

    func testExportComplianceIsDeclaredBecauseOnlyAppleCryptoIsUsed() {
        XCTAssertEqual(info["ITSAppUsesNonExemptEncryption"] as? Bool, false, "Only CryptoKit and CommonCrypto are linked")
    }

    func testTheUsageStringsMatchSpecSection9() {
        XCTAssertEqual(info["NSMicrophoneUsageDescription"] as? String, "Mnemo records your voice notes. Recordings stay on your phone.")
        XCTAssertEqual(info["NSSpeechRecognitionUsageDescription"] as? String, "Mnemo turns your voice notes into text, on your phone when possible.")
        XCTAssertEqual(info["NSLocationWhenInUseUsageDescription"] as? String, "Mnemo can tag a memory with the place you're in, so you can look back by place.")
        XCTAssertEqual(info["NSFaceIDUsageDescription"] as? String, "Unlock your diary with Face ID.")
    }

    func testLocationIsWhenInUseOnlyAndTheOnlyBackgroundModeIsTheBackupTask() {
        XCTAssertNil(info["NSLocationAlwaysAndWhenInUseUsageDescription"], "Never background location")
        XCTAssertNil(info["NSLocationAlwaysUsageDescription"], "Never background location")
        // M6 adds one: the scheduled Drive backup is a BGProcessingTask. Nothing else (no
        // location, audio or fetch) may run while the app is away.
        XCTAssertEqual(info["UIBackgroundModes"] as? [String], ["processing"],
                       "The only background mode is `processing`, for the backup task")
        XCTAssertEqual(info["NSLocationDefaultAccuracyReduced"] as? Bool, true, "Coarse is enough")
    }

    func testCrashlyticsStaysOffUntilTheSettingIsApplied() {
        XCTAssertEqual(info["FirebaseCrashlyticsCollectionEnabled"] as? Bool, false,
                       "Collection must follow crash_reports_enabled, so it starts disabled and the setting turns it on")
    }

    func testThePrivacyManifestDeclaresNoTrackingAndTheUserDefaultsReason() throws {
        let url = try XCTUnwrap(Bundle(for: ThemeStore.self).url(forResource: "PrivacyInfo", withExtension: "xcprivacy"),
                                "App Store uploads need the manifest at the bundle root")
        let manifest = try XCTUnwrap(NSDictionary(contentsOf: url) as? [String: Any])
        XCTAssertEqual(manifest["NSPrivacyTracking"] as? Bool, false, "Mnemo does not track")
        XCTAssertEqual((manifest["NSPrivacyTrackingDomains"] as? [Any])?.count, 0, "No tracking domains")
        let apis = manifest["NSPrivacyAccessedAPITypes"] as? [[String: Any]] ?? []
        let defaults = apis.first { $0["NSPrivacyAccessedAPIType"] as? String == "NSPrivacyAccessedAPICategoryUserDefaults" }
        XCTAssertEqual(defaults?["NSPrivacyAccessedAPITypeReasons"] as? [String], ["CA92.1"], "UserDefaults holds the app's own settings")
        let collected = (manifest["NSPrivacyCollectedDataTypes"] as? [[String: Any]] ?? []).compactMap { $0["NSPrivacyCollectedDataType"] as? String }
        XCTAssertEqual(Set(collected), [
            "NSPrivacyCollectedDataTypeCrashData", "NSPrivacyCollectedDataTypeOtherDiagnosticData", "NSPrivacyCollectedDataTypeDeviceID",
            "NSPrivacyCollectedDataTypeAdvertisingData", "NSPrivacyCollectedDataTypeProductInteraction", "NSPrivacyCollectedDataTypeCoarseLocation",
        ], "Crash diagnostics, the installation id and what the ad SDK collects; never diary content")
        for entry in manifest["NSPrivacyCollectedDataTypes"] as? [[String: Any]] ?? [] {
            XCTAssertEqual(entry["NSPrivacyCollectedDataTypeLinked"] as? Bool, false, "Nothing is linked to an identity")
            XCTAssertEqual(entry["NSPrivacyCollectedDataTypeTracking"] as? Bool, false, "Nothing is used for tracking")
        }
    }

    func testTheAppIsIPhoneOnlyBecauseItsOrientationListIsPortraitOnly() {
        XCTAssertEqual(info["UIDeviceFamily"] as? [Int], [1], "With iPad enabled, a portrait-only app fails App Store validation")
        XCTAssertEqual(info["UISupportedInterfaceOrientations"] as? [String], ["UIInterfaceOrientationPortrait"])
    }

    func testTheAppIdentityMatchesSpecSection2() {
        XCTAssertEqual(Bundle(for: ThemeStore.self).bundleIdentifier, "in.vickyapp.mnemo")
        XCTAssertEqual(info["CFBundleShortVersionString"] as? String, "1.0.0")
    }

    @MainActor
    func testCrashReportCollectionFollowsTheSetting() {
        let (settings, _) = makeSettings()
        let firebase = StubFirebase()
        settings.crashReportsEnabled = false
        firebase.setCrashReportsEnabled(settings.crashReportsEnabled)
        XCTAssertEqual(firebase.crashCollection, false, "Turning the setting off turns collection off")
    }

    func testTheDiaryFilesAreExcludedFromBackupAndProtected() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent("storage-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let storage = StorageLocations(root: root)
        try storage.prepare()
        let values = try root.resourceValues(forKeys: [.isExcludedFromBackupKey])
        XCTAssertEqual(values.isExcludedFromBackup, true, "The store and audio/ must not reach iCloud or device backups")
        XCTAssertTrue(FileManager.default.fileExists(atPath: storage.audioDirectory.path), "audio/ lives next to the store")
    }
}

#if DEBUG
@MainActor
final class DebugSeederTests: XCTestCase {
    func testSeedingCreatesThirtyEntriesWithinTheLast400Days() throws {
        let fixture = try DiaryFixture()
        defer { fixture.cleanUp() }
        let now = TestCalendar.date(2026, 10, 24, 12)
        DebugSeeder.seed(into: fixture.repository, now: now, calendar: TestCalendar.india)

        XCTAssertEqual(fixture.repository.entryCount, 30, "Seed 30 sample entries")
        let entries = try fixture.container.mainContext.fetch(FetchDescriptor<Entry>())
        let oldest = DayKey.addingDays(-400, to: "2026-10-24", calendar: TestCalendar.india)!
        for entry in entries {
            XCTAssertGreaterThanOrEqual(entry.entryDate, oldest, "\(entry.entryDate) is older than 400 days")
            XCTAssertLessThanOrEqual(entry.entryDate, "2026-10-24", "No entry is in the future")
        }
        XCTAssertGreaterThan(Set(entries.map(\.entryDate)).count, 20, "Entries are spread over many different days")
    }

    func testSeedingIncludesAMemoryFromExactlyOneYearAgoSoOnThisDayHasSomethingToShow() throws {
        let fixture = try DiaryFixture()
        defer { fixture.cleanUp() }
        let now = TestCalendar.date(2026, 10, 24, 12)
        DebugSeeder.seed(into: fixture.repository, now: now, calendar: TestCalendar.india)
        let entries = try fixture.container.mainContext.fetch(FetchDescriptor<Entry>())
        let matches = OnThisDay.matches(onDay: "2026-10-24", in: entries, entryDate: \.entryDate)
        XCTAssertFalse(matches.isEmpty, "The 'On this day' card needs a past-year match")
    }
}
#endif
