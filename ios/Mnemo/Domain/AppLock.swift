import Foundation

enum AppLock {
    static func shouldLock(enabled: Bool, coldStart: Bool, backgroundMs: Int64, timeoutS: Int) -> Bool {
        enabled && (coldStart || backgroundMs >= Int64(timeoutS) * 1000)
    }
}
