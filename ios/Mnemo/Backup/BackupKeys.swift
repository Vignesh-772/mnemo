import CryptoKit
import Foundation
import Security

/// What the person chose to protect the backup with.
enum BackupSecret: Equatable {
    case password(String)
    /// The 32 bytes behind a written-down 64-digit key.
    case key(Data)
}

/// How the backup key (BK) is wrapped: the non-secret half of the header, kept on the device
/// so every later backup can write the same wrapping without asking for the password again.
struct BackupEnvelope: Codable, Equatable {
    var kdf: BackupHeader.KDF
    var wrappedKey: BackupHeader.Sealed
}

enum BackupKeys {
    /// Wraps `backupKey` under a key made from the person's secret: PBKDF2 with a fresh salt for
    /// a password, the bytes themselves for a written-down key.
    static func makeEnvelope(
        backupKey: Data, secret: BackupSecret, iterations: Int = BackupCrypto.iterations
    ) throws -> BackupEnvelope {
        let kdf: BackupHeader.KDF
        let kek: SymmetricKey
        switch secret {
        case .password(let password):
            guard password.count >= BackupCrypto.minimumPasswordLength else { throw BackupError.passwordTooShort }
            let salt = try BackupCrypto.randomData(BackupCrypto.saltLength)
            kek = try BackupCrypto.deriveKey(password: password, salt: salt, iterations: iterations)
            kdf = BackupHeader.KDF(name: BackupHeader.KDF.passwordName, iterations: iterations, salt: salt.base64EncodedString())
        case .key(let bytes):
            guard bytes.count == BackupCrypto.keyLength else { throw BackupError.invalidKey }
            kek = SymmetricKey(data: bytes)
            kdf = BackupHeader.KDF(name: BackupHeader.KDF.rawName, iterations: 0, salt: "")
        }
        let nonce = try BackupCrypto.randomData(BackupCrypto.nonceLength)
        let sealed = try BackupCrypto.seal(backupKey, key: kek, nonce: nonce, aad: BackupCrypto.wrapAAD)
        return BackupEnvelope(
            kdf: kdf,
            wrappedKey: BackupHeader.Sealed(nonce: nonce.base64EncodedString(), data: sealed.base64EncodedString())
        )
    }

    /// Opens a wrapped key with what the person typed, read the way the header says: a password
    /// for PBKDF2, 64 hex digits for a raw key. A wrong secret fails cleanly as `wrongSecret`.
    static func unwrap(kdf: BackupHeader.KDF, wrappedKey: BackupHeader.Sealed, entered text: String) throws -> Data {
        let kek: SymmetricKey
        switch kdf.name {
        case BackupHeader.KDF.passwordName:
            guard let salt = Data(base64Encoded: kdf.salt) else { throw BackupError.corrupt }
            kek = try BackupCrypto.deriveKey(password: text, salt: salt, iterations: kdf.iterations)
        case BackupHeader.KDF.rawName:
            kek = SymmetricKey(data: try BackupCrypto.parseKey(text))
        default:
            throw BackupError.corrupt
        }
        return try unwrap(wrappedKey, with: kek)
    }

    /// For tests and for callers that already hold the key-encryption key.
    static func unwrap(_ wrappedKey: BackupHeader.Sealed, with kek: SymmetricKey) throws -> Data {
        guard let nonce = Data(base64Encoded: wrappedKey.nonce), let data = Data(base64Encoded: wrappedKey.data) else {
            throw BackupError.corrupt
        }
        do {
            return try BackupCrypto.open(data, key: kek, nonce: nonce, aad: BackupCrypto.wrapAAD)
        } catch {
            throw BackupError.wrongSecret
        }
    }
}

/// What stays on the device: the backup key and how it was wrapped, together, so they cannot
/// drift apart. They share one Keychain item (readable after the first unlock, this device
/// only, never synced), and signing out of Google leaves them alone.
struct BackupVaultContents: Codable, Equatable {
    var backupKey: Data
    var envelope: BackupEnvelope
    /// `createdAt` of the header this install wrote last, or adopted from a restore. It is how
    /// the install tells its own backup from another phone's.
    var lastHeaderAt: Int64?
}

protocol BackupVaultStore {
    func load() throws -> Data?
    func save(_ data: Data) throws
    func delete() throws
}

enum BackupVaultError: Error, Equatable {
    case keychain(OSStatus)
}

struct KeychainBackupVaultStore: BackupVaultStore {
    var service = "in.vickyapp.mnemo.backup"
    var account = "backup-key"

    private var match: [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecAttrSynchronizable as String: false,
        ]
    }

    func load() throws -> Data? {
        var query = match
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = item as? Data else { throw BackupVaultError.keychain(status) }
        return data
    }

    func save(_ data: Data) throws {
        let update = SecItemUpdate(match as CFDictionary, [kSecValueData as String: data] as CFDictionary)
        if update == errSecSuccess { return }
        guard update == errSecItemNotFound else { throw BackupVaultError.keychain(update) }
        var add = match
        add[kSecValueData as String] = data
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        let status = SecItemAdd(add as CFDictionary, nil)
        guard status == errSecSuccess else { throw BackupVaultError.keychain(status) }
    }

    func delete() throws {
        let status = SecItemDelete(match as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw BackupVaultError.keychain(status) }
    }
}

/// For the simulator only (see `BackupVaultStores.live`): an unsigned simulator build has no
/// Keychain access (error -34018), so the vault goes to a file when the Keychain refuses. It is
/// never used on a device or in a Release build, where the Keychain is the only home of the key.
struct FileFallbackVaultStore: BackupVaultStore {
    let primary: BackupVaultStore
    let file: URL
    var fallsBackOn: OSStatus = errSecMissingEntitlement

    func load() throws -> Data? {
        do { return try primary.load() } catch BackupVaultError.keychain(let status) where status == fallsBackOn {
            return try? Data(contentsOf: file)
        }
    }

    func save(_ data: Data) throws {
        do { try primary.save(data) } catch BackupVaultError.keychain(let status) where status == fallsBackOn {
            try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
            try data.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        }
    }

    func delete() throws {
        try? primary.delete()
        try? FileManager.default.removeItem(at: file)
    }
}

enum BackupVaultStores {
    /// The Keychain, with the simulator-only file fallback in Debug simulator builds.
    static func live(fallbackFile: URL) -> BackupVaultStore {
        #if DEBUG && targetEnvironment(simulator)
        FileFallbackVaultStore(primary: KeychainBackupVaultStore(), file: fallbackFile)
        #else
        KeychainBackupVaultStore()
        #endif
    }
}

/// Reads and writes the vault through a store. A stored blob that no longer decodes is treated
/// as no vault at all, which is the safe reading: the person sets a password again.
struct BackupVault {
    let store: BackupVaultStore

    func load() -> BackupVaultContents? {
        guard let data = try? store.load() else { return nil }
        return try? JSONDecoder().decode(BackupVaultContents.self, from: data)
    }

    func save(_ contents: BackupVaultContents) throws {
        try store.save(JSONEncoder().encode(contents))
    }

    func clear() {
        try? store.delete()
    }
}
