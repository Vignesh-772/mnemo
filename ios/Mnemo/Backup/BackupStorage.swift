import Foundation

/// A file in the backup location: Drive's `appDataFolder`, or a folder on disk in debug builds.
struct RemoteFile: Equatable, Sendable {
    var id: String
    var name: String
    var size: Int?
    /// Lower-case hex, when the store reports one (Drive does for binary files).
    var sha256: String?
    var modifiedAt: Date?
}

/// Where the backup files live. The engine only needs these four operations, which is what
/// lets the same code back up to Drive, to a folder (the debug round trip) and to a fake in tests.
protocol BackupStorage: Sendable {
    func list() async throws -> [RemoteFile]
    func download(_ file: RemoteFile) async throws -> Data
    /// Writes `data` as `name`: over `existing` when given, as a new file otherwise. Drive allows
    /// several files with one name, which is what lets the engine add the new entries blob before
    /// the header names it and only then remove the old one.
    func upload(name: String, data: Data, replacing existing: RemoteFile?) async throws -> RemoteFile
    func delete(_ file: RemoteFile) async throws
}

/// The file names of spec-pro-backup M6.
enum BackupFiles {
    static let header = "mnemo-backup.json"
    static let entries = "mnemo-entries.bin"
    private static let audioPrefix = "audio-"
    private static let audioSuffix = ".bin"

    static func audio(clipID: String) -> String { "\(audioPrefix)\(clipID)\(audioSuffix)" }

    /// The clip id inside `audio-<clipId>.bin`, or nil for any other name.
    static func clipID(inAudioName name: String) -> String? {
        guard name.hasPrefix(audioPrefix), name.hasSuffix(audioSuffix), name.count > audioPrefix.count + audioSuffix.count else {
            return nil
        }
        return String(name.dropFirst(audioPrefix.count).dropLast(audioSuffix.count))
    }

    /// Clip ids name files and go into associated data, so only plain id characters are accepted.
    static func isSafeClipID(_ id: String) -> Bool {
        !id.isEmpty && id.count <= 64 && id.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_") }
    }
}

/// A folder on disk standing in for Drive: the debug "Export backup to file" and "Import from
/// file" actions, and tests that want real files. A name is a file, so writing over a name
/// replaces it and there are never two files with one name.
struct FolderBackupStorage: BackupStorage {
    let directory: URL

    func list() async throws -> [RemoteFile] {
        let fileManager = FileManager.default
        guard let names = try? fileManager.contentsOfDirectory(atPath: directory.path) else { return [] }
        return names.sorted().compactMap { name in
            let url = directory.appendingPathComponent(name)
            guard let attributes = try? fileManager.attributesOfItem(atPath: url.path),
                  (attributes[.type] as? FileAttributeType) == .typeRegular
            else { return nil }
            return RemoteFile(
                id: name, name: name, size: (attributes[.size] as? NSNumber)?.intValue, sha256: nil,
                modifiedAt: attributes[.modificationDate] as? Date
            )
        }
    }

    func download(_ file: RemoteFile) async throws -> Data {
        guard let data = try? Data(contentsOf: directory.appendingPathComponent(file.id)) else { throw BackupError.noBackup }
        return data
    }

    func upload(name: String, data: Data, replacing existing: RemoteFile?) async throws -> RemoteFile {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try data.write(to: directory.appendingPathComponent(name), options: .atomic)
        return RemoteFile(id: name, name: name, size: data.count, sha256: BackupCrypto.sha256Hex(data), modifiedAt: Date())
    }

    func delete(_ file: RemoteFile) async throws {
        try? FileManager.default.removeItem(at: directory.appendingPathComponent(file.id))
    }
}
