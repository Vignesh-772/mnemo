import Foundation

/// Owns the files in the app-private `audio/` directory. Clips are AAC `.m4a`.
struct AudioStore {
    let directory: URL
    var fileManager: FileManager = .default

    func url(for fileName: String) -> URL {
        directory.appendingPathComponent(fileName)
    }

    func exists(fileName: String) -> Bool {
        fileManager.fileExists(atPath: url(for: fileName).path)
    }

    /// Recordings start in the temporary directory. Whether one is kept is only
    /// known when it stops, because a failed transcript keeps the audio anyway.
    func makeTemporaryRecordingURL() -> URL {
        fileManager.temporaryDirectory.appendingPathComponent("recording-\(UUID().uuidString).m4a")
    }

    /// Moves a finished recording into `audio/` and returns its stored file name.
    func adopt(temporaryFile: URL) throws -> String {
        let fileName = "\(UUIDv7.generate()).m4a"
        let destination = url(for: fileName)
        try fileManager.createDirectory(at: directory, withIntermediateDirectories: true)
        try fileManager.moveItem(at: temporaryFile, to: destination)
        try? fileManager.setAttributes(
            [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication],
            ofItemAtPath: destination.path
        )
        return fileName
    }

    /// Keeps a clip that came back from a backup, the way a recording is kept.
    func write(_ data: Data, fileName: String) throws {
        try fileManager.createDirectory(at: directory, withIntermediateDirectories: true)
        try data.write(
            to: url(for: fileName),
            options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]
        )
    }

    func delete(fileName: String) {
        try? fileManager.removeItem(at: url(for: fileName))
    }

    func discard(temporaryFile: URL) {
        try? fileManager.removeItem(at: temporaryFile)
    }
}
