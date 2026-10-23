import Foundation
import SwiftData

/// A diary entry (spec §3). Times are milliseconds since the epoch, UTC, so the
/// same values travel unchanged to Android and into backups.
///
/// The location is stored as flat optional columns rather than a nested struct:
/// it keeps the schema simple to migrate and to read from other tools.
@Model
final class Entry {
    @Attribute(.unique) var id: String
    var createdAt: Int64
    var updatedAt: Int64
    /// The local day the memory belongs to, `yyyy-MM-dd`.
    var entryDate: String
    var title: String?
    var body: String
    var mood: Int?
    var tags: [String]
    var latitude: Double?
    var longitude: Double?
    var accuracyM: Double?
    var placeName: String?
    var locality: String?
    var country: String?
    @Relationship(deleteRule: .cascade, inverse: \AudioClip.entry) var audio: [AudioClip] = []
    /// `"typed"` or `"voice"`; see `EntrySource`.
    var source: String
    var starred: Bool

    init(
        id: String = UUIDv7.generate(),
        createdAt: Int64,
        updatedAt: Int64,
        entryDate: String,
        title: String? = nil,
        body: String = "",
        mood: Int? = nil,
        tags: [String] = [],
        source: EntrySource = .typed,
        starred: Bool = false
    ) {
        self.id = id
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.entryDate = entryDate
        self.title = title
        self.body = body
        self.mood = mood
        self.tags = tags
        self.source = source.rawValue
        self.starred = starred
    }
}

@Model
final class AudioClip {
    @Attribute(.unique) var id: String
    /// A bare file name inside the `audio/` directory. The container's absolute
    /// path changes between installs, so it is never stored.
    var fileName: String
    var durationMs: Int
    var createdAt: Int64
    var entry: Entry?

    init(id: String = UUIDv7.generate(), fileName: String, durationMs: Int, createdAt: Int64) {
        self.id = id
        self.fileName = fileName
        self.durationMs = durationMs
        self.createdAt = createdAt
    }
}

extension Entry {
    var location: EntryLocation? {
        get {
            guard let latitude, let longitude else { return nil }
            return EntryLocation(
                latitude: latitude, longitude: longitude, accuracyM: accuracyM ?? 0,
                placeName: placeName, locality: locality, country: country
            )
        }
        set {
            latitude = newValue?.latitude
            longitude = newValue?.longitude
            accuracyM = newValue?.accuracyM
            placeName = newValue?.placeName
            locality = newValue?.locality
            country = newValue?.country
        }
    }

    var entrySource: EntrySource { EntrySource(rawValue: source) ?? .typed }
    var createdDate: Date { Date(timeIntervalSince1970: Double(createdAt) / 1000) }
    var moodValue: Mood? { Mood(storedValue: mood) }
    var hasAudio: Bool { !audio.isEmpty }

    var clips: [AudioClip] { audio.sorted { $0.createdAt < $1.createdAt } }

    var trimmedTitle: String { (title ?? "").trimmingCharacters(in: .whitespacesAndNewlines) }

    /// The title, or the first line of the body when there is none.
    var headline: String {
        if !trimmedTitle.isEmpty { return trimmedTitle }
        return body.split(whereSeparator: \.isNewline)
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .first(where: { !$0.isEmpty }) ?? ""
    }

    /// Body text for the card's two-line excerpt. When the headline was taken
    /// from the body's first line, the excerpt starts after it.
    var excerpt: String {
        let lines = body.split(whereSeparator: \.isNewline)
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty }
        let rest = trimmedTitle.isEmpty ? Array(lines.dropFirst()) : lines
        return rest.joined(separator: " ")
    }

    /// Everything the search box looks through.
    var searchableText: String {
        [title ?? "", body, tags.joined(separator: " "), placeName ?? "", locality ?? ""].joined(separator: "\n")
    }

    func makeDraft() -> EntryDraft {
        EntryDraft(
            entryDate: entryDate,
            title: title ?? "",
            body: body,
            mood: mood,
            tags: tags,
            location: location,
            audio: clips.map { AudioClipInfo(id: $0.id, fileName: $0.fileName, durationMs: $0.durationMs, createdAt: $0.createdAt) },
            source: entrySource,
            starred: starred
        )
    }
}
