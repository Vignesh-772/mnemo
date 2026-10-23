import CryptoKit
import XCTest
@testable import Mnemo

/// The shared conformance vectors of spec-pro-backup M6, `shared-assets/backup-vectors.json`,
/// written by `tools/backup_ref.py`. Android runs the same file, so the two apps cannot drift
/// into formats that only restore on the platform that wrote them.
struct BackupVectors {
    let json: [String: Any]

    init() throws {
        let url = try XCTUnwrap(
            Bundle(for: BundleToken.self).url(forResource: "backup-vectors", withExtension: "json"),
            "backup-vectors.json must be a resource of the test bundle (see project.yml)"
        )
        json = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    }

    private final class BundleToken {}

    func string(_ path: String...) -> String {
        var node: Any = json
        for key in path { node = (node as! [String: Any])[key]! }
        return node as! String
    }

    func object(_ path: String...) -> [String: Any] {
        var node: Any = json
        for key in path { node = (node as! [String: Any])[key]! }
        return node as! [String: Any]
    }

    func data(_ path: String...) -> Data {
        var node: Any = json
        for key in path { node = (node as! [String: Any])[key]! }
        return Data(base64Encoded: node as! String)!
    }

    var password: String { string("password") }
    var rawKeyHex: String { string("rawKeyHex") }
    var header: BackupHeader {
        let data = try! JSONSerialization.data(withJSONObject: object("header"))
        return try! BackupHeader.decode(data)
    }
    var clipID: String { header.audio[0].id }
    var salt: Data { Data(base64Encoded: header.kdf.salt)! }
    var kek: SymmetricKey { SymmetricKey(data: Data(hexString: string("expected", "kekHex"))!) }
    var backupKey: Data { Data(hexString: string("expected", "backupKeyHex"))! }
    var expectedDocument: [String: Any] { object("expected", "document") }
}

final class BackupCryptoTests: XCTestCase {
    private var vectors: BackupVectors!

    override func setUpWithError() throws {
        vectors = try BackupVectors()
    }

    // MARK: Conformance with the shared vectors

    func testPasswordDerivesTheVectorsKeyEncryptionKey() throws {
        let kek = try BackupCrypto.deriveKey(
            password: vectors.password, salt: vectors.salt, iterations: vectors.header.kdf.iterations
        )
        XCTAssertEqual(kek.rawData.hexString, vectors.string("expected", "kekHex"),
                       "PBKDF2-HMAC-SHA256 over the UTF-8 password, with the vector's salt and iterations, must give the vector's KEK")
    }

    func testBackupKeyUnwrapsInPasswordMode() throws {
        let header = vectors.header
        let key = try BackupKeys.unwrap(kdf: header.kdf, wrappedKey: header.wrappedKey, entered: vectors.password)
        XCTAssertEqual(key, vectors.backupKey, "the password must unwrap the vector's backup key")
    }

    func testBackupKeyUnwrapsInRawKeyMode() throws {
        let wrapped = BackupHeader.Sealed(
            nonce: vectors.string("rawKeyWrappedKey", "nonce"), data: vectors.string("rawKeyWrappedKey", "data")
        )
        let raw = BackupHeader.KDF(name: BackupHeader.KDF.rawName, iterations: 0, salt: "")
        XCTAssertEqual(try BackupKeys.unwrap(kdf: raw, wrappedKey: wrapped, entered: vectors.rawKeyHex), vectors.backupKey,
                       "the 64-digit key must unwrap the vector's backup key")
        let grouped = BackupCrypto.displayKey(Data(hexString: vectors.rawKeyHex)!).uppercased()
        XCTAssertEqual(try BackupKeys.unwrap(kdf: raw, wrappedKey: wrapped, entered: grouped), vectors.backupKey,
                       "a key typed in groups and capitals must open the same backup")
    }

