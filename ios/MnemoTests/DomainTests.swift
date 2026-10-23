import XCTest
@testable import Mnemo

final class DayKeyTests: XCTestCase {
    func testADayKeyIsTheLocalDateWrittenYearMonthDay() {
        XCTAssertEqual(DayKey.string(from: TestCalendar.date(2026, 3, 5, 9), calendar: TestCalendar.india), "2026-03-05", "Zero-padded yyyy-MM-dd")
    }

    func testTheLocalDayDecidesTheKeyNotUTC() {
        // 00:30 on the 25th in India is still the 24th in UTC.
        let justAfterMidnight = TestCalendar.date(2026, 10, 25, 0, 30)
        XCTAssertEqual(DayKey.string(from: justAfterMidnight, calendar: TestCalendar.india), "2026-10-25", "A memory belongs to the local day")
    }

    func testKeysUseGregorianYearsWhateverCalendarThePersonHas() {
        var buddhist = Calendar(identifier: .buddhist)
        buddhist.timeZone = TestCalendar.india.timeZone
        XCTAssertEqual(DayKey.string(from: TestCalendar.date(2026, 10, 24, 12), calendar: buddhist), "2026-10-24", "Not 2569")
    }

    func testKeysParseAndRejectMalformedInput() {
        XCTAssertEqual(DayKey.parts(of: "2026-10-24")?.month, 10)
        XCTAssertNil(DayKey.parts(of: "2026-13-01"), "Month 13 is invalid")
        XCTAssertNil(DayKey.parts(of: "26-1-1"), "Short fields are invalid")
        XCTAssertNil(DayKey.parts(of: "2026/10/24"), "Wrong separator is invalid")
        XCTAssertNil(DayKey.parts(of: ""), "Empty is invalid")
    }

    func testAddingDaysCrossesMonthAndYearBoundaries() {
        XCTAssertEqual(DayKey.addingDays(1, to: "2026-10-31", calendar: TestCalendar.india), "2026-11-01")
        XCTAssertEqual(DayKey.addingDays(-1, to: "2026-01-01", calendar: TestCalendar.india), "2025-12-31")
        XCTAssertEqual(DayKey.addingDays(1, to: "2028-02-28", calendar: TestCalendar.india), "2028-02-29", "Leap day exists in 2028")
    }
}

final class UUIDv7Tests: XCTestCase {
    func testAnIdIsAVersion7UUIDWithTheRFCVariant() throws {
        let id = UUIDv7.generate()
        XCTAssertNotNil(UUID(uuidString: id), "It must be a valid UUID string")
        let parts = id.split(separator: "-")
        XCTAssertEqual(parts.map(\.count), [8, 4, 4, 4, 12], "8-4-4-4-12 layout")
        XCTAssertEqual(parts[2].first, "7", "Version nibble is 7")
        XCTAssertTrue("89ab".contains(try XCTUnwrap(parts[3].first)), "Variant bits are 10xx")
        XCTAssertEqual(id, id.lowercased(), "Lowercase hex")
    }

    func testTheFirst48BitsAreTheUnixTimeInMilliseconds() throws {
        let date = Date(timeIntervalSince1970: 1_761_300_000.5)
        let id = UUIDv7.generate(at: date)
        let hex = id.replacingOccurrences(of: "-", with: "").prefix(12)
        let millis = try XCTUnwrap(UInt64(hex, radix: 16))
        XCTAssertEqual(millis, 1_761_300_000_500, "The timestamp prefix is what makes ids sort by creation time")
    }

    func testIdsSortByCreationTime() {
        let early = UUIDv7.generate(at: Date(timeIntervalSince1970: 1_700_000_000))
        let late = UUIDv7.generate(at: Date(timeIntervalSince1970: 1_800_000_000))
        XCTAssertLessThan(early, late, "A later timestamp sorts later as a string")
    }

    func testTwoIdsFromTheSameMillisecondDiffer() {
        let date = Date(timeIntervalSince1970: 1_761_300_000)
        XCTAssertNotEqual(UUIDv7.generate(at: date), UUIDv7.generate(at: date), "Random bits keep ids unique")
    }
}

final class TagNormalizerTests: XCTestCase {
    func testTagsAreLowercaseWithoutAHash() {
        XCTAssertEqual(TagNormalizer.normalize("#Beach"), "beach", "No #, lowercase")
        XCTAssertEqual(TagNormalizer.normalize("##Family"), "family", "Several hashes are all removed")
        XCTAssertNil(TagNormalizer.normalize("#"), "A bare # is not a tag")
        XCTAssertNil(TagNormalizer.normalize("   "), "Blank is not a tag")
    }

