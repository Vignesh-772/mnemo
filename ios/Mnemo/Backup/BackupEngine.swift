import CryptoKit
import Foundation

/// What to back up, taken on the main actor and then handed to the engine, which runs off it.
struct BackupSnapshot: Sendable {
    var document: BackupDocument
    /// Clip id to the audio file on this device, for the clips whose file is there.
    var audioFiles: [String: URL]
}

struct BackupOptions: Sendable {
    var includeAudio: Bool
    /// Overwrite another install's backup instead of stopping with `foreignBackup`.
    var replaceForeign = false
}

struct BackupOutcome: Equatable, Sendable {
    var headerCreatedAt: Int64
    /// Everything now in the backup: header, entries and the audio the header lists.
    var totalBytes: Int
    var uploadedClips: Int
}

/// A backup that opened: the entries and settings, and the key that opened it. Nothing is
/// written anywhere until the caller has all of it.
struct RestoredBackup: Sendable {
    var document: BackupDocument
    var backupKey: Data
    var header: BackupHeader
}

/// The backup and restore pipelines of spec-pro-backup M6, over any `BackupStorage`.
///
/// A backup is written so that an interruption never leaves the previous one unreadable:
/// audio first (each clip once, never changed), then the new entries blob as a new file, then
/// the header, which names it, and only then the clean-up of the old blob and of orphans.
struct BackupEngine: Sendable {
    let storage: BackupStorage
    var appVersion: String
    var now: @Sendable () -> Date

    init(
        storage: BackupStorage,
        appVersion: String = Self.bundleVersion,
        now: @escaping @Sendable () -> Date = { Date() }
    ) {
        self.storage = storage
        self.appVersion = appVersion
        self.now = now
    }