    func testEntriesBlobDecryptsAndInflatesToTheExpectedDocument() throws {
        let header = vectors.header
        let blob = vectors.data("blobs", "entries")
        XCTAssertEqual(BackupCrypto.sha256Hex(blob), header.entries.sha256, "the header's digest is of the stored blob")

        let deflated = try BackupCrypto.open(
            blob, key: SymmetricKey(data: vectors.backupKey), nonce: Data(base64Encoded: header.entries.nonce)!,
            aad: BackupCrypto.entriesAAD
        )
        let json = try BackupCrypto.inflate(deflated)
        let actual = try JSONSerialization.jsonObject(with: json) as! NSDictionary
        XCTAssertEqual(actual, vectors.expectedDocument as NSDictionary,
                       "compared as JSON values, never byte for byte: each platform's deflater and writer differ")
    }

    func testAudioBlobDecryptsToTheVectorsPlaintext() throws {
        let info = vectors.header.audio[0]
        let plain = try BackupCrypto.open(
            vectors.data("blobs", "audio", vectors.clipID), key: SymmetricKey(data: vectors.backupKey),
            nonce: Data(base64Encoded: info.nonce)!, aad: BackupCrypto.audioAAD(clipID: vectors.clipID)
        )
        XCTAssertEqual(plain, vectors.data("plaintexts", "audio", vectors.clipID))
        XCTAssertEqual(info.size, vectors.data("blobs", "audio", vectors.clipID).count, "the header's size is the stored size")
    }

    func testReEncryptingTheExactPlaintextWithTheFixedNoncesGivesIdenticalBlobs() throws {
        let header = vectors.header
        let backupKey = SymmetricKey(data: vectors.backupKey)

        let wrapped = try BackupCrypto.seal(
            vectors.backupKey, key: vectors.kek, nonce: Data(base64Encoded: header.wrappedKey.nonce)!, aad: BackupCrypto.wrapAAD
        )
        XCTAssertEqual(wrapped.base64EncodedString(), header.wrappedKey.data, "wrapped key, password mode")

        let rawKek = SymmetricKey(data: Data(hexString: vectors.rawKeyHex)!)
        let wrappedRaw = try BackupCrypto.seal(
            vectors.backupKey, key: rawKek, nonce: vectors.data("rawKeyWrappedKey", "nonce"), aad: BackupCrypto.wrapAAD
        )
        XCTAssertEqual(wrappedRaw.base64EncodedString(), vectors.string("rawKeyWrappedKey", "data"), "wrapped key, raw-key mode")

        let entries = try BackupCrypto.seal(
            vectors.data("plaintexts", "entriesDeflated"), key: backupKey,
            nonce: Data(base64Encoded: header.entries.nonce)!, aad: BackupCrypto.entriesAAD
        )
        XCTAssertEqual(entries, vectors.data("blobs", "entries"), "entries blob")

        let audio = try BackupCrypto.seal(
            vectors.data("plaintexts", "audio", vectors.clipID), key: backupKey,
            nonce: Data(base64Encoded: header.audio[0].nonce)!, aad: BackupCrypto.audioAAD(clipID: vectors.clipID)
        )
        XCTAssertEqual(audio, vectors.data("blobs", "audio", vectors.clipID), "audio blob")
    }

    func testTheVectorsDocumentRoundTripsThroughTheModelTypes() throws {
        let original = try JSONSerialization.data(withJSONObject: vectors.expectedDocument)
        let document = try BackupDocument.decode(original)
        XCTAssertEqual(document.entries.count, 2)
        XCTAssertEqual(document.entries[0].location?.lat, 13.0002)
        XCTAssertEqual(document.entries[0].audio.first?.durationMs, 4200)
        XCTAssertNil(document.entries[1].title, "a null title reads as no title")

        let again = try JSONSerialization.jsonObject(with: document.encoded()) as! NSDictionary
        XCTAssertEqual(again, vectors.expectedDocument as NSDictionary,
                       "writing the model back must reproduce every field, with optional ones as explicit null")
    }

    // MARK: Wrong secrets

