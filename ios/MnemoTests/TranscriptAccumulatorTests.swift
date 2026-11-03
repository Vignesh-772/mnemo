import XCTest
@testable import Mnemo

/// Spec §4.4 "Pauses": what was said before a pause is never replaced by what follows it.
final class TranscriptAccumulatorTests: XCTestCase {
    private let start = Date(timeIntervalSince1970: 1_000_000)

    private func at(_ seconds: TimeInterval) -> Date { start.addingTimeInterval(seconds) }

    func testAResetAfterAPauseKeepsTheWordsSaidBeforeIt() {
        var words = TranscriptAccumulator()
        words.receive("I went to", utteranceEnded: false, at: at(0))
        words.receive("I went to the market today", utteranceEnded: false, at: at(0.4))
        // iOS 17+: the recognizer closes the utterance at the pause, then reports only the new words.
        words.receive("Then", utteranceEnded: false, at: at(2.5))
        words.receive("Then I came home", utteranceEnded: false, at: at(2.9))
        XCTAssertEqual(words.text, "I went to the market today Then I came home", "The sentence before the pause must survive the reset")
    }

    func testAResetWhoseFirstWordIsTheSameStillKeepsTheEarlierSentence() {
        var words = TranscriptAccumulator()
        words.receive("I went to the market today", utteranceEnded: false, at: at(0))
        words.receive("I", utteranceEnded: false, at: at(0.3))
        words.receive("I came home", utteranceEnded: false, at: at(0.6))
        XCTAssertEqual(words.text, "I went to the market today I came home", "Many diary sentences start with \"I\"; that alone is no reason to drop the earlier one")
    }

    func testAShorterResultAfterARealPauseIsANewUtteranceEvenWithTwoSharedWords() {
        var words = TranscriptAccumulator()
        words.receive("I went to the market today", utteranceEnded: false, at: at(0))
        words.receive("I went home", utteranceEnded: false, at: at(3))
        XCTAssertEqual(words.text, "I went to the market today I went home", "After a pause, a shorter result that is not just the old start is new speech")
    }

    func testARevisionOfTheSameUtteranceDoesNotDuplicateWords() {
        var words = TranscriptAccumulator()
        words.receive("I scream", utteranceEnded: false, at: at(0))
        words.receive("Ice cream", utteranceEnded: false, at: at(0.3))
        words.receive("Ice cream for dessert", utteranceEnded: false, at: at(0.6))
        XCTAssertEqual(words.text, "Ice cream for dessert", "A revision replaces the words in progress instead of adding to them")
    }

    func testARevisionThatDropsATrailingWordIsNotANewUtterance() {
        var words = TranscriptAccumulator()
        words.receive("We walked by the sea and", utteranceEnded: false, at: at(0))
        words.receive("We walked by the sea", utteranceEnded: false, at: at(0.3))
        XCTAssertEqual(words.text, "We walked by the sea", "Same opening words: still the same utterance")
    }

    func testAResultWithMetadataCommitsItsUtterance() {
        var words = TranscriptAccumulator()
        words.receive("Hello there", utteranceEnded: true, at: at(0))
        words.receive("Hello", utteranceEnded: false, at: at(0.2))
        XCTAssertEqual(words.committed, "Hello there", "Metadata marks the end of an utterance, so it is kept")
        XCTAssertEqual(words.text, "Hello there Hello", "What follows is a new utterance, even if it repeats a word")
    }

    func testAFinalResultIsCommittedByTheRecorder() {
        var words = TranscriptAccumulator()
        words.receive("First part", utteranceEnded: false, at: at(0))
        words.commit()
        words.receive("Second part", utteranceEnded: false, at: at(10))
        XCTAssertEqual(words.text, "First part Second part", "A committed utterance stays when a new task starts from scratch")
    }

    func testEmptyResultsAreIgnored() {
        var words = TranscriptAccumulator()
        words.receive("Keep this", utteranceEnded: false, at: at(0))
        words.receive("", utteranceEnded: false, at: at(5))
        words.receive(nil, utteranceEnded: false, at: at(6))
        words.receive("   ", utteranceEnded: true, at: at(7))
        XCTAssertEqual(words.text, "Keep this", "An empty result neither replaces nor commits anything")
        words.commit()
        words.commit()
        XCTAssertEqual(words.text, "Keep this", "Committing twice does not duplicate")
    }

    func testCaseAndPunctuationDoNotMakeARevisionLookNew() {
        XCTAssertFalse(
            TranscriptAccumulator.startsNewUtterance(previous: "today, we went out", next: "Today we", gap: 0.2),
            "\"Today,\" and \"Today\" are the same word"
        )
    }
}
