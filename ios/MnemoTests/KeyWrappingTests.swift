import CryptoKit
import XCTest
@testable import Mnemo

final class KeyWrappingTests: XCTestCase {
    func testAWrappedKeyUnwrapsToTheSameBytes() throws {
        let wrapper = AESGCMKeyWrapper(kekStore: FakeKEKStore())
        let key = Data((0..<32).map { UInt8($0) })
        let wrapped = try wrapper.wrap(key)
        XCTAssertEqual(try wrapper.unwrap(wrapped), key, "Round trip through wrap and unwrap must return the original key")
    }

    func testTheWrappedFormHidesTheKey() throws {
        let wrapper = AESGCMKeyWrapper(kekStore: FakeKEKStore())
        let key = Data(repeating: 0xAB, count: 32)
        let wrapped = try wrapper.wrap(key)
        XCTAssertNotEqual(wrapped, key, "The wrapped form is not the key")
        XCTAssertNil(wrapped.range(of: key), "The raw key bytes must not appear inside the wrapped form")
        XCTAssertGreaterThan(wrapped.count, key.count, "Nonce and tag make the wrapped form longer than the key")
    }

    func testWrappingTheSameKeyTwiceGivesDifferentOutput() throws {
        let wrapper = AESGCMKeyWrapper(kekStore: FakeKEKStore())
        let key = Data(repeating: 1, count: 32)
        XCTAssertNotEqual(try wrapper.wrap(key), try wrapper.wrap(key), "A fresh nonce per wrap means no repeated ciphertext")
    }

    func testAKeyWrappedUnderOneKekCannotBeUnwrappedUnderAnother() throws {
        let key = Data(repeating: 7, count: 32)
        let wrapped = try AESGCMKeyWrapper(kekStore: FakeKEKStore()).wrap(key)
        XCTAssertThrowsError(try AESGCMKeyWrapper(kekStore: FakeKEKStore()).unwrap(wrapped), "A different KEK must fail, not return garbage") { error in
            XCTAssertEqual(error as? KeyWrappingError, .malformed)
        }
    }

    func testATamperedWrappedKeyIsRejected() throws {
        let wrapper = AESGCMKeyWrapper(kekStore: FakeKEKStore())
        var wrapped = try wrapper.wrap(Data(repeating: 9, count: 32))
        wrapped[wrapped.count - 1] ^= 0x01
        XCTAssertThrowsError(try wrapper.unwrap(wrapped), "GCM authentication must catch a flipped bit")
    }

    func testTruncatedInputIsRejectedRatherThanCrashing() {
        let wrapper = AESGCMKeyWrapper(kekStore: FakeKEKStore())
        XCTAssertThrowsError(try wrapper.unwrap(Data([1, 2, 3])), "Garbage input is an error")
    }

    func testTheKekIsCreatedOnceAndReused() throws {
        let store = FakeKEKStore()
        let wrapper = AESGCMKeyWrapper(kekStore: store)
        _ = try wrapper.wrap(Data(repeating: 1, count: 32))
        _ = try wrapper.wrap(Data(repeating: 2, count: 32))
        XCTAssertEqual(store.createCount, 1, "Wrapping must reuse the stored key-encryption key")
    }

    func testTheDataKeyIsCreatedOnFirstUseAndReadBackUnchanged() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("db-\(UUID().uuidString).key")
        defer { try? FileManager.default.removeItem(at: url) }
        let vault = DataKeyVault(fileURL: url, wrapper: AESGCMKeyWrapper(kekStore: FakeKEKStore()))
        let first = try vault.loadOrCreate()
        XCTAssertEqual(first.count, 32, "The data key is 32 random bytes")
        XCTAssertEqual(try vault.loadOrCreate(), first, "The second launch must read the same key back")
        XCTAssertNotEqual(try Data(contentsOf: url), first, "The file on disk holds the wrapped key, never the raw one")
    }
}