    func testWrongPasswordIsRejectedCleanly() {
        let header = vectors.header
        XCTAssertThrowsError(try BackupKeys.unwrap(kdf: header.kdf, wrappedKey: header.wrappedKey, entered: "not the password")) {
            XCTAssertEqual($0 as? BackupError, .wrongSecret, "a wrong password is a clear error, not a crash or a garbled key")
        }
        XCTAssertThrowsError(try BackupKeys.unwrap(kdf: header.kdf, wrappedKey: header.wrappedKey, entered: "")) {
            XCTAssertEqual($0 as? BackupError, .wrongSecret, "an empty password is just a wrong one")
        }
    }

    func testWrongOrMalformedKeyIsRejected() {
        let wrapped = BackupHeader.Sealed(
            nonce: vectors.string("rawKeyWrappedKey", "nonce"), data: vectors.string("rawKeyWrappedKey", "data")
        )
        let raw = BackupHeader.KDF(name: BackupHeader.KDF.rawName, iterations: 0, salt: "")
        let other = String(repeating: "ab", count: 32)
        XCTAssertThrowsError(try BackupKeys.unwrap(kdf: raw, wrappedKey: wrapped, entered: other)) {
            XCTAssertEqual($0 as? BackupError, .wrongSecret, "a well-formed key that is not the right one")
        }
        for bad in ["", "abc", String(repeating: "zz", count: 32), String(repeating: "ab", count: 31)] {
            XCTAssertThrowsError(try BackupKeys.unwrap(kdf: raw, wrappedKey: wrapped, entered: bad)) {
                XCTAssertEqual($0 as? BackupError, .invalidKey, "'\(bad.prefix(6))…' is not 64 hex digits")
            }
        }
    }

    // MARK: Building blocks

    func testBlobFailsWhenTamperedWithOrOpenedForAnotherPurpose() throws {
        let key = SymmetricKey(data: vectors.backupKey)
        let nonce = try BackupCrypto.randomData(BackupCrypto.nonceLength)
        let blob = try BackupCrypto.seal(Data("diary".utf8), key: key, nonce: nonce, aad: BackupCrypto.entriesAAD)
        XCTAssertEqual(blob.count, 5 + BackupCrypto.tagLength, "ciphertext is as long as the plaintext, then the 16-byte tag")
        XCTAssertEqual(try BackupCrypto.open(blob, key: key, nonce: nonce, aad: BackupCrypto.entriesAAD), Data("diary".utf8))

        var tampered = blob
        tampered[0] ^= 0x01
        XCTAssertThrowsError(try BackupCrypto.open(tampered, key: key, nonce: nonce, aad: BackupCrypto.entriesAAD), "a changed byte")
        XCTAssertThrowsError(try BackupCrypto.open(blob, key: key, nonce: nonce, aad: BackupCrypto.audioAAD(clipID: "x")),
                             "the associated data binds a blob to its purpose")
        XCTAssertThrowsError(try BackupCrypto.open(blob.prefix(10), key: key, nonce: nonce, aad: BackupCrypto.entriesAAD), "a short blob")
    }

    func testPasswordIsUsedAsTypedWithNoUnicodeNormalisation() throws {
        let salt = try BackupCrypto.randomData(BackupCrypto.saltLength)
        let precomposed = "caf\u{00E9} password"
        let decomposed = "cafe\u{0301} password"
        let a = try BackupCrypto.deriveKey(password: precomposed, salt: salt, iterations: 10)
        let b = try BackupCrypto.deriveKey(password: decomposed, salt: salt, iterations: 10)
        XCTAssertNotEqual(a.rawData, b.rawData, "the KDF takes the UTF-8 bytes exactly as given, like the other platform")
    }

    func testDeflateRoundTripsAndInflatesTheVectorsRawDeflate() throws {
        let text = Data(String(repeating: "Mnemo remembers. ", count: 200).utf8)
        let packed = try BackupCrypto.deflate(text)
        XCTAssertLessThan(packed.count, text.count / 4, "repetitive text must actually shrink")
        XCTAssertEqual(try BackupCrypto.inflate(packed), text)
        // Python's zlib wrote this one with wbits -15: raw DEFLATE, which Apple's .zlib reads.
        let inflated = try BackupCrypto.inflate(vectors.data("plaintexts", "entriesDeflated"))
        XCTAssertNotNil(try JSONSerialization.jsonObject(with: inflated) as? [String: Any])
        XCTAssertThrowsError(try BackupCrypto.inflate(Data([0x00, 0x01, 0x02, 0x03])), "garbage is an error, not empty data")
    }