    func testTypedInputSplitsOnSpacesAndCommasWithoutDuplicates() {
        let tags = TagNormalizer.parse("beach, #Sunset family  beach", existing: ["family"])
        XCTAssertEqual(tags, ["beach", "sunset"], "Split like hashtags; skip tags already present and repeats")
    }

    func testVeryLongTagsAreCapped() {
        XCTAssertEqual(TagNormalizer.normalize(String(repeating: "a", count: 200))?.count, TagNormalizer.maxLength)
    }
}

final class EntryDraftTests: XCTestCase {
    func testAnUntouchedDraftIsEmpty() {
        XCTAssertTrue(EntryDraft(entryDate: "2026-10-24").isEmpty, "Back must silently discard an empty entry")
    }

    func testAPlaceOrDateAloneIsNotContent() {
        var draft = EntryDraft(entryDate: "2020-01-01")
        draft.location = EntryLocation(latitude: 1, longitude: 1, accuracyM: 1, placeName: "Somewhere", locality: nil, country: nil)
        XCTAssertTrue(draft.isEmpty, "With auto location on, the place is filled in before anything is typed")
    }

    func testWhitespaceOnlyTextIsStillEmpty() {
        var draft = EntryDraft(entryDate: "2026-10-24")
        draft.title = "  "
        draft.body = "\n \n"
        XCTAssertTrue(draft.isEmpty, "Blank space is not a memory")
    }

    func testAnyRealContentMakesADraftNonEmpty() {
        var withBody = EntryDraft(entryDate: "x"); withBody.body = "hi"
        var withTitle = EntryDraft(entryDate: "x"); withTitle.title = "hi"
        var withMood = EntryDraft(entryDate: "x"); withMood.mood = 3
        var withTag = EntryDraft(entryDate: "x"); withTag.tags = ["a"]
        var withAudio = EntryDraft(entryDate: "x"); withAudio.audio = [AudioClipInfo(id: "1", fileName: "a.m4a", durationMs: 1, createdAt: 0)]
        for (name, draft) in [("body", withBody), ("title", withTitle), ("mood", withMood), ("tag", withTag), ("audio", withAudio)] {
            XCTAssertFalse(draft.isEmpty, "A draft with \(name) must be saved by Back")
        }
    }

    func testAppendingATranscriptStartsANewParagraph() {
        var draft = EntryDraft(entryDate: "x")
        draft.body = "First thought."
        draft.appendParagraph("Spoken thought.")
        XCTAssertEqual(draft.body, "First thought.\n\nSpoken thought.", "Stop appends the transcript as a new paragraph")
    }

    func testAppendingToAnEmptyBodyAddsNoLeadingBreak() {
        var draft = EntryDraft(entryDate: "x")
        draft.appendParagraph("  Only words  ")
        XCTAssertEqual(draft.body, "Only words")
        draft.appendParagraph("   ")
        XCTAssertEqual(draft.body, "Only words", "Blank text appends nothing")
    }

    func testThePlaceChipReadsPlaceNameDotLocality() {
        let full = EntryLocation(latitude: 0, longitude: 0, accuracyM: 0, placeName: "Marina Beach", locality: "Chennai", country: "India")
        XCTAssertEqual(full.displayName, "Marina Beach · Chennai")
        let onlyLocality = EntryLocation(latitude: 0, longitude: 0, accuracyM: 0, placeName: nil, locality: "Chennai", country: nil)
        XCTAssertEqual(onlyLocality.displayName, "Chennai")
        let same = EntryLocation(latitude: 0, longitude: 0, accuracyM: 0, placeName: "Chennai", locality: "chennai", country: nil)
        XCTAssertEqual(same.displayName, "Chennai", "A repeated name is shown once")
        let none = EntryLocation(latitude: 0, longitude: 0, accuracyM: 0, placeName: nil, locality: nil, country: nil)
        XCTAssertEqual(none.displayName, "Current location", "Coordinates with no name still get a label")
    }
}

