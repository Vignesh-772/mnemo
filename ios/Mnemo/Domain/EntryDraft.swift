import Foundation

enum EntrySource: String, Sendable {
    case typed, voice
}

/// `{lat, lng, accuracyM, placeName, locality, country}` from spec §3.
struct EntryLocation: Equatable, Sendable {
    var latitude: Double
    var longitude: Double
    var accuracyM: Double
    var placeName: String?
    var locality: String?
    var country: String?

    /// What the chip shows: `placeName · locality`, whichever parts exist.
    var displayName: String {
        let parts = [placeName, locality]
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        // Two parts that say the same thing ("Chennai · Chennai") read as noise.
        var unique: [String] = []
        for part in parts where !unique.contains(where: { $0.caseInsensitiveCompare(part) == .orderedSame }) {
            unique.append(part)
        }
        return unique.isEmpty ? "Current location" : unique.joined(separator: " · ")
    }
}

struct AudioClipInfo: Equatable, Identifiable, Sendable {
    var id: String
    var fileName: String
    var durationMs: Int
    var createdAt: Int64
}

/// The editor's working copy. It is a plain value so that Back can discard it
/// without ever having touched the store.
struct EntryDraft: Equatable {
    var entryDate: String
    var title: String = ""
    var body: String = ""
    var mood: Int?
    var tags: [String] = []
    var location: EntryLocation?
    var audio: [AudioClipInfo] = []
    var source: EntrySource = .typed
    var starred = false

    /// Back saves a non-empty entry and silently discards an empty one. A place or
    /// a date alone is not content: with "tag location automatically" on, the
    /// place is filled in before the person has typed anything.
    var isEmpty: Bool {
        title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && body.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && audio.isEmpty
            && tags.isEmpty
            && mood == nil
    }

    /// The paragraph break used when a transcript is appended to the body.
    mutating func appendParagraph(_ text: String) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let existing = body.trimmingCharacters(in: .whitespacesAndNewlines)
        body = existing.isEmpty ? trimmed : existing + "\n\n" + trimmed
    }
}