    func testKeyParsingAndDisplay() throws {
        let key = try BackupCrypto.makeKey()
        XCTAssertEqual(key.count, 32)
        let shown = BackupCrypto.displayKey(key)
        XCTAssertEqual(shown.split(separator: " ").count, 8, "eight groups")
        XCTAssertTrue(shown.split(separator: " ").allSatisfy { $0.count == 8 }, "of eight digits")
        XCTAssertEqual(try BackupCrypto.parseKey(shown), key, "what is shown can be typed back")
        XCTAssertEqual(try BackupCrypto.parseKey(key.hexString.uppercased()), key)
        XCTAssertEqual(try BackupCrypto.parseKey(shown.replacingOccurrences(of: " ", with: "-")), key)
    }

    func testEnvelopeWrapsAndUnwrapsForBothModesAndRefusesShortPasswords() throws {
        let backupKey = try BackupCrypto.randomData(32)
        let byPassword = try BackupKeys.makeEnvelope(backupKey: backupKey, secret: .password("correct horse"), iterations: 1000)
        XCTAssertEqual(byPassword.kdf.name, BackupHeader.KDF.passwordName)
        XCTAssertEqual(Data(base64Encoded: byPassword.kdf.salt)?.count, 16, "a fresh 16-byte salt")
        XCTAssertEqual(try BackupKeys.unwrap(kdf: byPassword.kdf, wrappedKey: byPassword.wrappedKey, entered: "correct horse"), backupKey)

        let key = try BackupCrypto.makeKey()
        let byKey = try BackupKeys.makeEnvelope(backupKey: backupKey, secret: .key(key))
        XCTAssertEqual(byKey.kdf.name, BackupHeader.KDF.rawName)
        XCTAssertEqual(try BackupKeys.unwrap(kdf: byKey.kdf, wrappedKey: byKey.wrappedKey, entered: BackupCrypto.displayKey(key)), backupKey)

        XCTAssertThrowsError(try BackupKeys.makeEnvelope(backupKey: backupKey, secret: .password("short"))) {
            XCTAssertEqual($0 as? BackupError, .passwordTooShort, "at least 8 characters")
        }
        let again = try BackupKeys.makeEnvelope(backupKey: backupKey, secret: .password("correct horse"), iterations: 1000)
        XCTAssertNotEqual(again.kdf.salt, byPassword.kdf.salt, "every wrapping gets its own salt")
        XCTAssertNotEqual(again.wrappedKey.nonce, byPassword.wrappedKey.nonce, "and its own nonce")
    }

    func testHeaderReadsLeniently() throws {
        let raw = """
        {"format":"mnemo-backup","version":1,"createdAt":5,"app":"android","appVersion":"1.0.0",
         "kdf":{"name":"raw"},"wrappedKey":{"nonce":"AAAA","data":"AAAA"},
         "entries":{"nonce":"AAAA","sha256":"00"},"somethingNew":{"x":1}}
        """
        let header = try BackupHeader.decode(Data(raw.utf8))
        XCTAssertEqual(header.kdf.iterations, 0, "key mode has no iteration count")
        XCTAssertEqual(header.audio, [], "a missing audio list means no audio")

        let newer = raw.replacingOccurrences(of: "\"version\":1", with: "\"version\":2")
        XCTAssertThrowsError(try BackupHeader.decode(Data(newer.utf8))) {
            XCTAssertEqual($0 as? BackupError, .unsupportedVersion(2), "a newer format is refused, not misread")
        }
        XCTAssertThrowsError(try BackupHeader.decode(Data("{\"format\":\"other\"}".utf8)))
    }
}
