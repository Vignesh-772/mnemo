import Foundation

/// The transcript of one recording, built from the recognizer's results (spec §4.4).
///
/// Since iOS 17 a recognition task can close an utterance at a pause without saying
/// `isFinal`: its next result then holds only the words after the pause. Taking each
/// result as "the transcript so far" would wipe out everything said before the pause,
/// so finished utterances are kept here and only the one in progress is replaced.
struct TranscriptAccumulator: Equatable {
    /// Finished utterances, joined.
    private(set) var committed = ""
    /// The utterance in progress, as last reported.
    private(set) var partial = ""
    private var lastResultAt: Date?

    /// A pause at least this long before a result makes a shorter result a new utterance.
    static let pauseGap: TimeInterval = 1.5

    /// Everything heard so far, finished utterances plus the one in progress.
    var text: String {
        let live = partial.trimmingCharacters(in: .whitespacesAndNewlines)
        return [committed, live].filter { !$0.isEmpty }.joined(separator: " ")
    }

    /// Takes one result. `utteranceEnded` is true when the result carries
    /// `speechRecognitionMetadata`, which the recognizer attaches when it has closed
    /// an utterance.
    mutating func receive(_ result: String?, utteranceEnded: Bool, at now: Date = Date()) {
        let incoming = (result ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !incoming.isEmpty else { return }
        let gap = lastResultAt.map { now.timeIntervalSince($0) } ?? 0
        lastResultAt = now
        if Self.startsNewUtterance(previous: partial, next: incoming, gap: gap) {
            commit()
        }
        partial = incoming
        if utteranceEnded { commit() }
    }

    /// Moves the utterance in progress into the finished text: at a final result, an
    /// error, or the end of the recording.
    mutating func commit() {
        let text = partial.trimmingCharacters(in: .whitespacesAndNewlines)
        partial = ""
        guard !text.isEmpty else { return }
        committed = committed.isEmpty ? text : committed + " " + text
    }

    /// Whether `next` is a fresh utterance rather than a revision of `previous`.
    ///
    /// `speechRecognitionMetadata` is the main signal; this catches results that arrive
    /// without it. It is deliberately conservative, because a wrong "yes" repeats words
    /// in the diary. A revision ("I scream" becoming "ice cream") changes a word or two
    /// but keeps about the same length and the same opening, while the first result
    /// after a pause holds only the first new word or two. So a result counts as new
    /// when it is at least two words shorter and shares at most the first word (many
    /// sentences start with "I"), or when it is shorter after a real pause and is not
    /// just the start of what was there.
    static func startsNewUtterance(previous: String, next: String, gap: TimeInterval) -> Bool {
        let before = words(previous)
        let after = words(next)
        guard !before.isEmpty, !after.isEmpty, after.count < before.count else { return false }
        let shared = zip(before, after).prefix { $0 == $1 }.count
        if before.count >= 3, after.count <= before.count - 2, shared <= 1 { return true }
        return gap >= pauseGap && shared < after.count
    }

    /// Lowercased words without punctuation, so "Today," and "today" match.
    private static func words(_ text: String) -> [String] {
        text.lowercased()
            .components(separatedBy: CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "'")).inverted)
            .filter { !$0.isEmpty }
    }
}
