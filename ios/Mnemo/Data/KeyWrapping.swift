import CryptoKit
import Foundation
import Security

/// Wraps secret keys so they can sit on disk. The diary store itself relies on
/// iOS file protection; this is the groundwork for M6, where an end-to-end
/// encrypted backup needs a data key that is never stored in the clear.
///
/// It is a protocol so tests exercise the real round trip against a fake
/// key-encryption-key store, with no Keychain involved.
protocol KeyWrapping {
    func wrap(_ key: Data) throws -> Data
    func unwrap(_ wrapped: Data) throws -> Data
}

/// Where the key-encryption key (KEK) lives. The Keychain in the app, memory in tests.
protocol KeyEncryptionKeyStore {
    /// Returns the existing KEK, or creates and stores a new one.
    func loadOrCreateKey() throws -> SymmetricKey
}

enum KeyWrappingError: Error, Equatable {
    case malformed
    case keychain(OSStatus)
}

/// AES-256-GCM through CryptoKit. The wrapped form is `nonce ‖ ciphertext ‖ tag`.
struct AESGCMKeyWrapper: KeyWrapping {
    let kekStore: KeyEncryptionKeyStore

    func wrap(_ key: Data) throws -> Data {
        let kek = try kekStore.loadOrCreateKey()
        guard let combined = try AES.GCM.seal(key, using: kek).combined else { throw KeyWrappingError.malformed }
        return combined
    }

    func unwrap(_ wrapped: Data) throws -> Data {
        let kek = try kekStore.loadOrCreateKey()
        do {
            return try AES.GCM.open(AES.GCM.SealedBox(combined: wrapped), using: kek)
        } catch {
            throw KeyWrappingError.malformed
        }
    }
}

/// A random 32-byte data key, created on first use and kept wrapped in a file.
struct DataKeyVault {
    let fileURL: URL
    let wrapper: KeyWrapping

    func loadOrCreate() throws -> Data {
        if let wrapped = try? Data(contentsOf: fileURL) {
            return try wrapper.unwrap(wrapped)
        }
        var bytes = [UInt8](repeating: 0, count: 32)
        guard SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes) == errSecSuccess else {
            throw KeyWrappingError.keychain(errSecAllocate)
        }
        let key = Data(bytes)
        try wrapper.wrap(key).write(to: fileURL, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        return key
    }
}

/// Keeps the KEK in the Keychain, readable after first unlock, never synced.
struct KeychainKeyEncryptionKeyStore: KeyEncryptionKeyStore {
    var service = "in.vickyapp.mnemo.kek"
    var account = "data-key-wrapper"

    func loadOrCreateKey() throws -> SymmetricKey {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        if status == errSecSuccess, let data = item as? Data { return SymmetricKey(data: data) }
        guard status == errSecItemNotFound else { throw KeyWrappingError.keychain(status) }

        let key = SymmetricKey(size: .bits256)
        let add: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecValueData as String: key.withUnsafeBytes { Data($0) },
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let addStatus = SecItemAdd(add as CFDictionary, nil)
        guard addStatus == errSecSuccess else { throw KeyWrappingError.keychain(addStatus) }
        return key
    }
}