final class VoiceOutcomeTests: XCTestCase {
    func testAGoodTranscriptIsAppendedAndAudioIsKeptOnlyWhenAsked() {
        let keep = VoiceOutcome.resolve(transcript: "I walked by the sea", keepAudioRequested: true, durationMs: 8_000, hasAudio: true)
        XCTAssertEqual(keep.textToAppend, "I walked by the sea")
        XCTAssertTrue(keep.attachAudio, "Keep recording is on, so the clip is attached")
        let drop = VoiceOutcome.resolve(transcript: "I walked by the sea", keepAudioRequested: false, durationMs: 8_000, hasAudio: true)
        XCTAssertFalse(drop.attachAudio, "Keep recording is off, so only the words are kept")
    }

    func testNothingIsEverLostWhenTranscriptionFailsTheAudioIsKeptRegardlessOfTheToggle() {
        let outcome = VoiceOutcome.resolve(transcript: "", keepAudioRequested: false, durationMs: 12_000, hasAudio: true)
        XCTAssertTrue(outcome.attachAudio, "No transcript: keep the audio even though the toggle is off")
        XCTAssertEqual(outcome.textToAppend, "Voice note", "And put 'Voice note' in the body")
    }

    func testAWhitespaceTranscriptCountsAsNoTranscript() {
        let outcome = VoiceOutcome.resolve(transcript: "  \n ", keepAudioRequested: false, durationMs: 5_000, hasAudio: true)
        XCTAssertTrue(outcome.attachAudio, "Blank is a failed transcript")
    }

    func testAStrayTapWithNoWordsAndNoLengthLeavesNothingBehind() {
        let outcome = VoiceOutcome.resolve(transcript: "", keepAudioRequested: true, durationMs: 300, hasAudio: true)
        XCTAssertNil(outcome.textToAppend, "A sub-second tap is not a memory")
        XCTAssertFalse(outcome.attachAudio)
    }

    func testWordsWithoutAudioStillReachTheBody() {
        let outcome = VoiceOutcome.resolve(transcript: "Dictated", keepAudioRequested: true, durationMs: 4_000, hasAudio: false)
        XCTAssertEqual(outcome.textToAppend, "Dictated", "If the file could not be written, the words must still be kept")
        XCTAssertFalse(outcome.attachAudio, "There is no file to attach")
    }

    func testTheFreeRecordingLimitIsThreeMinutesAndProThirty() {
        XCTAssertEqual(RecordingLimit.free, 180, "Free: 3 minutes")
        XCTAssertEqual(RecordingLimit.pro, 1_800, "Pro: 30 minutes (M5)")
    }
}

final class AppConfigTests: XCTestCase {
    func testWithNoSourceEveryKeyIsItsSpecDefault() {
        let config = AppConfig(source: nil)
        XCTAssertEqual(config.minBuildIOS, 0, "min_build_ios")
        XCTAssertEqual(config.recommendedBuildIOS, 0, "recommended_build_ios")
        XCTAssertEqual(config.updateMessage, "", "update_message")
        XCTAssertEqual(config.reviewMinEntries, 5, "review_min_entries")
        XCTAssertEqual(config.reviewMinDays, 3, "review_min_days")
        XCTAssertEqual(config.reviewCooldownDays, 60, "review_cooldown_days")
        XCTAssertFalse(config.paywallEnabled, "paywall_enabled")
        XCTAssertFalse(config.adsEnabled, "ads_enabled")
        XCTAssertEqual(config.adsFeedInterval, 8, "ads_feed_interval")
        XCTAssertEqual(config.adsGraceDays, 3, "ads_grace_days")
        XCTAssertFalse(config.insightsEnabled, "insights_enabled")
        XCTAssertEqual(config.reminderMessages, ReminderPlanner.fallbackMessages, "reminder_messages")
    }

    func testAnEmptySourceLeavesTheDefaultsInForce() {
        XCTAssertEqual(AppConfig(source: DictionaryConfigSource()), AppConfig.default, "A missing config must not change any behaviour")
    }

    func testRemoteValuesOverrideTheDefaults() {
        let config = AppConfig(source: DictionaryConfigSource(values: [
            "min_build_ios": NSNumber(value: 12), "recommended_build_ios": NSNumber(value: 15),
            "update_message": "  Please update  ", "review_min_entries": NSNumber(value: 9),
            "paywall_enabled": true,
            "reminder_messages": "[\"One\",\"Two\"]",
        ]))
        XCTAssertEqual(config.minBuildIOS, 12)
        XCTAssertEqual(config.recommendedBuildIOS, 15)
        XCTAssertEqual(config.updateMessage, "Please update", "The message is trimmed")
        XCTAssertEqual(config.reviewMinEntries, 9)
        XCTAssertTrue(config.paywallEnabled)
        XCTAssertEqual(config.reminderMessages, ["One", "Two"])
    }

