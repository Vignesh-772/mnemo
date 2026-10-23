package `in`.vickyapp.mnemo.backup

/**
 * Everything that can go wrong with the Drive backup (spec M6). The cases name the failure and carry no
 * secrets, keys or diary content, so they are safe to show, and to log if it ever came to that.
 */
sealed class BackupError : Exception() {
    data object NotConfigured : BackupError()
    data object NotSignedIn : BackupError()

    /** Signed in, but the Drive permission was left unticked on Google's consent screen. */
    data object DriveAccessNotGranted : BackupError()
    data object PasswordTooShort : BackupError()
    data object PasswordsDoNotMatch : BackupError()

    /** A 64-digit key that is not 64 hexadecimal digits. */
    data object InvalidKey : BackupError()

    /** The password or key does not open the backup. Nothing was written. */
    data object WrongSecret : BackupError()
    data object NoBackup : BackupError()

    /** The backup was written in a newer format than this app understands. */
    data class UnsupportedVersion(val version: Int) : BackupError()

    /** A blob or the header failed to authenticate or parse. */
    data object Corrupt : BackupError()
    data object ChecksumMismatch : BackupError()

    /** Another install's backup is in this Google account: a different key wrapped it. */
    data object ForeignBackup : BackupError()
    data object WifiRequired : BackupError()
    data object Network : BackupError()
    data class Drive(val status: Int) : BackupError()
    data object Cancelled : BackupError()
    data object CryptoFailure : BackupError()
}