    static var bundleVersion: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0.0"
    }

    // MARK: Backing up

    func backUp(snapshot: BackupSnapshot, vault: BackupVaultContents, options: BackupOptions) async throws -> BackupOutcome {
        let key = SymmetricKey(data: vault.backupKey)
        let remote = try await storage.list()
        let headerFile = Self.newest(named: BackupFiles.header, in: remote)

        // Whose backup is already there? An unreadable header is replaced; one from a newer
        // format (unsupportedVersion) is never overwritten by this older app.
        var previous: BackupHeader?
        if let headerFile {
            let data = try await storage.download(headerFile)
            do { previous = try BackupHeader.decode(data) } catch BackupError.corrupt { previous = nil }
        }
        let isOurs = previous.map {
            $0.createdAt == vault.lastHeaderAt || $0.wrappedKey == vault.envelope.wrappedKey
        } ?? true
        if previous != nil, !isOurs, !options.replaceForeign { throw BackupError.foreignBackup }

        let remoteByName = Dictionary(remote.map { ($0.name, $0) }, uniquingKeysWith: { first, _ in first })
        let wanted = Set(snapshot.document.entries.flatMap { $0.audio.map(\.id) }.filter(BackupFiles.isSafeClipID))

        // Clips already in Drive under this key are kept as they are: uploaded once, never again.
        var audio: [String: BackupHeader.Audio] = [:]
        if isOurs, let previous {
            for clip in previous.audio where wanted.contains(clip.id) {
                guard let file = remoteByName[BackupFiles.audio(clipID: clip.id)] else { continue }
                if file.size == nil || file.size == clip.size { audio[clip.id] = clip }
            }
        }

        var uploadedClips = 0
        if options.includeAudio {
            for id in wanted.sorted() where audio[id] == nil {
                try Task.checkCancellation()
                // A clip whose file is not on this phone (restored, not fetched yet) is left alone.
                guard let url = snapshot.audioFiles[id], let plain = try? Data(contentsOf: url) else { continue }
                let nonce = try BackupCrypto.randomData(BackupCrypto.nonceLength)
                let blob = try BackupCrypto.seal(plain, key: key, nonce: nonce, aad: BackupCrypto.audioAAD(clipID: id))
                let name = BackupFiles.audio(clipID: id)
                _ = try await storage.upload(name: name, data: blob, replacing: remoteByName[name])
                audio[id] = BackupHeader.Audio(id: id, nonce: nonce.base64EncodedString(), size: blob.count)
                uploadedClips += 1
            }
        }

        // The entries blob goes up as a new file; the old one stays until the header names this one.
        try Task.checkCancellation()
        let entriesNonce = try BackupCrypto.randomData(BackupCrypto.nonceLength)
        let entriesBlob = try BackupCrypto.seal(
            BackupCrypto.deflate(snapshot.document.encoded()),
            key: key, nonce: entriesNonce, aad: BackupCrypto.entriesAAD
        )
        let newEntries = try await storage.upload(name: BackupFiles.entries, data: entriesBlob, replacing: nil)

        var createdAt = Self.millis(now())
        if let previous { createdAt = max(createdAt, previous.createdAt + 1) }
        if let last = vault.lastHeaderAt { createdAt = max(createdAt, last + 1) }
        let header = BackupHeader(
            createdAt: createdAt,
            appVersion: appVersion,
            kdf: vault.envelope.kdf,
            wrappedKey: vault.envelope.wrappedKey,
            entries: BackupHeader.Entries(nonce: entriesNonce.base64EncodedString(), sha256: BackupCrypto.sha256Hex(entriesBlob)),
            audio: audio.values.sorted { $0.id < $1.id }
        )
        let headerData = try header.encoded()
        _ = try await storage.upload(name: BackupFiles.header, data: headerData, replacing: headerFile)

        // The backup is complete. What follows is tidying, and a failure here costs nothing.
        for file in remote where file.name == BackupFiles.entries && file.id != newEntries.id {
            try? await storage.delete(file)
        }
        for file in remote {
            if let id = BackupFiles.clipID(inAudioName: file.name), !wanted.contains(id) {
                try? await storage.delete(file)
            }
        }

        let total = headerData.count + entriesBlob.count + audio.values.reduce(0) { $0 + $1.size }
        return BackupOutcome(headerCreatedAt: createdAt, totalBytes: total, uploadedClips: uploadedClips)
    }

    // MARK: Restoring

    /// The header alone, so the screen knows whether to ask for a password or a key.
    func peekHeader() async throws -> BackupHeader {
        let files = try await storage.list()
        return try await readHeader(in: files).header
    }

    /// Opens the backup with what the person typed. It fails with `wrongSecret` before any entry
    /// is read, and it writes nothing; the caller applies the result.
    func restore(entering text: String) async throws -> RestoredBackup {
        let files = try await storage.list()
        let header = try await readHeader(in: files).header
        let keyBytes = try BackupKeys.unwrap(kdf: header.kdf, wrappedKey: header.wrappedKey, entered: text)

        let blob = try await entriesBlob(for: header, in: files)
        guard let nonce = Data(base64Encoded: header.entries.nonce) else { throw BackupError.corrupt }
        let deflated = try BackupCrypto.open(
            blob, key: SymmetricKey(data: keyBytes), nonce: nonce, aad: BackupCrypto.entriesAAD
        )
        let document = try BackupDocument.decode(BackupCrypto.inflate(deflated))
        return RestoredBackup(document: document, backupKey: keyBytes, header: header)
    }

    /// One audio clip, decrypted, for the lazy fetch after a restore.
    func fetchAudio(clipID: String, backupKey: Data) async throws -> Data {
        guard BackupFiles.isSafeClipID(clipID) else { throw BackupError.corrupt }
        let files = try await storage.list()
        let header = try await readHeader(in: files).header
        guard let info = header.audio.first(where: { $0.id == clipID }),
              let nonce = Data(base64Encoded: info.nonce),
              let file = files.first(where: { $0.name == BackupFiles.audio(clipID: clipID) })
        else { throw BackupError.noBackup }
        let blob = try await storage.download(file)
        return try BackupCrypto.open(
            blob, key: SymmetricKey(data: backupKey), nonce: nonce, aad: BackupCrypto.audioAAD(clipID: clipID)
        )
    }

    // MARK: Pieces

    private func readHeader(in files: [RemoteFile]) async throws -> (header: BackupHeader, file: RemoteFile) {
        guard let file = Self.newest(named: BackupFiles.header, in: files) else { throw BackupError.noBackup }
        let header = try BackupHeader.decode(try await storage.download(file))
        return (header, file)
    }

    /// The entries blob the header describes. If an interrupted backup left a second file with
    /// the same name, the one with the right digest is read, never a half-finished newer one.
    private func entriesBlob(for header: BackupHeader, in files: [RemoteFile]) async throws -> Data {
        let expected = header.entries.sha256.lowercased()
        let candidates = files.filter { $0.name == BackupFiles.entries }
        guard !candidates.isEmpty else { throw BackupError.corrupt }
        let ordered = candidates.sorted { ($0.sha256 == expected) && ($1.sha256 != expected) }
        for file in ordered {
            let data = try await storage.download(file)
            if BackupCrypto.sha256Hex(data) == expected { return data }
        }
        throw BackupError.checksumMismatch
    }

    private static func newest(named name: String, in files: [RemoteFile]) -> RemoteFile? {
        files.filter { $0.name == name }.max { ($0.modifiedAt ?? .distantPast) < ($1.modifiedAt ?? .distantPast) }
    }

    static func millis(_ date: Date) -> Int64 {
        Int64((date.timeIntervalSince1970 * 1000).rounded())
    }
}
