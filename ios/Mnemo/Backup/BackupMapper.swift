import Foundation
import SwiftData

struct MergeSummary: Equatable {
    var added = 0
    var updated = 0
    /// Entries already here with the same or a newer `updatedAt`, left as they were.
    var kept = 0
}

/// Between the diary in SwiftData and the backup's JSON model.
@MainActor
enum BackupMapper {
    // MARK: Out

    static func snapshot(from context: ModelContext, settings: SettingsStore, audio: AudioStore) throws -> BackupSnapshot {
        let entries = try context.fetch(FetchDescriptor<Entry>(sortBy: [SortDescriptor(\.createdAt), SortDescriptor(\.id)]))
        var files: [String: URL] = [:]
        for entry in entries {
            for clip in entry.audio where audio.exists(fileName: clip.fileName) {
                files[clip.id] = audio.url(for: clip.fileName)
            }
        }
        return BackupSnapshot(document: document(entries: entries, settings: settings), audioFiles: files)
    }

    static func document(entries: [Entry], settings: SettingsStore) -> BackupDocument {
        BackupDocument(
            entries: entries.map(backupEntry(from:)),
            settings: BackupSettings(
                themeID: settings.themeID,
                fontID: settings.fontID,
                appearance: settings.appearance.rawValue,
                reminderEnabled: settings.reminderEnabled,
                reminderTime: settings.reminderTime.string,
                onThisDayEnabled: settings.onThisDayEnabled
            )
        )
    }

    private static func backupEntry(from entry: Entry) -> BackupEntry {
        BackupEntry(
            id: entry.id, createdAt: entry.createdAt, updatedAt: entry.updatedAt, entryDate: entry.entryDate,
            title: entry.title, body: entry.body, mood: entry.mood, tags: entry.tags,
            location: entry.location.map {
                BackupEntry.Location(
                    lat: $0.latitude, lng: $0.longitude, accuracyM: $0.accuracyM,
                    placeName: $0.placeName, locality: $0.locality, country: $0.country
                )
            },
            audio: entry.clips.map {
                BackupEntry.Clip(id: $0.id, fileName: $0.fileName, durationMs: $0.durationMs, createdAt: $0.createdAt)
            },
            source: entry.source, starred: entry.starred
        )
    }

    // MARK: In

    /// Merges a restored backup into the diary by entry id: an entry that is new is added, and
    /// one that exists is replaced only when the backup's `updatedAt` is newer. One save at the
    /// end, so a failure part-way leaves the diary as it was.
    @discardableResult
    static func merge(_ document: BackupDocument, into context: ModelContext, audio: AudioStore) throws -> MergeSummary {
        let existing = try context.fetch(FetchDescriptor<Entry>())
        var byID = Dictionary(existing.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        // Which entry owns each clip, so a clip id is never claimed by two entries.
        var clipOwners: [String: String] = [:]
        for entry in existing { for clip in entry.audio { clipOwners[clip.id] = entry.id } }
        var summary = MergeSummary()

        for incoming in document.entries where isUsable(incoming.id) {
            if let local = byID[incoming.id] {
                guard incoming.updatedAt > local.updatedAt else { summary.kept += 1; continue }
                copy(incoming, onto: local, context: context, audio: audio, clipOwners: &clipOwners)
                summary.updated += 1
            } else {
                let entry = Entry(id: incoming.id, createdAt: incoming.createdAt, updatedAt: incoming.updatedAt, entryDate: incoming.entryDate)
                context.insert(entry)
                copy(incoming, onto: entry, context: context, audio: audio, clipOwners: &clipOwners)
                byID[incoming.id] = entry
                summary.added += 1
            }
        }
        try context.save()
        return summary
    }

    private static func copy(
        _ incoming: BackupEntry, onto entry: Entry, context: ModelContext, audio: AudioStore,
        clipOwners: inout [String: String]
    ) {
        entry.createdAt = incoming.createdAt
        entry.updatedAt = incoming.updatedAt
        entry.entryDate = DayKey.parts(of: incoming.entryDate) != nil
            ? incoming.entryDate
            : DayKey.string(from: Date(timeIntervalSince1970: Double(incoming.createdAt) / 1000))
        entry.title = incoming.title
        entry.body = incoming.body
        entry.mood = incoming.mood.flatMap { (1...5).contains($0) ? $0 : nil }
        entry.tags = incoming.tags
        entry.location = incoming.location.map {
            EntryLocation(
                latitude: $0.lat, longitude: $0.lng, accuracyM: $0.accuracyM,
                placeName: $0.placeName, locality: $0.locality, country: $0.country
            )
        }
        entry.source = EntrySource(rawValue: incoming.source)?.rawValue ?? EntrySource.typed.rawValue
        entry.starred = incoming.starred
        reconcileClips(of: entry, with: incoming.audio, context: context, audio: audio, clipOwners: &clipOwners)
    }

    /// The entry takes the backup's clips. Rows are added for clips not here yet (their audio
    /// files come later, on demand), and a clip the backup no longer has loses its row and file.
    private static func reconcileClips(
        of entry: Entry, with clips: [BackupEntry.Clip], context: ModelContext, audio: AudioStore,
        clipOwners: inout [String: String]
    ) {
        let usable = clips.filter { isUsable($0.id) && BackupFiles.isSafeClipID($0.id) }
        let keep = Set(usable.map(\.id))
        for clip in entry.audio where !keep.contains(clip.id) {
            audio.delete(fileName: clip.fileName)
            clipOwners[clip.id] = nil
            context.delete(clip)
        }
        for info in usable {
            if let row = entry.audio.first(where: { $0.id == info.id }) {
                row.durationMs = info.durationMs
                row.createdAt = info.createdAt
            } else if clipOwners[info.id] == nil {
                let row = AudioClip(
                    id: info.id, fileName: safeFileName(for: info), durationMs: info.durationMs, createdAt: info.createdAt
                )
                row.entry = entry
                context.insert(row)
                clipOwners[info.id] = entry.id
            }
        }
    }

    /// A clip's file name is used to build a path, so only a bare name is accepted from a backup.
    static func safeFileName(for clip: BackupEntry.Clip) -> String {
        let name = clip.fileName
        let bare = !name.isEmpty && name.count <= 128 && !name.contains("/") && !name.contains("\\") && !name.hasPrefix(".")
        return bare ? name : "\(clip.id).m4a"
    }

    private static func isUsable(_ id: String) -> Bool {
        !id.isEmpty && id.count <= 64
    }

    // MARK: Settings

    /// Puts the backup's settings back. Each is optional, so a backup without one leaves it alone.
    /// A reminder is switched on only when the caller says notifications are allowed on this
    /// phone, because the setting alone would promise reminders that iOS would never deliver.
    static func apply(_ settings: BackupSettings, to store: SettingsStore, allowReminders: Bool) {
        if let id = settings.themeID, !id.isEmpty { store.themeID = id }
        if let id = settings.fontID, !id.isEmpty { store.fontID = id }
        if let raw = settings.appearance, let appearance = Appearance(rawValue: raw) { store.appearance = appearance }
        if let time = settings.reminderTime.flatMap(TimeOfDay.init(string:)) { store.reminderTime = time }
        if let on = settings.onThisDayEnabled { store.onThisDayEnabled = on }
        if let on = settings.reminderEnabled {
            if !on { store.reminderEnabled = false } else if allowReminders { store.reminderEnabled = true }
        }
    }
}
