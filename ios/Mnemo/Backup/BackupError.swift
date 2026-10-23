import Foundation

/// Everything that can go wrong with the Drive backup (spec-pro-backup M6). The cases name
/// the failure and carry no secrets, keys or diary content, so they are safe to show and log.
enum BackupError: Error, Equatable {
    case notConfigured
    case notSignedIn
    /// Signed in, but the Drive permission was left unticked on Google's consent screen.
    case driveAccessNotGranted
    case passwordTooShort
    case passwordsDoNotMatch
    /// A 64-digit key that is not 64 hexadecimal digits.
    case invalidKey
    /// The password or key does not open the backup. Nothing was written.
    case wrongSecret
    case noBackup
    /// The backup was written by a newer format than this app understands.
    case unsupportedVersion(Int)
    /// A blob or the header failed to authenticate or parse.
    case corrupt
    case checksumMismatch
    /// Another install's backup is in this Google account (a different key wrapped it).
    case foreignBackup
    case wifiRequired
    case network
    case drive(status: Int)
    case cancelled
    case cryptoFailure
}

extension BackupError: LocalizedError {
    var errorDescription: String? {
        switch self {
        case .notConfigured: "Set a backup password first."
        case .notSignedIn: "Connect Google Drive first."
        case .driveAccessNotGranted: "Mnemo needs permission to keep its backup in your Google Drive. Connect again and allow it."
        case .passwordTooShort: "Use at least \(BackupCrypto.minimumPasswordLength) characters."
        case .passwordsDoNotMatch: "The two passwords don't match."
        case .invalidKey: "That isn't a 64-digit key. Check it and try again."
        case .wrongSecret: "That password or key doesn't open this backup."
        case .noBackup: "There is no Mnemo backup in this Google account."
        case .unsupportedVersion: "This backup was made by a newer version of Mnemo. Update the app and try again."
        case .corrupt: "This backup can't be read. It may be damaged."
        case .checksumMismatch: "The backup didn't download correctly. Try again."
        case .foreignBackup: "A backup from another phone is already in this Google account."
        case .wifiRequired: "Connect to Wi-Fi, or turn off “Wi-Fi only”."
        case .network: "Couldn't reach Google Drive. Check your connection and try again."
        case .drive(let status): "Google Drive refused the request (\(status))."
        case .cancelled: "Cancelled."
        case .cryptoFailure: "Encryption failed on this device."
        }
    }
}
