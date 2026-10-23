import Foundation
import SwiftData

/// All writes to the diary go through here, so the rules that span models and
/// files (a deleted entry takes its audio files with it) live in one place.
@MainActor
final class EntryRepository {
    let context: ModelContext
    let audio: AudioStore
    private let now: () -> Date

    /// Called after every save or delete, so reminders can re-plan.
    var onDiaryChanged: (() -> Void)?

    init(context: ModelContext, audio: AudioStore, now: @escaping () -> Date = Date.init) {
        self.context = context
        self.audio = audio
        self.now = now
    }

    var entryCount: Int {
        (try? context.fetchCount(FetchDescriptor<Entry>())) ?? 0
    }

    func entry(id: String) -> Entry? {
        var descriptor = FetchDescriptor<Entry>(predicate: #Predicate { $0.id == id })
        descriptor.fetchLimit = 1
        return try? context.fetch(descriptor).first
    }

    /// How many entries each local day holds, for reminder planning.
    func entryCountByDay() -> [String: Int] {
        var descriptor = FetchDescriptor<Entry>()
        descriptor.propertiesToFetch = [\.entryDate]
        let entries = (try? context.fetch(descriptor)) ?? []
        return entries.reduce(into: [:]) { $0[$1.entryDate, default: 0] += 1 }
    }

    /// Saves a draft as a new entry, or onto the entry `id` when editing.
    @discardableResult
    func save(_ draft: EntryDraft, editing id: String? = nil) throws -> Entry {
        let nowMs = Self.millis(now())
        let entry: Entry
        if let id, let existing = self.entry(id: id) {
            entry = existing
        } else {
            entry = Entry(createdAt: nowMs, updatedAt: nowMs, entryDate: draft.entryDate)
            context.insert(entry)
        }

        entry.updatedAt = nowMs
        entry.entryDate = draft.entryDate
        let title = draft.title.trimmingCharacters(in: .whitespacesAndNewlines)
        entry.title = title.isEmpty ? nil : title
        entry.body = draft.body.trimmingCharacters(in: .whitespacesAndNewlines)
        entry.mood = draft.mood
        entry.tags = draft.tags
        entry.location = draft.location
        entry.source = draft.source.rawValue
        entry.starred = draft.starred
        syncAudio(of: entry, with: draft.audio)

        try context.save()
        onDiaryChanged?()
        return entry
    }

    /// Clips dropped from the draft lose their files; new ones get a row.
    private func syncAudio(of entry: Entry, with clips: [AudioClipInfo]) {
        let keptIDs = Set(clips.map(\.id))
        for clip in entry.audio where !keptIDs.contains(clip.id) {
            audio.delete(fileName: clip.fileName)
            context.delete(clip)
        }
        let existingIDs = Set(entry.audio.map(\.id))
        for info in clips where !existingIDs.contains(info.id) {
            let clip = AudioClip(id: info.id, fileName: info.fileName, durationMs: info.durationMs, createdAt: info.createdAt)
            clip.entry = entry
            context.insert(clip)
        }
    }

    func setStarred(_ starred: Bool, for entry: Entry) {
        entry.starred = starred
        entry.updatedAt = Self.millis(now())
        try? context.save()
    }

    func delete(id: String) {
        if let entry = entry(id: id) { delete(entry) }
    }

    /// Deleting an entry deletes its audio files (spec §3).
    func delete(_ entry: Entry) {
        for clip in entry.audio { audio.delete(fileName: clip.fileName) }
        context.delete(entry)
        try? context.save()
        onDiaryChanged?()
    }

    func deleteAll() {
        let all = (try? context.fetch(FetchDescriptor<Entry>())) ?? []
        for entry in all {
            for clip in entry.audio { audio.delete(fileName: clip.fileName) }
            context.delete(entry)
        }
        try? context.save()
        onDiaryChanged?()
    }

    static func millis(_ date: Date) -> Int64 {
        Int64((date.timeIntervalSince1970 * 1000).rounded())
    }
}