    func testBrokenValuesFallBackToTheDefaultInsteadOfBreakingAnything() {
        let config = AppConfig(source: DictionaryConfigSource(values: [
            "min_build_ios": NSNumber(value: -5),
            "review_min_days": NSNumber(value: Double.nan),
            "reminder_messages": "this is not json",
            "ads_feed_interval": NSNumber(value: 1e12),
        ]))
        XCTAssertEqual(config.minBuildIOS, 0, "A negative minimum must never force an update")
        XCTAssertEqual(config.reviewMinDays, 3, "NaN falls back to the default")
        XCTAssertEqual(config.reminderMessages, ReminderPlanner.fallbackMessages, "Broken JSON falls back to the built-in list")
        XCTAssertEqual(config.adsFeedInterval, 8, "An absurd number falls back")
    }

    func testAnEmptyOrBlankMessageListFallsBack() {
        for json in ["[]", "[\"\", \"  \"]"] {
            let config = AppConfig(source: DictionaryConfigSource(values: ["reminder_messages": json]))
            XCTAssertEqual(config.reminderMessages, ReminderPlanner.fallbackMessages, "'\(json)' has no usable message")
        }
    }

    func testTheDefaultsDictionaryCoversEveryKeyOfSpecSection6() {
        let expected: Set<String> = [
            "min_version_android", "recommended_version_android", "min_build_ios", "recommended_build_ios", "update_message",
            "review_min_entries", "review_min_days", "review_cooldown_days", "paywall_enabled", "ads_enabled",
            "ads_feed_interval", "ads_grace_days", "insights_enabled", "reminder_messages",
        ]
        XCTAssertEqual(Set(AppConfig.defaultValues.keys), expected, "The in-app defaults equal the table in spec §6")
    }

    func testTheDefaultReminderMessagesRoundTripAsJSON() throws {
        let json = try XCTUnwrap(AppConfig.defaultValues["reminder_messages"] as? String)
        let decoded = try JSONDecoder().decode([String].self, from: Data(json.utf8))
        XCTAssertEqual(decoded, ReminderPlanner.fallbackMessages)
    }

    func testTheReviewConfigCarriesTheThreeThresholds() {
        XCTAssertEqual(AppConfig.default.reviewConfig, ReviewConfig(minEntries: 5, minDays: 3, cooldownDays: 60))
    }
}

final class StoreLinksTests: XCTestCase {
    func testTheUpdateLinkOpensTheAppStoreListingForTheAppleID() {
        XCTAssertEqual(
            StoreLinks.update(appStoreID: "6826364676").absoluteString,
            "itms-apps://apps.apple.com/app/id6826364676",
            "The forced and soft update screens open the listing"
        )
    }

    func testTheRateLinkOpensTheReviewPageOfTheListing() {
        XCTAssertEqual(
            StoreLinks.review(appStoreID: "6826364676").absoluteString,
            "itms-apps://apps.apple.com/app/id6826364676?action=write-review",
            "Rate Mnemo opens the review page"
        )
    }

    func testAnEmptyOrInvalidIDFallsBackToAppStoreSearch() {
        for id in ["", "  ", "abc", "12 34"] {
            let url = StoreLinks.update(appStoreID: id).absoluteString
            XCTAssertTrue(url.hasPrefix("itms-apps://search.itunes.apple.com"), "'\(id)' must fall back to search, got \(url)")
            XCTAssertTrue(url.contains("Mnemo"), "The search is for Mnemo")
        }
    }

    func testThePrivacyPolicyURLIsTheHostedPage() {
        XCTAssertEqual(StoreLinks.privacyPolicy.absoluteString, "https://mnemo-vickyapp.web.app/privacy")
    }

    func testTheBundledInfoPlistCarriesTheAppleIDTheUpdateScreenReads() {
        let id = Bundle(for: ThemeStore.self).object(forInfoDictionaryKey: "MnemoAppStoreID") as? String
        XCTAssertEqual(id, "6826364676", "Info.plist MnemoAppStoreID drives the update links")
    }
}

final class MoodTests: XCTestCase {
    func testMoodsMapToTheFiveStoredValuesOfTheSpec() {
        XCTAssertEqual(Mood.great.rawValue, 5)
        XCTAssertEqual(Mood.good.rawValue, 4)
        XCTAssertEqual(Mood.okay.rawValue, 3)
        XCTAssertEqual(Mood.low.rawValue, 2)
        XCTAssertEqual(Mood.bad.rawValue, 1)
        XCTAssertEqual(Mood.displayOrder.map(\.emoji), ["😄", "🙂", "😐", "😔", "😢"], "5 great to 1 bad")
    }

