import CoreTransferable
import Foundation
import SwiftData
import UniformTypeIdentifiers

/// Builds the plain-text export of the diary ("Export as text", always free).
enum ExportBuilder {
    /// One entry as shareable text, used by the detail screen's share button.
    @MainActor
    static func text(for entry: Entry, calendar: Calendar = .current) -> String {
        block(for: entry, calendar: calendar)
    }

    /// Every entry, oldest first, so the file reads like the diary it is.
    @MainActor
    static func text(from context: ModelContext, calendar: Calendar = .current) -> String {
        let descriptor = FetchDescriptor<Entry>(sortBy: [SortDescriptor(\.entryDate), SortDescriptor(\.createdAt)])
        let entries = (try? context.fetch(descriptor)) ?? []
        guard !entries.isEmpty else { return "Mnemo\n\nNo entries yet.\n" }
        let header = "Mnemo diary export\n\(entries.count) \(entries.count == 1 ? "entry" : "entries")\n"
        return ([header] + entries.map { block(for: $0, calendar: calendar) }).joined(separator: "\n\n----------\n\n") + "\n"
    }

    @MainActor
    private static func block(for entry: Entry, calendar: Calendar) -> String {
        var lines: [String] = []
        lines.append(entry.entryDate + (Mood(storedValue: entry.mood).map { "  \($0.emoji) \($0.word)" } ?? ""))
        if let location = entry.location { lines.append(location.displayName) }
        if !entry.trimmedTitle.isEmpty { lines.append(entry.trimmedTitle) }
        if !entry.body.isEmpty { lines.append(""); lines.append(entry.body) }
        if entry.hasAudio { lines.append(""); lines.append("(\(entry.audio.count) voice recording\(entry.audio.count == 1 ? "" : "s") on the phone)") }
        if !entry.tags.isEmpty { lines.append(""); lines.append(entry.tags.map { "#\($0)" }.joined(separator: " ")) }
        return lines.joined(separator: "\n")
    }
}

/// A text file that is only written when the person picks a share target, so a
/// large diary is not rendered every time Settings redraws.
struct DiaryExport: Transferable {
    let fileName: String
    let render: @Sendable () async -> String

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(exportedContentType: .plainText) { export in
            let text = await export.render()
            let url = FileManager.default.temporaryDirectory.appendingPathComponent(export.fileName)
            try text.write(to: url, atomically: true, encoding: .utf8)
            return SentTransferredFile(url)
        }
    }

    /// Exports sit in the temporary directory until iOS clears it; clear stale
    /// ones at launch so diary text is not left lying around.
    static func removeStaleFiles(fileManager: FileManager = .default) {
        let tmp = fileManager.temporaryDirectory
        let files = (try? fileManager.contentsOfDirectory(at: tmp, includingPropertiesForKeys: nil)) ?? []
        for file in files where file.lastPathComponent.hasPrefix("Mnemo-diary-") && file.pathExtension == "txt" {
            try? fileManager.removeItem(at: file)
        }
    }
}
