import Foundation

/// Time-ordered ids (RFC 9562 UUIDv7), generated on the device so entries made
/// offline never collide and sort roughly by creation time.
enum UUIDv7 {
    static func generate(at date: Date = Date()) -> String {
        var rng = SystemRandomNumberGenerator()
        return generate(at: date, using: &rng)
    }

    static func generate<R: RandomNumberGenerator>(at date: Date, using rng: inout R) -> String {
        let millis = UInt64(max(0, date.timeIntervalSince1970 * 1000))
        var bytes = [UInt8](repeating: 0, count: 16)
        for i in 0..<6 { bytes[i] = UInt8((millis >> UInt64(8 * (5 - i))) & 0xFF) }
        for i in 6..<16 { bytes[i] = UInt8.random(in: 0...255, using: &rng) }
        bytes[6] = (bytes[6] & 0x0F) | 0x70  // version 7
        bytes[8] = (bytes[8] & 0x3F) | 0x80  // RFC variant
        let hex = bytes.map { String(format: "%02x", $0) }
        return [hex[0..<4], hex[4..<6], hex[6..<8], hex[8..<10], hex[10..<16]]
            .map { $0.joined() }
            .joined(separator: "-")
    }
}