    func testMoodIsSpokenAsTextBecauseTheEmojiIsDecorative() {
        XCTAssertEqual(Mood.good.accessibilityText, "Mood: good")
    }

    func testOutOfRangeStoredMoodsAreIgnored() {
        XCTAssertNil(Mood(storedValue: 0))
        XCTAssertNil(Mood(storedValue: 6))
        XCTAssertNil(Mood(storedValue: nil))
        XCTAssertEqual(Mood(storedValue: 3), .okay)
    }

    func testACalendarDayTakesTheRoundedAverageMoodOfItsEntries() {
        XCTAssertEqual(Mood.dayAverage(of: [5, 4]), .great, "4.5 rounds up")
        XCTAssertEqual(Mood.dayAverage(of: [1, 2, nil]), .low, "Entries without a mood are ignored: 1.5 rounds to 2")
        XCTAssertNil(Mood.dayAverage(of: [nil, nil]), "No moods means a neutral dot")
    }
}

final class FormattersTests: XCTestCase {
    func testTheTimelineHeadersSayTodayAndYesterday() {
        let now = TestCalendar.date(2026, 10, 24, 12)
        XCTAssertEqual(Formatters.dayHeading(for: "2026-10-24", now: now, calendar: TestCalendar.india), "Today")
        XCTAssertEqual(Formatters.dayHeading(for: "2026-10-23", now: now, calendar: TestCalendar.india), "Yesterday")
    }

    func testOlderHeadersShowTheWeekdayAndDateAndTheYearOnlyWhenItDiffers() {
        let now = TestCalendar.date(2026, 10, 24, 12)
        let sameYear = Formatters.dayHeading(for: "2026-10-16", now: now, calendar: TestCalendar.india)
        XCTAssertFalse(sameYear.contains("2026"), "This year's headers drop the year: \(sameYear)")
        XCTAssertTrue(sameYear.contains("16"), "The day number is shown: \(sameYear)")
        let earlier = Formatters.dayHeading(for: "2025-10-16", now: now, calendar: TestCalendar.india)
        XCTAssertTrue(earlier.contains("2025"), "A past year is shown: \(earlier)")
    }

    func testClipLengthsReadAsMinutesAndSeconds() {
        XCTAssertEqual(Formatters.duration(milliseconds: 65_000), "1:05")
        XCTAssertEqual(Formatters.duration(milliseconds: 0), "0:00")
        XCTAssertEqual(Formatters.duration(seconds: 180), "3:00")
        XCTAssertEqual(Formatters.duration(seconds: -4), "0:00", "Never negative")
    }
}

final class SpeechLocalesTests: XCTestCase {
    func testTheFourSpecLanguagesComeFirstWhenTheRecognizerSupportsThem() {
        let all = ["fr_FR", "ta_IN", "en_GB", "hi_IN", "en_US", "en_IN", "de_DE"]
        let ids = SpeechLocales.supported(identifiers: all, displayLocale: Locale(identifier: "en_US")).map(\.identifier)
        XCTAssertEqual(Array(ids.prefix(4)), ["en-IN", "en-US", "ta-IN", "hi-IN"], "en-IN, en-US, ta-IN and hi-IN lead the list")
        XCTAssertEqual(Set(ids), ["en-IN", "en-US", "ta-IN", "hi-IN", "fr-FR", "en-GB", "de-DE"], "Everything else follows")
    }

    func testPreferredLanguagesAreOnlyListedWhenAvailable() {
        let ids = SpeechLocales.supported(identifiers: ["en_US", "fr_FR"], displayLocale: Locale(identifier: "en_US")).map(\.identifier)
        XCTAssertEqual(ids.first, "en-US")
        XCTAssertFalse(ids.contains("ta-IN"), "ta-IN is not offered when the recognizer lacks it")
    }

    func testIdentifiersAreNormalisedToDashes() {
        XCTAssertEqual(SpeechLocales.normalized("en_IN"), "en-IN")
    }

    func testTheRecognizerListOnThisDeviceIncludesEnglishUS() {
        XCTAssertTrue(SpeechLocales.supported().contains { $0.identifier == "en-US" }, "The real list must offer en-US")
    }
}
