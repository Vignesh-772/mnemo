import Foundation

/// What to do with a finished recording. Nothing is ever lost: when there is no
/// usable transcript, the audio is kept whatever the toggle said, and the body
/// gets a "Voice note" placeholder so the entry is not blank.
struct VoiceOutcome: Equatable {
    static let placeholderText = "Voice note"
    /// Anything shorter than this with no words is a stray tap, not a memory.
    static let minimumUsefulDurationMs = 1_000

    /// Text to append to the body as a new paragraph, if any.
    var textToAppend: String?
    var attachAudio: Bool

    static func resolve(transcript: String, keepAudioRequested: Bool, durationMs: Int, hasAudio: Bool) -> VoiceOutcome {
        let words = transcript.trimmingCharacters(in: .whitespacesAndNewlines)
        if !words.isEmpty {
            return VoiceOutcome(textToAppend: words, attachAudio: keepAudioRequested && hasAudio)
        }
        guard hasAudio, durationMs >= minimumUsefulDurationMs else {
            return VoiceOutcome(textToAppend: nil, attachAudio: false)
        }
        return VoiceOutcome(textToAppend: placeholderText, attachAudio: true)
    }
}

/// Recording length limits, in seconds (spec §4.4). Pro raises the limit in M5.
enum RecordingLimit {
    static let free: TimeInterval = 3 * 60
    static let pro: TimeInterval = 30 * 60
}
