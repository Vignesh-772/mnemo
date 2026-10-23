import CommonCrypto
import CryptoKit
import Foundation
import Security

/// The cryptography of the Drive backup (spec-pro-backup M6).
///
/// Only Apple's own crypto is used, CryptoKit and CommonCrypto, which is what keeps the
/// export-compliance answer in Info.plist true. Nothing here logs, and nothing keeps a key
/// or a password beyond the call that was handed it.
enum BackupCrypto {
    static let keyLength = 32
    static let saltLength = 16
    static let nonceLength = 12
    static let tagLength = 16
    /// What real backups use; the conformance vectors use 1000 so unit tests stay fast.
    static let iterations = 600_000
    static let minimumPasswordLength = 8
    /// A header from outside is not trusted to ask for an endless key derivation.
    static let maximumIterations = 10_000_000

    // The associated data ties every blob to its purpose, so an entries blob can never be
    // passed off as a wrapped key or as someone else's audio clip.
    static let wrapAAD = "mnemo-backup-v1|key"
    static let entriesAAD = "mnemo-backup-v1|entries"
    static func audioAAD(clipID: String) -> String { "mnemo-backup-v1|audio|\(clipID)" }

    // MARK: Randomness

    static func randomData(_ count: Int) throws -> Data {
        var bytes = [UInt8](repeating: 0, count: count)
        guard SecRandomCopyBytes(kSecRandomDefault, count, &bytes) == errSecSuccess else {
            throw BackupError.cryptoFailure
        }
        return Data(bytes)
    }

    // MARK: Key derivation

    /// PBKDF2-HMAC-SHA256 over the password's UTF-8 bytes, exactly as typed: no case folding
    /// and no Unicode normalisation, so every platform derives the same key.
    static func deriveKey(password: String, salt: Data, iterations: Int) throws -> SymmetricKey {
        guard (1...maximumIterations).contains(iterations), !salt.isEmpty else { throw BackupError.corrupt }
        let passwordBytes = Array(password.utf8)
        guard !passwordBytes.isEmpty else { throw BackupError.wrongSecret }
        var derived = [UInt8](repeating: 0, count: keyLength)
        let status = passwordBytes.withUnsafeBufferPointer { password in
            salt.withUnsafeBytes { saltBytes in
                CCKeyDerivationPBKDF(
                    CCPBKDFAlgorithm(kCCPBKDF2),
                    UnsafeRawPointer(password.baseAddress!).assumingMemoryBound(to: Int8.self), password.count,
                    saltBytes.bindMemory(to: UInt8.self).baseAddress, saltBytes.count,
                    CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256),
                    UInt32(iterations),
                    &derived, derived.count
                )
            }
        }
        guard status == kCCSuccess else { throw BackupError.cryptoFailure }
        return SymmetricKey(data: derived)
    }

    /// The written-down key: 64 hexadecimal digits, in any case, with or without spaces,
    /// dashes or colons between the groups.
    static func parseKey(_ text: String) throws -> Data {
        let digits = text.filter { !$0.isWhitespace && $0 != "-" && $0 != ":" }
        guard digits.count == keyLength * 2, let data = Data(hexString: digits) else { throw BackupError.invalidKey }
        return data
    }

    /// A new random 32-byte key for key mode.
    static func makeKey() throws -> Data { try randomData(keyLength) }

    /// Eight groups of eight digits, which is easier to copy by hand than one long run.
    static func displayKey(_ key: Data) -> String {
        let hex = key.hexString
        return stride(from: 0, to: hex.count, by: 8).map { start in
            let begin = hex.index(hex.startIndex, offsetBy: start)
            let end = hex.index(begin, offsetBy: min(8, hex.count - start))
            return String(hex[begin..<end])
        }.joined(separator: " ")
    }

    // MARK: AES-256-GCM

    /// `ciphertext ‖ 16-byte tag`, the stored form of every blob. The nonce is passed in, never
    /// chosen here, so the conformance vectors can pin it; callers use a fresh random one.
    static func seal(_ plaintext: Data, key: SymmetricKey, nonce: Data, aad: String) throws -> Data {
        guard nonce.count == nonceLength, let nonce = try? AES.GCM.Nonce(data: nonce) else { throw BackupError.corrupt }
        do {
            let box = try AES.GCM.seal(plaintext, using: key, nonce: nonce, authenticating: Data(aad.utf8))
            // Appended onto a fresh Data: CryptoKit hands back slices of its own buffer, and `+`
            // would keep the first slice's offset, so the result would not start at index 0.
            var stored = Data()
            stored.reserveCapacity(box.ciphertext.count + box.tag.count)
            stored.append(box.ciphertext)
            stored.append(box.tag)
            return stored
        } catch {
            throw BackupError.cryptoFailure
        }
    }

    /// The reverse of `seal`. A wrong key, a changed byte or the wrong associated data all fail
    /// the same way, as `corrupt`; callers that know what they were opening say more (a wrapped
    /// key that fails means the wrong password).
    static func open(_ stored: Data, key: SymmetricKey, nonce: Data, aad: String) throws -> Data {
        guard stored.count >= tagLength, nonce.count == nonceLength,
              let nonce = try? AES.GCM.Nonce(data: nonce)
        else { throw BackupError.corrupt }
        let ciphertext = stored.prefix(stored.count - tagLength)
        let tag = stored.suffix(tagLength)
        do {
            let box = try AES.GCM.SealedBox(nonce: nonce, ciphertext: ciphertext, tag: tag)
            return try AES.GCM.open(box, using: key, authenticating: Data(aad.utf8))
        } catch {
            throw BackupError.corrupt
        }
    }

    // MARK: Compression

    /// Raw DEFLATE (RFC 1951, no zlib or gzip header). That is what Apple's `.zlib` algorithm
    /// produces and Android's `Deflater(level, true)` does too.
    static func deflate(_ data: Data) throws -> Data {
        do { return try (data as NSData).compressed(using: .zlib) as Data } catch { throw BackupError.cryptoFailure }
    }

    static func inflate(_ data: Data) throws -> Data {
        do { return try (data as NSData).decompressed(using: .zlib) as Data } catch { throw BackupError.corrupt }
    }

    // MARK: Digest

    static func sha256Hex(_ data: Data) -> String {
        SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }
}

extension SymmetricKey {
    var rawData: Data { withUnsafeBytes { Data($0) } }
}

extension Data {
    var hexString: String { map { String(format: "%02x", $0) }.joined() }

    init?(hexString: String) {
        let characters = Array(hexString)
        guard characters.count % 2 == 0 else { return nil }
        var bytes = [UInt8]()
        bytes.reserveCapacity(characters.count / 2)
        var index = 0
        while index < characters.count {
            guard let high = characters[index].hexDigitValue, let low = characters[index + 1].hexDigitValue else { return nil }
            bytes.append(UInt8(high << 4 | low))
            index += 2
        }
        self.init(bytes)
    }
}
